package com.osplus.tools.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.itos.coui.theme.CouiPresets
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiDarkTheme

/** 可选的主题模式（对外暴露的简化集合）。3.0.0 起不再依赖 Miuix 的 ColorSchemeMode。 */
enum class AppThemeMode(val label: String) {
    System("跟随系统"),
    Light("浅色"),
    Dark("深色"),
}

/**
 * 应用主题（3.0.0：COUI-Kit）。
 *
 * - 深浅色：由「设置 → 外观」决定，`LocalCouiDarkTheme` 同步给所有 COUI 组件，
 *   这样组件内部 `CouiTheme.isDark` 与应用开关一致，不会出现「应用深色、开关浅色」。
 * - 壁纸取色：COUI 原生预设是固定冷蓝（Theme.COUI，#0080FF）。开启壁纸取色时，
 *   用 Android 12+ 的系统调色板 `system_accent1_*` 替换强调色，其余中性色仍用 COUI 预设，
 *   避免整页被染色后数据可读性下降。
 */
@Composable
fun OSPlusTheme(
    mode: AppThemeMode = AppThemeMode.System,
    monet: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        AppThemeMode.System -> isSystemInDarkTheme()
        AppThemeMode.Light -> false
        AppThemeMode.Dark -> true
    }
    val base = if (dark) CouiPresets.Dark else CouiPresets.Light
    val scheme = if (monet) {
        val ctx = LocalContext.current
        val accent = runCatching {
            Color(
                ctx.getColor(
                    if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600,
                ),
            )
        }.getOrNull()
        if (accent != null) {
            base.copy(
                accent = accent,
                accentOnSurface = accent,
                checkboxAccent = accent,
                menuCheckboxAccent = accent,
            )
        } else {
            base
        }
    } else {
        base
    }
    val reduceMotion = rememberReduceMotion()
    CompositionLocalProvider(
        LocalCouiDarkTheme provides dark,
        LocalReduceMotion provides reduceMotion,
    ) {
        CouiTheme(darkTheme = dark, colorScheme = scheme, content = content)
    }
}
