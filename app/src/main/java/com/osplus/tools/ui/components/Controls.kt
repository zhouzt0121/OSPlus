package com.osplus.tools.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button as CouiButton
import com.itos.coui.button.CouiButtonColors
import com.itos.coui.button.CouiButtonStyle as CouiButtonVariant
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.segmentbutton.SegmentedControl as CouiSegmentedControl
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.slider.Slider
import com.itos.coui.switch.CouiSwitchDefaults
import com.itos.coui.switch.Switch
import com.itos.coui.theme.CouiTheme
import com.itos.coui.textfield.CouiTextFieldDefaults
import com.itos.coui.textfield.TextField as CouiTextField
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.OsMotion
import com.osplus.tools.ui.theme.OsShapes
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.ui.theme.osTween

/*
 * 控件（DESIGN.md §3.7 / §3.12）。标准按钮、有效选中态分段、输入框、开关与滑条直接用 COUI；
 * ChoiceChip 保留宿主单选/多选状态与无障碍语义，无选中项的分段场景保留自绘回退。
 */

/** 按钮风格。 */
enum class OsButtonStyle {
    /** 强调色实心：一屏最多一个主操作。 */
    Primary,

    /** 强调色浅底：常规操作。 */
    Tonal,

    /** 中性浅底：次要操作。 */
    Neutral,

    /** 危险色实心：只用于确认高风险写入。 */
    Danger,
}

/** 胶囊按钮，最小高 44dp。禁用态 45% 透明且自己拦截点击。 */
@Composable
fun OsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: OsButtonStyle = OsButtonStyle.Tonal,
    height: Dp = OsSpace.touch,
    horizontalPadding: Dp = 20.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val c = osColors()
    val (surface, contentColor) = when (style) {
        OsButtonStyle.Primary -> c.accent to c.onAccent
        OsButtonStyle.Tonal -> c.soft(c.accent) to c.accent
        OsButtonStyle.Neutral -> c.fill to c.text1
        OsButtonStyle.Danger -> c.danger to Color.White
    }
    CouiButton(
        modifier = modifier.heightIn(min = height),
        onClick = onClick,
        enabled = enabled,
        dark = c.isDark,
        style = if (style == OsButtonStyle.Primary) CouiButtonVariant.Primary else CouiButtonVariant.Secondary,
        colors = CouiButtonColors(
            surface = surface,
            content = contentColor,
            disabledSurface = surface.copy(alpha = 0.45f),
            disabledContent = contentColor.copy(alpha = 0.45f),
        ),
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 0.dp),
        content = content,
    )
}

/** 文字按钮（可带前置图标）。 */
@Composable
fun OsTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: OsButtonStyle = OsButtonStyle.Tonal,
    icon: ImageVector? = null,
) {
    OsButton(onClick = onClick, modifier = modifier, enabled = enabled, style = style) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp))
        Text(
            text = text,
            style = OsType.label,
            fontWeight = if (style == OsButtonStyle.Primary || style == OsButtonStyle.Danger) {
                FontWeight.SemiBold
            } else {
                FontWeight.Medium
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 页面内动作按钮：`filled` = 强调浅底（主要），否则中性浅底（次要）。 */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    OsTextButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        style = if (filled) OsButtonStyle.Tonal else OsButtonStyle.Neutral,
    )
}

/** COUI 开关。 */
@Composable
fun OsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val dark = CouiTheme.isDark
    Switch(
        modifier = modifier,
        checked = checked,
        onCheckedChange = onCheckedChange,
        dark = dark,
        colors = CouiSwitchDefaults.colors(CouiTheme.colorScheme.accent, dark),
        enabled = enabled,
    )
}

/** COUI 滑条；[steps] > 0 为分段滑条（挡位等离散值）。 */
@Composable
fun OsSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    onValueChangeFinished: () -> Unit = {},
) {
    Slider(
        modifier = modifier.fillMaxWidth(),
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        onValueChangeFinished = onValueChangeFinished,
    )
}

/** 卡内带开关的行（独立设置列表请用 [PrefSwitch]）。 */
@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val c = osColors()
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = OsSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = OsType.body, color = if (enabled) c.text1 else c.text3)
            summary?.let {
                Spacer(Modifier.height(OsSpace.xxs))
                Text(it, style = OsType.caption, color = c.text2)
            }
        }
        Spacer(Modifier.width(OsSpace.m))
        OsSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

/**
 * 单选胶囊：选中用「底色 + 文字色」整体变化表达（不打勾，宽度不跳）。
 * 用于调速器、核心、算法这类一组互斥选项。
 */
