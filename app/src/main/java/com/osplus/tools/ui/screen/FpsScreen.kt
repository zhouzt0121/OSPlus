package com.osplus.tools.ui.screen

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osplus.tools.core.FpsOverlayState
import com.osplus.tools.core.FpsRecorder
import com.osplus.tools.core.Preferences
import com.osplus.tools.core.Shell
import com.osplus.tools.service.FpsOverlayService
import com.osplus.tools.ui.components.CardTitle
import com.osplus.tools.ui.components.ChartColors
import com.osplus.tools.ui.components.CoreBarsChart
import com.osplus.tools.ui.components.AxisSeries
import com.osplus.tools.ui.components.DualAxisChart
import com.osplus.tools.ui.components.InfoRow
import com.osplus.tools.ui.components.MetricChartCard
import com.osplus.tools.ui.components.NoticeBanner
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.SwitchRow
import com.osplus.tools.ui.components.downsample
import com.osplus.tools.ui.components.frameRateMax
import com.osplus.tools.ui.components.frameRateTicks
import com.osplus.tools.ui.components.panelRefreshHz
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.vm.DeviceViewModel
import kotlinx.coroutines.delay
import com.osplus.tools.ui.components.ActionButton
import com.osplus.tools.ui.components.SegmentedTabs
import com.osplus.tools.ui.components.OsSlider
import com.osplus.tools.ui.components.pageContentPadding
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.Tone

/** 帧率记录的分析窗口 */
private enum class FpsWindow(val label: String, val seconds: Int) {
    S30("30 秒", 30),
    M1("1 分钟", 60),
    M5("5 分钟", 300),
    M10("10 分钟", 600),
    All("全部", 0),
}

/** 双轴图右轴维度定义（显示名 / 颜色 / 取值 / 单位） */
private val RIGHT_DIMS: List<Quad<String, androidx.compose.ui.graphics.Color, (com.osplus.tools.model.FpsRecord) -> Float, String>> = listOf(
    Quad("温度", ChartColors.power, { r -> r.batteryTempC ?: -1f }, "°C"),
    Quad("CPU 负载", ChartColors.cpu, { r -> r.cpuLoad.coerceAtLeast(0f) }, "%"),
    Quad("GPU 负载", ChartColors.gpu, { r -> if (r.gpuLoad >= 0) r.gpuLoad.toFloat() else -1f }, "%"),
    Quad("内存", ChartColors.mem, { r -> r.memUsedPercent }, "%"),
)

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

/** 时间戳 → `MM-dd HH:mm`，用于历史会话列表 */
private fun fmtClock(ms: Long): String =
    if (ms <= 0L) "未知时间" else java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(ms))

/**
 * 把毫秒时长格式化为时钟样式：
 * 不足 1 小时用 `mm:ss`，超过则用 `h:mm:ss`。
 */
