package com.osplus.tools.core

import com.osplus.tools.core.fps.RustCore

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断工具（3.0.0）：环境探测 / 节点普查 / 自检 / 日志导出。
 *
 * 设计要点：**不要把「Root 已授权」等同于「节点都可读写」**。
 * SELinux 会在 root 之下继续拦截（Android 12+ 的 vendor_sysfs_* 标签），
 * 所以环境页把「提权状态」与「节点可读统计」分成两项分别展示。
 */
object Diagnostics {

    data class Env(
        val root: Boolean = false,
        val uid: String = "",
        val seContext: String = "",
        val selinux: String = "未知",
        val kernel: String = "",
        val rom: String = "",
        val readable: Int = 0,
        val denied: Int = 0,
        val missing: Int = 0,
        val census: List<NodeProbe> = emptyList(),
    )

    enum class NodeState { Ok, Denied, Missing }

    data class NodeProbe(val path: String, val state: NodeState, val sample: String)

    /** 普查的关键节点：覆盖 CPU / GPU / 内存 / ZRAM / 电池 / 温度 / 帧率 / I/O。 */
    val censusNodes = listOf(
        "/proc/stat",
        "/proc/meminfo",
        "/proc/swaps",
        "/proc/loadavg",
        "/proc/pressure/memory",
        "/sys/devices/system/cpu/possible",
        "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq",
        "/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor",
        "/sys/devices/system/cpu/cpu0/cpufreq/scaling_available_frequencies",
        "/sys/class/kgsl/kgsl-3d0/gpuclk",
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/devfreq/governor",
        "/sys/block/zram0/disksize",
        "/sys/block/zram0/comp_algorithm",
        "/sys/block/zram0/mm_stat",
        "/sys/block/sda/queue/scheduler",
        "/sys/class/power_supply/battery/current_now",
        "/sys/class/power_supply/battery/voltage_now",
        "/sys/class/power_supply/battery/charge_counter",
        "/sys/class/power_supply/battery/constant_charge_current_max",
        "/sys/class/power_supply/battery/cycle_count",
        "/sys/class/thermal/thermal_zone0/temp",
        "/sys/class/drm/sde-crtc-0/measured_fps",
    )

    /**
     * 一条 su 脚本完成全部普查（逐个节点起 su 会拉起几十个进程）。
     * 每行输出 `OK|path|首行` / `PERM|path` / `NO|path`。
     *
     * 判定用 `cat` 的结果而不是 `[ -e ]`：SELinux 拒绝父目录遍历时 `[ -e ]` 恒假（2.7.0 的坑）。
     * 读失败时再用 `ls -d` 区分「存在但被拒」与「不存在」。
     */
    fun censusScript(nodes: List<String>): String = buildString {
        for (p in nodes) {
            append("v=\$(head -c 160 '").append(p).append("' 2>/dev/null | head -n 1); ")
            append("if [ -n \"\$v\" ]; then echo \"OK|").append(p).append("|\$v\"; ")
            append("elif ls -d '").append(p).append("' >/dev/null 2>&1; then echo 'PERM|").append(p).append("'; ")
            append("else echo 'NO|").append(p).append("'; fi\n")
        }
    }

    fun parseCensus(out: String): List<NodeProbe> {
        RustCore.parseCensus(out)?.let { lines ->
            return lines.mapNotNull { line ->
                val parts = line.trim().split('|', limit = 3)
                when (parts.getOrNull(0)) {
                    "OK" -> NodeProbe(parts.getOrElse(1) { "" }, NodeState.Ok, parts.getOrElse(2) { "" })
                    "PERM" -> NodeProbe(parts.getOrElse(1) { "" }, NodeState.Denied, "")
                    "NO" -> NodeProbe(parts.getOrElse(1) { "" }, NodeState.Missing, "")
                    else -> null
                }
            }
        }
        return out.lineSequence().mapNotNull { line ->
            val parts = line.trim().split('|', limit = 3)
            when (parts.getOrNull(0)) {
                "OK" -> NodeProbe(parts.getOrElse(1) { "" }, NodeState.Ok, parts.getOrElse(2) { "" })
                "PERM" -> NodeProbe(parts.getOrElse(1) { "" }, NodeState.Denied, "")
                "NO" -> NodeProbe(parts.getOrElse(1) { "" }, NodeState.Missing, "")
                else -> null
            }
        }.toList()
    }

