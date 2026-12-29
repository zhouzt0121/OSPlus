package com.osplus.tools

import com.osplus.tools.core.FpsReport
import com.osplus.tools.core.FpsSchema
import com.osplus.tools.core.fps.FpsPipeline
import com.osplus.tools.core.fps.FpsRecordMapper
import com.osplus.tools.core.fps.FpsSecond
import com.osplus.tools.core.fps.FpsSource
import com.osplus.tools.core.fps.FpsSysMetrics
import com.osplus.tools.core.fps.FrameBlobCodec
import com.osplus.tools.core.fps.FrameMath
import com.osplus.tools.core.fps.FrameSessionSummary
import com.osplus.tools.core.fps.FrameTimelineEngine
import com.osplus.tools.core.fps.JankDetector
import com.osplus.tools.core.fps.SurfaceFlingerParsers
import com.osplus.tools.model.FpsRecord
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.DriverManager

/** FPS v2：解析 / 选层 / 卡顿 / 百分位 / 引擎 / 编码 / 迁移 */
class FpsV2Test {

    private val MAX = Long.MAX_VALUE

    // ------------------------------------------------------------------ --latency

    /** 旧版 FrameTracker 风格：未用槽位全 0、最新帧 present fence pending = INT64_MAX */
    private val latencyFixture = """
        8333333
        0	0	0
        0	0	0
        1000000000000	1000008333333	1000004000000
        1000008333333	1000016666666	1000012000000
        1000016666666	1000025000000	1000020000000
        1000016666666	1000025000000	1000020000000
        1000025000000	1000033333333	1000028000000
        1000033333333	$MAX	1000036000000
        $MAX	$MAX	$MAX

    """.trimIndent()

    @Test fun `latency parses period, drops zero and pending rows, dedups`() {
        val p = SurfaceFlingerParsers.parseLatency(latencyFixture)
        assertTrue(p.supported)
        assertEquals(8_333_333L, p.vsyncPeriodNs)
        assertEquals(9, p.rows)
        assertEquals(2, p.pendingRows)
        assertArrayEquals(
            longArrayOf(1000008333333, 1000016666666, 1000025000000, 1000033333333),
            p.presentNs,
        )
        assertEquals(120f, SurfaceFlingerParsers.refreshHz(p.vsyncPeriodNs), 0.1f)
    }

    @Test fun `latency header only and unsupported output`() {
        val h = SurfaceFlingerParsers.parseLatency("11111111\n\n")
        assertTrue(h.supported); assertTrue(h.headerOnly); assertEquals(0, h.validFrames)
        assertEquals(90f, SurfaceFlingerParsers.refreshHz(h.vsyncPeriodNs), 0.1f)
        val bad = SurfaceFlingerParsers.parseLatency("SurfaceFlinger dump:\nDisplay 0 …")
        assertFalse(bad.supported)
        assertFalse(SurfaceFlingerParsers.parseLatency("").supported)
    }

    // ------------------------------------------------------------------ 选层

    /** Android 15+ 的 --list（SoloX issue #303 中的真实输出） */
    private val listA15 = """
        RequestedLayerState{ActivityRecord{268222159 u0 com.mlcg.game/org.cocos2dx.javascript.AppActivity#608 parentId=607}
        RequestedLayerState{Bounds for - com.mlcg.game/org.cocos2dx.javascript.AppActivity#827 parentId=824}
        RequestedLayerState{b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity]#828 parentId=827 relativeParentId=824 z=-2}
        RequestedLayerState{Background for b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity]#830 parentId=828 relativeParentId=824 z=-2147483648}
        RequestedLayerState{3edf32e ActivityRecordInputSink com.mlcg.game/org.cocos2dx.javascript.AppActivity#618 parentId=608 z=-2147483648}
        RequestedLayerState{com.mlcg.game/org.cocos2dx.javascript.AppActivity#824 parentId=620}
        RequestedLayerState{84cd611 com.mlcg.game/org.cocos2dx.javascript.AppActivity#620 parentId=608}
        RequestedLayerState{b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity](BLAST)#829 parentId=828}
    """.trimIndent()

    @Test fun `layer list A15 extracts real names including spaces`() {
        val names = SurfaceFlingerParsers.parseLayerList(listA15)
        assertTrue(names.contains("b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity](BLAST)#829"))
        assertTrue(names.contains("com.mlcg.game/org.cocos2dx.javascript.AppActivity#824"))
        assertTrue(names.none { it.contains("parentId") })
    }

