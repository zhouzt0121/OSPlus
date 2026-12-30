package com.osplus.tools.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiContentColor
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors

/*
 * 基础件（3.1.0）：文字、图标、按压反馈、页面留白、栏位能力探测。
 *
 * 文字与图标的颜色缺省读 COUI 内容色（LocalCouiContentColor），放进 COUI 插槽时自动跟随组件配色；
 * 独立使用时退回 text1。字号一律走 [OsType]。
 */

/** 文字。缺省字阶 [OsType.body2]。 */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = OsType.body2,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.merge(
            TextStyle(
                color = resolveContentColor(color, style),
                fontSize = fontSize,
                fontStyle = fontStyle,
                fontWeight = fontWeight,
                fontFamily = fontFamily,
                letterSpacing = letterSpacing,
                textDecoration = textDecoration,
                textAlign = textAlign ?: TextAlign.Unspecified,
                lineHeight = lineHeight,
            ),
        ),
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
    )
}

/** AnnotatedString 版本。 */
@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = OsType.body2,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    inlineContent: Map<String, InlineTextContent> = emptyMap(),
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.merge(TextStyle(color = resolveContentColor(color, style))),
        maxLines = maxLines,
        overflow = overflow,
        inlineContent = inlineContent,
    )
}

@Composable
private fun resolveContentColor(color: Color, style: TextStyle): Color = when {
    color.isSpecified -> color
    style.color.isSpecified -> style.color
    LocalCouiContentColor.current.isSpecified -> LocalCouiContentColor.current
    else -> CouiTheme.colorScheme.onSurface
}

/** 矢量图标。tint 缺省跟随 COUI 内容色。 */
@Composable
fun Icon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    val resolved = when {
        tint.isSpecified -> tint
        LocalCouiContentColor.current.isSpecified -> LocalCouiContentColor.current
        else -> CouiTheme.colorScheme.onSurface
    }
    Image(
        painter = rememberVectorPainter(imageVector),
        contentDescription = contentDescription,
        modifier = modifier,
        colorFilter = ColorFilter.tint(resolved),
    )
}

/** 点击 + COUI 按压反馈（缩放 + 压暗），无水波纹。 */
@Composable
fun Modifier.pressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
): Modifier {
    val source = remember { MutableInteractionSource() }
    val dark = osColors().isDark
    return this
        .couiButtonFeedback(dark, source, enabled)
        .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
}

/** Scaffold 返回的栏位 Padding（顶栏 / 底栏实测高度），由 OsPlusApp 提供。 */
val LocalScaffoldPadding = staticCompositionLocalOf { PaddingValues(0.dp) }

/** 一级页是否叠着浮动底栏。二级浮层没有底栏，不能再预留底栏高度。 */
val LocalHasBottomBar = staticCompositionLocalOf { false }

/** 浮动底栏本体高度（不含系统导航条）。COUI 浮动栏约 64–80dp，再留一点阴影余量。 */
val FloatingTabBarClearance: Dp = 88.dp

/**
 * 列表底部留白：取 Scaffold 实测底栏、系统导航条 + 浮动底栏高度的较大值，
 * 再加页面安全留白与 IME。Scaffold 若没把浮动底栏算进 padding，这里仍能让出位置。
 */
fun bottomContentPadding(
    scaffoldBottom: Dp,
    navigationBar: Dp,
    hasBottomBar: Boolean,
    imeBottom: Dp,
    extra: Dp = OsSpace.xxl,
): Dp {
    val bar = if (hasBottomBar) navigationBar + FloatingTabBarClearance else navigationBar
    return max(scaffoldBottom, bar) + extra + imeBottom
}

/**
 * COUI 浮动材质（RuntimeShader + Mesh 阴影）是否可用。
 *
 * 由根布局在启动时试建一次 `CouiFloatingRenderer` 得出：真机（API 34+、HWUI）为 true；
 * 图形后端不支持 Mesh 的环境（部分 GPU 驱动、Robolectric 截图）为 false，
 * 此时顶栏按钮与底栏退回不透明的同形态组件，界面结构不变。
 */
val LocalFloatingEffects = staticCompositionLocalOf { true }

/**
 * 所有页面 LazyColumn 的统一 contentPadding（DESIGN.md §6）：
 * 栏位实测高度 + 左右 16dp（= COUI Group 外边距）+ 底部安全留白。
 * 一级页额外保证让出浮动底栏与系统导航条，避免「整机功耗」等末尾卡片被挡住。
 */
@Composable
fun pageContentPadding(): PaddingValues {
    val bars = LocalScaffoldPadding.current
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(
        start = OsSpace.page,
        end = OsSpace.page,
        top = bars.calculateTopPadding() + OsSpace.s,
        bottom = bottomContentPadding(
            scaffoldBottom = bars.calculateBottomPadding(),
            navigationBar = navBottom,
            hasBottomBar = LocalHasBottomBar.current,
            imeBottom = imeBottom,
        ),
    )
}
