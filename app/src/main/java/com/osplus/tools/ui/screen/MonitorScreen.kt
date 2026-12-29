package com.osplus.tools.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osplus.tools.core.MonitorKind
import com.osplus.tools.core.MonitorState
import com.osplus.tools.model.MetricSample
import com.osplus.tools.ui.components.ActionButton
import com.osplus.tools.ui.components.CardHeader
import com.osplus.tools.ui.components.CoreBars
import com.osplus.tools.ui.components.Hairline
import com.osplus.tools.ui.components.MetricChartCard
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.PrefGroup
import com.osplus.tools.ui.components.PrefItem
import com.osplus.tools.ui.components.SegmentedTabs
import com.osplus.tools.ui.components.SkeletonCard
import com.osplus.tools.ui.components.SpecGrid
import com.osplus.tools.ui.components.StateCard
import com.osplus.tools.ui.components.StateKind
import com.osplus.tools.ui.components.StatusBanner
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.Tone
import com.osplus.tools.ui.components.UsageBar
import com.osplus.tools.ui.components.axisSpanLabel
import com.osplus.tools.ui.components.downsample
import com.osplus.tools.ui.components.frameRateMax
import com.osplus.tools.ui.components.frameRateTicks
import com.osplus.tools.ui.components.pageContentPadding
import com.osplus.tools.ui.components.panelRefreshHz
import com.osplus.tools.ui.components.spanText
import com.osplus.tools.ui.theme.OsShapes
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.vm.DeviceViewModel
import kotlinx.coroutines.delay

/** 趋势观察窗口的候选长度（秒），与采样间隔 1 秒一一对应 */
private val WindowLabels = listOf("1分", "5分", "15分", "30分")
private val WindowSeconds = listOf(60, 300, 900, 1800)

/**
 * 监测（一级页）：**只读**的实时观察，回答「现在正在发生什么」（DESIGN.md §5.2）。
 *
 * 不放任何会改变设备行为的控件——「看数据」是安全、频繁的，「改参数」是高风险、低频的，
 * 混在一屏时用户很容易在只想看看的时候碰到一个立刻写内核节点的控件。调参全部在「调优」。
 *
 * 顺序：时间窗分段 → 六条趋势 → 各核心 → 进程 Top 5 → 系统负载 →
 * 详情入口（CPU / GPU / 内存 / 进程）→ 悬浮监视器。
 */
