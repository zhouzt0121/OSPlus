package com.osplus.tools.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.shape.CouiCapsuleShape
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.OsMotion
import com.osplus.tools.ui.theme.OsShapes
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.ui.theme.osTween

/*
 * 卡片与读数（DESIGN.md §3.1 / §3.2）。
 *
 * - 卡片：COUI Group 同形（24dp 平滑圆角），无投影无描边，内边距 16dp；
 * - 卡片标题写在卡内（[CardTitle] / [CardHeader]），卡外只用区块标题 [SectionTitle]；
 * - 读数 [Reading]：大号等宽数字 + 小号降灰单位。
 */

/** 标准卡片。传 [onClick] 时整卡可点（COUI 按压反馈）。 */
@Composable
fun OsCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(OsSpace.card),
    /** 并排卡片等高用：给内容一个最小高度（内容超出时卡片仍会自然长高）。 */
    minContentHeight: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = osColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(OsShapes.card)
            .background(c.card)
            .then(if (onClick != null) Modifier.pressable(onClick) else Modifier)
            .padding(contentPadding)
            .then(if (minContentHeight != null) Modifier.heightIn(min = minContentHeight) else Modifier),
        content = content,
    )
}

/** 卡内标题（[OsType.title]）。 */
@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(text = text, style = OsType.title, color = osColors().text1, modifier = modifier)
}

/**
 * 卡片标题行：可选系列色图标 + 标题 + 可选副文 + 右侧动作（如「全部 ›」）或任意尾部内容。
 */
@Composable
fun CardHeader(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = Color.Unspecified,
    subtitle: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = osColors()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (iconTint.isSpecified) iconTint else c.accent)
            Spacer(Modifier.width(OsSpace.s))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = OsType.title, color = c.text1, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = OsType.caption, color = c.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke(this)
        if (action != null) {
            Row(
                Modifier
                    .clip(CouiCapsuleShape)
                    .then(if (onAction != null) Modifier.pressable(onAction) else Modifier)
                    .padding(start = OsSpace.s, top = OsSpace.xs, bottom = OsSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(action, style = OsType.label, color = c.accent, maxLines = 1)
                Icon(CouiIcons.Outlined.Next, null, Modifier.size(14.dp), tint = c.accent)
            }
        }
    }
}

/** 卡外的区块标题（列表组之外的独立区块），上方自带 12dp，与卡片间距合计 24dp。 */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = osColors()
    Row(
        modifier.fillMaxWidth().padding(start = OsSpace.l, end = OsSpace.xs, top = OsSpace.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = OsType.label, color = c.text2, modifier = Modifier.weight(1f))
        if (action != null) {
            Text(
                action,
                style = OsType.label,
                color = c.accent,
                modifier = Modifier.clip(CouiCapsuleShape)
                    .then(if (onAction != null) Modifier.pressable(onAction) else Modifier)
                    .padding(horizontal = OsSpace.s, vertical = OsSpace.xxs),
            )
        }
    }
}

/** 读数：数值（等宽数字）+ 单位（小一号、降灰），基线对齐。 */
@Composable
fun Reading(
    value: String,
    unit: String? = null,
    modifier: Modifier = Modifier,
    style: TextStyle = OsType.metricL,
    color: Color = Color.Unspecified,
    unitStyle: TextStyle = OsType.caption,
) {
    val c = osColors()
    Row(modifier, verticalAlignment = Alignment.Bottom) {
        NumberFlowText(
            text = value,
            style = style,
            color = if (color.isSpecified) color else c.text1,
            modifier = Modifier
                .alignByBaseline()
                .semantics { contentDescription = value },
        )
        if (!unit.isNullOrEmpty()) {
            Spacer(Modifier.width(OsSpace.xxs))
            Text(
                unit,
                style = unitStyle,
                color = c.text2,
                maxLines = 1,
                modifier = Modifier
                    .alignByBaseline()
                    .semantics { contentDescription = "unit:$unit" },
            )
        }
    }
}

/**
 * 指标英雄块：标签 → 大读数 → 一行上下文；右侧可挂迷你图（[trailing]）。
 * 用于详情页顶部与监测页的读数头部。
 */
@Composable
fun MetricHero(
    label: String,
    value: String,
    unit: String?,
    modifier: Modifier = Modifier,
    context: String? = null,
    valueColor: Color = Color.Unspecified,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = osColors()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = OsType.body2, color = c.text2, maxLines = 1)
            Spacer(Modifier.height(OsSpace.xs))
            Reading(value, unit, style = OsType.metricXL, color = valueColor, unitStyle = OsType.body2)
            if (!context.isNullOrBlank()) {
                Spacer(Modifier.height(OsSpace.xs))
                Text(context, style = OsType.caption, color = c.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(OsSpace.m))
            trailing()
        }
    }
}

/** 左标签右数值的信息行（数值等宽数字）。 */
@Composable
fun InfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color? = null,
    labelColor: Color? = null,
    emphasis: Boolean = false,
) {
    val c = osColors()
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 32.dp).padding(vertical = OsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = OsType.body2, color = labelColor ?: c.text2, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(OsSpace.m))
        NumberFlowText(
            text = value,
            style = if (emphasis) OsType.metricM else OsType.body2Strong,
            color = valueColor ?: c.text1,
        )
    }
}

/**
 * 规格网格：两列「标签在上、数值在下」。数值单行省略（网格宽度固定，换行会撑出不等高）。
 */
@Composable
fun SpecGrid(
    items: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    val c = osColors()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OsSpace.m)) {
        items.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OsSpace.l)) {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = OsType.caption, color = c.text2, maxLines = 1)
                        Spacer(Modifier.height(OsSpace.xxs))
                        Text(
                            value,
                            style = OsType.body2Strong,
                            color = c.text1,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** 卡内分隔线（与 COUI Divider 同色）。 */
@Composable
fun Hairline(modifier: Modifier = Modifier, verticalPadding: Dp = 0.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(vertical = verticalPadding)
            .height(0.5.dp)
            .background(osColors().hairline),
    )
}

/** 横向占用条：胶囊轨道 + 实色填充（DESIGN.md：不再渐变）。 */
@Composable
fun UsageBar(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
    barHeight: Dp = 6.dp,
) {
    val c = osColors()
    val reduceMotion = LocalReduceMotion.current
    val f by animateFloatAsState(
        fraction.coerceIn(0f, 1f),
        osTween(reduceMotion, OsMotion.DATA),
        label = "bar",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(barHeight)
            .clip(CouiCapsuleShape)
            .background(c.track),
    ) {
        if (f > 0.001f) {
            Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CouiCapsuleShape).background(color))
        }
    }
}

/** 6dp 圆点（图例、状态点）。 */
@Composable
fun Dot(color: Color, modifier: Modifier = Modifier, size: Dp = 6.dp) {
    Box(modifier.size(size).background(color, CircleShape))
}
