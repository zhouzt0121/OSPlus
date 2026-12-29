package com.osplus.tools.core

import com.osplus.tools.core.fps.RustCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 带回读校验的写入（3.0.0 新功能共用）。
 *
 * 沿用 2.x 的硬规则：**写入的退出码不可信**——`sh -c "echo x > node"` 在重定向失败时
 * 仍可能返回 0；厂商内核还会静默钳位（写 3000000 读回 2500000）。
 * 因此所有「调优」类写入都以回读结果为准，界面展示的是回读值而不是请求值。
 *
 * 选择器解析 / 回读比较的纯逻辑优先走 [RustCore]（native/fps-core），
 * .so 不可用时回退到下方 Kotlin 实现（JVM 单测）。
 */
object SysfsWriter {

    /** 一次写入的结论。 */
    data class WriteResult(
        val path: String,
        val requested: String,
        /** 回读值；节点不可读时为 null */
        val readBack: String?,
        val ok: Boolean,
    ) {
        /** 一行人话，用于操作日志。 */
        fun describe(label: String = path): String = when {
            ok -> "$label → $requested ✓"
            readBack == null -> "$label → $requested ✗（节点不可读或不存在）"
            else -> "$label → $requested ✗（回读为 $readBack）"
        }
    }

    /**
     * 写入并回读。
     *
     * @param match 回读值与请求值的比较规则，默认去空白后相等；
     *   选择器类节点（I/O 调度器、ZRAM 算法）读回是 `a [b] c`，用 [bracketSelected]。
     */
    suspend fun write(
        path: String,
        value: String,
        match: (requested: String, readBack: String) -> Boolean = { r, b -> r.trim() == b.trim() },
    ): WriteResult = withContext(Dispatchers.IO) {
        Shell.writeNode(path, value)
        val back = Shell.readNode(path)
        val ok = when {
            back == null -> false
            // Prefer Rust verdict when the caller uses the default exact match or selectorMatch
            match === selectorMatch -> RustCore.writeOk(value, back, selector = true) ?: match(value, back)
            else -> match(value, back)
        }
        WriteResult(path, value, back, ok)
    }

    /** `a [b] c` 形式的选择器：方括号里的就是当前生效项。 */
    fun bracketSelected(raw: String): String? =
        RustCore.bracketSelected(raw) ?: BRACKET.find(raw)?.groupValues?.get(1)?.trim()

    /** 选择器节点的比较规则。 */
    val selectorMatch: (String, String) -> Boolean = { r, b ->
        RustCore.writeOk(r, b, selector = true) ?: ((bracketSelected(b) ?: b.trim()) == r.trim())
    }

    /** 选择器节点的可选项（去掉方括号）。 */
    fun selectorOptions(raw: String?): List<String> =
        RustCore.selectorOptions(raw)
            ?: raw.orEmpty().replace("[", " ").replace("]", " ")
                .split(Regex("\\s+")).filter { it.isNotBlank() }

    /**
     * 逐个候选路径 try-read，返回第一个能读出内容的。
     *
     * 不能用 `[ -e ]` / `File.exists()` 判存在性：SELinux 拒绝父目录遍历时恒假，
     * 可用节点会被误判为不存在（2.7.0 帧率节点踩过的坑）。try-read 是唯一可靠的探测。
     */
    suspend fun firstReadable(paths: List<String>): Pair<String, String>? {
        for (p in paths) {
            val v = Shell.readNode(p)
            if (!v.isNullOrBlank()) return p to v
        }
        return null
    }

    private val BRACKET = Regex("""\[([^\]]+)]""")
}