    @Test fun `rank prefers BLAST SurfaceView, excludes helper layers, penalizes WM container`() {
        val ranked = SurfaceFlingerParsers.rankLayers(SurfaceFlingerParsers.parseLayerList(listA15), "com.mlcg.game")
        assertEquals("b806cd2 SurfaceView[com.mlcg.game/org.cocos2dx.javascript.AppActivity](BLAST)#829", ranked[0])
        assertTrue(ranked.none { it.startsWith("Background for") || it.startsWith("Bounds for") || it.contains("InputSink") || it.contains("ActivityRecord{") })
        val buffer = ranked.indexOf("com.mlcg.game/org.cocos2dx.javascript.AppActivity#824")
        val container = ranked.indexOf("84cd611 com.mlcg.game/org.cocos2dx.javascript.AppActivity#620")
        assertTrue(buffer >= 0)
        assertTrue(container == -1 || container > buffer)
    }

    @Test fun `layer list legacy format and View app`() {
        val legacy = """
            com.android.systemui.ImageWallpaper#0
            54dfae7 com.android.settings/com.android.settings.Settings#0
            com.android.settings/com.android.settings.Settings#1
            StatusBar#0
        """.trimIndent()
        val ranked = SurfaceFlingerParsers.rankLayers(SurfaceFlingerParsers.parseLayerList(legacy), "com.android.settings")
        assertEquals("com.android.settings/com.android.settings.Settings#1", ranked.first())
        assertEquals("'a'\\''b'", SurfaceFlingerParsers.shellQuote("a'b"))
    }

    @Test fun `focus parsing`() {
        val f = SurfaceFlingerParsers.parseFocus(
            "  mCurrentFocus=Window{9a1b2c u0 com.tencent.tmgp.sgame/com.tencent.tmgp.sgame.SGameActivity}\n" +
                "  mFocusedApp=ActivityRecord{1f2e u0 com.tencent.tmgp.sgame/.SGameActivity t42}",
        )
        assertEquals("com.tencent.tmgp.sgame", f?.pkg)
        val shade = SurfaceFlingerParsers.parseFocus(
            "mCurrentFocus=Window{abc u0 NotificationShade}\nmFocusedApp=ActivityRecord{1 u0 com.foo.bar/.Main t3}",
        )
        assertEquals("com.foo.bar", shade?.pkg)
        assertNull(SurfaceFlingerParsers.parseFocus("mCurrentFocus=null"))
    }

    // ------------------------------------------------------------------ 卡顿 / 百分位

    @Test fun `perfdog jank and big jank need 2x prev3 and absolute threshold`() {
        val d = JankDetector()
        val v60 = 16_666_667L
        repeat(3) { assertEquals(0, d.judge(v60, v60)) }
        val f = d.judge(100_000_000L, v60)           // 100ms：> 2×16.7 且 > 83.3
        assertTrue(f and JankDetector.JANK != 0)
        assertTrue(f and JankDetector.BIG == 0)
        d.reset(); repeat(3) { d.judge(v60, v60) }
        assertTrue(d.judge(130_000_000L, v60) and JankDetector.BIG != 0)
        // 慢而均匀（每帧 100ms，约 10fps）不是卡顿：不满足 2×前三帧
        d.reset(); repeat(5) { assertEquals(0, d.judge(100_000_000L, v60) and JankDetector.JANK) }
    }

    @Test fun `small jank is refresh normalized`() {
        val d = JankDetector()
        val v120 = 8_333_333L
        repeat(3) { d.judge(v120, v120) }
        val f = d.judge(25_000_000L, v120)            // 掉 2 帧：PerfDog 看不到，SmallJank 能看到
        assertTrue(f and JankDetector.SMALL != 0)
        assertEquals(0, f and JankDetector.JANK)
        assertEquals(2, FrameMath.droppedVsyncs(25_000_000L, v120))
        assertEquals(0, FrameMath.droppedVsyncs(8_400_000L, v120))
        assertEquals(0, FrameMath.droppedVsyncs(25_000_000L, 1_000_000_000L)) // LTPO 1Hz 周期不用于归一化
    }