private fun fmtElapsed(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/**
 * 帧率会话页签（「记录」一级页的子页签）：记录开关、悬浮窗、多档分析窗口与逐项趋势。
 *
 * 2.9.0 由原 `FpsScreen` 改名而来——它不再是一级页，而是 [RecordsScreen] 的
 * 第一个子页签，因此**不自带标题**（顶栏由根布局统一渲染），
 * 页内也不再有「返回」等一级页语义。
 *
 * 录制期间刻意不绘制图表，避免绘图开销污染正在测量的帧率数据。
 *
 * @param onOpenAnalysis 点会话列表的「分析」时调用，跳转到独立的分析整页
 */
@Composable
fun FpsRecordTab(vm: DeviceViewModel, onOpenAnalysis: () -> Unit = {}) {
    // 面板刷新率上限，作为帧率纵轴的常驻参照（见 Charts.frameRateMax）。
    // 变量名带 Hz 后缀以免遮蔽同名 composable。
    val panelHz = panelRefreshHz()
    val context = LocalContext.current
    val c = osColors()
    val liveSample by FpsRecorder.sample.collectAsStateWithLifecycle()
    val records by vm.fpsRecords.collectAsStateWithLifecycle()
    val recording by vm.fpsRecording.collectAsStateWithLifecycle()
    val exportPath by vm.lastExportPath.collectAsStateWithLifecycle()
    val coreIndexes by vm.coreIndexes.collectAsStateWithLifecycle()

    // 开关状态取服务真实运行状态，而不是偏好值——否则应用被强停后
    // 开关会显示「开启」但服务已死，用户一点反而把它关掉
    val overlayRunning by vm.overlayRunning.collectAsStateWithLifecycle()
    val overlayAlpha by vm.overlayAlpha.collectAsStateWithLifecycle()
    // 与监测页一致：从系统设置授予悬浮窗权限返回后要重读
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        overlayGranted = Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    var window by rememberSaveable { mutableIntStateOf(1) }

    // FPS v2：实时帧率直接读管线状态（数据源 / 前台包 / 图层 / 刷新率 / 最近一秒）。
    // 不再有「系统级读不到就退回本应用帧率」的隐式回退：应用静止时显示「无新帧」，
    // OSPlus 自身帧率只在实时卡里作为对照单列一行。
    val fpsLive by vm.fpsLive.collectAsStateWithLifecycle()
    val liveReading = fpsLiveReading(fpsLive, System.currentTimeMillis())
    val liveAppName = remember(fpsLive.pkg) { vm.appLabel(fpsLive.pkg) }
    val sessions by vm.fpsSessions.collectAsStateWithLifecycle()
    val viewingId by vm.viewingSessionId.collectAsStateWithLifecycle()
    val viewingSamples by vm.viewingSamples.collectAsStateWithLifecycle()
    // 双轴图右轴维度：0=温度 1=CPU负载 2=GPU负载 3=内存
    var rightDim by rememberSaveable { mutableIntStateOf(0) }

    // 页面可见时才采系统级帧率——它靠 shell 读 sysfs，每秒一次进程开销不小
    DisposableEffect(Unit) {
        vm.setSysFpsWanted(true)
        onDispose { vm.setSysFpsWanted(false) }
    }
    LaunchedEffect(Unit) { vm.refreshFpsSessions() }

    // 注意：这里**不能**在 onDispose 里停止录制。
    // 切到其他页面 / 其他应用都会让本 Composable 离开组合，
    // 那样会导致「一离开本页记录就断」——录制状态由 ViewModel 持有，
    // 只应在用户显式关闭开关时停止。

    val selected = FpsWindow.entries[window]
    val windowed = remember(records, selected) {
        if (selected.seconds == 0) {
            records
        } else {
            val cutoff = System.currentTimeMillis() - selected.seconds * 1000L
            records.filter { it.timeMs >= cutoff }
        }
    }
    val latest = records.lastOrNull()

    // **当前要展示的数据集**：查看历史会话时是历史采样，否则是实时窗口。
    //
    // 这里刻意做成一个统一下游数据源，而不是让每张图各自判断 —— 之前只有
    // 双轴图做了 `if (viewingSamples.isNotEmpty())` 的切换，其余图表
    // （帧率曲线 / 帧耗时 / CPU / GPU / 内存 / 功耗 / 记录汇总）全都直接读
    // `windowed`。结果是重启后打开历史会话：双轴图有数据、下面一堆图全是空的，
    // 而且整个图表区还会被 `records.isEmpty()` 判成空状态根本不渲染。
    val src = if (viewingSamples.isNotEmpty()) viewingSamples else windowed
    val viewing = viewingSamples.isNotEmpty()

    // 记录时长 = 最新一条与首条的时间差。
    // 录制中必须用「当前时刻」而不是「最后一条的时间戳」来算，
    // 否则每秒才前进一格、且中间停顿无法体现；配合下面的一秒心跳，
    // 时长会在开始记录后立刻开始连续增长。
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(recording) {
        while (recording) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }
    // 时长统计跟着当前数据集走：看历史时算的是那一段的时长，
    // 而不是空的内存列表（那样会一直显示 00:00）。
    val elapsedMs = src.firstOrNull()?.let { first ->
        val end = if (recording && !viewing) nowMs else src.last().timeMs
        (end - first.timeMs).coerceAtLeast(0L)
    } ?: 0L
    val elapsedText = fmtElapsed(elapsedMs)

    // 折线降采样槽位：长窗口下按此数量抽稀后绘制
    val bars = 60
    // 时间轴左端文案随窗口变化；看历史时左端就是那一段的起点
    val axisStart = when {
        viewing -> "会话起点"
        selected == FpsWindow.All -> "最早"
        else -> "${selected.seconds} 秒前"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OsCard {
                Column(Modifier.padding(vertical = 2.dp)) {
                    CardTitle("记录控制")
                    Spacer(Modifier.height(6.dp))
                    SwitchRow(
                        label = "开始记录",
                        summary = "每秒留档一条：帧率 + 每核占用/频率 + GPU + 内存 + 功耗 + 温度" +
                            "（也可点实时任务通知上的按钮）",
                        checked = recording,
                        onCheckedChange = {
                            if (it) vm.startFpsRecording() else vm.stopFpsRecording()
                        },
                    )
                    SwitchRow(
                        label = "跨应用实时监视",
                        summary = if (overlayGranted) {
                            "以前台服务常驻，切到其他应用后仍持续采集帧率与系统指标；" +
                                "呈现方式（实时任务通知 / 悬浮窗）与显示项在「设置」里配置"
                        } else {
                            "缺少悬浮窗权限：若选择悬浮窗呈现，请先在系统设置中授予"
                        },
                        checked = overlayRunning,
                        onCheckedChange = { on ->
                            // 不直接改本地状态：状态由服务真实运行情况回写，
                            // 否则启动失败时开关会显示成「已开启」的假状态
                            Preferences.setFpsOverlayEnabled(context, on)
                            if (on) FpsOverlayService.start(context)
                            else FpsOverlayService.stop(context)
                        },
                    )
                    Text(
                        text = "呈现方式见「设置 → 实时任务通知」：开启时状态栏芯片与通知抽屉实时展示，" +
                            "关闭时改用悬浮窗；两种方式下都可直接在通知上开始 / 停止记录。",
                        style = OsType.micro,
                        color = c.text3,
                    )
                    Spacer(Modifier.height(10.dp))
                    // 动作行：两个独立按钮，不再是「借页签组件当按钮」。
                    // 「清空记录」不可逆（丢掉整段会话），用 filled 提升辨识度，
                    // 避免它和旁边可逆的「导出」看起来等重。
                    // FPS v2：查看历史会话时，「导出 CSV」从 SQLite 导出那一段（含 v2 列），
                    // 不再只能导出内存里的本次录制。
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(
                            text = if (viewingId > 0L) "导出该会话 CSV" else "导出 CSV",
                            onClick = {
                                if (viewingId > 0L) vm.exportFpsSessionCsv(viewingId) else vm.exportFpsCsv()
                            },
                            enabled = viewingId > 0L || records.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        )
                        ActionButton(
                            text = "清空记录",
                            onClick = { vm.clearFpsRecords() },
                            enabled = records.isNotEmpty(),
                            filled = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    exportPath?.let {
                        Spacer(Modifier.height(8.dp))
                        NoticeBanner(text = "已导出到 $it", tone = Tone.Ok)
                    }
                }
            }
        }

        item {
            FpsLiveCard(
                live = fpsLive,
                appName = liveAppName,
                ownFps = liveSample.fps,
                nowMs = System.currentTimeMillis(),
            )
        }

        item {
            OsCard {
                Column(Modifier.padding(vertical = 4.dp)) {
                    CardTitle("分析窗口")
                    Spacer(Modifier.height(6.dp))
                    SegmentedTabs(
                        items = FpsWindow.entries.map { it.label },
                        selectedIndex = window,
                        onSelect = { window = it },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        // 看历史会话时统计的是那一段（src），否则重启后这里会恒显示
                        // 「已记录 0 条」——而下面明明有历史曲线，自相矛盾。
                        text = if (viewing) {
                            "历史会话 ${src.size} 条 · 时长 $elapsedText · 图中 ${bars} 个点"
                        } else {
                            "已记录 ${records.size} 条 · 时长 $elapsedText" +
                                " · 当前窗口 ${windowed.size} 条 · 图中 ${bars} 个点"
                        },
                        style = OsType.micro,
                        color = c.text3,
                    )
                }
            }
        }

        if (recording) {
            // 记录期间刻意不渲染图表：每秒重绘 7 个 Canvas 会占用 GPU/CPU，
            // 既让本应用自身卡顿，也污染正在测量的帧率数据。
            // 停止记录后再统一绘图分析。
            item {
                OsCard {
                    Column(Modifier.padding(vertical = 3.dp)) {
                        CardTitle("正在记录")
                        Spacer(Modifier.height(6.dp))
                        InfoRow("已记录", "${records.size} 条", emphasis = true)
                        InfoRow("记录时长", elapsedText, emphasis = true)
                        InfoRow(
                            "当前帧率",
                            liveReading.value + (liveReading.unit?.let { " $it" } ?: ""),
                        )
                        InfoRow("数据源", fpsSourceLabel(fpsLive.source))
                        fpsLive.pkg?.let { InfoRow("前台应用", liveAppName.ifBlank { it }) }
                        InfoRow(
                            "当前 CPU",
                            (latest?.cpuLoad ?: -1f).let {
                                if (it < 0f) "不可读" else "%.0f%%".format(it)
                            },
                        )
                        InfoRow("当前内存", "%.0f%%".format(latest?.memUsedPercent ?: 0f))
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "记录期间不绘制图表，避免绘图开销污染帧率数据；" +
                                "停止记录后会自动生成折线 / 柱状分析图。",
                            style = OsType.micro,
                            color = c.text3,
                        )
                    }
                }
            }
        } else if (records.isEmpty() && viewingSamples.isEmpty()) {
            // 注意判据必须同时看 `viewingSamples`（历史会话的采样）。
            //
            // 原来只判 `records.isEmpty()`，而 `records` 是**内存里的实时记录** ——
            // 重启应用后它是空的，此时打开历史会话虽然 `viewingSamples` 已加载好，
            // 却因为 `records` 为空而走进这个空状态分支，整个图表区被
            // 「开启开始记录后…」的提示占位，历史曲线根本不渲染。
            // 这正是用户报的「重新打开 OSPlus 之后，之前的记录无法查看」。
            item {
                OsCard {
                    Text(
                        text = "开启「开始记录」后每秒留档一条完整指标；也可以直接轻点桌面悬浮窗开始记录。" +
                            "记录期间不绘图，避免绘图开销污染帧率数据，停止后再统一看分析图。",
                        style = OsType.body2,
                        color = c.text2,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        } else {
            item {
                OsCard {
                    Column(Modifier.padding(vertical = 2.dp)) {
                        CardTitle("帧率与系统指标叠加")
                        Spacer(Modifier.height(6.dp))
                        // 右轴维度切换：帧率与温度/负载的量纲差一个数量级，
                        // 只有各自占满自己的轴，「温度上来帧率就掉」才看得出来
                        SegmentedTabs(
                            items = RIGHT_DIMS.map { it.first },
                            selectedIndex = rightDim,
                            onSelect = { rightDim = it },
                        )
                        Spacer(Modifier.height(10.dp))
                        val t0 = src.firstOrNull()?.timeMs ?: 0L
                        val spanMs = ((src.lastOrNull()?.timeMs ?: t0) - t0).coerceAtLeast(1_000L)
                        val dim = RIGHT_DIMS[rightDim]
                        DualAxisChart(
                            left = AxisSeries(
                                label = "帧率",
                                color = ChartColors.fps,
                                values = downsample(src.map { it.fps }, bars),
                            ),
                            right = AxisSeries(
                                label = dim.first,
                                color = dim.second,
                                values = downsample(src.map { dim.third(it) }, bars),
                            ),
                            xMaxMs = spanMs,
                            leftUnit = "FPS",
                            rightUnit = dim.fourth,
                            leftPanelMax = panelHz,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "左轴为帧率（量程按 60/90/120/144/165/185 挡位对齐，跌一半就在图上一半）；" +
                                "右轴可切换温度 / 负载 / 内存。虚线为 45 FPS 低帧参考线。" +
                                (if (viewingSamples.isNotEmpty()) "当前展示的是历史会话，不是实时数据。" else ""),
                            style = OsType.micro,
                            color = c.text3,
                        )
                    }
                }
            }

            item {
                OsCard {
                    Column(Modifier.padding(vertical = 2.dp)) {
                        CardTitle("帧率曲线")
                        Spacer(Modifier.height(6.dp))
                        MetricChartCard(
                            title = "实时帧率",
                            values = downsample(src.map { it.fps }, bars),
                            // 纵轴跟着窗口峰值走：120 面板画到 120，不再固定画到 185。
                            // 原因见 frameRateMax 的说明。
                            maxValue = frameRateMax(
                                observedPeak = src.maxOfOrNull { it.fps } ?: 0f,
                                panelMax = panelHz,
                            ),
                            color = ChartColors.fps,
                            unit = "FPS",
                            axisStartLabel = axisStart,
                            // 帧率的 Y 轴刻度走面板挡位（60/90/120/144/165/185），
                            // 不用等分——等分出来的 33/66/99/132 对不上任何真实刷新率
                            yTicks = { frameRateTicks(it) },
                        )
                        Spacer(Modifier.height(12.dp))
                        MetricChartCard(
                            title = "平均帧耗时",
                            values = downsample(src.map { it.avgFrameMs }, bars),
                            maxValue = autoMax(src.map { it.avgFrameMs }, 0f, 33f),
                            color = ChartColors.mem,
                            unit = "ms",
                            valueFormatter = { "%.1f".format(it) },
                            axisStartLabel = axisStart,
                        )
                        Spacer(Modifier.height(12.dp))
                        MetricChartCard(
                            title = "最大帧耗时",
                            values = downsample(src.map { it.maxFrameMs }, bars),
                            maxValue = autoMax(src.map { it.maxFrameMs }, 0f, 50f),
                            color = ChartColors.power,
                            unit = "ms",
                            valueFormatter = { "%.1f".format(it) },
                            axisStartLabel = axisStart,
                        )
                    }
                }
            }

            item {
                OsCard {
                    Column(Modifier.padding(vertical = 2.dp)) {
                        CardTitle("同期系统指标")
                        Spacer(Modifier.height(6.dp))
                        MetricChartCard(
                            title = "CPU 总占用",
                            values = downsample(src.map { it.cpuLoad.coerceAtLeast(0f) }, bars),
                            maxValue = 100f,
                            color = ChartColors.cpu,
                            unit = "%",
                            axisStartLabel = axisStart,
                        )
                        Spacer(Modifier.height(12.dp))
                        MetricChartCard(
                            title = "GPU 频率",
                            values = downsample(
                                src.map { if (it.gpuMhz > 0) it.gpuMhz.toFloat() else 0f },
                                bars,
                            ),
                            maxValue = autoMax(src.map { it.gpuMhz.toFloat() }, 0f, 800f),
                            color = ChartColors.gpu,
                            unit = "MHz",
                            axisStartLabel = axisStart,
                        )
                        Spacer(Modifier.height(12.dp))
                        MetricChartCard(
                            title = "内存占用",
                            values = downsample(src.map { it.memUsedPercent }, bars),
                            maxValue = 100f,
                            color = ChartColors.mem,
                            unit = "%",
                            axisStartLabel = axisStart,
                        )
                        Spacer(Modifier.height(12.dp))
                        MetricChartCard(
                            title = "整机功耗",
                            values = downsample(src.map { it.powerMw }, bars),
                            maxValue = autoMax(src.map { it.powerMw }, 0f, 500f),
                            color = ChartColors.power,
                            unit = "mW",
                            axisStartLabel = axisStart,
                        )
                    }
                }
            }

            item {
                OsCard {
                    Column(Modifier.padding(vertical = 4.dp)) {
                        CardTitle("各核心占用（最新一条）")
                        Spacer(Modifier.height(6.dp))
                        CoreBarsChart(
                            coreIndexes = coreIndexes,
                            // 用当前数据集（src）的最后一条：历史模式下就是该会话的
                            // 末条采样。以前直接用 `latest`（内存实时记录的最后一条），
                            // 重启后打开历史会话时它是 null，整张图会是空的。
                            loads = src.lastOrNull()?.coreLoads ?: emptyList(),
                            freqs = src.lastOrNull()?.coreFreqsKhz ?: emptyList(),
                        )
                    }
                }
            }

            item {
                OsCard {
                    Column(Modifier.padding(vertical = 3.dp)) {
                        CardTitle("记录汇总")
                        Spacer(Modifier.height(6.dp))
                        val fpsValues = src.map { it.fps }.filter { it > 0 }
                        val avgFps = if (fpsValues.isEmpty()) 0.0 else fpsValues.average()
                        val jankTotal = src.sumOf { it.jank }
                        val bigJankTotal = src.sumOf { it.bigJank }
                        val lowFpsCount = src.count { it.fps in 0.01f..40f }
                        InfoRow("采样条数", "${src.size}")
                        InfoRow("平均帧率", "%.1f FPS".format(avgFps), emphasis = true)
                        InfoRow("Jank 合计", "$jankTotal")
                        InfoRow("BigJank 合计", "$bigJankTotal")
                        InfoRow("SmallJank 合计（>2 vsync）", "${src.sumOf { it.smallJank }}")
                        InfoRow("丢帧合计（相对刷新率）", "${src.sumOf { it.droppedFrames }}")
                        InfoRow(
                            "低于 40 FPS 的秒数",
                            "$lowFpsCount 秒",
                            valueColor = if (lowFpsCount > 0) ChartColors.power else null,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "导出 CSV 后可结合每核占用与频率，判断卡顿来自 CPU 降频、" +
                                "GPU 瓶颈还是内存压力。",
                            style = OsType.micro,
                            color = c.text3,
                        )
                    }
                }
            }
        }


        item {
            OsCard {
                Column(Modifier.padding(vertical = 3.dp)) {
                    CardTitle("历史记录")
                    Spacer(Modifier.height(6.dp))
                    if (sessions.isEmpty()) {
                        Text(
                            text = "还没有历史会话。开始一次记录并停止后，这里会按次留档——" +
                                "记录落 SQLite 持久化，杀进程也不会丢，可以录完整局游戏再回头分析。",
                            style = OsType.body2,
                            color = c.text2,
                        )
                    } else {
                        Text(
                            text = "共 ${sessions.size} 次记录 · 点任意一条查看它的曲线（持久化在数据库里，重启仍可回看）",
                            style = OsType.micro,
                            color = c.text3,
                        )
                        Spacer(Modifier.height(6.dp))
                        if (viewingId > 0L) {
                            ActionButton(
                                text = "返回实时视图",
                                onClick = { vm.closeFpsSession() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        sessions.take(20).forEach { s ->
                            val active = s.id == viewingId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = fmtClock(s.timeBegin),
                                        style = OsType.body2,
                                        color = if (active) c.accent else c.text1,
                                    )
                                    // FPS v2：会话按「录制期间出现最多的前台包」归档（v1 恒为 OSPlus 自己）
                                    val sessionApp = remember(s.packageName) { vm.appLabel(s.packageName) }
                                    Text(
                                        text = fpsSessionSubtitle(
                                            appName = sessionApp,
                                            packageName = s.packageName,
                                            sourceCode = s.source,
                                            refreshHz = s.refreshHz,
                                            sampleCount = s.sampleCount,
                                            durationText = if (s.durationMs > 0) fmtElapsed(s.durationMs) else null,
                                            ended = s.timeEnd > 0,
                                        ),
                                        style = OsType.caption,
                                        color = c.text2,
                                        maxLines = 2,
                                    )
                                    s.summary?.takeIf { it.frameCount > 0 }?.let { sum ->
                                        Text(
                                            text = "均 %.1f · 1%% Low %.1f · Jank %d".format(sum.avgFps, sum.low1Fps, sum.jank),
                                            style = OsType.micro,
                                            color = c.text3,
                                        )
                                    }
                                }
                                Text(
                                    text = if (active) "查看中" else "查看",
                                    style = OsType.micro,
                                    color = c.accent,
                                    modifier = Modifier.clickable { vm.openFpsSession(s.id) },
                                )
                                Spacer(Modifier.width(14.dp))
                                // 「分析」把该会话的统计摘要渲染成 4:3 卡片，
                                // 但用的是**独立整页**（4:3 在整页宽度下才有
                                // 足够高度，内嵌时会被卡片内边距挤扁）。
                                // 统计由分析页通过 fpsSessionStats 单独查库获取，
                                // 不复用 viewingSamples（那是降采样后的窗口数据，
                                // 会算出偏小的方差与 5% Low）。
                                Text(
                                    text = "分析",
                                    style = OsType.micro,
                                    color = c.series.mem,
                                    modifier = Modifier.clickable {
                                        vm.openFpsAnalysis(s.id)
                                        onOpenAnalysis()
                                    },
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    text = "删除",
                                    style = OsType.micro,
                                    color = ChartColors.power,
                                    modifier = Modifier.clickable { vm.deleteFpsSession(s.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

    }
}
