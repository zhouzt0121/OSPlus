package com.osplus.tools.model

/** CPU 单个核心的运行状态 */
data class CpuCoreInfo(
    val index: Int,
    val online: Boolean = true,
    val curKhz: Long = 0L,
    val minKhz: Long = 0L,
    val maxKhz: Long = 0L,
    val governor: String = "",
)

/** CPU 簇（大小核架构） */
data class CpuCluster(
    val name: String,
    val cores: List<Int>,
    val curKhz: Long = 0L,
    val minKhz: Long = 0L,
    val maxKhz: Long = 0L,
)

/** CPU 整体信息 */
data class CpuInfo(
    val soc: String = "",
    val abi: String = "",
    val coreCount: Int = 0,
    val clusters: List<CpuCluster> = emptyList(),
    val cores: List<CpuCoreInfo> = emptyList(),
    /** 近 1 秒 CPU 总占用百分比 */
    val loadPercent: Float = 0f,
    /** CPU 温度（摄氏度），不可读时为 null */
    val tempC: Float? = null,
    val uptimeSec: Long = 0L,
    val governors: List<String> = emptyList(),
)

/** GPU 信息 */
data class GpuInfo(
    val name: String = "",
    val curMhz: Long = -1L,
    val minMhz: Long = -1L,
    val maxMhz: Long = -1L,
    val loadPercent: Int = -1,
    val governor: String = "",
    val availableFreqs: List<Long> = emptyList(),
)

/** 内存 / SWAP / ZRAM 信息（单位均为 KB） */
data class MemInfo(
    val totalKb: Long = 0L,
    val availKb: Long = 0L,
    val freeKb: Long = 0L,
    val usedKb: Long = 0L,
    val cachedKb: Long = 0L,
    val buffersKb: Long = 0L,
    val swapTotalKb: Long = 0L,
    val swapUsedKb: Long = 0L,
    val zramTotalKb: Long = 0L,
    val zramUsedKb: Long = 0L,
    val zramOrigKb: Long = 0L,
    val zramDevices: List<String> = emptyList(),
)

/** 电池 / 充电信息 */
data class BatteryInfo(
    val levelPercent: Int = -1,
    val status: String = "",
    val health: String = "",
    val tempC: Float? = null,
    val voltageMv: Int = -1,
    val currentNowUa: Int = 0,
    val currentAvgUa: Int = 0,
    val chargeCounterUah: Long = -1L,
    val capacityPercent: Int = -1,
    val technology: String = "",
    val plugged: String = "",
    val chargingEnabled: Boolean? = null,
    val chargeFullDesignUah: Long = -1L,
    val chargeFullUah: Long = -1L,
    /** 设计能量（µWh）；部分机型只暴露能量节点而不暴露容量节点 */
    val energyFullDesignUwh: Long = -1L,
    val cycleCount: Int = -1,
)

/** 进程条目 */
data class ProcessEntry(
    val pid: Int,
    val name: String,
    val user: String = "",
    val cpuPercent: Float = 0f,
    val rssKb: Long = 0L,
    val state: String = "",
    val packageName: String? = null,
)

/**
 * 线程条目（线程监视器的数据源）。
 *
 * 与 [ProcessEntry] 是同一套字段的两级粒度：一个进程下挂着几十个线程，
 * 因此这里多出 [tid]（线程号）与 [threadName]（线程名），
 * [pid] 用来指明它属于谁。
 *
 * **[threadName] 来自 `/proc/<pid>/task/<tid>/comm`**，是内核记的线程名
 * （`RenderEngine` / `HeapTaskDaemon` / `zygisk_lsposed` …），
 * 一个线程一个、互不重复。
 *
 * **不要试图从 `top` 的 ARGS 列取线程名**：真机上同一进程的所有线程
 * 在 `top -H` 里长得完全一样（surfaceflinger 的线程就全叫 `surfaceflinger`），
 * 只有 TID 能区分。曾经的实现按「斜杠后是线程名」解析，真机上从不出现斜杠，
 * 结果显示出 `data/adb/module` 这类被截断的路径片段。
 *
 * [processName] 不单独采集（`top` 侧无法区分参数与进程名，容易切错），
 * 需要显示时由调用方用 [threadName] 足够表达——线程名本身就是最有信息量的字段。
 */
