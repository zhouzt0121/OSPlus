package com.osplus.tools.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.osplus.tools.core.PrivilegeCapabilities
import com.osplus.tools.core.RiskLevel
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * 调优页专用小部件（3.1.0）。
 *
 * - [WriteRunner]：把「点确认 → 执行层忙碌 → 执行层空闲 → 读回读日志」这段时序收在一处，
 *   各详情页只描述「写什么」和「回读从哪来」，不再各自复制 PresetCard 里那段 snapshotFlow。
 * - [PendingWrite] + [PendingWriteSheet]：一次待确认写入的完整描述与它的确认面板。
 * - [PrivilegeStatusBar]：调优页顶部提权状态条（DESIGN.md §5.2 调优 1）。
 */

/** 一次待确认的 Root 写入：面板文案 + 执行动作 + 回读来源。 */
@Stable
class PendingWrite(
    val title: String,
    val risk: RiskLevel,
    val changes: List<WriteChange>,
    val restoreHint: String,
    val summary: String? = null,
    val confirmLabel: String = "应用",
    /** 发起写入（通常是 ViewModel 的 launchBusy 方法）。 */
    val action: () -> Unit,
    /** 执行层结束后读取回读日志（含 ✓ / ✗ 的行）。 */
    val readback: () -> List<String>,
)

/**
 * 写入时序控制器。阶段只由执行层的 busy 信号推进，结论只来自 [PendingWrite.readback]，
 * 界面不做乐观假设（DESIGN.md §3.9）。
 */
@Stable
class WriteRunner internal constructor(
    private val busy: StateFlow<Boolean>,
    private val scope: CoroutineScope,
) {
    var pending by mutableStateOf<PendingWrite?>(null)
        private set
    var phase by mutableStateOf<WritePhase>(WritePhase.Confirm)
        private set

    /** 打开确认面板。 */
    fun ask(write: PendingWrite) {
        phase = WritePhase.Confirm
        pending = write
    }

    fun confirm() {
        val w = pending ?: return
        if (phase != WritePhase.Confirm) return
        phase = WritePhase.Writing
        scope.launch {
            w.action()
            // 先等执行层进入忙碌（launchBusy 在 viewModelScope 内才置位），再等它结束；
            // 若执行层根本没起跑（例如已在忙、被前置闸门拦下），超时后直接读回读，不卡死面板。
            withTimeoutOrNull(1_500L) { busy.first { it } }
            busy.first { !it }
            phase = WritePhase.Done(w.readback())
        }
    }

    fun dismiss() {
        if (phase == WritePhase.Writing) return
        pending = null
        phase = WritePhase.Confirm
    }
}

@Composable
fun rememberWriteRunner(busy: StateFlow<Boolean>): WriteRunner {
    val scope = rememberCoroutineScope()
    return remember(busy) { WriteRunner(busy, scope) }
}

/** 渲染 [runner] 当前待确认写入的面板；没有待确认写入时什么也不画。 */
@Composable
fun PendingWriteSheet(runner: WriteRunner) {
    val w = runner.pending ?: return
    WriteConfirmSheet(
        title = w.title,
        risk = w.risk,
        changes = w.changes,
        restoreHint = w.restoreHint,
        phase = runner.phase,
        onConfirm = runner::confirm,
        onDismiss = runner::dismiss,
        confirmLabel = w.confirmLabel,
        summary = w.summary,
    )
}

/**
 * 日志型回读：执行层把最新一条结果插到列表头部。只在日志确实变化时取新行，
 * 否则退回一次性消息（例如前置闸门拒绝）并标 ✗，避免把旧结论当成这次的结果。
 */
fun freshReadback(before: List<String>, after: List<String>, message: String?, newest: Int = 1): List<String> = when {
    after != before -> after.take(newest.coerceAtLeast(1))
    !message.isNullOrBlank() -> listOf("✗ $message")
    else -> emptyList()
}

/** 调优页顶部提权状态条：正常时一行；无 Root 时为 NoRoot 状态卡，直达「提权与诊断」。 */
@Composable
fun PrivilegeStatusBar(caps: PrivilegeCapabilities, onOpenPrivilege: () -> Unit) {
    val c = osColors()
    if (!caps.available) {
        StateCard(
            kind = StateKind.NoRoot,
            title = "未启用提权通道",
            body = "CPU / GPU 频率、ZRAM、充电控制、冻结等都需要 Root 写入内核节点。",
            actionLabel = "去授权",
            onAction = onOpenPrivilege,
        )
        return
    }
    OsCard(onClick = onOpenPrivilege) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(c.ok)
            Spacer(Modifier.width(OsSpace.s))
            Column(Modifier.weight(1f)) {
                Text("提权通道正常 · ${caps.mode?.label ?: "Root"}", style = OsType.body2Strong, color = c.text1)
                Text("写入后逐项回读校验；中 / 高风险写入先确认", style = OsType.caption, color = c.text3, maxLines = 1)
            }
            Text("提权与诊断 ›", style = OsType.label, color = c.accent)
        }
    }
}
