package com.osplus.tools

import com.osplus.tools.core.AppManager
import com.osplus.tools.core.ChargeControl
import com.osplus.tools.core.Diagnostics
import com.osplus.tools.core.FpsReport
import com.osplus.tools.core.SysfsWriter
import com.osplus.tools.core.TuningExtras
import com.osplus.tools.core.TuningPreset
import com.osplus.tools.core.ZramAdvanced
import com.osplus.tools.model.FpsRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.0.0 新功能里的纯函数：解析、吸附、统计口径。 */
class V3FeaturesTest {

    // ---------- 帧率 14 维报告 ----------

    @Test
    fun fpsReport_emptyInput_isZero() {
        val r = FpsReport.of(emptyList())
        assertEquals(0, r.validSeconds)
        assertEquals(14, r.dimensions().size)
    }

    @Test
    fun fpsReport_filtersImplausibleSamples() {
        // 250 FPS 与 0 FPS 是不可信读数，必须被物理合理性闸门挡掉
        val recs = listOf(
            FpsRecord(fps = 60f, totalFrames = 60, avgFrameMs = 16.6f, maxFrameMs = 20f),
            FpsRecord(fps = 250f, totalFrames = 250),
            FpsRecord(fps = 0f),
            FpsRecord(fps = 30f, jank = 3, bigJank = 1, totalFrames = 30, avgFrameMs = 33.3f, maxFrameMs = 70f),
        )
        val r = FpsReport.of(recs)
        assertEquals(2, r.validSeconds)
        assertEquals(45f, r.avgFps, 0.01f)
        assertEquals(30f, r.minFps, 0.01f)
        assertEquals(60f, r.maxFps, 0.01f)
        assertEquals(3, r.jank)
        assertEquals(1, r.bigJank)
        assertEquals(90, r.totalFrames)
        assertEquals(3 * 100f / 90, r.jankRate, 0.01f)
        // 按帧数加权的平均帧耗时
        assertEquals((16.6f * 60 + 33.3f * 30) / 90, r.avgFrameMs, 0.01f)
        assertEquals(15f, r.stdFps, 0.01f)
        assertTrue(r.stability in 0f..100f)
    }

    @Test
    fun percentile_nearestRank() {
        val v = (1..100).map { it.toFloat() }
        assertEquals(1f, FpsReport.percentile(v, 1f), 0f)
        assertEquals(5f, FpsReport.percentile(v, 5f), 0f)
        assertEquals(95f, FpsReport.percentile(v.shuffled(), 95f), 0f)
    }

    // ---------- 调优预设 ----------

    private val cluster = TuningExtras.Cluster(
        cores = listOf(0, 1, 2, 3),
        hwMinKhz = 300_000,
        hwMaxKhz = 2_000_000,
        steps = listOf(300_000, 600_000, 900_000, 1_200_000, 1_500_000, 1_800_000, 2_000_000),
        governor = "walt",
        governors = listOf("walt", "performance"),
    )

    @Test
    fun preset_powerSave_capsAt60PercentSnappedDown() {
        val (min, max) = TuningExtras.presetLimits(TuningPreset.PowerSave, cluster)
        assertEquals(300_000L, min)
        assertEquals(1_200_000L, max) // 60% = 1.2 GHz 恰好是挡位
    }

    @Test
    fun preset_balanced_isFullRange() {
        assertEquals(300_000L to 2_000_000L, TuningExtras.presetLimits(TuningPreset.Balanced, cluster))
    }

    @Test
    fun preset_performance_raisesFloorSnappedUp() {
        val (min, max) = TuningExtras.presetLimits(TuningPreset.Performance, cluster)
        // 300 + 0.4 × 1700 = 980 MHz → 向上吸附到 1.2 GHz
        assertEquals(1_200_000L, min)
        assertEquals(2_000_000L, max)
    }

    @Test
    fun parseCpuList_rangesAndSingles() {
        assertEquals(listOf(0, 1, 2, 3, 6), TuningExtras.parseCpuList("0-3,6"))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), TuningExtras.parseCpuList("0-7\n"))
        assertEquals(emptyList<Int>(), TuningExtras.parseCpuList(""))
    }

    // ---------- 选择器节点 ----------

    @Test
    fun selector_bracketAndOptions() {
        val raw = "lzo lzo-rle [lz4] zstd"
        assertEquals("lz4", SysfsWriter.bracketSelected(raw))
        assertEquals(listOf("lzo", "lzo-rle", "lz4", "zstd"), SysfsWriter.selectorOptions(raw))
        assertTrue(SysfsWriter.selectorMatch("lz4", raw))
    }

    // ---------- ZRAM ----------

    @Test
    fun mmStat_parsesFirstThreeColumns() {
        val (o, c, u) = ZramAdvanced.parseMmStat("4096000 1024000 1100000 0 2000000 10 20 0")
        assertEquals(4_096_000L, o)
        assertEquals(1_024_000L, c)
        assertEquals(1_100_000L, u)
        assertEquals(4.0, ZramAdvanced.State(origBytes = o, comprBytes = c).ratio, 1e-6)
    }

    // ---------- 应用管理 ----------

    @Test
    fun packageSet_andSuspendedParse() {
        assertEquals(setOf("a.b", "c.d"), AppManager.packageSet("package:a.b\npackage:c.d\n\n"))
        val dump = """
              Package [com.foo]
                User 0: ceDataInode=1 installed=true hidden=false suspended=true
              Package [com.bar]
                User 0: ceDataInode=2 installed=true hidden=false suspended=false
        """.trimIndent()
        assertEquals(setOf("com.foo"), AppManager.parseSuspended(dump))
        assertEquals("speed-profile", AppManager.parseCompileStatus("    arm64: [status=speed-profile] [reason=bg-dexopt]"))
    }

    @Test
    fun protectedApps() {
        assertTrue(AppManager.isProtected("com.android.systemui"))
        assertTrue(AppManager.isProtected("com.google.android.gms"))
        assertTrue(!AppManager.isProtected("com.tencent.mm"))
    }

    // ---------- 充电 ----------

    @Test
    fun charge_unitHeuristics() {
        assertEquals(3000, ChargeControl.toMilliAmp(3_000_000))
        assertEquals(3000, ChargeControl.toMilliAmp(3000))
        assertEquals("2000000", ChargeControl.toNodeValue("/sys/class/power_supply/battery/constant_charge_current_max", 3_000_000, 2000))
        assertEquals("2000", ChargeControl.toNodeValue("/sys/class/oplus_chg/battery/battery_cc", 3000, 2000))
    }

    // ---------- 诊断 ----------

    @Test
    fun census_parse() {
        val out = "OK|/proc/stat|cpu 1 2 3\nPERM|/sys/x\nNO|/sys/y\ngarbage"
        val r = Diagnostics.parseCensus(out)
        assertEquals(3, r.size)
        assertEquals(Diagnostics.NodeState.Ok, r[0].state)
        assertEquals("cpu 1 2 3", r[0].sample)
        assertEquals(Diagnostics.NodeState.Denied, r[1].state)
        assertEquals(Diagnostics.NodeState.Missing, r[2].state)
    }
}
