package com.cinehub.exoplayer

import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CineHubComposeShellProductionActivityTest {
    private fun hasLeanbackFeature(): Boolean =
        InstrumentationRegistry.getInstrumentation().targetContext.packageManager
            .hasSystemFeature(PackageManager.FEATURE_LEANBACK)

    private fun assumeGoogleTvDevice() {
        assumeTrue(
            "Production Activity visual checks require FEATURE_LEANBACK",
            hasLeanbackFeature()
        )
    }

    private fun assumeMobileDevice() {
        assumeFalse(
            "Production Mobile Activity checks require a non-Leanback device",
            hasLeanbackFeature()
        )
    }

    private fun waitForVisibleBoundsAtLeast(
        device: UiDevice,
        selector: BySelector,
        minimumHeight: Int,
        timeoutMillis: Long = 5_000L
    ): Rect {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        var lastBounds: Rect? = null
        var qualifyingSamples = 0
        while (SystemClock.uptimeMillis() < deadline) {
            val currentBounds = device.findObject(selector)?.visibleBounds
            if (currentBounds != null && !currentBounds.isEmpty) {
                lastBounds = Rect(currentBounds)
                if (currentBounds.height() >= minimumHeight) {
                    qualifyingSamples += 1
                    if (qualifyingSamples >= 3) return Rect(currentBounds)
                } else {
                    qualifyingSamples = 0
                }
            } else {
                qualifyingSamples = 0
            }
            SystemClock.sleep(100L)
        }
        throw AssertionError(
            "The production TV rating did not reach its required visible height: " +
                "minimumHeight=$minimumHeight lastBounds=$lastBounds"
        )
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

    private fun productionHomeSnapshot(): ComposeSessionSnapshot = ComposeSessionSnapshot(
        screen = "home",
        catalogs = listOf(
            PreviewCatalog(
                title = "Popular",
                items = listOf(
                    PreviewItem(
                        id = "m1-production-movie",
                        kind = "movie",
                        contentKind = "",
                        title = "Título M1 de produção",
                        subtitle = "2026 · movie",
                        genres = listOf("Drama", "Aventura"),
                        rating = "8.7"
                    )
                ),
                id = "m1-production-home"
            )
        )
    )

    private fun productionHomePayload(): String = """
        {
          "rows": [
            {
              "id": "m1-production-home",
              "title": "Popular",
              "metas": [
                {
                  "id": "m1-production-movie",
                  "name": "Título M1 de produção",
                  "type": "movie",
                  "releaseInfo": "2026",
                  "genres": ["Drama", "Aventura"],
                  "imdbRating": "8.7"
                }
              ]
            }
          ]
        }
    """.trimIndent()

    private fun withProductionComposeActivity(
        block: (ActivityScenario<CineHubComposeShellActivity>, UiDevice) -> Unit
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sessionId = ComposeSessionBridge.newSessionId()
        val preferences = context.getSharedPreferences(
            ComposeSessionBridge.HOME_UI_STATE_PREFERENCES,
            android.content.Context.MODE_PRIVATE
        )
        var runtimeWebView: WebView? = null
        var scenario: ActivityScenario<CineHubComposeShellActivity>? = null

        try {
            assertNull(
                "A previous production Compose session must be detached",
                ComposeSessionBridge.recoveryState()
            )
            instrumentation.runOnMainSync {
                assertTrue(
                    "Home UI state must reset before the production fixture",
                    preferences.edit().clear().commit()
                )
                runtimeWebView = WebView(context)
                ComposeSessionBridge.registerWebView(requireNotNull(runtimeWebView))
            }

            val webView = requireNotNull(runtimeWebView)
            assertTrue(
                "The production Compose session must accept the initial Home snapshot",
                ComposeSessionBridge.beginSession(sessionId, productionHomePayload())
            )
            val intent = Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
            val launchedScenario = ActivityScenario.launch<CineHubComposeShellActivity>(intent)
            scenario = launchedScenario
            launchedScenario.onActivity { activity ->
                assertTrue(
                    "The production Compose Activity must be resumed",
                    activity.isActivityResumed
                )
                assertFalse(
                    "The production Compose Activity must stay open",
                    activity.isFinishing
                )
                assertEquals(
                    "The runtime WebView must stay invisible behind Compose",
                    View.INVISIBLE,
                    webView.visibility
                )
            }
            block(launchedScenario, UiDevice.getInstance(instrumentation))
        } finally {
            scenario?.close()
            instrumentation.runOnMainSync {
                runtimeWebView?.let { webView ->
                    ComposeSessionBridge.clearWebView(webView)
                    webView.destroy()
                }
                ComposeSessionBridge.cancelSession(sessionId)
                preferences.edit().clear().commit()
            }
        }
    }

    private fun captureProductionActivityEvidence(
        scenario: ActivityScenario<CineHubComposeShellActivity>,
        fileName: String
    ) {
        scenario.onActivity { activity ->
            assertTrue(
                "Production Activity must be resumed for " + fileName,
                activity.isActivityResumed
            )
            assertFalse(
                "Production Activity must not be finishing for " + fileName,
                activity.isFinishing
            )
            Log.i(
                "CineHubM1Evidence",
                "source=production_activity fixture=ComposeSessionSnapshot " +
                    "activity=" + activity.javaClass.name + " window_focus=" +
                    activity.window.decorView.hasWindowFocus() + " file=" + fileName
            )
        }
        captureUiEvidence(fileName)
    }

    @Test
    fun mobileProductionActivityCapturesHomeNormalEmptyTimeoutAndError() {
        assumeMobileDevice()
        withProductionComposeActivity { scenario, device ->
            val home = productionHomeSnapshot()
            val title = "Título M1 de produção"
            assertTrue(
                "The production Mobile Home title must be visible",
                device.wait(Until.hasObject(By.text(title)), 8_000)
            )
            captureProductionActivityEvidence(
                scenario,
                "mobile-production-activity-home-normal.png"
            )

            val timeoutMessage = "Tempo limite no teste de produção. Tente novamente."
            scenario.onActivity { activity ->
                activity.updateComposeSnapshot(
                    home.copy(
                        homeLoadState = ComposeHomeLoadState(
                            status = "timeout",
                            failedKinds = listOf("movie", "series", "anime"),
                            message = timeoutMessage
                        )
                    )
                )
            }
            val timeoutMessageVisible = device.wait(
                Until.hasObject(By.text(timeoutMessage)),
                5_000
            )
            captureProductionActivityEvidence(
                scenario,
                "mobile-production-activity-home-timeout-state.png"
            )
            assertTrue(
                "The production Mobile timeout message must be visible",
                timeoutMessageVisible
            )
            assertTrue(
                "The production Mobile timeout retry action must be visible",
                device.wait(Until.hasObject(By.text("Tentar novamente")), 5_000)
            )
            captureProductionActivityEvidence(
                scenario,
                "mobile-production-activity-home-timeout-retry.png"
            )

            val errorMessage = "Falha de catálogo no teste de produção."
            scenario.onActivity { activity ->
                activity.updateComposeSnapshot(
                    home.copy(
                        homeLoadState = ComposeHomeLoadState(
                            status = "error",
                            failedKinds = listOf("movie"),
                            message = errorMessage
                        )
                    )
                )
            }
            assertTrue(
                "The production Mobile error message must be visible",
                device.wait(Until.hasObject(By.text(errorMessage)), 5_000)
            )
            captureProductionActivityEvidence(
                scenario,
                "mobile-production-activity-home-error.png"
            )

            scenario.onActivity { activity ->
                activity.updateComposeSnapshot(
                    home.copy(
                        catalogs = emptyList(),
                        homeLoadState = ComposeHomeLoadState(status = "empty")
                    )
                )
            }
            assertTrue(
                "The production Mobile empty state must be visible",
                device.wait(
                    Until.hasObject(By.text("Nenhum título disponível nesta categoria.")),
                    5_000
                )
            )
            captureProductionActivityEvidence(
                scenario,
                "mobile-production-activity-home-empty.png"
            )
        }
    }

    @Test
    fun googleTvProductionActivityCapturesHomeExpandedOfflinePartialAndEmpty() {
        assumeGoogleTvDevice()
        withProductionComposeActivity { scenario, device ->
            val home = productionHomeSnapshot()
            val title = "Título M1 de produção"
            assertTrue(
                "The production Google TV Home title must be visible",
                device.wait(Until.hasObject(By.text(title)), 8_000)
            )
            captureProductionActivityEvidence(
                scenario,
                "google-tv-production-activity-home-normal.png"
            )

            device.pressDPadDown()
            device.pressDPadDown()
            assertTrue(
                "The focused production card must reveal its genres",
                device.wait(Until.hasObject(By.textContains("Drama")), 5_000)
            )
            val ratingSelector = By.text("IMDb 8.7/10")
            val focusedRatingVisible = device.wait(
                Until.hasObject(ratingSelector),
                5_000
            )
            assertTrue(
                "The focused production card must reveal its rating",
                focusedRatingVisible
            )
            val density = InstrumentationRegistry.getInstrumentation()
                .targetContext.resources.displayMetrics.density
            val minimumRatingHeight = (12f * density).toInt()
            val focusedRatingBounds = waitForVisibleBoundsAtLeast(
                device,
                ratingSelector,
                minimumRatingHeight
            )
            assertTrue(
                "The focused production Google TV rating must finish expanding without clipping: " +
                    "rating=$focusedRatingBounds minimumHeight=$minimumRatingHeight",
                focusedRatingBounds.height() >= minimumRatingHeight
            )
            captureProductionActivityEvidence(
                scenario,
                "google-tv-production-activity-card-rating-state.png"
            )
            captureProductionActivityEvidence(
                scenario,
                "google-tv-production-activity-card-expanded.png"
            )

            val offlineMessage = "Sem conexão. Verifique a rede."
            scenario.onActivity { activity ->
                activity.updateComposeSnapshot(
                    home.copy(
                        homeLoadState = ComposeHomeLoadState(
                            status = "offline",
                            failedKinds = listOf("movie"),
                            message = offlineMessage
                        )
                    )
                )
            }
            assertTrue(
                "The production Google TV offline message must be visible",
                device.wait(Until.hasObject(By.desc(offlineMessage)), 5_000)
            )
            assertTrue(
                "The production Google TV retry action must be visible",
                device.wait(Until.hasObject(By.text("Tentar novamente")), 5_000)
            )
            captureProductionActivityEvidence(
                scenario,
                "google-tv-production-activity-home-offline-retry.png"
            )

            val partialMessage = "Catálogos atualizados parcialmente no teste de produção."
            scenario.onActivity { activity ->
                activity.updateComposeSnapshot(
                    home.copy(
                        homeLoadState = ComposeHomeLoadState(
                            status = "partial",
                            failedKinds = listOf("series"),
                            message = partialMessage
                        )
                    )
                )
            }
            device.waitForIdle()
            val partialMessageVisible = device.wait(
                Until.hasObject(By.text(partialMessage)),
                5_000
            )
            val partialMovieRowVisible = device.wait(
                Until.hasObject(By.text(title)),
                5_000
            )
            // Preserve the real production screen even when UiAutomator cannot
            // resolve the Compose status text from the accessibility hierarchy.
            captureProductionActivityEvidence(
                scenario,
                "google-tv-production-activity-home-partial.png"
            )
            assertTrue(
                "The production Google TV partial state must be visible",
                partialMessageVisible
            )
            assertTrue(
                "The production Google TV must preserve its valid movie row",
                partialMovieRowVisible
            )

            scenario.onActivity { activity ->
                activity.updateComposeSnapshot(
                    home.copy(
                        catalogs = emptyList(),
                        homeLoadState = ComposeHomeLoadState(status = "empty")
                    )
                )
            }
            assertTrue(
                "The production Google TV empty state must be visible",
                device.wait(
                    Until.hasObject(By.text("Nenhum título disponível nesta categoria.")),
                    5_000
                )
            )
            captureProductionActivityEvidence(
                scenario,
                "google-tv-production-activity-home-empty.png"
            )
        }
    }
}
