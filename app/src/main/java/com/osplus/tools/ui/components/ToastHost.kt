package com.osplus.tools.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.OsShapes
import com.osplus.tools.ui.theme.OsSpace
import com.osplus.tools.ui.theme.OsType
import com.osplus.tools.ui.theme.osColors
import com.osplus.tools.ui.theme.osSpring
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class OsToast(
    val id: Long,
    val text: String,
    val tone: Tone,
    val onDismiss: (() -> Unit)? = null,
)

class OsToastHostState {
    private var nextId = 1L
    val toasts = mutableStateListOf<OsToast>()

    fun show(text: String, tone: Tone = ToastLogic.toneFor(text), onDismiss: (() -> Unit)? = null) {
        val toast = OsToast(nextId++, text, tone, onDismiss)
        toasts.removeAll { it.text == text }
        toasts.add(toast)
        while (toasts.size > ToastLogic.MAX_VISIBLE + 2) {
            val dropped = toasts.removeAt(0)
            dropped.onDismiss?.invoke()
        }
    }

    fun dismiss(id: Long) {
        val toast = toasts.firstOrNull { it.id == id } ?: return
        toasts.remove(toast)
        toast.onDismiss?.invoke()
    }
}

val LocalOsToastHost = staticCompositionLocalOf { OsToastHostState() }

@Composable
fun rememberOsToastHostState(): OsToastHostState = remember { OsToastHostState() }

/**
 * Sonner 风格堆叠 Toast：后进的在前，旧的缩小上移；弹簧可打断；左右滑动关闭。
 */
@Composable
fun OsToastHost(
    state: OsToastHostState,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = LocalReduceMotion.current
    val visible = state.toasts.takeLast(ToastLogic.MAX_VISIBLE)
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        visible.forEachIndexed { index, toast ->
            val depth = visible.lastIndex - index
            ToastCard(
                toast = toast,
                depth = depth,
                reduceMotion = reduceMotion,
                onDismiss = { state.dismiss(toast.id) },
            )
        }
    }
}

@Composable
private fun ToastCard(
    toast: OsToast,
    depth: Int,
    reduceMotion: Boolean,
    onDismiss: () -> Unit,
) {
    val c = osColors()
    val color = toneColor(toast.tone)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val offsetX = remember(toast.id) { Animatable(0f) }
    val appear = remember(toast.id) { Animatable(if (reduceMotion) 1f else 0f) }
    var drag by remember(toast.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(toast.id, reduceMotion) {
        if (reduceMotion) appear.snapTo(1f) else appear.animateTo(1f, osSpring(false, Spring.StiffnessMedium))
    }
    LaunchedEffect(toast.id) {
        delay(ToastLogic.DURATION_MS)
        onDismiss()
    }

    val stackY = if (reduceMotion) 0f else -depth * 10f * density.density
    val stackScale = if (reduceMotion) 1f else 1f - depth * 0.04f
    val stackAlpha = if (reduceMotion) 1f else 1f - depth * 0.12f

    Row(
        Modifier
            .zIndex((ToastLogic.MAX_VISIBLE - depth).toFloat())
            .padding(horizontal = OsSpace.l)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .graphicsLayer {
                translationX = offsetX.value + drag
                translationY = stackY + (1f - appear.value) * 28f * density.density
                scaleX = stackScale
                scaleY = stackScale
                alpha = appear.value * stackAlpha
            }
            .clip(OsShapes.m)
            .background(c.card)
            .background(c.soft(color))
            .pointerInput(toast.id, reduceMotion) {
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        drag += amount
                        tracker.addPosition(change.uptimeMillis, change.position)
                    },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity().x
                        val should = ToastLogic.shouldDismiss(drag, velocity, density.density)
                        val flung = drag
                        drag = 0f
                        scope.launch {
                            if (should) {
                                val target = if (flung >= 0f) size.width.toFloat() else -size.width.toFloat()
                                if (!reduceMotion) offsetX.animateTo(target, osSpring(false))
                                onDismiss()
                            } else if (!reduceMotion) {
                                offsetX.snapTo(flung)
                                offsetX.animateTo(0f, osSpring(false, Spring.StiffnessMediumLow))
                            }
                        }
                    },
                    onDragCancel = {
                        drag = 0f
                        scope.launch { offsetX.animateTo(0f, osSpring(reduceMotion)) }
                    },
                )
            }
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = when (toast.tone) {
                Tone.Ok -> Icons.Rounded.CheckCircle
                Tone.Warn -> Icons.Rounded.WarningAmber
                Tone.Danger -> Icons.Rounded.Error
                else -> Icons.Rounded.Info
            },
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = color,
        )
        Spacer(Modifier.width(OsSpace.s))
        Text(toast.text, style = OsType.body2, color = c.text1, modifier = Modifier.weight(1f))
    }
}
