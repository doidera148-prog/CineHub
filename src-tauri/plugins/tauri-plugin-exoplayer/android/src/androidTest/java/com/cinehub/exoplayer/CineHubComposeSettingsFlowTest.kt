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

            // Navegação real por DPAD: o foco deve alcançar os controles da tela,
            // sem fechar a Activity nem perder o conteúdo das preferências.
            repeat(5) {
                device.pressDPadDown()
                device.waitForIdle()
            }
            val focused = device.findObject(By.focused(true))
            assertNotNull("Algum controle Compose deve receber foco pelo D-pad", focused)

            val consent = device.findObject(By.textContains("Compartilhar diagnósticos técnicos: Desligado"))
            assertNotNull(consent)
            consent.click()
            assertNotNull(
                "A alternância deve refletir o consentimento ligado",
                device.wait(Until.findObject(By.textContains("Compartilhar diagnósticos técnicos: Ligado")), 5_000),
            )
            device.findObject(By.textContains("Compartilhar diagnósticos técnicos: Ligado")).click()
            assertNotNull(
                "O consentimento deve poder ser revogado antes de salvar",
                device.wait(Until.findObject(By.textContains("Compartilhar diagnósticos técnicos: Desligado")), 5_000),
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
                """{"theme":"dark","subtitleLanguage":"en","skipSegments":false,"telemetryEnabled":true}""",
            )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            lateinit var launchedActivity: CineHubComposeShellActivity
            scenario.onActivity { launchedActivity = it }
            val device = UiDevice.getInstance(instrumentation)
            val advanced = device.wait(
                Until.findObject(By.textContains("Mais configurações")),
                10_000,
            )
            assertNotNull("A navegação para configurações avançadas deve estar disponível", advanced)
            advanced.click()
            device.waitForIdle()
            assertTrue("A ação avançada deve encerrar a tela Compose", launchedActivity.isFinishing || launchedActivity.isDestroyed)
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
            val save = device.wait(Until.findObject(By.text("Salvar configurações")), 10_000)
            assertNotNull("O botão Salvar precisa estar disponível", save)
            save.click()
            device.waitForIdle()
            assertTrue("Salvar deve encerrar a Activity com o resultado", launchedActivity.isFinishing || launchedActivity.isDestroyed)
        }
    }
}