@Composable
fun MonitorScreen(
    vm: DeviceViewModel,
    onOpen: (OverviewDetail) -> Unit,
    onOpenOverlayManager: () -> Unit = {},
    onOpenPrivilege: () -> Unit = {},
) {
    val panelHz = panelRefreshHz()
    val history by vm.history.collectAsStateWithLifecycle()
    val cpu by vm.cpu.collectAsStateWithLifecycle()
    val gpu by vm.gpu.collectAsStateWithLifecycle()
    val mem by vm.mem.collectAsStateWithLifecycle()
    val coreIndexes by vm.coreIndexes.collectAsStateWithLifecycle()
    val rootAvailable by vm.rootAvailable.collectAsStateWithLifecycle()
    val processes by vm.processes.collectAsStateWithLifecycle()
    val appIcons by vm.appIcons.collectAsStateWithLifecycle()
    val c = osColors()

    // 默认 5 分：短到能看出抖动，长到不至于只剩噪声
    var windowIndex by rememberSaveable { mutableIntStateOf(1) }
    val windowSeconds = WindowSeconds[windowIndex]

    val samples: List<MetricSample> = history.takeLast(windowSeconds)
    val latest = samples.lastOrNull()
    val topProcesses = processes.take(5)

    // 采样间隔固定 1 秒，因此样本数即窗口秒数；绘制时统一降采样到固定槽位数，
    // 保证长窗口下线密度稳定、不糊成一片。
    val slots = 60
    val axisStart = axisSpanLabel(samples.size)

    // 进入本页时拉取一次进程快照，之后每 5 秒刷新
    LaunchedEffect(Unit) {
        vm.refreshProcesses()
        while (true) {
            delay(5000)
            vm.refreshProcesses()
        }
    }
    LaunchedEffect(topProcesses) {
        vm.loadAppIcons(topProcesses.mapNotNull { it.packageName })
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        if (!rootAvailable) {
            item {
                StatusBanner(
                    tone = Tone.Warn,
                    title = "未获取 Root 权限",
                    body = "CPU 占用、GPU 与功耗等节点不可读，相关指标显示为 --。",
                )
            }
        }

        // ---------- 时间窗（只作用于紧随其后的趋势卡）----------
        item {
            SegmentedTabs(
                items = WindowLabels,
                selectedIndex = windowIndex,
                onSelect = { windowIndex = it },
            )
        }

        // ---------- 六条趋势 ----------
        item {
            if (samples.isEmpty()) {
                SkeletonCard(lines = 4)
            } else {
                OsCard {
                    Text(
                        text = "窗口 ${spanText(samples.size)} · 每秒 1 次采样",
                        style = OsType.caption,
                        color = c.text3,
                    )
                    Spacer(Modifier.height(OsSpace.m))
                    MetricChartCard(
                        title = "CPU 总占用",
                        values = downsample(samples.map { it.cpuLoad.coerceAtLeast(0f) }, slots),
                        maxValue = 100f,
                        color = c.series.cpu,
                        unit = "%",
                        subtitle = cpu.clusters.maxOfOrNull { it.curKhz }
                            ?.let { "最高簇 ${it / 1000} MHz" },
                        axisStartLabel = axisStart,
                    )
                    Hairline(verticalPadding = OsSpace.m)
                    MetricChartCard(
                        title = "内存占用",
                        values = downsample(samples.map { it.memUsedPercent }, slots),
                        maxValue = 100f,
                        color = c.series.mem,
                        unit = "%",
                        subtitle = latest?.let { "已用 ${gb(it.memUsedPercent, mem.totalKb)} / 共 ${fmtGb(mem.totalKb)}" },
                        axisStartLabel = axisStart,
                    )
                    Hairline(verticalPadding = OsSpace.m)
                    MetricChartCard(
                        title = "GPU 频率",
                        values = downsample(
                            samples.map { if (it.gpuMhz > 0) it.gpuMhz.toFloat() else 0f },
                            slots,
                        ),
                        maxValue = autoMax(samples.map { it.gpuMhz.toFloat() }, gpu.maxMhz.toFloat(), 800f),
                        color = c.series.gpu,
                        unit = "MHz",
                        subtitle = latest?.let {
                            if (it.gpuLoad >= 0) "负载 ${it.gpuLoad}%" else "负载不可读"
                        },
                        axisStartLabel = axisStart,
                    )
                    Hairline(verticalPadding = OsSpace.m)
                    MetricChartCard(
                        title = "整机功耗",
                        values = downsample(samples.map { it.powerMw }, slots),
                        maxValue = autoMax(samples.map { it.powerMw }, 0f, 500f),
                        color = c.series.power,
                        unit = "mW",
                        subtitle = latest?.let { "≈ ${"%.2f".format(it.powerMw / 1000f)} W" },
                        axisStartLabel = axisStart,
                    )
                    Hairline(verticalPadding = OsSpace.m)
                    MetricChartCard(
                        title = "实时帧率",
                        values = downsample(samples.map { it.fps }, slots),
                        // 纵轴跟着峰值走 + 面板上限作参照，见 frameRateMax
                        maxValue = frameRateMax(
                            observedPeak = samples.maxOfOrNull { it.fps } ?: 0f,
                            panelMax = panelHz,
                        ),
                        color = c.series.fps,
                        unit = "FPS",
                        subtitle = "需在「记录」页开启记录",
                        yTicks = { frameRateTicks(it) },
                        axisStartLabel = axisStart,
                    )
                    Hairline(verticalPadding = OsSpace.m)
                    MetricChartCard(
                        title = "电池温度",
                        values = downsample(samples.map { it.batteryTempC ?: 0f }, slots),
                        maxValue = autoMax(samples.map { it.batteryTempC ?: 0f }, 0f, 50f),
                        color = c.series.temp,
                        unit = "℃",
                        valueFormatter = { "%.1f".format(it) },
                        axisStartLabel = axisStart,
                    )
                }
            }
        }

        // ---------- 各核心 ----------
        item {
            OsCard {
                CardHeader(
                    title = "各核心",
                    subtitle = "柱上为频率 (GHz)，柱下为核号",
                    action = "详情",
                    onAction = { onOpen(OverviewDetail.Cpu) },
                )
                Spacer(Modifier.height(OsSpace.m))
                CoreBars(
                    coreIndexes = coreIndexes,
                    loads = latest?.coreLoads ?: emptyList(),
                    freqsKhz = latest?.coreFreqs ?: emptyList(),
                    clusters = cpu.clusters.map { it.cores },
                    color = c.series.cpu,
                )
            }
        }

        // ---------- 进程 Top 5 ----------
        item {
            when {
                topProcesses.isNotEmpty() -> OsCard(onClick = { onOpen(OverviewDetail.Process) }) {
                    CardHeader(
                        title = "进程 Top 5",
                        action = "全部 ${processes.size}",
                        onAction = { onOpen(OverviewDetail.Process) },
                    )
                    Spacer(Modifier.height(OsSpace.s))
                    topProcesses.forEach { p ->
                        ProcessSummaryRow(
                            name = p.name,
                            percent = p.cpuPercent,
                            icon = p.packageName?.let { appIcons[it] },
                        )
                    }
                }
                rootAvailable -> SkeletonCard(lines = 5)
                else -> StateCard(
                    kind = StateKind.NoRoot,
                    title = "需要 Root 才能读取进程",
                    body = "完成提权授权后即可读取进程占用",
                    actionLabel = "去授权",
                    onAction = onOpenPrivilege,
                )
            }
        }

        // ---------- 系统负载（3.1.0 从总览移入）----------
        item { SystemLoadCard(vm) }

        // ---------- 详情入口 ----------
        item {
            PrefGroup(title = "详情") {
                PrefItem(
                    title = "CPU",
                    value = cpu.soc.ifBlank { null },
                    icon = Icons.Rounded.DeveloperBoard,
                    iconTint = c.series.cpu,
                    onClick = { onOpen(OverviewDetail.Cpu) },
                )
                PrefItem(
                    title = "GPU",
                    value = gpu.name.ifBlank { null },
                    icon = Icons.Rounded.ViewInAr,
                    iconTint = c.series.gpu,
                    onClick = { onOpen(OverviewDetail.Gpu) },
                )
                PrefItem(
                    title = "内存",
                    value = mem.totalKb.takeIf { it > 0 }?.let { fmtGb(it) },
                    icon = Icons.Rounded.Memory,
                    iconTint = c.series.mem,
                    onClick = { onOpen(OverviewDetail.Memory) },
                )
                PrefItem(
                    title = "进程",
                    value = processes.size.takeIf { it > 0 }?.let { "$it 个" },
                    icon = Icons.Rounded.Apps,
                    iconTint = c.text2,
                    onClick = { onOpen(OverviewDetail.Process) },
                )
            }
        }

        // ---------- 悬浮监视器 ----------
        item { OverlayEntry(onClick = onOpenOverlayManager) }
    }
}

