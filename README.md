# OSPlus · Android 性能监视与调优工具

包名 `com.osplus.tools` ｜ 版本 **3.1.0**（versionCode 31）｜ minSdk 36 (Android 16) ｜ targetSdk 36 ｜ compileSdk 37.2 ｜ 界面 **COUI-Kit**（`io.github.itoseo:coui:17.0.2`）

完全自研的**本地**性能监视与调优工具。数据全部来自 `/proc`、`/sys` 与系统 API，
**不做任何云端上报**；涉及内核写入的功能全部经 Root 执行。
第三方依赖及其许可声明见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) 与 [`licenses/MPL-2.0.txt`](licenses/MPL-2.0.txt)。

## 零、3.1.0 更新要点（更新日志）

> 视觉规范见 [`DESIGN.md`](DESIGN.md)（3.1 设计语言「仪表」，令牌 / 组件 / 信息架构的唯一规范）；
> 帧率 v2 的方法、口径与已知限制见 [`docs/FPS-v2.md`](docs/FPS-v2.md)。

### 界面：新设计语言「仪表」

- **令牌化**：颜色角色（中性底 + 单一强调色；数据系列色与状态色彻底分开）、字阶（读数最大字阶 + 等宽数字，最小 11sp）、
  4/8 间距栅格、圆角与形状（`OsShapes`，COUI 平滑圆角）、动效时长全部落在 `ui/theme/Tokens.kt`，
  页面里不再出现裸 `sp` / 裸色值 / 自定圆角。
- **新组件**（`ui/components/`）：`Reading` / `MetricHero` 读数、`Gauge` 仪表环与 `Sparkline` 迷你折线（`Gauges.kt`）、
  `StatusBanner`、`StateCard` / `StateView`（空 / 不可用 / 无 Root，无 Root 带「去授权」直达提权页）、
  `SkeletonCard` 骨架占位（替代「读取中…」警告条）、`QuickAction`、`RiskTag` / `RootWriteTag`、
  调优页的提权状态条与分组行（`TuningParts.kt`）。
- **写入确认面板（带回读）**：调优预设、核心下线、ZRAM 算法、CPUSET、充电限流、冻结等中 / 高风险写入
  一律先弹 `WriteConfirmSheet`，写清「目标 当前 → 新值」与恢复方式；执行后原地给出**回读结论**
  （已生效 / 部分未生效 / 未生效 + 逐行 ✓ / ✗），结论来自执行层的真实回读，界面不做乐观假设。
- **COUI 浮动材质降级**：启动时探测 `CouiFloatingRenderer`（部分 GPU 驱动 / Robolectric 下 Mesh 构造会抛异常），
  失败则顶栏按钮与底栏整体退回不透明形态，界面结构不变、不再崩溃。

### 信息架构

- 仍是 **总览 / 监测 / 调优 / 记录** 四个一级页 + 顶栏设置。
- **总览**：清理内存 / 清理交换 / 记录帧率 / 悬浮监视器四个**快捷操作移入正文**（单手可达），顶栏只留设置；
  「系统负载」（负载 / 网络 / 磁盘 / IO 压力）**移到监测**。
- **调优**拆成 **处理器 / 内存 / 电源与充电 / 应用 / 系统** 五个区块，每行带当前值摘要与风险标签；
  **系统开关从设置移入调优 → 系统**；开机自动套用只留在调优。
- **提权 + 诊断归为一组**「权限与诊断」：提权页底部可直接运行诊断与自检，调优页 / 监测页的无 Root 状态卡直达提权页。

### 帧率 v2

- **按前台应用逐帧测量**：定位前台包的 SurfaceFlinger 图层，读逐帧 present 时间（`dumpsys SurfaceFlinger --latency`），
  不再测整屏或 OSPlus 自身；常驻一个 su 会话，一轮一次往返。
- **Rust 解析核心**：`native/fps-core` 处理帧延迟数据、Android 15+ 图层名提取与候选层排序、前台焦点识别；Kotlin JNI 包装器保留等价 fallback，构建与验证见 [`docs/RUST-FPS.md`](docs/RUST-FPS.md)。
- **降级链**：SF 逐帧 → TimeStats → gfxinfo → 显示控制器（整屏）→ 本应用；每条数据都标注数据源，界面显示当前数据源与降级原因。
- **逐帧指标**：会话级逐帧帧耗时直接算 P50 / P90 / P95 / P99 与 **1% / 0.1% Low**（v1 用逐秒聚合，会抹平一秒内的波动）。
- **按刷新率归一化的卡顿**：细微卡顿按实际 vsync 周期判定（LTPO 下刷新率会变），不再写死 16.67 ms。
- **录制库修复**：`total_frames` 等 v2 列落库（历史卡顿率不再恒为 0）、会话归属到录制期间的主要应用、
  查询不再关闭共享连接（修复静默丢样本），schema 自动迁移。
- **历史会话 CSV**：任意历史会话可导出逐秒或逐帧 CSV（不再只能导出内存里的本次录制）。
- **通知栏「记录」修复**：通知 / 悬浮窗 / 帧率页三个入口统一走录制控制器，先建会话再开捕获，通知发起的录制不再丢数据。
- **不再退回自测帧率**：悬浮窗、实时通知与总览帧率格在系统帧率不可读时显示「无新帧」（前台静止）或 `--`，
  不再拿 OSPlus 自己的 Choreographer 帧率顶替；复制的帧率报告附带 v2 维度。

---

## 零·续、3.0.0 更新要点

### 界面：全面换装 COUI-Kit

