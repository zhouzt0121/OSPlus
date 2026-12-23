package com.osplus.tools.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.input.CouiHapticFeedback
import com.itos.coui.input.performCouiHapticFeedback
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.switch.CouiSwitchDefaults
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.theme.CouiTheme
import com.osplus.tools.core.RiskLevel
import com.osplus.tools.ui.theme.OsShapes
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.osColors
import com.itos.coui.text.Text as CouiText

/*
 * 列表（DESIGN.md §3.6）：直接使用 COUI Group + Item。
 *
 * 页面 LazyColumn 左右已留 16dp（= COUI 外边距），Group 自己还会再缩进 16dp，
 * 所以 [PrefGroup] 向两侧各撑出 16dp，让列表组与数据卡片左右对齐。
 */

/** COUI 分组卡片。 */
@Composable
fun PrefGroup(
    title: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Group(
        modifier = modifier.bleedHorizontal(CouiPageDefaults.horizontalMargin),
        title = title,
        footer = footer,
        content = content,
    )
}

/** 设置项：标题 + 可选摘要 + 右侧取值 / 尾部内容 + 可选跳转箭头。onClick 为 null 时是纯信息行。 */
@Composable
fun PrefItem(
    title: String,
    summary: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    valueColor: Color = Color.Unspecified,
    showChevron: Boolean = onClick != null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val page = CouiPageDefaults.themeColors()
    Item(
        icon = icon?.let { vec -> { ListIcon(vec, if (iconTint.isSpecified) iconTint else page.accent) } },
        summary = summary?.let {
            {
                CouiText(
                    text = it,
                    kind = CouiTextKind.PreferenceSummary,
                    color = if (enabled) page.summary else page.disabled,
                )
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!value.isNullOrEmpty()) {
                    CouiText(
                        modifier = Modifier.widthIn(max = 168.dp).padding(start = OsSpace.m),
                        text = value,
                        kind = CouiTextKind.PreferenceValue,
                        color = if (valueColor.isSpecified) valueColor else page.summary,
                        textAlign = TextAlign.End,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                trailing?.invoke()
                if (showChevron) Chevron()
            }
        },
        onClick = if (enabled) onClick else null,
        enabled = enabled,
    ) {
        CouiText(text = title, kind = CouiTextKind.PreferenceTitle, color = if (enabled) page.title else page.disabled)
    }
}

/**
 * 调优入口行（DESIGN.md §3.6）：系列色图标 + 标题 + 当前值摘要 + 风险标签 + 箭头。整行可点。
 */
@Composable
fun TuneRow(
    title: String,
    summary: String,
    onClick: () -> Unit,
    icon: ImageVector,
    iconTint: Color,
    risk: RiskLevel? = null,
) {
    val page = CouiPageDefaults.themeColors()
    Item(
        icon = { ListIcon(icon, iconTint) },
        summary = {
            CouiText(
                text = summary,
                kind = CouiTextKind.PreferenceSummary,
                color = page.summary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (risk != null) {
                    Spacer(Modifier.width(OsSpace.s))
                    RiskTag(risk)
                }
                Chevron()
            }
        },
        onClick = onClick,
    ) {
        CouiText(text = title, kind = CouiTextKind.PreferenceTitle, color = page.title, maxLines = 1)
    }
}

/** 列表行图标：30dp 系列色浅底平滑方块 + 18dp 图标（ColorOS 设置页的图标底座）。 */
@Composable
private fun ListIcon(icon: ImageVector, tint: Color) {
    val c = osColors()
    Box(
        Modifier.size(30.dp).clip(OsShapes.s).background(c.soft(tint)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun Chevron() {
    Icon(
        CouiIcons.Next,
        contentDescription = null,
        tint = osColors().text3,
        modifier = Modifier.padding(start = OsSpace.xs).size(16.dp),
    )
}

/** 开关设置项：整行可点，开关本身也可拖动（COUI Demo 的标准装配）。 */
@Composable
fun PrefSwitch(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val dark = CouiTheme.isDark
    val page = CouiPageDefaults.themeColors(dark)
    val view = LocalView.current
    val source = remember { MutableInteractionSource() }
    Item(
        modifier = Modifier
            .couiButtonFeedback(dark, source, enabled, list = true)
            .toggleable(checked, source, null, enabled, Role.Switch) { target ->
                view.performCouiHapticFeedback(CouiHapticFeedback.Switch, true)
                onCheckedChange(target)
            },
        summary = summary?.let {
            { CouiText(text = it, kind = CouiTextKind.PreferenceSummary, color = page.summary) }
        },
        trailing = {
            Switch(
                Modifier.padding(start = OsSpace.l),
                checked,
                null,
                dark,
                CouiSwitchDefaults.colors(page.accent, dark),
                enabled,
                source,
                onDragCheckedChange = onCheckedChange,
            )
        },
    ) {
        CouiText(text = title, kind = CouiTextKind.PreferenceTitle, color = if (enabled) page.title else page.disabled)
    }
}

/** 单选设置项。 */
@Composable
fun PrefRadio(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val page = CouiPageDefaults.themeColors()
    Item(
        modifier = Modifier.semantics { contentDescription = title },
        summary = summary?.let {
            { CouiText(text = it, kind = CouiTextKind.PreferenceSummary, color = page.summary) }
        },
        trailing = {
            com.itos.coui.radiobutton.RadioButton(
                modifier = Modifier.padding(start = OsSpace.l).size(24.dp),
                selected = selected,
                enabled = enabled,
            )
        },
        onClick = if (enabled) onSelect else null,
        enabled = enabled,
    ) {
        CouiText(text = title, kind = CouiTextKind.PreferenceTitle, color = page.title)
    }
}

/** 组内分隔线。 */
@Composable
fun PrefDivider() {
    com.itos.coui.layout.Divider()
}

/** 组下方说明。 */
@Composable
fun PrefFooter(text: String) {
    com.itos.coui.layout.Footer(text = text)
}

/** 横向「出血」：把子节点按 [amount] 向左右各撑出去。 */
fun Modifier.bleedHorizontal(amount: Dp): Modifier = this.layout { measurable, constraints ->
    val extra = amount.roundToPx().coerceAtLeast(0) * 2
    if (!constraints.hasBoundedWidth || extra == 0) {
        val p = measurable.measure(constraints)
        layout(p.width, p.height) { p.place(0, 0) }
    } else {
        val w = constraints.maxWidth + extra
        val p = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
        layout(constraints.maxWidth, p.height) { p.place(-extra / 2, 0) }
    }
}
