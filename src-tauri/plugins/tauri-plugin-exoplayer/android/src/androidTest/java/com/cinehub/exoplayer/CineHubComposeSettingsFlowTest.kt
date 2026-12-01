package com.cinehub.exoplayer

import android.content.Intent
import android.os.SystemClock
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CineHubComposeSettingsFlowTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun composeSemanticsConfirmsInitialBackButtonFocus() {
        composeRule.setContent {
            CineHubComposeSettings(
                payload = """{"theme":"system","subtitleLanguage":"pt","skipSegments":true,"telemetryEnabled":false}""",
                onClose = {},
                onSave = {},
                onOpenLibrary = {},
                onExportDiagnostics = {},
                onTorrentStatsRefresh = {},
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Voltar").assertIsFocused()
    }
    private fun focusedText(device: UiDevice): String? {
        // Compose republishes accessibility nodes after LazyColumn scroll and
        // state recomposition. A UiObject2 captured just before that update can
        // become stale between findObject() and getText().
        return try {
            device.findObject(By.focused(true))?.text
        } catch (_: androidx.test.uiautomator.StaleObjectException) {
            null
        }
    }

    private fun awaitSettingsWindowFocus(
        scenario: ActivityScenario<CineHubComposeShellActivity>,
        device: UiDevice,
    ) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        var hasWindowFocus = false
        while (!hasWindowFocus && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity { activity ->
                hasWindowFocus = activity.window.decorView.hasWindowFocus()
            }
            if (!hasWindowFocus) {
                device.waitForIdle()
                SystemClock.sleep(50)
            }
        }
        assertTrue("A Activity de Configurações precisa receber foco da janela antes do D-pad", hasWindowFocus)
    }

    private fun assertInitialBackFocus(
        scenario: ActivityScenario<CineHubComposeShellActivity>,
        device: UiDevice,
    ) {
        val focused = awaitFocusedText(device, "Voltar", timeoutMs = 5_000)
        if (!focused) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val diagnosticsDir = instrumentation.targetContext.getExternalFilesDir("diagnostics")
                ?: instrumentation.targetContext.cacheDir
            diagnosticsDir.mkdirs()
            val hierarchyFile = java.io.File(diagnosticsDir, "compose-settings-initial-focus.xml")
            val screenshotFile = java.io.File(diagnosticsDir, "compose-settings-initial-focus.png")
            runCatching { device.dumpWindowHierarchy(hierarchyFile) }
            val hierarchy = runCatching { hierarchyFile.readText().take(24_000) }
                .getOrDefault("<hierarquia indisponível>")
            val screenshotSaved = runCatching { device.takeScreenshot(screenshotFile) }.getOrDefault(false)
            var activityState = "<Activity indisponível>"
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val focusedView = activity.currentFocus
                activityState = "isFinishing=${activity.isFinishing} isDestroyed=${activity.isDestroyed} " +
                    "windowFocus=${decor.hasWindowFocus()} decorAttached=${decor.isAttachedToWindow} " +
                    "decorHasFocus=${decor.hasFocus()} focusedView=${focusedView?.javaClass?.name ?: "<none>"} " +
                    "focusedViewId=${focusedView?.id ?: -1} focusedViewTag=${focusedView?.tag ?: "<none>"}"
            }
            System.err.println(
                "CINEHUB_INITIAL_FOCUS_FAILURE activity=\"$activityState\" " +
                    "uiAutomatorFocused=\"${runCatching { device.findObject(By.focused(true))?.text }.getOrNull()}\" " +
                    "screenshotSaved=$screenshotSaved screenshotPath=${screenshotFile.absolutePath} " +
                    "hierarchyPath=${hierarchyFile.absolutePath} hierarchy=$hierarchy",
            )
        }
        assertTrue("O primeiro controle deve receber foco inicial; consulte CINEHUB_INITIAL_FOCUS_FAILURE e CineHubFocusDiag", focused)
    }

    private fun awaitFocusedText(device: UiDevice, phrase: String, timeoutMs: Long = 5_000): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (focusedText(device).orEmpty().contains(phrase)) return true
            device.waitForIdle()
            SystemClock.sleep(50)
        }
        return focusedText(device).orEmpty().contains(phrase)
    }

    private fun focusTextWithDpad(device: UiDevice, phrase: String, maxAttempts: Int = 96): Boolean {
        val focusTrace = mutableListOf<String>()
        repeat(maxAttempts) { attempt ->
            val focused = focusedText(device)
            if (focused.orEmpty().contains(phrase)) return true
            if (focusTrace.lastOrNull() != focused) {
                focusTrace += "[$attempt] " + (focused ?: "<sem nó focado>")
            }
            device.pressDPadDown()
            device.waitForIdle()
        }
        val finalFocus = focusedText(device)
        if (finalFocus.orEmpty().contains(phrase)) return true

        val hierarchyFile = java.io.File(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "compose-settings-focus.xml",
        )
        runCatching { device.dumpWindowHierarchy(hierarchyFile) }
        val hierarchy = runCatching { hierarchyFile.readText().take(12_000) }
            .getOrDefault("<hierarquia indisponível>")
        System.err.println(
            "CINEHUB_DPAD_DIAGNOSTIC target=" + phrase +
                " finalFocus=" + (finalFocus ?: "<none>") +
                " trace=" + focusTrace.joinToString(" -> ") +
                " hierarchy=" + hierarchy,
        )
        return false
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
            awaitSettingsWindowFocus(scenario, device)
            assertInitialBackFocus(scenario, device)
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
            assertTrue(
                "O foco deve permanecer no controle de consentimento após recompor",
                focusTextWithDpad(device, "Compartilhar diagnósticos técnicos: Ligado", maxAttempts = 1),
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
            awaitSettingsWindowFocus(scenario, device)
            assertInitialBackFocus(scenario, device)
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
    fun updaterDownloadRequiresNativeConfirmation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val payload = """{
            "updateChannel":"stable",
            "updateStatus":"Disponível: build-780 · versionCode 2000780",
            "updateAvailable":true,
            "updateNotes":"Correções e melhorias de estabilidade.\nA confirmação do Android continua obrigatória."
        }"""
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            awaitSettingsWindowFocus(scenario, device)
            assertInitialBackFocus(scenario, device)
            assertTrue(
                "O D-pad precisa alcançar a ação de atualização",
                focusTextWithDpad(device, "Atualizar"),
            )
            device.pressDPadCenter()
            device.waitForIdle()

            assertNotNull(
                "A ação Atualizar deve abrir uma confirmação nativa antes do download",
                device.wait(Until.findObject(By.text("Confirmar atualização")), 5_000),
            )
            assertNotNull(
                "A confirmação deve mostrar as notas da versão",
                device.findObject(By.textContains("Correções e melhorias de estabilidade.")),
            )
            assertNotNull(
                "A confirmação deve oferecer cancelamento explícito",
                device.findObject(By.text("Cancelar")),
            )
            assertNotNull(
                "O início do download deve exigir uma ação de confirmação distinta",
                device.findObject(By.text("Baixar e preparar")),
            )

            device.findObject(By.text("Cancelar")).click()
            device.waitForIdle()
            assertTrue(
                "Cancelar deve fechar o diálogo sem encerrar Configurações",
                device.wait(Until.gone(By.text("Confirmar atualização")), 5_000),
            )
            scenario.onActivity { activity ->
                assertFalse("Cancelar não pode finalizar a tela de Configurações", activity.isFinishing)
            }

            assertTrue(
                "A atualização deve continuar acessível após cancelar",
                focusTextWithDpad(device, "Atualizar"),
            )
            device.pressDPadCenter()
            device.waitForIdle()
            assertNotNull(
                "A confirmação deve aparecer novamente antes de uma nova tentativa",
                device.wait(Until.findObject(By.text("Confirmar atualização")), 5_000),
            )
            device.findObject(By.text("Baixar e preparar")).click()
            device.waitForIdle()
            assertTrue(
                "Confirmar deve fechar o diálogo após emitir a ação de download",
                device.wait(Until.gone(By.text("Confirmar atualização")), 5_000),
            )
            scenario.onActivity { activity ->
                assertFalse("Confirmar atualização não deve fechar Configurações", activity.isFinishing)
            }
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
            awaitSettingsWindowFocus(scenario, device)
            assertFalse("A tela não pode fechar sem confirmação", launchedActivity.isFinishing)
            assertInitialBackFocus(scenario, device)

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
