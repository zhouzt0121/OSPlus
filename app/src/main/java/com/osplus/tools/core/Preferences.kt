package com.osplus.tools.core

import android.content.Context

/**
 * 轻量偏好存储。
 *
 * 仅保存需要在进程重启后恢复的开关状态（目前是帧率悬浮窗），
 * 不使用 DataStore 以保持零额外依赖。
 */
object Preferences {

    private const val FILE = "osplus_prefs"
    private const val KEY_FPS_OVERLAY = "fps_overlay_enabled"
    private const val KEY_AUTO_REFRESH = "auto_refresh_enabled"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_MONET = "theme_monet"
    private const val KEY_OVERLAY_X = "overlay_x"
    private const val KEY_OVERLAY_Y = "overlay_y"
    private const val KEY_OVERLAY_ALPHA = "overlay_alpha"
    private const val KEY_OVERLAY_FORM = "overlay_form"
    private const val KEY_POWER_CURRENT_FACTOR = "power_current_factor"
    private const val KEY_POWER_DUAL_CELL = "power_serial_dual_cell"
    private const val KEY_LIVE_NOTIF = "live_notif_enabled"
    private const val KEY_NOTIF_ITEMS = "live_notif_items"
    private const val KEY_NOTIF_KEEPALIVE = "notif_keepalive_enabled"
    private const val KEY_ZRAM_RESIZE = "zram_resize_enabled"
    private const val KEY_PRIVILEGE_MODE = "privilege_mode"
    private const val KEY_BACK_TRANSLATION_RATIO = "back_translation_ratio"
    private const val KEY_BACK_SCALE_AMOUNT = "back_scale_amount"
    private const val KEY_BACK_CORNER_DP = "back_corner_dp"
    private const val KEY_BACK_SETTLE_MS = "back_settle_ms"
    private const val KEY_BACK_DIM_AMOUNT = "back_dim_amount"
    private const val KEY_ENABLED_MONITORS = "enabled_monitors"
    private const val KEY_MONITOR_ALPHA = "monitor_alpha"

