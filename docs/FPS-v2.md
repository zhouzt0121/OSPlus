# 帧率 v2（FPS v2）

> 适用版本：3.1.0 起（合并自 `fps-v2` 分支）。代码：`core/fps/*`、`core/RootShellSession.kt`、
> `core/FpsSchema.kt`、`core/FpsWatchStore.kt`、`core/FpsRecordingController.kt`、`core/FpsReport.kt`；
> 界面：`ui/screen/FpsLiveUi.kt`、`ui/screen/FpsScreen.kt`（记录 → 帧率）、`ui/screen/FpsAnalysisScreen.kt`。

---

## 1. v1 的九个问题

| # | 问题 | 后果 | v2 的处理 |
|---|---|---|---|
| 1 | **测的不是前台应用**：系统帧率读显示控制器 `measured_fps`（整屏约 0.5 s 平均），读不到就退回 OSPlus 自己的 Choreographer | 切到游戏后测的是整屏或 OSPlus 自身；界面静止时偏低；后台时自测值可飙到 500+ | 按前台包定位 SurfaceFlinger 图层，读逐帧 present 时间；每条数据带数据源；静止显示「无新帧」，不再隐式退回自测值 |
| 2 | **卡顿阈值写死 16.67 ms**（假定 60 Hz） | 120/144 Hz 屏上卡顿判定全错 | Jank/BigJank 用 PerfDog 绝对口径；SmallJank 按实际 vsync 周期归一化；刷新率取自 `--latency` 第一行（LTPO 会变），无 root 时取 `Display.refreshRate` |
| 3 | **1% Low / P95 用逐秒聚合算**：1% Low 对「每秒平均帧率」排序，P95 对「每秒最长帧」取百分位 | 一秒内的波动被抹平，1% Low 偏高、P95 失真 | 会话级逐帧帧耗时数组直接算 P50/P90/P95/P99 与 1% / 0.1% Low |
| 4 | **`total_frames` 没落库** | 历史会话的卡顿率恒为 0 | schema v2 的 `history` 补上 `total_frames` 及 v2 列 |
| 5 | **会话归到 OSPlus 名下**：会话包名 = 点「开始」那一刻的前台（总是 OSPlus） | 历史列表全是 OSPlus | 停止时按「录制期间出现最多的前台包」（排除 OSPlus）回填 `package_name`，列表显示主要应用 |
| 6 | **CSV 只能导出内存里的本次录制** | 杀进程 / 重启后无法导出历史会话 | `exportFpsSessionCsv(id, frames)` 从 SQLite 导出任意历史会话的逐秒 CSV，或逐帧 CSV |
| 7 | **查询关闭共享连接导致丢样本**：`SQLiteOpenHelper` 返回同一个实例，UI 查询结束 `close()` 掉，采样协程的 insert 抛 `re-open an already-closed object` 被 `runCatching` 吞掉 | 静默丢样本 / 列表读成空 | 连接由 helper 持有、开 WAL，查询不再关闭连接 |
| 8 | **每条命令两个 su**：`Shell.run` 每次 `su -c`，且之前再起一个 `su -c id -u` 判可用 | 2 次/秒采样 = 每秒 4 个 su 进程，本身就抢 CPU、污染被测帧率 | `RootShellSession` 常驻一个 su，每轮整段脚本写入 stdin，用结束标记切分输出；带超时，超时销毁重建 |
| 9 | **通知上的「记录」按钮不落库**：服务只翻转 `FpsRecorder.recording`，没有建会话 | 从通知开始的录制数据全部丢弃 | 三个入口（帧率页 / 通知 / 悬浮窗）统一走 `FpsRecordingController`：先建会话、再开捕获、再开开关 |

---

## 2. 新方法：SurfaceFlinger 逐帧时间线

### 2.1 每轮（一条脚本，常驻 su 一次往返）

