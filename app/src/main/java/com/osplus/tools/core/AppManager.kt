package com.osplus.tools.core

import com.osplus.tools.core.fps.RustCore

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 应用管理（3.0.0）：冻结 / 解冻 + Dex2Oat 编译。
 *
 * 冻结有两种系统自带的方式，二者都不需要第三方模块：
 * - **挂起**（`pm suspend`）：图标保留并变灰，点开提示「已暂停」，数据与通知权限保留，
 *   随时 `pm unsuspend` 恢复。对用户最温和，作为默认；
 * - **停用**（`pm disable-user --user 0`）：图标从桌面消失，彻底不能被唤醒。
 *
 * 冻结后再 `am force-stop` 一次：挂起只阻止**后续**唤醒，已在运行的进程要再停一次才真正静默。
 */
object AppManager {

    /** 保护名单：冻结这些会导致系统界面、输入法、设置或 Google 服务不可用。 */
    val protectedPrefixes = listOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.launcher",
        "com.android.inputmethod",
        "com.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.oplus.launcher",
        "com.oplus.inputmethod",
        "com.oplus.battery",
        "com.coloros.safecenter",
        "com.sohu.inputmethod.sogouoem",
        "com.osplus.tools",
    )

    fun isProtected(pkg: String): Boolean =
        protectedPrefixes.any { pkg == it || pkg.startsWith("$it.") }

    enum class FreezeMode(val label: String, val summary: String) {
        Suspend("挂起", "pm suspend：图标变灰保留，随时恢复（推荐）"),
        Disable("停用", "pm disable-user：图标隐藏，彻底不可唤醒"),
        ;

        companion object {
            fun from(name: String?) = if (name == "disable") Disable else Suspend
        }
        val prefValue: String get() = if (this == Disable) "disable" else "suspend"
    }

    data class AppEntry(
        val packageName: String,
        val label: String,
        val system: Boolean,
        val suspended: Boolean,
        val disabled: Boolean,
        val protected: Boolean,
    ) {
        val frozen: Boolean get() = suspended || disabled
    }

    /**
     * 列出全部已安装应用。
     *
     * 已停用集合用 `pm list packages -d` 一次取回；已挂起集合解析一次 `dumpsys package`——
     * 逐个查询会为上百个应用各拉一次 su，列表直接卡死。
     */
    suspend fun list(ctx: Context): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = ctx.packageManager
        val apps = runCatching {
            pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES)
        }.getOrDefault(emptyList())
        val disabled = packageSet(Shell.run("pm list packages -d", root = true).stdout)
        val suspended = suspendedSet()
        apps.map { ai ->
            val sys = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            AppEntry(
                packageName = ai.packageName,
                label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName),
                system = sys,
                suspended = ai.packageName in suspended ||
                    (ai.flags and ApplicationInfo.FLAG_SUSPENDED) != 0,
                disabled = ai.packageName in disabled || !ai.enabled,
                protected = isProtected(ai.packageName),
            )
        }.sortedWith(compareBy<AppEntry> { !it.frozen }.thenBy { it.system }.thenBy { it.label.lowercase() })
    }

    /** `package:xxx` 行 → 包名集合（纯函数，便于测试）。 */
    fun packageSet(out: String): Set<String> =
        out.lineSequence().map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").substringBefore(' ').trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    /**
     * 已挂起应用集合：解析 `dumpsys package packages` 中
     * `Package [pkg]` 段落下的 `suspended=true`（user 0）。
     */
    suspend fun suspendedSet(): Set<String> {
        val out = Shell.runLong(
            "dumpsys package packages 2>/dev/null | grep -E '^  Package \\[|suspended=true'",
            timeoutMs = 15_000L,
        ).stdout
        return parseSuspended(out)
    }

    fun parseSuspended(out: String): Set<String> {
        RustCore.parseSuspended(out)?.let { return it }
        val set = HashSet<String>()
        var current: String? = null
        for (line in out.lineSequence()) {
            val m = Regex("Package \\[([^\\]]+)]").find(line)
            if (m != null) {
                current = m.groupValues[1]
                continue
            }
            if (current != null && line.contains("suspended=true")) set += current
        }
        return set
    }

    /** 冻结。受保护应用直接拒绝。 */
    suspend fun freeze(pkg: String, mode: FreezeMode): CommandResult {
        if (isProtected(pkg)) return CommandResult(false, "", "受保护应用，拒绝冻结")
        val cmd = when (mode) {
            FreezeMode.Suspend -> "pm suspend $pkg && (am force-stop $pkg || true)"
            FreezeMode.Disable -> "pm disable-user --user 0 $pkg && (am force-stop $pkg || true)"
        }
        return Shell.runLong(cmd, 15_000L)
    }

    /** 解冻：两种方式都撤销一次（用户可能换过冻结方式），并兜底 enable。 */
    suspend fun unfreeze(pkg: String): CommandResult =
        Shell.runLong("pm unsuspend $pkg 2>/dev/null; pm enable --user 0 $pkg 2>/dev/null; pm enable $pkg", 15_000L)

    // ───────────────────────── Dex2Oat ─────────────────────────

    /** 编译模式。 */
    enum class CompileMode(val filter: String, val label: String, val summary: String) {
        SpeedProfile("speed-profile", "按配置编译", "只编译常用代码，体积与速度兼顾（系统默认）"),
        Speed("speed", "全量编译", "编译全部代码，启动最快，占用空间更大"),
        Everything("everything", "全部编译", "连同不常用路径一起编译，耗时最长"),
        Verify("verify", "仅校验", "只做校验不编译，节省空间"),
        Reset("reset", "重置编译", "清除编译产物，回到安装时状态"),
    }

    /** 编译单个应用。`reset` 模式走 `compile --reset`。 */
    suspend fun compile(pkg: String, mode: CompileMode): CommandResult {
        val cmd = if (mode == CompileMode.Reset) "cmd package compile --reset $pkg"
        else "cmd package compile -m ${mode.filter} -f $pkg"
        // 大应用（游戏 / 微信）全量编译可超过一分钟
        return Shell.runLong(cmd, 180_000L)
    }

    /** 当前编译状态：`dumpsys package dexopt` 中该包的 `status=` 行。 */
    suspend fun compileStatus(pkg: String): String {
        val out = Shell.runLong("dumpsys package dexopt 2>/dev/null | grep -A6 '^  \\[$pkg\\]'", 15_000L).stdout
        return parseCompileStatus(out) ?: "未知"
    }

    fun parseCompileStatus(out: String): String? =
        RustCore.parseCompileStatus(out)
            ?: Regex("status=([a-z\\-]+)").find(out)?.groupValues?.get(1)

    /** 后台 dexopt 作业：系统空闲时的批量编译（等价于手机充电息屏时的自动优化）。 */
    suspend fun runBackgroundDexopt(): CommandResult =
        Shell.runLong("cmd package bg-dexopt-job", 30 * 60_000L)
}