    /** 悬浮窗位置尚未记录时的默认落点 */
    private const val OVERLAY_DEFAULT_X = 40
    private const val OVERLAY_DEFAULT_Y = 320

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 帧率悬浮窗是否开启（用于开机恢复与界面回显） */
    fun isFpsOverlayEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_FPS_OVERLAY, false)

    fun setFpsOverlayEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_FPS_OVERLAY, enabled).apply()
    }

    /** 实时采样开关 */
    fun isAutoRefreshEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_AUTO_REFRESH, true)

    fun setAutoRefreshEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_AUTO_REFRESH, enabled).apply()
    }

    /** 主题模式名称，取值见 [com.osplus.tools.ui.theme.AppThemeMode] */
    fun themeModeName(context: Context): String =
        sp(context).getString(KEY_THEME_MODE, "System") ?: "System"

    fun setThemeModeName(context: Context, name: String) {
        sp(context).edit().putString(KEY_THEME_MODE, name).apply()
    }

    /** 是否使用壁纸取色（Monet） */
    fun isMonetEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_MONET, false)

    fun setMonetEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_MONET, enabled).apply()
    }

    // ---------------- 实时任务通知 ----------------

    /**
     * 是否使用「实时任务通知」呈现实时数据。
     *
     * 默认 **true**：优先走系统实时任务通知（状态栏芯片 + 通知抽屉置顶卡片），
     * 它不需要悬浮窗权限；关闭后改用悬浮窗展示。
     */
    fun isLiveNotifEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_LIVE_NOTIF, true)

    fun setLiveNotifEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_LIVE_NOTIF, enabled).apply()
    }

    /**
     * 实时任务通知中显示的指标项 key 集合。
     *
     * 返回空集表示「尚未选择过」，由 [LiveNotif] 决定默认值；
     * 这里不做默认值兜底，避免默认值在两处各写一份而漂移。
     */
    fun liveNotifItems(context: Context): Set<String> =
        sp(context).getStringSet(KEY_NOTIF_ITEMS, emptySet()) ?: emptySet()

    fun setLiveNotifItems(context: Context, keys: Set<String>) {
        sp(context).edit().putStringSet(KEY_NOTIF_ITEMS, keys).apply()
    }

    /**
     * 通知模式下是否保留「保活锚点」（1×1 不可见悬浮窗）。
     *
     * 默认 **true**：没有它，应用退到后台约 5~10 秒就会被 ColorOS 的冻结框架冻住，
     * 通知随之停更。需要悬浮窗权限；未授权时锚点建不起来，功能自动降级。
     */
    fun isNotifKeepAliveEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_NOTIF_KEEPALIVE, true)

    fun setNotifKeepAliveEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_NOTIF_KEEPALIVE, enabled).apply()
    }

    // ---------------- ZRAM 容量调整 ----------------

    /**
     * 是否允许调整 ZRAM 容量。
     *
     * 默认 **false**：重建 zram 交换分区会让正在使用交换区的应用短暂卡顿，
     * 属于有副作用、且改错容量不易回滚的操作，因此默认上锁，
     * 由用户显式开启后才解锁容量控件。
     */
    fun isZramResizeEnabled(context: Context): Boolean =
        sp(context).getBoolean(KEY_ZRAM_RESIZE, false)

    fun setZramResizeEnabled(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_ZRAM_RESIZE, enabled).apply()
    }

    // ---------------- 提权模式 ----------------

    /**
     * 用户显式选择的提权模式名（[PrivilegeMode.name]）。
     *
     * null 表示「用户没选过」，由 [PrivilegeManager] 按可用性自动挑。
     * 存名字而不是序号：枚举顺序将来可能调整，序号会悄悄错位。
     */
    fun privilegeMode(context: Context): String? =
        sp(context).getString(KEY_PRIVILEGE_MODE, null)

    fun setPrivilegeMode(context: Context, name: String) {
        sp(context).edit().putString(KEY_PRIVILEGE_MODE, name).apply()
    }

    // ---------------- 帧率悬浮窗的拖动位置与不透明度 ----------------    /** 悬浮窗水平偏移（像素，相对屏幕左上角） */
    fun overlayX(context: Context): Int =
        sp(context).getInt(KEY_OVERLAY_X, OVERLAY_DEFAULT_X)

    /** 悬浮窗垂直偏移（像素，相对屏幕左上角） */
    fun overlayY(context: Context): Int =
        sp(context).getInt(KEY_OVERLAY_Y, OVERLAY_DEFAULT_Y)

    fun setOverlayPosition(context: Context, x: Int, y: Int) {
        sp(context).edit().putInt(KEY_OVERLAY_X, x).putInt(KEY_OVERLAY_Y, y).apply()
    }

    /** 悬浮窗不透明度 0.25~1.0 */
    fun overlayAlpha(context: Context): Float =
        sp(context).getFloat(KEY_OVERLAY_ALPHA, 0.92f)

    fun setOverlayAlpha(context: Context, alpha: Float) {
        sp(context).edit().putFloat(KEY_OVERLAY_ALPHA, alpha).apply()
    }

    // ---------------- 悬浮窗形态（复刻 Metric 的导航切换） ----------------

    /**
     * 悬浮窗形态。轻点胶囊在三种形态间循环切换，选择会持久化。
     *
     * - [PILL]：紧凑单行，只显示用户勾选的指标；
     * - [LOAD]：负载监视器，多行面板列出全部指标（Metric 的核心形态）；
     * - [MINI]：迷你监视器，极简单行两项，几乎不遮挡内容。
     */
    enum class OverlayForm { PILL, LOAD, MINI }

    fun overlayForm(context: Context): OverlayForm =
        runCatching {
            OverlayForm.valueOf(sp(context).getString(KEY_OVERLAY_FORM, null) ?: return OverlayForm.PILL)
        }.getOrDefault(OverlayForm.PILL)

    fun setOverlayForm(context: Context, form: OverlayForm) {
        sp(context).edit().putString(KEY_OVERLAY_FORM, form.name).apply()
    }

    // ---------------- 功率校准（复刻 Metric：电流倍率 + 串联双电芯） ----------------
    //
    // 内核电流节点在不同 SoC 上的口径差异极大（有的报设计值、有的符号反、
    // 有的差一个固定倍率），电压节点在串联双电芯设备上只报单节电压。
    // 两个开关决定所有 Power 展示的口径：功率 = V × I × 电流倍率 ×（双电芯 ? 2 : 1）。

    /** 电流读数倍率，0.1~10.0；用于修正「功率整体偏大/偏小」的机型 */
    fun powerCurrentFactor(context: Context): Float =
        sp(context).getFloat(KEY_POWER_CURRENT_FACTOR, 1f).coerceIn(0.1f, 10f)

    fun setPowerCurrentFactor(context: Context, factor: Float) {
        sp(context).edit().putFloat(KEY_POWER_CURRENT_FACTOR, factor).apply()
    }

    /** 串联双电芯：总电压是读数的两倍，功率需要 ×2 修正 */
    fun powerSerialDualCell(context: Context): Boolean =
        sp(context).getBoolean(KEY_POWER_DUAL_CELL, false)

    fun setPowerSerialDualCell(context: Context, enabled: Boolean) {
        sp(context).edit().putBoolean(KEY_POWER_DUAL_CELL, enabled).apply()
    }

    // ---------------- 预测性返回动画参数 ----------------
    //
    // 手势位移量没有「唯一正确值」：屏幕尺寸、刷新率、个人手感偏好都会影响观感。
    // 固定常量只能取一个折中值，所以开放成可调项，让用户按自己手感微调。
    // 全部在 settings 页即时生效（读取发生在 graphicsLayer 的绘制阶段，改完下一帧就变）。

    /** 手势走满时的水平位移，占屏幕宽度的比例，0~1 */
    fun backTranslationRatio(context: Context): Float =
        sp(context).getFloat(KEY_BACK_TRANSLATION_RATIO, DEFAULT_BACK_TRANSLATION_RATIO)
            .coerceIn(0f, 1f)

    fun setBackTranslationRatio(context: Context, ratio: Float) {
        sp(context).edit().putFloat(KEY_BACK_TRANSLATION_RATIO, ratio.coerceIn(0f, 1f)).apply()
    }

    /** 手势走满时的缩放量（1 - 该值 = 最终缩放），0~0.3 */
    fun backScaleAmount(context: Context): Float =
        sp(context).getFloat(KEY_BACK_SCALE_AMOUNT, DEFAULT_BACK_SCALE_AMOUNT)
            .coerceIn(0f, 0.3f)

    fun setBackScaleAmount(context: Context, amount: Float) {
        sp(context).edit().putFloat(KEY_BACK_SCALE_AMOUNT, amount.coerceIn(0f, 0.3f)).apply()
    }

    /** 手势走满时的圆角半径上限，单位 dp，0~64 */
    fun backCornerRadiusDp(context: Context): Float =
        sp(context).getFloat(KEY_BACK_CORNER_DP, DEFAULT_BACK_CORNER_DP).coerceIn(0f, 64f)

    fun setBackCornerRadiusDp(context: Context, dp: Float) {
        sp(context).edit().putFloat(KEY_BACK_CORNER_DP, dp.coerceIn(0f, 64f)).apply()
    }

    /** 取消手势后的回弹耗时，单位毫秒，60~800 */
    fun backSettleDurationMs(context: Context): Int =
        sp(context).getInt(KEY_BACK_SETTLE_MS, DEFAULT_BACK_SETTLE_MS).coerceIn(60, 800)

    fun setBackSettleDurationMs(context: Context, ms: Int) {
        sp(context).edit().putInt(KEY_BACK_SETTLE_MS, ms.coerceIn(60, 800)).apply()
    }

    /** 手势走满时的压暗量，0~0.5 */
    fun backDimAmount(context: Context): Float =
        sp(context).getFloat(KEY_BACK_DIM_AMOUNT, DEFAULT_BACK_DIM_AMOUNT).coerceIn(0f, 0.5f)

    fun setBackDimAmount(context: Context, amount: Float) {
        sp(context).edit().putFloat(KEY_BACK_DIM_AMOUNT, amount.coerceIn(0f, 0.5f)).apply()
    }

    // ---------------- 悬浮窗管理器（6 个监视器） ----------------
    //
    // 每个监视器是独立窗口，位置各自持久化。key 由 MonitorKind.key 拼出，
    // 因此新增监视器不需要在这里加常量——只要在枚举里加一项。

    /**
     * 已开启的监视器集合。
     *
     * 存 key 字符串而不是枚举序号：枚举顺序将来可能调整（本次就按信息密度排过），
     * 存序号会悄悄错位成「用户开的是温度监视器，升级后变成了进程监视器」。
     * 返回值里未知的 key 由 [MonitorState.load] 过滤掉。
     */
    fun enabledMonitors(context: Context): Set<MonitorKind> {
        val raw = sp(context).getStringSet(KEY_ENABLED_MONITORS, emptySet()) ?: emptySet()
        return MonitorKind.entries.filter { it.key in raw }.toSet()
    }

    fun setEnabledMonitors(context: Context, kinds: Set<MonitorKind>) {
        sp(context).edit()
            .putStringSet(KEY_ENABLED_MONITORS, kinds.map { it.key }.toSet())
            .apply()
    }

    /** 监视器统一不透明度 0.25~1.0 */
    fun monitorAlpha(context: Context): Float =
        sp(context).getFloat(KEY_MONITOR_ALPHA, MonitorState.DEFAULT_ALPHA)
            .coerceIn(MonitorState.MIN_ALPHA, 1f)

    fun setMonitorAlpha(context: Context, alpha: Float) {
        sp(context).edit()
            .putFloat(KEY_MONITOR_ALPHA, alpha.coerceIn(MonitorState.MIN_ALPHA, 1f))
            .apply()
    }

    /**
     * 某个监视器窗口是否已被用户拖动过。
     *
     * 用来区分「用户从没碰过这个窗口」与「用户恰好把它拖到了默认坐标」：
     * 前者应当跟随布局演进重算落点，后者必须原样保留。仅凭坐标值无法区分两者。
     */
    fun monitorPlaced(context: Context, kind: MonitorKind): Boolean =
        sp(context).getBoolean(MonitorState.posKeyX(kind) + "_placed", false)

    fun monitorX(context: Context, kind: MonitorKind): Int =
        sp(context).getInt(MonitorState.posKeyX(kind), Int.MIN_VALUE)

    fun monitorY(context: Context, kind: MonitorKind): Int =
        sp(context).getInt(MonitorState.posKeyY(kind), Int.MIN_VALUE)

    fun setMonitorPosition(context: Context, kind: MonitorKind, x: Int, y: Int) {
        sp(context).edit()
            .putInt(MonitorState.posKeyX(kind), x)
            .putInt(MonitorState.posKeyY(kind), y)
            .putBoolean(MonitorState.posKeyX(kind) + "_placed", true)
            .apply()
    }

    /** 把某个监视器恢复到默认落点（管理器页的「重置位置」） */
    fun clearMonitorPosition(context: Context, kind: MonitorKind) {
        sp(context).edit()
            .remove(MonitorState.posKeyX(kind))
            .remove(MonitorState.posKeyY(kind))
            .remove(MonitorState.posKeyX(kind) + "_placed")
            .apply()
    }

    // 默认值取自 2.8.0 的实测手感：位移 32% 屏宽时底层主体完全可见，
    // 且手指不必拖到屏幕另一头；缩放 6% 只给一点「退后」层次，再多会显得夸张。
    const val DEFAULT_BACK_TRANSLATION_RATIO = 0.32f
    const val DEFAULT_BACK_SCALE_AMOUNT = 0.06f
    const val DEFAULT_BACK_CORNER_DP = 28f
    const val DEFAULT_BACK_SETTLE_MS = 200
    const val DEFAULT_BACK_DIM_AMOUNT = 0.12f

    // ───────────────────────── 3.0.0 新功能 ─────────────────────────

    private fun getB(c: Context, k: String, d: Boolean) = sp(c).getBoolean(k, d)
    private fun putB(c: Context, k: String, v: Boolean) = sp(c).edit().putBoolean(k, v).apply()
    private fun getI(c: Context, k: String, d: Int) = sp(c).getInt(k, d)
    private fun putI(c: Context, k: String, v: Int) = sp(c).edit().putInt(k, v).apply()
    private fun getS(c: Context, k: String): String? = sp(c).getString(k, null)
    private fun putS(c: Context, k: String, v: String?) =
        sp(c).edit().apply { if (v == null) remove(k) else putString(k, v) }.apply()

    /** 最近一次应用的调优预设（[TuningPreset.name]），开机套用读取 */
    fun tuningPreset(c: Context): String? = getS(c, "tuning_preset")
    fun setTuningPreset(c: Context, name: String?) = putS(c, "tuning_preset", name)

    /** 用户设定的充电电流上限（mA）；≤0 表示不限制 */
    fun chargeLimitMa(c: Context): Int = getI(c, "charge_limit_ma", -1)
    fun setChargeLimitMa(c: Context, ma: Int) = putI(c, "charge_limit_ma", ma)

    /** 充电守护：电量上限 */
    fun chargeCapEnabled(c: Context): Boolean = getB(c, "charge_cap_enabled", false)
    fun setChargeCapEnabled(c: Context, v: Boolean) = putB(c, "charge_cap_enabled", v)
    fun chargeCapPercent(c: Context): Int = getI(c, "charge_cap_percent", 85)
    fun setChargeCapPercent(c: Context, v: Int) = putI(c, "charge_cap_percent", v)

    /** 充电守护：温度降流 */
    fun chargeThermalEnabled(c: Context): Boolean = getB(c, "charge_thermal_enabled", false)
    fun setChargeThermalEnabled(c: Context, v: Boolean) = putB(c, "charge_thermal_enabled", v)
    fun chargeThermalC(c: Context): Int = getI(c, "charge_thermal_c", 42)
    fun setChargeThermalC(c: Context, v: Int) = putI(c, "charge_thermal_c", v)

    /** 最近一次设置成功的 ZRAM 压缩算法 / I/O 调度器（开机套用） */
    fun zramAlgorithm(c: Context): String? = getS(c, "zram_algorithm")
    fun setZramAlgorithm(c: Context, v: String?) = putS(c, "zram_algorithm", v)
    fun ioScheduler(c: Context): String? = getS(c, "io_scheduler")
    fun setIoScheduler(c: Context, v: String?) = putS(c, "io_scheduler", v)

    /** 最近一次设置成功的 swappiness（-1 = 未设置） */
    fun savedSwappiness(c: Context): Int = getI(c, "saved_swappiness", -1)
    fun setSavedSwappiness(c: Context, v: Int) = putI(c, "saved_swappiness", v)

    /** 冻结方式：suspend（挂起，默认）或 disable（停用）。 */
    fun freezeMode(c: Context): String = getS(c, "freeze_mode") ?: "suspend"
    fun setFreezeMode(c: Context, v: String) = putS(c, "freeze_mode", v)

    /** 用户经 OSPlus 冻结过的应用（开机套用时重新冻结） */
    fun frozenList(c: Context): Set<String> = sp(c).getStringSet("frozen_list", emptySet()) ?: emptySet()
    fun setFrozenList(c: Context, v: Set<String>) = sp(c).edit().putStringSet("frozen_list", v).apply()

    /** 开机自动套用：总开关与分项 */
    fun bootApplyEnabled(c: Context): Boolean = getB(c, "boot_apply_enabled", false)
    fun setBootApplyEnabled(c: Context, v: Boolean) = putB(c, "boot_apply_enabled", v)
    fun bootApplyItem(c: Context, item: String): Boolean = getB(c, "boot_apply_$item", item != "freeze")
    fun setBootApplyItem(c: Context, item: String, v: Boolean) = putB(c, "boot_apply_$item", v)

    /** 最近一次开机套用报告 */
    fun bootApplyReport(c: Context): String? = getS(c, "boot_apply_report")
    fun bootApplyTime(c: Context): Long = sp(c).getLong("boot_apply_time", 0L)
    fun setBootApplyReport(c: Context, report: String, time: Long) =
        sp(c).edit().putString("boot_apply_report", report).putLong("boot_apply_time", time).apply()
}
