package com.cinehub.exoplayer

import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Continuous UI journeys used by the emulator screen recording.
 *
 * The same production Compose screens are rendered with deterministic local fixtures;
 * native Rust/addon/network/player integration is covered by separate integration tests.
 */
class CineHubFullJourneyTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubTvDpadTestHostActivity>()

    private fun hasLeanbackFeature(): Boolean =
        InstrumentationRegistry.getInstrumentation().targetContext.packageManager
            .hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun captureStep(name: String) {
        composeRule.waitForIdle()
        // Instrumentation context owns the androidTest APK's external-files directory.
        // The runner pulls from com.cinehub.exoplayer.test, not the production app package.
        val context = InstrumentationRegistry.getInstrumentation().context
        val directory = requireNotNull(context.getExternalFilesDir("cinehub-journey"))
        check(directory.exists() || directory.mkdirs()) {
            "Não foi possível criar a pasta de screenshots da jornada: $directory"
        }
        val screenshot = File(directory, "$name.png")
        val saved = UiDevice.getInstance(
            InstrumentationRegistry.getInstrumentation()
        ).takeScreenshot(screenshot)
        check(saved && screenshot.isFile && screenshot.length() > 0L) {
            "Screenshot ausente ou vazio para a etapa $name"
        }
        File(directory, "journey-index.txt").appendText(name + "=" + screenshot.name + "\n")
    }

    @Test
    fun mobileJourneyCoversPrimaryTabsContentAndRecoveryStates() {
        assumeFalse(
            "A jornada mobile exige um AVD sem FEATURE_LEANBACK",
            hasLeanbackFeature()
        )
        val host = composeRule.activity
        host.isGoogleTv = false
        val homeSnapshot = host.snapshot
        host.showSnapshot(homeSnapshot.copy(telemetryConsentRequired = true))
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ajude a melhorar o CineHub").assertExists()
        composeRule.onNodeWithTag("compose-telemetry-consent-deny").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-telemetry-consent-allow").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-mobile-bottom-nav").assertDoesNotExist()
        captureStep("00-telemetry-consent")
        composeRule.onNodeWithTag("compose-telemetry-consent-deny").performClick()
        composeRule.runOnIdle {
            assertEquals(false, host.lastTelemetryConsent)
        }
        host.showSnapshot(homeSnapshot.copy(telemetryConsentRequired = true))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-telemetry-consent-allow").performClick()
        composeRule.runOnIdle {
            assertEquals(true, host.lastTelemetryConsent)
        }
        host.showRoute("home")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-root").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-mobile-featured").assertExists()
        captureStep("01-home")

        composeRule.onNodeWithTag("compose-mobile-category-series").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-mobile-catalog")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-catalog-item-tt789")
            )
        composeRule.onNodeWithTag("compose-catalog-item-tt789").assertExists()
        captureStep("02-home-series")

        composeRule.onNodeWithTag("compose-mobile-category-anime").performClick()
        composeRule.onNodeWithTag("compose-mobile-catalog")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-catalog-item-anime-1")
            )
        composeRule.onNodeWithTag("compose-catalog-item-anime-1").assertExists()
        captureStep("03-home-anime")

        composeRule.onNodeWithTag("compose-mobile-search-action").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-mobile-root").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-mobile-search-input").performTextInput("CineHub")
        composeRule.onNodeWithTag("compose-mobile-search-submit").performClick()
        composeRule.runOnIdle {
            assertEquals("CineHub", host.lastSearchQuery)
        }
        captureStep("04-search")

        composeRule.onNodeWithTag("compose-mobile-nav-home").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-mobile-featured-action").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Filme de teste").assertExists()
        composeRule.onNodeWithText("Ver fontes disponíveis").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-stream-option-0").assertIsDisplayed()
        captureStep("05-movie-sources")

        composeRule.onNodeWithTag("compose-stream-option-0").performClick()
        composeRule.runOnIdle {
            assertEquals(0, host.lastStreamIndex)
            assertEquals("play", host.lastStreamAction)
        }
        captureStep("06-stream-selected")

        composeRule.onNodeWithText("Voltar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-mobile-nav-home").performClick()
        composeRule.onNodeWithTag("compose-mobile-category-anime").performClick()
        composeRule.onNodeWithTag("compose-mobile-catalog")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-catalog-item-anime-1")
            )
        composeRule.onNodeWithTag("compose-catalog-item-anime-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Anime de teste").assertExists()
        composeRule.onNodeWithText("1. Piloto").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals("episode", host.lastDetailAction)
            assertEquals("anime-1:1:1", host.selectedItemId)
        }
        composeRule.onNodeWithTag("compose-stream-option-0").assertExists()
        captureStep("07-anime-episode-sources")

        composeRule.onNodeWithText("Voltar").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-mobile-nav-library").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Biblioteca").assertExists()
        composeRule.onNodeWithTag("compose-library-item-0").assertIsDisplayed()
        captureStep("08-library")
        composeRule.onNodeWithTag("compose-library-remove-0").performClick()
        composeRule.runOnIdle {
            assertEquals("tt123", host.removedLibraryItemId)
        }
        composeRule.onNodeWithTag("compose-library-back").performClick()

        composeRule.onNodeWithTag("compose-mobile-nav-addons").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Addon instalado").assertExists()
        composeRule.onNodeWithTag("compose-addons-status").assertExists()
        captureStep("09-addons")
        composeRule.onNodeWithTag("compose-addon-remove-0").performClick()
        composeRule.runOnIdle {
            assertEquals("remove:installed-0", host.lastAddonAction)
        }
        composeRule.onNodeWithTag("compose-addons-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-addon-search")
            )
        composeRule.onNodeWithTag("compose-addon-search").performTextInput("Addon da comunidade")
        composeRule.onNodeWithTag("compose-addons-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-addon-community-install-0")
            )
        composeRule.onNodeWithTag("compose-addon-community-install-0").performClick()
        composeRule.runOnIdle {
            assertEquals("install:community-0", host.lastAddonAction)
        }
        composeRule.onNodeWithTag("compose-addons-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-addon-url")
            )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-addon-url")
            .assertIsDisplayed()
            .performTextInput("https://addons.example/manifest.json")
        composeRule.onNodeWithTag("compose-addons-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-addon-install")
            )
        composeRule.onNodeWithTag("compose-addon-install")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(
                "manual:https://addons.example/manifest.json",
                host.lastAddonAction
            )
        }
        captureStep("09-addons-installation-actions")
        composeRule.onNodeWithTag("compose-addons-back").performClick()

        composeRule.onNodeWithTag("compose-mobile-nav-settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Configurações").assertExists()
        composeRule.onNodeWithTag("compose-settings-back").assertExists()
        composeRule.onNodeWithText("Escuro").performClick()
        composeRule.onNodeWithText("Inglês").performClick()
        // Settings is one scrollable parent; scroll the list to the semantic child first.
        composeRule.onNodeWithTag("compose-settings-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-settings-telemetry-consent")
            )
        composeRule.onNodeWithTag("compose-settings-telemetry-consent")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("compose-settings-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-settings-save")
            )
        composeRule.onNodeWithTag("compose-settings-save").performClick()
        composeRule.runOnIdle {
            val saved = org.json.JSONObject(host.lastSettingsPayload)
            assertEquals("dark", saved.getString("theme"))
            assertEquals("en", saved.getString("subtitleLanguage"))
            assertTrue(saved.getBoolean("telemetryEnabled"))
        }
        captureStep("10-settings")
        composeRule.onNodeWithTag("compose-settings-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-settings-advanced")
            )
        composeRule.onNodeWithTag("compose-settings-advanced").performClick()
        composeRule.onNodeWithTag("compose-settings-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasTestTag("compose-settings-open-library")
            )
        composeRule.onNodeWithTag("compose-settings-open-library").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Biblioteca").assertExists()
        captureStep("10-settings-open-library")
        composeRule.onNodeWithTag("compose-library-back").performClick()

        host.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                title = "Catálogos vazios",
                catalogs = emptyList()
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nenhum título disponível nesta categoria.").assertExists()
        captureStep("11-empty-state")

        host.showRoute("streams-error")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-streams-retry").assertExists()
        composeRule.onNodeWithText(
            "Nenhuma fonte reproduzível encontrada. " +
                "Verifique os addons instalados ou tente novamente."
        ).assertExists()
        composeRule.onNodeWithTag("compose-streams-retry").performClick()
        composeRule.runOnIdle {
            assertEquals(-1, host.lastStreamIndex)
            assertEquals("retry", host.lastStreamAction)
        }
        captureStep("12-stream-error-retry")
    }

    @Test
    fun googleTvJourneyCoversDpadDetailsAddonsLibrarySettingsAndErrors() {
        assumeTrue(
            "A jornada Google TV exige FEATURE_LEANBACK",
            hasLeanbackFeature()
        )
        val host = composeRule.activity
        host.isGoogleTv = true
        val homeSnapshot = host.snapshot
        composeRule.waitForIdle()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

        host.showSnapshot(homeSnapshot.copy(telemetryConsentRequired = true))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-telemetry-consent").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-consent-deny").assertIsFocused()
        captureStep("tv-00-telemetry-consent")
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-consent-allow").assertIsFocused()
        device.pressDPadCenter()
        composeRule.runOnIdle {
            assertEquals(true, host.lastTelemetryConsent)
        }
        host.showRoute("home")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-tv-root").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
        captureStep("tv-01-home")

        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-anime").assertIsFocused()
        captureStep("tv-02-category-navigation")

        host.showRoute("search")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-search-input").performTextInput("CineHub")
        composeRule.onNodeWithTag("compose-tv-search-input").assertIsFocused()
        composeRule.onNodeWithTag("compose-tv-search-submit").assertIsEnabled()
        // The Google TV IME owns D-pad navigation while its on-screen keyboard is open.
        // Dismiss it first, then verify that the app's own focus route reaches Buscar.
        device.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-search-input").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-search-submit").assertIsFocused()
        device.pressDPadCenter()
        composeRule.runOnIdle {
            assertEquals("CineHub", host.lastSearchQuery)
        }
        captureStep("tv-03-search")

        host.showRoute("details")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-0").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-1").assertIsFocused()
        captureStep("tv-04-episode-navigation")
        device.pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals("episode", host.lastDetailAction)
        }
        composeRule.onNodeWithText("Fonte de teste").assertExists()
        captureStep("tv-05-stream-selection")

        composeRule.runOnIdle {
            host.showRoute("addons")
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Addon instalado").assertExists()
        composeRule.onNodeWithTag("compose-addons-list")
            .performScrollToNode(
                androidx.compose.ui.test.hasText("Catálogo da comunidade")
            )
        composeRule.onNodeWithText("Catálogo da comunidade").assertIsDisplayed()
        composeRule.onNodeWithText("Buscar addons").assertIsDisplayed()
        composeRule.onNodeWithText("URL de instalação manual").assertIsDisplayed()
        composeRule.onNodeWithText("Instalar addon").assertIsDisplayed()
        captureStep("tv-06-addons")

        host.showRoute("library")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Biblioteca").assertExists()
        composeRule.onNodeWithTag("compose-library-item-0").assertIsDisplayed()
        captureStep("tv-07-library")

        host.showRoute("settings")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-settings-back").assertIsFocused()
        composeRule.onNodeWithText("Configurações").assertExists()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("✓ Automático").assertIsFocused()
        captureStep("tv-08-settings")

        host.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                title = "Catálogos vazios",
                catalogs = emptyList()
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Nenhum título disponível nesta categoria.").assertExists()
        captureStep("tv-09-empty-state")

        host.showRoute("streams-error")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Buscar fontes novamente").assertExists()
        captureStep("tv-10-stream-error")
    }
}
