package com.cinehub.exoplayer

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CineHubComposeShellActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubTvDpadTestHostActivity>()

    @Test
    fun initialFocusDoesNotStealDpadNavigationAfterLeavingBack() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        device.pressDPadLeft()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        repeat(3) {
            device.pressDPadRight()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
            device.pressDPadLeft()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        }
    }

    @Test
    fun updateChannelCanBeFocusedWithTvRemote() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val payload = org.json.JSONObject().put("updateChannel", "stable").toString()
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD, payload)
        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            assertTrue(
                "Settings must initially focus the Back button",
                device.wait(Until.hasObject(By.desc("cinehub-focus:back")), 15_000)
            )
            repeat(6) {
                device.pressDPadDown()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }
            assertTrue(
                "Advanced settings must receive focus before expansion",
                device.wait(Until.hasObject(By.desc("cinehub-focus:advanced")), 3_000)
            )
            device.pressDPadCenter()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            repeat(3) {
                device.pressDPadDown()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }
            assertTrue(
                "Stable channel must be reachable after expanding advanced settings",
                device.wait(Until.hasObject(By.desc("cinehub-focus:update-channel-stable")), 3_000)
            )
            device.pressDPadRight()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertTrue(
                "Right must move focus to the Beta channel",
                device.wait(Until.hasObject(By.desc("cinehub-focus:update-channel-beta")), 3_000)
            )
            device.pressDPadLeft()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertTrue(
                "Left must return focus to the Stable channel",
                device.wait(
                    Until.hasObject(By.desc("cinehub-focus:update-channel-stable")),
                    3_000
                )
            )
        }
    }
    @Test
    fun updateChannelSelectionChangesToBetaAfterDpadCenter() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, CineHubTvDpadTestHostActivity::class.java)
            .putExtra(CineHubTvDpadTestHostActivity.EXTRA_SETTINGS_TEST, true)
        ActivityScenario.launch<CineHubTvDpadTestHostActivity>(intent).use {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            assertTrue(
                "Settings must initially focus the Back button",
                device.wait(Until.hasObject(By.desc("cinehub-focus:back")), 15_000)
            )
            repeat(6) {
                device.pressDPadDown()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }
            assertTrue(
                "Advanced settings must receive focus before expansion",
                device.wait(Until.hasObject(By.desc("cinehub-focus:advanced")), 3_000)
            )
            device.pressDPadCenter()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            repeat(3) {
                device.pressDPadDown()
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            }
            assertTrue(
                "Stable channel must be reachable after expanding advanced settings",
                device.wait(
                    Until.hasObject(By.desc("cinehub-focus:update-channel-stable")),
                    3_000
                )
            )
            device.pressDPadRight()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertTrue(
                "Beta channel must receive focus before selection",
                device.wait(
                    Until.hasObject(By.desc("cinehub-focus:update-channel-beta")),
                    3_000
                )
            )
            device.pressDPadCenter()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            assertTrue(
                "Selecting Beta must update the selected channel indicator",
                device.wait(Until.hasObject(By.text("✓ Beta")), 3_000)
            )
            it.onActivity { activity -> assertEquals("beta", activity.updateChannel) }
        }
    }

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
