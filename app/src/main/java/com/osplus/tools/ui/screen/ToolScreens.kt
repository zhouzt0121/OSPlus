package com.osplus.tools.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.osplus.tools.core.AppManager
import com.osplus.tools.core.BootApply
import com.osplus.tools.core.ChargeControl
import com.osplus.tools.core.Diagnostics
import com.osplus.tools.core.RiskLevel
import com.osplus.tools.core.TuningPreset
import com.osplus.tools.ui.components.ActionButton
import com.osplus.tools.ui.components.CardTitle
import com.osplus.tools.ui.components.ChoiceChip
import com.osplus.tools.ui.components.InfoRow
import com.osplus.tools.ui.components.NoticeBanner
import com.osplus.tools.ui.components.OsButtonStyle
import com.osplus.tools.ui.components.OsSlider
import com.osplus.tools.ui.components.OsTextButton
import com.osplus.tools.ui.components.PrefDivider
import com.osplus.tools.ui.components.PrefGroup
import com.osplus.tools.ui.components.PrefItem
import com.osplus.tools.ui.components.PrefRadio
import com.osplus.tools.ui.components.PrefSwitch
import com.osplus.tools.ui.components.ResultLog
import com.osplus.tools.ui.components.RiskBanner
import com.osplus.tools.ui.components.RiskTag
import com.osplus.tools.ui.components.CountFlow
import com.osplus.tools.ui.components.NumberFlowText
import com.osplus.tools.ui.components.SearchField
import com.osplus.tools.ui.components.SearchLogic
import com.osplus.tools.ui.components.OsCard
import com.osplus.tools.ui.components.SegmentedTabs
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.components.TransientMessage
import com.osplus.tools.ui.components.UsageBar
import com.osplus.tools.ui.components.pageContentPadding
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.vm.ToolsViewModel
import com.osplus.tools.ui.components.WriteConfirmSheet
import com.osplus.tools.ui.components.WriteChange
import com.osplus.tools.ui.components.WritePhase
import com.osplus.tools.ui.components.ResultLines
import com.osplus.tools.core.TuningExtras
import com.osplus.tools.core.Shell
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.osplus.tools.ui.components.PendingWrite
import com.osplus.tools.ui.components.PendingWriteSheet
import com.osplus.tools.ui.components.SkeletonCard
import com.osplus.tools.ui.components.StateCard
import com.osplus.tools.ui.components.StateKind
import com.osplus.tools.ui.components.StatusBanner
import com.osplus.tools.ui.components.Tone
import com.osplus.tools.ui.components.WriteCardHeader
import com.osplus.tools.ui.components.freshReadback
import com.osplus.tools.ui.components.rememberWriteRunner
import com.osplus.tools.ui.theme.OsSpace

/*
 * 3.0.0 新功能页面（全部 COUI 组件：Group / Item / Switch / Slider / Dialog）。
 *
 * 每页统一结构（沿用 2.9.0 提案）：风险等级 → 当前值 → 可选范围 → 修改控件 → 生效状态（回读日志）。
 */

// ───────────────────────────── 调优预设（嵌在调优页顶部） ─────────────────────────────

/** 调优页顶部的预设卡片。确认 → 写入中 → 回读结论走 [PendingWriteSheet]，结论来自 presetLog。 */
@Composable
fun PresetCard(tools: ToolsViewModel, enabled: Boolean) {
    val c = osColors()
    val current by tools.preset.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val log by tools.presetLog.collectAsStateWithLifecycle()
    val runner = rememberWriteRunner(tools.busy)
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<TuningPreset?>(null) }

    fun askPreset(p: TuningPreset) {
        preview = p
        scope.launch {
            // 变更表：只读计算各簇「当前上下限 → 预设上下限」
            val changes = runCatching {
                TuningExtras.clusters().map { cl ->
                    val (lo, hi) = TuningExtras.presetLimits(p, cl)
                    val base = "/sys/devices/system/cpu/cpu${cl.first}/cpufreq"
                    val curLo = Shell.readNode("$base/scaling_min_freq")?.trim()?.toLongOrNull()
                    val curHi = Shell.readNode("$base/scaling_max_freq")?.trim()?.toLongOrNull()
                    WriteChange(
                        target = cl.label,
                        current = if (curLo != null && curHi != null) "${curLo / 1000}–${curHi / 1000}" else null,
                        next = "${lo / 1000}–${hi / 1000} MHz",
                    )
                }
            }.getOrDefault(emptyList())
            val tap = LogTap(tools.presetLog, replace = true)
            runner.ask(
                PendingWrite(
                    title = "应用「${p.label}」预设？",
                    risk = RiskLevel.Caution,
                    changes = changes,
                    summary = p.summary + "。会立即改写全部 CPU 簇的频率上下限。",
                    restoreHint = "切回「均衡」即恢复硬件全范围。",
                    action = tap.wrap { tools.applyPreset(p) },
                    readback = tap::read,
                ),
            )
        }
    }

    OsCard {
        WriteCardHeader("调优预设", RiskLevel.Caution, current = current?.let { "当前：${it.label}" } ?: "未应用")
        Spacer(Modifier.height(OsSpace.m))
        SegmentedTabs(
            items = TuningPreset.entries.map { it.label },
            selectedIndex = current?.ordinal ?: -1,
            onSelect = { askPreset(TuningPreset.entries[it]) },
            enabled = enabled && !busy,
        )
        Spacer(Modifier.height(OsSpace.s))
        Text(
            (if (runner.pending != null) preview else current)?.summary
                ?: "保留系统调速器，只调整各频率簇的上下限；写后回读校验。",
            style = OsType.caption,
            color = c.text3,
        )
        if (log.isNotEmpty()) {
            Spacer(Modifier.height(OsSpace.s))
            ResultLines(log)
        }
    }
    PendingWriteSheet(runner)
}

