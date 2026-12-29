package com.osplus.tools.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Block
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.itos.coui.shape.CouiCapsuleShape
import com.osplus.tools.core.RiskLevel
import com.osplus.tools.ui.theme.OsShapes
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors

/*
 * 状态（DESIGN.md §3.8 / §3.10 / §3.11）：横幅、风险标识、空 / 不可用 / 无 Root、骨架占位、执行日志。
 * 状态色永远与图标 / 文案同时出现，不单靠颜色表达。
 */

/** 语义色调。 */
enum class Tone { Ok, Warn, Danger, Info, Neutral }

@Composable
fun toneColor(tone: Tone): Color {
    val c = osColors()
    return when (tone) {
        Tone.Ok -> c.ok
        Tone.Warn -> c.warn
        Tone.Danger -> c.danger
        Tone.Info -> c.info
        Tone.Neutral -> c.text2
    }
}

private fun toneIcon(tone: Tone): ImageVector = when (tone) {
    Tone.Ok -> Icons.Rounded.CheckCircle
    Tone.Warn -> Icons.Rounded.WarningAmber
    Tone.Danger -> Icons.Rounded.Error
    Tone.Info, Tone.Neutral -> Icons.Rounded.Info
}

/** 横幅：色调 10% 底 + 状态图标 + 标题 + 说明。 */
@Composable
fun StatusBanner(
    tone: Tone,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    icon: ImageVector = toneIcon(tone),
    action: (@Composable () -> Unit)? = null,
) {
    val c = osColors()
    val color = toneColor(tone)
    Column(
        modifier
            .fillMaxWidth()
            .clip(OsShapes.m)
            .background(if (tone == Tone.Neutral) c.fill else c.soft(color))
            .padding(horizontal = 14.dp, vertical = OsSpace.m),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, Modifier.padding(top = 1.dp).size(18.dp), tint = color)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = OsType.bodyStrong, color = c.text1)
                if (!body.isNullOrBlank()) {
                    Spacer(Modifier.height(OsSpace.xxs))
                    Text(body, style = OsType.caption, color = c.text2)
                }
            }
        }
        if (action != null) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(start = 28.dp)) { action() }
        }
    }
}

/** 单行提示条（只有一句话时用）。缺省「警告」色调。 */
@Composable
fun NoticeBanner(
    text: String,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Warn,
) {
    val c = osColors()
    val color = toneColor(tone)
    Row(
        modifier
            .fillMaxWidth()
            .clip(OsShapes.m)
            .background(if (tone == Tone.Neutral) c.fill else c.soft(color))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(toneIcon(tone), null, Modifier.padding(top = 1.dp).size(16.dp), tint = color)
        Spacer(Modifier.width(OsSpace.s))
        Text(text, style = OsType.caption, color = c.text1, modifier = Modifier.weight(1f))
    }
}

/** 风险等级对应的语义色（唯一来源）：常规 = info，谨慎 = warn，高风险 = danger。 */
@Composable
fun riskColor(level: RiskLevel): Color {
    val c = osColors()
    return when (level) {
        RiskLevel.Routine -> c.info
        RiskLevel.Caution -> c.warn
        RiskLevel.High -> c.danger
    }
}

/** 行内风险标签（6dp 圆角小标签）。高风险带 ⚠。 */
@Composable
fun RiskTag(level: RiskLevel, modifier: Modifier = Modifier) {
    val c = osColors()
    val color = riskColor(level)
    Row(
        modifier
            .clip(OsShapes.xs)
            .background(c.soft(color))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (level == RiskLevel.High) {
            Icon(Icons.Rounded.Warning, null, Modifier.size(11.dp), tint = color)
            Spacer(Modifier.width(2.dp))
        }
        Text(level.label, style = OsType.micro, color = color, maxLines = 1)
    }
}

/** 「ROOT 写入」标识：墨色描边胶囊 + 闪电。出现在所有会写节点的卡片标题行。 */
@Composable
fun RootWriteTag(modifier: Modifier = Modifier) {
    val c = osColors()
    Row(
        modifier
            .clip(CouiCapsuleShape)
            .border(0.75.dp, c.rootWrite.copy(alpha = 0.55f), CouiCapsuleShape)
            .padding(start = 4.dp, end = 7.dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Bolt, null, Modifier.size(12.dp), tint = c.rootWrite)
        Text("ROOT 写入", style = OsType.micro, color = c.rootWrite, maxLines = 1)
    }
}

/** 写入类卡片的标题行：标题 + 风险 + ROOT 写入 + 右侧当前值。 */
@Composable
fun WriteCardHeader(
    title: String,
    risk: RiskLevel?,
    modifier: Modifier = Modifier,
    current: String? = null,
) {
    val c = osColors()
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = OsType.title, color = c.text1, modifier = Modifier.weight(1f, fill = false), maxLines = 1)
            Spacer(Modifier.width(OsSpace.s))
            if (risk != null) {
                RiskTag(risk)
                Spacer(Modifier.width(6.dp))
            }
            RootWriteTag()
            Spacer(Modifier.weight(1f).width(0.dp))
        }
        if (!current.isNullOrBlank()) {
            Spacer(Modifier.height(OsSpace.xxs))
            Text(current, style = OsType.caption, color = c.text2, maxLines = 2)
        }
    }
}