data class ThreadEntry(
    val tid: Int,
    val pid: Int,
    val threadName: String,
    val processName: String = "",
    val user: String = "",
    val cpuPercent: Float = 0f,
    val rssKb: Long = 0L,
    val state: String = "",
    val packageName: String? = null,
)

/** 帧率采样快照 */
data class FpsSample(
    val fps: Float = 0f,
    val jankCount: Int = 0,
    val bigJankCount: Int = 0,
    val avgFrameMs: Float = 0f,
    val maxFrameMs: Float = 0f,
    val totalFrames: Int = 0,
)

/**
 * 一条帧率记录，同时携带同期系统指标，便于事后分析卡顿成因。
 *
 * 仅在用户开启「帧率记录」时写入，采样间隔与实时采样一致（1 秒）。
 */
data class FpsRecord(
    val timeMs: Long = 0L,
    /** 帧率（**有效值**：系统级优先，读不到才退回 [fpsApp]） */
    val fps: Float = 0f,
    /** 本应用自身的帧率（Choreographer）。保留用于对照排查，见 [MetricSample.fpsApp] */
    val fpsApp: Float = 0f,
    /**
     * 同期读取的**系统级**帧率（整机显示控制器实测）。
     *
     * 与 [fps] 的本质区别：[fps] 来自本应用自己的 Choreographer，
     * 只反映本应用的渲染节奏；本字段反映**屏幕上真实发生的帧率**，
     * 切到别的应用后依然有效。读取不到时保持 -1。
     */
    val fpsSys: Float = -1f,
    val jank: Int = 0,
    val bigJank: Int = 0,
    val avgFrameMs: Float = 0f,
    val maxFrameMs: Float = 0f,
    val totalFrames: Int = 0,
    /** 同期系统指标 */
    val cpuLoad: Float = 0f,
    val coreLoads: List<Float> = emptyList(),
    val coreFreqsKhz: List<Long> = emptyList(),
    val gpuMhz: Long = -1L,
    val gpuLoad: Int = -1,
    val memUsedPercent: Float = 0f,
    val powerMw: Float = 0f,
    val batteryTempC: Float? = null,
    // ---- FPS v2（全部有默认值，老代码 / 老数据不受影响）----
    /** 产生本条帧率的数据源代号（[com.osplus.tools.core.fps.FpsSource.code]）；老数据为 null */
    val source: String? = null,
    /** 这一秒的前台包（录制中可能切换应用） */
    val pkg: String? = null,
    /** 这一秒的显示刷新率（Hz），-1 未知 */
    val refreshHz: Float = -1f,
    /** 按刷新率归一化的细微卡顿（> 2×前三帧均值 且 > 2 vsync），包含 [jank] */
    val smallJank: Int = 0,
    /** 相对刷新率被重复显示的 vsync 数 */
    val droppedFrames: Int = 0,
    /** 卡顿率 %：Σ Jank 帧耗时 / 时长 */
    val stutterPct: Float = 0f,
    val p50FrameMs: Float = 0f,
    val p90FrameMs: Float = 0f,
    val p95FrameMs: Float = 0f,
    val p99FrameMs: Float = 0f,
) {
    /** 导出为 CSV 的一行（不含表头） */
    fun toCsvRow(coreCount: Int): String {
        val sb = StringBuilder()
        sb.append(timeMs).append(',')
        sb.append("%.1f".format(fps)).append(',')
        sb.append(if (fpsSys > 0f) "%.1f".format(fpsSys) else "").append(',')
        sb.append(jank).append(',')
        sb.append(bigJank).append(',')
        sb.append("%.2f".format(avgFrameMs)).append(',')
        sb.append("%.2f".format(maxFrameMs)).append(',')
        sb.append(totalFrames).append(',')
        sb.append("%.1f".format(cpuLoad)).append(',')
        repeat(coreCount) { i ->
            sb.append(coreLoads.getOrElse(i) { 0f }.let { "%.0f".format(it) }).append(',')
        }
        repeat(coreCount) { i ->
            sb.append(coreFreqsKhz.getOrElse(i) { -1L }).append(',')
        }
        sb.append(gpuMhz).append(',')
        sb.append(gpuLoad).append(',')
        sb.append("%.1f".format(memUsedPercent)).append(',')
        sb.append("%.0f".format(powerMw)).append(',')
        sb.append(batteryTempC?.let { "%.1f".format(it) } ?: "").append(',')
        // FPS v2 追加列（只追加在末尾，老的列位置不变，便于已有表格模板继续用）
        sb.append(source.orEmpty()).append(',')
        sb.append(pkg.orEmpty()).append(',')
        sb.append(if (refreshHz > 0f) "%.1f".format(refreshHz) else "").append(',')
        sb.append(smallJank).append(',')
        sb.append(droppedFrames).append(',')
        sb.append("%.2f".format(stutterPct)).append(',')
        sb.append("%.2f".format(p50FrameMs)).append(',')
        sb.append("%.2f".format(p90FrameMs)).append(',')
        sb.append("%.2f".format(p95FrameMs)).append(',')
        sb.append("%.2f".format(p99FrameMs))
        return sb.toString()
    }

    companion object {
        /** CSV 表头，列顺序必须与 [toCsvRow] 一致 */
        fun csvHeader(coreCount: Int): String {
            val sb = StringBuilder()
            sb.append("timestamp_ms,fps,fps_sys,jank,big_jank,avg_frame_ms,max_frame_ms,total_frames,cpu_load,")
            repeat(coreCount) { sb.append("core${it}_load,") }
            repeat(coreCount) { sb.append("core${it}_freq_khz,") }
            sb.append("gpu_mhz,gpu_load,mem_percent,power_mw,battery_temp_c,")
            sb.append("source,pkg,refresh_hz,small_jank,dropped_frames,stutter_pct,ft_p50_ms,ft_p90_ms,ft_p95_ms,ft_p99_ms")
            return sb.toString()
        }
    }
}

