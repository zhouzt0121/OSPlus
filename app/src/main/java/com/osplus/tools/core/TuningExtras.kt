package com.osplus.tools.core

import com.osplus.tools.core.fps.RustCore

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 调优风险分级（3.0.0）。
 *
 * 唯一的等级来源：页面只从这里取文案与配色语义，不自定义。
 * 注意：分级**只负责提示**，真正的保护在执行层（写后回读、CPU0 不可下线、
 * 受保护应用拒绝冻结等）。
 */
enum class RiskLevel(val label: String, val hint: String) {
    /** 写后可回读、可随时改回。 */
    Routine("常规", "改动可回读校验，随时能改回原值"),

    /** 会改变设备当前运行状态，可恢复但需要知道影响范围。 */
    Caution("谨慎", "会改变设备当前状态，请确认影响范围与恢复方式"),

    /** 配置错误可能导致卡死、重启或应用不可用。 */
    High("高风险", "配置错误可能导致死机、重启或应用不可用，操作前请确认"),
}

/**
 * 调优预设：省电 / 均衡 / 性能。
 *
 * 设计取舍（与「把 governor 直接切成 powersave / performance」的常见做法不同）：
 * - `powersave` 调速器会把频率钉在最低档，前台一滑就掉帧；`performance` 钉在最高档，
 *   几分钟就触发温控降频，反而更卡。两者都不适合作为日常预设。
 * - 因此三个预设都保留系统默认的负载跟随调速器（优先 `schedutil`/`walt`，不存在则不改），
 *   只调整每个频率簇的**上下限**：
 *   - 省电：上限压到硬件最高频的约 60%，下限放到硬件最低；
 *   - 均衡：上下限恢复为硬件全范围（等价于「恢复自动」）；
 *   - 性能：上限放开到最高，下限抬到约 40% 档位，减少拉升延迟。
 * - 频率一律吸附到 `scaling_available_frequencies` 里真实存在的挡位，写后回读。
 */
enum class TuningPreset(val label: String, val summary: String) {
    PowerSave("省电", "各簇上限约 60%，适合阅读 / 待机"),
    Balanced("均衡", "恢复硬件全范围，系统自动调频"),
    Performance("性能", "上限放开、下限抬到约 40%，降低拉升延迟"),
    ;

    companion object {
        fun fromName(name: String?): TuningPreset? = entries.firstOrNull { it.name == name }
    }
}

object TuningExtras {

    private const val CPU = "/sys/devices/system/cpu"

    /** 一个频率簇（policy）的描述。 */
    data class Cluster(
        val cores: List<Int>,
        val hwMinKhz: Long,
        val hwMaxKhz: Long,
        val steps: List<Long>,
        val governor: String?,
        val governors: List<String>,
    ) {
        val first: Int get() = cores.firstOrNull() ?: 0
        val label: String
            get() = if (cores.size <= 1) "CPU${first}" else "CPU${cores.first()}-${cores.last()}"
    }

    /** 枚举所有频率簇（按 policy 去重）。 */
    suspend fun clusters(): List<Cluster> = withContext(Dispatchers.IO) {
        val seen = HashSet<Int>()
        val out = ArrayList<Cluster>()
        for (core in CpuDataSource.coreIndexes()) {
            if (core in seen) continue
            val group = CpuDataSource.policyGroup(core)
            seen += group
            val (hwMin, hwMax) = CpuDataSource.hardwareRange(core)
            val steps = CpuDataSource.availableFrequencies(core)
            val gov = Shell.readNode("$CPU/cpu$core/cpufreq/scaling_governor")?.trim()
            val govs = Shell.readNode("$CPU/cpu$core/cpufreq/scaling_available_governors")
                ?.split(Regex("\\s+"))?.filter { it.isNotBlank() }.orEmpty()
            out += Cluster(group, hwMin, hwMax, steps, gov, govs)
        }
        out
    }

