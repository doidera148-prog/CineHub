package com.cinehub.exoplayer

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class CineHubComposeShellActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubTvDpadTestHostActivity>()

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
            filterPreviewCatalogs(catalogs, "movie").flatMap { it.items }.map { it.id }
        )
        assertEquals(
            listOf("tt-series"),
            filterPreviewCatalogs(catalogs, "series").flatMap { it.items }.map { it.id }
        )
        assertEquals(
            listOf("tt-anime"),
            filterPreviewCatalogs(catalogs, "anime").flatMap { it.items }.map { it.id }
        )
        assertEquals(3, filterPreviewCatalogs(catalogs, "all").single().items.size)
    }

    @Test
    fun firstRunConsentHidesHomeNavigationUntilTheDecisionIsPersisted() {
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                telemetryConsentRequired = true
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ajude a melhorar o CineHub").assertExists()
        composeRule.onNodeWithText("Não permitir").assertExists()
        composeRule.onNodeWithText("Permitir").assertExists()
        composeRule.onNodeWithText("Home").assertDoesNotExist()
        composeRule.onNodeWithText("Search").assertDoesNotExist()
        composeRule.onNodeWithText("Library").assertDoesNotExist()
        composeRule.onNodeWithText("Addons").assertDoesNotExist()
        composeRule.onNodeWithText("Settings").assertDoesNotExist()
    }

    @Test
    fun googleTvDpadMovesThroughCategoriesAndCatalogItems() {
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-root-back")

        press("compose-tv-root-back", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-category-movie")

        press("compose-category-movie", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-tv-first-catalog-item")

        press("compose-tv-first-catalog-item", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-tv-second-catalog-item")

        press("compose-tv-second-catalog-item", androidx.compose.ui.input.key.Key.DirectionUp)
        assertEventuallyFocused("compose-tv-first-catalog-item")

        press("compose-tv-first-catalog-item", androidx.compose.ui.input.key.Key.DirectionUp)
        assertEventuallyFocused("compose-category-movie")

        press("compose-category-movie", androidx.compose.ui.input.key.Key.DirectionUp)
        assertEventuallyFocused("compose-tv-root-back")
    }

    @Test
    fun categoryFocusReturnsToTheCurrentlySelectedCategory() {
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-root-back")
        press("compose-tv-root-back", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-category-movie")

        press("compose-category-movie", androidx.compose.ui.input.key.Key.DirectionRight)
        assertEventuallyFocused("compose-category-series")
        press("compose-category-series", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-tv-first-catalog-item")
        press("compose-tv-first-catalog-item", androidx.compose.ui.input.key.Key.DirectionUp)
        assertEventuallyFocused("compose-category-series")

        press("compose-category-series", androidx.compose.ui.input.key.Key.DirectionRight)
        assertEventuallyFocused("compose-category-anime")
        press("compose-category-anime", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-tv-first-catalog-item")
        press("compose-tv-first-catalog-item", androidx.compose.ui.input.key.Key.DirectionUp)
        assertEventuallyFocused("compose-category-anime")
    }

    @Test
    fun focusReturnsToSafeInitialTargetAfterHostRecreation() {
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-root-back")
        press("compose-tv-root-back", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-category-movie")

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        assertEventuallyFocused("compose-tv-root-back")
    }

    @Test
    fun googleTvDpadMovesThroughDetailEpisodesAndBack() {
        val detailPayload =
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
        val detail = parseComposeDetail(detailPayload)
        assertNotNull(detail)
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(screen = "details", detail = detail)
        )
        composeRule.waitForIdle()

        assertEventuallyFocused("compose-tv-root-back")
        press("compose-tv-root-back", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-tv-detail-episode-0")

        press("compose-tv-detail-episode-0", androidx.compose.ui.input.key.Key.DirectionDown)
        assertEventuallyFocused("compose-tv-detail-episode-1")

        press("compose-tv-detail-episode-1", androidx.compose.ui.input.key.Key.DirectionUp)
        assertEventuallyFocused("compose-tv-detail-episode-0")

        press("compose-tv-detail-episode-0", androidx.compose.ui.input.key.Key.DirectionUp)
        assertEventuallyFocused("compose-tv-root-back")
    }

    @Test
    fun backKeyFinishesTheTestHostActivity() {
        val activity = composeRule.activity
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activity.onBackPressedDispatcher.onBackPressed()
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        assertTrue(activity.isFinishing || activity.isDestroyed)
    }

    private fun press(
        testTag: String,
        key: androidx.compose.ui.input.key.Key
    ) {
        composeRule.onNodeWithTag(testTag).performKeyInput { pressKey(key) }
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
    fun malformedAndOversizedLegacyHomePayloadsAreRejectedByParser() {
        assertTrue(parsePreviewCatalogs("{invalid-json").isEmpty())
        assertTrue(
            parsePreviewCatalogs(
                "x".repeat(CineHubComposeShellActivity.MAX_PAYLOAD_CHARS + 1)
            ).isEmpty()
        )
    }

    @Test
    fun validCatalogPayloadIsParsedWithoutLaunchingRetiredLegacyHome() {
        val payload =
            """
            {"rows":[{"title":"Catálogo de teste",
            "metas":[{"id":"tt123","name":"Filme de teste","releaseInfo":"2026","type":"movie"}]}]}
            """.trimIndent()
        val catalogs = parsePreviewCatalogs(payload)
        assertEquals(1, catalogs.size)
        assertEquals("tt123", catalogs.single().items.single().id)
    }

    @Test
    fun composeDetailParsesMetadataAndEpisodeListForDpadNavigation() {
        val payload =
            """
            {"id":"tt123","kind":"series","contentKind":"","name":"Série de teste",
            "description":"Sinopse","releaseInfo":"2026","genres":["Drama"],
            "videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1},
            {"id":"tt123:1:2","title":"Segundo episódio","season":1,"episode":2}]}
            """.trimIndent()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_DETAIL_PAYLOAD, payload)

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertEquals(2, activity.loadedDetailEpisodeCount)
                assertFalse("Compose detail must remain open", activity.isFinishing)
            }
            listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN).forEach {
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(it)
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }
            scenario.onActivity { activity ->
                assertFalse(
                    "Compose detail must remain open during D-pad navigation",
                    activity.isFinishing
                )
            }
        }
    }
}
