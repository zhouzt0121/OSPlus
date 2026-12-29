package com.osplus.tools.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.osplus.tools.core.fps.FpsDisplay
import com.osplus.tools.model.BatteryInfo
import com.osplus.tools.model.MetricSample
import com.osplus.tools.ui.components.CardHeader
import com.osplus.tools.ui.components.Gauge
import com.osplus.tools.ui.components.Icon
import com.osplus.tools.ui.components.OsButtonStyle
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.OsTextButton
import com.osplus.tools.ui.components.QuickAction
import com.osplus.tools.ui.components.Reading
import com.osplus.tools.ui.components.SectionTitle
import com.osplus.tools.ui.components.SkeletonCard
import com.osplus.tools.ui.components.Sparkline
import com.osplus.tools.ui.components.SpecGrid
import com.osplus.tools.ui.components.StatusBanner
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.Tone
import com.osplus.tools.ui.components.pageContentPadding
import com.osplus.tools.ui.components.toneColor
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.vm.DeviceViewModel
import kotlinx.coroutines.delay

/**
 * 总览页可下钻的详情页。
 *
 * [title] 供根布局的统一顶栏显示——标题文案集中在枚举里，
 * 避免顶栏在根布局、页面在屏幕文件里各写一份而漂移。
 *
 * 2.9.0 重构后，这些详情页从**总览与监测两页**都可下钻：
 * 总览的指标卡点进去只是「看更多」，监测的下钻同理。两边共用一套路由。
 */
enum class OverviewDetail(val title: String) {
    Memory("内存"),
    Gpu("GPU"),
    Cpu("CPU"),
    Process("进程"),
    Sched("性能调度"),
}

/**
 * 2×2 指标格每格的最小内容高度：Gauge（88dp 环 + 4 + 标签 20 + 提示行 17 ≈ 129dp）向上取 4 的倍数。
 * 帧率格（读数 + 迷你折线）撑到同一高度，四格等高。
 */
private val MetricCellHeight = 132.dp

/**
 * 总览（一级页）：回答「设备现在怎么样」（DESIGN.md §5.2）。
 *
 * 1. 状态英雄卡：健康结论 + 一句原因 + CPU 结温 / 电池温度 / 可用内存；
 * 2. 快捷操作（从顶栏移下来，单手可达）：清理内存 · 清理交换 · 记录帧率 · 悬浮监视器；
 * 3. 关键指标 2×2：CPU / GPU / 内存三个仪表 + 帧率迷你折线，点击进入「监测」；
 * 4. 电池：电量仪表 + 剩余时长 + 电压 / 温度 / 电流，点击进入「记录」；
 * 5. 设备概况。
 *
 * 「系统负载」已移到「监测」：它是实时观测数据，不是结论。
 * 指标卡点击只进「监测」（只读），不直接跳到会写内核节点的调参页。
 */