2.x 的界面由 **Miuix**（文字 / 图标 / 主题）与 **Kyant0 液态玻璃**（按钮 / 开关 / 滑块 / 底栏）拼成。
3.0.0 统一换成 [COUI-Kit](https://github.com/ItosEO/COUI-Kit)（ColorOS 17「凝光视效」风格的 Compose 组件库），
两套旧依赖与 `ui/liquid/`、`GlassShaders`、液态玻璃实验室页全部移除。

| 位置 | 2.9.0 | 3.0.0（COUI） |
|---|---|---|
| 根布局 | 自绘 Box + 手工 LayerBackdrop ×2 | `Scaffold`（自动录制正文背景、只供给栏位，结构上不可能「采样自身」） |
| 顶栏 | 自绘 Row + LiquidButton | `TopAppBar`（渐进模糊）+ `TopAppBarButton` / 按钮组 |
| 底栏 | LiquidBottomTabs | 浮动 `NavigationBar`（renderer 创建失败时退回普通底栏） |
| 开关 / 滑条 | LiquidToggle / LiquidSlider | COUI `Switch`（可拖动吸附）/ `Slider`（支持分段） |
| 设置类列表 | 卡片 + 自绘行 | `Group` + `Item` + `Divider` + `Footer`（设置页整页改造） |
| 确认 / 输入 | 无 | COUI `Dialog` / `InputDialog`（底部弹出） |
| 数据卡片 / 按钮 | 白卡 + 投影 + 描边 / LiquidButton | COUI 平滑圆角 `CouiShape` 卡片 / 胶囊按钮 + `couiButtonFeedback` 按压反馈 |
| 配色 | Miuix ColorScheme 派生 | `CouiTheme`（Theme.COUI 冷蓝）；壁纸取色改写 COUI 强调色 |

COUI 没有「普通按钮」「数据卡片」「页内分段控件」这几类组件（它的按钮都是浮动材质，只用于栏位与 FAB），
这三类用 COUI 的形状、配色与按压反馈组合实现（`ui/components/CouiComponents.kt`、`Common.kt`）。

信息架构保持 2.9.0：**总览 / 监测 / 调优 / 记录** 四个一级页 + 顶栏设置（3.0.0 起每个一级页都能直接进设置），
二级 / 三级页仍是带**预测性返回**的全屏浮层。

### 新功能

| 功能 | 入口 | 说明 | 风险 |
|---|---|---|---|
| **调优预设** | 调优页顶部 | 省电 / 均衡 / 性能。**不**切 powersave / performance 调速器（前者掉帧、后者几分钟就温控降频），而是保留负载跟随调速器，按簇调整上下限：省电上限约 60%、性能下限约 40%，全部吸附到真实挡位并回读 | 谨慎 |
| **CPU 高级** | 调优 → CPU | 核心上下线（CPU0 拒绝）、CPUSET 分组读写（`/dev/cpuset` 与 cgroup v2）、I/O 调度器切换（所有 sd* LUN） | 高风险 |
| **ZRAM 压缩** | 调优 → 内存与 ZRAM | 压缩比 / 实际占用 / 压缩流 / 回写设备 / Hybrid·Smart Swap；**压缩算法切换**（swapoff → reset → 写算法 → 恢复容量 → swapon，受 ZRAM 调整闸门约束）；swappiness | 谨慎 |
| **充电控制** | 调优 → 电源 | 充电电流上限（µA / mA 量级自动判定）、暂停充电（旁路，适配器继续供电）、循环次数与健康度；**充电守护**：电量上限停充（回差 5%）、温度降流（回差 2℃） | 谨慎 |
| **应用管理** | 调优 → 应用 | 搜索 + 全部 / 用户 / 系统 / 已冻结筛选；冻结方式可选 **挂起**（`pm suspend`）或 **停用**（`pm disable-user`），冻结后 `am force-stop`；系统界面 / 输入法 / GMS 等受保护；单个应用一键全量编译 | 谨慎 |
| **Dex2Oat 编译** | 调优 → 应用 | `cmd package compile -m speed-profile / speed / everything / verify -f`、`--reset`；第三方 / 全部应用批量编译，可中途停止；触发系统 `bg-dexopt-job` | 谨慎 |
| **开机自动套用** | 调优 → 自动化、设置 | 重启后重放**最近一次成功应用**的预设、充电限流、ZRAM 算法与 swappiness、I/O 调度器、冻结列表；可「立即执行一次」验证；逐项 ✓ / ✗ 报告持久化 | 常规 |
| **诊断与自检** | 设置 → 自动化与诊断 | Root / uid / SELinux / 安全上下文 / 内核 / ROM；23 个关键节点普查（一条 su 脚本，区分可读 / 被拒 / 不存在）；9 个数据源真实采样自检（成败 + 耗时）；**导出诊断日志**到 `Android/data/com.osplus.tools/files/osplus_logs/` | — |
| **帧率 14 维报告** | 记录 → 某次会话 → 分析 | 平均 / 最低 / 最高 / 1% Low / 5% Low / 标准差 / 卡顿 / 严重卡顿 / 卡顿率 / 平均帧耗时 / P95 帧耗时 / 稳定度评分 / 平均 CPU·GPU / 平均温度·功耗，可复制为文本 | — |
| **风险分级** | 调优页每一行 + 各功能页顶部 | 常规 / 谨慎 / 高风险三级标签。分级只负责提示，真正的保护在执行层（回读、CPU0 拒绝、受保护应用拒绝冻结、闸门） | — |

所有新功能都沿用 2.x 的硬规则：节点存在性只靠 **try-read**、写入一律**回读校验**、长命令走带超时的 `Shell.runLong`。

### 新功能的来源与取舍

新功能的**需求**来自本人 `port/` 工作区（Scene 移植闭包里的 `com.osplus.tools` 层）与《代码盘点》清单，
**实现全部在 3.0.0 中用 Kotlin 重写**，只依赖系统公开命令与公开 sysfs 节点
（`pm suspend` / `pm disable-user` / `cmd package compile` / `power_supply` / `cpufreq` / `zram` …）。
`port/` 中来自第三方闭源应用反编译的代码（`a.*`、`com.omarea.*` 及其直接移植件）**一行都没有使用**，因此以下内容不进入 3.0.0：

- **KrScript 脚本引擎 / 在线模块市场 / Magisk 模块管理 / 文件管理（含磁盘树图）/ 快传 / 自动点击 / 场景自动化（无障碍前台检测、跳过开屏广告）**——均为反编译业务逻辑，没有可独立重写的公开行为规格；
- **`TreemapView`、`FpsChartView` 两个自绘视图**——port 中注明「直接移植自 com.omarea.ui」，不复用；帧率图表沿用 2.x 自研的 `Charts.kt`；
- port 的 View 版页面（`ConsoleFragment` / `AppsFragment` / 各 Fragment）只作为交互参考，Compose + COUI 版重新实现；
  控制台首页的内容已被 2.9.0 的「总览」覆盖，未单独再做一页。

---

## 一、有什么功能

### 页面总览

**统一顶栏**（COUI `TopAppBar`：左侧标题 + 右侧页面动作）+ 底部浮动导航（COUI `NavigationBar`）分
**总览 / 监测 / 调优 / 记录** 四个一级页（2.9.0 起按用户任务切分）；**设置**挂在顶栏右侧。
卡片可下钻到 **内存 / GPU / CPU / 进程 / 性能调度** 五个详情页；调优页另有 3.0.0 新增的
**CPU 高级 / ZRAM 压缩 / 充电控制 / 应用管理 / Dex2Oat / 开机自动套用** 六个功能页，3.1.0 起**系统开关**也在调优 → 系统；
设置页另有 **提权管理 + 诊断与自检**（同组「权限与诊断」）/ **预测性返回 / 悬浮窗管理器** 等三级页。

二级页是盖在一级页之上的**全屏浮层**，支持 **Android 预测性返回**：
从屏幕边缘右滑时，浮层跟手右移、缩角并轻微缩小，下面的一级页实时露出；
手势拖回原位即取消，越过阈值才真正返回。
跟手幅度（位移 / 缩放 / 圆角 / 回弹耗时 / 压暗）在
**设置 → 预测性返回** 里可实时调整，无需重启。

3.1.0 起界面遵循 [`DESIGN.md`](DESIGN.md) 的「仪表」设计语言（令牌在 `ui/theme/Tokens.kt`，组件在 `ui/components/`）：

| 一级页 | 一句话 |
|---|---|
| **总览** | 设备现在怎么样：健康结论英雄卡 → 快捷操作（清内存 / 清交换 / 记录帧率 / 悬浮监视器）→ 2×2 关键指标（CPU / GPU / 内存仪表 + 帧率迷你折线）→ 电池 → 设备概况 |
| **监测** | 现在发生了什么（只读）：时间窗分段 → 六条趋势 → 各核心 → 进程 Top 5 → 系统负载 → 详情入口 → 悬浮监视器 |
| **调优** | 我想调整设备表现：提权状态条 → 调优预设 → 处理器 / 内存 / 电源与充电 / 应用 / 系统 五个区块，每行带风险分级；中高风险写入走确认面板并回读 |
| **记录** | 刚才发生了什么：帧率会话（FPS v2 实时卡、14 维报告 + v2 维度、逐帧分析、CSV 导出）、耗电统计、充电统计 |

帧率的采集方法与指标口径见 [`docs/FPS-v2.md`](docs/FPS-v2.md)。

> 下表「各页能力」中的「概览 / 性能 / 帧率 / 电源」是 2.8 时代的页名，能力在 2.9.0 已按上表重新归入四个一级页，内容仍然有效。

### 各页能力

| 页面 | 能做什么 | 数据来源 |
|---|---|---|
| **概览** | 健康结论条按权限 / SoC 结温 / 电池温度 / 内存四项判据给出「算不算正常」；CPU / GPU / 内存用**圆环**表达水位（名称、百分比、说明行全收在环心）；第四格是**帧率折线**——一个瞬时百分比会把「稳定 60 帧」和「在 60 与 30 之间来回跳」画成同一个数字。四个动作（清理内存 / 清理交换 / 记录帧率 / 设置）收在顶栏右侧，滚到哪都够得着 | `/proc`、`/sys` |
| **性能** | 进程摘要置顶（点进进程管理）；**5 秒 / 1 分 / 5 分 / 30 分**时间窗分段控件；CPU 总占用、内存、GPU 频率、整机功耗、实时帧率、电池温度六条趋势；每核占用与频率柱状图；调优入口（CPU / GPU / ZRAM / 性能调度，右侧显示当前状态） | `/proc`、`/sys` |
| **帧率** | **系统级帧率**（显示控制器实测，切到别的应用也有效）与**本应用帧率**并列显示；平均 / 最大帧耗时与卡顿计数；**30 秒 / 1 / 5 / 10 分钟 / 全部**分析窗口；**录制期间每秒留档**每核占用与频率、GPU、内存、功耗、温度；**历史会话列表**（SQLite 持久化，杀进程不丢，可录完整局游戏再回头分析）；**一键导出 CSV**；**跨应用实时监视** | `Choreographer`、drm sysfs |
| **电源** | **耗电统计（录制式）**：手动开始 / 结束，每秒采电量、电压、温度、电流，画**真实时间轴**电量曲线，算平均功耗与理论续航，按应用拆分耗电明细（曲线 / 列表双视图，顶栏可复制、删除本次记录）；**充电统计**：功耗与温度折线、电压 / 电流 / 功率 / 容量 / 循环次数 | `BatteryManager`、`UsageStatsManager`、`power_supply` |
| **内存详情** | 占用率与 SWAP 累积曲线；内存明细；**ZRAM 容量调整**（需先开「允许调整」闸门；0~8 GB，0 = 关闭交换分区）；swappiness 调节 | `/proc/meminfo`、`/proc/swaps`、`zram*` |
| **GPU 详情** | 频率 / 负载曲线；型号、当前频率、调速器、可用频率表；**调速器切换**；频率上限调节 | `kgsl-3d0` sysfs |
| **CPU 详情** | 总占用与每核柱状图；核心簇频率与量程；**调速器切换**；按核心选择目标后以**挡位**锁定频率（含调频策略组影响范围提示与写入回读校验） | `cpufreq` sysfs |
| **进程详情** | 全量进程列表（图标 / CPU% / 常驻内存 / 用户 / 状态），按 CPU 或内存排序，强制停止与结束进程 | root `top -b -n 1` |
| **性能调度** | 接管 **Uperf Game Turbo** 与 **A-SOUL Games Optimization**：电源档位切换（省电 / 均衡 / 性能 / 极速 / 自动 / 疯狂）、分应用模式规则增删改、A-SOUL 运行模式与分游戏亲和、两个守护进程重启 | 模块自身配置文件 |
| **系统开关** | `settings get/put` 类开关：显示点按操作 / 指针位置 / 强制 GPU 渲染 / 自由窗口 / 强制可调整大小 / 网络 ADB；**动画速度**三档（0.5x~2x，分别写过渡 / 窗口 / 动画时长三个缩放值）；**隐藏状态栏图标**多选 | `settings` 命令 |
| **提权管理** | Root 授权状态、**能力速查**（逐节点列出「可读 / 被拒 / 不存在」）、**探测明细**、重新探测 | `su` |
| **设置** | 主题（跟随系统 / 浅色 / 深色）与壁纸取色；功率校准（电流倍率 / 串联双电芯）；实时采样开关与间隔；**实时任务通知**（呈现方式 + 9 项显示配置 + 后台保活锚点）；Root / 使用情况访问 / 悬浮窗 / 通知权限；设备与内核信息 | — |

### 实时采样规格

- 采样间隔 **1 秒**；趋势累积保留 **1800 条（30 分钟）**，超出按滚动窗口丢弃最早一条
- 时间窗只影响**绘制范围**，不改变采样与留存策略；绘制统一降采样到 **60 个槽位**
- CPU 占用率由 `/proc/stat` 相邻两次采样求差；每核柱状图柱高 = 占用率、柱顶 = 当前频率
- 三处实时读数（抽屉置顶卡片 / 状态栏芯片 / 悬浮窗）统一按 **1 秒**刷新
- 帧率记录走 **SQLite 双表**（`session` + `history`），不受 1800 条内存上限约束

---

## 二、可以做什么

### 看

- **一眼判断设备是否正常**：概览页健康结论条把权限缺失、SoC 结温、电池温度、内存吃紧四项合成一句话
- **追某个指标的历史走势**：性能页切换 5 秒 ~ 30 分时间窗；长窗口看趋势，短窗口看抖动
- **定位谁在吃资源**：性能页进程摘要 → 进程管理，按 CPU 或内存排序
- **确认游戏 / 应用的流畅度**：帧率页开录制，跨应用切出去也能持续采集；录完回到列表按次回看

### 调

| 想做的事 | 入口 | 实测限制 |
|---|---|---|
| 锁 CPU 频率 | CPU 详情 → 选核心 → 选挡位 | 本机 `policy6`（大核 6,7）**生效**；`policy0`（0-5）被内核静默忽略，界面会明确报「未生效」 |
| 换 CPU / GPU 调速器 | CPU / GPU 详情 | 选项**从设备读取**（`available_governors`），不硬编码 |
| 限 GPU 频率上限 | GPU 详情 | 生效，带回读校验 |
| 调 ZRAM 容量 / swappiness | 内存详情 | ZRAM 默认**上锁**，需先开「允许调整」；0 = 关闭交换分区 |
| 改系统开关 / 动画速度 | 系统开关 | 写入 `settings` 成功即回读一致；但**部分开关 ColorOS 不响应**（见「已知限制」第 9 条） |
| 改 Uperf / A-SOUL 策略 | 调优 → 性能调度 | 只读写模块自己的配置文件，不替代模块 |
| 一键省电 / 均衡 / 性能（3.0.0） | 调优页顶部「调优预设」 | 按簇改上下限、保留调速器；被温控 / 厂商调度覆盖时日志标 ✗ |
| 下线核心 / 改 CPUSET / 换 I/O 调度（3.0.0） | 调优 → CPU 高级 | 高风险；CPU0 不可下线 |
| 换 ZRAM 压缩算法（3.0.0） | 调优 → ZRAM 压缩 | 需重建交换分区；受 ZRAM 调整闸门约束 |
| 限充电电流 / 暂停充电 / 电量上限 / 温度降流（3.0.0） | 调优 → 充电控制 | 节点因机型而异，读不到的能力不显示控件；守护只在进程存活时生效 |
| 冻结 / 解冻应用、编译应用（3.0.0） | 调优 → 应用管理 / Dex2Oat | 挂起或停用二选一；受保护应用拒绝冻结 |
| 重启后保持调优（3.0.0） | 调优 → 开机自动套用 | 只重放「全部回读成功」过的配置 |

### 记

- **帧率留档**：帧率页开录 → 每秒同步留档每核占用与频率、GPU、内存、功耗、温度 → **落 SQLite**（重启可回看）→ **导出 CSV**（写入「下载 / OSPlus /」，无需存储权限）
- **耗电留档**：电源 → 耗电统计 → 开始录制 → 停止后看整段电量曲线、平均功耗、理论续航、按应用拆分的耗电明细 → 顶栏**复制**成可粘贴文本
- **跨应用监视**：设置里选呈现方式——**实时任务通知**（通知抽屉置顶卡片 + 状态栏芯片，无需权限）或**悬浮窗**（需悬浮窗权限）

### 清

- **清理物理内存**：概览页扫把按钮 → `sync; echo 3 > /proc/sys/vm/drop_caches`，清理前后各读一次 `/proc/meminfo` 求差，用真实数字回报释放量
- **清理交换分区**：逐设备 `swapoff` → `swapon`，把 swap 里的页换回物理内存后重建

---

## 三、重点代码

### 1. 一次 root 命令采集全部受限节点

Android 12+ 的 SELinux **不允许普通应用读取** `/proc/stat`、`/proc/swaps`、
`/sys/class/power_supply/battery/*`、`kgsl-3d0/*` 等节点。每秒为每个节点各起一次 `su` 不可接受，
因此把一秒内需要的全部节点合并成**一次**命令，用分隔符切分结果。

```kotlin
private const val SEP = "@@OSPLUS@@"
val script = buildString {
    appendLine("cat /proc/stat 2>/dev/null");   appendLine("echo '$SEP'")
    appendLine("cat /proc/meminfo 2>/dev/null"); appendLine("echo '$SEP'")
    // …其余节点
}
val parts = Shell.run(script, root = true).stdout.split(SEP)
```

### 2. `Shell` 的两条铁律

**必须有超时。** 真机抓到一条 `su -c <采样脚本>` 存活 **1 分 33 秒**，而 `waitFor()` 是阻塞的，
采样循环会永远停在原地、**不会自愈**——外部表现与「被冻结」几乎一样，极难定位。

```kotlin
private const val COMMAND_TIMEOUT_MS = 5_000L
if (!process.waitFor(COMMAND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
    process.destroyForcibly()
    return@runCatching CommandResult(false, "", "命令超时，已强制结束", -1)
}
```

**stdout / stderr 必须并发读，且读流体自己吞异常。** 串行读会在另一个管道被写满（约 64 KB）时
互相死锁；而超时分支 `destroyForcibly()` 关掉管道后，挂起的 `readText()` 会抛 IOException ——
它作为 `async` 子协程失败会**沿 Job 层级取消父协程、绕过外层 `runCatching`**，
最终把应用打崩（真机复现过 `APP CRASH`，堆栈停在 `Shell$run$2$1$stdout$1.invokeSuspend`）。

```kotlin
val stdout = async(Dispatchers.IO) {
    runCatching { process.inputStream.bufferedReader().readText() }.getOrDefault("")
}
```

> 规则：`async` / `launch` 的异常不受外层 `runCatching` 保护——要么让子协程永不失败，要么用 `supervisorScope`。

### 3. sysfs 的存在性判据：只能靠「try-read」

**本项目踩过最多次的一个坑，三种写法全部失效。**

`File.exists()`、`File.listFiles()`、shell 的 `[ -e ]` **都依赖 stat 父目录**，
而 Android 12+ SELinux 对厂商 sysfs 拒的正是**目录遍历**——于是三者一律返回
`false` / `null` / 恒假，节点被静默跳过，界面只显示「不可读」且**全程不报错**。

| 写法 | 失效场景 | 症状 |
|---|---|---|
| `File.exists()` | `power_supply` 下的容量节点 | 电池能量恒显示 0.0 Wh |
| `File.listFiles()` | `/sys/block`（列 zram 设备） | ZRAM 恒显示「未启用」，调整功能整体不可用 |
| `[ -e ]` | `/sys/class/drm/card0-sde-crtc-*/measured_fps` | 符号链接本身可读，但 target 不可达 → 判为「不存在」→ 整条 sysfs 链路被跳过 |

正确判据只有一个：**直接尝试读，能否解析出合法值交给 Kotlin 侧裁决**。
`[ -L ]` 也不行——它只证明链接在，不证明目标可读。

```kotlin
// ✗ 错误：`[ -e ]` 在 SELinux 拒绝父目录时恒假
append("if [ -e '$path' ]; then cat '$path'; fi; ")

// ✓ 正确：直接读，报错与「格式不认识」走同一条解析路径
append("printf 'P|%s|' '$path'; cat '$path' 2>&1 | head -1; ")
```

见 `Shell.readNode`、`SystemProbe`、`SysFpsDataSource.probeSysfs`。

### 4. 帧率兜底必须加物理合理性闸门

`service call SurfaceFlinger 1013` 这个 code **不是稳定 ABI**，Android 11+ 多数机型已失效——
返回的 8 位十六进制**不是帧计数**。不加判断直接差分，会把毫无物理意义的数字当帧率写进数据库：
本机实测同一段**静止画面**连续读出 **119.9 → 7.1 → 1.5**。

与其把垃圾值喂给图表（比显示「不可读」更糟——用户会拿它去分析卡顿），不如做物理约束：

```kotlin
private const val MAX_PLAUSIBLE_FPS = 200f      // 面板最高 165Hz，留 1.2 倍余量
private const val MIN_FRAME_INTERVAL_MS = 5f    // 120Hz ≈ 8.3ms，取 5ms 为硬下限

if (fps <= 0f || fps > MAX_PLAUSIBLE_FPS) return null   // 不可信 → 判定「不可读」
```

注意**不要**因此把整条兜底通道置为不可用——返回格式是能解析的，只是数值不可信，
关掉会让通道被永久废弃，而真实原因可能只是这一次窗口异常。

### 5. 功耗：`charge_counter` 滑动窗口求导

本机 `current_now` 单位为 mA 且空闲时恒为 0，直接换算得到 0 mW。改用 `charge_counter`（µAh）
做 **5 秒滑动窗口**求导——该节点更新粒度较粗，单次 1 秒差分经常为 0，拉长窗口才有稳定信号。

```kotlin
val dUah = (tick.chargeCounterUah - first.second).toFloat()
val currentUa = abs(dUah * 3600f / spanSec)
if (currentUa > 1_000f && tick.voltageMv > 0f) {
    lastPowerMw = tick.voltageMv * currentUa / 1_000_000f   // P = U × I
}
// 窗口未成熟时沿用上次结果，避免曲线在 0 与真值之间跳变
```

### 6. 温度：`thermal_zone` 编号没有语义

**不能用 `thermal_zone0` 当 SoC 结温。** 编号由内核设备树**注册顺序**决定，与物理位置无关。
本机（SM8750）实测 30+ 个 zone，`thermal_zone0` 是 `aoss-0`（Always-On 子系统，
读数偏低 3~4℃）；真正 CPU 结温是 `cpuss-0-0` / `cpu-0-N-M-K`，GPU 是 `gpuss-*`。

因此按 `type` 字符串**语义打分**选取，而不是按编号：

```kotlin
cpuss* = 100 > soc* = 95 > cpu-N-M-K = 60 + 簇号×5 > gpuss* = 40（兜底）
显式排除 aoss / vbat / bcl / camera / video / mdmss / pm*
```

修正后概览页 CPU 温度由 41℃ 变为 46~48℃，与真机发热体感一致。

### 7. 电池能量：必须用 `getLongProperty`

`BATTERY_PROPERTY_ENERGY_COUNTER` 以 **nWh** 为单位、API 21+ 可用，是系统侧唯一「直接测量」的能量读数。
但 28 Wh 折合 2.8e10 nWh —— 用 `getIntProperty` 会**溢出**拿到垃圾值。

```kotlin
val nWh = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)  // 不是 getIntProperty
val remainWh = nWh / 1_000_000_000f
val fullWh = remainWh * 100f / levelPercent        // 反推额定能量，口径与厂商一致
```

容量节点 `charge_full` / `charge_full_design` 的 raw **本身就是 µAh**，不要再除 1000。
验证方法：算出来的容量必须与机型标称值对得上（本机实测 5920 mAh），差 1000 倍就是单位错。

### 8. 所有内核写入都带回读校验

频率 / 调速器节点常被厂商策略接管，`echo` 正常返回但值不变。不校验就会出现
「拖了滑块却什么都没发生」的静默失败。

```kotlin
Shell.writeNode(path, target)
if (Shell.readNode(path)?.trim() == target) return true   // 回读一致才算生效
// 不一致时界面明确报「未生效：请求 X，内核回读仍为 Y」
```

调速器列表必须来自 `available_governors`，CPU 频率挡位必须来自 `scaling_available_frequencies`
—— 硬编码会造出「点了必然失败」的假选项。

### 9. 悬浮窗：窗口 `alpha` 恒为 1，视觉透明度交给 `View.alpha`

Android 12 起，`TYPE_APPLICATION_OVERLAY` 窗口若 `LayoutParams.alpha <= 0.8`
（`getMaximumObscuringOpacityForTouch()`），会被判定为「遮挡不足」，
**系统不再向它投递触摸事件** —— 悬浮窗变成只显示、不可交互。

```kotlin
params.alpha = 1f          // 输入层面永远是「足够遮挡」的触摸目标
overlayView.alpha = value  // 透明度只影响绘制，不影响输入分发
```

### 10. 保活锚点：1×1 不可见窗口顶住厂商冻结

ColorOS 会在应用退到后台约 5~10 秒后**用内核 cgroup freezer 冻结整个进程**，
前台服务不足以豁免、Root 也无法阻止（冻结期间进程执行不了任何代码）。
冻结框架的目标是**后台应用**——持有可见窗口的进程不属于后台。

```kotlin
WindowManager.LayoutParams(
    1, 1, TYPE_APPLICATION_OVERLAY,
    FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE or FLAG_NOT_TOUCH_MODAL,
    PixelFormat.TRANSLUCENT,
).apply { gravity = TOP or START; x = 0; y = 0; alpha = 1f }   // alpha 必须是 1.0
```

实测（60 秒后台 ×3 次）：无锚点 `T+6s` 起 `cgroup.freeze=1`、CPU 增量归零；
有锚点全程 `freeze=0`、CPU 持续增长、后台通知刷新 97 条 / 60 秒。
**息屏后仍会冻结**（窗口不再「可见」），亮屏自动恢复。

### 11. 真实时间轴的折线图

电量曲线的 X 轴按**毫秒比例映射**，不是把采样点均匀铺满整幅宽度——
等距铺满时录 1 分钟与录 10 分钟的曲线长得一模一样，斜率失去意义，
而这一页要回答的恰恰是「电量掉得快还是慢」。

```kotlin
fun xOf(ms: Long) = plotLeft + plotW * (ms / xMaxMs).coerceIn(0f, 1f)

fun autoXMaxMs(durationMs: Long): Long {          // 0~10 分钟起步
    val base = 10 * 60_000L
    if (durationMs <= base) return base
    return ((durationMs / 5 / 60_000L) + 1) * 5 * 60_000L   // 超出按 5 分钟向上取整
}
```

实测：录 104 条 / 1m47s 时曲线只占最左约 **13%** 宽度，X 轴刻度 `0:00 / 5:00 / 10:00`。

### 12. 通知提升：`MetricStyle` 的引入级别是 API 37

`api-versions.xml` 记为 `since="37.0"`。用 `BAKLAVA`(36) 门控在 Android 16 上会引用不存在的类
（`NoClassDefFoundError`，直接崩前台服务）。另外**官方明确 promoted 通知不得携带
`customContentView`（RemoteViews）**，因此提升分支与回退分支**绝不能复用同一个 `Notification.Builder`**
——否则会产出「既声明提升、又带自定义视图」的通知，被系统直接丢弃。

```kotlin
if (SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {   // 37，不是 BAKLAVA(36)
    runCatching { /* MetricStyle 提升分支，独立 Builder */ }
        .getOrElse { /* 退回 RemoteViews 卡片，另起一个 Builder */ }
}
```

### 13. 录制状态必须放在单例，不能放 ViewModel

Compose 的 `onDispose` 在**切换标签页**时同样会触发，早期把「停止录制」写在里面，
结果变成「一切到别的页面，记录就断了」。而录制要跨页面存活、还要能在应用退到后台后继续，
ViewModel 随 Activity 销毁而清理——因此 `FpsRecorder` / `PowerRecorder` 都做成单例，
页面只读不写，两边读写同一个 `StateFlow`。

### 14. 录制：先建会话，再开开关

`startFpsRecording` 曾经先调 `FpsRecorder.startRecording()`（**同步**置 `recording = true`），
再异步 `createSession`。但采样循环每秒都在跑，看到 `recording = true` 就立刻 `addSample`，
而此时 `activeSessionId` 还是 -1 → 被 `sessionId <= 0` 静默丢弃。

实测后果：一段 9.6 秒的记录**只落 5 条**（前 4 秒全丢），而内存里的 `_fpsRecords` 是完整的
——表现为「本次看得到、重启后少一截」，极难归因。

```kotlin
// ✓ 正确顺序：先在 IO 上建好会话并落定 id，再开开关
val sid = withContext(Dispatchers.IO) { fpsStore.createSession(pkg) }
activeSessionId = sid
if (sid > 0L) {
    closeFpsSession()
    FpsRecorder.startRecording()   // 建会话失败时拒绝开录，不然会录一段永不落库的数据
}
```

修复后同样时长落 **10 条**，`sample_count` 与实际条数完全一致。

### 15. 内存态 vs 持久化态：UI 只能有**一个**下游数据源

帧率页同时存在两套数据：内存的 `records`（实时）与 SQLite 读出的 `viewingSamples`（历史会话）。
早期只有双轴图做了历史切换，其余 8 处图表（帧率曲线 / 帧耗时 / CPU / GPU / 内存 / 功耗 /
记录汇总 / 各核心占用）**全部写死读内存的 `windowed`**；而整个图表区是否渲染，
又只判 `records.isEmpty()`。

结果是重启后打开历史会话：双轴图有数据、其余图全空，甚至整个图表区被判成空状态、
显示「开启开始记录后…」的提示 —— 正是「重启后记录无法查看」的直接原因。

```kotlin
// 页面顶部定义统一下游数据集，所有图表一律引用它
val src = if (viewingSamples.isNotEmpty()) viewingSamples else windowed
val viewing = viewingSamples.isNotEmpty()
// 空状态判据必须同时看两边
} else if (records.isEmpty() && viewingSamples.isEmpty()) {
```

> 教训：两套数据源混用时，UI 里每处引用都要问一遍「这里该是哪一个」。
> 漏几处就会表现为「一半有数据一半空」，比全空更难排查。

### 16. COUI-Kit：换装与适配（3.0.0）

> 2.x 的液态玻璃适配经验（空 backdrop 补底色、`isInteractive` 不拦截点击、动作组胶囊跟随）随组件一起退役，
> 记录保留在 Git 历史（2.9.0 的本节）。

**栏位采样交给 COUI Scaffold**。2.x 最大的坑是 Kyant `LayerBackdrop`：同一实例被两处绑定、
或底栏位于自己采样的录制子树内，都会让 RenderNode 树自引用，RenderThread 栈溢出直接 SIGSEGV。
COUI `Scaffold` 录制「正文视口 + containerColor」，只把源提供给 `topBar` / `bottomBar` / `floatingActionButton`
槽位，**正文子树拿不到默认源**——结构上就不会出现「组件采样自身」，根布局里不再有任何手工 backdrop。

**一级页与浮层各一个 Scaffold**。预测性返回要求一级页常驻底层（让开时不露底），
所以底层是一级页 Scaffold（顶栏 + 浮动底栏），浮层是另一个只带顶栏的 Scaffold，
外层 `graphicsLayer` 只做变换；进度仍在 lambda 内读取（§17.2）。

**正文 Padding 下发**。COUI 栏位是浮动的、高度实测；Scaffold 返回的 Padding 经
`LocalScaffoldPadding` 传给 `bottomBarContentPadding()`，所有页面的 LazyColumn 不需要改动就能让出顶栏与底栏。

**COUI 没有的组件用 COUI 的语言补齐**：

| 需要 | 做法 |
|---|---|
| 页内按钮 `OsButton` | `CouiCapsuleShape` + 强调色浅底 / 实心 + `couiButtonFeedback`（缩放 + 压暗）；禁用态组件自己拦截点击 |
| 数据卡片 `OsCard` | `CouiShape(20.dp, 3f)` 平滑圆角，无投影无描边（与 Group 卡片同一曲率） |
| 页内分段控件 `SegmentedTabs` | COUI 的 `ChipTabRow` 是浮动材质、需要独立采样源，嵌在 LazyColumn 条目里成本过高；改用胶囊轨道 + 动画选中块 |
| 文字 / 图标 | 与 Miuix 同签名的 `Text` / `Icon`，颜色缺省读 `LocalCouiContentColor`，放进 COUI 插槽自动跟随组件配色 |
| Group 与数据卡片对齐 | COUI `Group` 自带 16dp 外边距，页面统一 14dp；`bleedHorizontal` 向两侧各撑 2dp |

**浮动组件需要 API 34**：底栏、顶栏按钮、FAB、ChipTab 的 renderer 用 RuntimeShader 创建，
minSdk 36 满足门槛；底栏 renderer 仍包在 `runCatching` 里，创建失败（图形后端不支持）时退回普通底栏。

---

### 17. 预测性返回：**用 `PredictiveBackHandler`，别用 `NavigationBackHandler`**

**背景**：Android 13 引入「预测性返回桌面」，Android 14 扩展到应用内。开启后，
从屏幕边缘右滑的过程中系统要**提前展示**将要返回的上一页；手势未完成时用户
能看到那一页正从左侧回来，也可以把手指拖回去取消。前提是 Manifest 里
`android:enableOnBackInvokedCallback="true"`——本工程从 2.5.0 起就已置位。

#### 17.1 致命弯路：`NavigationBackHandler` 会**抑制系统动画**

2.8.0 初版用的是 `androidx.navigationevent.compose.NavigationBackHandler`，
理由是它「也能拿到进度」（`state.transitionState.latestEvent.progress`）。
**这条路是错的，而且症状极具迷惑性**：代码逻辑全对、日志里 `progress` 从
0.33 平滑递增到 0.45、`onBackCompleted` 也正常触发，**但屏幕上纹丝不动**。

两个叠加的原因：

1. **它会顶掉系统动画。** 官方文档明确写明：应用一旦注册了
   `PRIORITY_DEFAULT` / `PRIORITY_OVERLAY` 的返回回调，
   **系统自己的预测性返回动画就不会再播**，必须由应用自己画完全过程。
   `NavigationBackHandler` 注册的正是默认优先级。
2. **它不是动画 API，进度不好接。** 用它驱动 `graphicsLayer` 时极易踩
   「状态读取没触发 layer 失效」的坑（见 17.2），结果就是既没有系统动画、
   也没有自绘动画，只剩松手瞬间的跳变。

官方给 Compose **动画**场景准备的 API 是
`androidx.activity.compose.PredictiveBackHandler`
（依赖 `androidx.activity:activity-compose:1.8.0+`，本工程 1.13.0）：

```kotlin
PredictiveBackHandler(enabled = isBackEnabled) { progressFlow ->
    try {
        progressFlow.collect { backEvent ->
            state.progress = backEvent.progress      // 跟手进度 0f~1f
            state.touch = Offset(backEvent.touchX, backEvent.touchY)
        }
        onBack()                                     // Flow 正常结束 = 确认返回
    } catch (e: CancellationException) {
        state.isInProgress = false                   // 手势取消 → 回弹
        throw e
    }
}
```

`BackEventCompat` 提供的字段：

| 字段 | 含义 |
|---|---|
| `progress` | 0f ~ 1f，手势越过阈值的比例 |
| `touchX` / `touchY` | 手指屏幕坐标，可驱动「返回箭头跟手」 |
| `swipeEdge` | `EDGE_LEFT` / `EDGE_RIGHT` / `EDGE_NONE` |

#### 17.2 致命弯路二：`progress` 读在组合体里 = 屏幕不刷新

```kotlin
// ❌ 错误：只在组合那一刻取值一次，手势期间永不变化
val backProgress = backState.progress
Box(Modifier.graphicsLayer { translationX = backProgress * w })

// ✅ 正确：在 lambda 内部读，lambda 每次重绘都执行，读到的永远是最新值
Box(Modifier.graphicsLayer {
    val p = backState.progress
    translationX = p * w
})
```

`graphicsLayer` 的 lambda 在**绘制阶段**执行，在里面读 snapshot 状态会让 layer
正确失效并重绘；写在**组合函数体**里则只是个静态快照。这一条是「日志有进度、
屏幕没反应」的根因，排查时优先查它。

> 注：`snapshotFlow` 收尾动画用 `Animatable` 把进度平滑推回 0；
> 手势中则直接吃 `backEvent.progress`（零延迟跟手）。
> 两条写入路径必须**互斥**，否则收尾动画会把实时值往回拽，表现为跟手迟滞。
> 另外 `Animatable.stop()` 是 `suspend` 函数，不能在非协程回调里调。

#### 17.3 两级页面必须分层，否则让开时露底

改造前 `screenKey = route ?: tabKey(rootTab)`，一级页与二级页是**同一个插槽的两个状态**。
覆盖层让开时底下一片空白（`PageBackground` 也被一起移走了），接预测性返回必然穿帮。

修法是把层级拆开：

```
Box
├── 底层：一级页（常驻，永不卸载）  ← 手势让开时用户看到的就是它
│   ├── PageBackground
│   ├── RootTopBar
│   ├── AnimatedContent(rootTab)  ← 一级页自己的切页动画
│   └── LiquidBottomBar           ← 属于这一层，随浮层让开同步淡入
└── 上层：路由浮层（route != null 时才存在）
    ├── PageBackground
    ├── OsTopBar(带返回箭头)
    └── AnimatedContent(screenKey)
```

浮层的跟手变换全在 `graphicsLayer` 里，不触发重组，也不影响子内容布局：

```kotlin
translationX = p * screenWidthPx * 0.32f             // 屏幕宽 32%
scaleX = scaleY = 1f - p * 0.06f                      // 轻微缩小，给底层露出感
shape = RoundedCornerShape(28.dp * p)                 // 圆角随进度长出来
clip = p > 0.001f                                     // 静止态不裁，四角保持完整
alpha = 1f - p * 0.12f                                // 轻微压暗，强化被推走的层次
```

位移基准用 `LocalConfiguration.screenWidthDp` 换算，**不要读 Layout 尺寸**——
后者首帧拿不到，第一次手势位移会是 0。

#### 17.4 `isBackEnabled = false` 不是「禁用返回」

它表示「本处理器不接管」，系统会把这次手势回落给默认行为——在一级页边缘右滑时，
正是靠它拿到**预测性返回桌面**。所以判据写
`route != null || rootTab != RootTab.Overview`，而不是无条件 true。

**顶栏返回按钮与手势共用同一条路径**：两者都调用同一个 `popRoute()`，
不会出现「按钮返回有动画、手势返回没有」这类不一致。

#### 17.5 国产 ROM 有一道私有总闸（重要）

一加 / ColorOS 上实测「代码全对但没有任何预测性返回」时，**先查这个**：

```bash
adb shell settings get secure oplus_third_part_apps_predictive_back   # 出厂默认 0
adb shell settings put secure oplus_third_part_apps_predictive_back 1 # 开启后重启应用
```

它**不是 Manifest 能控制的**，是 ROM 层的用户设置。关着时系统**完全不给第三方应用
下发手势事件**，`PredictiveBackHandler` 一个事件都收不到。同一个坑也存在于
HyperOS / OriginOS 等国产 ROM（开关名不同），换机型时先 `settings list secure`
搜一遍相关关键字，不要先怀疑自己的代码。

#### 17.6 动画幅度做成可调项，而不是硬编码常量

跟手动画的五个幅度**没有客观最优解**——屏幕尺寸、刷新率、个人对「跟手」的容忍度
都会影响观感，拍一个常量只能服务一部分人。因此全部开放到
**设置 → 预测性返回**，可在应用内实时调整：

| 参数 | 默认 | 范围 | 调大的效果 |
| --- | --- | --- | --- |
| 位移比例 | 0.32 | 0~1 | 底层露出更多、更「跟手」 |
| 缩小量 | 0.06 | 0~0.3 | 后退层次更强，超过 0.15 显得夸张 |
| 圆角上限 | 28 dp | 0~64 | 覆盖层四角更圆 |
| 回弹耗时 | 200 ms | 60~800 | 取消后回弹更柔和但偏慢 |
| 压暗量 | 0.12 | 0~0.5 | 被推走的层次感更强 |

两类实现细节值得记：

1. **参数不是常量，所以不能写进 `graphicsLayer` 的闭包捕获**。`graphicsLayer` 的
   lambda 会在每帧重绘时执行，若在里面读一个组合期固定的 `data class` 实例，
   改设置后要等重组才生效。这里在**手势开始时**重读一次偏好并写入 `state.tuning`，
   既保证「改完设置 → 返回 → 滑一次」就是新值，又不会在滑动中途被改设置打断。
2. **输入框用字符串状态托管**，不直接绑 `Float`。直接绑会让「输入 `0.`」这类
   中间态被解析失败吞掉，用户打到一半字就跳变。保存时再 `toFloatOrNull()`，
   解析失败保持原值不动。

---

## 四、工程结构

```
app/src/main/java/com/osplus/tools/
├── MainActivity.kt              # 唯一 Activity，edge-to-edge + 预测性返回 + 请求最高刷新率
├── OsPlusApplication.kt         # 通知渠道；3.0.0 起注册充电守护
├── core/
│   ├── Shell.kt                 # su/sh 执行封装（root 探测缓存、超时、并发读流）+ runLong（长命令）
│   ├── SystemProbe.kt           # 一次 root 命令采集全部受限节点；census() 节点普查
│   ├── CpuDataSource.kt / GpuDataSource.kt / MemDataSource.kt / BatteryDataSource.kt
│   ├── ProcessDataSource.kt / ThreadDataSource.kt / SystemExtrasDataSource.kt
│   ├── SysFpsDataSource.kt      # 系统级帧率（drm measured_fps，四级降级 + 合理性闸门）
│   ├── FpsWatchStore.kt         # 帧率记录持久化：SQLite 双表（session + history）
│   ├── PerfSchedDataSource.kt / SystemTogglesDataSource.kt
│   ├── LiveMetrics.kt / LiveNotif.kt / FpsRecorder.kt / PowerRecorder.kt
│   ├── Privilege*.kt            # 提权（仅 Root）
│   ├── Preferences.kt           # SharedPreferences（含 3.0.0 新功能偏好）
│   │   ── 3.0.0 新增 ──
│   ├── SysfsWriter.kt           # 写入 + 回读校验、选择器节点、try-read 候选
│   ├── TuningExtras.kt          # 风险分级、调优预设、CPU 高级（上下线 / CPUSET）、I/O 调度
│   ├── ZramAdvanced.kt          # ZRAM 压缩算法 / mm_stat / 回写 / 厂商增强交换
│   ├── ChargeControl.kt         # 充电电流上限、暂停充电、电池健康；ChargeGuard 充电守护
│   ├── AppManager.kt            # 冻结（挂起 / 停用）/ 解冻 / 保护名单；Dex2Oat 编译
│   ├── BootApply.kt             # 开机自动套用 + 报告
│   ├── Diagnostics.kt           # 环境探测、节点普查、自检、诊断日志导出
│   └── FpsReport.kt             # 帧率 14 维报告（纯函数）
├── model/Models.kt
├── vm/
│   ├── DeviceViewModel.kt       # 1 秒采样循环 + 累积趋势缓冲 + 2.x 控制入口
│   └── ToolsViewModel.kt        # 3.0.0 新功能（按需读取 + 用户触发写入）
├── ui/
│   ├── OsPlusApp.kt             # 根布局：COUI Scaffold（一级页）+ 路由浮层 Scaffold + 预测性返回
│   ├── theme/                   # Theme（CouiTheme 包装）、OsTokens（从 COUI 主题派生的设计令牌）
│   ├── components/              # CouiComponents（Text/Icon/OsButton/OsSwitch/OsSlider/Pref*）/
│   │                            #   Common / Surfaces / Navigation（顶栏按钮）/ Risk / Charts /
│   │                            #   PredictiveBack / PrivilegeComponents
│   └── screen/                  # Overview / Monitor / Tuning / Records / Fps* / Power* / Settings /
│                                #   SystemToggles / Privilege / PredictiveBack / OverlayManager /
│                                #   详情页 / 性能调度 / ToolScreens（3.0.0 新功能页）
├── service/                     # FpsOverlayService / MonitorOverlayService（悬浮窗）
└── receiver/BootReceiver.kt     # 恢复悬浮窗 + 开机自动套用 + 充电守护

app/src/test/java/com/osplus/tools/
├── DownsampleTest.kt / FpsRecordTest.kt / GpuDataSourceTest.kt
└── V3FeaturesTest.kt            # 3.0.0：14 维报告、预设吸附、CPU 列表、选择器、mm_stat、
                                 #   冻结状态解析、充电单位、节点普查解析（13 项）
```

---

## 五、构建与发布

环境：JDK 17 或 21、Android SDK（platform `android-37.2` + build-tools 37.0.0 + NDK）、
Gradle 9.7.1（已附 wrapper）、AGP 9.4.1、Kotlin 2.4.20、COUI-Kit 17.0.2（Maven Central）。
Rust/Cargo 与 `cargo-ndk` 用于构建 FPS native core；COUI-Kit 17.0.2 要求 `compileSdk 37.1+` 与 AGP ≥ 9.1，本工程使用 API 37 的 minor API level 2。

```bash
# local.properties 写 sdk.dir=<Android SDK 路径>
./gradlew --no-daemon assembleDebug          # 调试包 → app/build/outputs/apk/debug/app-debug.apk
./gradlew --no-daemon testDebugUnitTest      # JVM 单测（9 个测试类 / 65 项；截图测试另跑）
./gradlew --no-daemon assembleRelease        # 发布包（R8 + 资源压缩）
```

- `gradle.properties` 默认 `-Xmx3g`、`workers.max=2`，适合 2 核 / 8 GB 的构建机；本机更强可自行调大。
- release 签名：存在 `~/.android/debug.keystore` 时用它签名（个人设备直接覆盖安装）；不存在则产出未签名包。
  2.x 写死的 `C:/Users/Holmes/...` 路径已移除。
- **在 ARM64 Linux 上构建**：本工程 AGP 9.4.1 默认下载的 aapt2 是 x86_64。可用社区静态编译的 aarch64 aapt2
  （如 [lzhiyong/android-sdk-tools 35.0.2](https://github.com/lzhiyong/android-sdk-tools/releases/tag/35.0.2)），在**用户级** `~/.gradle/gradle.properties` 加
  `android.aapt2FromMavenOverride=<aapt2 路径>`，或对单次构建传 `-Pandroid.aapt2FromMavenOverride=<aapt2 路径>`——不要写进工程的 gradle.properties。
  3.0.0 的调试包即在 aarch64 环境用此方式构建。

> AGP 9 起内置 Kotlin 支持，`org.jetbrains.kotlin.android` 插件必须移除，
> 仅保留 `org.jetbrains.kotlin.plugin.compose`。

**提权方式：仅 Root**

OSPlus 的全部控制功能（CPU 调频、进程管理、性能调度、帧率读取）都需要 Root 身份。
2.2.0 期间曾引入 Shizuku（uid 2000）与 ADB（无线配对 / 电脑脚本 daemon）
两条非 Root 通道，**实测证明在本应用的功能需求下全部失效**：

- CPU 调频节点 `scaling_governor` / `scaling_max_freq` 属主 root、
  SELinux 上下文 `sysfs_devices_system_cpu`，非 root 写入返回 `Permission denied`；
- 性能调度依赖的 `/data/adb/modules`、`/data/adb/naki` 对 shell 身份不可搜索；
- `measured_fps` 是 `Permission denied`、`service call SurfaceFlinger` 是
  `Operation not permitted`。

这是权限模型本身的结果，换任何 daemon 机制都绕不过 SELinux。因此两条通道
连同其依赖（Shizuku SDK、BouncyCastle、Conscrypt、`core/adb/`、`assets/adb/`）
已被整体移除，只保留 Root。

**「shell 拒绝」不等于「应用内拒绝」**：本机 `adb shell` 下没有 `su`（KernelSU 不提供），
用 `adb shell su -c` 探测会得出错误结论。应用内 root（`uid=0 context=u:r:ksu:s0`）
能读到 shell 被拒的节点（如 `kgsl-3d0/gpu_busy_percentage`、`power_supply/battery/*`）。
**判断链路是否正常，只认应用内实测。**

真机核查：

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
# 实时任务通知是否被提升为置顶卡片
adb shell dumpsys notification --noredact | grep -E "PROMOTED|shortCritical"
# 进程是否被系统冻结（1 = 已冻结）
adb shell "cat /sys/fs/cgroup/apps/uid_<uid>/pid_<pid>/cgroup.freeze"
# 拉帧率库（必须用 exec-out，adb shell cat 走 pty 会做 CRLF 转换污染二进制）
adb exec-out "run-as com.osplus.tools cat databases/osplus_fps_watch" > fps.db
```

**发布流程**：每个版本打 tag `vX.Y.Z` + 建 Release（标题 `OSPlus X.Y.Z — <主题>`）+ 附件 `OSPlus-X.Y.Z.apk`。
若本机 `github.com` 不可达而 `api.github.com` 正常，普通 `git push` 会失败，
需改走 Git Data API（`blobs → tree → commit → PATCH ref`），并**在 `gh release create` 之后比对附件 sha256**。

---

## 六、已知限制

1. **需要 Root 才能完整工作**。无 Root 时仅内存与 CPU 频率可读，CPU 占用率、GPU、功耗、
   进程列表、所有控制功能均不可用（界面会给出提示）。
2. **后台实时刷新受厂商冻结策略限制**。ColorOS 会在后台约 5~10 秒后冻结整个进程，
   前台服务不足以豁免、Root 也无法阻止。「保活锚点」可解决亮屏场景（需悬浮窗权限），
   息屏后仍会暂停，亮屏自动恢复。
3. **耗电录制里没有一项是系统直接读出来的**。Android 不提供功耗、按应用耗电量、
   实时前台时长这三类接口，数值分别由「电压 × 电流」「CPU 占用加权」「UsageStats 差分」推算，
   界面已逐项标明来源与局限。无 Root 时平均功耗退化为电量差法，短录制误差可达 ±100%，
   因此录制不足 5 分钟时不给结论。
4. **实时任务通知最多显示 3 项指标**，这是系统 `MetricStyle` 的平台限制；
   字体与列宽由系统模板决定，应用无法调整。
5. **趋势数据是滚动窗口**，上限 1800 条（30 分钟）。需要更长留档请用帧率页的录制功能
   （SQLite 持久化，无条数上限）并导出 CSV。
6. **ZRAM 容量调整会重建交换分区**，正在使用交换区的应用可能出现短暂卡顿。
   需先开启「允许调整」闸门，默认关闭；部分机型内核不允许运行时改小 zram。
7. **性能调度页依赖第三方模块**。Uperf Game Turbo 与 A-SOUL Games Optimization
   均为独立 Magisk 模块，未安装时对应卡片只显示「未检测到模块」。
8. **单核调频在物理上不可实现**。本机 `cpu0..5` 的 `scaling_max_freq` 是同一 inode，
   写任意一个都影响整组，且 `policy0` 的写入被内核静默忽略——界面会明确列出
   调频策略组影响范围并做回读校验，而不是做一个看起来能单核调节的假开关。
9. **部分 `settings` 开关写入成功但系统不响应**。ColorOS 用自有后端接管了悬浮通知、
   深色模式、自动旋转、呼吸灯、显示刷新率这几项——`settings put` 返回成功、回读也一致，
   但**系统行为不变**。这类「能拨但没效果」的开关已从「系统开关」页整体移除
   （2.6.5），宁可不提供，也不给假开关。
10. **系统级帧率是约 0.5 秒窗口的平均值**，界面静止时读数天然是个位数（1~8 FPS），
    属正常现象。判断链路是否正常看「有值 + 随屏幕活动变化」，不看数字大小。
    该值读不到时会退回本应用自身的 `Choreographer` 值，并在界面标明当前用的是哪一路。
11. **预测性返回的跟手动画只在 Android 14（API 34）及以上完整生效**。
    API 33 只提供「预测性返回桌面」与返回完成的终态回调，滑动过程中的进度
    不下发，因此覆盖层不会有跟手位移（返回本身仍然正常）。本机
    （PJZ110 / Android 17）为完整支持。
12. **部分国产 ROM 默认关闭「第三方应用预测性返回」**。一加 / ColorOS 上是
    `secure oplus_third_part_apps_predictive_back`（出厂 0），关着时系统**完全不给
    第三方应用下发手势事件**，应用侧无任何代码可以绕过。需要用户在系统设置里开启，
    或 `settings put secure oplus_third_part_apps_predictive_back 1` 后重启应用。
    详见 §17.5。这是系统级开关，不属于应用缺陷。

13. **（3.0.0）充电控制强依赖机型**。限流、停充节点在不同内核上名称、单位、可写性都不同，
    且厂商充电策略（如 OPLUS 的 votable）可能在下一次插拔时覆盖写入值。读不到的能力不显示控件，
    写入后以回读为准。**充电守护**靠动态注册的电池广播工作，进程被冻结 / 杀死后不再生效——
    需要长期守护请同时开启「实时任务通知」与保活锚点。
14. **（3.0.0）调优预设可能被温控覆盖**。系统温控（thermal-engine / horae）会在高温时改写
    `scaling_max_freq`，日志里该簇会显示 ✗ 与实际回读值，这不是写入失败。
15. **（3.0.0）应用冻结的「已挂起」状态**通过解析 `dumpsys package packages` 获得，
    不同 Android 版本的输出格式若变化，状态标签可能不准（冻结 / 解冻操作本身不受影响）。
16. **（3.0.0）Dex2Oat 全量编译**耗时长、占用额外存储；系统在后续 OTA 或后台优化时可能把编译档位改回 speed-profile。

---

## 七、相关文档

| 文档 | 内容 |
|---|---|
| [`DESIGN.md`](DESIGN.md) | 3.1 设计语言「仪表」：原则、令牌（颜色 / 字阶 / 间距 / 圆角 / 动效）、组件规范、信息架构、页面骨架与视觉验证 |
| [`docs/FPS-v2.md`](docs/FPS-v2.md) | 帧率 v2：v1 的九个问题、SurfaceFlinger 逐帧方法、Android 15+ 层名、降级链、指标口径、已知限制、真机验证清单 |
| [`docs/README.md`](docs/README.md) | （2.x 历史文档）液态玻璃悬浮导航栏的实现记录——3.0.0 已换成 COUI-Kit，仅作参考；实时任务通知的可配置化、通道迁移、后台冻结约束与保活锚点的实测记录仍然有效 |
| [COUI-Kit](https://github.com/ItosEO/COUI-Kit) | 3.0.0 使用的界面组件库（MPL-2.0），组件文档见其 `docs/components/` |

> 2.7.0 起仓库已移除 `dist/`（原为第三方 Magisk 模块的打包交付物，167 个文件，非本工程代码）。
