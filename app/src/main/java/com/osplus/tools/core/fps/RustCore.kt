package com.osplus.tools.core.fps

/**
 * Expanded JNI surface for OSPlus core logic that lives in `native/fps-core`.
 *
 * Shares the same `osplus_fps_core` shared library as [RustFpsParser].
 * Every entry returns null / sentinel when the .so is missing so JVM unit tests
 * can keep using Kotlin fallbacks.
 */
internal object RustCore {
    private val nativeLoaded: Boolean = runCatching {
        System.loadLibrary("osplus_fps_core")
        true
    }.getOrDefault(false)

    val available: Boolean get() = nativeLoaded

    private inline fun <T> callNative(block: () -> T): T? {
        if (!nativeLoaded) return null
        return runCatching(block).getOrNull()
    }

    fun refreshHz(vsyncNs: Long): Float? = callNative { nativeRefreshHz(vsyncNs) }

    fun percentile(values: FloatArray, p: Float): Float? =
        callNative { nativePercentileCsv(values.joinToString(","), p) }

    fun mean(values: FloatArray): Float? =
        callNative { nativeMeanCsv(values.joinToString(",")) }

    fun variance(values: FloatArray): Float? =
        callNative { nativeVarianceCsv(values.joinToString(",")) }

    fun lowFps(sortedFrameMs: FloatArray, lowPct: Float): Float? =
        callNative { nativeLowFpsCsv(sortedFrameMs.joinToString(","), lowPct) }

    fun encodeBlob(presentNs: LongArray, boundary: BooleanArray): ByteArray? {
        if (presentNs.size != boundary.size) return null
        val bits = LongArray(boundary.size) { i -> if (boundary[i]) 1L else 0L }
        return callNative { nativeEncodeBlob(presentNs, bits) }
    }

    fun decodeBlob(blob: ByteArray): Pair<LongArray, BooleanArray>? {
        val values = callNative { nativeDecodeBlob(blob) } ?: return null
        if (values.isEmpty()) return null
        val count = values[0].toInt()
        if (count < 0 || values.size != 1 + count * 2) return null
        val ts = values.copyOfRange(1, 1 + count)
        val bd = BooleanArray(count) { i -> values[1 + count + i] != 0L }
        return ts to bd
    }

    fun frameTimesMs(presentNs: LongArray, boundary: BooleanArray): FloatArray? {
        if (presentNs.size != boundary.size) return null
        val bits = LongArray(boundary.size) { i -> if (boundary[i]) 1L else 0L }
        val csv = callNative { nativeFrameTimesMs(presentNs, bits) } ?: return null
        if (csv.isEmpty()) return FloatArray(0)
        return csv.split(',').mapNotNull { it.toFloatOrNull() }.toFloatArray()
    }

    /** Returns [flags, prev0, prev1, prev2, n] after one jank step. */
    fun judgeJank(
        prev0: Long, prev1: Long, prev2: Long, n: Int,
        intervalNs: Long, vsyncNs: Long,
    ): LongArray? = callNative { nativeJudgeJank(prev0, prev1, prev2, n, intervalNs, vsyncNs) }

    fun parseCpuList(raw: String): List<Int>? {
        val encoded = callNative { nativeParseCpuList(raw) } ?: return null
        if (encoded.isEmpty()) return emptyList()
        return encoded.split(',').mapNotNull { it.toIntOrNull() }
    }

    fun parseMmStat(raw: String?): LongArray? = callNative { nativeParseMmStat(raw.orEmpty()) }

