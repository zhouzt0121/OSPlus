package com.osplus.tools

import com.osplus.tools.ui.components.WriteVerdict
import com.osplus.tools.ui.components.freshReadback
import com.osplus.tools.ui.components.writeVerdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** 调优写入面板的回读来源：只取本次新出现的结果，旧日志绝不当成这次的结论。 */
class FreshReadbackTest {
    private val old = listOf("CPU4 下线 → 0 ✓")

    @Test fun newHeadLineIsTheVerdict() {
        val after = listOf("CPUSET top-app → 0-3 ✗（回读为 0-7）") + old
        val rb = freshReadback(old, after, null)
        assertEquals(listOf(after.first()), rb)
        assertEquals(WriteVerdict.Failed, writeVerdict(rb))
    }

    @Test fun unchangedLogFallsBackToMessageAsFailure() {
        val rb = freshReadback(old, old, "请先打开闸门")
        assertEquals(listOf("✗ 请先打开闸门"), rb)
        assertEquals(WriteVerdict.Failed, writeVerdict(rb))
    }

    @Test fun unchangedLogWithoutMessageIsUnknown() {
        assertEquals(WriteVerdict.Unknown, writeVerdict(freshReadback(old, old, null)))
    }
}