/**
 * 单次实时采样点。
 *
 * 采样器按固定间隔产出本对象，UI 侧保留最近 5 秒窗口用于绘制柱状图。
 */
data class MetricSample(    /** 采样时刻（System.currentTimeMillis） */
    val timeMs: Long = 0L,
    /** CPU 总占用 0~100 */
    val cpuLoad: Float = 0f,
    /** 每个核心的占用 0~100，下标与核心编号一致 */
    val coreLoads: List<Float> = emptyList(),
    /** 每个核心的当前频率 kHz */
    val coreFreqs: List<Long> = emptyList(),
    /** 内存占用百分比 0~100 */
    val memUsedPercent: Float = 0f,
    /** GPU 频率 MHz，-1 表示不可读 */
    val gpuMhz: Long = -1L,
    /** GPU 负载百分比，-1 表示不可读 */
    val gpuLoad: Int = -1,
    /** 整机功耗 mW，正值，不可读时为 0 */
    val powerMw: Float = 0f,
    /** 实时帧率（**有效值**：系统级优先，见 [fpsApp] 的说明） */
    val fps: Float = 0f,
    /**
     * 本应用自身的帧率（Choreographer 回调节奏）。
     *
     * 与 [fps] 的分工：**[fps] 是「屏幕上真实发生的事」，本字段是「本应用自己做得多好」**。
     * [fps] 在有系统级数据（显示控制器实测）时取系统级值，读不到才退回本字段。
     * 两者都保留，是为了排查时能对照——比如系统帧率正常而本应用帧率偏低，
     * 问题就在本应用的渲染，而不是设备整体。
     */
    val fpsApp: Float = 0f,
    /** 电池温度摄氏度 */
    val batteryTempC: Float? = null,
) {
}

// ---------------- 耗电录制 ----------------

/**
 * 一次耗电录制中的单条采样（1 秒 1 条）。
 *
 * 只保留**绘制曲线与事后计算所需**的字段，不存原始 sysfs 文本：
 * 7200 条的样本量下，多存一个字符串就会让常驻内存明显上升。
 */
data class PowerSample(
    /** 采样时刻（System.currentTimeMillis） */
    val timeMs: Long = 0L,
    /** 相对录制开始的偏移，曲线的时间轴用它 */
    val elapsedMs: Long = 0L,
    /** 电量百分比 0~100 */
    val levelPercent: Int = -1,
    /** 端电压 mV */
    val voltageMv: Int = -1,
    /** 温度 ℃；不可读为 null */
    val tempC: Float? = null,
    /** 瞬时功耗 mW；<= 0 表示不可读 */
    val powerMw: Float = 0f,
    /** 采样这一刻是否在充电 */
    val charging: Boolean = false,
)

