package com.cinehub.exoplayer

import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CineHubComposeShellActivityTest {
    @Test
    fun composeShellLaunchesAndRemainsAliveDuringDpadNavigation() {
        ActivityScenario.launch(CineHubComposeShellActivity::class.java).use { scenario ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.waitForIdleSync()

            listOf(
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_CENTER,
            ).forEach { keyCode ->
                instrumentation.sendKeyDownUpSync(keyCode)
                instrumentation.waitForIdleSync()
            }

            scenario.onActivity { activity ->
                assertFalse("Compose preview must remain open during D-pad navigation", activity.isFinishing)
            }
        }
    }
}
