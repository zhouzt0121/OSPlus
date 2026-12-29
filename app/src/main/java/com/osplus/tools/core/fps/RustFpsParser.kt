package com.osplus.tools.core.fps

/**
 * JNI 边界：FPS 的确定性文本解析/图层排名由 Rust 执行。
 * JVM 单测没有 Android .so 时返回 null，由 [SurfaceFlingerParsers] 使用 Kotlin 回退。
 */
internal object RustFpsParser {
    private val nativeLoaded: Boolean = runCatching {
        System.loadLibrary("osplus_fps_core")
    }.isSuccess

    fun parseLatency(text: String): SurfaceFlingerParsers.Latency? {
        val values = callNative { nativeParseLatency(text) } ?: return null
        return decodeLatency(values)
    }

    fun parseLayerList(text: String): List<String>? =
        callNative { nativeParseLayerList(text) }?.let(::decodeLines)

    fun rankLayers(names: List<String>, pkg: String, limit: Int): List<String>? {
        // Let the original Kotlin implementation preserve its exception behavior for invalid limits.
        if (limit < 0) return null
        val joinedNames = names.joinToString("\n")
        return callNative { nativeRankLayers(joinedNames, pkg, limit) }?.let(::decodeLines)
    }

    fun parseFocus(text: String): SurfaceFlingerParsers.Focus? {
        val encoded = callNative { nativeParseFocus(text) } ?: return null
        val separator = encoded.indexOf('\n')
        if (separator <= 0) return null
        val pkg = encoded.substring(0, separator)
        val component = encoded.substring(separator + 1).takeIf { it.isNotEmpty() }
        return SurfaceFlingerParsers.Focus(pkg, component)
    }

    private inline fun <T> callNative(block: () -> T): T? {
        if (!nativeLoaded) return null
        return runCatching(block).getOrNull()
    }

    private fun decodeLines(encoded: String): List<String> =
        encoded.lineSequence().filter { it.isNotEmpty() }.toList()

    private fun decodeLatency(values: LongArray): SurfaceFlingerParsers.Latency? {
        // ABI: [period, rows, pendingRows, supported(0|1), frameCount, presentNs...]
        if (values.size < LATENCY_HEADER_SIZE) return null
        val frameCount = values[4]
        if (values[3] !in 0L..1L || values[1] !in 0L..Int.MAX_VALUE.toLong() ||
            values[2] !in 0L..Int.MAX_VALUE.toLong() || frameCount < 0L ||
            frameCount != values.size.toLong() - LATENCY_HEADER_SIZE
        ) return null

        return SurfaceFlingerParsers.Latency(
            vsyncPeriodNs = values[0],
            presentNs = values.copyOfRange(LATENCY_HEADER_SIZE, values.size),
            rows = values[1].toInt(),
            pendingRows = values[2].toInt(),
            supported = values[3] == 1L,
        )
    }

    @JvmStatic
    private external fun nativeParseLatency(text: String): LongArray

    @JvmStatic
    private external fun nativeParseLayerList(text: String): String

    @JvmStatic
    private external fun nativeRankLayers(names: String, pkg: String, limit: Int): String

    @JvmStatic
    private external fun nativeParseFocus(text: String): String

    private const val LATENCY_HEADER_SIZE = 5
}
