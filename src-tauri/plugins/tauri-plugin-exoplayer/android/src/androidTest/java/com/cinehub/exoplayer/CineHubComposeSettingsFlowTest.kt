package com.cinehub.exoplayer

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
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
}
