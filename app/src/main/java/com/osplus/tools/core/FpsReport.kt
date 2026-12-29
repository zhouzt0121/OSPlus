package com.osplus.tools.core

import com.osplus.tools.core.fps.FpsSource
import com.osplus.tools.core.fps.FrameMath
import com.osplus.tools.core.fps.RustCore
import com.osplus.tools.core.fps.FrameSessionSummary
import com.osplus.tools.model.FpsRecord
import kotlin.math.sqrt

/**
 * 帧率 14 维报告（3.0.0）。
 *
 * 输入是一次录制会话的逐秒记录 [FpsRecord]（与 2.x 的录制链路同源：系统级帧率优先，
 * 读不到才退回本应用 Choreographer），**每一维都由记录直接算出，不做估算**。
 *
 * | # | 维度 | 口径 |
 * |---|---|---|
 * | 1 | 平均帧率 | 有效秒的帧率均值 |
 * | 2 | 最低帧率 | 有效秒的最小值 |
 * | 3 | 最高帧率 | 有效秒的最大值 |
 * | 4 | 1% Low | 帧率从低到高第 1 百分位 |
 * | 5 | 5% Low | 第 5 百分位（与 2.x 卡片的 5% Low 同口径） |
 * | 6 | 帧率标准差 | 总体标准差，越小越稳 |
 * | 7 | 卡顿次数 | 各秒 jank 之和（帧耗时超过 2 倍帧预算） |
 * | 8 | 严重卡顿 | 各秒 bigJank 之和（超过 3 倍帧预算） |
 * | 9 | 卡顿率 | 卡顿次数 / 总帧数 |
 * | 10 | 平均帧耗时 | 各秒 avgFrameMs 按帧数加权 |
 * | 11 | P95 帧耗时 | 各秒最长帧耗时的第 95 百分位 |
 * | 12 | 稳定度评分 | 100 − 抖动扣分 − 卡顿扣分（0~100） |
 * | 13 | 平均 CPU / GPU 负载 | 同期系统指标均值 |
 * | 14 | 平均温度 / 功耗 | 同期电池温度与整机功耗均值 |
 *
 * 「有效秒」= 帧率在 (0, 200] 内的记录：沿用 2.7.0 的物理合理性闸门，
 * 垃圾值（119.9 / 7.1 / 1.5 这类 SurfaceFlinger 兜底读数）不进统计。
 *
 * ## FPS v2 的变化
 *
 * 传入会话的逐帧汇总 [FrameSessionSummary] 时，**1% Low / P95 帧耗时 / 卡顿 / 卡顿率 / 平均帧耗时**
 * 改由逐帧数据计算（v1 只能拿「每秒平均帧率」排序算 1% Low、拿「每秒最长帧」算 P95，
 * 两者都会把一秒内的波动抹平）。另附 0.1% Low、P50/P90/P99、细微卡顿、丢帧、卡顿率（时长占比）、
 * 刷新率与数据源，见 [extendedDimensions]。
 */
