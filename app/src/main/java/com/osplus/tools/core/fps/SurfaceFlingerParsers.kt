package com.osplus.tools.core.fps

/**
 * 解析 `dumpsys SurfaceFlinger …` / `dumpsys gfxinfo …` / `dumpsys window` 的文本输出。
 *
 * **全部是纯函数**（不碰 Android API），单元测试直接喂真机样例文本。
 */
object SurfaceFlingerParsers {

    /** FrameTracker 对未 signal 的 fence 填 INT64_MAX（见 AOSP FrameTracker.cpp `advanceFrame`） */
    const val PENDING = Long.MAX_VALUE

    // ------------------------------------------------------------------
    // dumpsys SurfaceFlinger --latency <layer>
    // ------------------------------------------------------------------

    /**
     * `--latency` 的解析结果。
     *
     * @property vsyncPeriodNs 第一行：当前（pacesetter）显示的 vsync 周期；LTPO 下会随刷新率变化
     * @property presentNs     有效帧的 **actualPresentTime**（升序、去重），即屏幕真正换上这一帧的时刻
     * @property rows          原始数据行数（含 0 行与 pending 行），用于判断缓冲是否已满
     * @property pendingRows   present fence 尚未 signal 的行数（INT64_MAX）
     * @property supported     第一行能否解析为数字。不能 = 该 ROM 不认 `--latency`（会吐整份 dumpsys）
     */
    data class Latency(
        val vsyncPeriodNs: Long,
        val presentNs: LongArray,
        val rows: Int,
        val pendingRows: Int,
        val supported: Boolean,
    ) {
        val validFrames: Int get() = presentNs.size
        val headerOnly: Boolean get() = supported && rows == 0
    }

    /**
     * 解析 `dumpsys SurfaceFlinger --latency <layer>`。
     *
     * 格式（AOSP `SurfaceFlinger::dumpStats` + `FrameTracker::dumpStats` / `Layer::dumpFrameStats`）：
     * ```
     * 8333333                                   ← vsync 周期 ns
     * desiredPresent \t actualPresent \t frameReady   ← 每帧一行（旧版固定 127 行，新版 FrameTimeline 可变）
     * ```
     * - 全 0 行：环形缓冲里还没用过的槽位（或 `--latency-clear` 之后）→ 丢弃
     * - `actualPresent == INT64_MAX`：present fence 还没 signal（最新的 1~2 帧）→ 丢弃，下一轮再取
     * - 层名不存在时只有第一行（「11111111」那种只回一个数字的情况就是这个）
     */
    fun parseLatency(text: String): Latency =
        RustFpsParser.parseLatency(text) ?: parseLatencyKotlin(text)

    /** JVM 单测与原生库不可用时的等价回退实现。 */
    private fun parseLatencyKotlin(text: String): Latency {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return Latency(0, LongArray(0), 0, 0, supported = false)
        val period = lines[0].toLongOrNull()
            ?: return Latency(0, LongArray(0), 0, 0, supported = false)
        var rows = 0
        var pending = 0
        val out = ArrayList<Long>(lines.size)
        for (i in 1 until lines.size) {
            val cols = lines[i].split('\t', ' ').filter { it.isNotEmpty() }
            if (cols.size < 3) continue
            val desired = cols[0].toLongOrNull() ?: continue
            val actual = cols[1].toLongOrNull() ?: continue
            val ready = cols[2].toLongOrNull() ?: continue
            rows++
            if (actual == PENDING || desired == PENDING || ready == PENDING) {
                pending++
                continue
            }
            if (actual <= 0L) continue // 未使用槽位 / 被 clear 的记录
            out += actual
        }
        out.sort()
        // 同一 present 时间戳只算一帧（同一 vsync 不可能换两帧）
        val dedup = LongArray(out.size)
        var n = 0
        for (v in out) {
            if (n == 0 || v - dedup[n - 1] >= MIN_DISTINCT_PRESENT_NS) dedup[n++] = v
        }
        return Latency(period, dedup.copyOf(n), rows, pending, supported = true)
    }

