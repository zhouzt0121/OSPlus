package com.osplus.tools

import com.osplus.tools.ui.components.WriteVerdict
import com.osplus.tools.ui.components.writeVerdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** 写入确认面板的回读结论只看执行层日志（DESIGN.md §3.9），不做乐观假设。 */
class WriteVerdictTest {
    @Test fun allOk() = assertEquals(WriteVerdict.Applied, writeVerdict(listOf("✓ CPU0-3 300–1800", "✓ CPU4-6")))
    @Test fun mixed() = assertEquals(WriteVerdict.Partial, writeVerdict(listOf("✓ CPU0-3", "✗ CPU7 回读不符")))
    @Test fun allFailed() = assertEquals(WriteVerdict.Failed, writeVerdict(listOf("✗ CPU0-3", "✗ CPU4-6")))
    @Test fun noReadback() = assertEquals(WriteVerdict.Unknown, writeVerdict(emptyList()))
    @Test fun noMarkers() = assertEquals(WriteVerdict.Unknown, writeVerdict(listOf("已跳过：节点不存在")))
}
