package com.osplus.tools.core

import android.content.Context
import android.util.Log
import com.osplus.tools.core.fps.FpsPipeline
import com.osplus.tools.core.fps.FpsSecond
import com.osplus.tools.core.fps.FpsRecordMapper
import com.osplus.tools.core.fps.FpsSysMetrics
import com.osplus.tools.core.fps.FrameSessionSummary
import com.osplus.tools.model.FpsRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 录制生命周期的**唯一入口**（FPS v2 起同时负责落库）。
 *
 * ## 为什么必须抽出来
 *
 * 录制开关有三处入口：帧率页、实时任务通知上的按钮、监视器悬浮窗。后两者由**服务**触发，
 * 服务拿不到 ViewModel。若服务只翻转 `FpsRecorder.recording`，不会建会话，数据因
 * `session <= 0` 被丢弃、永不落库（v1 的通知按钮就是这么做的，FPS v2 已改为走这里）。
 *
 * ## FPS v2 的数据流
 *
 * ```
 * FpsPipeline（IO 协程，逐帧 → 每秒）──secondListener──▶ 本对象 ──▶ FpsWatchStore.history
 *                                    ──chunkListener───▶ 本对象 ──▶ FpsWatchStore.frame_chunk
 * DeviceViewModel 每秒节拍 ──updateSystemMetrics()──▶ 本对象（同期 CPU/GPU/内存/功耗/温度快照）
 * ```
 * 一行 history = 管线落定的**一秒**（按帧的 present 时间分桶），再附上最近一次系统指标快照。
 * v1 是「ViewModel 每秒节拍取一次瞬时值」，帧率和卡顿计数来自两个互不对齐的窗口。
 *
 * ## 顺序（README §14）
 *
 * 先在 IO 上建会话、落定 id，再 `beginCapture()`、再开 `recording` 开关；
 * 建会话失败拒绝开录。停止时先 `endCapture()` 把最后不足一秒的数据吐完、写汇总，再清 id。
 */
object FpsRecordingController {

    private const val TAG = "OSPlusrFps"
    private const val SELF_PKG = "com.osplus.tools"
    private const val MAX_LIVE_RECORDS = 7_200

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var activeSessionId: Long = -1L

    /** 管线是否在为当前会话捕获（beginCapture 之后、endCapture 完成之前） */
    @Volatile
    private var captureActive = false

    private var startJob: Job? = null
    private var store: FpsWatchStore? = null

    private val _sessionRevision = MutableStateFlow(0L)
    val sessionRevision: StateFlow<Long> = _sessionRevision.asStateFlow()

    /** 录制状态透传（真值在 [FpsRecorder]） */
    val recording: StateFlow<Boolean> = FpsRecorder.recording

    /** 本次录制的逐秒记录（内存侧，供实时图表；完整数据在 SQLite） */
    private val _liveRecords = MutableStateFlow<List<FpsRecord>>(emptyList())
    val liveRecords: StateFlow<List<FpsRecord>> = _liveRecords.asStateFlow()

    /** 最近一次结束的会话汇总（录完立刻展示用） */
    private val _lastSummary = MutableStateFlow<FrameSessionSummary?>(null)
    val lastSummary: StateFlow<FrameSessionSummary?> = _lastSummary.asStateFlow()

    // ---------------- 同期系统指标快照 ----------------

    /** 同期系统指标快照（定义见 [com.osplus.tools.core.fps.FpsSysMetrics]） */
    @Volatile
    private var sys = FpsSysMetrics()

    /** ViewModel 每秒调用一次，把同期系统指标交给录制落库 */
    fun updateSystemMetrics(m: FpsSysMetrics) { sys = m }

    private fun ensureStore(context: Context): FpsWatchStore =
        store ?: synchronized(this) {
            store ?: FpsWatchStore(context.applicationContext).also { store = it }
        }

    private fun installListeners(app: Context) {
        FpsPipeline.secondListener = { s -> onSecond(app, s) }
        FpsPipeline.chunkListener = { firstNs, blob, n ->
            val sid = activeSessionId
            if (captureActive && sid > 0L) ensureStore(app).addFrameChunk(sid, firstNs, blob, n)
        }
    }

    /**
     * 开始一次录制：建会话 → 管线开始捕获 → 打开录制开关。幂等。
     */
    fun start(context: Context) {
        if (startJob?.isActive == true || FpsRecorder.recording.value) return
        val app = context.applicationContext
        installListeners(app)
        startJob = scope.launch {
            val pkg = withContext(Dispatchers.IO) {
                runCatching { ProcessDataSource.foregroundPackage(app) }.getOrNull()
            }
            val s = ensureStore(app)
            val sid = withContext(Dispatchers.IO) { s.createSession(pkg) }
            if (sid <= 0L) {
                Log.e(TAG, "建会话失败，拒绝开始记录")
                return@launch
            }
            activeSessionId = sid
            _liveRecords.value = emptyList()
            FpsPipeline.hold("record", true)
            FpsPipeline.beginCapture()
            captureActive = true
            FpsRecorder.startRecording()
            _sessionRevision.value = System.currentTimeMillis()
        }
    }

    /**
     * 停止录制并收尾：吐完最后不足一秒的数据 → 写逐帧汇总 / 主前台包 → `time_end`。
     */
    fun stop(context: Context) {
        val app = context.applicationContext
        startJob?.cancel()
        startJob = null
        FpsRecorder.stopRecording()
        val sid = activeSessionId
        if (sid <= 0L) {
            captureActive = false
            FpsPipeline.hold("record", false)
            return
        }
        scope.launch {
            val summary = if (captureActive) FpsPipeline.endCapture() else FrameSessionSummary()
            captureActive = false
            activeSessionId = -1L
            FpsPipeline.hold("record", false)
            val s = ensureStore(app)
            withContext(Dispatchers.IO) {
                val pkg = s.dominantPackage(sid, SELF_PKG)
                val st = FpsPipeline.state.value
                s.finishSession(sid, pkg, summary.source.code, st.layer, summary)
                s.endSession(sid)
            }
            _lastSummary.value = summary
            _sessionRevision.value = System.currentTimeMillis()
        }
    }

    fun toggle(context: Context): Boolean {
        val now = FpsRecorder.recording.value || startJob?.isActive == true
        if (now) stop(context) else start(context)
        return !now
    }

    fun activeSessionId(): Long = activeSessionId

    /** 管线每落定一秒调用一次（IO 线程） */
    private fun onSecond(app: Context, s: FpsSecond) {
        val sid = activeSessionId
        if (!captureActive || sid <= 0L) return
        val record = FpsRecordMapper.toRecord(s, sys)
        _liveRecords.value = (_liveRecords.value + record).takeLast(MAX_LIVE_RECORDS)
        ensureStore(app).addSample(sid, record)
    }

    /**
     * v1 兼容入口：v2 起由管线驱动落库，这里不再写库（保留签名，避免外部调用编译失败）。
     */
    @Deprecated("FPS v2 由 FpsPipeline 驱动落库；改用 updateSystemMetrics()")
    @Suppress("UNUSED_PARAMETER")
    fun addSample(context: Context, record: FpsRecord) = Unit

    fun store(context: Context): FpsWatchStore = ensureStore(context.applicationContext)

    fun resetState() {
        activeSessionId = -1L
        captureActive = false
    }

    fun clearLive() { _liveRecords.value = emptyList() }

    fun hasActiveSession(): Boolean = activeSessionId > 0L
}
