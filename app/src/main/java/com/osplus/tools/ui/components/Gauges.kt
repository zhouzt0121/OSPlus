package com.osplus.tools.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.OsMotion
import com.osplus.tools.ui.theme.OsShapes
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.ui.theme.osTween

/*
 * 3.1.0 仪表类组件（DESIGN.md §3.3 / §3.4 / §3.5 / §3.13）：
 * Gauge（270° 开口仪表）· Sparkline（迷你折线）· CoreBars（每核柱）· QuickAction（快捷操作格）。
 *
 * 颜色一律来自 osColors()：数据用 series 系列色（调用方传入，缺省 CPU 蓝），
 * 轨道 track、文字 text1/2/3、偏高 warn。不出现裸色值。
 */

// ───────────────────────────── Gauge ─────────────────────────────

/**
 * 270° 开口仪表（开口朝下）。
 *
 * - 线宽 = 直径 × 0.09，圆头；轨道 `track`，进度为系列色实色。
 * - 环心只放一个读数（[OsType.metricL]）+ 单位；[label] 与 [hint] 在环**下方**。
 * - [progress] 为 null 表示不可读：画空轨道 + `--`，提示行写「不可读」。
 *
 * 数值过渡 [OsMotion.DATA]；读数走 NumberFlow 滚轮，减弱动态时直接到位。
 */
