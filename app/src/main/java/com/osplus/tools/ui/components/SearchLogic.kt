package com.osplus.tools.ui.components

/**
 * cmdk 风格即时过滤：完全匹配 > 前缀 > 包含；标签优先于包名。
 */
object SearchLogic {
    fun matches(query: String, vararg fields: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return fields.any { it.contains(q, ignoreCase = true) }
    }

    fun rank(query: String, label: String, secondary: String = ""): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 0
        val l = label.lowercase()
        val s = secondary.lowercase()
        return when {
            l == q || s == q -> 0
            l.startsWith(q) -> 1
            s.startsWith(q) -> 2
            l.contains(q) -> 3
            s.contains(q) -> 4
            else -> Int.MAX_VALUE
        }
    }

    fun <T> filterRanked(
        items: List<T>,
        query: String,
        label: (T) -> String,
        secondary: (T) -> String = { "" },
        extraMatch: (T) -> Boolean = { true },
    ): List<T> {
        val q = query.trim()
        return items.asSequence()
            .filter(extraMatch)
            .filter { matches(q, label(it), secondary(it)) }
            .sortedWith(compareBy({ rank(q, label(it), secondary(it)) }, { label(it).lowercase() }))
            .toList()
    }
}
