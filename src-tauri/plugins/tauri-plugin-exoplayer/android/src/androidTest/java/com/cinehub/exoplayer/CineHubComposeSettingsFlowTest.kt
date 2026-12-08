package com.cinehub.exoplayer

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubComposeSettingsFlowTest {
    @Test
    fun activitySemanticsConfirmsInitialBackButtonFocus() {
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
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "A Activity real deve iniciar com foco Compose no botão Voltar",
                device.wait(Until.findObject(By.desc("cinehub-focus:back")), 10_000)
            )

            // O foco semântico só muda para cinehub-focus:* após onFocusChanged.
            // Verifique também a primeira transição para garantir que o foco
            // inicial não foi apenas anunciado como uma solicitação enviada.
            device.pressDPadDown()
            assertNotNull(
                "O primeiro DOWN deve mover o foco real do Voltar para o tema",
                device.wait(Until.findObject(By.desc("cinehub-focus:theme")), 5_000)
            )
        }
    }

    @Test
    fun updateChannelCanBeFocusedWithTvRemote() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, CineHubTvDpadTestHostActivity::class.java)
                .putExtra(CineHubTvDpadTestHostActivity.EXTRA_SETTINGS_TEST, true)

        ActivityScenario.launch<CineHubTvDpadTestHostActivity>(intent).use {
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "Settings must initially focus the Back button",
                device.wait(Until.findObject(By.desc("cinehub-focus:back")), 15_000)
            )
            repeat(6) {
                device.pressDPadDown()
                instrumentation.waitForIdleSync()
            }
            assertNotNull(
                "Advanced settings must receive focus before expansion",
                device.wait(Until.findObject(By.desc("cinehub-focus:advanced")), 3_000)
            )
            device.pressDPadCenter()
            instrumentation.waitForIdleSync()
            repeat(3) {
                device.pressDPadDown()
                instrumentation.waitForIdleSync()
            }
            assertNotNull(
                "Stable channel must be reachable after expanding advanced settings",
                device.wait(
                    Until.findObject(By.desc("cinehub-focus:update-channel-stable")),
                    3_000
                )
            )
            device.pressDPadRight()
            instrumentation.waitForIdleSync()
            assertNotNull(
                "Right must move focus to the Beta channel",
                device.wait(
                    Until.findObject(By.desc("cinehub-focus:update-channel-beta")),
                    3_000
                )
            )
            device.pressDPadLeft()
            instrumentation.waitForIdleSync()
            assertNotNull(
                "Left must return focus to the Stable channel",
                device.wait(
                    Until.findObject(By.desc("cinehub-focus:update-channel-stable")),
                    3_000
                )
            )
        }
    }

    @Test
    fun updateChannelSelectionChangesToBetaAfterDpadCenter() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, CineHubTvDpadTestHostActivity::class.java)
                .putExtra(CineHubTvDpadTestHostActivity.EXTRA_SETTINGS_TEST, true)

        ActivityScenario.launch<CineHubTvDpadTestHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "Settings must initially focus the Back button",
                device.wait(Until.findObject(By.desc("cinehub-focus:back")), 15_000)
            )
            repeat(6) {
                device.pressDPadDown()
                instrumentation.waitForIdleSync()
            }
            assertNotNull(
                "Advanced settings must receive focus before expansion",
                device.wait(Until.findObject(By.desc("cinehub-focus:advanced")), 3_000)
            )
            device.pressDPadCenter()
            instrumentation.waitForIdleSync()
            repeat(3) {
                device.pressDPadDown()
                instrumentation.waitForIdleSync()
            }
            assertNotNull(
                "Stable channel must be reachable after expanding advanced settings",
                device.wait(
                    Until.findObject(By.desc("cinehub-focus:update-channel-stable")),
                    3_000
                )
            )
            device.pressDPadRight()
            instrumentation.waitForIdleSync()
            assertNotNull(
                "Beta channel must receive focus before selection",
                device.wait(
                    Until.findObject(By.desc("cinehub-focus:update-channel-beta")),
                    3_000
                )
            )
            val betaBeforeSelection = device.wait(
                Until.findObject(By.desc("cinehub-focus:update-channel-beta")),
                3_000
            )
            assertNotNull("Beta must remain the focused channel option", betaBeforeSelection)
            assertFalse(
                "Beta must be exposed as unselected before confirmation",
                betaBeforeSelection.isSelected()
            )

            device.pressDPadCenter()
            instrumentation.waitForIdleSync()
            // Verify the click callback and the updated accessibility selection state.
            scenario.onActivity { activity ->
                assertEquals(
                    "D-pad Center must invoke the Beta channel callback",
                    "beta",
                    activity.updateChannel
                )
            }
            val betaAfterSelection = device.wait(
                Until.findObject(By.desc("cinehub-focus:update-channel-beta")),
                3_000
            )
            assertNotNull("The selected Beta option must remain accessible", betaAfterSelection)
            assertTrue(
                "Selecting Beta must update the selected channel semantics",
                betaAfterSelection.isSelected()
            )
        }
    }
}
