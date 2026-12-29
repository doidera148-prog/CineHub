package com.cinehub.exoplayer

import androidx.compose.ui.text.TextLayoutResult
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.tv.material3.CardDefaults as TvCardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import java.io.File
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class CineHubComposeShellActivityTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubTvDpadTestHostActivity>()

    private fun hasLeanbackFeature(): Boolean =
        InstrumentationRegistry.getInstrumentation().targetContext.packageManager
            .hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun assumeGoogleTvDevice() {
        assumeTrue(
            "D-pad focus and restoration tests require FEATURE_LEANBACK",
            hasLeanbackFeature()
        )
    }

    private fun assumeMobileDevice() {
        assumeFalse(
            "Mobile Home layout tests require a non-Leanback device",
            hasLeanbackFeature()
        )
    }

    private fun waitForTvNodeFocus(tag: String) {
        composeRule.waitUntil(5_000) {
            runCatching {
                composeRule.onNodeWithTag(tag).assertIsFocused()
            }.isSuccess
        }
    }

    private fun captureUiEvidence(fileName: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val evidenceDirectory = File(
            requireNotNull(context.getExternalFilesDir(null)),
            "cinehub-marco1-evidence"
        )
        check(evidenceDirectory.isDirectory || evidenceDirectory.mkdirs()) {
            "Could not create the Marco 1 visual-evidence directory"
        }
        val destination = File(evidenceDirectory, fileName)
        val device = UiDevice.getInstance(instrumentation)
        check(device.takeScreenshot(destination)) {
            "Could not capture Marco 1 visual evidence: $fileName"
        }
        check(destination.isFile && destination.length() > 0L) {
            "Marco 1 visual evidence was not written: ${destination.absolutePath}"
        }

        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "Marco 1 visual evidence export requires Android 10 or later"
        }

        // Publish from the app process; shell cannot reliably read Android/data
        // app-specific directories on modern Android because of scoped storage.
        val sharedDirectory = "${Environment.DIRECTORY_DOWNLOADS}/cinehub-marco1-evidence"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, sharedDirectory)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val contentUri = requireNotNull(
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ) {
            "Could not create the Marco 1 visual-evidence entry in Downloads"
        }

        try {
            val copiedBytes = destination.inputStream().use { input ->
                requireNotNull(resolver.openOutputStream(contentUri, "w")) {
                    "Could not open the Marco 1 visual-evidence output stream"
                }.use { output -> input.copyTo(output) }
            }
            check(copiedBytes == destination.length()) {
                "Marco 1 visual evidence copy was incomplete: " +
                    "copied=$copiedBytes expected=${destination.length()}"
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            check(resolver.update(contentUri, publishValues, null, null) == 1) {
                "Could not publish the Marco 1 visual-evidence entry in Downloads"
            }
        } catch (failure: Exception) {
            resolver.delete(contentUri, null, null)
            throw failure
        }

        Log.i("CineHubM1Evidence", "capture=$fileName bytes=${destination.length()}")
        Log.i(
            "CineHubM1Evidence",
            "shared_evidence_directory=/sdcard/Download/cinehub-marco1-evidence"
        )
    }

    @Test
    fun googleTvFirstRunConsentDefaultsFocusToDenialAndSupportsDpadCenter() {
        assumeGoogleTvDevice()
        composeRule.activity.lastTelemetryConsentDecision = null
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                telemetryConsentRequired = true
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-tv-telemetry-consent").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-consent-deny").assertIsFocused()

        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressDPadCenter()
        composeRule.waitUntil(5_000) {
            composeRule.activity.lastTelemetryConsentDecision == false
        }

        assertEquals(false, composeRule.activity.lastTelemetryConsentDecision)
        composeRule.onNodeWithTag("compose-tv-telemetry-consent").assertDoesNotExist()
    }

    @Test
    fun googleTvHomeKeepsLongCatalogTitleVisibleOn720p() {
        assumeGoogleTvDevice()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog(
                        "Popular",
                        listOf(
                            PreviewItem(
                                id = "tv-visible-720p",
                                kind = "movie",
                                contentKind = "",
                                title = "The Further Mis-Adventures of Cliff Booth",
                                subtitle = "2026 · movie"
                            )
                        )
                    )
                )
            )
        )
        composeRule.waitForIdle()
        waitForTvNodeFocus("compose-tv-featured-hero")
        composeRule.waitForIdle()

        val heroNode = composeRule.onNodeWithTag(
            "compose-tv-featured-hero",
            useUnmergedTree = true
        )
        heroNode.assertExists().assertIsDisplayed()
        val heroTitleNode = composeRule.onNodeWithTag(
            "compose-tv-featured-title",
            useUnmergedTree = true
        )
        val heroCtaNode = composeRule.onNodeWithTag(
            "compose-tv-featured-cta",
            useUnmergedTree = true
        )
        heroTitleNode.assertExists().assertIsDisplayed()
        heroCtaNode.assertExists().assertIsDisplayed()
        val heroBounds = heroNode.fetchSemanticsNode().boundsInRoot
        val heroTitleBounds = heroTitleNode.fetchSemanticsNode().boundsInRoot
        val heroCtaBounds = heroCtaNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "720p Billboard headline must remain fully inside the hero: " +
                "title=$heroTitleBounds hero=$heroBounds",
            heroTitleBounds.top >= heroBounds.top - 1f &&
                heroTitleBounds.bottom <= heroBounds.bottom + 1f
        )
        assertTrue(
            "720p Billboard CTA must remain fully inside the hero: " +
                "cta=$heroCtaBounds hero=$heroBounds",
            heroCtaBounds.top >= heroBounds.top - 1f &&
                heroCtaBounds.bottom <= heroBounds.bottom + 1f
        )

        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsDisplayed()
        val titleNode = composeRule.onNodeWithTag(
            "compose-tv-catalog-title-tv-visible-720p",
            useUnmergedTree = true
        )
        val subtitleNode = composeRule.onNodeWithTag(
            "compose-tv-catalog-subtitle-tv-visible-720p",
            useUnmergedTree = true
        )
        titleNode.assertIsDisplayed().assertTextEquals(
            "The Further Mis-Adventures of Cliff Booth"
        )
        val titleLayoutResults = mutableListOf<TextLayoutResult>()
        titleNode.performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(titleLayoutResults)
        }
        assertEquals("The title must expose one text layout", 1, titleLayoutResults.size)
        val titleLayout = titleLayoutResults.single()
        assertEquals(2, titleLayout.lineCount)
        assertTrue(
            "The final visible title line must be ellipsized",
            titleLayout.isLineEllipsized(titleLayout.lineCount - 1)
        )
        subtitleNode.assertIsDisplayed().assertTextEquals("2026 · movie")
        val viewportBounds = composeRule.onNodeWithTag("compose-tv-catalog-viewport")
            .fetchSemanticsNode().boundsInRoot
        val titleBounds = titleNode.fetchSemanticsNode().boundsInRoot
        val subtitleBounds = subtitleNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "720p catalog title must remain inside the visible list: " +
                "title=$titleBounds viewport=$viewportBounds",
            titleBounds.top >= viewportBounds.top - 1f &&
                titleBounds.bottom <= viewportBounds.bottom + 1f
        )
        assertTrue(
            "720p catalog subtitle must remain inside the visible list: " +
                "subtitle=$subtitleBounds viewport=$viewportBounds",
            subtitleBounds.top >= viewportBounds.top - 1f &&
                subtitleBounds.bottom <= viewportBounds.bottom + 1f
        )

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()

        val compactHeroBounds = heroNode.fetchSemanticsNode().boundsInRoot
        val compactHeroTitleBounds = heroTitleNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "720p compact Billboard headline must remain inside the hero: " +
                "title=$compactHeroTitleBounds hero=$compactHeroBounds",
            compactHeroTitleBounds.left >= compactHeroBounds.left - 1f &&
                compactHeroTitleBounds.top >= compactHeroBounds.top - 1f &&
                compactHeroTitleBounds.right <= compactHeroBounds.right + 1f &&
                compactHeroTitleBounds.bottom <= compactHeroBounds.bottom + 1f
        )
        composeRule.onNodeWithTag(
            "compose-tv-featured-cta",
            useUnmergedTree = true
        ).assertDoesNotExist()
    }

    @Test
    fun googleTvNavigationRailUsesMeasuredContentWidth() {
        assumeGoogleTvDevice()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = emptyList()
            )
        )
        composeRule.waitForIdle()

        val root = composeRule.onNodeWithTag("compose-tv-root")
            .fetchSemanticsNode().boundsInRoot
        val rail = composeRule.onNodeWithTag("compose-tv-navigation-rail")
            .fetchSemanticsNode().boundsInRoot
        val widestNavigationItem = composeRule.onNodeWithTag("compose-tv-nav-home-customize")
            .fetchSemanticsNode().boundsInRoot
        val mainContent = composeRule.onNodeWithTag("compose-tv-main-content")
            .fetchSemanticsNode().boundsInRoot

        assertTrue("Navigation rail must have a measured, non-zero width: $rail", rail.width > 0f)
        assertTrue(
            "Navigation rail must respect horizontal safe inset: root=$root rail=$rail",
            rail.left > root.left
        )
        assertTrue(
            "Main content must preserve the trailing horizontal safe inset: " +
                "root=$root content=$mainContent",
            mainContent.right < root.right
        )
        assertTrue(
            "Navigation rail width must follow its widest item, not a window percentage: " +
                "rail=$rail widestItem=$widestNavigationItem",
            kotlin.math.abs(rail.width - widestNavigationItem.width) <= 1f
        )
        assertTrue(
            "Main content must begin after the measured navigation rail: " +
                "rail=$rail content=$mainContent",
            mainContent.left >= rail.right - 1f
        )

        val mainHeader = composeRule.onNodeWithTag("compose-tv-main-header")
            .fetchSemanticsNode().boundsInRoot
        val categoryActions = composeRule.onNodeWithTag("compose-tv-category-actions")
            .fetchSemanticsNode().boundsInRoot
        val mainContentHeightDp = mainContent.height / composeRule.density.density
        val expectedMainSpacingDp = (mainContentHeightDp * 0.0185f).roundToInt()
        val expectedMainSpacingPx = expectedMainSpacingDp * composeRule.density.density
        assertTrue(
            "Main content spacing must use the measured Column height: " +
                "header=$mainHeader categories=$categoryActions " +
                "expectedGapPx=$expectedMainSpacingPx",
            kotlin.math.abs(
                (categoryActions.top - mainHeader.bottom) - expectedMainSpacingPx
            ) <= 2f
        )
        val firstCategory = composeRule.onNodeWithTag("compose-category-movie")
            .fetchSemanticsNode().boundsInRoot
        val lastCategory = composeRule.onNodeWithTag("compose-category-anime")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Category actions must use the measured main-content width: " +
                "actions=$categoryActions content=$mainContent",
            kotlin.math.abs(categoryActions.width - mainContent.width) <= 1f
        )
        assertTrue(
            "Category actions must remain inside their measured parent: " +
                "actions=$categoryActions first=$firstCategory last=$lastCategory",
            firstCategory.left >= categoryActions.left - 1f &&
                lastCategory.right <= categoryActions.right + 1f
        )
    }

    @Test
    fun googleTvCatalogCardWidthUsesItsMeasuredRowViewport() {
        assumeGoogleTvDevice()
        composeRule.activity.isGoogleTv = true
        val catalog = PreviewCatalog(
            title = "Filmes",
            items = listOf(
                PreviewItem("measured-card-1", "movie", "", "Filme um", ""),
                PreviewItem("measured-card-2", "movie", "", "Filme dois", "")
            ),
            id = "measured-catalog"
        )
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(screen = "home", catalogs = listOf(catalog))
        )
        composeRule.waitForIdle()

        val viewport = composeRule.onNodeWithTag("compose-tv-catalog-viewport")
            .fetchSemanticsNode().boundsInRoot
        val constraintSpace = composeRule.onNodeWithTag("compose-tv-catalog-constraint-space")
            .fetchSemanticsNode().boundsInRoot
        val sectionTitle = composeRule.onNodeWithTag(
            "compose-tv-catalog-section-title-measured-catalog"
        ).fetchSemanticsNode().boundsInRoot
        val row = composeRule.onNodeWithTag("compose-tv-catalog-row-measured-catalog")
            .fetchSemanticsNode().boundsInRoot
        val card = composeRule.onNodeWithTag("compose-tv-first-catalog-item")
            .fetchSemanticsNode().boundsInRoot
        val density = composeRule.density.density
        val catalogCardSpacingDp = ((row.width / density) * 0.0167f).roundToInt()
        val rowContentInsetPx = (catalogCardSpacingDp / 2) * density
        val expectedWidth = (row.width - 2f * rowContentInsetPx) * 0.154f

        assertTrue("Catalog viewport must have a finite measured width: $row", row.width > 0f)
        assertTrue(
            "Weighted constraint container must match the actual vertical list viewport: " +
                "constraints=$constraintSpace viewport=$viewport",
            kotlin.math.abs(constraintSpace.height - viewport.height) <= 1f
        )
        val viewportHeightDp = viewport.height / composeRule.density.density
        val expectedSectionSpacingDp = (viewportHeightDp * 0.037f).roundToInt()
        val expectedHeaderSpacingDp = (expectedSectionSpacingDp / 2f).roundToInt()
        val expectedHeaderSpacingPx = expectedHeaderSpacingDp * composeRule.density.density
        assertTrue(
            "Catalog header gap must come from the measured vertical viewport: " +
                "title=$sectionTitle row=$row expectedGapPx=$expectedHeaderSpacingPx",
            kotlin.math.abs(
                (row.top - sectionTitle.bottom) - expectedHeaderSpacingPx
            ) <= 2f
        )
        assertTrue(
            "Card width must be derived from its own LazyRow viewport: " +
                "row=$row card=$card expectedWidth=$expectedWidth",
            kotlin.math.abs(card.width - expectedWidth) <= 2f
        )
    }

    @Test
    fun googleTvCatalogFocusScrollsHorizontallyAndVertically() {
        assumeGoogleTvDevice()
        val itemsPerRow = 8
        fun catalogItems(rowId: String) = List(itemsPerRow) { index ->
            PreviewItem(
                id = "$rowId-$index",
                kind = "movie",
                contentKind = "",
                title = "Filme $index da $rowId",
                subtitle = "2026 · movie"
            )
        }
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog("Primeira fileira", catalogItems("row-one"), "scroll-row-one"),
                    PreviewCatalog("Segunda fileira", catalogItems("row-two"), "scroll-row-two"),
                    PreviewCatalog(
                        "Terceira fileira",
                        catalogItems("row-three"),
                        "scroll-row-three"
                    )
                )
            )
        )
        composeRule.waitForIdle()
        waitForTvNodeFocus("compose-tv-featured-hero")

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsFocused()

        repeat(itemsPerRow - 1) {
            device.pressDPadRight()
            composeRule.waitForIdle()
        }

        val horizontalCard = composeRule.onNodeWithTag("compose-tv-catalog-item-row-one-7")
        horizontalCard.assertIsFocused().assertIsDisplayed()
        val horizontalViewportBounds = composeRule.onNodeWithTag(
            "compose-tv-catalog-row-scroll-row-one",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val horizontalCardBounds = horizontalCard.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Focused card must remain inside the horizontal LazyRow viewport: " +
                "card=$horizontalCardBounds viewport=$horizontalViewportBounds",
            horizontalCardBounds.left >= horizontalViewportBounds.left - 1f &&
                horizontalCardBounds.right <= horizontalViewportBounds.right + 1f
        )

        device.pressDPadDown()
        composeRule.waitUntil(5_000) {
            (0 until itemsPerRow).any { index ->
                runCatching {
                    composeRule.onNodeWithTag("compose-tv-catalog-item-row-two-$index")
                        .assertIsFocused()
                }.isSuccess
            }
        }
        val focusedSecondRowIndex = (0 until itemsPerRow).firstOrNull { index ->
            runCatching {
                composeRule.onNodeWithTag("compose-tv-catalog-item-row-two-$index")
                    .assertIsFocused()
            }.isSuccess
        }
        assertTrue(
            "D-pad down must enter the next catalog row",
            focusedSecondRowIndex != null
        )
        val verticalCard = composeRule.onNodeWithTag(
            "compose-tv-catalog-item-row-two-${requireNotNull(focusedSecondRowIndex)}"
        )
        verticalCard.assertIsDisplayed()
        val verticalCardBounds = verticalCard.fetchSemanticsNode().boundsInRoot
        val verticalViewportBounds = composeRule.onNodeWithTag(
            "compose-tv-catalog-viewport"
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Focused card must remain inside the vertical LazyColumn viewport: " +
                "card=$verticalCardBounds viewport=$verticalViewportBounds",
            verticalCardBounds.top >= verticalViewportBounds.top - 1f &&
                verticalCardBounds.bottom <= verticalViewportBounds.bottom + 1f
        )
    }

    @Test
    fun mobileSettingsShowsDeterminateApkDownloadProgress() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        val payload = """
            {
              "title": "Configurações",
              "updateChannel": "stable",
              "updateAvailable": true,
              "updateBusy": true,
              "updateDownloading": true,
              "updateProgress": {
                "downloadedBytes": 10485760,
                "totalBytes": 26214400,
                "percent": 40,
                "phase": "download"
              }
            }
        """.trimIndent()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "settings",
                title = "Configurações",
                settingsPayload = payload
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Baixando APK · 40%").assertExists()
        composeRule.onNodeWithText("10 MB de 25 MB").assertExists()
        composeRule.onNodeWithTag(
            "compose-update-download-progress"
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun mobileSettingsShowsIndeterminateApkDownloadProgressBeforeFirstUpdate() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        val payload = """
            {
              "title": "Configurações",
              "updateChannel": "stable",
              "updateAvailable": true,
              "updateBusy": true,
              "updateDownloading": true
            }
        """.trimIndent()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "settings",
                title = "Configurações",
                settingsPayload = payload
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Conectando para baixar o APK…").assertExists()
        composeRule.onNodeWithTag(
            "compose-update-download-progress"
        ).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun mobileHomeShowsExplicitEmptyCatalogAndErrorStates() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                title = "Início",
                catalogs = emptyList(),
                message = "Não foi possível atualizar os catálogos."
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-root").assertIsDisplayed()
        captureUiEvidence("mobile-home-empty-error-test-host.png")
        composeRule.onNodeWithText("Não foi possível atualizar os catálogos.").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Nenhum título disponível nesta categoria."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("compose-mobile-bottom-nav").assertIsDisplayed()
    }

    @Test
    fun googleTvCatalogFocusSurvivesSnapshotReordering() {
        assumeGoogleTvDevice()
        val items = listOf(
            PreviewItem(
                id = "movie-first",
                kind = "movie",
                contentKind = "",
                title = "Primeiro filme",
                subtitle = "2026 · movie"
            ),
            PreviewItem(
                id = "movie-second",
                kind = "movie",
                contentKind = "",
                title = "Segundo filme",
                subtitle = "2026 · movie"
            ),
            PreviewItem(
                id = "movie-focused",
                kind = "movie",
                contentKind = "",
                title = "Filme focado",
                subtitle = "2026 · movie"
            ),
            PreviewItem(
                id = "movie-last",
                kind = "movie",
                contentKind = "",
                title = "Último filme",
                subtitle = "2026 · movie"
            )
        )
        val catalog = PreviewCatalog(
            title = "Catálogo com identidade estável",
            items = items,
            id = "stable-catalog"
        )
        val snapshot = ComposeSessionSnapshot(
            screen = "home",
            catalogs = listOf(catalog)
        )
        composeRule.activity.showSnapshot(snapshot)
        composeRule.waitForIdle()
        waitForTvNodeFocus("compose-tv-featured-hero")

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        device.pressDPadDown()
        composeRule.waitForIdle()
        repeat(2) {
            device.pressDPadRight()
            composeRule.waitForIdle()
        }

        val focusedItemTag = "compose-tv-catalog-item-${items[2].id}"
        composeRule.onNodeWithTag(focusedItemTag).assertIsFocused().assertIsDisplayed()

        val reorderedItems = listOf(items[0], items[1], items[3], items[2])
        composeRule.activity.showSnapshot(
            snapshot.copy(catalogs = listOf(catalog.copy(items = reorderedItems)))
        )
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) {
            runCatching {
                composeRule.onNodeWithTag(focusedItemTag).assertIsFocused()
            }.isSuccess
        }

        composeRule.onNodeWithTag(focusedItemTag).assertIsFocused().assertIsDisplayed()
        composeRule.onNodeWithTag(
            "compose-tv-catalog-title-${items[2].id}",
            useUnmergedTree = true
        ).assertTextEquals(items[2].title)
    }

    @Test
    fun parsesBoundedHomeLoadStateFromSnapshot() {
        val snapshot = requireNotNull(
            parseComposeSessionSnapshot(
                "home",
                """
                {
                  "rows": [],
                  "homeLoadState": {
                    "status": "timeout",
                    "pendingKinds": ["movie", "movie", "unknown", "series"],
                    "failedKinds": ["anime", "invalid"],
                    "retryingKinds": ["series", "unknown"],
                    "message": "Tempo limite"
                  }
                }
                """.trimIndent()
            )
        )

        assertEquals("timeout", snapshot.homeLoadState.status)
        assertEquals(listOf("movie", "series"), snapshot.homeLoadState.pendingKinds)
        assertEquals(listOf("anime"), snapshot.homeLoadState.failedKinds)
        assertEquals(listOf("series"), snapshot.homeLoadState.retryingKinds)
        assertEquals("Tempo limite", snapshot.homeLoadState.message)
    }

    @Test
    fun mobileHomeShowsLoadingWithoutPrematureEmptyState() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = emptyList(),
                homeLoadState = ComposeHomeLoadState(
                    status = "loading",
                    pendingKinds = listOf("movie"),
                    message = "Carregando catálogos…"
                )
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-home-load-status").assertIsDisplayed()
        composeRule.onNodeWithText("Carregando catálogos…").assertIsDisplayed()
        composeRule.onNodeWithText("Nenhum título disponível nesta categoria.")
            .assertDoesNotExist()
        captureUiEvidence("mobile-home-loading-test-host.png")
    }

    @Test
    fun mobileHomeShowsLoadingAndRetryForFailedCategory() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = emptyList(),
                homeLoadState = ComposeHomeLoadState(
                    status = "timeout",
                    failedKinds = listOf("movie"),
                    message = "A consulta demorou mais que o esperado."
                )
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-home-load-status").assertIsDisplayed()
        composeRule.onNodeWithText("A consulta demorou mais que o esperado.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Nenhum título disponível nesta categoria.")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("compose-mobile-home-retry-movie")
            .assertIsDisplayed()
        captureUiEvidence("mobile-home-retry-test-host.png")
        composeRule.onNodeWithTag("compose-mobile-home-retry-movie").performClick()
        assertEquals("movie", composeRule.activity.lastHomeRetryKind)
    }

    @Test
    fun googleTvHomeExposesRetryAsDpadTargetForFailedCategory() {
        assumeGoogleTvDevice()
        composeRule.activity.isGoogleTv = true
        val failedHomeSnapshot = ComposeSessionSnapshot(
            screen = "home",
            catalogs = listOf(
                PreviewCatalog(
                    "Filmes",
                    listOf(PreviewItem("home-retry-movie", "movie", "", "Filme preservado", ""))
                )
            ),
            homeLoadState = ComposeHomeLoadState(
                status = "offline",
                failedKinds = listOf("movie"),
                message = "Sem conexão. Verifique a rede."
            )
        )
        composeRule.activity.showSnapshot(failedHomeSnapshot)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-tv-home-load-status").assertIsDisplayed()
        composeRule.onNodeWithText("Sem conexão. Verifique a rede.").assertIsDisplayed()
        waitForTvNodeFocus("compose-tv-featured-hero")

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-home-retry-movie")
            .assertIsFocused()
        captureUiEvidence("google-tv-home-retry-test-host.png")
        device.pressDPadCenter()
        composeRule.waitForIdle()
        assertEquals("movie", composeRule.activity.lastHomeRetryKind)

        composeRule.activity.showSnapshot(
            failedHomeSnapshot.copy(
                homeLoadState = ComposeHomeLoadState(
                    status = "partial",
                    pendingKinds = listOf("movie"),
                    retryingKinds = listOf("movie"),
                    message = "Tentando novamente…"
                )
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-home-retry-movie").assertIsFocused()
    }

    @Test
    fun googleTvHomePreservesValidRowsWhenMovieCatalogFailsPartially() {
        assumeGoogleTvDevice()
        composeRule.activity.isGoogleTv = true

        val partialHomeSnapshot = ComposeSessionSnapshot(
            screen = "home",
            catalogs = listOf(
                PreviewCatalog(
                    title = "Filmes",
                    items = listOf(
                        PreviewItem(
                            id = "partial-movie",
                            kind = "movie",
                            contentKind = "",
                            title = "Filme preservado durante falha parcial",
                            subtitle = ""
                        )
                    ),
                    id = "partial-movies"
                ),
                PreviewCatalog(
                    title = "Séries",
                    items = listOf(
                        PreviewItem(
                            id = "partial-series",
                            kind = "series",
                            contentKind = "",
                            title = "Série disponível",
                            subtitle = ""
                        )
                    ),
                    id = "partial-series"
                ),
                PreviewCatalog(
                    title = "Animes",
                    items = listOf(
                        PreviewItem(
                            id = "partial-anime",
                            kind = "series",
                            contentKind = "anime",
                            title = "Anime disponível",
                            subtitle = ""
                        )
                    ),
                    id = "partial-anime"
                )
            ),
            homeLoadState = ComposeHomeLoadState(
                status = "partial",
                failedKinds = listOf("movie"),
                message = "O catálogo de Filmes falhou. Os demais continuam disponíveis."
            )
        )
        composeRule.activity.showSnapshot(partialHomeSnapshot)
        composeRule.waitForIdle()
        waitForTvNodeFocus("compose-tv-featured-hero")

        composeRule.onNodeWithTag("compose-tv-home-load-status").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-catalog-row-partial-movies")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-catalog-title-partial-movie", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-home-retry-movie").assertExists()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()

        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-catalog-row-partial-series")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-catalog-title-partial-series", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("compose-category-series")
            .assertIsSelected()
            .assertTextEquals("✓ Séries")
        composeRule.onNodeWithTag("compose-category-movie").assertIsNotSelected()
        captureUiEvidence("google-tv-home-partial-series-test-host.png")

        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-anime").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-catalog-row-partial-anime")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-catalog-title-partial-anime", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("compose-category-anime")
            .assertIsSelected()
            .assertTextEquals("✓ Animes")
        composeRule.onNodeWithTag("compose-category-series")
            .assertIsNotSelected()
            .assertTextEquals("Séries")
        composeRule.onNodeWithTag("compose-tv-catalog-title-partial-anime", useUnmergedTree = true)
            .assertTextEquals("Anime disponível")
        captureUiEvidence("google-tv-home-partial-anime-test-host.png")

        device.pressDPadLeft()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        device.pressDPadLeft()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-catalog-title-partial-movie", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-home-retry-movie").assertExists()

        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-home-retry-movie").assertIsFocused()
        composeRule.activity.lastHomeRetryKind = null
        device.pressDPadCenter()
        composeRule.waitForIdle()
        assertEquals("movie", composeRule.activity.lastHomeRetryKind)

        composeRule.activity.showSnapshot(
            partialHomeSnapshot.copy(
                homeLoadState = ComposeHomeLoadState(
                    status = "partial",
                    pendingKinds = listOf("movie"),
                    retryingKinds = listOf("movie"),
                    message = "Tentando novamente…"
                )
            )
        )
        composeRule.waitForIdle()
        waitForTvNodeFocus("compose-tv-home-retry-movie")
    }

    @Test
    fun googleTvLibraryShowsExplicitEmptyStateAndRestoresBackFocus() {
        assumeGoogleTvDevice()
        composeRule.activity.isGoogleTv = true
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "library",
                title = "Biblioteca",
                catalogs = emptyList()
            )
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-tv-library-root").assertIsDisplayed()
        composeRule.onNodeWithText("Sua biblioteca está vazia.").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-library-empty").assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-library-back").assertIsFocused()
    }

    @Test
    fun googleTvLibraryVerticalSpacingUsesMeasuredContentConstraints() {
        assumeGoogleTvDevice()
        composeRule.activity.isGoogleTv = true
        val item = PreviewItem(
            id = "library-measured-item",
            kind = "movie",
            contentKind = "",
            title = "Filme salvo",
            subtitle = "2026 · movie"
        )
        val secondItem = item.copy(id = "library-measured-item-2", title = "Segundo filme")
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "library",
                title = "Biblioteca",
                catalogs = listOf(
                    PreviewCatalog("Salvos", listOf(item, secondItem), "library-measured")
                )
            )
        )
        composeRule.waitForIdle()

        val content = composeRule.onNodeWithTag("compose-tv-library-content")
            .fetchSemanticsNode().boundsInRoot
        val heading = composeRule.onNodeWithTag("compose-tv-library-heading-row")
            .fetchSemanticsNode().boundsInRoot
        val list = composeRule.onNodeWithTag("compose-tv-library-items-viewport")
            .fetchSemanticsNode().boundsInRoot
        val listConstraints = composeRule.onNodeWithTag(
            "compose-tv-library-list-constraint-space"
        ).fetchSemanticsNode().boundsInRoot
        val itemConstraints = composeRule.onNodeWithTag(
            "compose-tv-library-item-constraints-0",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val firstItemBounds = composeRule.onNodeWithTag("compose-tv-library-item-0")
            .fetchSemanticsNode().boundsInRoot
        val secondItemBounds = composeRule.onNodeWithTag("compose-tv-library-item-1")
            .fetchSemanticsNode().boundsInRoot
        val itemRow = composeRule.onNodeWithTag(
            "compose-tv-library-item-row-0",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot

        val contentHeightDp = content.height / composeRule.density.density
        val expectedSpacingDp = (contentHeightDp * 0.037f).roundToInt()
        val expectedSpacingPx = expectedSpacingDp * composeRule.density.density
        assertTrue(
            "Library list must use the remaining measured content viewport: " +
                "content=$content list=$list",
            kotlin.math.abs(list.top - heading.bottom - expectedSpacingPx) <= 2f
        )
        assertTrue(
            "Library list must fill its weighted finite constraint space: " +
                "constraints=$listConstraints list=$list",
            kotlin.math.abs(listConstraints.height - list.height) <= 1f
        )
        val listHeightDp = list.height / composeRule.density.density
        val expectedItemSpacingDp = (listHeightDp * 0.0185f).roundToInt()
        val expectedItemSpacingPx = expectedItemSpacingDp * composeRule.density.density
        assertTrue(
            "Library item interval must use the measured list viewport: " +
                "first=$firstItemBounds second=$secondItemBounds " +
                "expectedGap=$expectedItemSpacingPx",
            kotlin.math.abs(
                secondItemBounds.top - firstItemBounds.bottom - expectedItemSpacingPx
            ) <= 2f
        )
        assertTrue(
            "Library item row must fill its own measured inner constraints: " +
                "constraints=$itemConstraints itemRow=$itemRow",
            kotlin.math.abs(itemConstraints.width - itemRow.width) <= 1f
        )
    }

    @Test
    fun googleTvHomeCategorySelectionSurvivesActivityRecreation() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()

        // Exercise the same remote-control path used on a real Google TV device.
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-anime").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-anime")
            .assertTextContains("✓ Animes")
        composeRule.onNodeWithTag("compose-tv-featured-hero")
            .assertTextContains("Anime de teste")

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-category-anime")
            .assertTextContains("✓ Animes")
        composeRule.onNodeWithTag("compose-tv-featured-hero")
            .assertTextContains("Anime de teste")
    }

    @Test
    fun googleTvHomeCategorySurvivesUnexpectedActivityRelaunch() {
        assumeGoogleTvDevice()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-home-state-relaunch"
        val webViewReference = arrayOfNulls<android.webkit.WebView>(1)
        instrumentation.runOnMainSync {
            webViewReference[0] = android.webkit.WebView(context)
            ComposeSessionBridge.registerWebView(requireNotNull(webViewReference[0]))
        }
        val webView = requireNotNull(webViewReference[0])
        val payload = """
            {"rows":[{"title":"Catálogo de teste","metas":[
              {"id":"tt-movie","name":"Filme de teste","type":"movie"},
              {"id":"tt-series","name":"Série de teste","type":"series"},
              {"id":"anime-frieren","name":"Frieren","type":"series","catalogKind":"anime"}
            ]}]}
        """.trimIndent()
        assertEquals(
            "The relaunch fixture must preserve its Anime catalog classification",
            listOf("anime-frieren"),
            filterPreviewCatalogs(parsePreviewCatalogs(payload), "anime")
                .flatMap { it.items }
                .map { it.id }
        )
        val homeStatePreferences = context.getSharedPreferences(
            ComposeSessionBridge.HOME_UI_STATE_PREFERENCES,
            android.content.Context.MODE_PRIVATE
        )
        assertTrue(
            "Home UI preferences must be cleared to isolate the relaunch test",
            homeStatePreferences.edit().clear().commit()
        )
        assertTrue(ComposeSessionBridge.beginSession(sessionId, payload))
        val focusedCatalogKey = "catalog-item-0-Catálogo de teste-anime-frieren-0"
        ComposeSessionBridge.updateHomeUiState(
            sessionId,
            ComposeHomeUiState(
                selectedCategory = "anime",
                lastFocusedCategoryIndex = 2,
                lastFocusedHomeTarget = "catalog",
                focusedCatalogItemKey = focusedCatalogKey
            )
        )
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
        var firstScenario: ActivityScenario<CineHubComposeShellActivity>? = null
        var recoveredScenario: ActivityScenario<CineHubComposeShellActivity>? = null
        try {
            val initialScenario = ActivityScenario.launch<CineHubComposeShellActivity>(intent)
            firstScenario = initialScenario
            val device = UiDevice.getInstance(instrumentation)
            assertTrue(
                "The selected anime item must be visible before the unexpected Activity loss",
                device.wait(Until.hasObject(By.text("Frieren")), 5_000)
            )
            initialScenario.onActivity { activity ->
                val homeUiState = ComposeSessionBridge.homeUiState(sessionId)
                assertEquals("anime", homeUiState.selectedCategory)
                assertEquals(focusedCatalogKey, homeUiState.focusedCatalogItemKey)
                ComposeSessionBridge.detach(activity, sessionId)
            }
            initialScenario.close()
            firstScenario = null

            val newScenario = ActivityScenario.launch<CineHubComposeShellActivity>(intent)
            recoveredScenario = newScenario
            val restoredHero = device.wait(Until.hasObject(By.text("Frieren")), 5_000)
            assertTrue("The relaunch must restore the matching Billboard title", restoredHero)
            newScenario.onActivity { activity ->
                val restoredHomeUiState = ComposeSessionBridge.homeUiState(sessionId)
                assertEquals(
                    "The relaunch must restore the selected category",
                    "anime",
                    restoredHomeUiState.selectedCategory
                )
                assertEquals(
                    "The previously focused catalog item key must survive relaunch",
                    focusedCatalogKey,
                    restoredHomeUiState.focusedCatalogItemKey
                )
                assertFalse(
                    "Recovered Compose Activity must remain alive",
                    activity.isFinishing
                )
                assertEquals(
                    "anime",
                    ComposeSessionBridge.homeUiState(sessionId).selectedCategory
                )
            }
        } finally {
            recoveredScenario?.close()
            firstScenario?.close()
            instrumentation.runOnMainSync {
                ComposeSessionBridge.clearWebView(webView)
                webView.destroy()
                homeStatePreferences.edit().clear().commit()
            }
        }
    }

    @Test
    fun runtimeWebViewLifecycleFindsNestedViewsAndDetachesBeforeDestroy() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val root = arrayOfNulls<FrameLayout>(1)
        val nested = arrayOfNulls<FrameLayout>(1)
        val webView = arrayOfNulls<WebView>(1)
        instrumentation.runOnMainSync {
            root[0] = FrameLayout(context)
            nested[0] = FrameLayout(context)
            webView[0] = WebView(context)
            nested[0]?.addView(webView[0])
            root[0]?.addView(nested[0])
        }

        val rootView = requireNotNull(root[0])
        val runtimeWebView = requireNotNull(webView[0])
        assertEquals(
            "The lifecycle helper must discover WebViews inside nested native containers",
            listOf(runtimeWebView),
            ComposeRuntimeWebViewLifecycle.findWebViews(rootView)
        )

        val destroyed = arrayOfNulls<Boolean>(1)
        instrumentation.runOnMainSync {
            ComposeRuntimeWebViewLifecycle.retireAndDestroy(runtimeWebView) {
                destroyed[0] = it
            }
            assertEquals(
                "The lifecycle helper must synchronously destroy the detached WebView",
                true,
                destroyed[0]
            )
        }
        assertNull("Destroyed WebView must be detached from its parent", runtimeWebView.parent)
        assertTrue(
            "Destroyed WebView must no longer be discoverable in the old Activity tree",
            ComposeRuntimeWebViewLifecycle.findWebViews(rootView).isEmpty()
        )
    }

    @Test
    fun runtimeWebViewJavaScriptRetirementHookCanInvalidateOldRuntime() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val pageReady = java.util.concurrent.CountDownLatch(1)
        val retirementCompleted = java.util.concurrent.CountDownLatch(1)
        val retirementResult = arrayOfNulls<Boolean>(1)
        val webView = arrayOfNulls<WebView>(1)

        instrumentation.runOnMainSync {
            webView[0] = WebView(context).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        pageReady.countDown()
                    }
                }
                loadDataWithBaseURL(
                    "https://cinehub.test/",
                    """
                        <html>
                          <script>
                            window.__CINEHUB_RETIRE_RUNTIME__ = () => {
                              window.__retired = true;
                              return true;
                            };
                          </script>
                        </html>
                    """.trimIndent(),
                    "text/html",
                    "UTF-8",
                    null
                )
            }
        }
        val runtimeWebView = requireNotNull(webView[0])
        try {
            assertTrue(
                "The test WebView must finish loading before retirement",
                pageReady.await(5, java.util.concurrent.TimeUnit.SECONDS)
            )
            instrumentation.runOnMainSync {
                ComposeRuntimeWebViewLifecycle.retire(runtimeWebView) { retired ->
                    retirementResult[0] = retired
                    retirementCompleted.countDown()
                }
            }
            assertTrue(
                "The WebView page-side retirement callback must complete",
                retirementCompleted.await(2, java.util.concurrent.TimeUnit.SECONDS)
            )
            assertEquals(
                "The stale JavaScript runtime must acknowledge retirement",
                true,
                retirementResult[0]
            )
            assertNull(
                "The retired runtime WebView must be detached from its parent",
                runtimeWebView.parent
            )
        } finally {
            instrumentation.runOnMainSync {
                ComposeRuntimeWebViewLifecycle.destroy(runtimeWebView)
            }
        }
    }

    @Test
    fun unregisteringRuntimeWebViewPreservesSessionAndAllowsReplacementRebind() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-runtime-rebind-123456"
        val webViews = arrayOfNulls<WebView>(2)
        instrumentation.runOnMainSync {
            webViews[0] = WebView(context)
            webViews[1] = WebView(context)
            ComposeSessionBridge.registerWebView(requireNotNull(webViews[0]))
        }
        val firstWebView = requireNotNull(webViews[0])
        val replacementWebView = requireNotNull(webViews[1])
        val initialPayload = """{"rows":[]}"""
        val latestPayload = """{"rows":[],"title":"snapshot após rebind"}"""

        assertTrue(ComposeSessionBridge.beginSession(sessionId, initialPayload))
        assertTrue(
            "The latest snapshot must be accepted before the old WebView is retired",
            ComposeSessionBridge.updateSnapshot(sessionId, 2, "home", latestPayload)
        )

        ComposeSessionBridge.unregisterWebView(firstWebView)
        val recovery = requireNotNull(ComposeSessionBridge.recoveryState())
        assertEquals(sessionId, recovery.sessionId)
        assertEquals(2L, recovery.revision)
        assertEquals(latestPayload, recovery.payload)

        instrumentation.runOnMainSync {
            ComposeSessionBridge.registerWebView(replacementWebView)
        }
        val rebound = requireNotNull(ComposeSessionBridge.recoveryState())
        assertEquals(
            "Registering the replacement WebView must not create a new session",
            sessionId,
            rebound.sessionId
        )
        assertEquals(2L, rebound.revision)
        assertEquals(latestPayload, rebound.payload)

        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
        try {
            ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    assertFalse(
                        "Replacement Compose Activity must remain alive",
                        activity.isFinishing
                    )
                    assertEquals(View.INVISIBLE, replacementWebView.visibility)
                    assertTrue(ComposeSessionBridge.foregroundActivity() === activity)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                ComposeSessionBridge.clearWebView(firstWebView)
                ComposeSessionBridge.clearWebView(replacementWebView)
                firstWebView.destroy()
                replacementWebView.destroy()
            }
        }
    }

    @Test
    fun runtimeWebViewRemainsInvisibleDuringComposeActivityReattachmentGap() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-session-reattach-gap"
        val webViews = arrayOfNulls<android.webkit.WebView>(2)
        instrumentation.runOnMainSync {
            webViews[0] = android.webkit.WebView(context)
            webViews[1] = android.webkit.WebView(context)
            ComposeSessionBridge.registerWebView(requireNotNull(webViews[0]))
        }
        val firstWebView = requireNotNull(webViews[0])
        val replacementWebView = requireNotNull(webViews[1])
        assertTrue(
            "Native session must reserve its initial snapshot",
            ComposeSessionBridge.beginSession(sessionId, """{"rows":[]}""")
        )

        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
        val scenario = ActivityScenario.launch<CineHubComposeShellActivity>(intent)
        try {
            scenario.onActivity { activity ->
                assertEquals(View.INVISIBLE, firstWebView.visibility)
                // Simulate the detach interval before the replacement Activity attaches.
                ComposeSessionBridge.detach(activity, sessionId)
            }

            instrumentation.runOnMainSync {
                ComposeSessionBridge.registerWebView(replacementWebView)
                assertEquals(
                    "A replacement runtime WebView must stay hidden before Activity reattachment",
                    View.INVISIBLE,
                    replacementWebView.visibility
                )
            }

            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse("Reattached Compose Activity must remain alive", activity.isFinishing)
                assertEquals(View.INVISIBLE, replacementWebView.visibility)
                assertTrue(ComposeSessionBridge.foregroundActivity() === activity)
            }
        } finally {
            scenario.close()
            instrumentation.runOnMainSync {
                ComposeSessionBridge.clearWebView(firstWebView)
                ComposeSessionBridge.clearWebView(replacementWebView)
                firstWebView.destroy()
                replacementWebView.destroy()
            }
        }
    }

    @Test
    fun runtimeWebViewRegisteredOffMainThreadIsHiddenOnMainThread() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-session-worker-hide"
        val webViews = arrayOfNulls<android.webkit.WebView>(2)
        instrumentation.runOnMainSync {
            webViews[0] = android.webkit.WebView(context)
            webViews[1] = android.webkit.WebView(context)
            ComposeSessionBridge.registerWebView(requireNotNull(webViews[0]))
        }
        val firstWebView = requireNotNull(webViews[0])
        val replacementWebView = requireNotNull(webViews[1])
        assertTrue(
            "Native session must reserve its initial snapshot",
            ComposeSessionBridge.beginSession(sessionId, """{"rows":[]}""")
        )

        val scenario = ActivityScenario.launch<CineHubComposeShellActivity>(
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
        )
        try {
            scenario.onActivity { activity ->
                assertEquals(View.INVISIBLE, firstWebView.visibility)
                ComposeSessionBridge.detach(activity, sessionId)
            }

            val registrationFailure = arrayOfNulls<Throwable>(1)
            val registrationThread = Thread({
                try {
                    ComposeSessionBridge.registerWebView(replacementWebView)
                } catch (error: Throwable) {
                    registrationFailure[0] = error
                }
            }, "cinehub-webview-register-test")
            registrationThread.start()
            registrationThread.join(5_000)
            assertFalse(
                "Background WebView registration must finish without blocking",
                registrationThread.isAlive
            )
            registrationFailure[0]?.let {
                throw AssertionError("Background WebView registration failed", it)
            }

            // The bridge must marshal View mutation to the main looper.
            instrumentation.waitForIdleSync()
            assertEquals(View.INVISIBLE, replacementWebView.visibility)

            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse("Reattached Compose Activity must remain alive", activity.isFinishing)
                assertEquals(View.INVISIBLE, replacementWebView.visibility)
                assertTrue(ComposeSessionBridge.foregroundActivity() === activity)
            }
        } finally {
            scenario.close()
            instrumentation.runOnMainSync {
                ComposeSessionBridge.clearWebView(firstWebView)
                ComposeSessionBridge.clearWebView(replacementWebView)
                firstWebView.destroy()
                replacementWebView.destroy()
            }
        }
    }

    @Test
    fun latestSnapshotSurvivesRuntimeWebViewReplacementAndActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-session-latest-snapshot"
        val webViews = arrayOfNulls<android.webkit.WebView>(2)
        instrumentation.runOnMainSync {
            webViews[0] = android.webkit.WebView(context)
            webViews[1] = android.webkit.WebView(context)
            ComposeSessionBridge.registerWebView(requireNotNull(webViews[0]))
        }
        val firstWebView = requireNotNull(webViews[0])
        val replacementWebView = requireNotNull(webViews[1])
        val initialPayload = """{"rows":[]}"""
        val detachedPayload = """{"rows":[],"title":"snapshot detached"}"""
        val latestPayload = """{"rows":[],"title":"snapshot latest"}"""

        assertTrue(
            "Native session must reserve its initial snapshot",
            ComposeSessionBridge.beginSession(sessionId, initialPayload)
        )
        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
        val scenario = ActivityScenario.launch<CineHubComposeShellActivity>(intent)
        try {
            scenario.onActivity { activity ->
                assertTrue(
                    "Snapshot updates must be accepted before Activity detachment",
                    ComposeSessionBridge.updateSnapshot(
                        sessionId,
                        2,
                        "home",
                        detachedPayload
                    )
                )
                ComposeSessionBridge.detach(activity, sessionId)
            }

            instrumentation.runOnMainSync {
                ComposeSessionBridge.registerWebView(replacementWebView)
                assertEquals(View.INVISIBLE, replacementWebView.visibility)
            }
            assertTrue(
                "Snapshot updates must remain available while Compose is detached",
                ComposeSessionBridge.updateSnapshot(
                    sessionId,
                    3,
                    "home",
                    latestPayload
                )
            )
            assertTrue(
                "A stale snapshot must be ignored without failing the bridge",
                ComposeSessionBridge.updateSnapshot(
                    sessionId,
                    2,
                    "home",
                    detachedPayload
                )
            )

            val pending = requireNotNull(ComposeSessionBridge.recoveryState())
            assertTrue(
                "Unexpected detach must request native Activity recovery",
                pending.activityRestartRequired
            )
            val attemptedIntent = arrayOfNulls<Intent>(1)
            val failedLaunch = ComposeRecoveryActivityLauncher.launch(
                context,
                pending,
                "trace-recovery-123"
            ) {
                attemptedIntent[0] = it
                throw IllegalStateException("controlled startActivity failure")
            }
            assertEquals(
                "A failed Activity launch must be reported to the caller",
                ComposeRecoveryLaunchResult.FAILED,
                failedLaunch
            )

            val retryLaunch = ComposeRecoveryActivityLauncher.launch(
                context,
                pending,
                "trace-recovery-123"
            ) {
                attemptedIntent[0] = it
            }
            assertEquals(ComposeRecoveryLaunchResult.STARTED, retryLaunch)
            val recoveryIntent = requireNotNull(attemptedIntent[0])
            assertEquals(
                CineHubComposeShellActivity::class.java.name,
                recoveryIntent.component?.className
            )
            assertEquals(
                sessionId,
                recoveryIntent.getStringExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID)
            )
            assertEquals(
                "trace-recovery-123",
                recoveryIntent.getStringExtra(
                    CineHubComposeShellActivity.EXTRA_DIAGNOSTIC_TRACE_ID
                )
            )
            val duplicateLaunch = ComposeRecoveryActivityLauncher.launch(
                context,
                pending,
                "trace-recovery-456"
            ) {
                throw AssertionError("A duplicate recovery must not call startActivity")
            }
            assertEquals(ComposeRecoveryLaunchResult.ALREADY_PENDING, duplicateLaunch)
            assertEquals(3L, pending.revision)
            assertEquals("home", pending.screen)
            assertEquals(latestPayload, pending.payload)

            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse("Reattached Compose Activity must remain alive", activity.isFinishing)
                assertEquals(View.INVISIBLE, replacementWebView.visibility)
                assertTrue(ComposeSessionBridge.foregroundActivity() === activity)
                val recovered = requireNotNull(ComposeSessionBridge.recoveryState())
                assertFalse(
                    "Attaching the recreated Activity must clear recovery-required state",
                    recovered.activityRestartRequired
                )
                assertEquals(
                    "An attached Activity must not request another relaunch",
                    ComposeRecoveryLaunchResult.NOT_REQUIRED,
                    ComposeRecoveryActivityLauncher.launch(
                        context,
                        recovered,
                        "trace-after-attach"
                    ) {
                        throw AssertionError("A healthy Activity must not be relaunched")
                    }
                )
                assertEquals(3L, recovered.revision)
                assertEquals(latestPayload, recovered.payload)
                assertTrue(
                    "The recovered session must continue delivering events " +
                        "to the replacement runtime",
                    ComposeSessionBridge.emit(
                        sessionId,
                        "navigate",
                        mapOf("route" to "search")
                    )
                )
            }
        } finally {
            scenario.close()
            instrumentation.runOnMainSync {
                ComposeSessionBridge.clearWebView(firstWebView)
                ComposeSessionBridge.clearWebView(replacementWebView)
                firstWebView.destroy()
                replacementWebView.destroy()
            }
        }
    }

    @Test
    fun replacementRuntimeRecoversComposeWhenPreviousActivityIsFinishing() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-session-finishing-runtime"
        val webViews = arrayOfNulls<WebView>(2)
        instrumentation.runOnMainSync {
            webViews[0] = WebView(context)
            ComposeSessionBridge.registerWebView(requireNotNull(webViews[0]))
        }
        assertTrue(
            "Native session must reserve its initial snapshot",
            ComposeSessionBridge.beginSession(sessionId, """{"rows":[]}""")
        )

        val initialIntent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
        val originalScenario = ActivityScenario.launch<CineHubComposeShellActivity>(initialIntent)
        val recoveryState = arrayOfNulls<ComposeSessionBridge.RecoveryState>(1)
        val recoveryIntent = arrayOfNulls<Intent>(1)
        var recoveredScenario: ActivityScenario<CineHubComposeShellActivity>? = null
        var originalScenarioClosed = false

        try {
            originalScenario.onActivity { activity ->
                activity.finish()
                val oldWebView = requireNotNull(webViews[0])
                ComposeSessionBridge.unregisterWebView(oldWebView)
                webViews[1] = WebView(context)
                ComposeSessionBridge.registerWebView(requireNotNull(webViews[1]))
                recoveryState[0] = ComposeSessionBridge.recoveryState()
            }

            val pending = requireNotNull(recoveryState[0])
            assertTrue(
                "Replacing the Tauri runtime while Compose is finishing must request reattachment",
                pending.activityRestartRequired
            )
            assertEquals(
                ComposeRecoveryLaunchResult.STARTED,
                ComposeRecoveryActivityLauncher.launch(
                    context,
                    pending,
                    "trace-finishing-recovery"
                ) { recoveryIntent[0] = it }
            )

            originalScenario.close()
            originalScenarioClosed = true
            recoveredScenario = ActivityScenario.launch<CineHubComposeShellActivity>(
                requireNotNull(recoveryIntent[0])
            )
            recoveredScenario.onActivity { activity ->
                assertTrue(
                    "The recovered Compose Activity must own the foreground session",
                    ComposeSessionBridge.foregroundActivity() === activity
                )
                assertTrue(
                    "The recovered Activity must keep the replacement runtime hidden",
                    webViews[1]?.visibility == View.INVISIBLE
                )
            }
        } finally {
            if (!originalScenarioClosed) originalScenario.close()
            recoveredScenario?.close()
            instrumentation.runOnMainSync {
                webViews.forEach { webView ->
                    webView?.let {
                        ComposeSessionBridge.clearWebView(it)
                        it.destroy()
                    }
                }
            }
        }
    }

    @Test
    fun productionComposeSessionSurvivesActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-session-integration-01"
        val webView = arrayOfNulls<android.webkit.WebView>(1)
        instrumentation.runOnMainSync {
            webView[0] = android.webkit.WebView(context)
            ComposeSessionBridge.registerWebView(webView[0]!!)
        }

        try {
            val payload = """{"rows":[]}"""
            assertTrue(
                "Native session must reserve and retain its initial snapshot",
                ComposeSessionBridge.beginSession(sessionId, payload)
            )
            val intent = Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
            val recovery = requireNotNull(ComposeSessionBridge.recoveryState())
            assertEquals("home", recovery.screen)
            assertEquals(ComposeSessionBridge.INITIAL_SNAPSHOT_REVISION, recovery.revision)
            assertEquals(payload, recovery.payload)

            assertEquals(
                "A new Tauri runtime starts visible until the native shell attaches",
                View.VISIBLE,
                webView[0]?.visibility
            )
            ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    assertFalse("Production Compose Activity must stay alive", activity.isFinishing)
                    assertTrue(
                        "Production Activity must attach to the native session",
                        ComposeSessionBridge.foregroundActivity() === activity
                    )
                    assertEquals(
                        "Compose must conceal the WebView without destroying its runtime",
                        View.INVISIBLE,
                        webView[0]?.visibility
                    )
                    assertTrue(
                        "The hidden runtime must keep accepting native-to-web events",
                        ComposeSessionBridge.emit(sessionId, "navigate", mapOf("route" to "search"))
                    )
                }

                scenario.recreate()

                scenario.onActivity { activity ->
                    assertFalse("Recreated Compose Activity must stay alive", activity.isFinishing)
                    assertTrue(
                        "Recreated Activity must reclaim the existing native session",
                        ComposeSessionBridge.foregroundActivity() === activity
                    )
                    assertEquals(
                        "Activity recreation must not reveal the underlying WebView",
                        View.INVISIBLE,
                        webView[0]?.visibility
                    )
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                webView[0]?.let {
                    ComposeSessionBridge.clearWebView(it)
                    it.destroy()
                }
            }
        }
    }

    @Test
    fun mobileComposeShellRendersEverySupportedSessionRouteNatively() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false

        val routes = listOf(
            "search" to """{"rows":[]}""",
            "library" to """
                {
                  "rows": [
                    {
                      "title": "Biblioteca",
                      "metas": [
                        {
                          "id": "tt-library",
                          "name": "Item da biblioteca",
                          "type": "movie"
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
            "addons" to """{"installed":[],"community":[]}""",
            "settings" to """{"title":"Configurações"}""",
            "streams" to """
                {
                  "heading": "Fontes",
                  "title": "Filme de teste",
                  "options": [
                    {
                      "name": "Fonte de teste",
                      "title": "1080p",
                      "addon": "Addon de teste",
                      "playable": true
                    }
                  ]
                }
            """.trimIndent(),
            "details" to """
                {
                  "id": "tt123",
                  "kind": "series",
                  "name": "Série de teste",
                  "description": "Sinopse",
                  "videos": []
                }
            """.trimIndent(),
            "home_customize" to """
                {
                  "customizationRows": [
                    {
                      "id": "catalog-0123456789abcdef",
                      "title": "Fileira de teste",
                      "order": 0
                    }
                  ]
                }
            """.trimIndent()
        )

        routes.forEach { (route, payload) ->
            val snapshot = requireNotNull(parseComposeSessionSnapshot(route, payload)) {
                "The $route route must accept its supported session payload"
            }
            composeRule.activity.showSnapshot(snapshot)
            composeRule.waitForIdle()

            when (route) {
                "search" -> composeRule.onNodeWithText("Pesquisar").assertExists()
                "library" -> {
                    composeRule.onNodeWithTag("compose-mobile-root").assertExists()
                    composeRule.onNodeWithTag("compose-catalog-item-tt-library").assertExists()
                }
                "addons" -> composeRule.onNodeWithTag("compose-addons-back").assertExists()
                "settings" -> composeRule.onNodeWithTag("compose-settings-back").assertExists()
                "streams" -> composeRule.onNodeWithTag("compose-stream-option-0").assertExists()
                "details" -> composeRule.onNodeWithText("Série de teste").assertExists()
                "home_customize" -> composeRule.onNodeWithText("Personalizar Home").assertExists()
            }
        }
    }

    @Test
    fun tvComposeShellRendersEverySupportedSessionRouteNatively() {
        assumeGoogleTvDevice()
        composeRule.activity.isGoogleTv = true

        val routes = listOf(
            "search" to """{"rows":[]}""",
            "library" to """
                {
                  "rows": [
                    {
                      "title": "Biblioteca",
                      "metas": [
                        {
                          "id": "tt-library-tv",
                          "name": "Item da biblioteca TV",
                          "type": "movie"
                        }
                      ]
                    }
                  ]
                }
            """.trimIndent(),
            "addons" to """{"installed":[],"community":[]}""",
            "settings" to """{"title":"Configurações"}""",
            "streams" to """
                {
                  "heading": "Fontes",
                  "title": "Filme de teste",
                  "options": [
                    {
                      "name": "Fonte TV",
                      "title": "1080p",
                      "addon": "Addon TV",
                      "playable": true
                    }
                  ]
                }
            """.trimIndent(),
            "details" to """
                {
                  "id": "tt-tv",
                  "kind": "series",
                  "name": "Série TV de teste",
                  "description": "Sinopse TV",
                  "videos": [
                    {
                      "id": "tt-tv:1:1",
                      "title": "Piloto",
                      "season": 1,
                      "episode": 1
                    }
                  ]
                }
            """.trimIndent(),
            "home_customize" to """
                {
                  "customizationRows": [
                    {
                      "id": "catalog-0123456789abcdef",
                      "title": "Fileira TV",
                      "order": 0
                    }
                  ]
                }
            """.trimIndent()
        )

        routes.forEach { (route, payload) ->
            val snapshot = requireNotNull(parseComposeSessionSnapshot(route, payload)) {
                "The TV $route route must accept its supported session payload"
            }
            composeRule.activity.showSnapshot(snapshot)
            composeRule.waitForIdle()

            when (route) {
                "search" -> composeRule.onNodeWithText(
                    "Pesquisar em todos os catálogos"
                ).assertExists()
                "library" -> {
                    composeRule.onNodeWithTag("compose-tv-library-root").assertExists()
                    composeRule.onNodeWithText("Biblioteca").assertExists()
                    composeRule.onNodeWithTag("compose-tv-library-back").assertIsFocused()
                    composeRule.onNodeWithTag("compose-tv-library-item-0").assertExists()
                    composeRule.onNodeWithText("Item da biblioteca TV").assertExists()
                }
                "addons" -> composeRule.onNodeWithText("Addons instalados (0)").assertExists()
                "settings" -> composeRule.onNodeWithText("Configurações").assertExists()
                "streams" -> composeRule.onNodeWithText("Fonte TV").assertExists()
                "details" -> composeRule.onNodeWithText("Série TV de teste").assertExists()
                "home_customize" -> composeRule.onNodeWithText("Personalizar Home").assertExists()
            }
        }
    }

    @Test
    fun mobileDetailsAndStreamsReturnValidatedPlaybackSelections() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false

        val detail = requireNotNull(
            parseComposeSessionSnapshot(
                "details",
                """{"id":"tt-flow-mobile","kind":"movie","name":"Filme de fluxo","videos":[]}"""
            )
        )
        composeRule.activity.showSnapshot(detail)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ver fontes disponíveis").performClick()
        assertEquals("sources", composeRule.activity.selectedDetailAction)
        assertEquals("tt-flow-mobile", composeRule.activity.selectedDetailId)
        assertEquals("movie", composeRule.activity.selectedDetailKind)

        val streams = requireNotNull(
            parseComposeSessionSnapshot(
                "streams",
"""
                    {
                      "heading": "Fontes",
                      "title": "Filme de fluxo",
                      "options": [
                        {
                          "name": "Fonte reproduzível",
                          "title": "1080p",
                          "addon": "Addon",
                          "playable": true
                        },
                        {
                          "name": "Player externo",
                          "addon": "Addon externo",
                          "external": true
                        }
                      ]
                    }
""".trimIndent()
            )
        )
        composeRule.activity.showSnapshot(streams)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-stream-option-0").performClick()
        assertEquals(0, composeRule.activity.selectedStreamIndex)
        assertEquals("play", composeRule.activity.selectedStreamAction)
    }

    @Test
    fun tvDetailsAndStreamsReturnValidatedPlaybackSelections() {
        assumeGoogleTvDevice()
        composeRule.activity.isGoogleTv = true

        val detail = requireNotNull(
            parseComposeSessionSnapshot(
                "details",
"""
                    {
                      "id": "tt-flow-tv",
                      "kind": "series",
                      "name": "Série de fluxo",
                      "videos": [
                        {
                          "id": "tt-flow-tv:1:1",
                          "title": "Piloto",
                          "season": 1,
                          "episode": 1
                        }
                      ]
                    }
""".trimIndent()
            )
        )
        composeRule.activity.showSnapshot(detail)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-0").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals("episode", composeRule.activity.selectedDetailAction)
            assertEquals("tt-flow-tv:1:1", composeRule.activity.selectedDetailId)
            assertEquals("series", composeRule.activity.selectedDetailKind)
        }

        val streams = requireNotNull(
            parseComposeSessionSnapshot(
                "streams",
"""
                    {
                      "heading": "Fontes",
                      "title": "Série de fluxo",
                      "options": [
                        {
                          "name": "Fonte TV reproduzível",
                          "title": "1080p",
                          "addon": "Addon TV",
                          "playable": true
                        }
                      ]
                    }
""".trimIndent()
            )
        )
        composeRule.activity.showSnapshot(streams)
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Voltar").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-stream-option-0").assertIsFocused()
        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Voltar").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-stream-option-0").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals(0, composeRule.activity.selectedStreamIndex)
            assertEquals("play", composeRule.activity.selectedStreamAction)
        }
    }

    @Test
    fun mobileHomeFiltersMoviesSeriesAndAnimeInTheProductionComposable() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-root").assertExists()
        captureUiEvidence("mobile-home-normal-test-host.png")
        composeRule.onNodeWithTag("compose-mobile-catalog")
            .performScrollToNode(hasTestTag("compose-catalog-item-tt123"))
        composeRule.onNodeWithTag("compose-catalog-item-tt123").assertExists()
        composeRule.onNodeWithTag("compose-catalog-item-tt789").assertDoesNotExist()

        composeRule.onNodeWithTag("compose-mobile-category-series").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-mobile-catalog")
            .performScrollToNode(hasTestTag("compose-catalog-item-tt789"))
        composeRule.onNodeWithTag("compose-catalog-item-tt789").assertExists()
        composeRule.onNodeWithTag("compose-catalog-item-tt123").assertDoesNotExist()
        composeRule.onNodeWithTag("compose-catalog-item-anime-1").assertDoesNotExist()

        composeRule.onNodeWithTag("compose-mobile-category-anime").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-mobile-catalog")
            .performScrollToNode(hasTestTag("compose-catalog-item-anime-1"))
        composeRule.onNodeWithTag("compose-catalog-item-anime-1").assertExists()
        composeRule.onNodeWithTag("compose-catalog-item-tt789").assertDoesNotExist()
    }

    @Test
    fun mobileFeaturedHeroUsesFirstRealCatalogItemAndOpensDetails() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-featured").assertExists()
        composeRule.onNodeWithTag(
            "compose-mobile-featured-title"
        ).assertTextEquals("Primeiro filme")
        composeRule.onNodeWithTag("compose-mobile-catalog")
            .performScrollToNode(hasTestTag("compose-mobile-featured-action"))
        composeRule.onNodeWithTag("compose-mobile-featured-action")
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals("tt123", composeRule.activity.selectedItemId)
        }
    }

    @Test
    fun mobileHeaderSearchActionOpensSearchRoute() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-search-action").performClick()
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals("search", composeRule.activity.lastNavigation)
        }
    }

    @Test
    fun mobileBottomNavigationOpensSearchRoute() {
        assumeMobileDevice()
        composeRule.activity.isGoogleTv = false
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-mobile-nav-home").assertIsSelected()
        composeRule.onNodeWithTag("compose-mobile-nav-search").assertIsNotSelected()
        composeRule.onNodeWithTag("compose-mobile-nav-search").performClick()
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals("search", composeRule.activity.lastNavigation)
        }
        composeRule.onNodeWithTag("compose-mobile-root").assertExists()
        composeRule.onNodeWithText("Pesquisar").assertExists()
        composeRule.onNodeWithTag("compose-mobile-nav-search").assertIsSelected()
        composeRule.onNodeWithTag("compose-mobile-nav-home").assertIsNotSelected()
    }

    @Test
    fun initialFocusDoesNotStealDpadNavigationAfterLeavingBack() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        device.pressDPadLeft()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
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
    fun googleTvHomeNavigationRailSupportsDpadFocusAndNativeRoutes() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val homeSnapshot = composeRule.activity.snapshot.copy(
            screen = "home",
            title = "Home",
            addonsPayload = """{"installed":[],"community":[]}""",
            settingsPayload = """{"updateChannel":"stable"}"""
        )
        val railRoutes = listOf("home", "search", "library", "addons", "settings")
        val destinations = listOf("search", "library", "addons", "settings", "home")

        composeRule.activity.showSnapshot(homeSnapshot)
        waitForTvNodeFocus("compose-tv-featured-hero")

        destinations.forEach { route ->
            if (composeRule.activity.snapshot.screen != "home") {
                // The test host records the native Back event; it does not run the JS
                // session reducer, so the fixture restores Home explicitly.
                composeRule.activity.showSnapshot(homeSnapshot)
                waitForTvNodeFocus("compose-tv-featured-hero")
            }
            composeRule.runOnIdle {
                composeRule.activity.lastNavigation = null
                composeRule.activity.lastBackEvent = null
                composeRule.activity.lastBackPayload = emptyMap()
            }

            composeRule.onNodeWithTag("compose-tv-navigation-rail").assertExists()
            device.pressDPadUp()
            composeRule.waitForIdle()
            waitForTvNodeFocus("compose-tv-root-back")

            device.pressDPadLeft()
            composeRule.waitForIdle()
            waitForTvNodeFocus("compose-tv-nav-home")

            val destinationIndex = railRoutes.indexOf(route)
            assertTrue("Unexpected rail destination: $route", destinationIndex >= 0)
            for (index in 0 until destinationIndex) {
                device.pressDPadDown()
                composeRule.waitForIdle()
                waitForTvNodeFocus("compose-tv-nav-${railRoutes[index + 1]}")
            }
            waitForTvNodeFocus("compose-tv-nav-$route")
            device.pressDPadCenter()
            composeRule.waitForIdle()

            composeRule.runOnIdle {
                assertEquals(route, composeRule.activity.lastNavigation)
            }
            when (route) {
                "search" -> {
                    composeRule.onNodeWithText("Pesquisar em todos os catálogos")
                        .assertIsDisplayed()
                    waitForTvNodeFocus("compose-tv-root-back")
                }
                "library" -> {
                    composeRule.onNodeWithTag("compose-tv-library-root").assertIsDisplayed()
                    waitForTvNodeFocus("compose-tv-library-back")
                }
                "addons" -> {
                    composeRule.onNodeWithText("Addons instalados (0)").assertIsDisplayed()
                    waitForTvNodeFocus("compose-tv-root-back")
                }
                "settings" -> {
                    composeRule.onNodeWithText("Configurações").assertIsDisplayed()
                    waitForTvNodeFocus("compose-settings-back")
                }
                "home" -> {
                    composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsDisplayed()
                }
            }

            if (route != "home") {
                device.pressBack()
                composeRule.waitForIdle()
                composeRule.runOnIdle {
                    assertEquals("navigate", composeRule.activity.lastBackEvent)
                    assertEquals(mapOf("route" to "back"), composeRule.activity.lastBackPayload)
                    assertFalse(
                        "Back on a nested native route must not finish the Compose host",
                        composeRule.activity.isFinishing
                    )
                }
            }
        }
    }

    @Test
    fun googleTvHomeTopBarOpensNativeSearchRouteWithDpad() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-brand").assertDoesNotExist()
        composeRule.onNodeWithTag("compose-tv-rail-brand").assertExists()
        composeRule.onNodeWithTag("compose-tv-top-search").assertExists()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()

        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-top-search").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals("search", composeRule.activity.lastNavigation)
        }
    }

    @Test
    fun featuredHeroUsesTheFirstRealCatalogItemAndOpensItsDetails() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
        val heroNode = composeRule.onNodeWithTag("compose-tv-featured-hero")
        heroNode.assertTextContains("Primeiro filme")
        val heroBounds = heroNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "O billboard da TV deve manter proporção horizontal, " +
                "sem assumir o formato circular padrão do TvButton",
            heroBounds.width > heroBounds.height * 2f
        )
        val copyBounds = composeRule.onNodeWithTag(
            "compose-tv-featured-copy",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val artBounds = composeRule.onNodeWithTag(
            "compose-tv-featured-art",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "O pôster fallback deve ficar à direita, sem invadir a coluna de texto",
            copyBounds.right <= artBounds.left + 1f
        )
        composeRule.onNodeWithTag("compose-tv-featured-artwork-fallback", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Ver detalhes").assertIsDisplayed()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressDPadCenter()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertEquals("tt123", composeRule.activity.selectedItemId)
        }
    }

    @Test
    fun googleTvBillboardRotationPausesInBackgroundAndResumesInForeground() {
        assumeGoogleTvDevice()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog(
                        "Destaques",
                        listOf(
                            PreviewItem("featured-1", "movie", "", "Destaque um", ""),
                            PreviewItem("featured-2", "movie", "", "Destaque dois", "")
                        )
                    )
                )
            )
        )
        composeRule.waitForIdle()
        waitForTvNodeFocus("compose-tv-featured-hero")
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertTextContains("Destaque um")
        composeRule.mainClock.autoAdvance = false

        composeRule.mainClock.advanceTimeBy(8_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertTextContains("Destaque dois")

        composeRule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        composeRule.mainClock.advanceTimeBy(16_000)

        composeRule.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(
                "The host Activity must be resumed before Billboard rotation restarts",
                composeRule.activity.isActivityResumed
            )
        }
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertTextContains("Destaque dois")
        // Allow one Compose frame for the resumed LaunchedEffect before its 8-second delay.
        composeRule.mainClock.advanceTimeBy(8_500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertTextContains("Destaque um")
    }

    @Test
    fun googleTvBillboardRotationKeepsDpadFocusOnHero() {
        assumeGoogleTvDevice()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog(
                        "Destaques",
                        listOf(
                            PreviewItem("featured-focus-1", "movie", "", "Filme em foco", ""),
                            PreviewItem("featured-focus-2", "movie", "", "Próximo destaque", "")
                        )
                    )
                )
            )
        )
        composeRule.waitForIdle()
        waitForTvNodeFocus("compose-tv-featured-hero")
        val hero = composeRule.onNodeWithTag("compose-tv-featured-hero")
        hero.assertTextContains("Filme em foco")
        composeRule.mainClock.autoAdvance = false

        composeRule.mainClock.advanceTimeBy(8_000)
        composeRule.waitForIdle()
        hero.assertIsFocused()
        hero.assertTextContains("Próximo destaque")

        composeRule.mainClock.advanceTimeBy(8_000)
        composeRule.waitForIdle()
        hero.assertIsFocused()
        hero.assertTextContains("Filme em foco")
        composeRule.runOnIdle {
            assertTrue(
                "A rotação do Billboard não pode disparar navegação",
                composeRule.activity.lastNavigation == null
            )
            assertTrue(
                "A rotação do Billboard não pode selecionar um título",
                composeRule.activity.selectedItemId == null
            )
        }
    }

    @Test
    fun featuredHeroFocusIsRestoredAfterReturningFromDetails() {
        assumeGoogleTvDevice()
        val homeSnapshot = composeRule.activity.snapshot
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()

        composeRule.activity.showSnapshot(ComposeSessionSnapshot(screen = "details"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()

        composeRule.activity.showSnapshot(homeSnapshot)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
    }

    @Test
    fun catalogCardsRemainNavigableAfterLazyComposition() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsFocused()

        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-second-catalog-item").assertIsFocused()

        device.pressDPadLeft()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsFocused()

        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()

        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    @Test
    fun focusedCatalogCardUsesClassicCardAndRevealsMetadataOnFocus() {
        assumeGoogleTvDevice()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog(
                        "Catálogo de foco",
                        listOf(
                            PreviewItem(
                                id = "tv-expand-1",
                                kind = "movie",
                                contentKind = "",
                                title = "Filme em foco",
                                subtitle = "2026 · movie",
                                genres = listOf(
                                    "Drama",
                                    "Aventura",
                                    "Mistério",
                                    "Ficção científica",
                                    "Suspense",
                                    "Fantasia",
                                    "Ação"
                                ),
                                rating = "8.7"
                            ),
                            PreviewItem(
                                id = "tv-expand-2",
                                kind = "movie",
                                contentKind = "",
                                title = "Segundo filme",
                                subtitle = "2025 · movie",
                                genres = listOf("Comédia"),
                                rating = "7.4"
                            )
                        )
                    )
                )
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()
        val expandedHeroBounds = composeRule.onNodeWithTag("compose-tv-featured-hero")
            .fetchSemanticsNode().boundsInRoot
        val expandedAvailableBounds = composeRule.onNodeWithTag(
            "compose-tv-featured-available-space"
        ).fetchSemanticsNode().boundsInRoot
        val featuredIndicators = composeRule.onNodeWithTag(
            "compose-tv-featured-indicators",
            useUnmergedTree = true
        )
        featuredIndicators.assertExists().assertIsDisplayed()
        val featuredIndicatorBounds = featuredIndicators.fetchSemanticsNode().boundsInRoot
        val billboardContentBottom = maxOf(
            expandedHeroBounds.bottom,
            featuredIndicatorBounds.bottom
        )
        assertTrue(
            "Billboard and indicators must remain inside their allocated viewport: " +
                "hero=$expandedHeroBounds indicators=$featuredIndicatorBounds " +
                "available=$expandedAvailableBounds",
            expandedHeroBounds.top >= expandedAvailableBounds.top - 1f &&
                billboardContentBottom <= expandedAvailableBounds.bottom + 1f
        )

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        device.pressDPadDown()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsFocused()
        composeRule.waitUntil(3_000) {
            runCatching {
                composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsDisplayed()
            }.isSuccess
        }
        val compactHeroBounds = composeRule.onNodeWithTag("compose-tv-featured-hero")
            .fetchSemanticsNode().boundsInRoot
        val compactAvailableBounds = composeRule.onNodeWithTag(
            "compose-tv-featured-available-space"
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Compact Billboard must fill the height allocated by its parent constraints: " +
                "hero=$compactHeroBounds available=$compactAvailableBounds",
            kotlin.math.abs(compactHeroBounds.height - compactAvailableBounds.height) <= 1f
        )
        assertTrue(
            "Billboard must compact when D-pad focus moves into the catalog: " +
                "expanded=$expandedHeroBounds compact=$compactHeroBounds",
            compactHeroBounds.height < expandedHeroBounds.height
        )
        // The preview Column is a semantic container, not a painted control.
        // Verify its real text descendants and geometry instead of treating the
        // container's aggregate bounds as visible pixels.
        composeRule.waitUntil(3_000) {
            runCatching {
                composeRule.onNodeWithTag(
                    "compose-tv-card-preview-genres-tv-expand-1",
                    useUnmergedTree = true
                ).assertExists()
                composeRule.onNodeWithTag(
                    "compose-tv-card-preview-rating-tv-expand-1",
                    useUnmergedTree = true
                ).assertExists()
            }.isSuccess
        }
        composeRule.onNodeWithTag(
            "compose-tv-card-preview-tv-expand-1",
            useUnmergedTree = true
        ).assertExists()

        val posterBounds = composeRule.onNodeWithTag(
            "compose-tv-card-artwork-tv-expand-1",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val genresNode = composeRule.onNodeWithTag(
            "compose-tv-card-preview-genres-tv-expand-1",
            useUnmergedTree = true
        )
        val ratingNode = composeRule.onNodeWithTag(
            "compose-tv-card-preview-rating-tv-expand-1",
            useUnmergedTree = true
        )
        genresNode.assertExists().assertIsDisplayed()
        ratingNode.assertExists().assertIsDisplayed()
        val focusedCardBounds = composeRule.onNodeWithTag("compose-tv-first-catalog-item")
            .fetchSemanticsNode().boundsInRoot
        val genresBounds = genresNode.fetchSemanticsNode().boundsInRoot
        val ratingBounds = ratingNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Focused card genres must remain inside the TV card content: " +
                "genres=$genresBounds card=$focusedCardBounds",
            genresBounds.top >= focusedCardBounds.top - 1f &&
                genresBounds.bottom <= focusedCardBounds.bottom + 1f &&
                genresBounds.left >= focusedCardBounds.left - 1f &&
                genresBounds.right <= focusedCardBounds.right + 1f
        )
        assertTrue(
            "Focused card rating must remain inside the TV card content: " +
                "rating=$ratingBounds card=$focusedCardBounds",
            ratingBounds.top >= focusedCardBounds.top - 1f &&
                ratingBounds.bottom <= focusedCardBounds.bottom + 1f &&
                ratingBounds.left >= focusedCardBounds.left - 1f &&
                ratingBounds.right <= focusedCardBounds.right + 1f
        )
        composeRule.onNodeWithTag(
            "compose-tv-card-artwork-fallback-tv-expand-1",
            useUnmergedTree = true
        ).assertIsDisplayed()
        assertEquals(
            "Poster artwork must use the documented vertical TV card ratio",
            TvCardDefaults.VerticalImageAspectRatio,
            posterBounds.width / posterBounds.height,
            0.02f
        )
        assertTrue(
            "Artwork must remain inside its card width: artwork=${posterBounds.width}",
            posterBounds.width <= focusedCardBounds.width + 1f
        )

        val catalogViewportBounds = composeRule.onNodeWithTag("compose-tv-catalog-viewport")
            .fetchSemanticsNode().boundsInRoot
        val focusedCatalogRowBounds = composeRule.onNodeWithTag(
            "compose-tv-catalog-row-0-Catálogo de foco",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val minimumRatingClearance = with(composeRule.density) { 8.dp.toPx() }
        assertTrue(
            "Focused TV row must leave room below the expanded rating: " +
                "rating=$ratingBounds row=$focusedCatalogRowBounds",
            focusedCatalogRowBounds.bottom - ratingBounds.bottom >= minimumRatingClearance
        )
        assertTrue(
            "Focused card scale must leave the expanded rating visible inside the vertical " +
                "catalog viewport: rating=$ratingBounds viewport=$catalogViewportBounds",
            catalogViewportBounds.bottom - ratingBounds.bottom >= minimumRatingClearance
        )
        val titleBounds = composeRule.onNodeWithTag(
            "compose-tv-catalog-title-tv-expand-1",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val subtitleBounds = composeRule.onNodeWithTag(
            "compose-tv-catalog-subtitle-tv-expand-1",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Card height must contain its title and subtitle without a fixed footer: " +
                "card=$focusedCardBounds title=$titleBounds subtitle=$subtitleBounds",
            focusedCardBounds.bottom >= titleBounds.bottom - 1f &&
                focusedCardBounds.bottom >= subtitleBounds.bottom - 1f
        )
        assertTrue(
            "Focused TV card is clipped above the catalog viewport: " +
                "card=$focusedCardBounds viewport=$catalogViewportBounds",
            focusedCardBounds.top >= catalogViewportBounds.top - 1f
        )
        assertTrue(
            "Focused TV card is clipped below the catalog viewport: " +
                "card=$focusedCardBounds viewport=$catalogViewportBounds",
            focusedCardBounds.bottom <= catalogViewportBounds.bottom + 1f
        )
        captureUiEvidence("google-tv-card-expanded-test-host.png")

        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-second-catalog-item").assertIsFocused()
        composeRule.onNodeWithTag("compose-tv-card-preview-tv-expand-1", useUnmergedTree = true)
            .assertDoesNotExist()
        composeRule.onNodeWithTag(
            "compose-tv-card-preview-genres-tv-expand-1",
            useUnmergedTree = true
        ).assertDoesNotExist()
        composeRule.onNodeWithTag(
            "compose-tv-card-preview-rating-tv-expand-1",
            useUnmergedTree = true
        ).assertDoesNotExist()
        composeRule.onNodeWithTag(
            "compose-tv-card-artwork-fallback-tv-expand-2",
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("compose-tv-card-preview-tv-expand-2", useUnmergedTree = true)
            .assertExists()
        composeRule.onNodeWithTag(
            "compose-tv-card-preview-genres-tv-expand-2",
            useUnmergedTree = true
        ).assertExists().assertIsDisplayed()
        composeRule.onNodeWithTag(
            "compose-tv-card-preview-rating-tv-expand-2",
            useUnmergedTree = true
        ).assertExists().assertIsDisplayed()
    }

    @Test
    fun dpadEntrySkipsEmptyCatalogsAndFocusesTheFirstAvailableItem() {
        assumeGoogleTvDevice()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog("Catálogo vazio", emptyList()),
                    PreviewCatalog(
                        "Catálogo preenchido",
                        listOf(PreviewItem("tt-empty-skip", "movie", "", "Filme", ""))
                    )
                )
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-featured-hero").assertIsFocused()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsFocused()
    }

    @Test
    fun detailEpisodeListUsesTheFirstEpisodeAsItsDpadEntryTarget() {
        assumeGoogleTvDevice()
        val payload =
            """
            {"id":"tt123","kind":"series","contentKind":"","name":"Série de teste",
            "description":"Sinopse",
            "videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1},
            {"id":"tt123:1:2","title":"Segundo episódio","season":1,"episode":2}]}
            """.trimIndent()
        val detailSnapshot = parseComposeSessionSnapshot("details", payload)
            ?: throw AssertionError("Valid detail snapshot must parse")
        composeRule.activity.showSnapshot(detailSnapshot)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-0").assertIsFocused()

        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-1").assertIsFocused()

        device.pressDPadUp()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-0").assertIsFocused()
    }

    @Test
    fun longAnimeEpisodeListRemainsAliveWhileDpadScrollsLazyItems() {
        assumeGoogleTvDevice()
        val videos = org.json.JSONArray().apply {
            (1..24).forEach { episode ->
                put(
                    org.json.JSONObject()
                        .put("id", "anime-test:1:$episode")
                        .put("title", "Episódio $episode")
                        .put("season", 1)
                        .put("episode", episode)
                )
            }
        }
        val payload = org.json.JSONObject()
            .put("id", "anime-test")
            .put("kind", "series")
            .put("contentKind", "anime")
            .put("name", "Anime de teste")
            .put("description", "Sinopse")
            .put("videos", videos)
            .toString()
        val detailSnapshot = parseComposeSessionSnapshot("details", payload)
            ?: throw AssertionError("Valid anime detail snapshot must parse")
        composeRule.activity.showSnapshot(detailSnapshot)
        composeRule.waitForIdle()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-0").assertIsFocused()

        repeat(23) { index ->
            device.pressDPadDown()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("compose-tv-detail-episode-${index + 1}")
                .assertIsFocused()
            composeRule.runOnIdle {
                assertFalse(
                    "D-pad navigation must not finish the host Activity",
                    composeRule.activity.isFinishing
                )
                assertFalse(
                    "D-pad navigation must not destroy the host Activity",
                    composeRule.activity.isDestroyed
                )
            }
        }

        repeat(23) { index ->
            device.pressDPadUp()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("compose-tv-detail-episode-${22 - index}")
                .assertIsFocused()
        }
        composeRule.onNodeWithTag("compose-tv-detail-episode-0").assertIsFocused()
    }

    @Test
    fun selectedCategoryAndFocusAreRestoredAfterReturningFromDetails() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        device.pressDPadCenter()
        composeRule.waitForIdle()

        val detailPayload =
            """
            {"id":"tt123","kind":"series","contentKind":"","name":"Série de teste",
            "description":"Sinopse",
            "videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1}]}
            """.trimIndent()
        val detailSnapshot = parseComposeSessionSnapshot("details", detailPayload)
            ?: throw AssertionError("Valid detail snapshot must parse")
        composeRule.activity.showSnapshot(detailSnapshot)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()

        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog(
                        "Catálogo de teste",
                        listOf(
                            PreviewItem("tt-series", "series", "", "Série de teste", ""),
                            PreviewItem("tt-anime", "series", "anime", "Anime de teste", "")
                        )
                    )
                )
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-series").assertIsFocused()
        composeRule.onNodeWithText("✓ Séries").assertExists()

        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsFocused()
    }

    @Test
    fun lastFocusedCatalogItemIsRestoredAfterOpeningAndLeavingDetails() {
        assumeGoogleTvDevice()
        composeRule.waitForIdle()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-category-movie").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-first-catalog-item").assertIsFocused()

        device.pressDPadRight()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-second-catalog-item").assertIsFocused()

        val detailPayload =
            """
            {"id":"tt123","kind":"series","contentKind":"","name":"Série de teste",
            "description":"Sinopse",
            "videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1}]}
            """.trimIndent()
        val detailSnapshot = parseComposeSessionSnapshot("details", detailPayload)
            ?: throw AssertionError("Valid detail snapshot must parse")
        composeRule.activity.showSnapshot(detailSnapshot)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-root-back").assertIsFocused()

        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home",
                catalogs = listOf(
                    PreviewCatalog(
                        "Catálogo de teste",
                        listOf(
                            PreviewItem("tt123", "movie", "", "Primeiro filme", ""),
                            PreviewItem("tt456", "movie", "", "Segundo filme", "")
                        )
                    )
                )
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-second-catalog-item").assertIsFocused()
    }

    @Test
    fun lastFocusedEpisodeIsRestoredAfterLeavingAndReenteringDetails() {
        assumeGoogleTvDevice()
        val payload =
            """
            {"id":"tt123","kind":"series","contentKind":"","name":"Série de teste",
            "description":"Sinopse",
            "videos":[{"id":"tt123:1:1","title":"Piloto","season":1,"episode":1},
            {"id":"tt123:1:2","title":"Segundo episódio","season":1,"episode":2},
            {"id":"tt123:1:3","title":"Terceiro episódio","season":1,"episode":3}]}
            """.trimIndent()
        val detailSnapshot = parseComposeSessionSnapshot("details", payload)
            ?: throw AssertionError("Valid detail snapshot must parse")
        composeRule.activity.showSnapshot(detailSnapshot)
        composeRule.waitForIdle()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-0").assertIsFocused()
        device.pressDPadDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-1").assertIsFocused()

        composeRule.activity.showSnapshot(ComposeSessionSnapshot(screen = "home"))
        composeRule.waitForIdle()
        composeRule.activity.showSnapshot(detailSnapshot)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compose-tv-detail-episode-1").assertIsFocused()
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
    fun validCatalogPayloadParsesBillboardArtworkAndMetadata() {
        val payload =
            """
            {"rows":[{"title":"Catálogo de teste","metas":[{
            "id":"tt123","name":"Filme de teste","releaseInfo":"2026","type":"movie",
            "poster":"https://img.example/poster.jpg",
            "background":"https://img.example/backdrop.jpg",
            "logo":"https://img.example/logo.png","genres":["Drama","Aventura"],
            "imdbRating":"8.7"}]}]}
            """.trimIndent()
        val item = parsePreviewCatalogs(payload).single().items.single()
        assertEquals("tt123", item.id)
        assertEquals("https://img.example/backdrop.jpg", item.backdrop)
        assertEquals("https://img.example/logo.png", item.logo)
        assertEquals(listOf("Drama", "Aventura"), item.genres)
        assertEquals("8.7", item.rating)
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

    @Test
    fun productionBackDispatcherSendsCurrentRouteToHiddenRuntimeWebView() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = "compose-back-integration-01"
        val webView = arrayOfNulls<android.webkit.WebView>(1)
        val pageReady = java.util.concurrent.CountDownLatch(1)
        instrumentation.runOnMainSync {
            webView[0] = android.webkit.WebView(context).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                        pageReady.countDown()
                    }
                }
                loadDataWithBaseURL(
                    "https://cinehub.test/",
                    """
<html>
  <script>
    window.__events = [];
    window.CineHubNative = { onEvent: function(event) { window.__events.push(event); } };
  </script>
</html>
                    """.trimIndent(),
                    "text/html",
                    "UTF-8",
                    null
                )
            }
            ComposeSessionBridge.registerWebView(webView[0]!!)
        }

        try {
            assertTrue(
                "The test runtime must finish loading before native events are dispatched",
                pageReady.await(5, java.util.concurrent.TimeUnit.SECONDS)
            )
            assertTrue(
                "The production session must reserve its initial snapshot",
                ComposeSessionBridge.beginSession(sessionId, """{"rows":[]}""")
            )
            val intent = Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
            ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
                scenario.onActivity { activity ->
                    assertEquals(
                        "The production Activity must hide the runtime WebView",
                        View.INVISIBLE,
                        webView[0]?.visibility
                    )
                    assertTrue(
                        "The active production route must accept a settings snapshot",
                        activity.updateComposeSnapshot(
                            "settings",
                            """{"title":"Configurações"}"""
                        )
                    )
                    activity.onBackPressedDispatcher.onBackPressed()
                    assertFalse(
                        "Back from a nested production route must not finish the Activity",
                        activity.isFinishing
                    )
                }

                scenario.recreate()
                scenario.onActivity { activity ->
                    assertFalse(
                        "Recreated Compose Activity must stay alive for native Back navigation",
                        activity.isFinishing
                    )
                    assertTrue(
                        "The new Compose Activity must reclaim the current session before Back",
                        ComposeSessionBridge.foregroundActivity() === activity
                    )
                    assertEquals(View.INVISIBLE, webView[0]?.visibility)
                    assertTrue(
                        "The recreated Compose Back handler must accept the nested route snapshot",
                        activity.updateComposeSnapshot(
                            "settings",
                            """{"title":"Configurações"}"""
                        )
                    )
                    activity.onBackPressedDispatcher.onBackPressed()
                    assertFalse(
                        "Back after Activity recreation must not finish the Compose shell",
                        activity.isFinishing
                    )
                }

                val eventJson = arrayOfNulls<String>(1)
                val eventReady = java.util.concurrent.CountDownLatch(1)
                instrumentation.runOnMainSync {
                    webView[0]?.evaluateJavascript(
                        "JSON.stringify(window.__events || [])"
                    ) { value ->
                        eventJson[0] = value
                        eventReady.countDown()
                    }
                }
                assertTrue(
                    "The hidden runtime must receive the production Back event",
                    eventReady.await(5, java.util.concurrent.TimeUnit.SECONDS)
                )
                assertTrue(
                    "Back must be translated into a session navigate event",
                    eventJson[0].orEmpty().contains("navigate")
                )
                assertTrue(
                    "Back must preserve the route=back contract",
                    eventJson[0].orEmpty().contains("back")
                )
            }
        } finally {
            instrumentation.runOnMainSync {
                webView[0]?.let {
                    ComposeSessionBridge.clearWebView(it)
                    it.destroy()
                }
            }
        }
    }

    @Test
    fun backHandlerDispatchesNestedNavigationThroughTheActiveComposeSession() {
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(screen = "settings", title = "Configurações")
        )
        composeRule.waitForIdle()

        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals("navigate", composeRule.activity.lastBackEvent)
            assertEquals(mapOf("route" to "back"), composeRule.activity.lastBackPayload)
            assertFalse(
                "Nested Back must not finish the Compose host",
                composeRule.activity.isFinishing
            )
        }
    }

    @Test
    fun backHandlerReadsTheCurrentScreenInsteadOfTheScreenAtInstallationTime() {
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(screen = "details", title = "Detalhes")
        )
        composeRule.waitForIdle()
        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            assertEquals("navigate", composeRule.activity.lastBackEvent)
            assertEquals("back", composeRule.activity.lastBackPayload["route"])
        }
    }

    @Test
    fun homeCustomizationSnapshotDropsDuplicateIdsAndKeepsFirstValidRow() {
        val payload = """
            {
              "customizationRows": [
                {
                  "id": "catalog-0123456789abcdef",
                  "title": "Primeira fileira",
                  "order": 1
                },
                {
                  "id": "catalog-0123456789abcdef",
                  "title": "Duplicada",
                  "order": 0
                },
                {
                  "id": "catalog-fedcba9876543210",
                  "title": "Segunda fileira",
                  "order": 2
                },
                {
                  "id": "invalid-id",
                  "title": "ID inválido",
                  "order": 3
                }
              ]
            }
        """.trimIndent()

        val snapshot = requireNotNull(parseComposeSessionSnapshot("home_customize", payload))
        val rows = snapshot.homeCustomizationRows

        assertEquals(2, rows.size)
        assertEquals(
            listOf("catalog-0123456789abcdef", "catalog-fedcba9876543210"),
            rows.map { it.id }
        )
        assertEquals("Primeira fileira", rows.first().title)
    }

    private fun activateHomeCustomizationControl(testTag: String) {
        val node = composeRule.onNodeWithTag(testTag)
        node.assertIsDisplayed()
        if (hasLeanbackFeature()) {
            node.performSemanticsAction(SemanticsActions.RequestFocus)
            composeRule.waitForIdle()
            node.assertIsFocused()
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .pressDPadCenter()
        } else {
            node.performClick()
        }
        composeRule.waitForIdle()
    }

    @Test
    fun homeCustomizationSavesRenamedReorderedAndHiddenRowsThroughComposeBridge() {
        composeRule.activity.isGoogleTv = hasLeanbackFeature()
        composeRule.activity.showSnapshot(
            ComposeSessionSnapshot(
                screen = "home_customize",
                title = "Personalizar Home",
                homeCustomizationRows = listOf(
                    HomeCustomizationRow(
                        id = "catalog-0123456789abcdef",
                        title = "Primeira fileira",
                        hidden = false,
                        order = 0
                    ),
                    HomeCustomizationRow(
                        id = "catalog-fedcba9876543210",
                        title = "Segunda fileira",
                        hidden = false,
                        order = 1
                    )
                )
            )
        )
        composeRule.waitForIdle()

        activateHomeCustomizationControl("compose-home-customization-move-down-0")
        composeRule.onNodeWithTag("compose-home-customization-title-0")
            .performTextReplacement("Minha fileira")
        composeRule.waitForIdle()
        if (hasLeanbackFeature()) {
            // Dismiss the Google TV IME so DPAD_CENTER reaches the Compose control.
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            device.pressBack()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("compose-home-customization-toggle-1").assertIsDisplayed()
        }
        activateHomeCustomizationControl("compose-home-customization-toggle-1")
        composeRule.onNodeWithTag("compose-home-customization-toggle-1")
            .assertTextEquals("Mostrar")
        activateHomeCustomizationControl("compose-home-customization-save")

        val savedPayload = requireNotNull(composeRule.activity.lastHomePreferencesSave)
        val savedRows = org.json.JSONArray(savedPayload)
        assertEquals(2, savedRows.length())
        val firstRow = savedRows.getJSONObject(0)
        assertEquals("catalog-fedcba9876543210", firstRow.getString("id"))
        assertEquals("Minha fileira", firstRow.getString("title"))
        assertFalse(firstRow.getBoolean("hidden"))
        assertEquals(0, firstRow.getInt("order"))

        val secondRow = savedRows.getJSONObject(1)
        assertEquals("catalog-0123456789abcdef", secondRow.getString("id"))
        assertEquals("Primeira fileira", secondRow.getString("title"))
        assertTrue(secondRow.getBoolean("hidden"))
        assertEquals(1, secondRow.getInt("order"))
    }

    @Test
    fun homeUiStateSurvivesNewNativeSessionAfterInMemoryStateIsCleared() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences(
            ComposeSessionBridge.HOME_UI_STATE_PREFERENCES,
            android.content.Context.MODE_PRIVATE
        )
        val previousState = preferences.getString(ComposeSessionBridge.HOME_UI_STATE_KEY, null)
        val firstWebView = arrayOfNulls<android.webkit.WebView>(1)
        val secondWebView = arrayOfNulls<android.webkit.WebView>(1)
        val firstSessionId = "compose-home-persist-0001"
        val secondSessionId = "compose-home-persist-0002"
        val expected = ComposeHomeUiState(
            selectedCategory = "anime",
            featuredIndex = 3,
            lastFocusedCategoryIndex = 2,
            lastFocusedHomeTarget = "catalog",
            focusedCatalogItemKey = "anime-frieren"
        )

        try {
            assertTrue(
                "The test must start without stale persisted Home state",
                preferences.edit().remove(ComposeSessionBridge.HOME_UI_STATE_KEY).commit()
            )
            instrumentation.runOnMainSync {
                firstWebView[0] = android.webkit.WebView(context)
                ComposeSessionBridge.registerWebView(requireNotNull(firstWebView[0]))
            }
            assertTrue(
                "The first native session must be reserved",
                ComposeSessionBridge.beginSession(firstSessionId, """{"rows":[]}""")
            )
            ComposeSessionBridge.updateHomeUiState(firstSessionId, expected)
            assertEquals(expected, ComposeSessionBridge.homeUiState(firstSessionId))

            instrumentation.runOnMainSync {
                firstWebView[0]?.let {
                    firstWebView[0] = null
                    ComposeSessionBridge.clearWebView(it)
                    it.destroy()
                }
                secondWebView[0] = android.webkit.WebView(context)
                ComposeSessionBridge.registerWebView(requireNotNull(secondWebView[0]))
            }
            assertTrue(
                "A fresh native session must be allowed after the previous session is cleared",
                ComposeSessionBridge.beginSession(secondSessionId, """{"rows":[]}""")
            )
            assertEquals(
                "Compact Home navigation/focus state must be restored from local storage",
                expected,
                ComposeSessionBridge.homeUiState(secondSessionId)
            )
        } finally {
            instrumentation.runOnMainSync {
                firstWebView[0]?.let {
                    ComposeSessionBridge.clearWebView(it)
                    it.destroy()
                }
                secondWebView[0]?.let {
                    ComposeSessionBridge.clearWebView(it)
                    it.destroy()
                }
            }
            val editor = preferences.edit()
            if (previousState == null) {
                editor.remove(ComposeSessionBridge.HOME_UI_STATE_KEY)
            } else {
                editor.putString(ComposeSessionBridge.HOME_UI_STATE_KEY, previousState)
            }
            assertTrue("The test must restore its original preference", editor.commit())
        }
    }

    @Test
    fun validButOutOfRangePersistedHomeStateIsNormalizedBeforeStartingANewSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences(
            ComposeSessionBridge.HOME_UI_STATE_PREFERENCES,
            android.content.Context.MODE_PRIVATE
        )
        val previousValue = preferences.all[ComposeSessionBridge.HOME_UI_STATE_KEY]
        val webView = arrayOfNulls<android.webkit.WebView>(1)
        val sessionId = "compose-home-normalize-01"
        val oversizedKey = "x".repeat(513)
        val invalidState = """
            {"selectedCategory":"unknown","featuredIndex":99,
            "lastFocusedCategoryIndex":-4,"lastFocusedHomeTarget":"invalid",
            "focusedCatalogItemKey":"$oversizedKey"}
        """.trimIndent()

        try {
            assertTrue(
                "The test must seed valid JSON containing out-of-range Home values",
                preferences.edit()
                    .putString(ComposeSessionBridge.HOME_UI_STATE_KEY, invalidState)
                    .commit()
            )
            instrumentation.runOnMainSync {
                webView[0] = android.webkit.WebView(context)
                ComposeSessionBridge.registerWebView(requireNotNull(webView[0]))
            }
            assertTrue(
                "Out-of-range optional Home state must not block a new session",
                ComposeSessionBridge.beginSession(sessionId, """{"rows":[]}""")
            )
            assertEquals(
                "Valid but untrusted preference fields must be normalized before use",
                ComposeHomeUiState(
                    selectedCategory = "movie",
                    featuredIndex = 4,
                    lastFocusedCategoryIndex = 0,
                    lastFocusedHomeTarget = "featured",
                    focusedCatalogItemKey = null
                ),
                ComposeSessionBridge.homeUiState(sessionId)
            )
        } finally {
            instrumentation.runOnMainSync {
                webView[0]?.let {
                    ComposeSessionBridge.clearWebView(it)
                    it.destroy()
                }
            }
            val editor = preferences.edit()
            editor.remove(ComposeSessionBridge.HOME_UI_STATE_KEY)
            when (previousValue) {
                is String -> editor.putString(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Int -> editor.putInt(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Long -> editor.putLong(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Boolean -> editor.putBoolean(
                    ComposeSessionBridge.HOME_UI_STATE_KEY,
                    previousValue
                )
                is Float -> editor.putFloat(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Set<*> -> {
                    val strings = previousValue.filterIsInstance<String>().toMutableSet()
                    if (strings.size == previousValue.size) {
                        editor.putStringSet(ComposeSessionBridge.HOME_UI_STATE_KEY, strings)
                    }
                }
            }
            assertTrue("The test must restore its original preference", editor.commit())
        }
    }

    @Test
    fun corruptOrOversizedPersistedHomeStateIsClearedBeforeStartingANewSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences(
            ComposeSessionBridge.HOME_UI_STATE_PREFERENCES,
            android.content.Context.MODE_PRIVATE
        )
        val previousState = preferences.getString(ComposeSessionBridge.HOME_UI_STATE_KEY, null)
        val invalidValues = listOf("{broken-json", "x".repeat(2_049))

        try {
            invalidValues.forEachIndexed { index, invalidValue ->
                assertTrue(
                    "The test must seed an invalid persisted Home state",
                    preferences.edit()
                        .putString(ComposeSessionBridge.HOME_UI_STATE_KEY, invalidValue)
                        .commit()
                )
                val webView = arrayOfNulls<android.webkit.WebView>(1)
                val sessionId = "compose-home-corrupt-$index"
                try {
                    instrumentation.runOnMainSync {
                        webView[0] = android.webkit.WebView(context)
                        ComposeSessionBridge.registerWebView(requireNotNull(webView[0]))
                    }
                    assertTrue(
                        "A corrupt optional Home preference must not block a new session",
                        ComposeSessionBridge.beginSession(sessionId, """{"rows":[]}""")
                    )
                    assertEquals(
                        "Invalid persisted data must fall back to the default Home state",
                        ComposeHomeUiState(),
                        ComposeSessionBridge.homeUiState(sessionId)
                    )
                    assertNull(
                        "Invalid persisted data must be removed before the next session",
                        preferences.getString(
                            ComposeSessionBridge.HOME_UI_STATE_KEY,
                            null
                        )
                    )
                } finally {
                    instrumentation.runOnMainSync {
                        webView[0]?.let {
                            ComposeSessionBridge.clearWebView(it)
                            it.destroy()
                        }
                    }
                }
            }
        } finally {
            val editor = preferences.edit()
            if (previousState == null) {
                editor.remove(ComposeSessionBridge.HOME_UI_STATE_KEY)
            } else {
                editor.putString(ComposeSessionBridge.HOME_UI_STATE_KEY, previousState)
            }
            assertTrue("The test must restore its original preference", editor.commit())
        }
    }

    @Test
    fun wrongTypedPersistedHomeStateIsClearedBeforeStartingANewSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences(
            ComposeSessionBridge.HOME_UI_STATE_PREFERENCES,
            android.content.Context.MODE_PRIVATE
        )
        val previousValue = preferences.all[ComposeSessionBridge.HOME_UI_STATE_KEY]

        try {
            assertTrue(
                "The test must seed a wrong-typed Home preference",
                preferences.edit()
                    .putInt(ComposeSessionBridge.HOME_UI_STATE_KEY, 42)
                    .commit()
            )
            val webView = arrayOfNulls<android.webkit.WebView>(1)
            val sessionId = "compose-home-wrong-type"
            try {
                instrumentation.runOnMainSync {
                    webView[0] = android.webkit.WebView(context)
                    ComposeSessionBridge.registerWebView(requireNotNull(webView[0]))
                }
                assertTrue(
                    "A wrong-typed optional Home preference must not block a new session",
                    ComposeSessionBridge.beginSession(sessionId, """{"rows":[]}""")
                )
                assertEquals(
                    "A wrong-typed preference must fall back to the default Home state",
                    ComposeHomeUiState(),
                    ComposeSessionBridge.homeUiState(sessionId)
                )
                assertFalse(
                    "A wrong-typed preference must be removed instead of parsed again",
                    preferences.contains(ComposeSessionBridge.HOME_UI_STATE_KEY)
                )
            } finally {
                instrumentation.runOnMainSync {
                    webView[0]?.let {
                        ComposeSessionBridge.clearWebView(it)
                        it.destroy()
                    }
                }
            }
        } finally {
            val editor = preferences.edit()
            editor.remove(ComposeSessionBridge.HOME_UI_STATE_KEY)
            when (previousValue) {
                is String -> editor.putString(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Int -> editor.putInt(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Long -> editor.putLong(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Boolean ->
                    editor.putBoolean(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Float -> editor.putFloat(ComposeSessionBridge.HOME_UI_STATE_KEY, previousValue)
                is Set<*> -> {
                    val strings = previousValue.filterIsInstance<String>().toMutableSet()
                    if (strings.size == previousValue.size) {
                        editor.putStringSet(ComposeSessionBridge.HOME_UI_STATE_KEY, strings)
                    }
                }
            }
            assertTrue("The test must restore its original preference", editor.commit())
        }
    }
}
