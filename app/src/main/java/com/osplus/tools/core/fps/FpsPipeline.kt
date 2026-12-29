package com.osplus.tools.core.fps

import android.util.Log
import com.osplus.tools.core.FpsRecorder
import com.osplus.tools.core.RootShellSession
import com.osplus.tools.core.Shell
import com.osplus.tools.core.SysFpsDataSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * FPS v2 采样管线：**前台应用**的逐帧时间线 → 每秒指标。进程级单例，跑在自己的 IO 协程里，
 * 不依赖 Activity / ViewModel 存活（主线程零工作）。
 *
 * ## 每轮做什么（一轮 = 一条脚本 = 常驻 su 里一次往返）
 *
 * ```
 * @@OSP:FOCUS@@   dumpsys window displays | grep mCurrentFocus/mFocusedApp   （约每 2 s）
 * @@OSP:LIST@@    dumpsys SurfaceFlinger --list | grep -F <pkg>              （换包 / 每 5 s 校验）
 * @@OSP:LAT:i@@   dumpsys SurfaceFlinger --latency '<层名>'                  （每轮；探测时对前 4 个候选各一次）
 * ```
 *
 * ## 数据源降级
 *
 * SF_LATENCY（逐帧）→ SF_TIMESTATS（直方图）→ GFXINFO（仅 HWUI）→ DRM（整屏）→ CHOREOGRAPHER（本应用）。
 * 每条 [FpsSecond] 都带 [FpsSource]。
 *
 * ## 去重与连续性
 *
 * `--latency` 每次返回最近一批帧（旧版固定 127 行；Android 16+ 打开 `deprecate_frame_tracker`
 * 后改由 FrameTimeline 生成，只保留最近 64 个**合成帧**，120Hz 下约 0.53 s）。
 * 只接收比上轮更新的时间戳；若本批里**看不到上轮最后一帧**，说明中间可能有帧被挤出缓冲，
 * 边界那一段不当作帧耗时（否则会凭空造出一次卡顿），并把轮询间隔缩到 250 ms。
 */
object FpsPipeline {

    private const val TAG = "OSPlusFpsV2"

    enum class Status { STOPPED, DETECTING, ACTIVE, IDLE, FALLBACK, UNAVAILABLE }

