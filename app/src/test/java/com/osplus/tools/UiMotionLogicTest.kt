package com.osplus.tools

import androidx.compose.ui.unit.dp
import com.osplus.tools.ui.components.NumberFlowLogic
import com.osplus.tools.ui.components.SearchLogic
import com.osplus.tools.ui.components.ToastLogic
import com.osplus.tools.ui.components.Tone
import com.osplus.tools.ui.components.bottomContentPadding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiMotionLogicTest {
    @Test
    fun numberFlow_rollsPlainMetricsAndUnits() {
        assertTrue(NumberFlowLogic.isRollable("72.5"))
        assertTrue(NumberFlowLogic.isRollable("45%"))
        assertTrue(NumberFlowLogic.isRollable("12 条"))
        assertFalse(NumberFlowLogic.isRollable("--"))
        assertFalse(NumberFlowLogic.isRollable("无新帧"))
        assertFalse(NumberFlowLogic.isRollable("0-3"))
        assertEquals("12", NumberFlowLogic.split("12 条")?.number)
        assertEquals(" 条", NumberFlowLogic.split("12 条")?.suffix)
    }

    @Test
    fun numberFlow_trendAndWheelWrap() {
        assertEquals(1, NumberFlowLogic.trend("9", "10"))
        assertEquals(-1, NumberFlowLogic.trend("10", "9"))
        assertEquals(10f, NumberFlowLogic.wheelTarget(9f, 0, 1))
        assertEquals(-1f, NumberFlowLogic.wheelTarget(0f, 9, -1))
        assertEquals(0f, NumberFlowLogic.normalizeWheel(10f))
        assertEquals(9f, NumberFlowLogic.normalizeWheel(-1f))
        assertNull(NumberFlowLogic.split("--"))
    }

    @Test
    fun search_ranksPrefixAheadOfContains() {
        data class App(val label: String, val pkg: String)
        val apps = listOf(
            App("Chrome", "com.android.chrome"),
            App("Maps", "com.google.android.apps.maps"),
            App("Chromium", "org.chromium.chrome"),
        )
        val ranked = SearchLogic.filterRanked(apps, "ch", { it.label }, { it.pkg })
        assertEquals(listOf("Chrome", "Chromium"), ranked.map { it.label })
        assertFalse(SearchLogic.matches("zzz", "Chrome", "com.android.chrome"))
        assertTrue(SearchLogic.matches("42", "system", "pkg 42"))
    }

    @Test
    fun toast_dismissesOnDistanceOrVelocity() {
        assertTrue(ToastLogic.shouldDismiss(80f, 0f, 1f))
        assertTrue(ToastLogic.shouldDismiss(10f, 1200f, 1f))
        assertFalse(ToastLogic.shouldDismiss(20f, 100f, 1f))
        assertEquals(Tone.Warn, ToastLogic.toneFor("写入失败"))
        assertEquals(Tone.Ok, ToastLogic.toneFor("已复制到剪贴板"))
    }

    @Test
    fun bottomPadding_clearsFloatingTabBarWhenScaffoldUnderreports() {
        val padded = bottomContentPadding(
            scaffoldBottom = 0.dp,
            navigationBar = 48.dp,
            hasBottomBar = true,
            imeBottom = 0.dp,
        )
        assertTrue(padded >= 48.dp + 88.dp + 32.dp)
        val detail = bottomContentPadding(
            scaffoldBottom = 48.dp,
            navigationBar = 48.dp,
            hasBottomBar = false,
            imeBottom = 0.dp,
        )
        assertEquals(80.dp, detail)
    }
}