/** 平均功耗的计算来源——决定界面上要不要打「估算」标记 */
enum class PowerSource {
    /** 由电流（电压 × 电流）求得，精度最高 */
    Current,

    /** 由电量差与额定能量反推；只在电流不可读时使用，短录制误差大 */
    LevelDelta,

    /** 数据不足，无法给出 */
    Unavailable,
}

/** 录制期间单个应用的耗电明细 */
data class AppDrainEntry(
    val packageName: String,
    val label: String = "",
    /** 录制期间的前台时长 */
    val foregroundMs: Long = 0L,
    /** 录制期间的平均 CPU 占用（%） */
    val cpuPercentAvg: Float = 0f,
    /** 估算耗电占比 0~100 */
    val drainPercent: Float = 0f,
)

/**
 * 应用侧 CPU 占用的一个时间点。
 *
 * 用于「使用场景 → 曲线图」：Android 没有按应用的功率接口，
 * 只能以 CPU 占用作为代理指标画多序列曲线。
 */
data class AppCpuPoint(
    val elapsedMs: Long = 0L,
    /** 包名 → 该时刻的 CPU 占用（%） */
    val cpuByPackage: Map<String, Float> = emptyMap(),
)

/** 一次耗电录制的汇总 */
data class PowerRecordSummary(
    val durationMs: Long = 0L,
    val startLevel: Int = -1,
    val endLevel: Int = -1,
    /** 平均功耗 W；0 表示不可用 */
    val avgPowerW: Float = 0f,
    /** 电池额定总能量 Wh；0 表示不可读 */
    val fullWh: Float = 0f,
    /** 当前剩余能量 Wh */
    val remainWh: Float = 0f,
    /** 理论续航时长 ms；0 表示不可推算 */
    val theoreticalRemainMs: Long = 0L,
    val charging: Boolean = false,
    val source: PowerSource = PowerSource.Unavailable,
    /** 录制时长是否足够（不足时估算不准，界面要明确提示） */
    val reliable: Boolean = false,
) {
    /** 本次录制掉了多少电（百分点） */
    val levelDrop: Int get() = if (startLevel >= 0 && endLevel >= 0) startLevel - endLevel else 0
}

/**
 * 时长格式化：不足 1 分钟给秒，超过给「时分」，超过 24 小时给「天时分」。
 *
 * 与 [FpsRecord] 那套 `mm:ss` 时钟格式不同——这里表达的是「还能用多久」这类
 * 跨度可能长达十几小时的量，`10h47m` 比 `10:47:00` 更好读。
 */
fun formatSpan(ms: Long): String {
    if (ms <= 0L) return "-"
    val totalSec = ms / 1000
    val d = totalSec / 86_400
    val h = (totalSec % 86_400) / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return when {
        d > 0 -> "${d}天${h}小时"
        h > 0 -> "${h}h${"%02d".format(m)}m"
        m > 0 -> "${m}m${"%02d".format(s)}s"
        else -> "${s}s"
    }
}

/**
 * 一次帧率记录会话。
 *
 * 会话以「开始记录」为界划分：用户在游戏里点开始、玩完点结束，就得到一条会话。
 * [timeEnd] 在会话结束时写入（-1 表示仍在进行中，或进程被杀未来得及收尾）。
 */
data class FpsSession(
    val id: Long = 0L,
    /** 会话开始时处于前台的包名，未知时为 null */
    val packageName: String? = null,
    /** 展示用的应用名，由 UI 层解析后回填 */
    val label: String = "",
    val timeBegin: Long = -1L,
    /** 结束时刻；-1 表示未正常结束 */
    val timeEnd: Long = -1L,
    val sampleCount: Int = 0,
    // ---- FPS v2 ----
    /** 主要数据源代号；老会话为 null */
    val source: String? = null,
    /** 主要刷新率（Hz），-1 未知 */
    val refreshHz: Float = -1f,
    /** 录制时锁定的图层名（SF 源） */
    val layer: String? = null,
    /** 逐帧汇总；老会话（schema=1）或未正常结束时为 null，需要时由 history 重算 */
    val summary: com.osplus.tools.core.fps.FrameSessionSummary? = null,
) {
    /** 会话持续时间；未结束时返回 0 */
    val durationMs: Long
        get() = if (timeBegin > 0 && timeEnd > timeBegin) timeEnd - timeBegin else 0L
}
