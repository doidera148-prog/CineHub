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
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubComposeSelectionFlowTest {
    @Test
    fun selectingAnimeEpisodeReturnsEpisodeIdAndAnimeContextToParent() {
        val payload =
            """
            {"id":"tt123","kind":"series","contentKind":"anime","name":"Anime de teste","description":"Sinopse",
            "releaseInfo":"2026","genres":["Ação"],"videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1}]}
            """.trimIndent()
        withDetailHost(payload) { scenario, device ->
            val episode =
                requireNotNull(device.wait(Until.findObject(By.textContains("Piloto")), 10_000)) {
                    "O episódio precisa estar visível na tela Compose"
                }
            episode.click()
            assertTrue(
                "A tela Compose deve fechar após selecionar o episódio",
                device.wait(
                    Until.gone(By.textContains("Piloto")),
                    10_000
                )
            )

            scenario.onActivity { host ->
                assertEquals(Activity.RESULT_OK, host.selectionResultCode)
                val result = host.selectionResultData
                assertNotNull("O ActivityResult precisa retornar Intent", result)
                assertEquals(
                    "episode",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ACTION)
                )
                assertEquals(
                    "tt123:1:1",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ID)
                )
                assertEquals(
                    "anime",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_KIND)
                )
                assertEquals(
                    "anime",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_CONTENT_KIND)
                )
            }
        }
    }

    @Test
    fun movieSourcesActionReturnsMovieIdentifierToParent() {
        val payload =
            """
            {"id":"tt456","kind":"movie","contentKind":"","name":"Filme de teste","description":"Sinopse",
            "releaseInfo":"2026","genres":["Drama"],"videos":[]}
            """.trimIndent()
        withDetailHost(payload) { scenario, device ->
            val sourcesButton =
                requireNotNull(
                    device.wait(Until.findObject(By.text("Ver fontes disponíveis")), 10_000)
                ) { "O botão de fontes precisa estar visível para filmes" }
            sourcesButton.click()
            assertTrue(
                "A tela Compose deve fechar após solicitar fontes",
                device.wait(Until.gone(By.text("Ver fontes disponíveis")), 10_000)
            )

            scenario.onActivity { host ->
                assertEquals(Activity.RESULT_OK, host.selectionResultCode)
                val result = host.selectionResultData
                assertNotNull("O ActivityResult precisa retornar Intent", result)
                assertEquals(
                    "sources",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ACTION)
                )
                assertEquals(
                    "tt456",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ID)
                )
                assertEquals(
                    "movie",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_KIND)
                )
                assertEquals(
                    "",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_CONTENT_KIND)
                )
            }
        }
    }

    @Test
    fun selectingStreamReturnsOnlyItsBoundedIndex() {
        val payload =
            """
            {"title":"Filme de teste","options":[{"name":"Fonte 1080p","title":"H.264 · Português",
            "addon":"Addon teste","note":"Direto","playable":true,"external":false}]}
            """.trimIndent()
        withStreamsHost(payload) { scenario, device ->
            val stream =
                requireNotNull(device.wait(Until.findObject(By.text("Fonte 1080p")), 10_000)) {
                    "A fonte deve estar visível na tela Compose"
                }
            stream.click()
            assertTrue(
                "A tela de fontes deve fechar após a seleção",
                device.wait(
                    Until.gone(By.text("Fonte 1080p")),
                    10_000
                )
            )
            scenario.onActivity { host ->
                assertEquals(Activity.RESULT_OK, host.selectionResultCode)
                val result = host.selectionResultData
                assertNotNull("O ActivityResult precisa retornar Intent", result)
                assertEquals(
                    0,
                    result?.getIntExtra(CineHubComposeShellActivity.EXTRA_STREAM_INDEX, -1) ?: -1
                )
                assertEquals(
                    "play",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_STREAM_ACTION)
                )
            }
        }
    }

    @Test
    fun torrentFileSelectionUsesCustomComposeHeadingWithoutRetryControl() {
        val payload =
            """
            {"heading":"Escolha o arquivo","title":"Torrent de teste","retryLabel":"",
            "options":[{"name":"Filme 1.mkv","title":"1.2 GB","note":"Português","playable":true},
            {"name":"Filme 2.mkv","title":"900 MB","note":"Inglês","playable":true}]}
            """.trimIndent()
        withStreamsHost(payload) { scenario, device ->
            assertNotNull(
                "O título específico do seletor torrent deve ser exibido",
                device.wait(Until.findObject(By.text("Escolha o arquivo")), 10_000)
            )
            assertTrue(
                "O seletor torrent não deve mostrar ação de nova busca de fontes",
                device.wait(Until.gone(By.text("Buscar fontes novamente")), 1_000)
            )
            val file =
                requireNotNull(device.wait(Until.findObject(By.text("Filme 2.mkv")), 10_000)) {
                    "O segundo arquivo torrent deve estar visível"
                }
            file.click()
            assertTrue(
                "A tela de seleção deve fechar após escolher o arquivo torrent",
                device.wait(Until.gone(By.text("Filme 2.mkv")), 10_000)
            )
            scenario.onActivity { host ->
                assertEquals(Activity.RESULT_OK, host.selectionResultCode)
                val result = host.selectionResultData
                assertNotNull("O ActivityResult precisa retornar Intent", result)
                assertEquals(
                    1,
                    result?.getIntExtra(CineHubComposeShellActivity.EXTRA_STREAM_INDEX, -1) ?: -1
                )
                assertEquals(
                    "play",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_STREAM_ACTION)
                )
            }
        }
    }

    @Test
    fun torrentBusySnapshotShowsProgressAndHidesRetryAction() {
        val payload =
            """{"heading":"Fontes","title":"Episódio","retryLabel":"","isBusy":true,
            "message":"Preparando torrent…","options":[{"name":"Fonte 1080p","playable":true}]}"""
        withStreamsHost(payload) { _, device ->
            assertNotNull(
                "O estado de preparação do torrent deve ficar visível",
                device.wait(Until.findObject(By.text("Preparando torrent…")), 10_000)
            )
            assertTrue(
                "A ação de nova busca não deve aparecer durante a abertura do torrent",
                device.wait(Until.gone(By.text("Buscar fontes novamente")), 1_000)
            )
            assertNotNull(
                "A fonte selecionada deve continuar listada durante a preparação",
                device.wait(Until.findObject(By.text("Fonte 1080p")), 10_000)
            )
        }
    }

    @Test
    fun retrySourcesReturnsRetryActionWithoutAStreamIndex() {
        val payload = """{"title":"Filme sem fontes","options":[],"errorCount":1}"""
        withStreamsHost(payload) { scenario, device ->
            val retry =
                requireNotNull(
                    device.wait(Until.findObject(By.text("Buscar fontes novamente")), 10_000)
                ) {
                    "A ação de tentar novamente deve estar visível"
                }
            retry.click()
            assertTrue(
                "A tela de fontes deve fechar após solicitar nova busca",
                device.wait(
                    Until.gone(By.text("Buscar fontes novamente")),
                    10_000
                )
            )
            scenario.onActivity { host ->
                assertEquals(Activity.RESULT_OK, host.selectionResultCode)
                val result = host.selectionResultData
                assertNotNull("O ActivityResult precisa retornar Intent", result)
                assertEquals(
                    "retry",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_STREAM_ACTION)
                )
                assertEquals(
                    -1,
                    result?.getIntExtra(CineHubComposeShellActivity.EXTRA_STREAM_INDEX, -1) ?: -1
                )
            }
        }
    }

    private inline fun withStreamsHost(
        payload: String,
        block: (ActivityScenario<ComposeDetailResultHostActivity>, UiDevice) -> Unit
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.targetContext
        val intent =
            Intent(testContext, ComposeDetailResultHostActivity::class.java)
                .putExtra(ComposeDetailResultHostActivity.EXTRA_STREAMS_PAYLOAD, payload)
        ActivityScenario.launch<ComposeDetailResultHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            device.waitForIdle()
            block(scenario, device)
        }
    }

    private inline fun withDetailHost(
        payload: String,
        block: (ActivityScenario<ComposeDetailResultHostActivity>, UiDevice) -> Unit
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.targetContext
        val intent =
            Intent(testContext, ComposeDetailResultHostActivity::class.java)
                .putExtra(ComposeDetailResultHostActivity.EXTRA_PAYLOAD, payload)
        ActivityScenario.launch<ComposeDetailResultHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            device.waitForIdle()
            block(scenario, device)
        }
    }
}