/**
 * 悬浮监视器入口：**只做跳转**，不在本页放开关。
 * 六个监视器的开关、外观、位置只在悬浮窗管理器一处配置，避免同一个真值暴露在两个地方。
 */
@Composable
private fun OverlayEntry(onClick: () -> Unit) {
    val c = osColors()
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled by MonitorState.enabled.collectAsStateWithLifecycle()
    // 权限在系统设置页授予，回到本页时必须重读，不能只用首次 composition 的 remember
    var overlayGranted by remember {
        mutableStateOf(android.provider.Settings.canDrawOverlays(context))
    }
    LifecycleResumeEffect(Unit) {
        overlayGranted = android.provider.Settings.canDrawOverlays(context)
        onPauseOrDispose { }
    }
    PrefGroup {
        PrefItem(
            title = "悬浮监视器",
            summary = if (overlayGranted) "权限正常" else "缺少悬浮窗权限",
            value = if (enabled.isEmpty()) "未开启" else "已开启 ${enabled.size} / ${MonitorKind.entries.size}",
            icon = Icons.Rounded.PictureInPictureAlt,
            iconTint = c.accent,
            onClick = onClick,
        )
    }
}

/**
 * 系统负载卡（负载 / 网络 / 磁盘 / IO 压力），3.1.0 从总览移入监测：它是实时观测数据，不是结论。
 *
 * - **负载**三个时间窗必须在同一张卡里对照（「1 分钟高、15 分钟正常」是突发）。
 * - **网络与磁盘**天然成对（都在回答「谁在搬运数据」）。
 * - **IO 压力**解释「磁盘很忙但网速为零」。
 *
 * 默认关闭：要多一条 shell 命令，开关状态是本次意图，不持久化。
 * 开关始终可点：开采集本身不需要权限，是**数据**需要权限；读不到时显示 `--` 并说明原因。
 */
