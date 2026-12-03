package com.cinehub.exoplayer

import android.content.Intent
import android.os.SystemClock
import android.util.Log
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

    private fun awaitSettingsWindowFocus(
        scenario: ActivityScenario<CineHubComposeShellActivity>,
        device: UiDevice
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
        assertTrue(
            "A Activity de Configurações precisa receber foco da janela antes do D-pad",
            hasWindowFocus
        )
    }

    private fun assertInitialBackFocus(
        scenario: ActivityScenario<CineHubComposeShellActivity>,
        device: UiDevice
    ) {
        // UiAutomator's By.focused(true) reports accessibility/input focus differently
        // from Compose's FocusState. The Compose semantics regression test below is
        // the source of truth for the actual focused composable.
        val backButtonVisible =
            device.wait(Until.findObject(By.text("Voltar")), 5_000) != null
        var composeHostHasFocus = false
        var activityState = "<Activity indisponível>"
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            val focusedView = activity.currentFocus
            composeHostHasFocus = decor.hasFocus()
            activityState =
                "windowFocus=${decor.hasWindowFocus()} " +
                "decorAttached=${decor.isAttachedToWindow} " +
                "decorHasFocus=${decor.hasFocus()} " +
                "focusedView=${focusedView?.javaClass?.name ?: "<none>"}"
        }
        if (!backButtonVisible || !composeHostHasFocus) {
            val hierarchyFile =
                java.io.File(
                    InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                    "compose-settings-initial-focus.xml"
                )
            runCatching { device.dumpWindowHierarchy(hierarchyFile) }
            val hierarchy = runCatching { hierarchyFile.readText().take(12_000) }
                .getOrDefault("<hierarquia indisponível>")
            Log.e(
                "CineHubFocusDiag",
                "CINEHUB_INITIAL_FOCUS_FAILURE " +
                    "visible=$backButtonVisible hostFocus=$composeHostHasFocus " +
                    "activity=\"$activityState\" hierarchy=$hierarchy"
            )
        }
        assertTrue("O botão Voltar deve estar visível na Activity Compose", backButtonVisible)
        assertTrue(
            "A hierarquia Android/Compose deve manter foco; consulte CineHubFocusDiag",
            composeHostHasFocus
        )
    }

    private fun focusRouteWithDpad(
        device: UiDevice,
        route: List<String>,
        routeDescription: String
    ) {
        route.forEachIndexed { index, target ->
            device.pressDPadDown()
            device.waitForIdle()
            // A rolagem automática de um alvo distante pode terminar depois
            // do primeiro idle do UiAutomator em emuladores Google TV lentos.
            val focused = device.wait(
                Until.findObject(By.desc("cinehub-focus:$target")),
                5_000
            )
            assertNotNull(
                "$routeDescription: D-pad DOWN #${index + 1} deveria focar '$target'; " +
                    "rota percorrida: ${route.take(index + 1)}",
                focused
            )
        }
    }

    @Test
    fun settingsControlsAreReachableWithDpadAndConsentCanBeToggled() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val payload =
            """
                    {"theme":"system","subtitleLanguage":"pt","skipSegments":true,
                    "telemetryEnabled":false}
                """
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            awaitSettingsWindowFocus(scenario, device)
            assertInitialBackFocus(scenario, device)
            // O consentimento fica abaixo da primeira dobra da tela; só deve
            // ser procurado na árvore de acessibilidade depois que a rolagem
            // por foco o trouxer para a viewport.
            // A tela define foco inicial no primeiro controle e mantém todos os
            // controles da lista em um único grupo de navegação/rolagem DPAD.
            focusRouteWithDpad(
                device,
                listOf("theme", "subtitle", "skip", "consent"),
                "O D-pad precisa alcançar o controle de consentimento"
            )
            assertNotNull(
                "O controle de consentimento deve ficar acessível após receber foco",
                device.wait(
                    Until.findObject(
                        By.textContains("Compartilhar diagnósticos técnicos: Desligado")
                    ),
                    5_000
                )
            )

            device.pressDPadCenter()
            val enabledConsent =
                device.wait(
                    Until.findObject(By.textContains("Compartilhar diagnósticos técnicos: Ligado")),
                    5_000
                )
            assertNotNull(
                "A alternância por D-pad deve refletir o consentimento ligado",
                enabledConsent
            )

            // A segunda tecla central deve revogar o consentimento no mesmo controle.
            // Isso valida a preservação do foco sem consultar o foco de acessibilidade
            // do UiAutomator, que diverge do FocusState do Compose.
            assertNotNull(
                "O foco deve permanecer no consentimento após habilitá-lo",
                device.findObject(By.desc("cinehub-focus:consent"))
            )
            device.pressDPadCenter()
            assertNotNull(
                "O consentimento deve voltar ao estado Desligado",
                device.wait(
                    Until.findObject(
                        By.textContains("Compartilhar diagnósticos técnicos: Desligado")
                    ),
                    5_000
                )
            )
            assertTrue(
                "O estado Ligado deve desaparecer após revogar o consentimento",
                device.wait(
                    Until.gone(
                        By.textContains("Compartilhar diagnósticos técnicos: Ligado")
                    ),
                    5_000
                )
            )
            scenario.onActivity { activity ->
                assertFalse(
                    "A tela deve permanecer aberta até salvar ou sair",
                    activity.isFinishing
                )
            }
        }
    }

    @Test
    fun advancedSettingsActionReturnsToCallerInsteadOfSavingSnapshot() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(
                    CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD,
                    """
                    {"theme":"dark","subtitleLanguage":"en","skipSegments":false,
                    "telemetryEnabled":true,
                    "message":"Operação concluída na sessão Compose."}
                    """.trimIndent()
                )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            lateinit var launchedActivity: CineHubComposeShellActivity
            scenario.onActivity { launchedActivity = it }
            val device = UiDevice.getInstance(instrumentation)
            awaitSettingsWindowFocus(scenario, device)
            assertInitialBackFocus(scenario, device)
            focusRouteWithDpad(
                device,
                listOf("theme", "subtitle", "skip", "consent", "torrent", "advanced"),
                "O D-pad precisa alcançar as opções avançadas depois de rolar a lista"
            )
            device.pressDPadCenter()
            device.waitForIdle()
            assertNotNull(
                "A explicação completa de privacidade deve permanecer na tela nativa",
                device.wait(Until.findObject(By.textContains("Cloudflare KV")), 5_000)
            )
            assertNotNull(
                "Mensagens de sucesso/erro devem ser exibidas dentro do Compose, " +
                    "sem depender do toast WebView",
                device.wait(
                    Until.findObject(By.text("Operação concluída na sessão Compose.")),
                    5_000
                )
            )
            assertNotNull(
                "O atalho para a biblioteca deve estar disponível nas opções avançadas",
                device.findObject(By.text("Abrir biblioteca"))
            )
            assertNotNull(
                "A exportação de diagnóstico deve estar disponível nas opções avançadas",
                device.findObject(By.text("Exportar diagnóstico"))
            )
            assertFalse(
                "Expandir opções avançadas não pode encerrar a Activity",
                launchedActivity.isFinishing
            )
        }
    }

    @Test
    fun updaterDownloadRequiresNativeConfirmation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val payload = org.json.JSONObject()
            .put("updateChannel", "stable")
            .put("updateStatus", "Disponível: build-780 · versionCode 2000780")
            .put("updateAvailable", true)
            .put(
                "updateNotes",
                "Correções e melhorias de estabilidade.\\n" +
                    "A confirmação do Android continua obrigatória."
            )
            .toString()
        org.json.JSONObject(payload)
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            awaitSettingsWindowFocus(scenario, device)
            assertInitialBackFocus(scenario, device)
            focusRouteWithDpad(
                device,
                listOf("theme", "subtitle", "skip", "consent", "torrent", "advanced", "updater"),
                "O D-pad precisa alcançar a ação de atualização"
            )
            device.pressDPadCenter()
            device.waitForIdle()

            assertNotNull(
                "A ação Atualizar deve abrir uma confirmação nativa antes do download",
                device.wait(Until.findObject(By.text("Confirmar atualização")), 5_000)
            )
            assertNotNull(
                "A confirmação deve mostrar as notas da versão",
                device.findObject(By.textContains("Correções e melhorias de estabilidade."))
            )
            assertNotNull(
                "A confirmação deve oferecer cancelamento explícito",
                device.findObject(By.text("Cancelar"))
            )
            assertNotNull(
                "O início do download deve exigir uma ação de confirmação distinta",
                device.findObject(By.text("Baixar e preparar"))
            )

            device.findObject(By.text("Cancelar")).click()
            device.waitForIdle()
            assertTrue(
                "Cancelar deve fechar o diálogo sem encerrar Configurações",
                device.wait(Until.gone(By.text("Confirmar atualização")), 5_000)
            )
            scenario.onActivity { activity ->
                assertFalse(
                    "Cancelar não pode finalizar a tela de Configurações",
                    activity.isFinishing
                )
            }

            // Cancelar deve devolver o foco ao botão que abriu o diálogo.
            assertNotNull(
                "O foco deve retornar à ação Atualizar após fechar a confirmação",
                device.wait(Until.findObject(By.desc("cinehub-focus:updater")), 5_000)
            )
            device.pressDPadCenter()
            device.waitForIdle()
            assertNotNull(
                "A confirmação deve aparecer novamente antes de uma nova tentativa",
                device.wait(Until.findObject(By.text("Confirmar atualização")), 5_000)
            )
            device.findObject(By.text("Baixar e preparar")).click()
            device.waitForIdle()
            assertTrue(
                "Confirmar deve fechar o diálogo após emitir a ação de download",
                device.wait(Until.gone(By.text("Confirmar atualização")), 5_000)
            )
            scenario.onActivity { activity ->
                assertFalse(
                    "Confirmar atualização não deve fechar Configurações",
                    activity.isFinishing
                )
            }
        }
    }

    @Test
    fun saveActionClosesSettingsOnlyAfterUserConfirms() {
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

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            lateinit var launchedActivity: CineHubComposeShellActivity
            scenario.onActivity { launchedActivity = it }
            val device = UiDevice.getInstance(instrumentation)
            awaitSettingsWindowFocus(scenario, device)
            assertFalse("A tela não pode fechar sem confirmação", launchedActivity.isFinishing)
            assertInitialBackFocus(scenario, device)

            focusRouteWithDpad(
                device,
                listOf("theme", "subtitle", "skip", "consent", "torrent", "advanced", "save"),
                "O D-pad precisa alcançar o botão Salvar depois da rolagem"
            )
            device.pressDPadCenter()

            assertTrue(
                "Salvar deve devolver o resultado e encerrar a Activity",
                device.wait(Until.gone(By.text("Salvar configurações")), 5_000)
            )
            device.waitForIdle()
            assertTrue(
                "A Activity deve finalizar somente após a ação Salvar",
                launchedActivity.isFinishing || launchedActivity.isDestroyed
            )
        }
    }
}
