package com.osplus.tools.vm

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.osplus.tools.core.AppManager
import com.osplus.tools.core.BootApply
import com.osplus.tools.core.ChargeControl
import com.osplus.tools.core.ChargeGuard
import com.osplus.tools.core.Diagnostics
import com.osplus.tools.core.MemDataSource
import com.osplus.tools.core.Preferences
import com.osplus.tools.core.Shell
import com.osplus.tools.core.TuningExtras
import com.osplus.tools.core.TuningPreset
import com.osplus.tools.core.ZramAdvanced
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 3.0.0 新功能页面共用的 ViewModel。
 *
 * 与 [DeviceViewModel] 分开：后者承担 1 秒节拍的实时采样（1500 行），
 * 新功能全部是「按需读取 + 用户触发写入」，没有节拍，放在一起只会让采样循环更难读。
 * 所有写操作都在 viewModelScope 的 IO 协程里执行，结果以日志行（✓ / ✗）回报给界面。
 */
class ToolsViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx: Context get() = getApplication()

    /** 页面顶部的一次性提示（应用结果）。 */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    fun clearMessage() { _message.value = null }

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private fun launchBusy(block: suspend () -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try { block() } finally { _busy.value = false }
        }
    }

    // ───────────────────────── 调优预设 ─────────────────────────

    private val _preset = MutableStateFlow(TuningPreset.fromName(Preferences.tuningPreset(app)))
    val preset: StateFlow<TuningPreset?> = _preset.asStateFlow()

    private val _presetLog = MutableStateFlow<List<String>>(emptyList())
    val presetLog: StateFlow<List<String>> = _presetLog.asStateFlow()

    fun applyPreset(p: TuningPreset) = launchBusy {
        val log = TuningExtras.applyPreset(p)
        _presetLog.value = log
        val ok = log.none { "✗" in it }
        // 只有全部生效才记为「当前预设」，开机套用重放的是确认可用的配置
        if (ok) {
            Preferences.setTuningPreset(ctx, p.name)
            _preset.value = p
        }
        _message.value = if (ok) "已应用「${p.label}」预设" else "「${p.label}」部分未生效，见下方日志"
    }

    // ───────────────────────── CPU 高级 ─────────────────────────

    data class CpuAdvancedState(
        val cores: List<Pair<Int, Boolean>> = emptyList(),
        val clusters: List<TuningExtras.Cluster> = emptyList(),
        val cpusets: List<Pair<String, String>> = emptyList(),
        val io: TuningExtras.IoScheduler? = null,
        val loaded: Boolean = false,
    )

    private val _cpuAdv = MutableStateFlow(CpuAdvancedState())
    val cpuAdv: StateFlow<CpuAdvancedState> = _cpuAdv.asStateFlow()

    private val _cpuAdvLog = MutableStateFlow<List<String>>(emptyList())
    val cpuAdvLog: StateFlow<List<String>> = _cpuAdvLog.asStateFlow()

    fun refreshCpuAdvanced() {
        viewModelScope.launch {
            val cores = TuningExtras.possibleCores().map { it to TuningExtras.coreOnline(it) }
            _cpuAdv.value = CpuAdvancedState(
                cores = cores,
                clusters = TuningExtras.clusters(),
                cpusets = TuningExtras.cpusetGroups(),
                io = TuningExtras.ioScheduler(),
                loaded = true,
            )
        }
    }

    fun setCoreOnline(core: Int, online: Boolean) = launchBusy {
        val r = TuningExtras.setCoreOnline(core, online)
        _cpuAdvLog.value = listOf(r.describe("CPU$core ${if (online) "上线" else "下线"}")) + _cpuAdvLog.value.take(20)
        refreshCpuAdvanced()
    }

    fun setCpuset(group: String, cpus: String) = launchBusy {
        val r = TuningExtras.setCpuset(group, cpus.trim())
        _cpuAdvLog.value = listOf(r.describe("CPUSET $group")) + _cpuAdvLog.value.take(20)
        refreshCpuAdvanced()
    }

    fun setIoScheduler(name: String) = launchBusy {
        val r = TuningExtras.setIoScheduler(name)
        if (r.ok) Preferences.setIoScheduler(ctx, name)
        _cpuAdvLog.value = listOf(r.describe("I/O 调度器")) + _cpuAdvLog.value.take(20)
        refreshCpuAdvanced()
    }

    // ───────────────────────── ZRAM ─────────────────────────

    private val _zram = MutableStateFlow<ZramAdvanced.State?>(null)
    val zram: StateFlow<ZramAdvanced.State?> = _zram.asStateFlow()

    private val _zramLog = MutableStateFlow<List<String>>(emptyList())
    val zramLog: StateFlow<List<String>> = _zramLog.asStateFlow()

    fun refreshZram() {
        viewModelScope.launch { _zram.value = ZramAdvanced.read() }
    }

    /** 切换压缩算法：受 2.x 的「ZRAM 调整闸门」约束。 */
    fun setZramAlgorithm(algo: String) = launchBusy {
        if (!Preferences.isZramResizeEnabled(ctx)) {
            _message.value = "请先在「调优 → 内存与 ZRAM → 内存详情」打开「允许调整 ZRAM 容量」闸门（同时控制压缩算法切换）"
            return@launchBusy
        }
        val log = ZramAdvanced.setAlgorithm(algo)
        if (log.none { "✗" in it }) Preferences.setZramAlgorithm(ctx, algo)
        _zramLog.value = log
        refreshZram()
    }

    fun setSwappiness(v: Int) = launchBusy {
        val (req, got) = MemDataSource.setSwappiness(v)
        if (req == got) Preferences.setSavedSwappiness(ctx, v)
        _zramLog.value = listOf("swappiness → $req " + if (req == got) "✓" else "✗（回读为 $got）")
        refreshZram()
    }

    // ───────────────────────── 充电控制 ─────────────────────────

    private val _charge = MutableStateFlow<ChargeControl.State?>(null)
    val charge: StateFlow<ChargeControl.State?> = _charge.asStateFlow()

    private val _chargeLog = MutableStateFlow<List<String>>(emptyList())
    val chargeLog: StateFlow<List<String>> = _chargeLog.asStateFlow()

    val guard: StateFlow<ChargeGuard.Status> = ChargeGuard.status

    data class GuardPrefs(
        val capEnabled: Boolean,
        val capPercent: Int,
        val thermalEnabled: Boolean,
        val thermalC: Int,
        val userLimitMa: Int,
    )

    private fun readGuardPrefs() = GuardPrefs(
        Preferences.chargeCapEnabled(ctx),
        Preferences.chargeCapPercent(ctx),
        Preferences.chargeThermalEnabled(ctx),
        Preferences.chargeThermalC(ctx),
        Preferences.chargeLimitMa(ctx),
    )

    private val _guardPrefs = MutableStateFlow(readGuardPrefs())
    val guardPrefs: StateFlow<GuardPrefs> = _guardPrefs.asStateFlow()

    fun refreshCharge() {
        viewModelScope.launch { _charge.value = ChargeControl.read(ctx) }
    }

    fun setChargeLimit(ma: Int) = launchBusy {
        // ma ≤ 0 = 不限制：写回最大挡位，并清除偏好
        val target = if (ma <= 0) ChargeControl.limitStepsMa.last() else ma
        val r = ChargeControl.setCurrentLimit(target)
        if (r.ok) Preferences.setChargeLimitMa(ctx, if (ma <= 0) -1 else ma)
        _chargeLog.value = listOf(r.describe(if (ma <= 0) "取消限流" else "充电限流 $ma mA")) + _chargeLog.value.take(20)
        _guardPrefs.value = readGuardPrefs()
        refreshCharge()
    }

    fun setChargePaused(pause: Boolean) = launchBusy {
        val r = ChargeControl.setPaused(pause)
        _chargeLog.value = listOf(r.describe(if (pause) "暂停充电" else "恢复充电")) + _chargeLog.value.take(20)
        refreshCharge()
    }

    fun setChargeCap(enabled: Boolean, percent: Int) {
        Preferences.setChargeCapEnabled(ctx, enabled)
        Preferences.setChargeCapPercent(ctx, percent.coerceIn(50, 100))
        ChargeGuard.sync(ctx)
        _guardPrefs.value = readGuardPrefs()
    }

    fun setChargeThermal(enabled: Boolean, celsius: Int) {
        Preferences.setChargeThermalEnabled(ctx, enabled)
        Preferences.setChargeThermalC(ctx, celsius.coerceIn(35, 50))
        ChargeGuard.sync(ctx)
        _guardPrefs.value = readGuardPrefs()
    }

    // ───────────────────────── 应用管理 ─────────────────────────

    private val _apps = MutableStateFlow<List<AppManager.AppEntry>>(emptyList())
    val apps: StateFlow<List<AppManager.AppEntry>> = _apps.asStateFlow()

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading.asStateFlow()

    private val _freezeMode = MutableStateFlow(AppManager.FreezeMode.from(Preferences.freezeMode(app)))
    val freezeMode: StateFlow<AppManager.FreezeMode> = _freezeMode.asStateFlow()

    fun setFreezeMode(mode: AppManager.FreezeMode) {
        Preferences.setFreezeMode(ctx, mode.prefValue)
        _freezeMode.value = mode
    }

    fun refreshApps() {
        if (_appsLoading.value) return
        viewModelScope.launch {
            _appsLoading.value = true
            try { _apps.value = AppManager.list(ctx) } finally { _appsLoading.value = false }
        }
    }

    fun toggleFreeze(entry: AppManager.AppEntry) = launchBusy {
        val freeze = !entry.frozen
        val r = if (freeze) AppManager.freeze(entry.packageName, _freezeMode.value)
        else AppManager.unfreeze(entry.packageName)
        val list = Preferences.frozenList(ctx).toMutableSet()
        if (r.success) {
            if (freeze) list += entry.packageName else list -= entry.packageName
            Preferences.setFrozenList(ctx, list)
        }
        _message.value = when {
            r.success && freeze -> "已${_freezeMode.value.label}「${entry.label}」"
            r.success -> "已解冻「${entry.label}」"
            else -> "操作失败：" + r.stderr.ifBlank { r.stdout }.ifBlank { "需要 Root" }.lines().first()
        }
        _apps.value = AppManager.list(ctx)
    }

    // ───────────────────────── Dex2Oat ─────────────────────────

    data class CompileProgress(
        val running: Boolean = false,
        val done: Int = 0,
        val total: Int = 0,
        val current: String = "",
        val ok: Int = 0,
        val failed: List<String> = emptyList(),
    )

    private val _compile = MutableStateFlow(CompileProgress())
    val compile: StateFlow<CompileProgress> = _compile.asStateFlow()
    private var compileJob: Job? = null

    /** 批量编译。scope：0 = 第三方应用，1 = 全部应用，2 = 指定包名列表。 */
    fun startCompile(mode: AppManager.CompileMode, packages: List<String>) {
        if (compileJob?.isActive == true || packages.isEmpty()) return
        compileJob = viewModelScope.launch {
            _compile.value = CompileProgress(running = true, total = packages.size)
            var ok = 0
            val failed = ArrayList<String>()
            for ((i, pkg) in packages.withIndex()) {
                if (!isActive) break
                _compile.value = _compile.value.copy(current = pkg, done = i)
                val r = AppManager.compile(pkg, mode)
                if (r.success && !r.stdout.contains("Failure", ignoreCase = true)) ok++ else failed += pkg
                _compile.value = _compile.value.copy(done = i + 1, ok = ok, failed = failed.toList())
            }
            _compile.value = _compile.value.copy(running = false, current = "")
            _message.value = "编译完成：成功 $ok / ${packages.size}"
        }
    }

    fun cancelCompile() {
        compileJob?.cancel()
        _compile.value = _compile.value.copy(running = false, current = "")
    }

    fun runBgDexopt() = launchBusy {
        _message.value = "后台优化已开始，可能需要数分钟…"
        val r = AppManager.runBackgroundDexopt()
        _message.value = if (r.success) "后台优化完成" else "后台优化失败：" + r.stderr.ifBlank { r.stdout }.take(80)
    }

    /** 编译范围对应的包名（第三方 / 全部），由 pm 列出。 */
    suspend fun packagesFor(scope: Int): List<String> {
        val out = Shell.run(if (scope == 0) "pm list packages -3" else "pm list packages", root = true).stdout
        return AppManager.packageSet(out).sorted()
    }

    fun compileScope(mode: AppManager.CompileMode, scope: Int) {
        viewModelScope.launch { startCompile(mode, packagesFor(scope)) }
    }

    // ───────────────────────── 开机自动套用 ─────────────────────────

    data class BootState(
        val enabled: Boolean,
        val items: Map<BootApply.Item, Boolean>,
        val report: String?,
        val time: Long,
        val preset: String?,
        val chargeMa: Int,
        val zramAlgo: String?,
        val swappiness: Int,
        val io: String?,
        val frozen: Int,
    )

    private fun readBoot() = BootState(
        enabled = Preferences.bootApplyEnabled(ctx),
        items = BootApply.Item.entries.associateWith { Preferences.bootApplyItem(ctx, it.key) },
        report = Preferences.bootApplyReport(ctx),
        time = Preferences.bootApplyTime(ctx),
        preset = TuningPreset.fromName(Preferences.tuningPreset(ctx))?.label,
        chargeMa = Preferences.chargeLimitMa(ctx),
        zramAlgo = Preferences.zramAlgorithm(ctx),
        swappiness = Preferences.savedSwappiness(ctx),
        io = Preferences.ioScheduler(ctx),
        frozen = Preferences.frozenList(ctx).size,
    )

    private val _boot = MutableStateFlow(readBoot())
    val boot: StateFlow<BootState> = _boot.asStateFlow()

    fun refreshBoot() { _boot.value = readBoot() }

    fun setBootEnabled(v: Boolean) {
        Preferences.setBootApplyEnabled(ctx, v)
        refreshBoot()
    }

    fun setBootItem(item: BootApply.Item, v: Boolean) {
        Preferences.setBootApplyItem(ctx, item.key, v)
        refreshBoot()
    }

    fun runBootNow() = launchBusy {
        BootApply.run(ctx, boot = false)
        refreshBoot()
        _message.value = "已执行一次，报告见下方"
    }

    // ───────────────────────── 诊断 ─────────────────────────

    private val _env = MutableStateFlow<Diagnostics.Env?>(null)
    val env: StateFlow<Diagnostics.Env?> = _env.asStateFlow()

    private val _checks = MutableStateFlow<List<Diagnostics.Check>>(emptyList())
    val checks: StateFlow<List<Diagnostics.Check>> = _checks.asStateFlow()

    fun probeEnv() = launchBusy { _env.value = Diagnostics.probe() }

    fun runSelfCheck() = launchBusy { _checks.value = Diagnostics.selfCheck(ctx) }

    /** 导出：环境 + 普查 + 自检 + 开机套用报告 + logcat 片段。 */
    fun exportLogs() = launchBusy {
        val env = _env.value ?: Diagnostics.probe().also { _env.value = it }
        val checks = _checks.value.ifEmpty { Diagnostics.selfCheck(ctx).also { _checks.value = it } }
        val text = buildString {
            append("【环境】\n")
            append("Root：").append(if (env.root) "可用" else "不可用").append('\n')
            append("uid：").append(env.uid).append(" · SELinux：").append(env.selinux).append('\n')
            append("上下文：").append(env.seContext).append('\n')
            append("内核：").append(env.kernel).append('\n')
            append("ROM：").append(env.rom).append('\n')
            append("节点：可读 ${env.readable} / 拒绝 ${env.denied} / 不存在 ${env.missing}\n\n")
            append("【节点普查】\n")
            env.census.forEach { append(it.state.name).append("  ").append(it.path).append("  ").append(it.sample).append('\n') }
            append("\n【自检】\n")
            checks.forEach {
                append(if (it.ok) "✓ " else "✗ ").append(it.name).append(" · ").append(it.detail)
                    .append(" · ").append(it.costMs).append(" ms\n")
            }
            append("\n【开机自动套用】\n").append(Preferences.bootApplyReport(ctx) ?: "尚未执行").append('\n')
            append("\n【logcat】\n").append(Diagnostics.logcat())
        }
        _message.value = Diagnostics.export(ctx, "osplus_diag", text).fold(
            onSuccess = { "已导出：${it.absolutePath}" },
            onFailure = { "导出失败：${it.message}" },
        )
    }

    /** 复制文本到剪贴板（报告页「复制」）。 */
    fun copy(label: String, text: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        _message.value = "已复制到剪贴板"
    }
}
