package com.cinehub.exoplayer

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
        val intent =
            Intent(context, ComposeTelemetryConsentHostActivity::class.java)
        ComposeTelemetryConsentHostActivity.lastDecision = null

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "O consentimento inicial deve ser apresentado pela UI nativa",
                device.wait(Until.findObject(By.text("Ajude a melhorar o CineHub")), 10_000)
            )
            assertNotNull(
                "A explicação de privacidade deve mencionar retenção temporária",
                device.wait(
                    Until.findObject(By.textContains("Cloudflare KV por até 2 minutos")),
                    5_000
                )
            )
            val deny =
                device.wait(Until.findObject(By.text("Não permitir")), 5_000)
            assertNotNull(deny)
            deny.click()
            assertEquals(
                "A Activity deve encerrar somente depois de registrar a decisão de negar",
                true,
                device.wait(
                    Until.gone(By.text("Ajude a melhorar o CineHub")),
                    5_000
                )
            )
            assertEquals(false, ComposeTelemetryConsentHostActivity.lastDecision)
        }
    }

    @Test
    fun firstRunConsentCanBeExplicitlyAllowed() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, ComposeTelemetryConsentHostActivity::class.java)
        ComposeTelemetryConsentHostActivity.lastDecision = null

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            val allow =
                device.wait(Until.findObject(By.text("Permitir")), 10_000)
            assertNotNull(allow)
            allow.click()
            assertEquals(
                "A Activity deve encerrar somente depois de registrar a decisão de permitir",
                true,
                device.wait(
                    Until.gone(By.text("Ajude a melhorar o CineHub")),
                    5_000
                )
            )
            assertEquals(true, ComposeTelemetryConsentHostActivity.lastDecision)
        }
    }

    @Test
    fun consentStorageFailureMessageIsVisibleInNativeCompose() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, ComposeTelemetryConsentHostActivity::class.java)
                .putExtra(
                    ComposeTelemetryConsentHostActivity.EXTRA_MESSAGE,
                    "Não foi possível salvar sua escolha. O consentimento continua pendente."
                )

        ActivityScenario.launch<ComposeTelemetryConsentHostActivity>(intent).use {
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "A falha de persistência precisa ser explicada na própria UI Compose",
                device.wait(
                    Until.findObject(
                        By.text(
                            "Não foi possível salvar sua escolha. " +
                                "O consentimento continua pendente."
                        )
                    ),
                    10_000
                )
            )
            assertNotNull(
                "O usuário ainda precisa poder negar o consentimento",
                device.findObject(By.text("Não permitir"))
            )
        }
    }
}