@Composable
fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = osColors()
    val reduceMotion = LocalReduceMotion.current
    val content by animateColorAsState(
        if (selected) c.accent else c.text1,
        osTween(reduceMotion, OsMotion.FAST),
        label = "chipContent",
    )
    val container by animateColorAsState(
        if (selected) c.soft(c.accent) else c.fill,
        osTween(reduceMotion, OsMotion.FAST),
        label = "chipContainer",
    )
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .heightIn(min = 36.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CouiCapsuleShape)
            .background(container)
            .then(if (selected) Modifier.border(1.dp, c.accent.copy(alpha = 0.5f), CouiCapsuleShape) else Modifier)
            .couiButtonFeedback(c.isDark, source, enabled)
            .clickable(source, null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = OsSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = OsType.label,
            color = content,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * 分段控件：存在有效选中项时使用 COUI SegmentedControl；[selectedIndex] = -1 表示没有常驻选中项，
 * 该情形使用等高自绘回退，避免伪造一个选中项。
 */
@Composable
fun SegmentedTabs(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = osColors()
    if (items.isNotEmpty() && selectedIndex in items.indices) {
        CouiSegmentedControl(
            modifier = modifier.fillMaxWidth().height(36.dp),
            labels = items,
            selectedIndex = selectedIndex,
            onSelected = onSelect,
            dark = c.isDark,
            enabled = enabled,
            small = true,
            containerColor = c.track,
            indicatorColor = if (c.isDark) c.fill else c.card,
        )
        return
    }

    UnselectedSegmentedTabs(items, selectedIndex, onSelect, modifier, enabled, c)
}

@Composable
private fun UnselectedSegmentedTabs(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    c: com.osplus.tools.ui.theme.OsColors,
) {
    val count = items.size.coerceAtLeast(1)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CouiCapsuleShape)
            .background(c.track)
            .padding(3.dp),
    ) {
        val segment = maxWidth / count
        if (selectedIndex in 0 until count) {
            val reduceMotion = LocalReduceMotion.current
            val offset by animateDpAsState(
                segment * selectedIndex,
                osTween(reduceMotion, OsMotion.STANDARD),
                label = "segOffset",
            )
            Box(
                Modifier
                    .offset(x = offset)
                    .width(segment)
                    .fillMaxHeight()
                    .clip(CouiCapsuleShape)
                    .background(if (c.isDark) c.fill else c.card)
                    .border(0.5.dp, c.hairline, CouiCapsuleShape),
            )
        }
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            items.forEachIndexed { index, label ->
                val source = remember { MutableInteractionSource() }
                val selected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CouiCapsuleShape)
                        .couiButtonFeedback(c.isDark, source, enabled)
                        .clickable(source, null, enabled = enabled, role = Role.Tab) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = OsType.label,
                        color = if (selected) c.text1 else c.text2,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** 数字 / 文本输入框：COUI TextField 放在 `fill` 底圆角容器中，标签保留在上方。 */
@Composable
fun NumberInputField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    numeric: Boolean = false,
) {
    val c = osColors()
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = OsType.caption, color = c.text2)
        Spacer(Modifier.height(6.dp))
        CouiTextField(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OsSpace.touch)
                .clip(OsShapes.m)
                .background(c.fill),
            value = value,
            onValueChange = onValueChange,
            minLines = 1,
            maxLines = 1,
            textStyle = OsType.body.copy(fontFeatureSettings = "tnum"),
            placeholder = "—",
            keyboardOptions = KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
            ),
            dark = c.isDark,
            colors = CouiTextFieldDefaults.colors(c.isDark).copy(
                text = c.text1,
                placeholder = c.text3,
                cursor = c.accent,
                disabled = c.text3,
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
        )
    }
}

/**
 * Apple 搜索栏：放大镜、占位说明、聚焦描边、有内容时出现清除按钮、聚焦时出现「取消」。
 * 真正的输入框只有一个，IME / 粘贴 / 无障碍保持系统行为。
 */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val c = osColors()
    val reduceMotion = LocalReduceMotion.current
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val border by animateColorAsState(
        if (focused) c.accent.copy(alpha = 0.55f) else c.hairline,
        osTween(reduceMotion, OsMotion.FAST),
        label = "searchBorder",
    )
    val fill by animateColorAsState(
        if (focused) c.card else c.fill,
        osTween(reduceMotion, OsMotion.FAST),
        label = "searchFill",
    )

    fun cancel() {
        onValueChange("")
        keyboard?.hide()
        focusManager.clearFocus()
    }

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = OsSpace.touch)
                .clip(CouiCapsuleShape)
                .background(fill)
                .border(1.dp, border, CouiCapsuleShape)
                .padding(horizontal = OsSpace.l, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(CouiIcons.Outlined.Search, contentDescription = null, tint = if (focused) c.accent else c.text3, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(OsSpace.s))
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(placeholder, style = OsType.body, color = c.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = OsType.body.copy(color = c.text1),
                    cursorBrush = SolidColor(c.accent),
                    interactionSource = source,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboard?.hide()
                            focusManager.clearFocus()
                        },
                    ),
                )
            }
            AnimatedVisibility(
                visible = value.isNotEmpty(),
                enter = fadeIn(osTween(reduceMotion, OsMotion.FAST)),
                exit = fadeOut(osTween(reduceMotion, OsMotion.FAST)),
            ) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CouiCapsuleShape)
                        .clickable(role = Role.Button, onClick = { onValueChange("") }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Cancel, contentDescription = "清除搜索", tint = c.text3, modifier = Modifier.size(18.dp))
                }
            }
        }
        AnimatedVisibility(
            visible = focused,
            enter = fadeIn(osTween(reduceMotion, OsMotion.STANDARD)),
            exit = fadeOut(osTween(reduceMotion, OsMotion.FAST)),
        ) {
            Text(
                "取消",
                style = OsType.label,
                color = c.accent,
                modifier = Modifier
                    .padding(start = OsSpace.s)
                    .clip(CouiCapsuleShape)
                    .clickable(role = Role.Button, onClick = { cancel() })
                    .padding(horizontal = OsSpace.s, vertical = OsSpace.s),
            )
        }
    }
}
