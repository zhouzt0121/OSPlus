package com.osplus.tools.ui.components

/** Sonner 风格滑动关闭：位移或速度任一超过阈值即关闭。 */
object ToastLogic {
    const val DISTANCE_DP = 72f
    const val VELOCITY_PX = 900f
    const val MAX_VISIBLE = 3
    const val DURATION_MS = 3_500L

    fun shouldDismiss(distancePx: Float, velocityPx: Float, density: Float): Boolean {
        val threshold = DISTANCE_DP * density
        return kotlin.math.abs(distancePx) >= threshold || kotlin.math.abs(velocityPx) >= VELOCITY_PX
    }

    fun toneFor(text: String): Tone = when {
        "未生效" in text || "失败" in text || "✗" in text || "不可" in text -> Tone.Warn
        "错误" in text || "无法" in text -> Tone.Danger
        else -> Tone.Ok
    }
}
