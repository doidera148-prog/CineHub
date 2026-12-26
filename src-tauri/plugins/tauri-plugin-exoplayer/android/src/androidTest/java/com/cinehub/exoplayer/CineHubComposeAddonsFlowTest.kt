package com.cinehub.exoplayer

import android.content.Intent
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test

class CineHubComposeAddonsFlowTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun addonOperationStatusIsRenderedInCompose() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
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
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Addon instalado.").assertExists()
            composeRule.onNodeWithText("Addon instalado").assertExists()
        }
    }

    @Test
    fun emptyAddonStateExplainsAutomaticDefaultSetup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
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
            composeRule.waitForIdle()
            composeRule.onNodeWithText(
                "O CineHub tenta configurar automaticamente",
                substring = true
            ).assertExists()
            composeRule.onNodeWithText("Catálogo da comunidade").assertExists()
        }
    }
}
