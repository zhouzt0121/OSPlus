package com.osplus.tools

import com.osplus.tools.core.fps.FpsPipeline
import com.osplus.tools.core.fps.FpsSecond
import com.osplus.tools.core.fps.FpsSource
import com.osplus.tools.ui.components.Tone
import com.osplus.tools.ui.screen.fpsLiveReading
import com.osplus.tools.ui.screen.fpsSessionSubtitle
import com.osplus.tools.ui.screen.fpsSourceLabel
import com.osplus.tools.ui.screen.fpsStatusLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** FPS v2 界面口径：数据源标签、空闲 / 过期判定、会话副文 */
class FpsLiveUiTest {

    private val now = 1_000_000L

    private fun live(
        status: FpsPipeline.Status = FpsPipeline.Status.ACTIVE,
        source: FpsSource = FpsSource.SF_LATENCY,
        latest: FpsSecond? = null,
    ) = FpsPipeline.LiveState(running = true, status = status, source = source, pkg = "com.game", latest = latest)

    @Test
    fun sourceLabels() {
        assertEquals("SurfaceFlinger 逐帧", fpsSourceLabel(FpsSource.SF_LATENCY))
        assertEquals("TimeStats", fpsSourceLabel(FpsSource.SF_TIMESTATS))
        assertEquals("gfxinfo", fpsSourceLabel(FpsSource.GFXINFO))
        assertEquals("显示控制器(全屏)", fpsSourceLabel(FpsSource.DRM))
        assertEquals("本应用", fpsSourceLabel(FpsSource.CHOREOGRAPHER))
        assertEquals("TimeStats", fpsSourceLabel("sf_timestats"))
        assertEquals(null, fpsSourceLabel(null as String?))
        assertEquals(Tone.Warn, fpsStatusLabel(FpsPipeline.Status.FALLBACK).second)
    }

    @Test
    fun activeSecondShowsFps() {
        val r = fpsLiveReading(
            live(latest = FpsSecond(wallMs = now - 1500, frames = 120, fps = 119.6f, avgFrameMs = 8.4f, p95FrameMs = 9.1f)),
            now,
        )
        assertTrue(r.fresh)
        assertFalse(r.idle)
        assertEquals("119.6", r.value)
        assertEquals("FPS", r.unit)
        assertTrue(r.context.contains("P95 9.1 ms"))
    }

    @Test
    fun idleSecondShowsNoNewFramesNotOwnFps() {
        val r = fpsLiveReading(
            live(status = FpsPipeline.Status.IDLE, latest = FpsSecond(wallMs = now - 1000, frames = 0, fps = 0f, idle = true)),
            now,
        )
        assertTrue(r.idle)
        assertEquals("无新帧", r.value)
        assertEquals(null, r.unit)
    }

    @Test
    fun staleOrMissingSecondShowsDash() {
        assertEquals("--", fpsLiveReading(live(latest = null), now).value)
        val stale = fpsLiveReading(live(latest = FpsSecond(wallMs = now - 10_000, frames = 60, fps = 60f)), now)
        assertEquals("--", stale.value)
        assertFalse(stale.fresh)
        assertEquals("--", fpsLiveReading(FpsPipeline.LiveState(), now).value)
    }

    @Test
    fun choreographerIsLabelledAsOwnApp() {
        val r = fpsLiveReading(
            live(
                status = FpsPipeline.Status.FALLBACK,
                source = FpsSource.CHOREOGRAPHER,
                latest = FpsSecond(wallMs = now - 1000, frames = 60, fps = 60f, source = FpsSource.CHOREOGRAPHER),
            ),
            now,
        )
        assertEquals("60.0", r.value)
        assertTrue(r.context.contains("只反映 OSPlus 自身"))
    }

    @Test
    fun sessionSubtitleUsesDominantPackage() {
        val s = fpsSessionSubtitle("原神", "com.miHoYo.Yuanshen", "sf_latency", 120f, 300, "05:00", ended = true)
        assertEquals("原神 · SurfaceFlinger 逐帧 · 120 Hz · 300 条 · 05:00", s)
        val old = fpsSessionSubtitle("", null, null, -1f, 10, null, ended = false)
        assertEquals("未知应用 · 10 条 · 未正常结束", old)
    }
}
