package com.cinehub.exoplayer

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test

class CineHubComposeAddonsFlowTest {
    @Test
    fun addonOperationStatusIsRenderedInCompose() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val payload = """
            {
              "title": "Addons",
              "installed": [{"id": "installed-0", "name": "Addon instalado", "description": ""}],
              "community": [],
              "message": "Addon instalado."
            }
        """.trimIndent()
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_ADDONS_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use {
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "O resultado da operação precisa aparecer na tela Addons nativa",
                device.wait(Until.findObject(By.text("Addon instalado.")), 10_000)
            )
            assertNotNull(
                "A lista de addons permanece disponível após a mensagem de status",
                device.findObject(By.text("Addon instalado"))
            )
        }
    }
    @Test
    fun emptyAddonStateExplainsAutomaticDefaultSetup() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val payload = """
            {
              "title": "Addons",
              "installed": [],
              "community": [],
              "message": ""
            }
        """.trimIndent()
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_ADDONS_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use {
            val device = UiDevice.getInstance(instrumentation)
            assertNotNull(
                "O estado vazio deve explicar a configuração automática dos catálogos padrão",
                device.wait(
                    Until.findObject(By.textContains("O CineHub tenta configurar automaticamente")),
                    10_000
                )
            )
            assertNotNull(
                "O catálogo da comunidade deve continuar disponível no onboarding",
                device.findObject(By.text("Catálogo da comunidade"))
            )
        }
    }

}