```
@@OSP:FOCUS@@   dumpsys window displays | grep mCurrentFocus/mFocusedApp   （约每 2 s）
@@OSP:LIST@@    dumpsys SurfaceFlinger --list | grep -F <pkg>              （换包 / 每 5 s 校验）
@@OSP:LAT:i@@   dumpsys SurfaceFlinger --latency '<层名>'                  （每轮；探测时对前 4 个候选各一次）
```

- 默认 **500 ms 轮询**。`--latency` 只保留最近一批帧：旧版固定 127 行；Android 16+ 打开
  `deprecate_frame_tracker` 后由 FrameTimeline 生成，只保留最近 **64 个合成帧**（120 Hz 下约 0.53 s）。
  所以 500 ms 是能「一帧不漏」的上限附近。
- 每轮只接收比上轮更新的 present 时间戳。若本批里**看不到上轮最后一帧**，说明有帧被挤出缓冲：
  这段边界不当作帧耗时（否则凭空造出一次卡顿），计一次「缓冲溢出」，并把轮询缩到 **250 ms**；
  连续约 40 轮平稳后回到 500 ms。界面「实时帧率」卡上的「缓冲溢出」就是这个计数。
- present 时间戳是 `CLOCK_MONOTONIC`，与应用的 `System.nanoTime()` 同源，按秒分桶直接用它做锚点。
  一帧按 present 时间归到所在的那一秒，它的帧耗时 = 与上一帧 present 的间隔。
- 每秒「落定」约滞后 1~1.5 s（等最新 1~2 帧的 present fence signal）。

### 2.2 图层名（`--latency` 要求精确匹配 `Layer::getName()`）

- **Android ≤ 14**：`--list` 每行就是层名，例如 `SurfaceView[com.foo/com.foo.Main](BLAST)#123`。
- **Android 15+**：每行是 `RequestedLayerState{<name> parentId=… z=…}`，层名 = `{` 之后到 `#<id>` 为止，
  层名本身可能含空格（`b806cd2 SurfaceView[…](BLAST)#829`），不能按空格切。
- 候选排序：`SurfaceView[…](BLAST)`（游戏 / 视频真正的渲染层）最高 → 旧式 SurfaceView 层 →
  `pkg/act#N`（ViewRootImpl 的 BLAST 层，普通 View/Compose 应用）→ 带十六进制前缀的 WM 窗口容器（无 buffer，降权；
  但 Android 15 的 SurfaceView 也带前缀，所以 SurfaceView 不降权）。
- 探测时对前 4 个候选各跑一次 `--latency`，选最近 1.5 s 内有效帧最多的锁定；
  层被销毁重建（`#id` 变了）或长时间无新帧而同包有别的层时重新探测。

### 2.3 降级链

| 顺序 | 源（界面标签） | 粒度 | 覆盖 | 说明 |
|---|---|---|---|---|
| 1 | SurfaceFlinger 逐帧 | 逐帧 present | 任意渲染方式 | 首选 |
| 2 | TimeStats | 每窗口直方图 | 任意渲染方式 | `--latency` 只回刷新周期（Android 15+ 已知现象）或列表里找不到层时启用；卡顿 / 百分位为近似 |
| 3 | gfxinfo | 逐帧（HWUI 帧完成） | 仅 View/Compose，测不到游戏 | |
| 4 | 显示控制器(全屏) | 约 0.5 s 平均 | 整屏，不区分应用 | 即 2.x 的 `measured_fps` |
| 5 | 本应用 | 逐帧回调 | 只有 OSPlus 自身 | 最后兜底，界面明确标「只反映 OSPlus 自身」 |

每条逐秒记录、每个会话都带数据源代号（`sf_latency` / `sf_timestats` / `gfxinfo` / `drm` / `choreographer`）。

---

## 3. 指标定义