/**
 * 回读来源的「前后快照」。
 * - 追加型日志（新结果插到表头，如 CPU 高级 / 充电）：确认时记下日志，写完只取新出现的那行；
 *   日志没变时退回一次性消息并标 ✗，绝不把旧结论当成这次的结果。
 * - 整表替换型日志（[replace]，如预设 / ZRAM 算法）：执行层每次真正执行都会重写整表，
 *   所以写完直接取整表；若执行层在前置闸门处拒绝（只发消息不写日志），以该消息作 ✗ 结论。
 */
private class LogTap(
    private val log: StateFlow<List<String>>,
    private val message: StateFlow<String?>? = null,
    private val clearMessage: () -> Unit = {},
    private val replace: Boolean = false,
) {
    private var before: List<String> = emptyList()

    fun wrap(write: () -> Unit): () -> Unit = {
        before = log.value
        clearMessage()
        write()
    }

    fun read(): List<String> =
        if (replace) message?.value?.let { listOf("✗ $it") } ?: log.value
        else freshReadback(before, log.value, message?.value)
}

// ───────────────────────────── CPU 高级 ─────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CpuAdvancedScreen(tools: ToolsViewModel) {
    val c = osColors()
    val st by tools.cpuAdv.collectAsStateWithLifecycle()
    val log by tools.cpuAdvLog.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val runner = rememberWriteRunner(tools.busy)
    var editCpuset by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(Unit) { tools.refreshCpuAdvanced() }

    fun askWrite(title: String, risk: RiskLevel, change: WriteChange, restore: String, summary: String?, write: () -> Unit) {
        val tap = LogTap(tools.cpuAdvLog)
        runner.ask(
            PendingWrite(
                title = title,
                risk = risk,
                changes = listOf(change),
                restoreHint = restore,
                summary = summary,
                action = tap.wrap(write),
                readback = tap::read,
            ),
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        item {
            RiskBanner(
                RiskLevel.High,
                "下线核心、改 CPUSET 分组可能导致掉帧、发热或系统卡死。CPU0 不可下线；" +
                    "所有改动重启后失效（除非加入开机自动套用）。",
            )
        }
        if (!st.loaded) {
            item { SkeletonCard(lines = 4) }
            item { SkeletonCard(lines = 2) }
            return@LazyColumn
        }

        item {
            PrefGroup(title = "核心上下线", footer = "离线的核心不参与调度，可降低待机功耗；游戏场景请保持全部在线。") {
                st.cores.forEachIndexed { i, (core, online) ->
                    if (i > 0) PrefDivider()
                    val cluster = st.clusters.firstOrNull { core in it.cores }
                    PrefSwitch(
                        title = "CPU$core",
                        summary = cluster?.let { "${it.label} · 最高 ${it.hwMaxKhz / 1000} MHz" } ?: if (core == 0) "引导核，不可下线" else null,
                        checked = online,
                        enabled = core != 0 && !busy,
                        onCheckedChange = { want ->
                            // 上线是恢复动作，直接写；下线走确认面板（高风险）
                            if (want) {
                                tools.setCoreOnline(core, true)
                            } else {
                                askWrite(
                                    title = "下线 CPU$core？",
                                    risk = RiskLevel.High,
                                    change = WriteChange("cpu$core/online", "1（在线）", "0（离线）"),
                                    restore = "在此重新打开开关即上线；重启后全部核心自动恢复在线。",
                                    summary = "离线后该核心不再参与调度，负载集中到其余核心。",
                                ) { tools.setCoreOnline(core, false) }
                            }
                        },
                    )
                }
            }
        }

        item {
            PrefGroup(title = "CPUSET 分组", footer = "点击分组修改可用核心，格式如 0-3 或 0-3,6。") {
                if (st.cpusets.isEmpty()) {
                    PrefItem(title = "不可读", summary = "cpuset 节点需要 Root，或系统使用了不同的 cgroup 布局")
                }
                st.cpusets.forEachIndexed { i, (group, cpus) ->
                    if (i > 0) PrefDivider()
                    PrefItem(title = group, value = cpus, onClick = { editCpuset = group to cpus }, enabled = !busy)
                }
            }
        }

        item {
            val io = st.io
            if (io == null) {
                StateCard(StateKind.Unavailable, "I/O 调度器不可用", body = "未找到主存储的调度器节点")
            } else {
                OsCard {
                    WriteCardHeader("I/O 调度器", RiskLevel.Caution, current = "${io.node} · 当前 ${io.current ?: "—"}")
                    Spacer(Modifier.height(OsSpace.s))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(OsSpace.s), verticalArrangement = Arrangement.spacedBy(OsSpace.s)) {
                        io.options.forEach { opt ->
                            ChoiceChip(opt, selected = opt == io.current, enabled = !busy, onClick = {
                                if (opt != io.current) {
                                    askWrite(
                                        title = "切换 I/O 调度器为 $opt？",
                                        risk = RiskLevel.Caution,
                                        change = WriteChange("全部 sd* 块设备", io.current, opt),
                                        restore = "选回 ${io.current ?: "原调度器"} 即恢复；重启后恢复系统默认。",
                                        summary = "改变存储读写排队策略，影响应用启动与大文件读写的延迟。",
                                    ) { tools.setIoScheduler(opt) }
                                }
                            })
                        }
                    }
                }
            }
        }
        item { ResultLog(log) }
    }

    editCpuset?.let { (group, cpus) ->
        val value = rememberTextFieldState(initialText = cpus)
        InputDialog(
            state = value,
            onDismissRequest = { editCpuset = null },
            title = "修改 $group",
            message = "可用核心列表，例如 0-3 或 0-7",
            placeholder = cpus,
            clearContentDescription = "清空",
            confirmAction = CouiDialogAction("下一步", {
                val next = value.text.toString().trim()
                editCpuset = null
                if (next != cpus) {
                    askWrite(
                        title = "修改 CPUSET「$group」？",
                        risk = RiskLevel.High,
                        change = WriteChange("$group/cpus", cpus, next),
                        restore = "把分组改回 $cpus 即恢复；重启后恢复系统默认分组。",
                        summary = "该分组内的任务只会被调度到新的核心集合上；核心过少会明显卡顿。",
                    ) { tools.setCpuset(group, next) }
                }
            }, enabled = value.text.toString().matches(Regex("[0-9,\\-]+"))),
            dismissAction = CouiDialogAction("取消", { editCpuset = null }),
        )
    }
    PendingWriteSheet(runner)
}