@Composable
fun OverviewScreen(
    vm: DeviceViewModel,
    onOpen: (OverviewDetail) -> Unit,
    /** 点指标卡 → 切到监测页 */
    onOpenMonitor: () -> Unit,
    /** 电池卡 → 切到记录页（电池会话） */
    onOpenRecords: () -> Unit,
    /** 快捷操作：开始帧率记录 */
    onStartFps: () -> Unit,
    /** 快捷操作：打开悬浮窗管理器 */
    onOpenOverlayManager: () -> Unit,
) {
    val history by vm.history.collectAsStateWithLifecycle()
    val cpu by vm.cpu.collectAsStateWithLifecycle()
    // 提权通道能力表：健康状态用它判断「有没有通道」，而不是「有没有 root」
    val capabilities by vm.capabilities.collectAsStateWithLifecycle()
    val gpu by vm.gpu.collectAsStateWithLifecycle()
    val mem by vm.mem.collectAsStateWithLifecycle()
    val battery by vm.battery.collectAsStateWithLifecycle()
    val rootAvailable by vm.rootAvailable.collectAsStateWithLifecycle()
    val fpsRecording by vm.fpsRecording.collectAsStateWithLifecycle()
    val fpsLive by vm.fpsLive.collectAsStateWithLifecycle()
    val sysFps by vm.sysFps.collectAsStateWithLifecycle()
    val memClean by vm.memCleanState.collectAsStateWithLifecycle()
    val c = osColors()

    // 清理结果只做一次回执，4 秒后自动收起，避免长期占据首屏
    LaunchedEffect(memClean) {
        if (memClean != null) {
            delay(4000)
            vm.clearMemCleanState()
        }
    }

    val samples: List<MetricSample> = history
    val latest = samples.lastOrNull()

    // 兜底必须是「不可读」而不是 0：没有采样记录时显示 0% 会让人以为 CPU 闲着
    val cpuLoad = latest?.cpuLoad ?: com.osplus.tools.core.LiveMetrics.UNREADABLE
    val gpuLoad = gpu.loadPercent
    val memPercent: Float? = latest?.memUsedPercent ?: mem.totalKb.takeIf { it > 0 }
        ?.let { (it - mem.availKb) * 100f / it }
    // SoC 结温与电池温度分别取值、分别判据（见 evaluateHealth 的说明）
    val socTempC = cpu.tempC
    val batteryTempC = battery.tempC ?: latest?.batteryTempC
    val charging = battery.status.contains("充电") || battery.plugged.contains("USB") ||
        battery.plugged.contains("AC") || battery.plugged.contains("无线")

    val health = evaluateHealth(
        privilegeAvailable = capabilities.available,
        socTempC = socTempC,
        batteryTempC = batteryTempC,
        memPercent = memPercent ?: 0f,
        availKb = mem.availKb,
        levelPercent = battery.levelPercent,
        charging = charging,
    )

    // 帧率折线取最近 60 秒：足够看出抖动，又不会被长窗口压成直线
    val fpsTrend = remember(samples) { samples.takeLast(60).map { it.fps } }
    // 当前读数与悬浮窗同口径：系统级不可读时显示「无新帧」或 `--`，不退回 OSPlus 自身帧率
    val fpsReading = FpsDisplay.resolve(sysFps, fpsLive, latest?.timeMs ?: System.currentTimeMillis())

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        // ---------------- 1. 状态英雄卡 ----------------
        item {
            StatusHeroCard(
                health = health,
                socTempC = socTempC,
                batteryTempC = batteryTempC,
                availKb = mem.availKb,
                // 无提权通道时给「去授权」：重新探测提权（与 3.0.0 的快捷入口同一动作）
                onGrant = if (!capabilities.available) ({ vm.reprobePrivilege() }) else null,
            )
        }

        // ---------------- 2. 快捷操作 ----------------
        item {
            OsCard(contentPadding = PaddingValues(horizontal = OsSpace.s, vertical = OsSpace.m)) {
                Row(Modifier.fillMaxWidth()) {
                    QuickAction(
                        icon = Icons.Rounded.CleaningServices,
                        label = "清理内存",
                        onClick = { vm.cleanMemCaches() },
                        enabled = rootAvailable,
                        disabledReason = "需要 Root",
                        modifier = Modifier.weight(1f),
                    )
                    QuickAction(
                        icon = Icons.Rounded.SwapHoriz,
                        label = "清理交换",
                        onClick = { vm.cleanSwap() },
                        enabled = rootAvailable,
                        disabledReason = "需要 Root",
                        modifier = Modifier.weight(1f),
                    )
                    QuickAction(
                        icon = if (fpsRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                        label = if (fpsRecording) "停止记录" else "记录帧率",
                        onClick = { if (fpsRecording) vm.stopFpsRecording() else onStartFps() },
                        active = fpsRecording,
                        activeColor = c.danger,
                        modifier = Modifier.weight(1f),
                    )
                    QuickAction(
                        icon = Icons.Rounded.PictureInPictureAlt,
                        label = "悬浮监视器",
                        onClick = onOpenOverlayManager,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 清理结果回执（紧跟快捷操作，在拇指附近给结论）
        memClean?.let { r ->
            item {
                StatusBanner(
                    tone = if (r.ok) Tone.Ok else Tone.Warn,
                    title = if (r.ok) "已清理${r.target}" else "清理${r.target}未成功",
                    body = if (r.ok) {
                        if (r.freedKb > 0) "释放 ${fmtGb(r.freedKb)}" else null
                    } else {
                        r.detail.ifBlank { "需要 Root 权限" }
                    },
                )
            }
        }

        // ---------------- 3. 关键指标 2×2 ----------------
        item { SectionTitle("关键指标", action = "监测", onAction = onOpenMonitor) }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OsSpace.m)) {
                MetricCell(onOpenMonitor, Modifier.weight(1f)) {
                    Gauge(
                        progress = cpuLoad.takeIf { it >= 0f }?.div(100f),
                        value = "%.0f".format(cpuLoad),
                        unit = "%",
                        label = "CPU",
                        color = c.series.cpu,
                        hint = cpu.clusters.maxOfOrNull { it.curKhz }?.takeIf { it > 0 }
                            ?.let { "${it / 1000} MHz" },
                    )
                }
                MetricCell(onOpenMonitor, Modifier.weight(1f)) {
                    Gauge(
                        // 负载读不到时画空轨道 + `--`：画 0% 会让人误以为「显卡闲着」
                        progress = gpuLoad.takeIf { it >= 0 }?.div(100f),
                        value = "$gpuLoad",
                        unit = "%",
                        label = "GPU",
                        color = c.series.gpu,
                        hint = if (gpu.curMhz > 0) "${gpu.curMhz} MHz" else null,
                    )
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OsSpace.m)) {
                MetricCell(onOpenMonitor, Modifier.weight(1f)) {
                    Gauge(
                        progress = memPercent?.div(100f),
                        value = "%.0f".format(memPercent ?: 0f),
                        unit = "%",
                        label = "内存",
                        color = c.series.mem,
                        hint = mem.availKb.takeIf { it > 0 }?.let { "可用 ${fmtGb(it)}" },
                    )
                }
                MetricCell(onOpenMonitor, Modifier.weight(1f)) {
                    FpsSparkCell(values = fpsTrend, reading = fpsReading, recording = fpsRecording)
                }
            }
        }

        // ---------------- 4. 电池 ----------------
        item {
            BatteryCard(
                battery = battery,
                batteryTempC = batteryTempC,
                charging = charging,
                onClick = onOpenRecords,
            )
        }

        // ---------------- 5. 设备概况 ----------------
        item {
            if (cpu.soc.isBlank() && mem.totalKb <= 0L) {
                // 首次采样前：骨架占位，不再用警告条写「读取中…」
                SkeletonCard(lines = 4)
            } else {
                DeviceSpecCard(cpu = cpu, gpu = gpu, mem = mem, battery = battery)
            }
        }
    }
}

/** 2×2 指标格：整卡可点进入监测，内容居中、等高。 */
@Composable
private fun MetricCell(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    OsCard(modifier = modifier, onClick = onClick) {
        Box(Modifier.fillMaxWidth().heightIn(min = MetricCellHeight), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * 状态英雄卡：结论（状态色图标 + 标题 + 一句原因）→ 三个小读数。
 * 状态色只出现在图标与图标底上，并与文案同时出现（不单靠颜色表达）。
 */
@Composable
private fun StatusHeroCard(
    health: Health,
    socTempC: Float?,
    batteryTempC: Float?,
    availKb: Long,
    onGrant: (() -> Unit)?,
) {
    val c = osColors()
    val tone = toneColor(health.level)
    OsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).background(c.soft(tone), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = when (health.level) {
                        Tone.Ok -> Icons.Rounded.CheckCircle
                        Tone.Danger -> Icons.Rounded.Error
                        Tone.Warn -> Icons.Rounded.WarningAmber
                        else -> Icons.Rounded.Info
                    },
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = tone,
                )
            }
            Spacer(Modifier.width(OsSpace.m))
            Column(Modifier.weight(1f)) {
                Text(health.title, style = OsType.title, color = c.text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(health.detail, style = OsType.caption, color = c.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(OsSpace.l))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OsSpace.m)) {
            HeroReading("CPU 结温", socTempC?.let { "%.1f".format(it) }, "℃", Modifier.weight(1f))
            HeroReading("电池温度", batteryTempC?.let { "%.1f".format(it) }, "℃", Modifier.weight(1f))
            val (v, u) = splitReading(fmtGb(availKb))
            HeroReading("可用内存", v, u, Modifier.weight(1f))
        }
        if (onGrant != null) {
            Spacer(Modifier.height(OsSpace.l))
            OsTextButton("去授权", onGrant, Modifier.fillMaxWidth(), style = OsButtonStyle.Tonal)
        }
    }
}

@Composable
private fun HeroReading(label: String, value: String?, unit: String, modifier: Modifier = Modifier) {
    val c = osColors()
    Column(modifier) {
        Text(label, style = OsType.caption, color = c.text2, maxLines = 1)
        Spacer(Modifier.height(OsSpace.xxs))
        // 不可读显示 `--`，不写 0
        Reading(value ?: "--", if (value != null) unit else null, style = OsType.metricM)
    }
}

/** "1.23 GB" → ("1.23", "GB")；不可读（"-"）→ (null, "")。 */
private fun splitReading(text: String): Pair<String?, String> {
    if (text == "-" || text.isBlank()) return null to ""
    val i = text.lastIndexOf(' ')
    return if (i < 0) text to "" else text.substring(0, i) to text.substring(i + 1)
}

/**
 * 帧率格：三个仪表回答「现在多少」，帧率要回答「稳不稳」——
 * 瞬时数字会把「稳定 60」与「在 60/30 之间来回跳」画成同一个数，所以这一格是迷你折线。
 * 量程钉死 120（高刷面板），不随峰值浮动（README §11）。
 */
@Composable
private fun FpsSparkCell(values: List<Float>, reading: FpsDisplay.Reading, recording: Boolean) {
    val c = osColors()
    Column(Modifier.fillMaxWidth()) {
        Text("帧率", style = OsType.body2, color = c.text2)
        Spacer(Modifier.height(OsSpace.xxs))
        Reading(
            value = reading.text(),
            unit = if (reading.valid) "FPS" else null,
            style = OsType.metricL,
            color = if (reading.valid) c.text1 else c.text3,
        )
        Spacer(Modifier.height(OsSpace.s))
        Sparkline(
            values = values,
            maxValue = autoMax(values, 0f, 120f),
            color = c.series.fps,
            height = 36.dp,
        )
        Spacer(Modifier.height(OsSpace.xs))
        Text(
            text = if (recording) "最近 60 秒 · 记录中" else "最近 60 秒",
            style = OsType.micro,
            color = c.text3,
            maxLines = 1,
        )
    }
}

/** 电池卡：电量仪表 + 剩余时长 + 电压 / 温度 / 电流；点击进入「记录 → 电池」。 */
@Composable
private fun BatteryCard(
    battery: BatteryInfo,
    batteryTempC: Float?,
    charging: Boolean,
    onClick: () -> Unit,
) {
    val c = osColors()
    OsCard(onClick = onClick) {
        CardHeader(title = "电池", action = "耗电记录", onAction = onClick)
        Spacer(Modifier.height(OsSpace.m))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Gauge(
                progress = battery.levelPercent.takeIf { it >= 0 }?.div(100f),
                value = "${battery.levelPercent}",
                unit = "%",
                label = if (charging) "充电中" else "电量",
                color = c.series.power,
                size = 76.dp,
            )
            Spacer(Modifier.width(OsSpace.l))
            Column(Modifier.weight(1f)) {
                Text(batteryRemainingText(battery, charging), style = OsType.metricM, color = c.text1)
                Spacer(Modifier.height(OsSpace.s))
                Row(horizontalArrangement = Arrangement.spacedBy(OsSpace.m)) {
                    HeroReading(
                        "电压",
                        battery.voltageMv.takeIf { it > 0 }?.let { "%.2f".format(it / 1000f) },
                        "V",
                        Modifier.weight(1f),
                    )
                    HeroReading("温度", batteryTempC?.let { "%.1f".format(it) }, "℃", Modifier.weight(1f))
                    HeroReading("电流", "%.0f".format(battery.currentNowUa / 1000f), "mA", Modifier.weight(1f))
                }
            }
        }
    }
}

