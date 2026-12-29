package com.osplus.tools.ui.components

/**
 * NumberFlow 纯逻辑：判断哪些读数可以滚数字、拆字形、比较升降趋势。
 * 不含 Compose，便于 JVM 单元测试。
 */
object NumberFlowLogic {
    private val CORE = Regex("""^(\D*?)([+-]?\d+(?:[.,]\d+)?)(.*)$""")

    data class Parts(val prefix: String, val number: String, val suffix: String)

    fun split(text: String): Parts? {
        val t = text.trim()
        if (t.isEmpty() || t == "--" || t == "-" || t == "—") return null
        val m = CORE.matchEntire(t) ?: return null
        val prefix = m.groupValues[1]
        val number = m.groupValues[2]
        val suffix = m.groupValues[3]
        if (prefix.any { it.isDigit() } || suffix.any { it.isDigit() }) return null
        return Parts(prefix, number, suffix)
    }

    fun isRollable(text: String): Boolean = split(text) != null

    fun glyphs(text: String): List<Char> = text.trim().toList()

    fun numericValue(text: String): Double? {
        val number = split(text)?.number ?: text.trim()
        return number.replace(',', '.').toDoubleOrNull()
    }

    /** 1 = 上升，-1 = 下降，0 = 无法比较或持平。 */
    fun trend(previous: String, next: String): Int {
        val a = numericValue(previous) ?: return 0
        val b = numericValue(next) ?: return 0
        return when {
            b > a -> 1
            b < a -> -1
            else -> 0
        }
    }

    /**
     * 把当前轮盘位置 [from] 动画到目标数字 [digit]。
     * 上升且目标更小则越过 9→0；下降且目标更大则越过 0→9。
     */
    fun wheelTarget(from: Float, digit: Int, trend: Int): Float {
        val current = ((from % 10f) + 10f) % 10f
        var target = digit.toFloat()
        if (trend > 0 && target + 0.001f < current) target += 10f
        if (trend < 0 && target - 0.001f > current) target -= 10f
        return target
    }

    fun normalizeWheel(value: Float): Float = ((value % 10f) + 10f) % 10f
}
