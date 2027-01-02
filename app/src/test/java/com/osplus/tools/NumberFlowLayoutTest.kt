package com.osplus.tools

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.osplus.tools.ui.components.NumberFlowText
import com.osplus.tools.ui.components.Reading
import com.osplus.tools.ui.components.Text
import com.osplus.tools.ui.theme.LocalReduceMotion
import com.osplus.tools.ui.theme.OSPlusTheme
import com.osplus.tools.ui.theme.OsType
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class NumberFlowLayoutTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun reading_keepsDigitsAndUnitOnOneLine() {
        rule.setContent {
            OSPlusTheme {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Reading(value = "38.6", unit = "℃", style = OsType.metricM)
                }
            }
        }
        rule.waitForIdle()

        val digits = rule.onNodeWithContentDescription("38.6").getUnclippedBoundsInRoot()
        val unit = rule.onNodeWithContentDescription("unit:℃").getUnclippedBoundsInRoot()

        val digitHeight = digits.height
        val unitHeight = unit.height
        assertTrue("digit height $digitHeight should stay single-line", digitHeight < 48.dp)
        assertTrue("unit height $unitHeight should stay single-line", unitHeight < 48.dp)
        assertTrue(
            "digit/unit heights should match within 12.dp, got $digitHeight vs $unitHeight",
            abs((digitHeight - unitHeight).value) <= 12f,
        )
        assertTrue(
            "digit top ${digits.top} and unit top ${unit.top} should share the same line",
            abs((digits.top - unit.top).value) <= 8f,
        )
        assertTrue(
            "digit bottom ${digits.bottom} and unit bottom ${unit.bottom} should share the same line",
            abs((digits.bottom - unit.bottom).value) <= 10f,
        )
        assertTrue(
            "digits must not drop below the unit by a wheel height",
            digits.top < unit.bottom && unit.top < digits.bottom,
        )
    }

    @Test
    fun numberFlow_andSiblingUnit_alignByBaseline() {
        rule.setContent {
            OSPlusTheme {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        NumberFlowText(
                            text = "44.0",
                            style = OsType.metricL,
                            color = androidx.compose.ui.graphics.Color.Black,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Text(
                            text = "GB",
                            style = OsType.caption,
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val digits = rule.onNodeWithContentDescription("44.0").getUnclippedBoundsInRoot()
        assertTrue("NumberFlow height ${digits.height} must be one line, not an 11-digit wheel", digits.height < 56.dp)
    }
}
