package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class CineHubComposeTelemetryConsentTest {
    @Test
    fun firstRunConsentExplainsDataAndAllowsExplicitDenial() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent = Intent(context, ComposeTelemetryConsentHostActivity::class.java)

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "O consentimento inicial deve ser apresentado pela UI nativa",
                device.wait(Until.findObject(By.text("Ajude a melhorar o CineHub")), 10_000),
            )
            assertNotNull(
                "A explicação de privacidade deve mencionar retenção temporária",
                device.wait(Until.findObject(By.textContains("Cloudflare KV por até 2 minutos")), 5_000),
            )
            val deny = device.wait(Until.findObject(By.text("Não permitir")), 5_000)
            assertNotNull(deny)
            deny.click()
            device.waitForIdle()
            scenario.onActivity { activity ->
                assertEquals(Activity.RESULT_OK, activity.resultCode)
                assertEquals(
                    false,
                    activity.intent.getBooleanExtra(ComposeTelemetryConsentHostActivity.EXTRA_DECISION, true),
                )
            }
        }
    }

    @Test
    fun firstRunConsentCanBeExplicitlyAllowed() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent = Intent(context, ComposeTelemetryConsentHostActivity::class.java)

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            val allow = device.wait(Until.findObject(By.text("Permitir")), 10_000)
            assertNotNull(allow)
            allow.click()
            device.waitForIdle()
            scenario.onActivity { activity ->
                assertEquals(Activity.RESULT_OK, activity.resultCode)
                assertEquals(
                    true,
                    activity.intent.getBooleanExtra(ComposeTelemetryConsentHostActivity.EXTRA_DECISION, false),
                )
            }
        }
    }
}