    fun parseMemInfo(text: String): Map<String, Long>? {
        val encoded = callNative { nativeParseMemInfo(text) } ?: return null
        if (encoded.isEmpty()) return emptyMap()
        return encoded.lineSequence().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i) to (line.substring(i + 1).toLongOrNull() ?: 0L)
        }.toMap()
    }

    fun parseRes(text: String): Long? = callNative { nativeParseRes(text) }

    fun uidFromUser(user: String): Int? = callNative { nativeUidFromUser(user) }

    /** Fields: cpu, rssKb, pid, user, state, args — newline separated. */
    fun parseTopProcess(line: String): List<String>? {
        val encoded = callNative { nativeParseTopProcess(line) } ?: return null
        if (encoded.isEmpty()) return null
        return encoded.split('\n')
    }

    /** Fields: cpu, rssKb, pid, tid, user, state, threadName — newline separated. */
    fun parseTopThread(line: String): List<String>? {
        val encoded = callNative { nativeParseTopThread(line) } ?: return null
        if (encoded.isEmpty()) return null
        return encoded.split('\n')
    }

    fun bracketSelected(raw: String): String? {
        val v = callNative { nativeBracketSelected(raw) } ?: return null
        return v.ifEmpty { null }
    }

    fun selectorOptions(raw: String?): List<String>? {
        val encoded = callNative { nativeSelectorOptions(raw.orEmpty()) } ?: return null
        return encoded.lineSequence().filter { it.isNotEmpty() }.toList()
    }

    fun writeOk(requested: String, readBack: String?, selector: Boolean): Boolean? =
        callNative { nativeWriteOk(requested, readBack.orEmpty(), readBack != null, selector) }

    fun snapDown(target: Long, steps: LongArray): Long? =
        callNative { nativeSnapDown(target, steps) }

    fun snapUp(target: Long, steps: LongArray): Long? =
        callNative { nativeSnapUp(target, steps) }

    fun presetLimits(preset: String, hwMin: Long, hwMax: Long, steps: LongArray): LongArray? =
        callNative { nativePresetLimits(preset, hwMin, hwMax, steps) }

    fun toMilliAmp(raw: Long): Int? = callNative { nativeToMilliAmp(raw) }

    fun zramRatio(orig: Long, compr: Long): Double? = callNative { nativeZramRatio(orig, compr) }

    fun khzOf(raw: String?): Long? = callNative { nativeKhzOf(raw.orEmpty()) }

    /**
     * Encoded TimeStats layers, one per line:
     * `name\ttotal\tavg\trefresh\t8ms=1,16ms=10`
     */
    fun parseTimeStats(text: String): List<String>? {
        val encoded = callNative { nativeParseTimeStats(text) } ?: return null
        return encoded.lineSequence().filter { it.isNotEmpty() }.toList()
    }

    /** Payload: [count, vsync0, present0, vsync1, present1, ...] */
    fun parseGfxinfo(text: String): LongArray? = callNative { nativeParseGfxinfo(text) }

    fun expandHistogram(encoded: String): FloatArray? {
        val csv = callNative { nativeExpandHistogram(encoded) } ?: return null
        if (csv.isEmpty()) return FloatArray(0)
        return csv.split(',').mapNotNull { it.toFloatOrNull() }.toFloatArray()
    }

    /** Re-encoded census lines `OK|path|value` (same shape as shell output). */
    fun parseCensus(text: String): List<String>? {
        val encoded = callNative { nativeParseCensus(text) } ?: return null
        return encoded.lineSequence().filter { it.isNotEmpty() }.toList()
    }

    fun parseSuspended(text: String): Set<String>? {
        val encoded = callNative { nativeParseSuspended(text) } ?: return null
        if (encoded.isEmpty()) return emptySet()
        return encoded.lineSequence().filter { it.isNotEmpty() }.toSet()
    }

    fun parseCompileStatus(text: String): String? {
        val v = callNative { nativeParseCompileStatus(text) } ?: return null
        return v.ifEmpty { null }
    }

    /** Returns Triple(fullWh, remainWh, measured) */
    fun batteryEnergy(
        counterNwh: Long,
        levelPercent: Int,
        energyFullDesignUwh: Long,
        chargeFullDesignUah: Long,
        chargeFullUah: Long,
        nominalVoltageV: Float,
    ): Triple<Float, Float, Boolean>? {
        val packed = callNative {
            nativeBatteryEnergy(
                counterNwh, levelPercent, energyFullDesignUwh,
                chargeFullDesignUah, chargeFullUah, nominalVoltageV,
            )
        } ?: return null
        if (packed.size < 3) return null
        val full = Float.fromBits(packed[0].toInt())
        val remain = Float.fromBits(packed[1].toInt())
        val measured = packed[2] != 0L
        return Triple(full, remain, measured)
    }

    fun stabilityScore(stdFps: Float, jankRatePct: Float): Float? =
        callNative { nativeStabilityScore(stdFps, jankRatePct) }

    fun framesCsv(presentNs: LongArray, boundary: BooleanArray): String? {
        if (presentNs.size != boundary.size) return null
        val bits = LongArray(boundary.size) { i -> if (boundary[i]) 1L else 0L }
        return callNative { nativeFramesCsv(presentNs, bits) }
    }

    @JvmStatic private external fun nativeRefreshHz(vsyncNs: Long): Float
    @JvmStatic private external fun nativePercentileCsv(csv: String, p: Float): Float
    @JvmStatic private external fun nativeMeanCsv(csv: String): Float
    @JvmStatic private external fun nativeVarianceCsv(csv: String): Float
    @JvmStatic private external fun nativeLowFpsCsv(csv: String, lowPct: Float): Float
    @JvmStatic private external fun nativeEncodeBlob(present: LongArray, boundaryBits: LongArray): ByteArray
    @JvmStatic private external fun nativeDecodeBlob(blob: ByteArray): LongArray
    @JvmStatic private external fun nativeFrameTimesMs(present: LongArray, boundaryBits: LongArray): String
    @JvmStatic private external fun nativeJudgeJank(prev0: Long, prev1: Long, prev2: Long, n: Int, interval: Long, vsync: Long): LongArray
    @JvmStatic private external fun nativeParseCpuList(text: String): String
    @JvmStatic private external fun nativeParseMmStat(text: String): LongArray
    @JvmStatic private external fun nativeParseMemInfo(text: String): String
    @JvmStatic private external fun nativeParseRes(text: String): Long
    @JvmStatic private external fun nativeUidFromUser(text: String): Int
    @JvmStatic private external fun nativeParseTopProcess(text: String): String
    @JvmStatic private external fun nativeParseTopThread(text: String): String
    @JvmStatic private external fun nativeBracketSelected(text: String): String
    @JvmStatic private external fun nativeSelectorOptions(text: String): String
    @JvmStatic private external fun nativeWriteOk(requested: String, readBack: String, hasReadBack: Boolean, selector: Boolean): Boolean
    @JvmStatic private external fun nativeSnapDown(target: Long, steps: LongArray): Long
    @JvmStatic private external fun nativeSnapUp(target: Long, steps: LongArray): Long
    @JvmStatic private external fun nativePresetLimits(preset: String, hwMin: Long, hwMax: Long, steps: LongArray): LongArray
    @JvmStatic private external fun nativeToMilliAmp(raw: Long): Int
    @JvmStatic private external fun nativeZramRatio(orig: Long, compr: Long): Double
    @JvmStatic private external fun nativeKhzOf(text: String): Long
    @JvmStatic private external fun nativeParseTimeStats(text: String): String
    @JvmStatic private external fun nativeParseGfxinfo(text: String): LongArray
    @JvmStatic private external fun nativeExpandHistogram(text: String): String
    @JvmStatic private external fun nativeParseCensus(text: String): String
    @JvmStatic private external fun nativeParseSuspended(text: String): String
    @JvmStatic private external fun nativeParseCompileStatus(text: String): String
    @JvmStatic private external fun nativeBatteryEnergy(
        counterNwh: Long, levelPercent: Int, energyFullDesignUwh: Long,
        chargeFullDesignUah: Long, chargeFullUah: Long, nominalVoltageV: Float,
    ): LongArray
    @JvmStatic private external fun nativeStabilityScore(stdFps: Float, jankRatePct: Float): Float
    @JvmStatic private external fun nativeFramesCsv(present: LongArray, boundaryBits: LongArray): String
}