/** 设备概况：芯片 / 存储 / 电池三组两列规格。未读到的字段写 `--`。 */
@Composable
private fun DeviceSpecCard(
    cpu: com.osplus.tools.model.CpuInfo,
    gpu: com.osplus.tools.model.GpuInfo,
    mem: com.osplus.tools.model.MemInfo,
    battery: BatteryInfo,
) {
    OsCard {
        CardHeader(title = "设备概况")
        SpecGroupLabel("芯片")
        SpecGrid(
            listOf(
                "SoC" to cpu.soc.ifBlank { "--" },
                "架构" to cpu.abi.ifBlank { "--" },
                "核心" to if (cpu.coreCount > 0) "${cpu.coreCount} 核心 · ${cpu.clusters.size} 簇" else "--",
                "GPU" to gpu.name.ifBlank { "--" },
            )
        )
        SpecGroupLabel("存储")
        SpecGrid(
            listOf(
                "物理内存" to "${fmtGb(mem.usedKb)} / ${fmtGb(mem.totalKb)}",
                "SWAP" to if (mem.swapTotalKb > 0) {
                    "${fmtGb(mem.swapUsedKb)} / ${fmtGb(mem.swapTotalKb)}"
                } else "未启用",
                "ZRAM" to if (mem.zramTotalKb > 0) {
                    // 「已用」优先 mem_used_total（压缩后实占）；部分内核没有该节点（SM8750），
                    // 退回 orig_data_size（压缩前原始数据量），仍是「已换出到 zram 的数据量」
                    val usedKb = mem.zramUsedKb.takeIf { it > 0L } ?: mem.zramOrigKb
                    "${fmtGb(usedKb)} / ${fmtGb(mem.zramTotalKb)}"
                } else "未启用",
            )
        )
        SpecGroupLabel("电池")
        SpecGrid(
            listOf(
                "健康" to battery.health.ifBlank { "--" },
                "循环次数" to if (battery.cycleCount >= 0) "${battery.cycleCount} 次" else "--",
            )
        )
    }
}

