package com.cinehub.exoplayer

import android.view.KeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class CineHubComposeShellActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubComposeShellActivity>()

    @Test
    fun dpadMovesFocusAcrossTheExplicitFocusGraph() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-featured").assertIsFocused()

        composeRule.onNodeWithTag("compose-featured").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-first-catalog-tile").assertIsFocused()

        composeRule.onNodeWithTag("compose-first-catalog-tile").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionRight)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-second-catalog-tile").assertIsFocused()

        composeRule.onNodeWithTag("compose-second-catalog-tile").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionLeft)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-first-catalog-tile").assertIsFocused()

        composeRule.onNodeWithTag("compose-first-catalog-tile").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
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
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-first-catalog-tile").assertIsFocused()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-first-catalog-tile").assertIsFocused()
    }

    @Test
    fun backKeyFinishesThePreviewActivity() {
        val activityBeforeBack = composeRule.activity
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(activityBeforeBack.isFinishing)
    }
}
