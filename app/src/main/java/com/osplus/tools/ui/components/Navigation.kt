package com.osplus.tools.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.topappbar.TopAppBarButton
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors

/*
 * 顶栏动作（3.0.0：COUI `TopAppBarButton`）。
 *
 * 2.x 的顶栏是自绘 Row + 液态玻璃按钮，每页的顶栏由根布局统一渲染一次以保证尺寸一致。
 * 3.0.0 改用 COUI `TopAppBar`（渐进模糊背景、自动处理状态栏安全区），
 * 顶栏仍只在 OsPlusApp 里渲染：一级页一个、路由浮层一个。
 *
 * 顶栏按钮是 COUI 浮动材质按钮（API 34+，本应用 minSdk 36），
 * 采样源由 COUI Scaffold 的 topBar 槽位自动提供。
 *
 * 3.1.0：浮动材质不可用（[LocalFloatingEffects] = false，例如 GPU 驱动不支持 Mesh、
 * Robolectric 截图）时，`TopAppBarButton` 会在默认参数里构造 renderer 并抛出
 * 「MeshSpecification construction failed」，因此退回 [PlainTopBarButton]：同尺寸、同形状的不透明按钮。
 */

/**
 * 顶栏按钮的统一入口：浮动材质可用时用 COUI `TopAppBarButton`，否则用不透明退路。
 * 根布局的返回按钮也走这里。
 */
@Composable
fun OsTopBarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    text: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalFloatingEffects.current) {
        TopAppBarButton(modifier = modifier, onClick = onClick, enabled = enabled, text = text, content = content)
    } else {
        PlainTopBarButton(onClick, modifier, enabled, text, content)
    }
}

/** 不透明顶栏按钮（浮动材质的退路）：40dp 圆 / 胶囊，`card` 底，COUI 按压回弹。 */
@Composable
private fun PlainTopBarButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    text: Boolean,
    content: @Composable RowScope.() -> Unit,
) {
    val c = osColors()
    Box(
        modifier
            .padding(horizontal = 3.dp)
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(if (text) CouiCapsuleShape else CircleShape)
            .background(c.card)
            .pressable(onClick = onClick, enabled = enabled)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.padding(horizontal = if (text) 12.dp else 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** 圆形图标按钮。 */
@Composable
fun OsTopBarAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    enabled: Boolean = true,
) {
    OsTopBarButton(
        modifier = modifier,
        onClick = onClick,
        enabled = enabled,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: Color.Unspecified,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** 胶囊文字按钮（图标 + 文案）。 */
@Composable
fun OsTopBarPillAction(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OsTopBarButton(
        modifier = modifier,
        onClick = onClick,
        enabled = enabled,
        text = true,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(text = label, style = OsType.body2, maxLines = 1)
    }
}