    @Test fun `percentile and lows`() {
        val ft = FloatArray(1000) { 10f }.also { it[999] = 100f; it[998] = 50f; for (i in 989..997) it[i] = 20f }
        val sorted = ft.copyOf().also { it.sort() }
        assertEquals(10f, FrameMath.percentileSorted(sorted, 50f), 0f)
        assertEquals(20f, FrameMath.percentileSorted(sorted, 99f), 0f)   // rank 990
        assertEquals(50f, FrameMath.percentileSorted(sorted, 99.9f), 0f) // rank 999
        assertEquals(50f, FrameMath.lowFps(sorted, 1f), 0.01f)           // 1000/20
        assertEquals(20f, FrameMath.lowFps(sorted, 0.1f), 0.01f)         // 1000/50
        assertEquals(0f, FrameMath.percentile(FloatArray(0), 50f), 0f)
        assertEquals(1f, FrameMath.variance(floatArrayOf(1f, 3f, 1f, 3f)), 1e-6f)
    }

    // ------------------------------------------------------------------ 引擎

    private val A = 5_000_000_000L // 锚点（nanoTime）

    private fun frames(from: Long, count: Int, step: Long) = LongArray(count) { from + it * step }

    @Test fun `engine buckets per second, dedups overlapping polls, counts one jank`() {
        val v = 8_333_333L
        val e = FrameTimelineEngine(A, 1_000L)
        val all = frames(A + v, 239, v).toMutableList()
        // 在第 ~1.5s 处插入一次 100ms 卡顿：把后面的帧整体后移
        val stallAt = 180
        for (i in stallAt until all.size) all[i] = all[i] + 100_000_000L - v
        val arr = all.toLongArray()
        // 两次轮询有重叠（第二批包含第一批的最后若干帧）
        val n1 = e.ingest(arr.copyOfRange(0, 130), v, continuous = false)
        val n2 = e.ingest(arr.copyOfRange(100, arr.size), v, continuous = true)
        assertEquals(130, n1)
        assertEquals(arr.size - 130, n2)
        val secs = e.finish(A + 3 * FrameMath.SECOND_NS)
        assertEquals(3, secs.size)
        assertEquals(120, secs[0].frames)        // [A, A+1s) 内的 present：v..120v（120v = 0.99999996 s）
        assertEquals(120f, secs[0].fps, 0.5f)
        assertEquals(1, secs.sumOf { it.jank })
        assertEquals(0, secs.sumOf { it.bigJank })
        assertTrue(secs.sumOf { it.droppedFrames } >= 10)
        assertEquals(8.33f, secs[0].p50FrameMs, 0.05f)
        assertEquals(120f, secs[0].refreshHz, 0.2f)
        val sum = e.summary()
        assertEquals(arr.size, sum.frameCount)
        assertEquals(1, sum.jank)
        assertTrue(sum.maxFrameMs > 99f)
        assertTrue(sum.low01Fps < sum.low1Fps + 1e-3f)
    }

    @Test fun `discontinuous boundary and idle gaps never become jank`() {
        val v = 16_666_667L
        val e = FrameTimelineEngine(A, 0L)
        e.ingest(frames(A + v, 20, v), v, continuous = false)
        // 缓冲溢出：中间缺了 300ms，且确认不了连续 → 边界不算帧
        e.ingest(frames(A + 21 * v + 300_000_000L, 20, v), v, continuous = false)
        // 应用静止 2.5 s 后再出帧 → 空闲间隔，不算帧
        e.ingest(frames(A + 41 * v + 3_000_000_000L, 10, v), v, continuous = true)
        val secs = e.finish(A + 5 * FrameMath.SECOND_NS)
        assertEquals(0, secs.sumOf { it.jank })
        assertEquals(0, secs.sumOf { it.smallJank })
        assertTrue(secs.any { it.partial })
        assertTrue(secs.any { it.idle && it.fps == 0f })
        assertTrue(secs.all { it.maxFrameMs < 20f })
    }

    @Test fun `flush waits for settle and late frames are dropped not double counted`() {
        val v = 16_666_667L
        val e = FrameTimelineEngine(A, 0L)
        e.ingest(frames(A + v, 50, v), v, continuous = false)
        assertTrue(e.flush(A + 1_100_000_000L, settleNs = 900_000_000L).isEmpty()) // 还没落定
        val s = e.flush(A + 2_000_000_000L, settleNs = 900_000_000L)
        assertEquals(1, s.size)
        e.ingest(longArrayOf(A + 990_000_000L), v, continuous = true) // 落在已输出的第 0 秒 → 迟到丢弃
        assertEquals(1, e.lateDropped)
        e.ingest(longArrayOf(A + 51 * v), v, continuous = true)        // 已经比去重水位旧 → 去重跳过，不重复计
        assertEquals(1, e.lateDropped)
    }

