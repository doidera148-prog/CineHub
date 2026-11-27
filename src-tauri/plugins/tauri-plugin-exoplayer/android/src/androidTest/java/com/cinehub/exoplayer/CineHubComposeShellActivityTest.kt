package com.cinehub.exoplayer

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class CineHubComposeShellActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubComposeShellActivity>()

    @Test
    fun dpadMovesFocusAcrossAvailablePrimaryControlsWithoutCatalogData() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-featured").assertIsFocused()

        composeRule.onNodeWithTag("compose-featured").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-close").assertIsFocused()

        composeRule.onNodeWithTag("compose-close").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-featured").assertIsFocused()
    }

    @Test
    fun focusIsRestoredAfterActivityRecreation() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-featured").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-close").assertIsFocused()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-close").assertIsFocused()
    }

    @Test
    fun backKeyFinishesThePreviewActivity() {
        val activityBeforeBack = composeRule.activity
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activityBeforeBack.onBackPressedDispatcher.onBackPressed()
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(activityBeforeBack.isFinishing || activityBeforeBack.isDestroyed)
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

    @Test
    fun realCatalogSnapshotIsParsedAndActivityRemainsOpen() {
        val payload = """{"rows":[{"title":"Catálogo de teste","metas":[{"id":"tt123","name":"Filme de teste","releaseInfo":"2026","type":"movie"}]}]}"""
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = android.content.Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_HOME_PAYLOAD, payload)

        androidx.test.core.app.ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                org.junit.Assert.assertEquals(1, activity.loadedCatalogCount)
                org.junit.Assert.assertFalse(activity.isFinishing)
            }
        }
    }

}
