package com.osplus.tools.ui.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * 系统「移除动画」：`Settings.Global.ANIMATOR_DURATION_SCALE == 0`。
 * 自定义动效（数字滚动、Toast 堆叠、搜索清除）必须读这个值，不能只依赖 Compose 内置过渡。
 */
val LocalReduceMotion = compositionLocalOf { false }

fun animatorDurationScale(resolver: android.content.ContentResolver): Float =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

@Composable
fun rememberReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var scale by remember { mutableFloatStateOf(animatorDurationScale(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scale = animatorDurationScale(resolver)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return scale == 0f
}

/** 150–350ms 量级的可打断弹簧；减弱动态时立刻到位。 */
fun <T> osSpring(reduceMotion: Boolean, stiffness: Float = Spring.StiffnessMedium): FiniteAnimationSpec<T> =
    if (reduceMotion) snap() else spring(dampingRatio = 0.86f, stiffness = stiffness)

fun <T> osTween(reduceMotion: Boolean, durationMs: Int): FiniteAnimationSpec<T> =
    if (reduceMotion) snap() else tween(durationMs.coerceIn(OsMotion.FAST, OsMotion.EMPHASIZED), easing = OsMotion.ease)