    /** 把目标频率吸附到不超过它的最近真实挡位；没有挡位表时原样返回。 */
    fun snapDown(target: Long, steps: List<Long>): Long =
        RustCore.snapDown(target, steps.toLongArray())
            ?: (steps.filter { it <= target }.maxOrNull() ?: steps.minOrNull() ?: target)

    /** 把目标频率吸附到不低于它的最近真实挡位。 */
    fun snapUp(target: Long, steps: List<Long>): Long =
        RustCore.snapUp(target, steps.toLongArray())
            ?: (steps.filter { it >= target }.minOrNull() ?: steps.maxOrNull() ?: target)

    /** 预设在某个簇上的目标上下限（纯计算，便于单元测试）。 */
    fun presetLimits(preset: TuningPreset, c: Cluster): Pair<Long, Long> {
        RustCore.presetLimits(preset.name, c.hwMinKhz, c.hwMaxKhz, c.steps.toLongArray())?.let {
            if (it.size == 2) return it[0] to it[1]
        }
        val lo = if (c.hwMinKhz > 0) c.hwMinKhz else c.steps.minOrNull() ?: 0L
        val hi = if (c.hwMaxKhz > 0) c.hwMaxKhz else c.steps.maxOrNull() ?: 0L
        return when (preset) {
            TuningPreset.PowerSave -> lo to snapDown((hi * 0.6).toLong(), c.steps).coerceAtLeast(lo)
            TuningPreset.Balanced -> lo to hi
            TuningPreset.Performance ->
                snapUp(lo + ((hi - lo) * 0.4).toLong(), c.steps).coerceAtMost(hi) to hi
        }
    }

    /**
     * 应用预设。返回逐项写入日志（每行带 ✓ / ✗）。
     *
     * 写入顺序：先放宽上限、再设下限、最后收紧上限——
     * 内核要求 min ≤ max，顺序不对时后一次写入会被拒绝（例如从性能切到省电，
     * 先写 max=60% 会低于当前 min=40%… 某些内核直接 EINVAL）。
     */
    suspend fun applyPreset(preset: TuningPreset): List<String> = withContext(Dispatchers.IO) {
        val log = ArrayList<String>()
        val preferredGov = listOf("schedutil", "walt", "uag", "sugov_ext")
        for (c in clusters()) {
            if (c.governors.isNotEmpty()) {
                val gov = preferredGov.firstOrNull { it in c.governors }
                if (gov != null && gov != c.governor) {
                    val r = SysfsWriter.write("$CPU/cpu${c.first}/cpufreq/scaling_governor", gov)
                    for (core in c.cores.drop(1)) {
                        Shell.writeNode("$CPU/cpu$core/cpufreq/scaling_governor", gov)
                    }
                    log += r.describe("${c.label} 调速器")
                }
            }
            val (min, max) = presetLimits(preset, c)
            if (max <= 0) {
                log += "${c.label} ✗（读不到硬件频率范围）"
                continue
            }
            for (core in c.cores) {
                Shell.writeNode("$CPU/cpu$core/cpufreq/scaling_max_freq", c.hwMaxKhz.coerceAtLeast(max).toString())
                Shell.writeNode("$CPU/cpu$core/cpufreq/scaling_min_freq", min.toString())
                Shell.writeNode("$CPU/cpu$core/cpufreq/scaling_max_freq", max.toString())
            }
            val (rMin, rMax) = CpuDataSource.readLimits(c.first)
            val ok = rMax > 0 && kotlin.math.abs(rMax - max) <= max / 10 &&
                kotlin.math.abs(rMin - min) <= (min / 10).coerceAtLeast(1)
            log += "${c.label} 频率 ${min / 1000}~${max / 1000} MHz " +
                if (ok) "✓" else "✗（回读 ${rMin / 1000}~${rMax / 1000} MHz，可能被温控或厂商调度覆盖）"
        }
        if (log.isEmpty()) log += "未找到可调的 CPU 频率簇"
        log
    }

