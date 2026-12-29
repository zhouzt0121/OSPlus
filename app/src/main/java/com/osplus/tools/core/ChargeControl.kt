package com.osplus.tools.core

import com.osplus.tools.core.fps.RustCore

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 充电控制（3.0.0）。
 *
 * 2.6.5 曾因「内核节点普遍不可写」删除过充电控制；3.0.0 重新加入，但换了做法：
 * - **先探测、后展示**：每个能力都 try-read 候选节点，读得到才显示控件，
 *   写入一律回读校验，未生效如实提示「节点不可写 / 被厂商策略覆盖」；
 * - 节点集合是各厂商公开内核里常见的 power_supply 路径（通用 / 高通 / MTK / OPLUS）。
 *
 * 能力：
 * 1. 充电电流上限（constant_charge_current_max 等）；
 * 2. 暂停充电（适配器继续给整机供电、电池不充——俗称「旁路」）；
 * 3. 电池健康：循环次数、满充容量 / 设计容量；
 * 4. 充电守护 [ChargeGuard]：电量上限停充、温度降流（需要 OSPlus 进程存活）。
 */
object ChargeControl {

    private const val PS = "/sys/class/power_supply"

    /** 电流上限候选。单位多数为 µA，OPLUS battery_cc 为 mA（按数量级判定，见 [toMilliAmp]）。 */
    val currentLimitNodes = listOf(
        "$PS/battery/constant_charge_current_max",
        "$PS/battery/constant_charge_current",
        "$PS/main/constant_charge_current_max",
        "$PS/usb/current_max",
        "/sys/class/oplus_chg/battery/battery_cc",
    )

    /** 暂停充电候选：节点 → (暂停时写入值, 恢复时写入值)。 */
    val pauseNodes = listOf(
        Triple("$PS/battery/battery_charging_enabled", "0", "1"),
        Triple("$PS/battery/charging_enabled", "0", "1"),
        Triple("$PS/battery/mmi_charging_enable", "0", "1"),
        Triple("$PS/battery/charge_disable", "1", "0"),
        Triple("/proc/oplus-votable/CHG_DISABLE/force_val", "1", "0"),
    )

    private val cycleNodes = listOf(
        "$PS/battery/cycle_count",
        "$PS/bms/cycle_count",
        "$PS/mtk-battery/cycle_count",
    )
    private val fullNodes = listOf("$PS/battery/charge_full", "$PS/bms/charge_full")
    private val designNodes = listOf("$PS/battery/charge_full_design", "$PS/bms/charge_full_design")

    /** 电流挡位（mA）。 */
    val limitStepsMa = listOf(500, 1000, 1500, 2000, 3000, 4000, 6000)

    data class State(
        val limitNode: String? = null,
        /** 当前限流值（mA）；-1 = 读不到 */
        val limitMa: Int = -1,
        val pauseNode: String? = null,
        val paused: Boolean = false,
        val cycleCount: Int = -1,
        val chargeFullUah: Long = -1,
        val chargeFullDesignUah: Long = -1,
        val levelPercent: Int = -1,
        val tempC: Float = Float.NaN,
        val charging: Boolean = false,
        val plugged: Boolean = false,
    ) {
        /** 健康度 = 满充 / 设计容量（%）；无数据 -1。 */
        val healthPercent: Float
            get() = if (chargeFullUah > 0 && chargeFullDesignUah > 0)
                chargeFullUah * 100f / chargeFullDesignUah else -1f
    }

    /** 节点原始值 → mA。>100000 视作 µA，否则视作 mA（OPLUS battery_cc）。 */
    fun toMilliAmp(raw: Long): Int = RustCore.toMilliAmp(raw) ?: if (raw > 100_000L) (raw / 1000L).toInt() else raw.toInt()

    /** mA → 节点写入值，按该节点当前的数量级决定单位。 */
    fun toNodeValue(node: String, currentRaw: Long?, ma: Int): String {
        val microAmp = when {
            node.contains("oplus_chg") -> false
            currentRaw == null -> true
            else -> currentRaw > 100_000L || currentRaw == 0L
        }
        return if (microAmp) (ma * 1000L).toString() else ma.toString()
    }

    /** 读取系统电池广播（不需要 root）。 */
    fun batteryIntent(ctx: Context): Intent? =
        runCatching { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()

    suspend fun read(ctx: Context): State = withContext(Dispatchers.IO) {
        val limit = SysfsWriter.firstReadable(currentLimitNodes)
        var pauseNode: String? = null
        var paused = false
        for ((node, onV, _) in pauseNodes) {
            val v = Shell.readNode(node) ?: continue
            pauseNode = node
            paused = v.trim() == onV
            break
        }
        val i = batteryIntent(ctx)
        val level = i?.let {
            val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val s = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (l >= 0 && s > 0) l * 100 / s else -1
        } ?: -1
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val temp = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f } ?: Float.NaN
        State(
            limitNode = limit?.first,
            limitMa = limit?.second?.trim()?.toLongOrNull()?.let { toMilliAmp(it) } ?: -1,
            pauseNode = pauseNode,
            paused = paused,
            cycleCount = SysfsWriter.firstReadable(cycleNodes)?.second?.trim()?.toIntOrNull() ?: -1,
            chargeFullUah = SysfsWriter.firstReadable(fullNodes)?.second?.trim()?.toLongOrNull() ?: -1,
            chargeFullDesignUah = SysfsWriter.firstReadable(designNodes)?.second?.trim()?.toLongOrNull() ?: -1,
            levelPercent = level,
            tempC = temp,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL,
            plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
        )
    }

