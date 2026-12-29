package com.osplus.tools.core.fps

import java.util.TreeMap
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 逐帧指标的口径（FPS v2）。全部纯函数 / 纯 Kotlin 状态机，可单测。
 *
 * ## 卡顿定义（三档，详见 docs/FPS-v2.md）
 *
 * - **Jank / BigJank**：PerfDog 标准口径，便于和 PerfDog / PerfKitty / GameBench 横向对比：
 *   `FrameTime > 2 × 前三帧平均` **且** `FrameTime > 83.33ms`（BigJank：`> 125ms`，即 2/3 个电影帧）。
 * - **SmallJank**（按刷新率归一化）：`FrameTime > 2 × 前三帧平均` **且** `FrameTime > 2 × vsync 周期`。
 *   120Hz 下 2 个 vsync ≈ 16.7ms，能抓到 PerfDog 口径看不到的「掉了一两帧」；包含 Jank。
 * - **Stutter**（卡顿率）= Σ Jank 帧耗时 / 总时长（PerfDog 定义）。
 *
 * ## 空闲间隔
 *
 * 两帧之间 > [IDLE_GAP_NS]（1 s）视为「应用静止」而不是一帧：不进帧耗时统计、不计卡顿，
 * 并重置「前三帧」窗口。否则普通应用停在静态页面 3 秒后点一下，会被记成一次 3000ms 的严重卡顿。
 */
object FrameMath {
    const val PERFDOG_JANK_NS = 83_333_333L      // 1000/24 × 2 ms
    const val PERFDOG_BIG_JANK_NS = 125_000_000L // 1000/24 × 3 ms
    const val IDLE_GAP_NS = 1_000_000_000L
    const val SECOND_NS = 1_000_000_000L

    /** vsync 周期的可信区间：4ms（250Hz）~ 50ms（20Hz）；LTPO 空闲 1Hz 时的周期不用于归一化 */
    fun usableVsync(vsyncNs: Long): Boolean = vsyncNs in 4_000_000L..50_000_000L

    /** 最近秩法百分位，p ∈ (0, 100]。输入无需排序（内部复制排序）。空输入返回 0 */
    fun percentile(values: FloatArray, p: Float): Float {
        RustCore.percentile(values, p)?.let { return it }
        if (values.isEmpty()) return 0f
        val s = values.copyOf().also { it.sort() }
        return percentileSorted(s, p)
    }

    fun percentileSorted(sorted: FloatArray, p: Float): Float {
        if (sorted.isEmpty()) return 0f
        // p 是 Float（99.9f.toDouble() = 99.90000153），直接 ceil 会多进一名；按十进制字面值取
        val rank = ceil(sorted.size * p.toString().toDouble() / 100.0 - 1e-9).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    /**
     * x% Low FPS = 1000 / (帧耗时第 (100−x) 百分位)。
     * 例：1% Low = 1000 / P99 帧耗时。与 MSI Afterburner / CapFrameX 的「percentile」口径一致。
     */
    fun lowFps(sortedFrameMs: FloatArray, lowPct: Float): Float {
        RustCore.lowFps(sortedFrameMs, lowPct)?.let { return it }
        val ft = percentileSorted(sortedFrameMs, 100f - lowPct)
        return if (ft > 0f) 1000f / ft else 0f
    }

    /** 这一帧比刷新率要求的多占了几个 vsync（=「被重复显示的旧帧」数） */
    fun droppedVsyncs(intervalNs: Long, vsyncNs: Long): Int {
        if (!usableVsync(vsyncNs) || intervalNs <= 0) return 0
        return ((intervalNs.toDouble() / vsyncNs).roundToInt() - 1).coerceAtLeast(0)
    }

    fun mean(v: FloatArray): Float {
        RustCore.mean(v)?.let { return it }
        return if (v.isEmpty()) 0f else (v.sumOf { it.toDouble() } / v.size).toFloat()
    }

    /** 总体方差（除以 N），与 2.x statsOf 的 VARIANCE 同口径 */
    fun variance(v: FloatArray): Float {
        RustCore.variance(v)?.let { return it }
        if (v.isEmpty()) return 0f
        val m = v.sumOf { it.toDouble() } / v.size
        return (v.sumOf { (it - m) * (it - m) } / v.size).toFloat()
    }
}

/** PerfDog「前三帧」卡顿判定的状态机 */
class JankDetector {
    private val prev = LongArray(3)
    private var n = 0

