package com.osplus.tools.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.osSpring
import kotlin.math.roundToInt

/**
 * NumberFlow 风格读数：数字按升降方向滚轮切换，非数字字符保持静止。
 * 布局高度锁成单行，并向父布局暴露与普通 [Text] 相同的基线，避免 [Reading] 的
 * `alignByBaseline()` 把滚轮整体高度当成基线、把数字甩到单位下面。
 */
@Composable
fun NumberFlowText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    if (reduceMotion || !NumberFlowLogic.isRollable(text)) {
        Text(text = text, style = style, color = color, maxLines = 1, modifier = modifier)
        return
    }

    var trend by remember { mutableIntStateOf(0) }
    var previous by remember { mutableStateOf(text) }
    if (previous != text) {
        trend = NumberFlowLogic.trend(previous, text)
    }
    SideEffect { previous = text }

    val parts = NumberFlowLogic.split(text)
    if (parts == null) {
        Text(text = text, style = style, color = color, maxLines = 1, modifier = modifier)
        return
    }

    Layout(
        modifier = modifier
            .clipToBounds()
            .semantics { contentDescription = text },
        content = {
            // 隐形单行探针：只提供行高与基线，不参与绘制宽度以外的测量膨胀。
            Text(text = "0", style = style, color = Color.Transparent, maxLines = 1)
            if (parts.prefix.isNotEmpty()) {
                Text(text = parts.prefix, style = style, color = color, maxLines = 1)
            }
            NumberFlowLogic.glyphs(parts.number).forEachIndexed { index, ch ->
                if (ch.isDigit()) {
                    RollingDigit(
                        digit = ch - '0',
                        trend = trend,
                        style = style,
                        color = color,
                        key = index,
                    )
                } else {
                    Text(text = ch.toString(), style = style, color = color, maxLines = 1)
                }
            }
            if (parts.suffix.isNotEmpty()) {
                Text(text = parts.suffix, style = style, color = color, maxLines = 1)
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val probe = measurables.first().measure(loose)
        val glyphs = measurables.drop(1).map { it.measure(loose) }
        val width = glyphs.sumOf { it.width }.coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = probe.height.coerceIn(constraints.minHeight, constraints.maxHeight)
        val first = probe[FirstBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified }
            ?: (height * 0.8f).roundToInt()
        val last = probe[LastBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified }
            ?: first
        layout(
            width = width,
            height = height,
            alignmentLines = mapOf(FirstBaseline to first, LastBaseline to last),
        ) {
            var x = 0
            glyphs.forEach { placeable ->
                placeable.placeRelative(x, baselineOffset(placeable, first, height))
                x += placeable.width
            }
        }
    }
}

@Composable
private fun RollingDigit(
    digit: Int,
    trend: Int,
    style: TextStyle,
    color: Color,
    key: Int,
) {
    val reduceMotion = LocalReduceMotion.current
    val offset = remember(key) { Animatable(digit.toFloat()) }
    LaunchedEffect(digit, trend, reduceMotion) {
        if (reduceMotion) {
            offset.snapTo(digit.toFloat())
            return@LaunchedEffect
        }
        val target = NumberFlowLogic.wheelTarget(offset.value, digit, trend)
        offset.animateTo(target, osSpring(false, Spring.StiffnessMediumLow))
        offset.snapTo(NumberFlowLogic.normalizeWheel(offset.value))
    }
    val wheel = offset.value

    Layout(
        modifier = Modifier
            .clipToBounds()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.18f to Color.Black,
                        0.82f to Color.Black,
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
        content = {
            Text(text = "0", style = style, color = Color.Transparent, maxLines = 1)
            (0..10).forEach { i ->
                Text(text = (i % 10).toString(), style = style, color = color, maxLines = 1)
            }
        },
    ) { measurables, constraints ->
        val loose = Constraints(
            minWidth = 0,
            maxWidth = constraints.maxWidth,
            minHeight = 0,
            maxHeight = constraints.maxHeight,
        )
        val probe = measurables.first().measure(loose)
        val digits = measurables.drop(1).map { measurable ->
            measurable.measure(Constraints.fixed(probe.width, probe.height))
        }
        val first = probe[FirstBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified }
            ?: (probe.height * 0.8f).roundToInt()
        val last = probe[LastBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified }
            ?: first
        layout(
            width = probe.width,
            height = probe.height,
            alignmentLines = mapOf(FirstBaseline to first, LastBaseline to last),
        ) {
            digits.forEachIndexed { i, placeable ->
                placeable.placeRelative(0, ((i - wheel) * probe.height).roundToInt())
            }
        }
    }
}

private fun baselineOffset(placeable: Placeable, parentBaseline: Int, parentHeight: Int): Int {
    val child = placeable[FirstBaseline]
    return if (child != androidx.compose.ui.layout.AlignmentLine.Unspecified) {
        parentBaseline - child
    } else {
        ((parentHeight - placeable.height) / 2).coerceAtLeast(0)
    }
}

/** 「前缀 + 滚动整数 + 后缀」，用于列表计数。 */
@Composable
fun CountFlow(
    prefix: String,
    count: Int,
    suffix: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (prefix.isNotEmpty()) Text(prefix, style = style, color = color, maxLines = 1)
        NumberFlowText(count.toString(), style = style, color = color)
        if (suffix.isNotEmpty()) Text(suffix, style = style, color = color, maxLines = 1)
    }
}
