package com.cinehub.exoplayer

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubComposeSettingsFlowTest {
    private fun focusTextWithDpad(device: UiDevice, phrase: String, maxAttempts: Int = 64): Boolean {
        repeat(maxAttempts) {
            val focused = device.findObject(By.focused(true))
            if (focused?.text.orEmpty().contains(phrase)) return true
            device.pressDPadDown()
            device.waitForIdle()
        }
        return device.findObject(By.focused(true))?.text.orEmpty().contains(phrase)
    }

    @Test
    fun settingsControlsAreReachableWithDpadAndConsentCanBeToggled() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val payload = """{"theme":"system","subtitleLanguage":"pt","skipSegments":true,"telemetryEnabled":false}"""
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "O controle de consentimento precisa estar visível",
                device.wait(Until.findObject(By.textContains("Compartilhar diagnósticos técnicos: Desligado")), 10_000),
            )

            // A tela define foco inicial no primeiro controle e mantém todos os
            // controles da lista em um único grupo de navegação/rolagem DPAD.
            assertTrue(
                "O D-pad precisa alcançar o controle de consentimento",
                focusTextWithDpad(device, "Compartilhar diagnósticos técnicos"),
            )

            device.pressDPadCenter()
            val enabledConsent = device.wait(
                Until.findObject(By.textContains("Compartilhar diagnósticos técnicos: Ligado")),
                5_000,
            )
            assertNotNull(
                "A alternância por D-pad deve refletir o consentimento ligado",
                enabledConsent,
            )

            // A recomposição deve preservar o foco no mesmo controle para permitir
            // revogação pela mesma ação de D-pad, sem clicar diretamente no nó.
            val enabledFocused = device.wait(
                Until.findObject(By.focused(true)),
                5_000,
            )
            assertTrue(
                "O foco deve permanecer no controle de consentimento após recompor",
                enabledFocused?.text.orEmpty().contains("Compartilhar diagnósticos técnicos: Ligado"),
            )
            device.pressDPadCenter()
            device.waitForIdle()
            val disabledAgain = device.wait(
                Until.findObject(By.textContains("Compartilhar diagnósticos técnicos: Desligado")),
                5_000,
            )
            assertNotNull(
                "O consentimento deve poder ser revogado antes de salvar",
                disabledAgain,
            )
            assertTrue(
                "O estado Ligado deve desaparecer após revogar o consentimento",
                device.findObject(By.textContains("Compartilhar diagnósticos técnicos: Ligado")) == null,
            )
            scenario.onActivity { activity ->
                assertFalse("A tela deve permanecer aberta até salvar ou sair", activity.isFinishing)
            }
        }
    }

    @Test
    fun advancedSettingsActionReturnsToCallerInsteadOfSavingSnapshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(
                CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD,
                """{"theme":"dark","subtitleLanguage":"en","skipSegments":false,"telemetryEnabled":true,"message":"Operação concluída na sessão Compose."}""",
            )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            lateinit var launchedActivity: CineHubComposeShellActivity
            scenario.onActivity { launchedActivity = it }
            val device = UiDevice.getInstance(instrumentation)
            assertTrue(
                "O D-pad precisa alcançar as opções avançadas depois de rolar a lista",
                focusTextWithDpad(device, "Mais configurações"),
            )
            device.pressDPadCenter()
            device.waitForIdle()
            assertNotNull(
                "A explicação completa de privacidade deve permanecer na tela nativa",
                device.wait(Until.findObject(By.textContains("Cloudflare KV")), 5_000),
            )
            assertNotNull(
                "Mensagens de sucesso/erro devem ser exibidas dentro do Compose, sem depender do toast WebView",
                device.wait(Until.findObject(By.text("Operação concluída na sessão Compose.")), 5_000),
            )
            assertNotNull(
                "O atalho para a biblioteca deve estar disponível nas opções avançadas",
                device.findObject(By.text("Abrir biblioteca")),
            )
            assertNotNull(
                "A exportação de diagnóstico deve estar disponível nas opções avançadas",
                device.findObject(By.text("Exportar diagnóstico")),
            )
            assertFalse("Expandir opções avançadas não pode encerrar a Activity", launchedActivity.isFinishing)
        }
    }

    @Test
    fun saveActionClosesSettingsOnlyAfterUserConfirms() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(
                CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD,
                """{"theme":"system","subtitleLanguage":"pt","skipSegments":true,"telemetryEnabled":false}""",
            )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            lateinit var launchedActivity: CineHubComposeShellActivity
            scenario.onActivity { launchedActivity = it }
            val device = UiDevice.getInstance(instrumentation)
            assertFalse("A tela não pode fechar sem confirmação", launchedActivity.isFinishing)

            assertTrue(
                "O D-pad precisa alcançar o botão Salvar depois da rolagem",
                focusTextWithDpad(device, "Salvar configurações"),
            )
            device.pressDPadCenter()

            assertTrue(
                "Salvar deve devolver o resultado e encerrar a Activity",
                device.wait(Until.gone(By.text("Salvar configurações")), 5_000),
            )
            device.waitForIdle()
            assertTrue(
                "A Activity deve finalizar somente após a ação Salvar",
                launchedActivity.isFinishing || launchedActivity.isDestroyed,
            )
        }
    }
}
