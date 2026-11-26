package com.cinehub.exoplayer

import android.content.Intent
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CineHubComposeShellActivityTest {
    @Test
    fun composeShellParsesCatalogSnapshotAndRemainsAliveDuringDpadNavigation() {
        val payload = """{"rows":[{"title":"Catálogo real de teste","metas":[{"name":"Título real de teste","releaseInfo":"2026","type":"movie"}]}]}"""
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_HOME_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.waitForIdleSync()

            scenario.onActivity { activity ->
                assertEquals("The Activity must parse the real catalog snapshot", 1, activity.loadedCatalogCount)
                assertFalse("Compose preview must remain open", activity.isFinishing)
            }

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

    @Test
    fun malformedSnapshotIsRejectedWithoutCrashingTheActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_HOME_PAYLOAD, "{invalid-json")

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(0, activity.loadedCatalogCount)
                assertFalse(activity.isFinishing)
            }
        }
    }

    @Test
    fun oversizedSnapshotIsRejectedWithoutCrashingTheActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(
                CineHubComposeShellActivity.EXTRA_HOME_PAYLOAD,
                "x".repeat(CineHubComposeShellActivity.MAX_PAYLOAD_CHARS + 1),
            )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(0, activity.loadedCatalogCount)
                assertFalse(activity.isFinishing)
            }
        }
    }
}
