package com.cinehub.exoplayer

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class CineHubComposeShellActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubComposeShellActivity>()

    @Test
    fun categoryFiltersKeepMoviesSeriesAndAnimeSeparate() {
        val catalogs = listOf(
            PreviewCatalog(
                "Mixed",
                listOf(
                    PreviewItem("tt-movie", "movie", "", "Filme", ""),
                    PreviewItem("tt-series", "series", "", "Série", ""),
                    PreviewItem("tt-anime", "series", "anime", "Anime", "")
                )
            )
        )

        assertEquals(
            listOf("tt-movie"),
            filterPreviewCatalogs(catalogs, "movie").flatMap { row -> row.items }.map { it.id }
        )
        assertEquals(
            listOf("tt-series"),
            filterPreviewCatalogs(catalogs, "series").flatMap { row -> row.items }.map { it.id }
        )
        assertEquals(
            listOf("tt-anime"),
            filterPreviewCatalogs(catalogs, "anime").flatMap { row -> row.items }.map { it.id }
        )
        assertEquals(3, filterPreviewCatalogs(catalogs, "all").single().items.size)
    }

    @Test
    fun dpadMovesFocusAcrossAvailablePrimaryControlsWithoutCatalogData() {
        composeRule.waitForIdle()
        awaitRealWindowFocus()
        assertEventuallyFocused("compose-featured")

        composeRule.onNodeWithTag("compose-featured").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-close")

        composeRule.onNodeWithTag("compose-close").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-featured")
    }

    @Test
    fun focusIsRestoredAfterActivityRecreation() {
        composeRule.waitForIdle()
        awaitRealWindowFocus()
        composeRule.onNodeWithTag("compose-featured").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-close")
        assertEquals(
            ComposeShellFocusPolicy.Node.CLOSE.name,
            composeRule.activity.lastFocusedNodeName
        )

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        assertEquals(
            ComposeShellFocusPolicy.Node.CLOSE.name,
            composeRule.activity.lastFocusedNodeName
        )
        awaitRealWindowFocus()
        assertEventuallyFocused("compose-close")
        assertEquals(
            ComposeShellFocusPolicy.Node.CLOSE.name,
            composeRule.activity.lastFocusedNodeName
        )
    }

    @Test
    fun googleTvDpadMovesThroughCategoriesAndCatalogItems() {
        org.junit.Assume.assumeTrue(composeRule.activity.isGoogleTvDevice)
        composeRule.waitForIdle()
        awaitRealWindowFocus()

        val payload =
            """
            {"rows":[{"title":"Catálogo de teste","metas":[
                {"id":"tt123","name":"Primeiro filme","releaseInfo":"2026","type":"movie"},
                {"id":"tt456","name":"Segundo filme","releaseInfo":"2025","type":"movie"}
            ]}]}
            """.trimIndent()
        assertTrue(composeRule.activity.updateComposeSnapshot("home", payload))
        composeRule.waitForIdle()

        assertEventuallyFocused("compose-tv-root-back")
        composeRule.onNodeWithTag("compose-tv-root-back").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-category-movie")

        composeRule.onNodeWithTag("compose-category-movie").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-first-catalog-item")

        composeRule.onNodeWithTag("compose-tv-first-catalog-item").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-second-catalog-item")

        composeRule.onNodeWithTag("compose-tv-second-catalog-item").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-first-catalog-item")

        composeRule.onNodeWithTag("compose-tv-first-catalog-item").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-category-movie")

        composeRule.onNodeWithTag("compose-category-movie").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-root-back")
    }

    @Test
    fun googleTvDpadMovesThroughDetailEpisodesAndBack() {
        org.junit.Assume.assumeTrue(composeRule.activity.isGoogleTvDevice)
        composeRule.waitForIdle()
        awaitRealWindowFocus()

        val payload =
            """
            {
                "id":"tt123",
                "kind":"series",
                "contentKind":"",
                "name":"Série de teste",
                "description":"Sinopse",
                "releaseInfo":"2026",
                "genres":["Drama"],
                "videos":[
                    {"id":"tt123:1:1","title":"Piloto","season":1,"episode":1},
                    {"id":"tt123:1:2","title":"Segundo episódio","season":1,"episode":2}
                ]
            }
            """.trimIndent()
        assertTrue(composeRule.activity.updateComposeSnapshot("details", payload))
        composeRule.waitForIdle()

        assertEventuallyFocused("compose-tv-root-back")
        composeRule.onNodeWithTag("compose-tv-root-back").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-detail-episode-0")

        composeRule.onNodeWithTag("compose-tv-detail-episode-0").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionDown)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-detail-episode-1")

        composeRule.onNodeWithTag("compose-tv-detail-episode-1").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-detail-episode-0")

        composeRule.onNodeWithTag("compose-tv-detail-episode-0").performKeyInput {
            pressKey(androidx.compose.ui.input.key.Key.DirectionUp)
        }
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-root-back")
    }

    @Test
    fun backKeyFinishesThePreviewActivity() {
        val activityBeforeBack = composeRule.activity
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activityBeforeBack.onBackPressedDispatcher.onBackPressed()
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(activityBeforeBack.isFinishing || activityBeforeBack.isDestroyed)
    }

    private fun awaitRealWindowFocus() {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.activity.window.decorView.hasWindowFocus()
        }
        composeRule.waitForIdle()
    }

    private fun assertEventuallyFocused(testTag: String) {
        composeRule.waitUntil(timeoutMillis = 10_000) {
            try {
                composeRule.onNodeWithTag(testTag).assertIsFocused()
                true
            } catch (_: AssertionError) {
                false
            }
        }
    }

    @Test
    fun malformedSnapshotIsRejectedWithoutCrashingTheActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_HOME_PAYLOAD, "{invalid-json")

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(0, activity.loadedCatalogCount)
                assertFalse(activity.isFinishing)
            }
        }
    }

    @Test
    fun composeDetailParsesMetadataAndEpisodeListForDpadNavigation() {
        val payload =
            """
            {"id":"tt123",
            "kind":"series",
            "contentKind":"",
            "name":"Série de teste",
            "description":"Sinopse",
            "releaseInfo":"2026",
            "genres":["Drama"],"videos":[{"id":"tt123:1:1",
            "title":"Piloto",
            "season":1,"episode":1},{"id":"tt123:1:2",
            "title":"Segundo episódio",
            "season":1,"episode":2}]}
            """.trimIndent()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_DETAIL_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                assertEquals(2, activity.loadedDetailEpisodeCount)
                assertFalse("Compose detail must remain open", activity.isFinishing)
            }
            listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
                .forEach { keyCode ->
                    instrumentation.sendKeyDownUpSync(keyCode)
                    instrumentation.waitForIdleSync()
                }
            scenario.onActivity { activity ->
                assertFalse(
                    "Compose detail must remain open during D-pad navigation",
                    activity.isFinishing
                )
            }
        }
    }

    @Test
    fun oversizedSnapshotIsRejectedWithoutCrashingTheActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(
                    CineHubComposeShellActivity.EXTRA_HOME_PAYLOAD,
                    "x".repeat(CineHubComposeShellActivity.MAX_PAYLOAD_CHARS + 1)
                )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(0, activity.loadedCatalogCount)
                assertFalse(activity.isFinishing)
            }
        }
    }

    @Test
    fun realCatalogSnapshotIsParsedAndActivityRemainsOpen() {
        val payload =
            """
            {"rows":[{"title":"Catálogo de teste",
            "metas":[{"id":"tt123",
            "name":"Filme de teste",
            "releaseInfo":"2026",
            "type":"movie"}]}]}
            """.trimIndent()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent =
            android.content.Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_HOME_PAYLOAD, payload)

        androidx.test.core.app.ActivityScenario.launch<CineHubComposeShellActivity>(
            intent
        ).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                org.junit.Assert.assertEquals(1, activity.loadedCatalogCount)
                org.junit.Assert.assertFalse(activity.isFinishing)
            }
        }
    }
}