| 指标 | 定义 |
|---|---|
| FPS（每秒） | 这一秒内 present 的帧数（按实际覆盖时长归一） |
| 帧耗时 | 相邻两帧 present 时间差。两帧间隔 > **1 s** 视为应用静止，不计为帧、不计卡顿，并重置「前三帧」窗口 |
| **Jank** | PerfDog 口径：帧耗时 > 2 × 前三帧均值 **且** > 83.33 ms（2 个电影帧） |
| **BigJank** | 帧耗时 > 2 × 前三帧均值 **且** > 125 ms（3 个电影帧） |
| **SmallJank** | 帧耗时 > 2 × 前三帧均值 **且** > 2 × vsync 周期（按实际刷新率归一化；120 Hz 下约 16.7 ms）；包含 Jank |
| **Stutter**（卡顿率） | Σ Jank 帧耗时 / 总时长（PerfDog 定义），区别于「卡顿率（次/帧）」= Jank / 总帧数 |
| 丢帧 | 每帧 round(帧耗时 / vsync) − 1 之和，即相对刷新率被重复显示的 vsync 数 |
| P50 / P90 / P95 / P99 | 会话全部有效帧耗时的最近秩百分位 |
| **1% / 0.1% Low** | 1000 / 帧耗时第 99 / 99.9 百分位（与 CapFrameX / Afterburner 的 percentile 口径一致） |
| 稳定度 | 100 − min(帧率标准差 × 1.5, 60) − min(卡顿率% × 2, 40) |
| 「无新帧」 | 这一秒没有任何新帧（idle）。fps=0 不代表卡死；界面显示「无新帧」，不进统计 |

有逐帧汇总的会话，`FpsReport.of(records, summary)` 用逐帧值覆盖 1% Low、卡顿、卡顿率、平均 / P95 帧耗时、稳定度；
老会话（schema=1）只有逐秒记录，按 v1 口径近似，分析页标「逐秒近似」并提示。

---

## 4. 存储与导出

- 库 schema v1 → v2：只 `ALTER TABLE … ADD COLUMN` + `CREATE TABLE`，不删不改老数据（`FpsSchema`，单测用 sqlite-jdbc 实跑迁移）。
  - `session`：数据源、刷新率、图层、逐帧汇总全套、`schema`。
  - `history`：`total_frames`、来源、前台包、刷新率、SmallJank、丢帧、Stutter、帧耗时 P50/90/95/99。
  - `frame_chunk`：原始帧时间线压缩分块（约 10 s / 1200 帧一块，varint 增量 + deflate），杀进程最多丢最后一块。
    未正常结束的会话打开分析时由分块 + 逐秒记录重算汇总。
- 逐秒 CSV 只在末尾**追加** v2 列（`source,pkg,refresh_hz,small_jank,dropped_frames,stutter_pct,ft_p50_ms…ft_p99_ms`），老列位置不变。
- 导出位置：`下载/OSPlus/OSPlus_fps_<时间>.csv`（逐秒）、`OSPlus_fps_frames_<时间>.csv`（逐帧）。

---

## 5. UI 接线（3.1.0）

| 位置 | 内容 |
|---|---|
| 记录 → 帧率 →「实时帧率」卡 | `vm.fpsLive`：状态点（采集中 / 无新帧 / 正在识别 / 已降级 / 不可用 / 未运行）、数据源标签、前台应用名 + 包、刷新率、最近一秒 FPS / 帧耗时 / P95 / Jank / BigJank / SmallJank / 丢帧 / 最长帧 / 帧数、缓冲溢出次数、录制中 / 仅实时 + 轮询间隔、图层名、管线说明；OSPlus 自身帧率只作「对照」一行 |
| 记录 → 帧率 → 正在记录 | 当前帧率取实时读数（含「无新帧」/`--`）、数据源、前台应用 |
| 记录 → 帧率 → 历史记录 | 每行：主要应用 · 数据源 · 刷新率 · 条数 · 时长；有逐帧汇总时附「均 / 1% Low / Jank」 |
| 记录 → 帧率 → 导出 | 查看历史会话时「导出该会话 CSV」走 `exportFpsSessionCsv(id)` |
| 分析页 | 「逐帧分析」（平均 FPS、1% / 0.1% Low、稳定度、P50/P90/P95/P99、Jank/BigJank/SmallJank、Stutter、丢帧、总帧数、最长帧）、老会话提示、逐秒 / 逐帧 CSV 导出、`extendedDimensions()` 列表、原 14 维报告（复制文本时附带 v2 维度） |