    @Test fun `window ingest for approximate sources`() {
        val e = FrameTimelineEngine(A, 0L)
        e.source = FpsSource.SF_TIMESTATS
        e.ingestWindow(A + 1_000_000_000L, 59.8f, 60, 16_666_667L, FloatArray(60) { 16f }.also { it[0] = 120f }, jank = 1)
        val s = e.finish(A + 1_000_000_000L).first()
        assertTrue(s.approximate)
        assertEquals(59.8f, s.fps, 0.01f)
        assertEquals(FpsSource.SF_TIMESTATS, s.source)
        assertFalse(e.summary().perFrame)
    }

    // ------------------------------------------------------------------ 其他解析

    @Test fun `timestats layers and histogram`() {
        val text = """
            SurfaceFlinger TimeStats:
            Legacy stats are as follows:
            totalFrames = 999

            displayRefreshRate = 120 fps
            renderRate = 120 fps
            uid = 10234
            layerName = b806cd2 SurfaceView[com.tgc.sky.android/com.tgc.sky.GameActivity](BLAST)#30438
            packageName =
            totalFrames = 60
            droppedFrames = 0
            averageFPS = 59.701
            present2present histogram is as below:
            0ms=0 16ms=50 17ms=8 33ms=1 100ms=1
            acquire2present histogram is as below:
            0ms=60

            displayRefreshRate = 120 fps
            renderRate = 120 fps
            uid = 10234
            layerName = com.tgc.sky.android/com.tgc.sky.GameActivity#30400
            totalFrames = 20
            averageFPS = 19.8
            present2present histogram is as below:
            50ms=20
        """.trimIndent()
        val layers = SurfaceFlingerParsers.parseTimeStats(text)
        assertEquals(2, layers.size)
        assertEquals(120, layers[0].displayRefreshHz)
        assertEquals(mapOf(16 to 50, 17 to 8, 33 to 1, 100 to 1), layers[0].presentToPresent)
        val pick = SurfaceFlingerParsers.pickTimeStatsLayer(layers, "com.tgc.sky.android")
        assertTrue(pick!!.layerName.contains("SurfaceView"))
        assertEquals(60, FpsPipeline.expandHistogram(pick.presentToPresent).size)
    }

    @Test fun `gfxinfo framestats by column name`() {
        val text = """
            ---PROFILEDATA---
            Flags,FrameTimelineVsyncId,IntendedVsync,Vsync,FrameCompleted,DisplayPresentTime,
            0,11,1000,1000,9000000,0,
            0,12,17000000,17000000,25000000,0,
            1,13,34000000,34000000,42000000,0,
            0,12,17000000,17000000,25000000,0,
            ---PROFILEDATA---
        """.trimIndent()
        val f = SurfaceFlingerParsers.parseGfxinfoFramestats(text)
        assertEquals(listOf(9_000_000L, 25_000_000L), f.map { it.presentNs })
    }

    @Test fun `pipeline script sections split`() {
        val m = FpsPipeline.splitSections("junk\n@@OSP:FOCUS@@\na\nb\n@@OSP:LAT:0@@\n8333333\n1\t2\t3\n")
        assertEquals("a\nb\n", m["FOCUS"])
        assertTrue(m["LAT:0"]!!.startsWith("8333333"))
    }

    // ------------------------------------------------------------------ 编码

    @Test fun `frame blob roundtrip keeps microsecond precision and boundaries`() {
        val p = longArrayOf(123_456_789_000L, 123_465_122_000L, 123_473_455_000L, 124_000_000_000L)
        val b = booleanArrayOf(true, false, false, true)
        val (p2, b2) = FrameBlobCodec.decode(FrameBlobCodec.encode(p, b))
        assertArrayEquals(p, p2)
        assertArrayEquals(b, b2)
        val ft = FrameBlobCodec.frameTimesMs(p2, b2)
        assertEquals(2, ft.size)
        assertEquals(8.333f, ft[0], 0.001f)
        val big = LongArray(50_000) { 1_000_000_000L + it * 8_333_333L }
        val blob = FrameBlobCodec.encode(big, BooleanArray(big.size))
        assertTrue("压缩后 ${blob.size} 字节", blob.size < big.size / 4)
    }

    // ------------------------------------------------------------------ 报告 / 落库映射