    /** 设置电流上限（mA）。 */
    suspend fun setCurrentLimit(ma: Int): SysfsWriter.WriteResult {
        val (node, raw) = SysfsWriter.firstReadable(currentLimitNodes)
            ?: return SysfsWriter.WriteResult("充电电流节点", ma.toString(), null, false)
        val value = toNodeValue(node, raw.trim().toLongOrNull(), ma)
        // 比较按 mA 容差 5%：部分内核把写入值向下取整到 25/50 mA 步进
        return SysfsWriter.write(node, value) { r, b ->
            val req = toMilliAmp(r.trim().toLongOrNull() ?: -1)
            val got = toMilliAmp(b.trim().toLongOrNull() ?: -2)
            kotlin.math.abs(req - got) <= (req / 20).coerceAtLeast(25)
        }
    }

    /** 暂停 / 恢复充电。OPLUS votable 需要同时置 force_active。 */
    suspend fun setPaused(pause: Boolean): SysfsWriter.WriteResult {
        for ((node, onV, offV) in pauseNodes) {
            if (Shell.readNode(node) == null) continue
            if (node.startsWith("/proc/oplus-votable")) {
                val dir = node.substringBeforeLast('/')
                Shell.writeNode("$dir/force_active", if (pause) "1" else "0")
            }
            return SysfsWriter.write(node, if (pause) onV else offV)
        }
        return SysfsWriter.WriteResult("暂停充电节点", if (pause) "on" else "off", null, false)
    }
}

/**
 * 充电守护：电量上限停充 + 温度降流。
 *
 * 实现方式是**动态注册** ACTION_BATTERY_CHANGED（系统每次电量 / 温度 / 插拔变化都会发），
 * 在 OsPlusApplication 里常驻。因此它只在 OSPlus 进程存活期间生效——
 * 想让它长期工作，请同时开启「实时任务通知」（前台服务会保住进程）。
 * 这是有意的取舍：不为此单独再起一个常驻服务。
 *
 * 规则（带回差，避免在阈值附近反复开关充电）：
 * - 电量上限：电量 ≥ 上限 → 暂停充电；电量 ≤ 上限 − 5 → 恢复；
 * - 温度降流：温度 ≥ 阈值 → 限流到 [throttleMa]；温度 ≤ 阈值 − 2℃ → 恢复用户限流 / 不限流。
 */
object ChargeGuard {

    data class Status(
        val active: Boolean = false,
        val pausedByGuard: Boolean = false,
        val throttledByGuard: Boolean = false,
        val lastAction: String = "",
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var registered = false
    private var pausedByGuard = false
    private var throttledByGuard = false

    /** 守护阈值：温度降流时使用的电流（mA）。 */
    const val throttleMa = 1000

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val app = context.applicationContext
            scope.launch { evaluate(app, intent) }
        }
    }

    /** 在 Application.onCreate 调用；按偏好决定是否注册。重复调用安全。 */
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        val want = Preferences.chargeCapEnabled(app) || Preferences.chargeThermalEnabled(app)
        if (want && !registered) {
            runCatching {
                app.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                registered = true
            }
        } else if (!want && registered) {
            runCatching { app.unregisterReceiver(receiver) }
            registered = false
            // 关闭守护时把守护自己造成的状态撤回，避免「关了开关却一直不充电」
            scope.launch {
                lock.withLock {
                    if (pausedByGuard) ChargeControl.setPaused(false)
                    if (throttledByGuard) restoreUserLimit(app)
                    pausedByGuard = false
                    throttledByGuard = false
                }
            }
        }
        _status.value = _status.value.copy(active = registered)
    }

    private suspend fun restoreUserLimit(ctx: Context) {
        val user = Preferences.chargeLimitMa(ctx)
        if (user > 0) ChargeControl.setCurrentLimit(user)
        else ChargeControl.setCurrentLimit(ChargeControl.limitStepsMa.last())
    }

    private suspend fun evaluate(ctx: Context, intent: Intent) = lock.withLock {
        if (!Shell.isPrivilegeAvailable()) return@withLock
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1).let { l ->
            val s = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (l >= 0 && s > 0) l * 100 / s else -1
        }
        val tempC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            .takeIf { it != Int.MIN_VALUE }?.let { it / 10f }
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        var action = ""

        if (Preferences.chargeCapEnabled(ctx) && level >= 0) {
            val cap = Preferences.chargeCapPercent(ctx)
            if (plugged && level >= cap && !pausedByGuard) {
                if (ChargeControl.setPaused(true).ok) {
                    pausedByGuard = true
                    action = "电量 $level% ≥ 上限 $cap%，已暂停充电"
                }
            } else if (pausedByGuard && (level <= cap - 5 || !plugged)) {
                ChargeControl.setPaused(false)
                pausedByGuard = false
                action = if (plugged) "电量回落到 $level%，已恢复充电" else "已拔出，恢复充电开关"
            }
        }

        if (Preferences.chargeThermalEnabled(ctx) && tempC != null) {
            val threshold = Preferences.chargeThermalC(ctx)
            if (plugged && tempC >= threshold && !throttledByGuard) {
                if (ChargeControl.setCurrentLimit(throttleMa).ok) {
                    throttledByGuard = true
                    action = "电池 ${"%.1f".format(tempC)}℃ ≥ $threshold℃，已降流到 $throttleMa mA"
                }
            } else if (throttledByGuard && (tempC <= threshold - 2 || !plugged)) {
                restoreUserLimit(ctx)
                throttledByGuard = false
                action = "温度回落到 ${"%.1f".format(tempC)}℃，已恢复电流"
            }
        }
        _status.value = Status(
            active = registered,
            pausedByGuard = pausedByGuard,
            throttledByGuard = throttledByGuard,
            lastAction = action.ifEmpty { _status.value.lastAction },
        )
        if (action.isNotEmpty()) PrivilegeLog.i("ChargeGuard", action)
    }
}
