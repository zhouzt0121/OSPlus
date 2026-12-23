package com.osplus.tools.core.fps

/**
 * 悬浮窗 / 通知 / 总览共用的帧率展示口径（FPS v2）。
 *
 * v1 在系统级帧率不可读（`sysFps == -1`）时会悄悄退回 OSPlus 自身的 Choreographer 帧率。
 * 悬浮窗盖在别的应用上时，那个值只反映 OSPlus 自己（后台时甚至飙到 500+），显示出来比
 * 「不可读」更糟。v2 起一律不再退回：
 *
 * - 系统级帧率可读（> 0）→ 显示数值；
 * - 管线在跑且最新一秒是 idle（或状态 IDLE）→「无新帧」：前台应用静止，没有新帧；
 * - 其余（管线未运行 / 不可用 / 数据过期 / 只有本应用数据源）→ `--`。
 */
object FpsDisplay {

    /** 管线落定的秒最多多旧仍算「实时」（与 DeviceViewModel.FPS_FRESH_MS、FPS_LIVE_FRESH_MS 同值） */
    const val FRESH_MS = 4_000L

    const val IDLE_LABEL = "无新帧"
    const val NA_LABEL = "--"

    /** 展示结论：[placeholder] 为 null 时 [fps] 是可信数值 */
    data class Reading(val fps: Float, val placeholder: String?) {
        val valid: Boolean get() = placeholder == null
        val idle: Boolean get() = placeholder == IDLE_LABEL

        /** 有数值时按 [fmt] 格式化并接上 [unit]；否则返回占位文案（不带单位） */
        fun text(fmt: String = "%.0f", unit: String = ""): String =
            placeholder ?: (fmt.format(fps) + unit)
    }

    fun resolve(sysFps: Float, live: FpsPipeline.LiveState, nowMs: Long): Reading {
        if (sysFps > 0f) return Reading(sysFps, null)
        val latest = live.latest
        val fresh = latest != null && nowMs - latest.wallMs <= FRESH_MS
        val running = live.running && live.status != FpsPipeline.Status.STOPPED &&
            live.status != FpsPipeline.Status.UNAVAILABLE
        if (running && (live.status == FpsPipeline.Status.IDLE || (fresh && latest.idle))) {
            return Reading(0f, IDLE_LABEL)
        }
        return Reading(-1f, NA_LABEL)
    }

    /** 读当前管线状态的便捷入口（Service 用） */
    fun current(sysFps: Float, nowMs: Long = System.currentTimeMillis()): Reading =
        resolve(sysFps, FpsPipeline.state.value, nowMs)
}