    /** 两个 present 时间戳小于这个间隔视为同一帧（重复记录）。165Hz 的 vsync ≈ 6.06ms，取 2ms 安全 */
    const val MIN_DISTINCT_PRESENT_NS = 2_000_000L

    // ------------------------------------------------------------------
    // dumpsys SurfaceFlinger --list
    // ------------------------------------------------------------------

    private val REQUESTED_STATE = Regex("""RequestedLayerState\{(.*?#\d+)(?=[\s}])""")

    /**
     * 把 `--list` 的每一行还原成**真实层名**（`--latency` 要求精确匹配 `Layer::getName()`）。
     *
     * - Android ≤ 14：每行就是层名，例如 `SurfaceView[com.foo/com.foo.Main](BLAST)#123`
     * - Android 15+：每行是 `RequestedLayerState{<name> parentId=… z=…}`（AOSP
     *   `RequestedLayerState::getDebugString`），层名 = `{` 之后到 `#<id>` 为止。
     *   层名本身可能含空格（`b806cd2 SurfaceView[…](BLAST)#829`），所以不能按空格切。
     */
    fun parseLayerList(text: String): List<String> =
        RustFpsParser.parseLayerList(text) ?: parseLayerListKotlin(text)

    private fun parseLayerListKotlin(text: String): List<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
            if (line.startsWith("RequestedLayerState{")) {
                REQUESTED_STATE.find(line)?.groupValues?.get(1)?.trim()
            } else {
                line
            }
        }.distinct().toList()

    private val HEX_PREFIX = Regex("""^[0-9a-f]{5,8} """)

    /** 明确不承载 buffer 的容器 / 辅助层 */
    private val EXCLUDED_MARKERS = listOf(
        "Background for", "Bounds for", "ActivityRecordInputSink", "ActivityRecord{",
        "InputSink", "Splash Screen", "Snapshot", "Task=", "WindowToken", "Dim Layer",
        "animation-leash", "Surface(name=", "Letterbox", "Input Consumer",
    )

    /**
     * 为前台包挑选候选层，按可能性从高到低返回（最多 [limit] 个）。
     *
     * 只是**排序启发式**：最终由采样器对前几名各跑一次 `--latency`，按「最近一段的有效帧数」
     * 选定（游戏 / 视频常同时有 SurfaceView 与 Activity 两个层，帧率可以完全不同）。
     *
     * - `SurfaceView[…](BLAST)`：游戏、视频的真正渲染层（Android 12+） → 最高
     * - `SurfaceView - pkg/act#0` / `SurfaceView[pkg/act]`：旧版本的 SurfaceView 层
     * - `pkg/act#N`（无十六进制前缀）：ViewRootImpl 的 BLAST buffer 层（普通 View/Compose 应用）
     * - `54dfae7 pkg/act#N`：WindowManager 的窗口容器，没有 buffer → 降权
     *   （但 Android 15 的 SurfaceView 层也带十六进制前缀，所以 SurfaceView 不降权）
     */
    fun rankLayers(names: List<String>, pkg: String, limit: Int = 4): List<String> {
        RustFpsParser.rankLayers(names, pkg, limit)?.let { return it }
        return rankLayersKotlin(names, pkg, limit)
    }

    private fun rankLayersKotlin(names: List<String>, pkg: String, limit: Int): List<String> {
        if (pkg.isBlank()) return emptyList()
        return names.asSequence()
            .filter { it.contains(pkg) }
            .filter { n -> EXCLUDED_MARKERS.none { n.contains(it) } }
            .map { it to scoreLayer(it) }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinct()
            .take(limit)
            .toList()
    }

    internal fun scoreLayer(name: String): Int {
        var s = 0
        val isSv = name.contains("SurfaceView")
        val blast = name.contains("(BLAST)")
        if (isSv && blast) s += 300 else if (isSv) s += 200 else s += 100
        if (blast && !isSv) s += 20
        if (!isSv && HEX_PREFIX.containsMatchIn(name)) s -= 150
        if (name.contains('/')) s += 10
        return s
    }

    /** 层名放进单引号里的 shell 安全写法 */
    fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    // ------------------------------------------------------------------
    // dumpsys window：前台焦点
    // ------------------------------------------------------------------

    data class Focus(val pkg: String, val component: String?)

    private val FOCUS_WINDOW = Regex("""mCurrentFocus=Window\{\S+ u\d+ ([^\s/}]+)(/[^\s}]+)?\}""")
    private val FOCUS_APP = Regex("""mFocusedApp=.*?\s([a-zA-Z][\w.]*)/([\w.$]+)""")

    /** 不是「应用」的焦点窗口：落到它们上时沿用上一次的前台包 */
    private val SYSTEM_WINDOWS = setOf("NotificationShade", "StatusBar", "NavigationBar", "InputMethod", "PopupWindow")

    /**
     * 从 `dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'` 里取前台包。
     *
     * 优先 `mCurrentFocus`（真正拿焦点的窗口）。实测 `topResumedActivity` 在分屏 / 多显示时
     * 可能同时出现多个，取第一个并不可靠（见 docs/FPS-v2.md 引用）。
     */
    fun parseFocus(text: String): Focus? =
        RustFpsParser.parseFocus(text) ?: parseFocusKotlin(text)

    private fun parseFocusKotlin(text: String): Focus? {
        FOCUS_WINDOW.find(text)?.let { m ->
            val first = m.groupValues[1]
            val comp = m.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }
            if (comp != null && first.contains('.')) return Focus(first, first + comp)
        }
        FOCUS_APP.find(text)?.let { m ->
            val pkg = m.groupValues[1]
            if (pkg.contains('.') && pkg !in SYSTEM_WINDOWS) return Focus(pkg, "$pkg/${m.groupValues[2]}")
        }
        return null
    }

    // ------------------------------------------------------------------
    // dumpsys SurfaceFlinger --timestats -dump
    // ------------------------------------------------------------------

    data class TimeStatsLayer(
        val layerName: String,
        val totalFrames: Int,
        val averageFps: Float,
        val displayRefreshHz: Int,
        /** present2present 直方图：桶（ms，lower_bound 归桶 → 桶值 ≥ 实际间隔）→ 帧数 */
        val presentToPresent: Map<Int, Int>,
    )

    private val KV = Regex("""^\s*(\w+)\s*=\s*(.*)$""")

    /** 解析 TimeStats 的逐层段落（AOSP `TimeStatsHelper::TimeStatsLayer::toString`） */
    fun parseTimeStats(text: String): List<TimeStatsLayer> {
        RustCore.parseTimeStats(text)?.let { lines ->
            return lines.mapNotNull { decodeTimeStatsLine(it) }
        }
        return parseTimeStatsKotlin(text)
    }

    /** Decode one JNI line: name\\ttotal\\tavg\\trefresh\\thist */
    private fun decodeTimeStatsLine(line: String): TimeStatsLayer? {
        val parts = line.split('\t')
        if (parts.size < 4) return null
        val name = parts[0]
        val total = parts[1].toIntOrNull() ?: return null
        val avg = parts[2].toFloatOrNull() ?: return null
        val refresh = parts[3].toIntOrNull() ?: return null
        val hist = if (parts.size >= 5) parseHistogram(parts[4].replace(',', ' ')) else emptyMap()
        return TimeStatsLayer(name, total, avg, refresh, hist)
    }

    private fun parseTimeStatsKotlin(text: String): List<TimeStatsLayer> {
        val out = ArrayList<TimeStatsLayer>()
        var name: String? = null
        var total = 0
        var avg = 0f
        var refresh = 0
        var p2p: Map<Int, Int> = emptyMap()
        var expectP2P = false
        var lastRefresh = 0
        fun flush() {
            val n = name ?: return
            out += TimeStatsLayer(n, total, avg, refresh, p2p)
            name = null; total = 0; avg = 0f; p2p = emptyMap()
        }
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (expectP2P) {
                expectP2P = false
                p2p = parseHistogram(line)
                continue
            }
            if (line.startsWith("present2present histogram")) { expectP2P = true; continue }
            val m = KV.find(line) ?: continue
            val (k, v) = m.destructured
            when (k) {
                "displayRefreshRate" -> lastRefresh = v.substringBefore(' ').toIntOrNull() ?: 0
                "layerName" -> { flush(); name = v.trim(); refresh = lastRefresh }
                "totalFrames" -> if (name != null) total = v.trim().toIntOrNull() ?: 0
                "averageFPS" -> if (name != null) avg = v.trim().toFloatOrNull() ?: 0f
            }
        }
        flush()
        return out
    }

    internal fun parseHistogram(line: String): Map<Int, Int> =
        line.split(' ').mapNotNull { tok ->
            val ms = tok.substringBefore("ms=", "").toIntOrNull() ?: return@mapNotNull null
            val c = tok.substringAfter("ms=", "").toIntOrNull() ?: return@mapNotNull null
            if (c > 0) ms to c else null
        }.toMap()

    /** 在 TimeStats 层里挑前台包的渲染层：先 SurfaceView，其次帧数最多（与 AOSP 按 totalFrames 排序一致） */
    fun pickTimeStatsLayer(layers: List<TimeStatsLayer>, pkg: String): TimeStatsLayer? =
        layers.filter { it.layerName.contains(pkg) && it.totalFrames > 0 }
            .maxWithOrNull(compareBy<TimeStatsLayer> { it.totalFrames }.thenBy { if (it.layerName.contains("SurfaceView")) 1 else 0 })

    // ------------------------------------------------------------------
    // dumpsys gfxinfo <pkg> framestats
    // ------------------------------------------------------------------

    data class GfxFrame(val vsyncId: Long, val presentNs: Long)

    /**
     * 解析 `dumpsys gfxinfo <pkg> framestats` 的 PROFILEDATA CSV（可能有多个窗口段）。
     *
     * 按表头**列名**取值（不同 Android 版本列数不同）。帧时间戳优先用 `DisplayPresentTime`
     * （Android 12+ 才有，且常为 0），否则用 `FrameCompleted`。`Flags != 0` 的帧（窗口重建 /
     * 测量帧等）按官方文档建议跳过。
     */
    fun parseGfxinfoFramestats(text: String): List<GfxFrame> {
        RustCore.parseGfxinfo(text)?.let { arr ->
            if (arr.isEmpty()) return emptyList()
            val count = arr[0].toInt()
            if (count < 0 || arr.size != 1 + count * 2) return parseGfxinfoFramestatsKotlin(text)
            return List(count) { i ->
                GfxFrame(arr[1 + i * 2], arr[2 + i * 2])
            }
        }
        return parseGfxinfoFramestatsKotlin(text)
    }

    private fun parseGfxinfoFramestatsKotlin(text: String): List<GfxFrame> {
        val out = ArrayList<GfxFrame>()
        var header: Map<String, Int>? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("---PROFILEDATA---")) { header = null; continue }
            if (line.startsWith("Flags,")) {
                header = line.split(',').mapIndexed { i, s -> s.trim() to i }.toMap()
                continue
            }
            val h = header ?: continue
            if (line.isEmpty() || !line[0].isDigit()) continue
            val c = line.split(',')
            fun col(name: String): Long? = h[name]?.let { c.getOrNull(it)?.trim()?.toLongOrNull() }
            if ((col("Flags") ?: 1L) != 0L) continue
            val vsync = col("IntendedVsync") ?: continue
            val present = col("DisplayPresentTime")?.takeIf { it > 0L } ?: col("FrameCompleted") ?: continue
            if (present <= 0L) continue
            out += GfxFrame(vsync, present)
        }
        return out.distinctBy { it.vsyncId }.sortedBy { it.presentNs }
    }

    // ------------------------------------------------------------------
    // 刷新率
    // ------------------------------------------------------------------

    /** vsync 周期（ns）→ 刷新率（Hz）；周期不合理返回 -1 */
    fun refreshHz(vsyncNs: Long): Float =
        RustCore.refreshHz(vsyncNs) ?: if (vsyncNs in 4_000_000L..1_100_000_000L) 1e9f / vsyncNs else -1f
}
