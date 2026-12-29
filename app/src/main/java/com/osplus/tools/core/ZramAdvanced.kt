package com.osplus.tools.core

import com.osplus.tools.core.fps.RustCore

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ZRAM 深度信息与压缩算法（3.0.0）。
 *
 * 容量调整与 swappiness 沿用 2.x 的 [MemDataSource]（带「ZRAM 调整闸门」）；
 * 这里补上 2.x 没有的部分：压缩算法、压缩比、回写（writeback）与厂商增强交换。
 */
object ZramAdvanced {

    private const val Z = "/sys/block/zram0"

    data class State(
        val disksizeBytes: Long = -1,
        val algorithm: String? = null,
        val algorithms: List<String> = emptyList(),
        /** mm_stat[0]：压缩前数据量 */
        val origBytes: Long = -1,
        /** mm_stat[1]：压缩后数据量 */
        val comprBytes: Long = -1,
        /** mm_stat[2]：实际占用内存（含元数据） */
        val memUsedBytes: Long = -1,
        val maxCompStreams: Int = -1,
        val backingDev: String? = null,
        val bdStat: String? = null,
        val hybridSwap: String? = null,
        val smartSwap: String? = null,
        val swappiness: Int = -1,
    ) {
        /** 压缩比 = 原数据 / 压缩后；无数据时 -1。 */
        val ratio: Double
            get() = RustCore.zramRatio(origBytes, comprBytes)
                ?: if (origBytes > 0 && comprBytes > 0) origBytes.toDouble() / comprBytes else -1.0
    }

    /** mm_stat 解析：字段数在不同内核版本间不一致，至少要有前两列。 */
    fun parseMmStat(raw: String?): Triple<Long, Long, Long> {
        RustCore.parseMmStat(raw)?.let { a ->
            if (a.size >= 3) return Triple(a[0], a[1], a[2])
        }
        val f = raw?.trim()?.split(Regex("\\s+")).orEmpty()
        fun at(i: Int) = f.getOrNull(i)?.toLongOrNull() ?: -1L
        return Triple(at(0), at(1), at(2))
    }


    suspend fun read(): State = withContext(Dispatchers.IO) {
        val algoRaw = Shell.readNode("$Z/comp_algorithm")
        val (orig, compr, used) = parseMmStat(Shell.readNode("$Z/mm_stat"))
        State(
            disksizeBytes = Shell.readNode("$Z/disksize")?.trim()?.toLongOrNull() ?: -1,
            algorithm = algoRaw?.let { SysfsWriter.bracketSelected(it) ?: it.trim() },
            algorithms = SysfsWriter.selectorOptions(algoRaw),
            origBytes = orig,
            comprBytes = compr,
            memUsedBytes = used,
            maxCompStreams = Shell.readNode("$Z/max_comp_streams")?.trim()?.toIntOrNull() ?: -1,
            backingDev = Shell.readNode("$Z/backing_dev")?.trim()?.takeIf { it != "none" },
            bdStat = Shell.readNode("$Z/bd_stat")?.trim(),
            hybridSwap = Shell.readNode("$Z/hybridswap_loop_device")?.trim(),
            smartSwap = Shell.readNode("$Z/smartswap_loop_device")?.trim(),
            swappiness = Shell.readNode("/proc/sys/vm/swappiness")?.trim()?.toIntOrNull() ?: -1,
        )
    }

    /**
     * 切换压缩算法。
     *
     * 内核只允许在 zram 未初始化（disksize=0）时改算法，因此完整流程是：
     * swapoff → reset → 写算法 → 写回原容量 → mkswap → swapon。
     * 期间已换出的页会被换回物理内存，内存紧张时会有数秒卡顿——属于「谨慎」级操作，
     * 并且受 2.x 的「ZRAM 调整闸门」约束（由调用方检查）。
     */
    suspend fun setAlgorithm(algo: String): List<String> = withContext(Dispatchers.IO) {
        val log = ArrayList<String>()
        val size = Shell.readNode("$Z/disksize")?.trim()?.toLongOrNull() ?: 0L
        if (size <= 0L) {
            // 未初始化：直接写
            log += SysfsWriter.write("$Z/comp_algorithm", algo, SysfsWriter.selectorMatch).describe("压缩算法")
            return@withContext log
        }
        val script = buildString {
            append("swapoff /dev/block/zram0 2>/dev/null; ")
            append("echo 1 > $Z/reset; ")
            append("echo $algo > $Z/comp_algorithm; ")
            append("echo $size > $Z/disksize; ")
            append("mkswap /dev/block/zram0 >/dev/null 2>&1; ")
            append("swapon /dev/block/zram0 2>/dev/null; ")
            append("cat $Z/comp_algorithm")
        }
        // swapoff 要把已换出页全部读回，给足时间
        val r = Shell.runLong(script, timeoutMs = 60_000L)
        val now = SysfsWriter.bracketSelected(r.stdout.lines().lastOrNull().orEmpty())
            ?: Shell.readNode("$Z/comp_algorithm")?.let { SysfsWriter.bracketSelected(it) }
        log += if (now == algo) "压缩算法 → $algo ✓（交换分区已重建）"
        else "压缩算法 → $algo ✗（当前为 ${now ?: "未知"}，内核可能不支持或 swapoff 超时）"
        val sizeNow = Shell.readNode("$Z/disksize")?.trim()?.toLongOrNull() ?: 0L
        if (sizeNow != size) log += "容量回写 ✗（原 ${size / 1048576} MB，现 ${sizeNow / 1048576} MB）"
        log
    }
}