@Composable
fun Gauge(
    progress: Float?,
    value: String,
    unit: String?,
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    hint: String? = null,
    size: Dp = 88.dp,
) {
    val c = osColors()
    val readable = progress != null
    val target = (progress ?: 0f).coerceIn(0f, 1f)
    val reduceMotion = LocalReduceMotion.current
    val animated by animateFloatAsState(target, osTween(reduceMotion, OsMotion.DATA), label = "gauge")

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val s = this.size.minDimension * 0.09f
                val arc = Size(this.size.width - s, this.size.height - s)
                val tl = Offset(s / 2f, s / 2f)
                val stroke = Stroke(width = s, cap = StrokeCap.Round)
                // 开口朝下：从左下 135° 顺时针扫 270° 到右下
                drawArc(c.track, 135f, 270f, false, tl, arc, style = stroke)
                if (readable && animated > 0.002f) {
                    drawArc(color, 135f, 270f * animated, false, tl, arc, style = stroke)
                }
            }
            Reading(
                value = if (readable) value else "--",
                unit = if (readable) unit else null,
                style = OsType.metricL,
                color = if (readable) c.text1 else c.text3,
            )
        }
        Spacer(Modifier.height(OsSpace.xs))
        Text(label, style = OsType.body2, color = c.text2, maxLines = 1)
        val h = if (readable) hint else "不可读"
        if (!h.isNullOrBlank()) {
            Text(h, style = OsType.caption, color = c.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ───────────────────────────── Sparkline ─────────────────────────────

/**
 * 迷你折线：1.75dp 线 + 线下 18%→0 渐变填充，无坐标轴，末端圆点标当前值。
 *
 * 量程由调用方钉死（[maxValue]），与趋势图同一规则（README §11）。
 * 小于 0 的值（不可读哨兵）按 0 画。少于 2 个点时只画基线，不编造曲线。
 */
@Composable
fun Sparkline(
    values: List<Float>,
    maxValue: Float,
    color: Color,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    minValue: Float = 0f,
) {
    val c = osColors()
    Canvas(modifier.fillMaxWidth().height(height)) {
        val line = 1.75.dp.toPx()
        val dot = 3.dp.toPx()
        val top = dot
        val bottom = this.size.height - dot
        val w = this.size.width - dot
        val span = (maxValue - minValue).takeIf { it > 0f } ?: 1f
        if (values.size < 2) {
            drawLine(c.track, Offset(0f, bottom), Offset(this.size.width, bottom), strokeWidth = line)
            return@Canvas
        }
        val stepX = w / (values.size - 1)
        fun y(v: Float): Float {
            val f = ((v.coerceAtLeast(0f) - minValue) / span).coerceIn(0f, 1f)
            return bottom - (bottom - top) * f
        }
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
        }
        val fill = Path().apply {
            addPath(path)
            lineTo((values.size - 1) * stepX, bottom)
            lineTo(0f, bottom)
            close()
        }
        drawPath(
            fill,
            Brush.verticalGradient(listOf(color.copy(alpha = 0.18f), color.copy(alpha = 0f)), startY = top, endY = bottom),
        )
        drawPath(path, color, style = Stroke(width = line, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(color, radius = dot, center = Offset((values.size - 1) * stepX, y(values.last())))
    }
}

// ───────────────────────────── CoreBars ─────────────────────────────

/**
 * 每核柱：每核一根 10dp 圆角柱，柱高 = 占用率（系列色），占用 > 85% 时柱顶 4dp 变 `warn`；
 * 柱上方当前频率（GHz，一位小数，`micro`·tnum），柱下方核号（`micro`）。
 * [clusters] 给出簇划分（核号列表），簇之间留 8dp 空隙；为空时不分组。
 */
@Composable
fun CoreBars(
    coreIndexes: List<Int>,
    loads: List<Float>,
    freqsKhz: List<Long>,
    modifier: Modifier = Modifier,
    clusters: List<List<Int>> = emptyList(),
    color: Color = Color.Unspecified,
    barAreaHeight: Dp = 72.dp,
) {
    val c = osColors()
    val barColor = if (color.isSpecified) color else c.series.cpu
    if (coreIndexes.isEmpty()) {
        StateView(StateKind.Unavailable, "未读取到 CPU 核心", modifier)
        return
    }
    // 按簇切分：核号在 coreIndexes 中的位置 → 所属簇序号
    val groups: List<List<Int>> = run {
        if (clusters.isEmpty()) return@run listOf(coreIndexes.indices.toList())
        val byCluster = coreIndexes.indices.groupBy { pos ->
            clusters.indexOfFirst { coreIndexes[pos] in it }.let { if (it < 0) Int.MAX_VALUE else it }
        }
        byCluster.toSortedMap().values.toList()
    }

    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OsSpace.s)) {
        groups.forEach { group ->
            Row(Modifier.weight(group.size.toFloat())) {
                group.forEach { pos ->
                    val load = loads.getOrNull(pos)?.takeIf { it >= 0f }
                    val khz = freqsKhz.getOrElse(pos) { -1L }
                    CoreBar(
                        coreId = coreIndexes[pos],
                        load = load,
                        freqText = if (khz > 0) String.format(java.util.Locale.US, "%.1f", khz / 1_000_000f) else "--",
                        color = barColor,
                        barAreaHeight = barAreaHeight,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CoreBar(
    coreId: Int,
    load: Float?,
    freqText: String,
    color: Color,
    barAreaHeight: Dp,
    modifier: Modifier,
) {
    val c = osColors()
    val reduceMotion = LocalReduceMotion.current
    val f by animateFloatAsState(
        ((load ?: 0f) / 100f).coerceIn(0f, 1f),
        osTween(reduceMotion, OsMotion.DATA),
        label = "coreBar",
    )
    val hot = (load ?: 0f) > 85f
    Column(
        modifier.semantics { contentDescription = "核心 $coreId ${load?.let { "%.0f%%".format(it) } ?: "不可读"}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        NumberFlowText(freqText, style = OsType.micro, color = c.text3)
        Spacer(Modifier.height(OsSpace.xs))
        Box(
            Modifier.width(10.dp).height(barAreaHeight).clip(OsShapes.xs).background(c.track),
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (load != null && f > 0.001f) {
                Column(Modifier.fillMaxWidth().fillMaxHeight(f.coerceAtLeast(0.06f)).clip(OsShapes.xs)) {
                    if (hot) Box(Modifier.fillMaxWidth().height(4.dp).background(c.warn))
                    Box(Modifier.fillMaxWidth().weight(1f).background(color))
                }
            }
        }
        Spacer(Modifier.height(OsSpace.xs))
        Text("$coreId", style = OsType.micro, color = c.text2, maxLines = 1)
    }
}

// ───────────────────────────── QuickAction ─────────────────────────────

/**
 * 快捷操作格：48dp 圆形浅底图标 + `caption` 文案，整格可点（最小触控 44dp）。
 *
 * [enabled] 为 false（如需要 Root 而无 Root）时整格降为 45%，不可点，
 * 文案下方用 [disabledReason] 说明原因（不单靠灰度表达）。
 * [active] 用于「正在记录」这类开关态：图标底色换成强调色浅底。
 */
@Composable
fun QuickAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    disabledReason: String? = null,
    active: Boolean = false,
    activeColor: Color = Color.Unspecified,
) {
    val c = osColors()
    val tint = if (activeColor.isSpecified) activeColor else c.accent
    Column(
        modifier
            .heightIn(min = OsSpace.touch)
            .clip(OsShapes.m)
            .pressable(onClick, enabled)
            .alpha(if (enabled) 1f else 0.45f)
            .semantics { role = Role.Button }
            .padding(OsSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(48.dp).background(if (active) c.soft(tint) else c.fill, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(24.dp), tint = if (active) tint else c.text1)
        }
        Spacer(Modifier.height(OsSpace.s))
        Text(label, style = OsType.caption, color = c.text1, maxLines = 1, textAlign = TextAlign.Center)
        if (!enabled && !disabledReason.isNullOrBlank()) {
            Text(disabledReason, style = OsType.micro, color = c.text3, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}