    @Test fun `report uses per-frame summary when present`() {
        val recs = List(10) { FpsRecord(timeMs = it * 1000L, fps = 60f, totalFrames = 60, avgFrameMs = 16.6f, maxFrameMs = 40f) }
        val v1 = FpsReport.of(recs)
        assertEquals(600, v1.totalFrames) // v1 落库漏存 total_frames 时这里是 0
        val sum = FrameSessionSummary(frameCount = 600, low1Fps = 31f, low01Fps = 12f, p95FrameMs = 18f, jank = 3, source = FpsSource.SF_LATENCY, perFrame = true)
        val v2 = FpsReport.of(recs, sum)
        assertEquals(31f, v2.low1, 0f)
        assertEquals(18f, v2.p95FrameMs, 0f)
        assertEquals(0.5f, v2.jankRate, 1e-4f)
        assertTrue(v2.perFrame)
        assertEquals(14, v2.dimensions().size)
    }

    @Test fun `record mapper labels source and keeps fps_sys for drm only`() {
        val s = FpsSecond(wallMs = 42L, frames = 120, fps = 119.6f, jank = 1, vsyncNs = 8_333_333L, source = FpsSource.SF_LATENCY, pkg = "com.foo")
        val r = FpsRecordMapper.toRecord(s, FpsSysMetrics(cpuLoad = 12f, fpsApp = 3f))
        assertEquals("sf_latency", r.source)
        assertEquals(-1f, r.fpsSys, 0f)
        assertEquals(120, r.totalFrames)
        assertEquals(120f, r.refreshHz, 0.1f)
        val d = FpsRecordMapper.toRecord(s.copy(source = FpsSource.DRM, fps = 61f), FpsSysMetrics())
        assertEquals(61f, d.fpsSys, 0f)
        for (cores in listOf(4, 8)) {
            assertEquals(FpsRecord.csvHeader(cores).split(',').size, r.toCsvRow(cores).split(',').size)
        }
        assertTrue(FpsRecord.csvHeader(8).endsWith("ft_p99_ms"))
    }

    // ------------------------------------------------------------------ 迁移

    @Test fun `migration v1 to v2 keeps old sessions and matches fresh v2 schema`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            c.createStatement().use { st ->
                FpsSchema.CREATE_V1.forEach { st.execute(it) }
                st.execute("insert into session(id, package_name, time_begin, time_end, sample_count) values (1700000000000, 'com.game', 1700000000000, 1700000060000, 2)")
                st.execute("insert into history(time, session, fps, fps_sys, jank, big_jank) values (1700000001000, 1700000000000, 59.5, -1, 1, 0)")
                st.execute("insert into history(time, session, fps, fps_sys, jank, big_jank) values (1700000002000, 1700000000000, 60.0, -1, 0, 0)")
                FpsSchema.migrations(1, 2).forEach { st.execute(it) }
                st.executeQuery("select package_name, sample_count, schema, frame_count, refresh_hz from session").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("com.game", rs.getString(1))
                    assertEquals(2, rs.getInt(2))
                    assertEquals(1, rs.getInt(3))     // 老会话标 schema=1（没有逐帧数据）
                    assertEquals(0, rs.getInt(4))
                    assertEquals(-1f, rs.getFloat(5), 0f)
                }
                st.executeQuery("select count(*), sum(jank), sum(total_frames) from history").use { rs ->
                    rs.next()
                    assertEquals(2, rs.getInt(1)); assertEquals(1, rs.getInt(2)); assertEquals(0, rs.getInt(3))
                }
                st.execute("insert into frame_chunk(session, first_ns, frame_count, data) values (1700000000000, 1, 1, x'01')")
            }
            val migrated = columns(c)
            DriverManager.getConnection("jdbc:sqlite::memory:").use { fresh ->
                fresh.createStatement().use { st -> FpsSchema.CREATE_V2.forEach { st.execute(it) } }
                assertEquals(columns(fresh), migrated)
            }
        }
        assertTrue(FpsSchema.migrations(2, 2).isEmpty())
    }

    private fun columns(c: java.sql.Connection): Map<String, Set<String>> =
        listOf("session", "history", "frame_chunk").associateWith { t ->
            c.createStatement().use { st ->
                st.executeQuery("pragma table_info($t)").use { rs ->
                    val s = HashSet<String>(); while (rs.next()) s += rs.getString("name"); s
                }
            }
        }
}