// ───────────────────────────── ZRAM 压缩 ─────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZramAdvancedScreen(tools: ToolsViewModel) {
    val c = osColors()
    val z by tools.zram.collectAsStateWithLifecycle()
    val log by tools.zramLog.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val msg by tools.message.collectAsStateWithLifecycle()
    val runner = rememberWriteRunner(tools.busy)
    LaunchedEffect(Unit) { tools.refreshZram() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        item { TransientMessage(msg) { tools.clearMessage() } }
        item {
            RiskBanner(
                RiskLevel.Caution,
                "切换压缩算法需要重建交换分区：已换出的页会被读回物理内存，内存紧张时会卡顿数秒。" +
                    "受内存详情页的 ZRAM 调整闸门约束。",
            )
        }
        val s = z
        if (s == null) {
            item { SkeletonCard(lines = 5) }
            item { SkeletonCard(lines = 2) }
        } else {
            item {
                OsCard {
                    CardTitle("压缩统计")
                    Spacer(Modifier.height(OsSpace.s))
                    InfoRow("容量", if (s.disksizeBytes > 0) "${s.disksizeBytes / 1048576} MB" else "未启用")
                    InfoRow("原始数据", if (s.origBytes >= 0) "${s.origBytes / 1048576} MB" else "—")
                    InfoRow("压缩后", if (s.comprBytes >= 0) "${s.comprBytes / 1048576} MB" else "—")
                    InfoRow("实际占用", if (s.memUsedBytes >= 0) "${s.memUsedBytes / 1048576} MB" else "—")
                    InfoRow(
                        "压缩比",
                        if (s.ratio > 0) "%.2f : 1".format(s.ratio) else "—",
                        emphasis = true,
                        valueColor = c.accent,
                    )
                    if (s.ratio > 0) {
                        Spacer(Modifier.height(OsSpace.s))
                        UsageBar((1f / s.ratio.toFloat()).coerceIn(0f, 1f), c.accent)
                    }
                    InfoRow("压缩流", if (s.maxCompStreams > 0) "${s.maxCompStreams}" else "—")
                    InfoRow("回写设备", s.backingDev ?: "无")
                    s.hybridSwap?.let { InfoRow("Hybrid Swap", it) }
                    s.smartSwap?.let { InfoRow("Smart Swap", it) }
                }
            }
            item {
                OsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CardTitle("压缩算法")
                        Spacer(Modifier.width(OsSpace.s))
                        RiskTag(RiskLevel.Caution)
                        Spacer(Modifier.weight(1f))
                        Text("当前 ${s.algorithm ?: "—"}", style = OsType.caption, color = c.text2)
                    }
                    Spacer(Modifier.height(OsSpace.s))
                    if (s.algorithms.isEmpty()) {
                        Text("comp_algorithm 不可读", style = OsType.caption, color = c.text2)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(OsSpace.s), verticalArrangement = Arrangement.spacedBy(OsSpace.s)) {
                            s.algorithms.forEach { a ->
                                ChoiceChip(a, selected = a == s.algorithm, enabled = !busy, onClick = {
                                    if (a == s.algorithm) return@ChoiceChip
                                    val tap = LogTap(tools.zramLog, tools.message, tools::clearMessage, replace = true)
                                    runner.ask(
                                        PendingWrite(
                                            title = "切换 ZRAM 压缩算法为 $a？",
                                            risk = RiskLevel.Caution,
                                            changes = listOf(
                                                WriteChange("comp_algorithm", s.algorithm, a),
                                                WriteChange(
                                                    "交换分区",
                                                    if (s.disksizeBytes > 0) "${s.disksizeBytes / 1048576} MB 在用" else "未启用",
                                                    "重建",
                                                ),
                                            ),
                                            summary = "将执行 swapoff → reset → 写入算法 → 恢复容量 → swapon，" +
                                                "已换出的页会读回物理内存，过程可能持续数十秒。",
                                            restoreHint = "选回 ${s.algorithm ?: "原算法"} 再重建一次即可；重启后恢复系统默认。",
                                            confirmLabel = "切换",
                                            action = tap.wrap { tools.setZramAlgorithm(a) },
                                            readback = tap::read,
                                        ),
                                    )
                                })
                            }
                        }
                        Spacer(Modifier.height(OsSpace.s))
                        Text(
                            "lz4：最快，压缩比低；zstd：压缩比高，CPU 开销大；lzo-rle：折中。",
                            style = OsType.micro,
                            color = c.text3,
                        )
                    }
                }
            }
            item {
                var sw by remember(s.swappiness) { mutableFloatStateOf(s.swappiness.coerceAtLeast(0).toFloat()) }
                OsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CardTitle("swappiness")
                        Spacer(Modifier.width(OsSpace.s))
                        RiskTag(RiskLevel.Routine)
                        Spacer(Modifier.weight(1f))
                        NumberFlowText("${sw.toInt()}", style = OsType.metricM, color = c.accent)
                    }
                    Spacer(Modifier.height(OsSpace.s))
                    OsSlider(
                        value = sw,
                        onValueChange = { sw = it },
                        valueRange = 0f..200f,
                        enabled = !busy && s.swappiness >= 0,
                        onValueChangeFinished = { tools.setSwappiness(sw.toInt()) },
                    )
                    Text("越大越积极地把冷页换入 ZRAM；内核 5.8+ 上限为 200。", style = OsType.micro, color = c.text3)
                }
            }
        }
        item { ResultLog(log) }
    }

    PendingWriteSheet(runner)
}

