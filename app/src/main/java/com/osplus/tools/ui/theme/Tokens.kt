package com.osplus.tools.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.shape.CouiShape
import com.itos.coui.theme.CouiTheme

/*
 * OSPlus 3.1 设计令牌 ——「仪表」设计语言的唯一来源（见仓库根目录 DESIGN.md）。
 *
 * 规则：页面与组件里不允许出现裸色值 / 裸 sp / 自定圆角，一律从这里取。
 * - 颜色：[osColors]（随深浅色与壁纸取色变化）
 * - 字阶：[OsType]
 * - 间距：[OsSpace]
 * - 圆角：[OsRadius] / [OsShapes]
 * - 动效：[OsMotion]
 */

// ───────────────────────────── 颜色 ─────────────────────────────

/** 数据系列色：只用于图表与读数，刻意避开状态色的语义（DESIGN.md §2.1）。 */
@Immutable
data class OsSeries(
    val cpu: Color,
    val gpu: Color,
    val mem: Color,
    val fps: Color,
    val power: Color,
    val temp: Color,
    val zram: Color,
) {
    /** 多序列图的取色顺序：相邻两条色相差 ≥ 40°。 */
    val ordered: List<Color> get() = listOf(cpu, gpu, mem, fps, power, zram, temp)
}

/** 颜色角色。中性面取自 COUI 主题，保证自绘卡片与 COUI Group 同色。 */
@Immutable
data class OsColors(
    val background: Color,
    val card: Color,
    /** 卡内次级面：瓦片、输入框、未选中胶囊 */
    val fill: Color,
    /** 环 / 条 / 分段控件轨道 */
    val track: Color,
    val hairline: Color,
    val text1: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val onAccent: Color,
    // 语义状态
    val ok: Color,
    val warn: Color,
    val danger: Color,
    val info: Color,
    /** 「ROOT 写入」标识的墨色 */
    val rootWrite: Color,
    val series: OsSeries,
    val isDark: Boolean,
) {
    /** 状态色的浅底（横幅、标签背景）。 */
    fun soft(color: Color): Color = color.copy(alpha = if (isDark) 0.18f else 0.11f)
}

private val LightSeries = OsSeries(
    cpu = Color(0xFF2F7BF6),
    gpu = Color(0xFF0FB5A0),
    mem = Color(0xFF7B5CF0),
    fps = Color(0xFFE9559B),
    power = Color(0xFFD99A1E),
    temp = Color(0xFFEF6C47),
    zram = Color(0xFF3AA7D9),
)

private val DarkSeries = OsSeries(
    cpu = Color(0xFF5B9BFF),
    gpu = Color(0xFF3DD9C2),
    mem = Color(0xFFA08BFF),
    fps = Color(0xFFFF7DB8),
    power = Color(0xFFF2BE4D),
    temp = Color(0xFFFF8E6B),
    zram = Color(0xFF6CC6F0),
)

/**
 * 当前生效的颜色角色。
 *
 * background / card / text / accent 从 COUI 主题派生（壁纸取色由 [OSPlusTheme] 改写 COUI accent），
 * 状态色与系列色是 OSPlus 自己的语义，深浅色各一套。
 */
@Composable
fun osColors(): OsColors {
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorScheme
    val page = CouiPageDefaults.themeColors(dark)
    return remember(dark, scheme, page) {
        OsColors(
            background = page.background,
            card = if (dark) Color(0xFF1C1C1E) else page.card,
            fill = if (dark) Color(0xFF2A2A2D) else Color(0xFFF2F3F5),
            track = scheme.onSurface.copy(alpha = if (dark) 0.12f else 0.07f),
            hairline = scheme.outlineVariant,
            text1 = scheme.onSurface,
            text2 = scheme.onSurfaceVariant,
            text3 = scheme.onSurface.copy(alpha = 0.45f),
            accent = scheme.accent,
            onAccent = Color.White,
            ok = if (dark) Color(0xFF3FCB7E) else Color(0xFF1E9E5A),
            warn = if (dark) Color(0xFFFFAA3B) else Color(0xFFE07A00),
            danger = if (dark) Color(0xFFFF6B6B) else Color(0xFFE5484D),
            info = scheme.accent,
            rootWrite = if (dark) Color(0xFFC3CBD6) else Color(0xFF3B4350),
            series = if (dark) DarkSeries else LightSeries,
            isDark = dark,
        )
    }
}

// ───────────────────────────── 字阶 ─────────────────────────────

private const val TABULAR = "tnum"

private val Trim = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.Both,
)

/** 字阶（DESIGN.md §2.2）。实时读数一律等宽数字（tnum），跳动时宽度不变。 */
object OsType {
    val display = TextStyle(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold,
        fontFeatureSettings = TABULAR, letterSpacing = (-0.5).sp, lineHeightStyle = Trim)
    val metricXL = TextStyle(fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = TABULAR, letterSpacing = (-0.3).sp, lineHeightStyle = Trim)
    val metricL = TextStyle(fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = TABULAR, letterSpacing = (-0.2).sp, lineHeightStyle = Trim)
    val metricM = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = TABULAR)
    val title = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 21.sp)
    val bodyStrong = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
    val body2 = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val body2Strong = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium,
        fontFeatureSettings = TABULAR)
    val label = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
    /** 最小字号：坐标轴、风险标签。 */
    val micro = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium,
        fontFeatureSettings = TABULAR)
}

// ───────────────────────────── 间距 / 圆角 ─────────────────────────────

/** 4 / 8 栅格（DESIGN.md §2.3）。 */
object OsSpace {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val s: Dp = 8.dp
    val m: Dp = 12.dp
    val l: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp

    /** 页面左右边距 = COUI Group 外边距，二者天然对齐。 */
    val page: Dp = CouiPageDefaults.horizontalMargin

    /** 卡片内边距。 */
    val card: Dp = 16.dp

    /** 最小触控尺寸。 */
    val touch: Dp = 44.dp
}

/** 圆角（DESIGN.md §2.4）：全部是 COUI 平滑圆角。 */
object OsRadius {
    val xs: Dp = 6.dp
    val s: Dp = 10.dp
    val m: Dp = 16.dp
    val l: Dp = 24.dp
}

object OsShapes {
    val xs: Shape = CouiShape(OsRadius.xs, 3f)
    val s: Shape = CouiShape(OsRadius.s, 3f)
    val m: Shape = CouiShape(OsRadius.m, 3f)

    /** 卡片与 COUI Group 同一形状。 */
    val card: Shape = CouiPageDefaults.shape
}

// ───────────────────────────── 动效 ─────────────────────────────

/** 动效令牌（DESIGN.md §4）。曲线取 COUI 的移动曲线 (0.3, 0, 0.1, 1)。 */
object OsMotion {
    val ease: Easing = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)
    const val FAST = 150
    const val STANDARD = 250
    const val EMPHASIZED = 350
    const val DATA = 450
}
