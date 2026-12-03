package com.cinehub.exoplayer

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubComposeTelemetryConsentTest {
    @Test
    fun realGoogleTvLaunchAllowsConsentBeforeHomeNavigation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)

        // Este teste é executado depois de outros cenários instrumentados. Não
        // dependa do estado de consentimento deixado por um processo anterior:
        // o AVD é descartável e deve reproduzir sempre uma primeira inicialização.
        device.pressHome()
        val clearOutput = device.executeShellCommand("pm clear com.cinehub.app")
        assertTrue(
            "O estado first-run do app precisa ser restaurado antes do launcher: $clearOutput",
            clearOutput.contains("Success")
        )

        // O Android library test target não recebe necessariamente o launcher
        // Intent da aplicação hospedeira. Use o mesmo launcher Leanback validado
        // no smoke test do workflow, em vez de consultar o PackageManager do APK
        // de instrumentação.
        val launchOutput =
            device.executeShellCommand(
                "monkey -p com.cinehub.app " +
                    "-c android.intent.category.LEANBACK_LAUNCHER 1"
            )
        assertTrue(
            "O launcher Leanback do CineHub precisa iniciar a aplicação: $launchOutput",
            launchOutput.contains("Events injected: 1")
        )
        val consentTitle =
            device.wait(Until.findObject(By.text("Ajude a melhorar o CineHub")), 30_000)
        assertNotNull(
            "A inicialização real da Google TV deve apresentar o consentimento antes da Home",
            consentTitle
        )

        val allow = device.wait(Until.findObject(By.text("Permitir")), 10_000)
        assertNotNull(
            "O teste precisa localizar o botão Permitir na tela inicial do CineHub",
            allow
        )
        allow.click()
        device.waitForIdle()

        assertTrue(
            "A Home não pode ser testada enquanto o consentimento inicial continuar aberto",
            device.wait(Until.gone(By.text("Ajude a melhorar o CineHub")), 15_000)
        )
        assertNotNull(
            "Após permitir, a navegação principal do CineHub deve estar disponível",
            device.wait(Until.findObject(By.text("Home")), 10_000)
        )
        assertNotNull(
            "Após permitir, a navegação para Pesquisa deve estar disponível",
            device.wait(Until.findObject(By.text("Search")), 5_000)
        )

        // Só envia D-pad depois de provar que o consentimento foi fechado.
        device.pressDPadDown()
        device.waitForIdle()
        assertTrue(
            "O consentimento não pode reaparecer após a primeira tecla D-pad",
            device.wait(Until.gone(By.text("Ajude a melhorar o CineHub")), 3_000)
        )
    }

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
            device.waitForIdle()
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
            device.waitForIdle()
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