/** 页面级风险说明：等级色 10% 底 + 左侧 3dp 竖条。 */
@Composable
fun RiskBanner(level: RiskLevel, detail: String? = null, modifier: Modifier = Modifier) {
    val c = osColors()
    val color = riskColor(level)
    Row(
        modifier
            .fillMaxWidth()
            .clip(OsShapes.m)
            .background(c.soft(color))
            .heightIn(min = 56.dp),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(start = 13.dp, end = 14.dp, top = OsSpace.m, bottom = OsSpace.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("风险等级", style = OsType.bodyStrong, color = c.text1)
                Spacer(Modifier.width(OsSpace.s))
                RiskTag(level)
                Spacer(Modifier.width(6.dp))
                RootWriteTag()
            }
            Spacer(Modifier.height(OsSpace.xs))
            Text(detail ?: level.hint, style = OsType.caption, color = c.text2)
        }
    }
}

/** 状态视图的种类。 */
enum class StateKind { Empty, Unavailable, NoRoot, Error }

/**
 * 空 / 不可用 / 无 Root / 出错状态：48dp 圆形浅底图标 + 标题 + 说明 + 可选按钮，居中。
 */
@Composable
fun StateView(
    kind: StateKind,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = osColors()
    val (icon, tint) = when (kind) {
        StateKind.Empty -> Icons.Rounded.Inbox to c.text2
        StateKind.Unavailable -> Icons.Rounded.Block to c.text2
        StateKind.NoRoot -> Icons.Rounded.Lock to c.warn
        StateKind.Error -> Icons.Rounded.Error to c.danger
    }
    Column(
        modifier.fillMaxWidth().padding(vertical = OsSpace.xl, horizontal = OsSpace.l),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).background(if (kind == StateKind.NoRoot) c.soft(c.warn) else c.fill, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(24.dp), tint = tint) }
        Spacer(Modifier.height(OsSpace.m))
        Text(title, style = OsType.bodyStrong, color = c.text1, textAlign = TextAlign.Center)
        if (!body.isNullOrBlank()) {
            Spacer(Modifier.height(OsSpace.xs))
            Text(body, style = OsType.caption, color = c.text2, textAlign = TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(OsSpace.l))
            OsTextButton(actionLabel, onAction, style = OsButtonStyle.Tonal)
        }
    }
}

/** 卡片形态的状态视图。 */
@Composable
fun StateCard(
    kind: StateKind,
    title: String,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    OsCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
        StateView(kind, title, body = body, actionLabel = actionLabel, onAction = onAction)
    }
}

/**
 * 骨架占位：`fill` 色圆角块（标题条 + 读数块 + 两行文字），不闪烁（省电，截图稳定）。
 * 替代 3.0.0 用警告条显示的「读取中…」。
 */
@Composable
fun SkeletonCard(lines: Int = 3, modifier: Modifier = Modifier) {
    val c = osColors()
    OsCard(modifier) {
        Box(Modifier.fillMaxWidth(0.4f).height(18.dp).clip(OsShapes.xs).background(c.fill))
        Spacer(Modifier.height(OsSpace.m))
        Box(Modifier.fillMaxWidth(0.3f).height(30.dp).clip(OsShapes.xs).background(c.fill))
        repeat(lines) { i ->
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth(if (i == lines - 1) 0.6f else 1f).height(12.dp)
                    .clip(OsShapes.xs).background(c.fill),
            )
        }
    }
}

/** 一次性提示：投递到根布局的 Sonner 风格 Toast，可滑动关闭、可被下一条打断。 */
@Composable
fun TransientMessage(text: String?, onDismiss: () -> Unit) {
    val host = LocalOsToastHost.current
    val seen = remember { arrayOf<String?>(null) }
    LaunchedEffect(text) {
        if (text != null && text != seen[0]) {
            seen[0] = text
            host.show(text, ToastLogic.toneFor(text), onDismiss)
        }
        if (text == null) seen[0] = null
    }
}

/** 回读结果行：✓ 绿 / ✗ 红，图标 + 文字。 */
@Composable
fun ResultLines(lines: List<String>, modifier: Modifier = Modifier) {
    val c = osColors()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEach { raw ->
            val ok = "✓" in raw
            val bad = "✗" in raw
            val text = raw.replace("✓", "").replace("✗", "").trim()
            Row(verticalAlignment = Alignment.Top) {
                when {
                    ok -> Icon(Icons.Rounded.Done, null, Modifier.padding(top = 1.dp).size(15.dp), tint = c.ok)
                    bad -> Icon(Icons.Rounded.Close, null, Modifier.padding(top = 1.dp).size(15.dp), tint = c.danger)
                    else -> Dot(c.text3, Modifier.padding(start = 5.dp, end = 4.dp, top = 6.dp), 5.dp)
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text,
                    style = OsType.caption,
                    color = when {
                        bad -> c.danger
                        else -> c.text1
                    },
                )
            }
        }
    }
}

/** 执行结果卡：最近一次写入的逐项回读结果。 */
@Composable
fun ResultLog(lines: List<String>, title: String = "最近一次执行") {
    if (lines.isEmpty()) return
    val c = osColors()
    val failed = lines.count { "✗" in it }
    OsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle(title, Modifier.weight(1f))
            if (failed == 0) {
                Text("全部生效", style = OsType.label, color = c.ok)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumberFlowText(failed.toString(), style = OsType.label, color = c.danger)
                    Text(" 项未生效", style = OsType.label, color = c.danger)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ResultLines(lines)
    }
}