@Composable
private fun SystemLoadCard(vm: DeviceViewModel) {
    val c = osColors()
    val extras by vm.extras.collectAsStateWithLifecycle()
    val enabled by vm.extrasEnabled.collectAsStateWithLifecycle()
    val caps by vm.capabilities.collectAsStateWithLifecycle()

    OsCard {
        CardHeader(
            title = "系统负载",
            subtitle = if (enabled) "已开启 · 每秒多一条命令" else "未开启",
        )
        Spacer(Modifier.height(OsSpace.xs))
        Text(
            text = "读取 /proc/loadavg、/proc/net/dev、/proc/pressure/io、/proc/diskstats，需要提权通道。" +
                if (!caps.available) "当前提权通道不可用，开启后指标会显示 --。" else "",
            style = OsType.caption,
            color = c.text3,
        )
        Spacer(Modifier.height(OsSpace.m))
        ActionButton(
            text = if (enabled) "关闭采集" else "开启采集",
            onClick = { vm.setExtrasEnabled(!enabled) },
            filled = !enabled,
            modifier = Modifier.fillMaxWidth(),
        )

        if (enabled) {
            Spacer(Modifier.height(OsSpace.l))
            if (!extras.anyAvailable) {
                StatusBanner(
                    tone = Tone.Info,
                    title = "尚未采到数据",
                    body = "速率类指标需要第二个采样点做差分；若持续为空，请确认提权通道可用。",
                )
                Spacer(Modifier.height(OsSpace.m))
            }

            LoadGroupLabel("平均负载")
            SpecGrid(
                listOf(
                    "1 分钟" to fmtLoad(extras.load1),
                    "5 分钟" to fmtLoad(extras.load5),
                    "15 分钟" to fmtLoad(extras.load15),
                    "进程" to if (extras.runningProcs >= 0) {
                        "${extras.runningProcs} / ${extras.totalProcs}"
                    } else "--",
                )
            )

            Spacer(Modifier.height(OsSpace.l))
            LoadGroupLabel("网络与磁盘")
            SpecGrid(
                listOf(
                    "网络下行" to fmtRate(extras.netRxBps),
                    "网络上行" to fmtRate(extras.netTxBps),
                    "磁盘读" to fmtRate(extras.diskReadBps),
                    "磁盘写" to fmtRate(extras.diskWriteBps),
                )
            )

            Spacer(Modifier.height(OsSpace.l))
            LoadGroupLabel("IO 压力")
            if (extras.ioPressure10 >= 0f) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("some avg10", style = OsType.body2, color = c.text2, modifier = Modifier.weight(1f))
                    Text(
                        text = String.format(java.util.Locale.US, "%.1f%%", extras.ioPressure10),
                        style = OsType.body2Strong,
                        color = c.text1,
                    )
                }
                Spacer(Modifier.height(OsSpace.s))
                UsageBar(fraction = extras.ioPressure10 / 100f, color = c.series.zram)
                Spacer(Modifier.height(OsSpace.s))
                Text(
                    text = "最近 10 秒内有进程因等待 IO 而停顿的时间占比。接近 0 说明存储不构成瓶颈。",
                    style = OsType.caption,
                    color = c.text3,
                )
            } else {
                Text(
                    text = "-- 该内核未提供 PSI（需要 5.13 及以上且 CONFIG_PSI 开启）",
                    style = OsType.caption,
                    color = c.text3,
                )
            }
        }
    }
}

@Composable
private fun LoadGroupLabel(text: String) {
    Text(text, style = OsType.label, color = osColors().text2)
    Spacer(Modifier.height(OsSpace.s))
}

/** 负载值格式化：不可读显示 `--`，保留两位小数 */
private fun fmtLoad(v: Float): String =
    if (v < 0f) "--" else String.format(java.util.Locale.US, "%.2f", v)

/** 速率格式化：不可读显示 `--`，自动进位到 B/KB/MB 每秒 */
private fun fmtRate(bps: Long): String {
    if (bps < 0L) return "--"
    return when {
        bps >= 1_048_576L -> String.format(java.util.Locale.US, "%.2f MB/s", bps / 1_048_576.0)
        bps >= 1_024L -> String.format(java.util.Locale.US, "%.1f KB/s", bps / 1_024.0)
        else -> "$bps B/s"
    }
}

/** 进程摘要行：图标 + 名称 + CPU 占用 */
@Composable
internal fun ProcessSummaryRow(
    name: String,
    percent: Float,
    icon: ImageBitmap?,
) {
    val c = osColors()
    Row(
        modifier = Modifier.fillMaxWidth().height(32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(OsShapes.xs),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(
                    bitmap = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp).clip(OsShapes.xs),
                )
            } else {
                Box(Modifier.fillMaxSize().background(c.fill), contentAlignment = Alignment.Center) {
                    Text(
                        text = name.take(1).uppercase(),
                        style = OsType.micro,
                        color = c.text2,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.width(OsSpace.s))
        Text(
            text = name,
            style = OsType.body2,
            color = c.text1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(OsSpace.s))
        Text(
            text = "%.1f%%".format(percent),
            style = OsType.body2Strong,
            color = c.text2,
            maxLines = 1,
        )
    }
}
