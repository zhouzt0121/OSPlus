package com.osplus.tools.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.osSpring

/**
 * NumberFlow 风格读数：数字按升降方向滚轮切换，非数字字符保持静止。
 * 等宽字形 + 裁剪遮罩，避免布局跳动；减弱动态时直接显示新值。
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
    Row(
        modifier.semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val sample = remember(style) { measurer.measure("0", style) }
    val widthDp = with(density) { sample.size.width.toDp() }
    val heightDp = with(density) { sample.size.height.toDp() }
    val heightPx = sample.size.height.toFloat().coerceAtLeast(1f)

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

    Box(
        Modifier
            .width(widthDp)
            .height(heightDp)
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
        contentAlignment = Alignment.TopCenter,
    ) {
        val y = offset.value
        // 0–9 再接 0，轮盘越过 9 时仍能看到下一格
        (0..10).forEach { i ->
            val shown = i % 10
            Text(
                text = shown.toString(),
                style = style,
                color = color,
                maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    translationY = (i - y) * heightPx
                },
            )
        }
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
