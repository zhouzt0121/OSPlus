package com.osplus.tools.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 开机自动套用（3.0.0）。
 *
 * sysfs 写入在重启后全部失效。这里把用户**最近一次成功应用**的调优项
 * （调优预设、充电限流、ZRAM 算法、swappiness、I/O 调度、冻结列表）在开机后重放一次，
 * 并产出逐项报告（✓ / ✗）持久化，供「开机自动套用」页展示。
 *
 * 也可以在页面上「立即执行一次」，不必重启手机就能验证配置是否有效。
 */
object BootApply {

    /** 分项键。 */
    enum class Item(val key: String, val label: String) {
        Preset("preset", "调优预设"),
        Charge("charge", "充电限流"),
        Zram("zram", "ZRAM 算法与 swappiness"),
        Io("io", "I/O 调度器"),
        Freeze("freeze", "冻结列表"),
    }

    /**
     * 执行一次。阻塞，需在后台协程调用。
     *
     * @param boot 是否由开机广播触发：是则先等待提权通道就绪（Magisk / KernelSU 的 su
     *   在开机广播时可能尚未完成初始化，最多等 60 秒）。
     */
    suspend fun run(ctx: Context, boot: Boolean): String = withContext(Dispatchers.IO) {
        val log = ArrayList<String>()
        // 冷启动（开机广播）时提权后端还没装好。只走 restoreIfConfigured()：
        // 它仅在用户此前存过 ROOT 模式时才探测 su，不会在无人值守的开机阶段弹授权框
        // （2.x 的教训：开机弹框无人可点，进程卡死在启动阶段）。
        // Magisk / KernelSU 的 su 在开机广播时可能尚未就绪，最多重试 60 秒。
        var waited = 0
        while (!Shell.isPrivilegeAvailable(force = true)) {
            if (PrivilegeManager.restoreIfConfigured()) break
            if (!boot || waited >= 60) break
            delay(5_000L)
            waited += 5
        }
        if (!Shell.isPrivilegeAvailable(force = true)) {
            val report = "未执行：Root 不可用"
            Preferences.setBootApplyReport(ctx, report, System.currentTimeMillis())
            return@withContext report
        }

        if (Preferences.bootApplyItem(ctx, Item.Preset.key)) {
            val preset = TuningPreset.fromName(Preferences.tuningPreset(ctx))
            if (preset != null) {
                log += "【调优预设：${preset.label}】"
                log += TuningExtras.applyPreset(preset)
            } else log += "调优预设：未设置，跳过"
        }
        if (Preferences.bootApplyItem(ctx, Item.Charge.key)) {
            val ma = Preferences.chargeLimitMa(ctx)
            log += if (ma > 0) ChargeControl.setCurrentLimit(ma).describe("充电限流 $ma mA")
            else "充电限流：未设置，跳过"
        }
        if (Preferences.bootApplyItem(ctx, Item.Zram.key)) {
            val algo = Preferences.zramAlgorithm(ctx)
            if (algo != null) log += ZramAdvanced.setAlgorithm(algo) else log += "ZRAM 算法：未设置，跳过"
            val sw = Preferences.savedSwappiness(ctx)
            if (sw >= 0) {
                val (req, got) = MemDataSource.setSwappiness(sw)
                log += "swappiness → $req " + if (req == got) "✓" else "✗（回读为 $got）"
            }
        }
        if (Preferences.bootApplyItem(ctx, Item.Io.key)) {
            val io = Preferences.ioScheduler(ctx)
            log += if (io != null) TuningExtras.setIoScheduler(io).describe("I/O 调度器")
            else "I/O 调度器：未设置，跳过"
        }
        if (Preferences.bootApplyItem(ctx, Item.Freeze.key)) {
            val list = Preferences.frozenList(ctx)
            val mode = AppManager.FreezeMode.from(Preferences.freezeMode(ctx))
            var ok = 0
            for (pkg in list) if (AppManager.freeze(pkg, mode).success) ok++
            log += "冻结列表 → $ok / ${list.size} 个应用" + if (ok == list.size) " ✓" else " ✗"
        }
        val fail = log.count { "✗" in it }
        val head = (if (boot) "开机套用" else "手动执行") + " · " +
            (if (fail == 0) "全部成功" else "$fail 项未生效")
        val report = head + "\n" + log.joinToString("\n")
        Preferences.setBootApplyReport(ctx, report, System.currentTimeMillis())
        PrivilegeLog.i("BootApply", head)
        report
    }

    fun formatTime(ms: Long): String =
        if (ms <= 0) "尚未执行" else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(ms))
}