// ───────────────────────────── 充电控制 ─────────────────────────────

@Composable
fun ChargeControlScreen(tools: ToolsViewModel) {
    val c = osColors()
    val st by tools.charge.collectAsStateWithLifecycle()
    val log by tools.chargeLog.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val prefs by tools.guardPrefs.collectAsStateWithLifecycle()
    val guard by tools.guard.collectAsStateWithLifecycle()
    val runner = rememberWriteRunner(tools.busy)
    LaunchedEffect(Unit) { tools.refreshCharge() }

    fun askCharge(title: String, change: WriteChange, restore: String, summary: String, write: () -> Unit) {
        val tap = LogTap(tools.chargeLog)
        runner.ask(
            PendingWrite(
                title = title,
                risk = RiskLevel.Caution,
                changes = listOf(change),
                restoreHint = restore,
                summary = summary,
                action = tap.wrap(write),
                readback = tap::read,
            ),
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        item {
            RiskBanner(
                RiskLevel.Caution,
                "充电节点因机型而异，多数机型只开放部分节点；写入后回读校验，" +
                    "未生效说明节点不可写或被厂商充电策略覆盖。",
            )
        }
        val s = st
        if (s == null) {
            item { SkeletonCard(lines = 4) }
            item { SkeletonCard(lines = 2) }
            return@LazyColumn
        }
        item {
            OsCard {
                CardTitle("电池状态")
                Spacer(Modifier.height(OsSpace.s))
                InfoRow("电量", if (s.levelPercent >= 0) "${s.levelPercent}%" else "—", emphasis = true)
                InfoRow("状态", when {
                    s.charging -> "充电中"
                    s.plugged -> "已接电源（未充电）"
                    else -> "未接电源"
                })
                InfoRow("温度", if (!s.tempC.isNaN()) "%.1f ℃".format(s.tempC) else "—")
                InfoRow("循环次数", if (s.cycleCount >= 0) "${s.cycleCount} 次" else "不可读")
                InfoRow(
                    "健康度",
                    if (s.healthPercent > 0) "%.1f%%（%d / %d mAh）".format(
                        s.healthPercent, s.chargeFullUah / 1000, s.chargeFullDesignUah / 1000,
                    ) else "不可读",
                )
            }
        }
        item {
            var idx by remember(s.limitMa) {
                mutableIntStateOf(ChargeControl.limitStepsMa.indexOfFirst { it >= s.limitMa }.let { if (it < 0) ChargeControl.limitStepsMa.size else it })
            }
            val labels = ChargeControl.limitStepsMa.map { "$it" } + "不限"
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardTitle("充电电流上限")
                    Spacer(Modifier.width(OsSpace.s))
                    RiskTag(RiskLevel.Caution)
                    Spacer(Modifier.weight(1f))
                    Text(if (s.limitMa > 0) "当前 ${s.limitMa} mA" else "不可读", style = OsType.caption, color = c.text2)
                }
                Spacer(Modifier.height(OsSpace.xs))
                Text(s.limitNode ?: "未找到可读的限流节点", style = OsType.micro, color = c.text3)
                Spacer(Modifier.height(OsSpace.s))
                Text("目标：${labels[idx]}${if (idx < ChargeControl.limitStepsMa.size) " mA" else ""}", style = OsType.body2Strong)
                OsSlider(
                    value = idx.toFloat(),
                    onValueChange = { idx = it.toInt().coerceIn(0, labels.lastIndex) },
                    valueRange = 0f..labels.lastIndex.toFloat(),
                    steps = labels.size - 2,
                    enabled = s.limitNode != null && !busy,
                )
                Spacer(Modifier.height(OsSpace.s))
                OsTextButton(
                    "应用",
                    onClick = {
                        val ma = ChargeControl.limitStepsMa.getOrElse(idx) { -1 }
                        askCharge(
                            title = if (ma > 0) "把充电电流限制为 $ma mA？" else "取消充电限流？",
                            change = WriteChange(
                                s.limitNode?.substringAfterLast('/') ?: "电流上限",
                                if (s.limitMa > 0) "${s.limitMa} mA" else null,
                                if (ma > 0) "$ma mA" else "不限（${ChargeControl.limitStepsMa.last()} mA）",
                            ),
                            restore = "滑到「不限」并应用即恢复；部分机型重启或重新插拔后由厂商策略覆盖。",
                            summary = "限流会延长充电时间、降低发热；厂商快充策略可能覆盖该值。",
                        ) { tools.setChargeLimit(ma) }
                    },
                    enabled = s.limitNode != null && !busy,
                    style = OsButtonStyle.Primary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            PrefGroup(
                title = "暂停充电（旁路）",
                footer = s.pauseNode?.let { "节点：$it。暂停后电池不再充电，整机继续由适配器供电。" }
                    ?: "未找到可读的停充节点，本机不支持。",
            ) {
                PrefSwitch(
                    title = "暂停充电",
                    summary = if (s.paused) "已暂停" else "正常充电",
                    checked = s.paused,
                    enabled = s.pauseNode != null && !busy,
                    onCheckedChange = { pause ->
                        // 恢复充电是复原动作，直接写；暂停（旁路供电）走确认面板
                        if (!pause) {
                            tools.setChargePaused(false)
                        } else {
                            askCharge(
                                title = "暂停充电（旁路供电）？",
                                change = WriteChange(s.pauseNode?.substringAfterLast('/') ?: "停充节点", "正常充电", "暂停充电"),
                                restore = "关闭此开关即恢复充电；拔掉电源或重启后多数机型自动恢复。",
                                summary = "电池停止充电，整机改由适配器直接供电。",
                            ) { tools.setChargePaused(true) }
                        }
                    },
                )
            }
        }
        item {
            var cap by remember(prefs.capPercent) { mutableFloatStateOf(prefs.capPercent.toFloat()) }
            var temp by remember(prefs.thermalC) { mutableFloatStateOf(prefs.thermalC.toFloat()) }
            PrefGroup(
                title = "充电守护",
                footer = "守护监听系统电池广播，仅在 OSPlus 进程存活期间生效——建议同时开启「实时任务通知」保活。" +
                    (guard.lastAction.takeIf { it.isNotEmpty() }?.let { "\n最近动作：$it" } ?: ""),
            ) {
                PrefSwitch(
                    title = "电量上限 ${cap.toInt()}%",
                    summary = "达到上限暂停充电，回落 5% 后恢复（需要停充节点）",
                    checked = prefs.capEnabled,
                    enabled = s.pauseNode != null,
                    onCheckedChange = { tools.setChargeCap(it, cap.toInt()) },
                )
                Column(Modifier.padding(horizontal = OsSpace.l, vertical = OsSpace.xs)) {
                    OsSlider(
                        value = cap,
                        onValueChange = { cap = it },
                        valueRange = 50f..100f,
                        steps = 9,
                        onValueChangeFinished = { tools.setChargeCap(prefs.capEnabled, cap.toInt()) },
                    )
                }
                PrefDivider()
                PrefSwitch(
                    title = "温度降流 ${temp.toInt()}℃",
                    summary = "电池温度超过阈值降到 ${com.osplus.tools.core.ChargeGuard.throttleMa} mA，回落 2℃ 后恢复",
                    checked = prefs.thermalEnabled,
                    enabled = s.limitNode != null,
                    onCheckedChange = { tools.setChargeThermal(it, temp.toInt()) },
                )
                Column(Modifier.padding(horizontal = OsSpace.l, vertical = OsSpace.xs)) {
                    OsSlider(
                        value = temp,
                        onValueChange = { temp = it },
                        valueRange = 35f..50f,
                        steps = 14,
                        onValueChangeFinished = { tools.setChargeThermal(prefs.thermalEnabled, temp.toInt()) },
                    )
                }
            }
        }
        item { ResultLog(log) }
    }
    PendingWriteSheet(runner)
}

// ───────────────────────────── 应用管理 ─────────────────────────────

@Composable
fun AppManagerScreen(tools: ToolsViewModel) {
    val c = osColors()
    val apps by tools.apps.collectAsStateWithLifecycle()
    val loading by tools.appsLoading.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val mode by tools.freezeMode.collectAsStateWithLifecycle()
    val msg by tools.message.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<AppManager.AppEntry?>(null) }
    val runner = rememberWriteRunner(tools.busy)
    LaunchedEffect(Unit) { tools.refreshApps() }

    // 冻结走确认面板；回读 = 执行层重新列出应用后该包的真实状态（不看提示文案）
    fun askFreeze(a: AppManager.AppEntry) {
        val m = mode
        val disable = m == AppManager.FreezeMode.Disable
        runner.ask(
            PendingWrite(
                title = "${m.label}「${a.label}」？",
                risk = if (disable) RiskLevel.High else RiskLevel.Caution,
                changes = listOf(
                    WriteChange(
                        if (disable) "pm disable-user" else "pm suspend",
                        "运行中",
                        if (disable) "已停用" else "已挂起",
                    ),
                ),
                summary = a.packageName + "\n" + m.summary,
                restoreHint = if (disable) "在应用管理中点该应用 →「解冻」（pm enable）；停用期间图标隐藏，只能从这里恢复。"
                else "在应用管理中点该应用 →「解冻」（pm unsuspend），图标随即恢复。",
                confirmLabel = m.label,
                action = { tools.clearMessage(); tools.toggleFreeze(a) },
                readback = {
                    val now = tools.apps.value.firstOrNull { it.packageName == a.packageName }
                    when {
                        now == null -> listOfNotNull(tools.message.value?.let { "✗ $it" }).ifEmpty { listOf("✗ 回读失败：应用列表中找不到 ${a.packageName}") }
                        now.frozen -> listOf("「${a.label}」回读为${if (now.suspended) "已挂起" else "已停用"} ✓")
                        else -> listOf("「${a.label}」回读仍未冻结 ✗") + listOfNotNull(tools.message.value)
                    }
                },
            ),
        )
    }

    val filters = listOf("全部", "用户", "系统", "已冻结")
    val shown = remember(apps, query, filter) {
        SearchLogic.filterRanked(
            items = apps,
            query = query,
            label = { it.label },
            secondary = { it.packageName },
            extraMatch = { a ->
                when (filter) {
                    1 -> !a.system
                    2 -> a.system
                    3 -> a.frozen
                    else -> true
                }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.s),
    ) {
        item { TransientMessage(msg) { tools.clearMessage() } }
        item { SearchField(query, { query = it }, "搜索应用名或包名") }
        item { SegmentedTabs(filters, filter, { filter = it }) }
        item {
            if (loading) {
                Text("正在读取应用列表…", style = OsType.caption, color = c.text2)
            } else {
                CountFlow(
                    prefix = "共 ",
                    count = shown.size,
                    suffix = " 个 · 冻结方式：${mode.label}",
                    style = OsType.caption,
                    color = c.text2,
                )
            }
        }
        item {
            PrefGroup(title = "冻结方式") {
                AppManager.FreezeMode.entries.forEachIndexed { i, m ->
                    if (i > 0) PrefDivider()
                    PrefRadio(title = m.label, summary = m.summary, selected = m == mode, onSelect = { tools.setFreezeMode(m) })
                }
            }
        }
        if (loading && apps.isEmpty()) {
            item { SkeletonCard(lines = 4) }
        } else if (shown.isEmpty()) {
            item { StateCard(StateKind.Empty, "没有匹配的应用", body = "换个关键词或切换筛选") }
        }
        // 分批放入 Group：一个 Group 容纳全部上百行会让单个条目过大、滚动卡顿
        val chunks = shown.chunked(30)
        items(chunks.size) { ci ->
            PrefGroup {
                chunks[ci].forEachIndexed { i, a ->
                    if (i > 0) PrefDivider()
                    PrefItem(
                        title = a.label,
                        summary = a.packageName + if (a.system) " · 系统" else "",
                        value = when {
                            a.protected -> "受保护"
                            a.suspended -> "已挂起"
                            a.disabled -> "已停用"
                            else -> null
                        },
                        valueColor = when {
                            a.protected -> c.text3
                            a.frozen -> c.warn
                            else -> c.text2
                        },
                        onClick = { selected = a },
                        enabled = !busy,
                    )
                }
            }
        }
    }

    selected?.let { a ->
        Dialog(
            onDismissRequest = { selected = null },
            title = a.label,
            message = buildString {
                append(a.packageName)
                if (a.protected) append("\n\n受保护应用：冻结会导致系统界面、输入法或 Google 服务不可用，已禁止。")
                else if (a.frozen) append("\n\n当前已冻结（${if (a.suspended) "挂起" else "停用"}）。")
                else append("\n\n将以「${mode.label}」方式冻结：${mode.summary}")
            },
            confirmAction = CouiDialogAction(
                if (a.frozen) "解冻" else "冻结",
                {
                    selected = null
                    if (a.frozen) tools.toggleFreeze(a) else askFreeze(a)
                },
                enabled = !a.protected || a.frozen,
            ),
            neutralAction = CouiDialogAction("全量编译（speed）", {
                tools.startCompile(AppManager.CompileMode.Speed, listOf(a.packageName))
                selected = null
            }),
            dismissAction = CouiDialogAction("取消", { selected = null }),
        )
    }
    PendingWriteSheet(runner)
}

// ───────────────────────────── Dex2Oat ─────────────────────────────

@Composable
fun Dex2OatScreen(tools: ToolsViewModel) {
    val c = osColors()
    val prog by tools.compile.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val msg by tools.message.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(AppManager.CompileMode.SpeedProfile) }
    var scope by rememberSaveable { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        item { TransientMessage(msg) { tools.clearMessage() } }
        item {
            RiskBanner(
                RiskLevel.Caution,
                "批量编译耗时长（几十分钟）、耗电高、发热明显，建议充电时进行。" +
                    "编译产物会占用额外存储；「重置编译」可回到安装时状态。",
            )
        }
        item {
            PrefGroup(title = "编译模式") {
                AppManager.CompileMode.entries.forEachIndexed { i, m ->
                    if (i > 0) PrefDivider()
                    PrefRadio(title = "${m.label}（${m.filter}）", summary = m.summary, selected = m == mode, onSelect = { mode = m }, enabled = !prog.running)
                }
            }
        }
        item {
            OsCard {
                CardTitle("编译范围")
                Spacer(Modifier.height(OsSpace.s))
                SegmentedTabs(listOf("第三方应用", "全部应用"), scope, { scope = it }, enabled = !prog.running)
                Spacer(Modifier.height(OsSpace.s))
                if (prog.running) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("进度 ", style = OsType.metricM)
                        NumberFlowText(prog.done.toString(), style = OsType.metricM, color = c.text1)
                        Text(" / ", style = OsType.metricM)
                        NumberFlowText(prog.total.toString(), style = OsType.metricM, color = c.text1)
                    }
                    Spacer(Modifier.height(OsSpace.s))
                    UsageBar(if (prog.total > 0) prog.done.toFloat() / prog.total else 0f, c.accent)
                    Spacer(Modifier.height(OsSpace.s))
                    Text(prog.current, style = OsType.micro, color = c.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(OsSpace.s))
                    OsTextButton("停止", onClick = { tools.cancelCompile() }, style = OsButtonStyle.Danger, modifier = Modifier.fillMaxWidth())
                } else {
                    OsTextButton(
                        "开始编译",
                        onClick = { confirm = true },
                        style = OsButtonStyle.Primary,
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (prog.total > 0) {
                        Spacer(Modifier.height(OsSpace.s))
                        CountFlow(
                            prefix = "上次：成功 ",
                            count = prog.ok,
                            suffix = " / ${prog.total}",
                            style = OsType.caption,
                            color = c.text2,
                        )
                        if (prog.failed.isNotEmpty()) {
                            Text("失败：" + prog.failed.take(12).joinToString("、") + if (prog.failed.size > 12) " …" else "", style = OsType.micro, color = c.danger)
                        }
                    }
                }
            }
        }
        item {
            PrefGroup(title = "系统后台优化", footer = "触发系统自带的后台 dexopt 作业（与充电息屏时的自动优化相同），按系统默认策略编译。") {
                PrefItem(title = "立即执行后台优化", summary = "cmd package bg-dexopt-job", onClick = { tools.runBgDexopt() }, enabled = !busy && !prog.running)
            }
        }
    }

    if (confirm) {
        Dialog(
            onDismissRequest = { confirm = false },
            title = "开始批量编译？",
            message = "模式：${mode.label}（${mode.filter}）\n范围：${if (scope == 0) "第三方应用" else "全部应用"}\n过程中可随时停止。",
            confirmAction = CouiDialogAction("开始", { tools.compileScope(mode, scope); confirm = false }),
            dismissAction = CouiDialogAction("取消", { confirm = false }),
        )
    }
}