@Composable
private fun SpecGroupLabel(text: String) {
    Spacer(Modifier.height(OsSpace.l))
    Text(text, style = OsType.label, color = osColors().text2)
    Spacer(Modifier.height(OsSpace.s))
}

/** 健康结论 */
private data class Health(val level: Tone, val title: String, val detail: String)

/**
 * 由当前水位推导一句结论。
 *
 * 判据刻意只取「用户能采取行动」的几项：权限、SoC 温度、内存。
 * 把这些混在一起按最严重的一项定级，避免出现「一切正常」与「温度偏高」同时出现在一屏。
 *
 * **SoC 结温与电池温度必须是两个维度，不能合并。**
 * [socTempC] 来自 `thermal_zone*` 中按 `type` 语义挑出的 CPU/SoC 传感器
 * （真机实测：优先取 `cpuss-*`，其次 `cpu-N-M-K`；`aoss-*` 是常开子系统，
 * 不是 SoC 结温，已在 [CpuDataSource] 中排除），
 * [batteryTempC] 来自 `BatteryManager.EXTRA_TEMPERATURE`。两者的正常区间差着几十度：
 * SoC 结温 40~70 ℃ 属正常工作范围，要到 85 ℃ 附近才触发内核降频；
 * 电池温度则 45 ℃ 已接近告警线。曾经把二者写成 `cpu.tempC ?: batteryTempC`
 * 共用 50 ℃/42 ℃ 阈值，结果 CPU 结温常年 50~60 ℃ 被误判成「温度过高」，
 * 与同一屏里「电池健康 良好」自相矛盾。
 */