data class FpsReport(
    val validSeconds: Int = 0,
    val avgFps: Float = 0f,
    val minFps: Float = 0f,
    val maxFps: Float = 0f,
    val low1: Float = 0f,
    val low5: Float = 0f,
    val stdFps: Float = 0f,
    val jank: Int = 0,
    val bigJank: Int = 0,
    val totalFrames: Int = 0,
    val jankRate: Float = 0f,
    val avgFrameMs: Float = 0f,
    val p95FrameMs: Float = 0f,
    val stability: Float = 0f,
    val avgCpu: Float = -1f,
    val avgGpu: Float = -1f,
    val avgTempC: Float = -1f,
    val avgPowerMw: Float = -1f,
    // ---- FPS v2 ----
    val low01: Float = 0f,
    val p50FrameMs: Float = 0f,
    val p90FrameMs: Float = 0f,
    val p99FrameMs: Float = 0f,
    val maxFrameMs: Float = 0f,
    val smallJank: Int = 0,
    val droppedFrames: Int = 0,
    /** 卡顿率（时长占比，PerfDog Stutter），区别于 [jankRate]（次/帧） */
    val stutterPct: Float = 0f,
    val refreshHz: Float = -1f,
    val source: FpsSource = FpsSource.NONE,
    /** true = 帧耗时 / 卡顿来自真实逐帧序列；false = 由逐秒记录近似 */
    val perFrame: Boolean = false,
) {
    /** FPS v2 附加维度（新界面用；与 [dimensions] 不重复） */
    fun extendedDimensions(): List<Pair<String, String>> = listOf(
        "数据源" to source.label + if (perFrame) "（逐帧）" else "（近似）",
        "刷新率" to if (refreshHz > 0) "%.0f Hz".format(refreshHz) else "—",
        "0.1% Low" to "%.1f FPS".format(low01),
        "帧耗时 P50 / P90 / P99" to "%.1f / %.1f / %.1f ms".format(p50FrameMs, p90FrameMs, p99FrameMs),
        "最长帧" to "%.1f ms".format(maxFrameMs),
        "细微卡顿（>2 vsync）" to "$smallJank 次",
        "丢帧（相对刷新率）" to "$droppedFrames 帧",
        "Stutter（卡顿时长占比）" to "%.2f%%".format(stutterPct),
    )

    /** 供界面与导出使用的 (名称, 数值文本) 列表，固定 14 项。 */
    fun dimensions(): List<Pair<String, String>> = listOf(
        "平均帧率" to "%.1f FPS".format(avgFps),
        "最低 / 最高" to "%.1f / %.1f".format(minFps, maxFps),
        "1% Low" to "%.1f FPS".format(low1),
        "5% Low" to "%.1f FPS".format(low5),
        "帧率标准差" to "%.2f".format(stdFps),
        "卡顿次数" to "$jank 次",
        "严重卡顿" to "$bigJank 次",
        "卡顿率" to "%.2f%%".format(jankRate),
        "平均帧耗时" to "%.2f ms".format(avgFrameMs),
        "P95 帧耗时" to "%.2f ms".format(p95FrameMs),
        "稳定度评分" to "%.0f 分".format(stability),
        "平均 CPU / GPU" to "${fmtPct(avgCpu)} / ${fmtPct(avgGpu)}",
        "平均温度" to if (avgTempC >= 0) "%.1f ℃".format(avgTempC) else "—",
        "平均功耗" to if (avgPowerMw >= 0) "%.0f mW".format(avgPowerMw) else "—",
    )

    /** 纯文本报告：14 维 + FPS v2 附加维度（[extendedDimensions]），供「复制报告文本」 */
    fun toText(title: String): String = buildString {
        append("OSPlus 帧率 14 维报告 · ").append(title).append('\n')
        append("有效采样 ").append(validSeconds).append(" 秒 · 总帧数 ").append(totalFrames).append('\n')
        append("--------------------------------\n")
        dimensions().forEachIndexed { i, (k, v) -> append(i + 1).append(". ").append(k).append("：").append(v).append('\n') }
        // FPS v2 附加维度：数据源 / 刷新率 / 0.1% Low / 帧耗时分位 / 细微卡顿 / 丢帧 / Stutter
        append("-------- FPS v2 维度 --------\n")
        extendedDimensions().forEach { (k, v) -> append(k).append("：").append(v).append('\n') }
    }

    companion object {
        private fun fmtPct(v: Float) = if (v >= 0) "%.0f%%".format(v) else "—"

        /** 第 p 百分位（最近秩法，p ∈ (0, 100]）。输入无需预先排序。走 FrameMath/Rust。 */
        fun percentile(values: List<Float>, p: Float): Float {
            if (values.isEmpty()) return 0f
            return FrameMath.percentile(values.toFloatArray(), p)
        }

        fun stabilityOf(stdFps: Float, jankRatePct: Float): Float =
            RustCore.stabilityScore(stdFps, jankRatePct)
                ?: (100f - (stdFps * 1.5f).coerceAtMost(60f) - (jankRatePct * 2f).coerceAtMost(40f))
                    .coerceIn(0f, 100f)

        fun of(records: List<FpsRecord>, summary: FrameSessionSummary? = null): FpsReport {
            val base = ofRecords(records)
            if (summary == null || summary.frameCount <= 0) return base
            // 逐帧汇总覆盖「秒级近似」的那几维
            val stability = stabilityOf(base.stdFps, summary.jankRatePct)
            return base.copy(
                low1 = summary.low1Fps,
                low01 = summary.low01Fps,
                jank = summary.jank,
                bigJank = summary.bigJank,
                totalFrames = summary.frameCount,
                jankRate = summary.jankRatePct,
                avgFrameMs = summary.avgFrameMs,
                p95FrameMs = summary.p95FrameMs,
                p50FrameMs = summary.p50FrameMs,
                p90FrameMs = summary.p90FrameMs,
                p99FrameMs = summary.p99FrameMs,
                maxFrameMs = summary.maxFrameMs,
                smallJank = summary.smallJank,
                droppedFrames = summary.droppedFrames,
                stutterPct = summary.stutterPct,
                refreshHz = summary.refreshHz,
                source = summary.source,
                perFrame = summary.perFrame,
                stability = stability,
            )
        }

        /** 只有逐秒记录时的计算（v1 口径；v2 记录带 total_frames / P95 后更准确） */
        fun ofRecords(records: List<FpsRecord>): FpsReport {
            val valid = records.filter { it.fps > 0f && it.fps <= 200f }
            if (valid.isEmpty()) return FpsReport()
            val fps = valid.map { it.fps }
            val avg = fps.average().toFloat()
            val variance = fps.fold(0.0) { acc, v -> acc + (v - avg) * (v - avg) } / fps.size
            val std = sqrt(variance).toFloat()
            val jank = valid.sumOf { it.jank }
            val bigJank = valid.sumOf { it.bigJank }
            val frames = valid.sumOf { it.totalFrames }
            val jankRate = if (frames > 0) jank * 100f / frames else 0f
            val weighted = valid.filter { it.totalFrames > 0 && it.avgFrameMs > 0f }
            val avgFrameMs = if (weighted.isNotEmpty()) {
                (weighted.sumOf { it.avgFrameMs.toDouble() * it.totalFrames } /
                    weighted.sumOf { it.totalFrames }).toFloat()
            } else if (avg > 0f) 1000f / avg else 0f
            // v2 记录带逐秒 P95 时用它，否则退回 v1 的「每秒最长帧」
            val p95PerSec = valid.map { it.p95FrameMs }.filter { it > 0f }
            val maxFrames = if (p95PerSec.isNotEmpty()) p95PerSec else valid.map { it.maxFrameMs }.filter { it > 0f }
            // 稳定度：标准差每 1 FPS 扣 1.5 分（上限 60），卡顿率每 1% 扣 2 分（上限 40）
            val stability = stabilityOf(std, jankRate)
            val cpu = valid.map { it.cpuLoad }.filter { it > 0f }
            val gpu = valid.map { it.gpuLoad }.filter { it >= 0 }
            val temp = valid.mapNotNull { it.batteryTempC }.filter { it > 0f }
            val power = valid.map { it.powerMw }.filter { it > 0f }
            return FpsReport(
                validSeconds = valid.size,
                avgFps = avg,
                minFps = fps.min(),
                maxFps = fps.max(),
                low1 = percentile(fps, 1f),
                low5 = percentile(fps, 5f),
                stdFps = std,
                jank = jank,
                bigJank = bigJank,
                totalFrames = frames,
                jankRate = jankRate,
                avgFrameMs = avgFrameMs,
                p95FrameMs = if (maxFrames.isNotEmpty()) percentile(maxFrames, 95f) else 0f,
                stability = stability,
                avgCpu = if (cpu.isNotEmpty()) cpu.average().toFloat() else -1f,
                avgGpu = if (gpu.isNotEmpty()) gpu.average().toFloat() else -1f,
                avgTempC = if (temp.isNotEmpty()) temp.average().toFloat() else -1f,
                avgPowerMw = if (power.isNotEmpty()) power.average().toFloat() else -1f,
                maxFrameMs = valid.maxOfOrNull { it.maxFrameMs } ?: 0f,
                smallJank = valid.sumOf { it.smallJank },
                droppedFrames = valid.sumOf { it.droppedFrames },
                stutterPct = if (valid.isNotEmpty()) valid.map { it.stutterPct }.average().toFloat() else 0f,
                refreshHz = valid.map { it.refreshHz }.filter { it > 0f }.let { if (it.isEmpty()) -1f else it.average().toFloat() },
                source = valid.mapNotNull { FpsSource.fromCode(it.source) }.groupingBy { it }.eachCount()
                    .maxByOrNull { it.value }?.key ?: FpsSource.NONE,
            )
        }
    }
}