// ───────────────────────────── 开机自动套用 ─────────────────────────────

@Composable
fun BootApplyScreen(tools: ToolsViewModel) {
    val c = osColors()
    val st by tools.boot.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val msg by tools.message.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { tools.refreshBoot() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        item { TransientMessage(msg) { tools.clearMessage() } }
        item {
            PrefGroup(footer = "内核节点的改动在重启后全部失效。开启后，开机时会重放你最近一次成功应用的配置，并生成逐项报告。") {
                PrefSwitch(
                    title = "开机自动套用",
                    summary = if (st.enabled) "已开启" else "已关闭",
                    checked = st.enabled,
                    onCheckedChange = { tools.setBootEnabled(it) },
                )
            }
        }
        item {
            PrefGroup(title = "套用项目") {
                BootApply.Item.entries.forEachIndexed { i, item ->
                    if (i > 0) PrefDivider()
                    val saved = when (item) {
                        BootApply.Item.Preset -> st.preset ?: "未设置"
                        BootApply.Item.Charge -> if (st.chargeMa > 0) "${st.chargeMa} mA" else "未设置"
                        BootApply.Item.Zram -> listOfNotNull(st.zramAlgo, st.swappiness.takeIf { it >= 0 }?.let { "swappiness $it" })
                            .joinToString(" · ").ifEmpty { "未设置" }
                        BootApply.Item.Io -> st.io ?: "未设置"
                        BootApply.Item.Freeze -> "${st.frozen} 个应用"
                    }
                    PrefSwitch(
                        title = item.label,
                        summary = saved,
                        checked = st.items[item] == true,
                        enabled = st.enabled,
                        onCheckedChange = { tools.setBootItem(item, it) },
                    )
                }
            }
        }
        item {
            OsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardTitle("最近一次执行")
                    Spacer(Modifier.weight(1f))
                    Text(BootApply.formatTime(st.time), style = OsType.caption, color = c.text2)
                }
                Spacer(Modifier.height(OsSpace.s))
                val lines = st.report?.lines().orEmpty()
                if (lines.isEmpty()) Text("尚无执行记录", style = OsType.caption, color = c.text3)
                lines.forEach { Text(it, style = OsType.caption, color = if ("✗" in it) c.danger else if ("✓" in it) c.ok else c.text2) }
                Spacer(Modifier.height(OsSpace.s))
                Row(horizontalArrangement = Arrangement.spacedBy(OsSpace.s)) {
                    OsTextButton("立即执行一次", onClick = { tools.runBootNow() }, enabled = !busy, style = OsButtonStyle.Primary, modifier = Modifier.weight(1f))
                    OsTextButton("复制报告", onClick = { tools.copy("开机套用报告", st.report.orEmpty()) }, enabled = st.report != null, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// ───────────────────────────── 诊断 ─────────────────────────────

@Composable
fun DiagnosticsScreen(tools: ToolsViewModel) {
    val c = osColors()
    val env by tools.env.collectAsStateWithLifecycle()
    val checks by tools.checks.collectAsStateWithLifecycle()
    val busy by tools.busy.collectAsStateWithLifecycle()
    val msg by tools.message.collectAsStateWithLifecycle()
    var showCensus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (tools.env.value == null) tools.probeEnv() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = pageContentPadding(),
        verticalArrangement = Arrangement.spacedBy(OsSpace.m),
    ) {
        item { TransientMessage(msg) { tools.clearMessage() } }
        // DESIGN.md §5.3：诊断页顶部显示提权状态（排障第一步：权限通了吗）
        item {
            val e = env
            when {
                e == null -> SkeletonCard(lines = 1)
                e.root -> StatusBanner(Tone.Ok, "Root 已授权", body = "uid ${e.uid} · SELinux ${e.selinux}。下一步看节点是否可读。")
                else -> StatusBanner(Tone.Warn, "Root 不可用", body = "调优写入与多数厂商节点读取会失败。请在 root 管理器中授权 OSPlus 后重新探测。")
            }
        }
        item {
            val e = env
            PrefGroup(title = "运行环境", footer = "「Root 已授权」不等于「节点都可读写」：SELinux 会在 root 之下继续拦截，因此节点可读性单独统计。") {
                PrefItem(title = "Root", value = when {
                    e == null -> "探测中…"
                    e.root -> "可用（uid ${e.uid}）"
                    else -> "不可用"
                }, valueColor = if (e?.root == true) c.ok else c.text2)
                PrefDivider()
                PrefItem(title = "SELinux", value = e?.selinux ?: "—")
                PrefDivider()
                PrefItem(title = "安全上下文", summary = e?.seContext ?: "—")
                PrefDivider()
                PrefItem(title = "内核", summary = e?.kernel ?: "—")
                PrefDivider()
                PrefItem(title = "设备", summary = e?.rom ?: "—")
                PrefDivider()
                PrefItem(
                    title = "关键节点",
                    value = e?.let { "可读 ${it.readable} · 拒绝 ${it.denied} · 不存在 ${it.missing}" } ?: "—",
                    onClick = { showCensus = !showCensus },
                )
            }
        }
        if (showCensus) {
            item {
                OsCard {
                    CardTitle("节点普查")
                    Spacer(Modifier.height(OsSpace.s))
                    env?.census?.forEach { n ->
                        val (tag, col) = when (n.state) {
                            Diagnostics.NodeState.Ok -> "可读" to c.ok
                            Diagnostics.NodeState.Denied -> "拒绝" to c.warn
                            Diagnostics.NodeState.Missing -> "无" to c.text3
                        }
                        Row(Modifier.padding(vertical = OsSpace.xxs)) {
                            Text(tag, style = OsType.micro, color = col, modifier = Modifier.width(34.dp))
                            Column(Modifier.weight(1f)) {
                                Text(n.path, style = OsType.micro, color = c.text1)
                                if (n.sample.isNotBlank()) Text(n.sample, style = OsType.micro, color = c.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        item {
            PrefGroup(title = "自检", footer = "逐个数据源真实采样一次，记录成败与耗时，用于定位「某项数据不显示」。") {
                if (checks.isEmpty()) PrefItem(title = "尚未运行")
                checks.forEachIndexed { i, ck ->
                    if (i > 0) PrefDivider()
                    PrefItem(
                        title = (if (ck.ok) "✓ " else "✗ ") + ck.name,
                        summary = ck.detail,
                        value = "${ck.costMs} ms",
                        valueColor = if (ck.ok) c.text2 else c.danger,
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(OsSpace.s)) {
                ActionButton("重新探测", onClick = { tools.probeEnv() }, enabled = !busy, modifier = Modifier.weight(1f))
                ActionButton("运行自检", onClick = { tools.runSelfCheck() }, enabled = !busy, filled = true, modifier = Modifier.weight(1f))
            }
        }
        item {
            PrefGroup(footer = "导出到 Android/data/com.osplus.tools/files/osplus_logs/，包含环境、节点普查、自检、开机套用报告与日志片段。") {
                PrefItem(title = "导出诊断日志", onClick = { tools.exportLogs() }, enabled = !busy)
            }
        }
    }
}