private fun evaluateHealth(
    privilegeAvailable: Boolean,
    socTempC: Float?,
    batteryTempC: Float?,
    memPercent: Float,
    availKb: Long,
    levelPercent: Int,
    charging: Boolean,
): Health {
    // 判据是「有没有提权通道」，不是「有没有 root」。
    // 用能力表而不是 rootAvailable，可以让门控逻辑在通道增减时保持一致。
    if (!privilegeAvailable) {
        return Health(
            level = Tone.Warn,
            title = "未启用提权通道",
            detail = "CPU 占用、网络、磁盘 IO 等需要 root 身份的数据不可读；" +
                "可在设置 → 权限与诊断中完成 Root 授权",
        )
    }
    // SoC 结温阈值按内核 thermal 的降频尺度取：85 ℃ 接近关核/降频，72 ℃ 是持续满载的预警线
    if (socTempC != null && socTempC >= 85f) {
        return Health(
            level = Tone.Danger,
            title = "CPU 结温 %.1f ℃".format(socTempC),
            detail = "内核可能正在降频，建议暂停高负载任务",
        )
    }
    if (memPercent >= 92f) {
        return Health(
            level = Tone.Danger,
            title = "内存接近耗尽",
            detail = "可用仅 ${fmtGb(availKb)}，建议清理内存",
        )
    }
    // 电池温度阈值按锂电池的安全尺度取：45 ℃ 已接近厂商告警线
    if (batteryTempC != null && batteryTempC >= 45f) {
        return Health(
            level = Tone.Danger,
            title = "电池温度 %.1f ℃".format(batteryTempC),
            detail = if (charging) "充电中发热，建议降低充电功率或暂停使用" else "建议暂停高负载任务",
        )
    }
    if (socTempC != null && socTempC >= 72f) {
        return Health(
            level = Tone.Warn,
            title = "CPU 结温偏高 %.1f ℃".format(socTempC),
            detail = "可用内存 ${fmtGb(availKb)} · 占用 %.0f%%".format(memPercent),
        )
    }
    if (memPercent >= 82f) {
        return Health(
            level = Tone.Warn,
            title = "内存占用偏高",
            detail = "已用 %.0f%%，可用 ${fmtGb(availKb)}".format(memPercent),
        )
    }
    val parts = mutableListOf<String>()
    parts += "无降频"
    parts += "内存充足"
    // 温度与可用内存已作为英雄卡下方的三个小读数（带来源标签）给出，结论行不再重复
    if (charging) parts += "充电中"
    if (levelPercent in 0..15) parts += "电量偏低"
    return Health(
        level = if (levelPercent in 0..15) Tone.Warn else Tone.Ok,
        title = if (levelPercent in 0..15) "电量偏低 $levelPercent%" else "系统正常",
        detail = parts.joinToString(" · "),
    )
}

