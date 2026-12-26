package com.cinehub.exoplayer

import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CineHubComposeTelemetryConsentTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun waitForDecision(expected: Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (
            SystemClock.elapsedRealtime() < deadline &&
            ComposeTelemetryConsentHostActivity.lastDecision != expected
        ) {
            SystemClock.sleep(50)
        }
        assertEquals(
            "O callback de consentimento não registrou a decisão esperada",
            expected,
            ComposeTelemetryConsentHostActivity.lastDecision
        )
    }

    @Test
    fun firstRunConsentExplainsDataAndAllowsExplicitDenial() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, ComposeTelemetryConsentHostActivity::class.java)
        ComposeTelemetryConsentHostActivity.lastDecision = null

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use {
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Ajude a melhorar o CineHub").assertExists()
            composeRule.onNodeWithText(
                "Cloudflare KV por até 2 minutos",
                substring = true
            ).assertExists()
            composeRule.onNodeWithTag("compose-telemetry-consent-deny").performClick()
            waitForDecision(false)
        }
    }

    @Test
    fun firstRunConsentCanBeExplicitlyAllowed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, ComposeTelemetryConsentHostActivity::class.java)
        ComposeTelemetryConsentHostActivity.lastDecision = null

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use {
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("compose-telemetry-consent-allow").performClick()
            waitForDecision(true)
        }
    }

    @Test
    fun consentStorageFailureMessageIsVisibleInNativeCompose() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent =
            Intent(context, ComposeTelemetryConsentHostActivity::class.java)
                .putExtra(
                    ComposeTelemetryConsentHostActivity.EXTRA_MESSAGE,
                    "Não foi possível salvar sua escolha. O consentimento continua pendente."
                )

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use {
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("compose-telemetry-consent-status").assertTextEquals(
                "Não foi possível salvar sua escolha. O consentimento continua pendente."
            )
            composeRule.onNodeWithTag("compose-telemetry-consent-deny").assertExists()
        }
    }
}
