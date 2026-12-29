package com.osplus.tools.core.fps

import com.osplus.tools.model.FpsRecord

/** 录制落库时附在每一秒上的同期系统指标快照（由 ViewModel 每秒更新） */
data class FpsSysMetrics(
    val cpuLoad: Float = 0f,
    val coreLoads: List<Float> = emptyList(),
    val coreFreqsKhz: List<Long> = emptyList(),
    val gpuMhz: Long = -1L,
    val gpuLoad: Int = -1,
    val memUsedPercent: Float = 0f,
    val powerMw: Float = 0f,
    val batteryTempC: Float? = null,
    /** 本应用 Choreographer 帧率（对照用） */
    val fpsApp: Float = 0f,
)

/** [FpsSecond] + [FpsSysMetrics] → 一行 history（纯函数） */
object FpsRecordMapper {
    fun toRecord(s: FpsSecond, m: FpsSysMetrics): FpsRecord = FpsRecord(
        timeMs = s.wallMs,
        fps = s.fps,
        fpsApp = m.fpsApp,
        // fps_sys 只放「整屏」读数：仅当本秒来源就是 DRM 时才有值，避免与逐帧值混淆
        fpsSys = if (s.source == FpsSource.DRM) s.fps else -1f,
        jank = s.jank,
        bigJank = s.bigJank,
        avgFrameMs = s.avgFrameMs,
        maxFrameMs = s.maxFrameMs,
        totalFrames = s.frames,
        cpuLoad = m.cpuLoad,
        coreLoads = m.coreLoads,
        coreFreqsKhz = m.coreFreqsKhz,
        gpuMhz = m.gpuMhz,
        gpuLoad = m.gpuLoad,
        memUsedPercent = m.memUsedPercent,
        powerMw = m.powerMw,
        batteryTempC = m.batteryTempC,
        source = s.source.code,
        pkg = s.pkg,
        refreshHz = s.refreshHz,
        smallJank = s.smallJank,
        droppedFrames = s.droppedFrames,
        stutterPct = s.stutterPct,
        p50FrameMs = s.p50FrameMs,
        p90FrameMs = s.p90FrameMs,
        p95FrameMs = s.p95FrameMs,
        p99FrameMs = s.p99FrameMs,
    )
}