    suspend fun probe(): Env = withContext(Dispatchers.IO) {
        val root = Shell.isPrivilegeAvailable()
        val uid = Shell.run("id -u", root = true).stdout.trim()
        val ctx = Shell.run("id -Z 2>/dev/null", root = true).stdout.trim()
        val se = Shell.run("getenforce 2>/dev/null", root = false).stdout.trim()
            .ifEmpty { Shell.run("getenforce 2>/dev/null", root = true).stdout.trim() }
        val census = parseCensus(Shell.runLong(censusScript(censusNodes), 20_000L).stdout)
            .ifEmpty {
                // 无 root：退回应用身份直读，至少给出「应用本身能读到哪些」
                censusNodes.map { p ->
                    val v = runCatching { File(p).readText().lineSequence().firstOrNull() }.getOrNull()
                    if (!v.isNullOrBlank()) NodeProbe(p, NodeState.Ok, v.take(80))
                    else NodeProbe(p, NodeState.Denied, "")
                }
            }
        Env(
            root = root,
            uid = uid.ifEmpty { "—" },
            seContext = ctx.ifEmpty { "—" },
            selinux = se.ifEmpty { "未知" },
            kernel = System.getProperty("os.version").orEmpty(),
            rom = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.DISPLAY}",
            readable = census.count { it.state == NodeState.Ok },
            denied = census.count { it.state == NodeState.Denied },
            missing = census.count { it.state == NodeState.Missing },
            census = census,
        )
    }

    /** 自检一项。 */
    data class Check(val name: String, val ok: Boolean, val detail: String, val costMs: Long)

    /**
     * 自检：逐个数据源真实读一次，记录成败与耗时。
     *
     * 2.x 的 port 里自检是「膨胀全部布局 + 实例化全部 Fragment」——那是 View 体系的问题；
     * Compose 版本没有布局膨胀，真正会坏的是**数据链路**（节点被 SELinux 拦、su 超时、
     * 解析口径变化），所以这里对每个数据源做一次真实采样。
     */
    suspend fun selfCheck(ctx: Context): List<Check> = withContext(Dispatchers.IO) {
        val out = ArrayList<Check>()
        suspend fun check(name: String, block: suspend () -> Pair<Boolean, String>) {
            val t0 = System.currentTimeMillis()
            val r = runCatching { block() }.getOrElse { false to (it.message ?: it.javaClass.simpleName) }
            out += Check(name, r.first, r.second, System.currentTimeMillis() - t0)
        }
        check("提权通道") {
            val ok = Shell.isPrivilegeAvailable(force = true)
            ok to if (ok) "su 可用" else "未授权或未选择 Root 模式"
        }
        check("CPU 采样") {
            val c = CpuDataSource.read()
            (c.coreCount > 0) to "${c.coreCount} 核"
        }
        check("CPU 频率簇") {
            val cl = TuningExtras.clusters()
            cl.isNotEmpty() to cl.joinToString(" / ") { "${it.label} ${it.hwMaxKhz / 1000}MHz" }
        }
        check("内存 / ZRAM") {
            val m = MemDataSource.read()
            (m.totalKb > 0) to "总 ${m.totalKb / 1024} MB · ZRAM ${m.zramTotalKb / 1024} MB"
        }
        check("ZRAM 算法") {
            val z = ZramAdvanced.read()
            (z.algorithm != null) to (z.algorithm ?: "comp_algorithm 不可读")
        }
        check("GPU") {
            val g = GpuDataSource.read()
            (g.curMhz > 0 || g.loadPercent >= 0) to "${g.curMhz} MHz · ${g.loadPercent}%"
        }
        check("电池 / 充电节点") {
            val s = ChargeControl.read(ctx)
            (s.levelPercent >= 0) to buildString {
                append("电量 ${s.levelPercent}%")
                append(" · 限流节点 ").append(if (s.limitNode != null) "可读" else "不可读")
                append(" · 暂停充电节点 ").append(if (s.pauseNode != null) "可读" else "不可读")
            }
        }
        check("系统帧率节点") {
            val fps = SysFpsDataSource.read()
            (fps != null) to (fps?.let { "%.1f FPS".format(it) } ?: "不可读（需要 Root 或机型不支持）")
        }
        check("I/O 调度器") {
            val io = TuningExtras.ioScheduler()
            (io != null) to (io?.let { "${it.current} / ${it.options.joinToString()}" } ?: "不可读")
        }
        out
    }

    /**
     * 导出诊断日志到应用外部私有目录 `Android/data/<pkg>/files/osplus_logs/`。
     * 先写临时文件再 rename，避免导出中断留下半截文件。返回文件路径或错误说明。
     */
    fun export(ctx: Context, prefix: String, content: String): Result<File> = runCatching {
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "osplus_logs")
        if (!dir.exists()) dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val out = File(dir, "${prefix}_$stamp.txt")
        val tmp = File(dir, "${out.name}.tmp")
        val header = buildString {
            append("OSPlus 诊断日志 · ").append(Date()).append('\n')
            append("应用版本 ").append(com.osplus.tools.BuildConfig.VERSION_NAME)
            append(" (").append(com.osplus.tools.BuildConfig.VERSION_CODE).append(")\n")
            append("设备 ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ")
            append(Build.VERSION.SDK_INT).append(")\n")
            append("--------------------------------\n")
        }
        tmp.writeText(header + content)
        if (out.exists()) out.delete()
        if (!tmp.renameTo(out)) {
            out.writeText(header + content)
            tmp.delete()
        }
        out
    }

    /** 抓取本应用相关的 logcat（特权日志标签 + 崩溃），用于随诊断日志一起导出。 */
    suspend fun logcat(): String = withContext(Dispatchers.IO) {
        Shell.run("logcat -d -t 600 -v time 2>/dev/null | grep -iE 'OSPlus|osplus|AndroidRuntime' | tail -n 400", root = false)
            .stdout.ifBlank { "(logcat 为空或无权读取)" }
    }
}