界面口径的纯函数在 `ui/screen/FpsLiveUi.kt`（`fpsSourceLabel` / `fpsStatusLabel` / `fpsLiveReading` / `fpsSessionSubtitle`），
由 `FpsLiveUiTest` 覆盖。原「系统级（显示控制器实测）」标签与「系统级帧率」卡已删除——它在 v2 里不再成立。

---

## 6. 已知限制

- **需要 root**。无 root 时 `--latency` / TimeStats / gfxinfo 都读不到，只剩显示控制器（若节点可读）或本应用。
- Android 15+ 部分 ROM 上 `--latency` 只回刷新周期（无帧行），会退到 TimeStats：没有逐帧序列，百分位 / 卡顿为直方图近似。
- 64 帧缓冲在 > 120 Hz 且轮询被系统推迟时仍可能溢出；溢出段不计帧耗时，表现为「缓冲溢出」计数增长和该秒标记 partial。
- 多窗口 / 画中画 / 分屏只跟踪焦点应用的一个图层。
- LTPO 空闲降到 1~10 Hz 时，vsync 周期不用于 SmallJank 归一化（只信 4~50 ms 的周期）。
- 实时读数滞后约 1~1.5 s；4 s 内没有新落定的秒显示 `--`。
- 录制期间帧率页不绘图（避免污染测量），常驻 su 仍有少量开销。
- 老会话（v1 录制）没有逐帧数据，分析结果为近似。
- TimeStats 是全局开关，OSPlus 用完会关闭；与其他同时开启 TimeStats 的工具可能互相清零。

---

## 7. 真机验证清单

- [ ] 首次进入帧率页：KernelSU / Magisk 弹一次授权，之后整段录制只有一个常驻 su（`ps -A | grep su` 不再每秒新增）。
- [ ] 打开一款 Unity / UE 游戏（SurfaceView）：实时卡数据源 = SurfaceFlinger 逐帧，图层为 `SurfaceView[…](BLAST)#N`，前台包正确，刷新率与系统设置一致（60/90/120/144）。
- [ ] 普通 Compose / View 应用：锁定 `pkg/act#N` 层；停在静态页面时显示「无新帧」，**不**显示 OSPlus 自身帧率。
- [ ] Android 15+：`--list` 为 `RequestedLayerState{…}` 格式时仍能锁定图层；若 `--latency` 只回一行，自动降到 TimeStats 并在说明里写明原因。
- [ ] 切换应用：约 2 s 内前台包与图层跟着切换。
- [ ] 120 Hz 下快速滑动列表：SmallJank / 丢帧有计数，Jank 只在明显卡顿（> 83 ms）时增加；「缓冲溢出」基本为 0。
- [ ] 从**通知按钮**开始 / 停止录制：历史记录里出现该会话，主要应用是游戏而不是 OSPlus。
- [ ] 录制中杀掉 OSPlus 进程：重开后会话标「未正常结束」，分析页仍能由帧分块重算逐帧结果。
- [ ] 分析页：1% Low ≤ 平均 FPS，P50 ≤ P90 ≤ P95 ≤ P99 ≤ 最长帧；数据源标「逐帧」。
- [ ] 历史会话导出逐秒 / 逐帧 CSV，`下载/OSPlus/` 下文件可用表格打开，v2 列在末尾。
- [ ] 升级安装（保留 v1 数据）：老会话仍在列表中，分析页提示「没有逐帧数据」，数据未丢。
- [ ] 与 PerfDog / Scene 同场对比：平均 FPS 偏差 < 1，Jank 计数同量级。