    // ───────────────────────── CPU 高级 ─────────────────────────

    /** 核心在线状态。CPU0 恒在线（内核不允许下线引导核）。 */
    suspend fun coreOnline(core: Int): Boolean {
        if (core == 0) return true
        val v = Shell.readNode("$CPU/cpu$core/online") ?: return true
        return v.trim() == "1"
    }

    /** 上下线核心。CPU0 一律拒绝。 */
    suspend fun setCoreOnline(core: Int, online: Boolean): SysfsWriter.WriteResult {
        if (core == 0) return SysfsWriter.WriteResult("$CPU/cpu0/online", if (online) "1" else "0", "1", online)
        return SysfsWriter.write("$CPU/cpu$core/online", if (online) "1" else "0")
    }

    /** 全部「可能存在」的核心（含离线核）。`/sys/devices/system/cpu/possible` 形如 0-7。 */
    suspend fun possibleCores(): List<Int> {
        val raw = Shell.readNode("$CPU/possible") ?: Shell.readNode("$CPU/present")
        val parsed = raw?.let { parseCpuList(it) }.orEmpty()
        return parsed.ifEmpty { CpuDataSource.coreIndexes() }
    }

    fun parseCpuList(raw: String): List<Int> =
        RustCore.parseCpuList(raw) ?: raw.trim().split(',').flatMap { part ->
            val p = part.trim()
            if (p.contains('-')) {
                val (a, b) = p.split('-').map { it.trim().toIntOrNull() ?: -1 }
                if (a in 0..b) (a..b).toList() else emptyList()
            } else listOfNotNull(p.toIntOrNull())
        }.distinct().sorted()

    /** CPUSET 分组 → 核心列表（cgroup v1 `/dev/cpuset` 优先，v2 兜底）。 */
    suspend fun cpusetGroups(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        listOf("top-app", "foreground", "background", "system-background", "restricted")
            .mapNotNull { g ->
                val v = Shell.readNode("/dev/cpuset/$g/cpus")
                    ?: Shell.readNode("/sys/fs/cgroup/$g/cpuset.cpus")
                v?.let { g to it.trim() }
            }
    }

    /** 修改 CPUSET 分组（高风险：分错会让前台掉帧或后台吃满大核）。 */
    suspend fun setCpuset(group: String, cpus: String): SysfsWriter.WriteResult {
        val primary = "/dev/cpuset/$group/cpus"
        return if (Shell.readNode(primary) != null) SysfsWriter.write(primary, cpus)
        else SysfsWriter.write("/sys/fs/cgroup/$group/cpuset.cpus", cpus)
    }

    // ───────────────────────── I/O 调度 ─────────────────────────

    /** 主存储块设备的调度器节点（UFS 为 sda，eMMC 为 mmcblk0）。 */
    private val ioNodes = listOf(
        "/sys/block/sda/queue/scheduler",
        "/sys/block/mmcblk0/queue/scheduler",
        "/sys/block/dm-0/queue/scheduler",
    )

    data class IoScheduler(val node: String, val current: String?, val options: List<String>)

    suspend fun ioScheduler(): IoScheduler? {
        val (node, raw) = SysfsWriter.firstReadable(ioNodes) ?: return null
        return IoScheduler(node, SysfsWriter.bracketSelected(raw) ?: raw.trim(), SysfsWriter.selectorOptions(raw))
    }

    /** 切换 I/O 调度器：对所有 sd* 块设备一并写入（UFS 有多个 LUN）。 */
    suspend fun setIoScheduler(name: String): SysfsWriter.WriteResult = withContext(Dispatchers.IO) {
        val io = ioScheduler() ?: return@withContext SysfsWriter.WriteResult("", name, null, false)
        Shell.run(
            "for f in /sys/block/sd*/queue/scheduler; do echo $name > \$f 2>/dev/null; done",
            root = true,
        )
        SysfsWriter.write(io.node, name, SysfsWriter.selectorMatch)
    }
}
