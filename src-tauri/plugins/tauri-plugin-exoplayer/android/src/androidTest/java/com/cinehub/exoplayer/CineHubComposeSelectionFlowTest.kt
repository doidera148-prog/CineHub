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
        val payload = """{"id":"tt123","kind":"series","contentKind":"anime","name":"Anime de teste","description":"Sinopse","releaseInfo":"2026","genres":["Ação"],"videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1}]}"""
        withDetailHost(payload) { scenario, device ->
            val episode = requireNotNull(device.wait(Until.findObject(By.textContains("Piloto")), 10_000)) {
                "O episódio precisa estar visível na tela Compose"
            }
            episode.click()
            assertTrue("A tela Compose deve fechar após selecionar o episódio", device.wait(
                Until.gone(By.textContains("Piloto")),
                10_000,
            ))

            scenario.onActivity { host ->
                assertEquals(Activity.RESULT_OK, host.selectionResultCode)
                val result = host.selectionResultData
                assertNotNull("O ActivityResult precisa retornar Intent", result)
                assertEquals(
                    "episode",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ACTION),
                )
                assertEquals(
                    "tt123:1:1",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ID),
                )
                assertEquals(
                    "anime",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_KIND),
                )
                assertEquals(
                    "anime",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_CONTENT_KIND),
                )
            }
        }
    }

    @Test
    fun movieSourcesActionReturnsMovieIdentifierToParent() {
        val payload = """{"id":"tt456","kind":"movie","contentKind":"","name":"Filme de teste","description":"Sinopse","releaseInfo":"2026","genres":["Drama"],"videos":[]}"""
        withDetailHost(payload) { scenario, device ->
            val sourcesButton = requireNotNull(
                device.wait(Until.findObject(By.text("Ver fontes disponíveis")), 10_000),
            ) { "O botão de fontes precisa estar visível para filmes" }
            sourcesButton.click()
            assertTrue(
                "A tela Compose deve fechar após solicitar fontes",
                device.wait(Until.gone(By.text("Ver fontes disponíveis")), 10_000),
            )

            scenario.onActivity { host ->
                assertEquals(Activity.RESULT_OK, host.selectionResultCode)
                val result = host.selectionResultData
                assertNotNull("O ActivityResult precisa retornar Intent", result)
                assertEquals(
                    "sources",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ACTION),
                )
                assertEquals(
                    "tt456",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ID),
                )
                assertEquals(
                    "movie",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_KIND),
                )
                assertEquals(
                    "",
                    result?.getStringExtra(CineHubComposeShellActivity.EXTRA_CONTENT_KIND),
                )
            }
        }
    }

    private inline fun withDetailHost(
        payload: String,
        block: (ActivityScenario<ComposeDetailResultHostActivity>, UiDevice) -> Unit,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val testContext = instrumentation.targetContext
        val intent = Intent(testContext, ComposeDetailResultHostActivity::class.java)
            .putExtra(ComposeDetailResultHostActivity.EXTRA_PAYLOAD, payload)
        ActivityScenario.launch<ComposeDetailResultHostActivity>(intent).use { scenario ->
            val device = UiDevice.getInstance(instrumentation)
            device.waitForIdle()
            block(scenario, device)
        }
    }
}