    /** 界面实时显示用的状态（见 docs/FPS-v2.md「UI 接线」） */
    data class LiveState(
        val running: Boolean = false,
        val status: Status = Status.STOPPED,
        val source: FpsSource = FpsSource.NONE,
        val pkg: String? = null,
        val layer: String? = null,
        /** 当前刷新率（Hz，来自 `--latency` 第一行的 vsync 周期；LTPO 下会变） */
        val refreshHz: Float = -1f,
        /** 最近一个落定的秒（约滞后 1~1.5 s） */
        val latest: FpsSecond? = null,
        val pollIntervalMs: Long = 0L,
        /** 本次运行中检测到的缓冲溢出次数（> 0 说明有帧没取到，已自动加快轮询） */
        val overruns: Int = 0,
        /** 人能看懂的一句话（为什么降级 / 在探测什么） */
        val detail: String = "",
        /** 正在录制会话（引擎在累计会话汇总与原始帧） */
        val capturing: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val holds = ConcurrentHashMap.newKeySet<String>()
    private var job: Job? = null

    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    /** 每落定一秒回调一次（录制控制器用来落库）。在采样协程（IO）上调用 */
    @Volatile
    var secondListener: ((FpsSecond) -> Unit)? = null

    /** 原始帧分块回调（录制中约每 10 s 一块）：firstPresentNs, blob, frameCount */
    @Volatile
    var chunkListener: ((Long, ByteArray, Int) -> Unit)? = null

    /** 无 root 时用于归一化的刷新率（由 ViewModel 从 Display 读取） */
    @Volatile
    var fallbackRefreshHz: Float = 60f

    // ---------------- 引擎与捕获 ----------------

    private val engineLock = Mutex()
    private var engine = newEngine()
    private var capturing = false
    private var lastChunkAtNs = 0L

    private fun newEngine(seedLast: Long = -1L) =
        FrameTimelineEngine(System.nanoTime(), System.currentTimeMillis()).also {
            if (seedLast > 0) it.ingest(longArrayOf(seedLast), 0L, true) // 只用于跨引擎去重
        }

    // ---------------- 探测状态（只在采样协程里读写） ----------------

    private var mode = FpsSource.SF_LATENCY
    private var pkg: String? = null
    private var layer: String? = null
    private var candidates: List<String> = emptyList()
    private var probeRounds = 0
    private var listMisses = 0
    private var pollCount = 0L
    private var nextListAt = 0L
    private var lastNewFrameAtNs = 0L
    private var vsyncNs = 0L
    private var intervalMs = 500L
    private var overruns = 0
    private var calmPolls = 0
    private var sfUnavailableForPkg: String? = null
    private var timestatsEnabled = false
    private var lastTimestatsWindowNs = 0L
    private var detail = ""

    // ---------------- 生命周期 ----------------

    /**
     * 声明 / 撤销一个「需要帧率」的理由（`record` / `ui` / `overlay` …）。
     * 有任意理由就运行，全部撤销后停止并释放常驻 su。
     */
    fun hold(reason: String, on: Boolean) {
        val changed = if (on) holds.add(reason) else holds.remove(reason)
        if (!changed) return
        if (holds.isNotEmpty()) start() else stop()
    }

    @Synchronized
    private fun start() {
        if (job?.isActive == true) return
        resetDetection(keepPkg = false)
        _state.value = _state.value.copy(running = true, status = Status.DETECTING)
        job = scope.launch {
            while (isActive) {
                val t0 = System.nanoTime()
                runCatching { pollOnce() }.onFailure { Log.w(TAG, "本轮帧率采样失败", it) }
                val cost = (System.nanoTime() - t0) / 1_000_000L
                delay((intervalMs - cost).coerceAtLeast(50L))
            }
        }
    }

    @Synchronized
    private fun stop() {
        job?.cancel()
        job = null
        scope.launch {
            if (timestatsEnabled) {
                runScript("dumpsys SurfaceFlinger --timestats -disable >/dev/null 2>&1")
                timestatsEnabled = false
            }
            RootShellSession.close()
        }
        _state.value = LiveState(capturing = capturing)
    }

    /**
     * 开始捕获一次录制会话：换一个新引擎（锚定此刻），开始累计会话汇总与原始帧。
     * 由 [com.osplus.tools.core.FpsRecordingController] 在**会话建好之后**调用。
     */
    suspend fun beginCapture() = engineLock.withLock {
        engine = newEngine(engine.lastIngestedPresentNs)
        engine.markDiscontinuity()
        capturing = true
        lastChunkAtNs = System.nanoTime()
        _state.value = _state.value.copy(capturing = true)
    }

    /**
     * 结束捕获：把剩余的秒全部吐出（经 [secondListener]），最后一块原始帧经 [chunkListener]，
     * 返回会话汇总。
     */
    suspend fun endCapture(): FrameSessionSummary = engineLock.withLock {
        val tail = engine.finish(System.nanoTime())
        tail.forEach { emit(it) }
        flushChunk(force = true)
        val summary = engine.summary()
        capturing = false
        engine = newEngine(engine.lastIngestedPresentNs)
        _state.value = _state.value.copy(capturing = false)
        summary
    }

    // ---------------- 一轮采样 ----------------

    private suspend fun pollOnce() {
        pollCount++
        val nowNs0 = System.nanoTime()
        val needFocus = pkg == null || pollCount % FOCUS_EVERY == 0L
        val curPkg = pkg

        // 1) 组脚本
        val script = StringBuilder()
        if (needFocus) {
            section(script, "FOCUS")
            script.append("{ dumpsys window displays 2>/dev/null | grep -m2 -E 'mCurrentFocus|mFocusedApp'; } || ")
            script.append("dumpsys window 2>/dev/null | grep -m2 -E 'mCurrentFocus|mFocusedApp'\n")
        }
        val probing = mode == FpsSource.SF_LATENCY && layer == null && candidates.isNotEmpty()
        val wantList = mode == FpsSource.SF_LATENCY && curPkg != null &&
            ((layer == null && candidates.isEmpty()) || pollCount >= nextListAt)
        if (wantList) {
            section(script, "LIST")
            script.append("dumpsys SurfaceFlinger --list 2>/dev/null | grep -F ")
                .append(SurfaceFlingerParsers.shellQuote(curPkg!!)).append('\n')
        }
        val latTargets: List<String> = when {
            mode != FpsSource.SF_LATENCY -> emptyList()
            probing -> candidates
            layer != null -> listOf(layer!!)
            else -> emptyList()
        }
        latTargets.forEachIndexed { i, l ->
            section(script, "LAT:$i")
            script.append("dumpsys SurfaceFlinger --latency ").append(SurfaceFlingerParsers.shellQuote(l)).append(" 2>/dev/null\n")
        }
        if (latTargets.isEmpty()) {
            section(script, "VSYNC")
            script.append("dumpsys SurfaceFlinger --latency 2>/dev/null\n")
        }
        if (mode == FpsSource.SF_TIMESTATS && curPkg != null) {
            section(script, "TS")
            if (!timestatsEnabled) script.append("dumpsys SurfaceFlinger --timestats -enable >/dev/null 2>&1; ")
            script.append("dumpsys SurfaceFlinger --timestats -dump -clear -maxlayers 16 2>/dev/null\n")
        }
        if (mode == FpsSource.GFXINFO && curPkg != null) {
            section(script, "GFX")
            script.append("dumpsys gfxinfo ").append(SurfaceFlingerParsers.shellQuote(curPkg)).append(" framestats 2>/dev/null\n")
        }

        // 2) 执行（常驻 su；不可用则退回一次性 su -c）
        val out = runScript(script.toString())
        val sections = splitSections(out)
        val nowNs = System.nanoTime()

        // 3) 前台
        sections["FOCUS"]?.let { SurfaceFlingerParsers.parseFocus(it) }?.let { f ->
            if (f.pkg != pkg) onPackageChanged(f.pkg)
        }

        // 4) vsync
        (sections["LAT:0"] ?: sections["VSYNC"])?.lineSequence()?.firstOrNull { it.isNotBlank() }
            ?.trim()?.toLongOrNull()?.let { if (it > 0) vsyncNs = it }
        if (vsyncNs <= 0L && fallbackRefreshHz > 0f) vsyncNs = (1e9f / fallbackRefreshHz).toLong()

        // 5) 按模式处理
        when (mode) {
            FpsSource.SF_LATENCY -> handleSf(sections, wantList, latTargets, probing, nowNs)
            FpsSource.SF_TIMESTATS -> handleTimeStats(sections["TS"], nowNs)
            FpsSource.GFXINFO -> handleGfx(sections["GFX"], nowNs)
            FpsSource.DRM -> handleDrm(nowNs)
            else -> handleChoreographer(nowNs)
        }

        // 6) 落定的秒
        engineLock.withLock {
            engine.source = mode; engine.pkg = pkg; engine.layer = layer
            engine.flush(nowNs, settleNs = (intervalMs + SETTLE_EXTRA_MS) * 1_000_000L).forEach { emit(it) }
            flushChunk(force = false)
        }
        publish()
        if (BuildDebug.verbose) Log.v(TAG, "poll ${(System.nanoTime() - nowNs0) / 1_000_000}ms mode=$mode layer=$layer")
    }

    private suspend fun handleSf(
        sections: Map<String, String>,
        listed: Boolean,
        targets: List<String>,
        probing: Boolean,
        nowNs: Long,
    ) {
        val curPkg = pkg ?: run { detail = "正在识别前台应用"; return }
        if (listed) {
            val names = SurfaceFlingerParsers.parseLayerList(sections["LIST"].orEmpty())
            val ranked = SurfaceFlingerParsers.rankLayers(names, curPkg)
            nextListAt = pollCount + LIST_EVERY
            if (layer != null && layer !in names) {
                // 层被销毁重建（#id 变了）：重新探测
                engineLock.withLock { engine.markDiscontinuity() }
                layer = null
            }
            if (layer == null) {
                candidates = ranked
                probeRounds = 0
                if (ranked.isEmpty()) {
                    listMisses++
                    detail = "$curPkg 没有可用的图层"
                    if (listMisses >= 3) tryFallbackFromSf("列表里找不到 $curPkg 的渲染层")
                } else listMisses = 0
            } else if ((nowNs - lastNewFrameAtNs) > STALE_LAYER_NS && ranked.size > 1) {
                // 当前层很久没有新帧，但同包还有别的层（例如视频切到了 SurfaceView）：重探
                candidates = ranked; layer = null; probeRounds = 0
            }
            if (probing.not() && layer == null) return // 下一轮再对候选跑 --latency
        }
        if (targets.isEmpty()) return

        val parsed = targets.indices.map { i -> SurfaceFlingerParsers.parseLatency(sections["LAT:$i"].orEmpty()) }
        if (parsed.all { !it.supported }) {
            tryFallbackFromSf("--latency 无输出（无 root 或 ROM 不支持）")
            return
        }
        if (probing) {
            // 选最近 1.5 s 内有效帧最多的候选
            val recentFrom = nowNs - 1_500_000_000L
            val scores = parsed.map { p -> p.presentNs.count { it > recentFrom } }
            val best = scores.indices.maxByOrNull { scores[it] } ?: return
            if (scores[best] > 0) {
                layer = targets[best]
                candidates = emptyList()
                engineLock.withLock { engine.markDiscontinuity() }
                ingestSf(parsed[best], nowNs)
                detail = "已锁定图层"
            } else {
                probeRounds++
                detail = "等待 $curPkg 出帧"
                if (probeRounds >= PROBE_ROUNDS) {
                    if (parsed.all { it.headerOnly }) {
                        // 所有候选都只回一行周期：要么静止，要么该 ROM 的 --latency 取不到这个层
                        if (probeTimeStatsHasFrames(curPkg)) {
                            tryFallbackFromSf("--latency 只返回刷新周期（Android 15+ 已知现象），改用 TimeStats")
                            return
                        }
                    }
                    // 应用多半静止：先锁定排名第一的候选，之后每 5 s 重新校验
                    layer = targets.first()
                    candidates = emptyList()
                    detail = "应用静止"
                }
            }
            return
        }
        ingestSf(parsed[0], nowNs)
    }

    private suspend fun ingestSf(p: SurfaceFlingerParsers.Latency, nowNs: Long, src: FpsSource = FpsSource.SF_LATENCY) {
        if (p.vsyncPeriodNs > 0) vsyncNs = p.vsyncPeriodNs
        val frames = p.presentNs
        engineLock.withLock {
            val last = engine.lastIngestedPresentNs
            val fresh = frames.count { it > last }
            if (fresh == 0) return@withLock
            val continuous = last > 0 && frames.any { abs(it - last) < SurfaceFlingerParsers.MIN_DISTINCT_PRESENT_NS }
            if (last > 0 && !continuous) {
                val firstNew = frames.first { it > last }
                if (firstNew - last < FrameMath.IDLE_GAP_NS) onOverrun()
            } else calm()
            engine.source = src; engine.pkg = pkg; engine.layer = if (src == FpsSource.SF_LATENCY) layer else null
            engine.ingest(frames, vsyncNs, continuous)
            lastNewFrameAtNs = nowNs
        }
    }

    private suspend fun probeTimeStatsHasFrames(pkg: String): Boolean {
        val out = runScript(
            "dumpsys SurfaceFlinger --timestats -enable -clear >/dev/null 2>&1; sleep 0.5; " +
                "dumpsys SurfaceFlinger --timestats -dump -maxlayers 16 2>/dev/null",
        )
        timestatsEnabled = true
        val l = SurfaceFlingerParsers.pickTimeStatsLayer(SurfaceFlingerParsers.parseTimeStats(out), pkg)
        if (l == null) {
            runScript("dumpsys SurfaceFlinger --timestats -disable >/dev/null 2>&1")
            timestatsEnabled = false
        }
        return l != null
    }

    private suspend fun tryFallbackFromSf(reason: String) {
        sfUnavailableForPkg = pkg
        detail = reason
        mode = FpsSource.SF_TIMESTATS
        intervalMs = 1000L
        lastTimestatsWindowNs = 0L
        engineLock.withLock { engine.markDiscontinuity() }
        Log.i(TAG, "SF 逐帧不可用：$reason → TimeStats")
    }

    private suspend fun handleTimeStats(text: String?, nowNs: Long) {
        val curPkg = pkg ?: return
        if (text.isNullOrBlank()) { nextFallback("TimeStats 无输出"); return }
        val wasEnabled = timestatsEnabled
        timestatsEnabled = true
        val layers = SurfaceFlingerParsers.parseTimeStats(text)
        if (layers.isEmpty() && !text.contains("TimeStats")) { nextFallback("ROM 不支持 TimeStats"); return }
        val prevWindow = lastTimestatsWindowNs
        lastTimestatsWindowNs = nowNs
        if (!wasEnabled || prevWindow == 0L) return // 第一轮只是开启 + 清零
        val l = SurfaceFlingerParsers.pickTimeStatsLayer(layers, curPkg)
        val windowNs = nowNs - prevWindow
        if (l == null) {
            engineLock.withLock { engine.source = FpsSource.SF_TIMESTATS; engine.ingestWindow(nowNs, 0f, 0, vsyncNs, null) }
            return
        }
        layer = l.layerName
        if (l.displayRefreshHz > 0 && !FrameMath.usableVsync(vsyncNs)) vsyncNs = (1e9 / l.displayRefreshHz).toLong()
        val ft = expandHistogram(l.presentToPresent)
        val mean = FrameMath.mean(ft)
        val jank = ft.count { it * 1e6f > FrameMath.PERFDOG_JANK_NS && it > 2 * mean }
        val big = ft.count { it * 1e6f > FrameMath.PERFDOG_BIG_JANK_NS && it > 2 * mean }
        val fps = if (l.averageFps > 0f) l.averageFps.coerceAtMost(MAX_PLAUSIBLE_FPS) else l.totalFrames * 1e9f / windowNs
        engineLock.withLock {
            engine.source = FpsSource.SF_TIMESTATS; engine.pkg = pkg; engine.layer = layer
            engine.ingestWindow(nowNs, fps, l.totalFrames, vsyncNs, ft, jank, big)
        }
        lastNewFrameAtNs = nowNs
    }

    private suspend fun handleGfx(text: String?, nowNs: Long) {
        val frames = SurfaceFlingerParsers.parseGfxinfoFramestats(text.orEmpty())
        if (frames.isEmpty()) {
            if (nowNs - lastNewFrameAtNs > 3_000_000_000L) nextFallback("gfxinfo 没有帧（非 HWUI 应用？）")
            return
        }
        val p = SurfaceFlingerParsers.Latency(vsyncNs, frames.map { it.presentNs }.toLongArray(), frames.size, 0, true)
        ingestSf(p, nowNs, FpsSource.GFXINFO)
    }

    private suspend fun handleDrm(nowNs: Long) {
        val fps = runCatching { SysFpsDataSource.read() }.getOrNull()
        if (fps == null) { nextFallback("measured_fps 不可读"); return }
        engineLock.withLock {
            engine.source = FpsSource.DRM; engine.pkg = pkg; engine.layer = null
            engine.ingestWindow(nowNs, fps, fps.roundToInt(), vsyncNs, null)
        }
    }

    private suspend fun handleChoreographer(nowNs: Long) {
        if (!FpsRecorder.running) FpsRecorder.start()
        val s = FpsRecorder.sample.value
        val fps = s.fps.takeIf { it > 0f && it <= MAX_PLAUSIBLE_FPS } ?: 0f
        engineLock.withLock {
            engine.source = FpsSource.CHOREOGRAPHER; engine.pkg = "com.osplus.tools"; engine.layer = null
            engine.ingestWindow(nowNs, fps, s.totalFrames, vsyncNs, null, s.jankCount, s.bigJankCount)
        }
        // 每 30 s 回头试一次更好的源（例如刚授权 root）
        if (pollCount % 30L == 0L) { mode = FpsSource.SF_LATENCY; intervalMs = 500L; resetDetection(keepPkg = true) }
    }

    private suspend fun nextFallback(reason: String) {
        detail = reason
        val next = when (mode) {
            FpsSource.SF_TIMESTATS -> FpsSource.GFXINFO
            FpsSource.GFXINFO -> FpsSource.DRM
            else -> FpsSource.CHOREOGRAPHER
        }
        if (mode == FpsSource.SF_TIMESTATS && timestatsEnabled) {
            runScript("dumpsys SurfaceFlinger --timestats -disable >/dev/null 2>&1")
            timestatsEnabled = false
        }
        Log.i(TAG, "$mode 不可用（$reason）→ $next")
        mode = next
        intervalMs = if (next == FpsSource.GFXINFO) 500L else 1000L
        lastNewFrameAtNs = System.nanoTime()
        engineLock.withLock { engine.markDiscontinuity() }
    }

    private suspend fun onPackageChanged(newPkg: String) {
        pkg = newPkg
        layer = null
        candidates = emptyList()
        probeRounds = 0
        listMisses = 0
        nextListAt = 0L
        engineLock.withLock { engine.markDiscontinuity() }
        // 换了应用：重新从最好的源开始（上一个应用不支持 SF 不代表这个也不支持）
        if (mode != FpsSource.SF_LATENCY && sfUnavailableForPkg != newPkg) {
            if (timestatsEnabled) {
                runScript("dumpsys SurfaceFlinger --timestats -disable >/dev/null 2>&1"); timestatsEnabled = false
            }
            mode = FpsSource.SF_LATENCY
            intervalMs = 500L
        }
        detail = "切到 $newPkg，重新识别图层"
    }

    private fun onOverrun() {
        overruns++
        calmPolls = 0
        if (intervalMs > MIN_INTERVAL_MS) intervalMs = MIN_INTERVAL_MS
    }

    private fun calm() {
        if (intervalMs < DEFAULT_INTERVAL_MS && ++calmPolls > 40) { intervalMs = DEFAULT_INTERVAL_MS; calmPolls = 0 }
    }

    private fun resetDetection(keepPkg: Boolean) {
        if (!keepPkg) pkg = null
        layer = null; candidates = emptyList(); probeRounds = 0; listMisses = 0
        nextListAt = 0L; pollCount = 0L; overruns = 0; calmPolls = 0
        if (mode == FpsSource.SF_LATENCY) intervalMs = DEFAULT_INTERVAL_MS
        if (!keepPkg) { mode = FpsSource.SF_LATENCY; sfUnavailableForPkg = null; intervalMs = DEFAULT_INTERVAL_MS }
    }

    // ---------------- 输出 ----------------

    private val recent = ArrayDeque<FpsSecond>()

    private fun emit(s: FpsSecond) {
        synchronized(recent) {
            recent.addLast(s)
            while (recent.size > RECENT_CAP) recent.removeFirst()
        }
        _state.value = _state.value.copy(latest = s)
        runCatching { secondListener?.invoke(s) }.onFailure { Log.w(TAG, "secondListener 异常", it) }
    }

    /** 最近若干秒（实时图表用，最多 [RECENT_CAP] 条） */
    fun recentSeconds(): List<FpsSecond> = synchronized(recent) { recent.toList() }

    private fun flushChunk(force: Boolean) {
        if (!capturing) { engine.drainRawFrames(); return }
        val now = System.nanoTime()
        if (!force && engine.pendingRawFrames < CHUNK_FRAMES && now - lastChunkAtNs < CHUNK_NS) return
        lastChunkAtNs = now
        val (p, b) = engine.drainRawFrames()
        if (p.isEmpty()) return
        val blob = FrameBlobCodec.encode(p, b)
        runCatching { chunkListener?.invoke(p.first(), blob, p.size) }
    }

    private fun publish() {
        val latest = _state.value.latest
        val status = when {
            mode == FpsSource.CHOREOGRAPHER || mode == FpsSource.DRM -> Status.FALLBACK
            pkg == null || (mode == FpsSource.SF_LATENCY && layer == null) -> Status.DETECTING
            latest?.idle == true -> Status.IDLE
            else -> Status.ACTIVE
        }
        _state.value = _state.value.copy(
            running = true,
            status = status,
            source = mode,
            pkg = pkg,
            layer = layer,
            refreshHz = SurfaceFlingerParsers.refreshHz(vsyncNs),
            pollIntervalMs = intervalMs,
            overruns = overruns,
            detail = detail,
            capturing = capturing,
        )
    }

    // ---------------- 脚本工具 ----------------

    private fun section(sb: StringBuilder, tag: String) {
        sb.append("echo '").append(MARK).append(tag).append("@@'\n")
    }

    internal fun splitSections(out: String): Map<String, String> {
        val map = HashMap<String, StringBuilder>()
        var cur: StringBuilder? = null
        for (line in out.lineSequence()) {
            if (line.startsWith(MARK) && line.endsWith("@@")) {
                val tag = line.removePrefix(MARK).removeSuffix("@@")
                cur = StringBuilder().also { map[tag] = it }
            } else cur?.append(line)?.append('\n')
        }
        return map.mapValues { it.value.toString() }
    }

    private suspend fun runScript(script: String): String {
        if (RootShellSession.usable) {
            val r = RootShellSession.exec(script)
            if (r.success) return r.stdout
        }
        return Shell.run(script, root = true).stdout
    }

    private const val MARK = "@@OSP:"
    private const val FOCUS_EVERY = 4L
    private const val LIST_EVERY = 10L
    private const val PROBE_ROUNDS = 3
    private const val DEFAULT_INTERVAL_MS = 500L
    private const val MIN_INTERVAL_MS = 250L
    private const val SETTLE_EXTRA_MS = 400L
    private const val STALE_LAYER_NS = 4_000_000_000L
    private const val CHUNK_FRAMES = 1200
    private const val CHUNK_NS = 10_000_000_000L
    private const val RECENT_CAP = 600
    private const val MAX_PLAUSIBLE_FPS = 200f

    /** 直方图展开为帧耗时样本（桶值即上界；单桶最多展开 2000 个以防异常数据） */
    internal fun expandHistogram(h: Map<Int, Int>): FloatArray {
        if (h.isNotEmpty()) {
            val encoded = h.toSortedMap().entries.joinToString(",") { (ms, c) -> ms.toString() + "ms=" + c }
            RustCore.expandHistogram(encoded)?.let { return it }
        }
        val out = FloatList(256)
        h.toSortedMap().forEach { (ms, c) -> repeat(c.coerceAtMost(2000)) { out.add(ms.toFloat()) } }
        return out.toArray()
    }

    private object BuildDebug { const val verbose = false }
}
