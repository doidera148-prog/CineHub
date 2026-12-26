package com.cinehub.exoplayer

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class CineHubComposeSettingsFlowTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun assumeGoogleTvDpadContract() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(
            "O foco de controle remoto é validado no Google TV com FEATURE_LEANBACK.",
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        )
    }

    @Test
    fun activitySemanticsConfirmsInitialBackButtonFocus() {
        assumeGoogleTvDpadContract()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(
                    CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD,
                    """
                    {"theme":"system","subtitleLanguage":"pt","skipSegments":true,
                    "telemetryEnabled":false}
                """
                )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use {
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Voltar").assertIsFocused()

            val device = UiDevice.getInstance(instrumentation)
            device.pressDPadDown()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("✓ Automático").assertIsFocused()
        }
    }

    @Test
    fun updateChannelCanBeFocusedWithTvRemote() {
        assumeGoogleTvDpadContract()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, CineHubTvDpadTestHostActivity::class.java)
                .putExtra(CineHubTvDpadTestHostActivity.EXTRA_SETTINGS_TEST, true)

        ActivityScenario.launch<CineHubTvDpadTestHostActivity>(intent).use {
            val device = UiDevice.getInstance(instrumentation)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Voltar").assertIsFocused()

            repeat(6) {
                device.pressDPadDown()
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithText("Mais configurações").assertIsFocused()
            device.pressDPadCenter()
            composeRule.waitForIdle()

            repeat(3) {
                device.pressDPadDown()
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithText("✓ Estável").assertIsFocused()

            device.pressDPadRight()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Beta").assertIsFocused()

            device.pressDPadLeft()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("✓ Estável").assertIsFocused()
        }
    }

    @Test
    fun updateChannelSelectionChangesToBetaAfterDpadCenter() {
        assumeGoogleTvDpadContract()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, CineHubTvDpadTestHostActivity::class.java)
                .putExtra(CineHubTvDpadTestHostActivity.EXTRA_SETTINGS_TEST, true)

        ActivityScenario.launch<CineHubTvDpadTestHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Voltar").assertIsFocused()

            repeat(6) {
                device.pressDPadDown()
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithText("Mais configurações").assertIsFocused()
            device.pressDPadCenter()
            composeRule.waitForIdle()

            repeat(3) {
                device.pressDPadDown()
                composeRule.waitForIdle()
            }
            composeRule.onNodeWithText("✓ Estável").assertIsFocused()

            device.pressDPadRight()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Beta")
                .assertIsFocused()
                .assertIsNotSelected()

            device.pressDPadCenter()
            composeRule.waitForIdle()
            scenario.onActivity { activity ->
                assertEquals(
                    "D-pad Center must invoke the Beta channel callback",
                    "beta",
                    activity.updateChannel
                )
            }
            composeRule.onNodeWithText("✓ Beta")
                .assertIsFocused()
                .assertIsSelected()
        }
    }
}
