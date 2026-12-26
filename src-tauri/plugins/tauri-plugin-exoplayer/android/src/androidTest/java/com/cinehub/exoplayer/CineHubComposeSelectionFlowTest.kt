package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

class CineHubComposeSelectionFlowTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun selectingAnimeEpisodeReturnsEpisodeIdAndAnimeContextToParent() {
        val payload =
            """
            {"id":"tt123","kind":"series","contentKind":"anime","name":"Anime de teste","description":"Sinopse",
            "releaseInfo":"2026","genres":["Ação"],"videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1}]}
            """.trimIndent()
        withDetailHost(payload) { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Piloto", substring = true).assertExists().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Piloto", substring = true).assertDoesNotExist()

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
        withDetailHost(payload) { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Ver fontes disponíveis").assertExists().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Ver fontes disponíveis").assertDoesNotExist()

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
        withStreamsHost(payload) { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Fonte 1080p").assertExists().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Fonte 1080p").assertDoesNotExist()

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
        withStreamsHost(payload) { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Escolha o arquivo").assertExists()
            composeRule.onNodeWithText("Buscar fontes novamente").assertDoesNotExist()
            composeRule.onNodeWithText("Filme 2.mkv").assertExists().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Filme 2.mkv").assertDoesNotExist()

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
        withStreamsHost(payload) {
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Preparando torrent…").assertExists()
            composeRule.onNodeWithText("Buscar fontes novamente").assertDoesNotExist()
            composeRule.onNodeWithText("Fonte 1080p").assertExists()
        }
    }

    @Test
    fun retrySourcesReturnsRetryActionWithoutAStreamIndex() {
        val payload = """{"title":"Filme sem fontes","options":[],"errorCount":1}"""
        withStreamsHost(payload) { scenario ->
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Buscar fontes novamente").assertExists().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Buscar fontes novamente").assertDoesNotExist()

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

    private fun withStreamsHost(
        payload: String,
        block: (ActivityScenario<ComposeDetailResultHostActivity>) -> Unit
    ) {
        val testContext = InstrumentationRegistry.getInstrumentation().targetContext
        val intent =
            Intent(testContext, ComposeDetailResultHostActivity::class.java)
                .putExtra(ComposeDetailResultHostActivity.EXTRA_STREAMS_PAYLOAD, payload)
        ActivityScenario.launch<ComposeDetailResultHostActivity>(intent).use { scenario ->
            composeRule.waitForIdle()
            block(scenario)
        }
    }

    private fun withDetailHost(
        payload: String,
        block: (ActivityScenario<ComposeDetailResultHostActivity>) -> Unit
    ) {
        val testContext = InstrumentationRegistry.getInstrumentation().targetContext
        val intent =
            Intent(testContext, ComposeDetailResultHostActivity::class.java)
                .putExtra(ComposeDetailResultHostActivity.EXTRA_PAYLOAD, payload)
        ActivityScenario.launch<ComposeDetailResultHostActivity>(intent).use { scenario ->
            composeRule.waitForIdle()
            block(scenario)
        }
    }
}