/**
 * 剩余可用时长估算。
 *
 * 用「当前满电容量 × 电量百分比 ÷ 当前电流」推算，
 * 放电电流不可读时退回一句明确的状态文案，而不是显示一个假数字。
 */
internal fun batteryRemainingText(battery: BatteryInfo, charging: Boolean): String {
    if (charging) return "充电中"
    val level = battery.levelPercent
    if (level < 0) return "电量不可读"
    val ua = kotlin.math.abs(battery.currentNowUa)
    val full = battery.chargeFullUah
    if (full <= 0L || ua < 1000) return "电流不可读"
    val hours = full * (level / 100f) / ua
    return when {
        hours >= 1f -> "可用约 %.1f 小时".format(hours)
        hours > 0f -> "可用约 %.0f 分钟".format(hours * 60)
        else -> "电流不可读"
    }
}

/** 自动缩放上限：取数据峰值与参考值中的较大者，并向上取整到易读刻度 */
internal fun autoMax(values: List<Float>, reference: Float, floor: Float): Float {
    val peak = (values.maxOrNull() ?: 0f).coerceAtLeast(reference)
    val base = peak.coerceAtLeast(floor)
    val step = when {
        base <= 10f -> 1f
        base <= 100f -> 10f
        base <= 1000f -> 100f
        base <= 5000f -> 500f
        else -> 1000f
    }
    return kotlin.math.ceil(base / step) * step
}

internal fun fmtGb(kb: Long): String {
    if (kb <= 0L) return "-"
    val gb = kb / 1024f / 1024f
    return if (gb >= 1f) "%.2f GB".format(gb) else "%.0f MB".format(kb / 1024f)
}

internal fun gb(percent: Float, totalKb: Long): String {
    if (totalKb <= 0L) return "-"
    return fmtGb((totalKb * percent / 100f).toLong())
}
