package com.osplus.tools.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.osplus.tools.core.Preferences
import com.osplus.tools.ui.OsPlusApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class SmokeScreenshotTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun smoke() {
        Preferences.setAutoRefreshEnabled(ApplicationProvider.getApplicationContext(), false)
        rule.setContent { OsPlusApp() }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/screens/smoke.png")
    }
}