    fun reset() { n = 0 }

    /** @return 位标志：[SMALL] / [JANK] / [BIG] */
    fun judge(intervalNs: Long, vsyncNs: Long): Int {
        RustCore.judgeJank(prev[0], prev[1], prev[2], n, intervalNs, vsyncNs)?.let { r ->
            if (r.size >= 5) {
                prev[0] = r[1]; prev[1] = r[2]; prev[2] = r[3]
                n = r[4].toInt()
                return r[0].toInt()
            }
        }
        var flags = 0
        if (n >= 3) {
            val avg3 = (prev[0] + prev[1] + prev[2]) / 3.0
            if (intervalNs > 2.0 * avg3) {
                if (FrameMath.usableVsync(vsyncNs) && intervalNs > 2 * vsyncNs) flags = flags or SMALL
                if (intervalNs > FrameMath.PERFDOG_JANK_NS) flags = flags or JANK or SMALL
                if (intervalNs > FrameMath.PERFDOG_BIG_JANK_NS) flags = flags or BIG
            }
        }
        prev[0] = prev[1]; prev[1] = prev[2]; prev[2] = intervalNs
        if (n < 3) n++
        return flags
    }

    companion object {
        const val SMALL = 1
        const val JANK = 2
        const val BIG = 4
    }
}

/**
 * 一秒的帧率指标（FPS v2 的基本单位，也是落库 / CSV 的一行）。
 *
 * 帧归属：一帧按它的 **present 时间戳**归到所在的那一秒；它的帧耗时 = 与上一帧 present 的间隔。
 */
data class FpsSecond(
    /** 这一秒起点的墙钟时间（ms） */
    val wallMs: Long,
    /** 这一秒实际覆盖的时长（ns）；会话首尾可能不足 1s */
    val durationNs: Long = FrameMath.SECOND_NS,
    /** 这一秒内 present 的帧数 */
    val frames: Int = 0,
    val fps: Float = 0f,
    val avgFrameMs: Float = 0f,
    val p50FrameMs: Float = 0f,
    val p90FrameMs: Float = 0f,
    val p95FrameMs: Float = 0f,
    val p99FrameMs: Float = 0f,
    val maxFrameMs: Float = 0f,
    val smallJank: Int = 0,
    val jank: Int = 0,
    val bigJank: Int = 0,
    /** Σ Jank 帧耗时（ms），用于卡顿率 */
    val jankTimeMs: Float = 0f,
    /** 相对刷新率被重复显示的 vsync 数 */
    val droppedFrames: Int = 0,
    val vsyncNs: Long = 0L,
    val source: FpsSource = FpsSource.NONE,
    val pkg: String? = null,
    val layer: String? = null,
    /** 这一秒没有任何新帧（应用静止），fps=0 不代表卡死 */
    val idle: Boolean = false,
    /** 这一秒有一段无法确认连续的区间（缓冲溢出 / 换层 / 会话边界），帧耗时统计不含那一段 */
    val partial: Boolean = false,
    /** 来自直方图 / 窗口平均，卡顿与百分位是近似值 */
    val approximate: Boolean = false,
) {
    val refreshHz: Float get() = SurfaceFlingerParsers.refreshHz(vsyncNs)
    val stutterPct: Float get() = if (durationNs > 0) jankTimeMs * 1e6f / durationNs * 100f else 0f
}

/** 一次会话的逐帧汇总（落 session 表；打开历史会话时直接用，不必重算） */
data class FrameSessionSummary(
    val frameCount: Int = 0,
    val seconds: Int = 0,
    val avgFps: Float = 0f,
    val fpsStd: Float = 0f,
    val low1Fps: Float = 0f,
    val low01Fps: Float = 0f,
    val avgFrameMs: Float = 0f,
    val p50FrameMs: Float = 0f,
    val p90FrameMs: Float = 0f,
    val p95FrameMs: Float = 0f,
    val p99FrameMs: Float = 0f,
    val maxFrameMs: Float = 0f,
    val smallJank: Int = 0,
    val jank: Int = 0,
    val bigJank: Int = 0,
    val droppedFrames: Int = 0,
    val stutterPct: Float = 0f,
    val refreshHz: Float = -1f,
    val source: FpsSource = FpsSource.NONE,
    /** 帧耗时与卡顿是否来自真实逐帧序列（false = 直方图 / 窗口平均近似） */
    val perFrame: Boolean = false,
) {
    /** 卡顿率（次 / 帧，%）：与 2.x 报告的「卡顿率」同口径 */
    val jankRatePct: Float get() = if (frameCount > 0) jank * 100f / frameCount else 0f

    companion object {
        /**
         * @param frameMs 会话内全部「有效帧耗时」（已排除空闲间隔与不连续边界）
         * @param seconds 会话的逐秒记录
         */
        fun of(frameMs: FloatArray, seconds: List<FpsSecond>): FrameSessionSummary {
            if (seconds.isEmpty() && frameMs.isEmpty()) return FrameSessionSummary()
            val active = seconds.filter { !it.idle && it.fps > 0f && it.fps <= 200f }
            val fpsArr = FloatArray(active.size) { active[it].fps }
            val sorted = frameMs.copyOf().also { it.sort() }
            val totalNs = seconds.sumOf { it.durationNs }
            val jankMs = seconds.sumOf { it.jankTimeMs.toDouble() }.toFloat()
            val src = seconds.groupingBy { it.source }.eachCount().maxByOrNull { it.value }?.key ?: FpsSource.NONE
            val hz = seconds.map { it.refreshHz }.filter { it > 0f }
                .groupingBy { it.roundToInt() }.eachCount().maxByOrNull { it.value }?.key?.toFloat() ?: -1f
            return FrameSessionSummary(
                frameCount = seconds.sumOf { it.frames },
                seconds = seconds.size,
                avgFps = FrameMath.mean(fpsArr),
                fpsStd = sqrt(FrameMath.variance(fpsArr)),
                low1Fps = FrameMath.lowFps(sorted, 1f),
                low01Fps = FrameMath.lowFps(sorted, 0.1f),
                avgFrameMs = FrameMath.mean(sorted),
                p50FrameMs = FrameMath.percentileSorted(sorted, 50f),
                p90FrameMs = FrameMath.percentileSorted(sorted, 90f),
                p95FrameMs = FrameMath.percentileSorted(sorted, 95f),
                p99FrameMs = FrameMath.percentileSorted(sorted, 99f),
                maxFrameMs = sorted.lastOrNull() ?: 0f,
                smallJank = seconds.sumOf { it.smallJank },
                jank = seconds.sumOf { it.jank },
                bigJank = seconds.sumOf { it.bigJank },
                droppedFrames = seconds.sumOf { it.droppedFrames },
                stutterPct = if (totalNs > 0) jankMs * 1e6f / totalNs * 100f else 0f,
                refreshHz = hz,
                source = src,
                perFrame = seconds.isNotEmpty() && seconds.none { it.approximate } && src.perFrame,
            )
        }
    }
}

/** 可增长的 Float 列表（避免 1 小时 × 120fps 的装箱开销） */
class FloatList(initial: Int = 1024) {
    private var a = FloatArray(initial)
    var size = 0; private set
    fun add(v: Float) { if (size == a.size) a = a.copyOf(a.size * 2); a[size++] = v }
    fun toArray(): FloatArray = a.copyOf(size)
    fun clear() { size = 0 }
}

/**
 * 逐帧时间线引擎：去重 → 按秒分桶 → 帧耗时 / 卡顿 / 丢帧，并累计会话级数据。
 *
 * 时钟：SurfaceFlinger 的 present 时间戳是 `CLOCK_MONOTONIC`，与应用进程的
 * `System.nanoTime()` 同源，所以分桶直接用 nanoTime 做锚点。
 *
 * 线程：非线程安全，由采样器在同一个协程里调用。
 */
class FrameTimelineEngine(
    private val anchorNs: Long,
    private val anchorWallMs: Long,
) {
    private class Bucket {
        var frames = 0
        val ft = FloatList(160)
        var small = 0; var jank = 0; var big = 0
        var jankMs = 0f
        var dropped = 0
        var vsync = 0L
        var partial = false
        var approximate = false
        var source = FpsSource.NONE
        var pkg: String? = null
        var layer: String? = null
        var fpsOverride = -1f
    }

    private val buckets = TreeMap<Long, Bucket>()
    private var emittedUpTo = -1L
    private var lastPresentNs = -1L
    private val detector = JankDetector()

    /** 会话累计：有效帧耗时（ms）与逐秒结果 */
    private val sessionFrameMs = FloatList(4096)
    private val sessionSeconds = ArrayList<FpsSecond>()

    /** 原始帧时间线（供压缩落库）：present ns 与「与上一帧不连续」标志 */
    private val rawPresent = ArrayList<Long>(1024)
    private val rawBoundary = ArrayList<Boolean>(1024)

    var lateDropped = 0; private set
    var lastIngestedPresentNs: Long = -1L; private set

    // 当前上下文（由采样器在每轮 ingest 前设置）
    var source: FpsSource = FpsSource.NONE
    var pkg: String? = null
    var layer: String? = null

    private fun bucketIndex(ns: Long) = Math.floorDiv(ns - anchorNs, FrameMath.SECOND_NS)
    private fun bucket(idx: Long) = buckets.getOrPut(idx) { Bucket() }

    /** 标记「下一帧与上一帧之间无法确认连续」（换层、换包、缓冲溢出） */
    fun markDiscontinuity() {
        detector.reset()
        lastPresentNs = -1L
    }

    /**
     * 喂入一批 present 时间戳（升序）。只接收比上次更新的帧（跨轮去重）。
     *
     * @param continuous 这一批的第一帧与上一批最后一帧之间是否确认连续
     *   （本批里能看到上一轮最后一帧 = 连续）。不连续时边界那一段不当作一帧。
     * @return 新接收的帧数
     */
    fun ingest(presentNs: LongArray, vsyncNs: Long, continuous: Boolean): Int {
        var accepted = 0
        var first = true
        for (ts in presentNs) {
            if (ts <= lastIngestedPresentNs) continue
            val boundary = first && !continuous
            first = false
            lastIngestedPresentNs = ts
            if (ts < anchorNs) { lastPresentNs = ts; continue } // 会话开始前的帧只当参照
            val idx = bucketIndex(ts)
            if (idx <= emittedUpTo) { lateDropped++; lastPresentNs = ts; continue }
            val b = bucket(idx)
            b.frames++
            b.source = source; b.pkg = pkg; b.layer = layer
            if (FrameMath.usableVsync(vsyncNs)) b.vsync = vsyncNs else if (b.vsync == 0L) b.vsync = vsyncNs
            val prev = lastPresentNs
            if (boundary || prev <= 0L) {
                detector.reset()
                if (boundary) b.partial = true
            } else {
                val interval = ts - prev
                if (interval > FrameMath.IDLE_GAP_NS) {
                    detector.reset() // 应用静止：不是一帧
                } else {
                    val ms = interval / 1e6f
                    b.ft.add(ms)
                    sessionFrameMs.add(ms)
                    val f = detector.judge(interval, vsyncNs)
                    if (f and JankDetector.SMALL != 0) b.small++
                    if (f and JankDetector.JANK != 0) { b.jank++; b.jankMs += ms }
                    if (f and JankDetector.BIG != 0) b.big++
                    b.dropped += FrameMath.droppedVsyncs(interval, vsyncNs)
                }
            }
            rawPresent += ts
            rawBoundary += (boundary || prev <= 0L)
            lastPresentNs = ts
            accepted++
        }
        return accepted
    }

    /**
     * 喂入一个「非逐帧」窗口（TimeStats 直方图 / DRM / Choreographer 的窗口平均）。
     * 归到窗口结束时刻所在的那一秒。
     *
     * @param frameMs 可选的帧耗时样本（直方图展开），会进入会话百分位（标注为近似）
     */
    fun ingestWindow(endNs: Long, fps: Float, frames: Int, vsyncNs: Long, frameMs: FloatArray?, jank: Int = 0, bigJank: Int = 0) {
        val idx = bucketIndex(endNs - 1)
        if (idx <= emittedUpTo || endNs <= anchorNs) return
        val b = bucket(idx)
        b.frames += frames
        b.fpsOverride = fps
        b.approximate = true
        b.source = source; b.pkg = pkg; b.layer = layer
        b.vsync = vsyncNs
        b.jank += jank; b.big += bigJank; b.small += jank
        frameMs?.forEach { b.ft.add(it); sessionFrameMs.add(it) }
        if (jank > 0 && frameMs != null) {
            b.jankMs += frameMs.filter { it * 1e6f > FrameMath.PERFDOG_JANK_NS }.sum()
        }
    }

    /**
     * 输出已经「落定」的秒：结束时刻早于 `nowNs - settleNs` 的桶（中间没有帧的秒补成 idle）。
     * settle 要大于轮询间隔：present 之后要等下一轮轮询才看得到这一帧。
     */
    fun flush(nowNs: Long, settleNs: Long): List<FpsSecond> {
        val lastClosed = bucketIndex(nowNs - settleNs) - 1
        return emitThrough(lastClosed, nowNs, final = false)
    }

    /** 会话结束：把剩余的桶（含最后一个不足 1s 的桶）全部输出 */
    fun finish(nowNs: Long): List<FpsSecond> = emitThrough(bucketIndex(nowNs - 1), nowNs, final = true) // [start, now) 的最后一刻是 now-1

    private fun emitThrough(lastIdx: Long, nowNs: Long, final: Boolean): List<FpsSecond> {
        if (lastIdx <= emittedUpTo) return emptyList()
        val out = ArrayList<FpsSecond>()
        var idx = emittedUpTo + 1
        if (idx < 0) idx = 0
        while (idx <= lastIdx) {
            val b = buckets.remove(idx)
            val startNs = anchorNs + idx * FrameMath.SECOND_NS
            val dur = if (final && idx == lastIdx) (nowNs - startNs).coerceIn(1L, FrameMath.SECOND_NS) else FrameMath.SECOND_NS
            out += toSecond(b, startNs, dur)
            idx++
        }
        emittedUpTo = lastIdx
        sessionSeconds += out
        return out
    }

    private fun toSecond(b: Bucket?, startNs: Long, durNs: Long): FpsSecond {
        val wall = anchorWallMs + (startNs - anchorNs) / 1_000_000L
        if (b == null || (b.frames == 0 && b.fpsOverride < 0f)) {
            return FpsSecond(wallMs = wall, durationNs = durNs, source = source, pkg = pkg, layer = layer, idle = true)
        }
        val ft = b.ft.toArray().also { it.sort() }
        val fps = if (b.fpsOverride >= 0f) b.fpsOverride else b.frames * 1e9f / durNs
        return FpsSecond(
            wallMs = wall,
            durationNs = durNs,
            frames = b.frames,
            fps = fps,
            avgFrameMs = FrameMath.mean(ft),
            p50FrameMs = FrameMath.percentileSorted(ft, 50f),
            p90FrameMs = FrameMath.percentileSorted(ft, 90f),
            p95FrameMs = FrameMath.percentileSorted(ft, 95f),
            p99FrameMs = FrameMath.percentileSorted(ft, 99f),
            maxFrameMs = ft.lastOrNull() ?: 0f,
            smallJank = b.small,
            jank = b.jank,
            bigJank = b.big,
            jankTimeMs = b.jankMs,
            droppedFrames = b.dropped,
            vsyncNs = b.vsync,
            source = b.source,
            pkg = b.pkg,
            layer = b.layer,
            idle = b.frames == 0 && fps <= 0f,
            partial = b.partial,
            approximate = b.approximate,
        )
    }

    fun summary(): FrameSessionSummary = FrameSessionSummary.of(sessionFrameMs.toArray(), sessionSeconds)

    fun seconds(): List<FpsSecond> = sessionSeconds

    /** 取走目前积累的原始帧（present ns, 是否边界），用于分块压缩落库 */
    fun drainRawFrames(): Pair<LongArray, BooleanArray> {
        val p = rawPresent.toLongArray()
        val b = rawBoundary.toBooleanArray()
        rawPresent.clear(); rawBoundary.clear()
        return p to b
    }

    val pendingRawFrames: Int get() = rawPresent.size
}
