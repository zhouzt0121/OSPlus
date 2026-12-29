package com.osplus.tools

import com.osplus.tools.core.fps.FpsDisplay
import com.osplus.tools.core.fps.FpsPipeline
import com.osplus.tools.core.fps.FpsSecond
import com.osplus.tools.core.fps.FpsSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 悬浮窗 / 通知 / 总览的帧率口径：系统级不可读时不退回 OSPlus 自身帧率 */
class FpsDisplayTest {

    private val now = 1_000_000L

    private fun live(
        status: FpsPipeline.Status = FpsPipeline.Status.ACTIVE,
        running: Boolean = true,
        latest: FpsSecond? = null,
    ) = FpsPipeline.LiveState(running = running, status = status, source = FpsSource.SF_LATENCY, latest = latest)

    @Test
    fun systemFpsShownAsNumber() {
        val r = FpsDisplay.resolve(119.6f, live(), now)
        assertTrue(r.valid)
        assertEquals("120", r.text())
        assertEquals("120FPS", r.text(unit = "FPS"))
        assertEquals("119.6", r.text("%.1f"))
    }

    @Test
    fun idleShowsNoNewFrames() {
        val idleSec = FpsSecond(wallMs = now - 1000, frames = 0, fps = 0f, idle = true)
        val r = FpsDisplay.resolve(-1f, live(status = FpsPipeline.Status.IDLE, latest = idleSec), now)
        assertFalse(r.valid)
        assertTrue(r.idle)
        assertEquals("无新帧", r.text(unit = "f"))
        // 状态仍是 ACTIVE 但最新一秒 idle，同样算静止
        assertEquals("无新帧", FpsDisplay.resolve(-1f, live(latest = idleSec), now).text())
    }

    @Test
    fun unreadableShowsDashesNotOwnFps() {
        // 管线没跑
        assertEquals("--", FpsDisplay.resolve(-1f, live(running = false, status = FpsPipeline.Status.STOPPED), now).text(unit = "FPS"))
        // 不可用
        assertEquals("--", FpsDisplay.resolve(-1f, live(status = FpsPipeline.Status.UNAVAILABLE), now).text())
        // 最新一秒过期的 idle 不算「无新帧」
        val stale = FpsSecond(wallMs = now - 10_000, frames = 0, fps = 0f, idle = true)
        assertEquals("--", FpsDisplay.resolve(-1f, live(latest = stale), now).text())
        // 只有本应用（Choreographer）数据时 VM 给的 sysFps = -1 → 仍是 `--`
        val own = FpsSecond(wallMs = now - 1000, frames = 60, fps = 60f, source = FpsSource.CHOREOGRAPHER)
        assertEquals("--", FpsDisplay.resolve(-1f, live(status = FpsPipeline.Status.FALLBACK, latest = own), now).text())
    }
}
