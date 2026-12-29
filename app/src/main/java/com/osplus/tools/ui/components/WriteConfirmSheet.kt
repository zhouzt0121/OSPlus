package com.osplus.tools.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionColors
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.Dialog
import com.osplus.tools.core.RiskLevel
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors

/*
 * 写入确认面板（DESIGN.md §3.9）。
 *
 * 所有中 / 高风险的 Root 写入都走这里，三个阶段：
 * 1. 确认：风险标签 + ROOT 写入标签 → 变更表（目标  当前 → 新值）→ 恢复方式 → 主按钮 / 取消；
 * 2. 执行中：按钮变为「正在写入…」并禁用，面板不可关闭；
 * 3. 回读结论：大图标 + 结论 + 逐行回读结果 + 「完成」。
 *
 * 结论只来自执行层返回的回读日志（✓ / ✗ 行，README §8），面板不做任何乐观假设：
 * 没有一行 ✓ 也没有一行 ✗ 时判为「未生效」以外的「无法确认」（warn）。
 */

/** 变更表的一行。[current] 为 null 表示当前值读不到（显示「—」）。 */
@Immutable
data class WriteChange(val target: String, val current: String?, val next: String)

/** 面板阶段。 */
sealed interface WritePhase {
    data object Confirm : WritePhase
    data object Writing : WritePhase
    /** 执行层的回读日志：含「✗」的行算失败，含「✓」的行算成功。 */
    data class Done(val readback: List<String>) : WritePhase
}

/** 回读结论。 */
enum class WriteVerdict(val title: String) {
    Applied("已生效"),
    Partial("部分未生效"),
    Failed("未生效"),
    Unknown("无法确认是否生效"),
}

/** 由回读日志得出结论（纯函数，便于单元测试）。 */
fun writeVerdict(readback: List<String>): WriteVerdict {
    val failed = readback.count { "✗" in it }
    val ok = readback.count { "✓" in it }
    return when {
        failed == 0 && ok > 0 -> WriteVerdict.Applied
        failed > 0 && ok > 0 -> WriteVerdict.Partial
        failed > 0 -> WriteVerdict.Failed
        else -> WriteVerdict.Unknown
    }
}

/**
 * 写入确认面板。调用方持有 [phase]：点主按钮时 [onConfirm] 发起写入并把阶段切到 [WritePhase.Writing]，
 * 执行层返回后切到 [WritePhase.Done]。[onDismiss] 在取消或「完成」时调用；写入中不响应返回 / 点外部。
 */
@Composable
fun WriteConfirmSheet(
    title: String,
    risk: RiskLevel,
    changes: List<WriteChange>,
    restoreHint: String,
    phase: WritePhase,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = "应用",
    summary: String? = null,
) {
    val c = osColors()
    val high = risk == RiskLevel.High
    val primaryColors = if (high) {
        CouiDialogActionColors(c.danger, c.onAccent, c.danger.copy(alpha = 0.4f), c.onAccent.copy(alpha = 0.7f))
    } else {
        CouiDialogActionColors(c.accent, c.onAccent, c.accent.copy(alpha = 0.4f), c.onAccent.copy(alpha = 0.7f))
    }
    when (phase) {
        WritePhase.Confirm, WritePhase.Writing -> {
            val writing = phase == WritePhase.Writing
            Dialog(
                onDismissRequest = { if (!writing) onDismiss() },
                title = title,
                confirmAction = CouiDialogAction(
                    text = if (writing) "正在写入…" else confirmLabel,
                    onClick = { if (!writing) onConfirm() },
                    enabled = !writing,
                    style = CouiDialogActionStyle.Primary,
                    colors = primaryColors,
                ),
                dismissAction = if (writing) null else CouiDialogAction("取消", onDismiss),
            ) {
                ConfirmBody(risk, changes, restoreHint, summary)
            }
        }

        is WritePhase.Done -> {
            Dialog(
                onDismissRequest = onDismiss,
                confirmAction = CouiDialogAction(
                    text = "完成",
                    onClick = onDismiss,
                    style = CouiDialogActionStyle.Primary,
                    colors = CouiDialogActionColors(c.accent, c.onAccent, c.accent.copy(alpha = 0.4f), c.onAccent),
                ),
            ) {
                ResultBody(phase.readback)
            }
        }
    }
}

@Composable
private fun ConfirmBody(risk: RiskLevel, changes: List<WriteChange>, restoreHint: String, summary: String?) {
    val c = osColors()
    Column(Modifier.fillMaxWidth().padding(horizontal = OsSpace.xl).padding(bottom = OsSpace.l)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OsSpace.s)) {
            RiskTag(risk)
            RootWriteTag()
        }
        if (summary != null) {
            Spacer(Modifier.height(OsSpace.m))
            Text(summary, style = OsType.body2, color = c.text2)
        }
        if (changes.isNotEmpty()) {
            Spacer(Modifier.height(OsSpace.m))
            Column(
                Modifier.fillMaxWidth().clip(com.osplus.tools.ui.theme.OsShapes.m).background(c.fill)
                    .padding(horizontal = OsSpace.m, vertical = OsSpace.s),
            ) {
                changes.forEach { ch ->
                    Row(Modifier.fillMaxWidth().padding(vertical = OsSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                        Text(ch.target, style = OsType.body2, color = c.text2, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(ch.current ?: "—", style = OsType.body2Strong, color = c.text3)
                        Text("  →  ", style = OsType.body2, color = c.text3)
                        Text(ch.next, style = OsType.body2Strong, color = c.text1)
                    }
                }
            }
        }
        Spacer(Modifier.height(OsSpace.m))
        Text("恢复方式：$restoreHint", style = OsType.caption, color = c.text3)
    }
}

@Composable
private fun ResultBody(readback: List<String>) {
    val c = osColors()
    val verdict = writeVerdict(readback)
    val tone = when (verdict) {
        WriteVerdict.Applied -> c.ok
        WriteVerdict.Partial, WriteVerdict.Unknown -> c.warn
        WriteVerdict.Failed -> c.danger
    }
    val icon = when (verdict) {
        WriteVerdict.Applied -> Icons.Rounded.Check
        WriteVerdict.Partial, WriteVerdict.Unknown -> Icons.Rounded.PriorityHigh
        WriteVerdict.Failed -> Icons.Rounded.Close
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = OsSpace.xl).padding(top = OsSpace.xl, bottom = OsSpace.l),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(c.soft(tone)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tone, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(OsSpace.m))
        Text(verdict.title, style = OsType.title, color = c.text1, textAlign = TextAlign.Center)
        if (readback.isNotEmpty()) {
            Spacer(Modifier.height(OsSpace.m))
            Column(Modifier.fillMaxWidth()) {
                readback.forEach { line ->
                    Text(
                        line,
                        style = OsType.caption,
                        color = when {
                            "✗" in line -> c.danger
                            "✓" in line -> c.ok
                            else -> c.text2
                        },
                    )
                    Spacer(Modifier.width(0.dp))
                }
            }
        }
    }
}
