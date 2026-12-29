/*
 * Copyright 2023 Google LLC
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * CineHub adaptation: the two D-pad modifier implementations are ported from
 * Streampose's ModifierUtils.kt. The TV session also follows its focus-restoration
 * interaction pattern from Top10MoviesList.kt (focusRestorer + saveFocusedChild),
 * adapted to CineHub's snapshot-driven screens and existing explicit D-pad routes.
 * Unused utility functions and unrelated UI are intentionally not imported.
 * Sources:
 * https://github.com/Dinesh2510/Streampose-Jetpack-Compose-Android-TV-Streaming-App
 * app/src/main/java/com/pixeldev/composetv/screens/home/Top10MoviesList.kt
 */

package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border as TvBorder
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvButtonDefaults
import androidx.tv.material3.CardDefaults as TvCardDefaults
import androidx.tv.material3.ClassicCard
import androidx.tv.material3.ColorScheme as TvColorScheme
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Text as TvText
import androidx.window.core.layout.WindowSizeClass
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private fun catalogItemTag(itemId: String) = "compose-tv-catalog-item-$itemId"

private const val FIRST_ITEM_TAG = "compose-tv-first-catalog-item"
private const val SECOND_ITEM_TAG = "compose-tv-second-catalog-item"
private fun catalogRowTag(identity: String) = "compose-tv-catalog-row-$identity"
private fun catalogTitleTag(itemId: String) = "compose-tv-catalog-title-$itemId"
private fun catalogSubtitleTag(itemId: String) = "compose-tv-catalog-subtitle-$itemId"

private const val FOCUS_LOG_TAG = "CineHubFocusDiag"

private fun catalogFocusTarget(catalogIndex: Int, itemIndex: Int) =
    "catalog:$catalogIndex:$itemIndex"

@OptIn(ExperimentalFoundationApi::class)
private val CINEHUB_DEFAULT_TV_BRING_INTO_VIEW_SPEC = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailingEdge = offset + size
        return when {
            offset >= 0f && trailingEdge <= containerSize -> 0f
            offset < 0f && trailingEdge > containerSize -> 0f
            offset < 0f -> offset
            else -> trailingEdge - containerSize
        }
    }
}

/**
 * Native Compose Home and detail surfaces hosted by the Android Tauri application.
 *
 * Tauri remains the application/runtime owner. This Activity presents native
 * Android UI while catalog, metadata, addon and playback operations remain in
 * the existing Rust/Tauri backend.
 */

internal data class CineHubAdaptiveLayoutMetrics(
    val horizontalInset: Dp,
    val verticalInset: Dp,
    val bottomInset: Dp,
    val sectionSpacing: Dp,
    val itemSpacing: Dp,
    val compactSpacing: Dp,
    val cardPadding: Dp,
    val fieldHorizontalPadding: Dp,
    val fieldVerticalPadding: Dp,
    val cornerRadius: Dp,
    val largeCornerRadius: Dp,
    val controlSize: Dp,
    val controlStrokeWidth: Dp,
    val posterWidth: Dp,
    val posterHeight: Dp,
    val featuredHeight: Dp,
    val indicatorWidth: Dp
)

internal fun resolveCineHubAdaptiveLayoutMetrics(
    availableWidth: Dp,
    availableHeight: Dp
): CineHubAdaptiveLayoutMetrics {
    val shortSide = minOf(availableWidth, availableHeight)
    val posterWidth = minOf(availableWidth * 0.3f, availableHeight * 0.15f)
    return CineHubAdaptiveLayoutMetrics(
        horizontalInset = availableWidth * 0.035f,
        verticalInset = availableHeight * 0.025f,
        bottomInset = availableHeight * 0.04f,
        sectionSpacing = shortSide * 0.025f,
        itemSpacing = shortSide * 0.018f,
        compactSpacing = shortSide * 0.01f,
        cardPadding = shortSide * 0.03f,
        fieldHorizontalPadding = availableWidth * 0.035f,
        fieldVerticalPadding = availableHeight * 0.015f,
        cornerRadius = shortSide * 0.025f,
        largeCornerRadius = shortSide * 0.045f,
        controlSize = shortSide * 0.06f,
        controlStrokeWidth = shortSide * 0.004f,
        posterWidth = posterWidth,
        posterHeight = posterWidth * (16f / 10.5f),
        featuredHeight = availableHeight * 0.42f,
        indicatorWidth = shortSide * 0.045f
    )
}

private val LocalCineHubAdaptiveLayout = staticCompositionLocalOf<CineHubAdaptiveLayoutMetrics> {
    error("CineHub adaptive layout metrics must be provided by the screen root")
}

@Composable
internal fun ProvideCineHubAdaptiveLayout(content: @Composable () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val metrics = remember(maxWidth, maxHeight) {
            resolveCineHubAdaptiveLayoutMetrics(maxWidth, maxHeight)
        }
        CompositionLocalProvider(LocalCineHubAdaptiveLayout provides metrics) {
            content()
        }
    }
}

class CineHubComposeShellActivity : ComponentActivity() {
    internal var isGoogleTvDevice: Boolean = false
        private set
    internal var loadedCatalogCount: Int = 0
        private set
    internal var loadedDetailEpisodeCount: Int = 0
        private set
    internal var lastFocusedNodeName by mutableStateOf(ComposeShellFocusPolicy.Node.FEATURED.name)
        private set
    internal var isActivityResumed by mutableStateOf(false)
        private set
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        PlayerPictureInPictureBridge.onUserLeaveHint(this)
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PlayerPictureInPictureBridge.onPictureInPictureModeChanged(this, isInPictureInPictureMode)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_LAST_FOCUSED_NODE, lastFocusedNodeName)
    }

    companion object {
        const val EXTRA_SESSION_ID = "com.cinehub.exoplayer.SESSION_ID"
        const val EXTRA_DIAGNOSTIC_TRACE_ID = "com.cinehub.exoplayer.DIAGNOSTIC_TRACE_ID"
        const val MAX_PAYLOAD_CHARS = 180_000
        const val MAX_ROWS = 18
        const val MAX_ITEMS_PER_ROW = 12
        const val EXTRA_STREAMS_PAYLOAD = "com.cinehub.exoplayer.STREAMS_PAYLOAD"
        const val EXTRA_STREAM_INDEX = "com.cinehub.exoplayer.STREAM_INDEX"
        const val EXTRA_STREAM_ACTION = "com.cinehub.exoplayer.STREAM_ACTION"
        const val MAX_STREAMS = 200
        const val EXTRA_DETAIL_ID = "com.cinehub.exoplayer.DETAIL_ID"
        const val EXTRA_DETAIL_KIND = "com.cinehub.exoplayer.DETAIL_KIND"
        const val EXTRA_CONTENT_KIND = "com.cinehub.exoplayer.CONTENT_KIND"
        const val EXTRA_DETAIL_ACTION = "com.cinehub.exoplayer.DETAIL_ACTION"
        const val EXTRA_DETAIL_PAYLOAD = "com.cinehub.exoplayer.DETAIL_PAYLOAD"
        const val EXTRA_NAVIGATION_ROUTE = "com.cinehub.exoplayer.NAVIGATION_ROUTE"
        const val EXTRA_SEARCH_MODE = "com.cinehub.exoplayer.SEARCH_MODE"
        const val EXTRA_SEARCH_QUERY = "com.cinehub.exoplayer.SEARCH_QUERY"
        const val EXTRA_SEARCH_RESULTS_PAYLOAD = "com.cinehub.exoplayer.SEARCH_RESULTS_PAYLOAD"
        const val EXTRA_LIBRARY_PAYLOAD = "com.cinehub.exoplayer.LIBRARY_PAYLOAD"
        const val EXTRA_LIBRARY_REMOVE_ID = "com.cinehub.exoplayer.LIBRARY_REMOVE_ID"
        const val EXTRA_SETTINGS_PAYLOAD = "com.cinehub.exoplayer.SETTINGS_PAYLOAD"
        const val EXTRA_SETTINGS_RESULT = "com.cinehub.exoplayer.SETTINGS_RESULT"
        const val EXTRA_SETTINGS_ACTION = "com.cinehub.exoplayer.SETTINGS_ACTION"
        const val EXTRA_ADDONS_PAYLOAD = "com.cinehub.exoplayer.ADDONS_PAYLOAD"
        const val EXTRA_ADDONS_ACTION = "com.cinehub.exoplayer.ADDONS_ACTION"
        const val EXTRA_ADDONS_URL = "com.cinehub.exoplayer.ADDONS_URL"
        const val MAX_DETAIL_EPISODES = 120
        private const val STATE_LAST_FOCUSED_NODE = "com.cinehub.exoplayer.LAST_FOCUSED_NODE"
    }

    private var composeSessionId: String? = null
    private var sessionSnapshot by mutableStateOf(ComposeSessionSnapshot())
        private set

    internal fun updateComposeSnapshot(screen: String, payload: String): Boolean {
        val snapshot = parseComposeSessionSnapshot(screen, payload) ?: return false
        updateComposeSnapshot(snapshot)
        return true
    }

    internal fun updateComposeSnapshot(snapshot: ComposeSessionSnapshot) {
        runOnUiThread { sessionSnapshot = snapshot }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val diagnosticTraceId = intent.getStringExtra(EXTRA_DIAGNOSTIC_TRACE_ID)
            ?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,40}")) } ?: "missing"
        Log.i(
            "CineHubComposeInit",
            "stage=activity_on_create entered trace_id=$diagnosticTraceId"
        )
        isGoogleTvDevice =
            packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
        val displayMetrics = resources.displayMetrics
        Log.i(
            "CineHubDisplay",
            "widthDp=${resources.configuration.screenWidthDp} " +
                "heightDp=${resources.configuration.screenHeightDp} " +
                "density=${displayMetrics.density} " +
                "densityDpi=${displayMetrics.densityDpi} " +
                "fontScale=${resources.configuration.fontScale} " +
                "leanback=$isGoogleTvDevice"
        )
        val incomingSessionId = intent.getStringExtra(EXTRA_SESSION_ID)
        Log.i(
            "CineHubComposeInit",
            "stage=activity_intent trace_id=$diagnosticTraceId " +
                "has_session_id=${incomingSessionId != null}"
        )
        composeSessionId = incomingSessionId?.takeIf { ComposeSessionBridge.attach(this, it) }
        Log.i(
            "CineHubComposeInit",
            "stage=activity_attach trace_id=$diagnosticTraceId result=" +
                if (composeSessionId != null) "accepted" else "rejected"
        )
        if (incomingSessionId != null && composeSessionId == null) {
            Log.e(
                "CineHubComposeInit",
                "stage=activity_on_create result=aborted reason=session_attach_failed"
            )
            finish()
            return
        }
        lastFocusedNodeName = savedInstanceState
            ?.getString(STATE_LAST_FOCUSED_NODE)
            ?.takeIf { saved -> ComposeShellFocusPolicy.Node.values().any { it.name == saved } }
            ?: ComposeShellFocusPolicy.Node.FEATURED.name
        ComposePlatformHooks.installBackHandler(
            activity = this,
            sessionId = { composeSessionId },
            screen = { sessionSnapshot.screen },
            emit = ComposeSessionBridge::emit
        )
        if (composeSessionId != null) {
            val initialHomeUiState = ComposeSessionBridge.homeUiState(
                requireNotNull(composeSessionId)
            )
            Log.i(
                "CineHubComposeInit",
                "stage=initial_snapshot trace_id=$diagnosticTraceId " +
                    "screen=${sessionSnapshot.screen} result=accepted source=process_memory"
            )
            Log.i(
                "CineHubComposeInit",
                "stage=set_content trace_id=$diagnosticTraceId requested"
            )
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    // Android 15 enforces edge-to-edge for apps targeting SDK 35.
                    // Keep every mobile Compose route inside system bars and display cutouts.
                    Box(modifier = Modifier.fillMaxSize()) {
                        CineHubPlatformSessionScreen(
                            isGoogleTv = isGoogleTvDevice,
                            isActivityResumed = isActivityResumed,
                            snapshot = sessionSnapshot,
                            initialHomeUiState = initialHomeUiState,
                            onHomeUiStateChanged = { state ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.updateHomeUiState(it, state)
                                }
                            },
                            onNavigate = { route ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "navigate",
                                        mapOf("route" to route)
                                    )
                                }
                            },
                            onSearch = { query ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "search_submit",
                                        mapOf("query" to query.take(256))
                                    )
                                }
                            },
                            onSelect = { item ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "detail_open",
                                        mapOf(
                                            "id" to item.id.take(256),
                                            "kind" to item.kind,
                                            "contentKind" to item.contentKind
                                        )
                                    )
                                }
                            },
                            onStreamSelect = { action, id, kind, contentKind ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "stream_select",
                                        mapOf(
                                            "action" to action,
                                            "id" to id.take(256),
                                            "kind" to kind,
                                            "contentKind" to contentKind
                                        )
                                    )
                                }
                            },
                            onStreamPick = { index, action ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "stream_pick",
                                        mapOf("index" to index.toString(), "action" to action)
                                    )
                                }
                            },
                            onAddonAction = { action, addonId ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "addon_action",
                                        mapOf("action" to action, "addonId" to addonId)
                                    )
                                }
                            },
                            onAddonManualInstall = { url ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "addon_manual_install",
                                        mapOf("url" to url.take(2_048))
                                    )
                                }
                            },
                            onUpdaterAction = { action, value ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "updater_action",
                                        mapOf("action" to action, "value" to value)
                                    )
                                }
                            },
                            onHomePreferencesSave = { preferences ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "home_preferences_save",
                                        mapOf("preferences" to preferences.take(8_192))
                                    )
                                }
                            },
                            onHomeRetry = { kind ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "home_catalog_retry",
                                        mapOf("kind" to kind)
                                    )
                                }
                            },
                            onSettingsSave = { settings ->
                                runCatching {
                                    org.json.JSONObject(
                                        settings
                                    )
                                }.getOrNull()?.let { values ->
                                    composeSessionId?.let {
                                        ComposeSessionBridge.emit(
                                            it,
                                            "settings_save",
                                            mapOf(
                                                "theme" to values.optString("theme"),
                                                "subtitleLanguage" to values.optString(
                                                    "subtitleLanguage"
                                                ),
                                                "skipSegments" to
                                                    values.optBoolean("skipSegments").toString(),
                                                "telemetryEnabled" to
                                                    values.optBoolean(
                                                        "telemetryEnabled"
                                                    ).toString(),
                                                "showTorrentStats" to
                                                    values.optBoolean("showTorrentStats").toString()
                                            )
                                        )
                                    }
                                }
                            },
                            onTelemetryConsent = { allowed ->
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "telemetry_consent",
                                        mapOf("allowed" to allowed.toString())
                                    )
                                }
                            },
                            onDiagnosticsExport = {
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "diagnostics_export"
                                    )
                                }
                            },
                            onTorrentStatsRefresh = {
                                composeSessionId?.let {
                                    ComposeSessionBridge.emit(
                                        it,
                                        "torrent_stats_refresh"
                                    )
                                }
                            }
                        )
                    }
                }
            }
            Log.i("CineHubComposeInit", "stage=set_content returned")
            return
        }
        Log.e(
            "CineHubComposeInit",
            "stage=compose_session result=not_started " +
                "reason=attach_failed_or_missing_id"
        )
        val streamsPayload = intent.getStringExtra(EXTRA_STREAMS_PAYLOAD)
        val settingsPayload = intent.getStringExtra(EXTRA_SETTINGS_PAYLOAD)
        val addonsPayload = intent.getStringExtra(EXTRA_ADDONS_PAYLOAD)
        val libraryPayload = intent.getStringExtra(EXTRA_LIBRARY_PAYLOAD)
        val searchResultsPayload = intent.getStringExtra(EXTRA_SEARCH_RESULTS_PAYLOAD)
        val searchMode = intent.getBooleanExtra(EXTRA_SEARCH_MODE, false)
        val detail = parseComposeDetail(intent.getStringExtra(EXTRA_DETAIL_PAYLOAD))
        if (streamsPayload != null) {
            val streams = parseComposeStreams(streamsPayload)
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    CineHubComposeTheme {
                        CineHubComposeStreams(
                            heading = streams.heading,
                            title = streams.title,
                            retryLabel = streams.retryLabel,
                            options = streams.options,
                            errorCount = streams.errorCount,
                            message = streams.message,
                            isBusy = streams.isBusy,
                            onClose = ::finish,
                            onSelect = { index, action -> submitStreamSelection(index, action) }
                        )
                    }
                }
            }
        } else if (addonsPayload != null) {
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    CineHubComposeTheme {
                        CineHubComposeAddons(
                            addonsPayload,
                            ::finish,
                            ::submitAddonAction
                        )
                    }
                }
            }
        } else if (settingsPayload != null) {
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    CineHubSettingsScreen(
                        isGoogleTv = isGoogleTvDevice,
                        payload = settingsPayload,
                        onClose = ::finish,
                        onSave = ::saveSettings,
                        onOpenLibrary = { returnSettingsAction("library") },
                        onExportDiagnostics = { returnSettingsAction("export_diagnostics") },
                        onTorrentStatsRefresh = {}
                    )
                }
            }
        } else if (libraryPayload != null) {
            val catalogs = parsePreviewCatalogs(libraryPayload)
            loadedCatalogCount = catalogs.size
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    CineHubComposeTheme {
                        CineHubComposeLibrary(catalogs, ::finish, ::selectItem, ::removeLibraryItem)
                    }
                }
            }
        } else if (searchResultsPayload != null) {
            val catalogs = parsePreviewCatalogs(searchResultsPayload)
            loadedCatalogCount = catalogs.size
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    CineHubComposeTheme {
                        CineHubComposeSearchResults(catalogs, ::finish, ::selectItem)
                    }
                }
            }
        } else if (searchMode) {
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    CineHubComposeTheme {
                        CineHubComposeSearchScreen(::submitSearch, ::finish)
                    }
                }
            }
        } else if (detail != null) {
            loadedDetailEpisodeCount = detail.episodes.size
            setContent {
                CineHubSystemBarsContent(isGoogleTvDevice) {
                    CineHubComposeTheme {
                        CineHubComposeDetailScreen(detail, ::finish, ::selectDetailAction)
                    }
                }
            }
        } else {
            // The legacy standalone Home Activity has been retired. Production Home
            // must be opened through the persistent WebView-backed Compose session.
            Log.e(
                "CineHubComposeInit",
                "stage=legacy_screen_rejected reason=missing_supported_payload"
            )
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        composeSessionId?.let { ComposeSessionBridge.setActivityResumed(this, it, true) }
    }

    override fun onPause() {
        isActivityResumed = false
        composeSessionId?.let { ComposeSessionBridge.setActivityResumed(this, it, false) }
        super.onPause()
    }

    override fun onDestroy() {
        Log.i(
            "CineHubComposeInit",
            "stage=activity_on_destroy attached=${composeSessionId != null} " +
                "changing_configurations=$isChangingConfigurations"
        )
        composeSessionId?.let { ComposeSessionBridge.detach(this, it) }
        super.onDestroy()
    }

    private fun submitStreamSelection(index: Int, action: String) {
        if (action == "retry" && index == -1) {
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_STREAM_ACTION, "retry"))
            finish()
            return
        }
        if (action !in setOf("play", "external") || index !in 0 until MAX_STREAMS) return
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(EXTRA_STREAM_INDEX, index)
                .putExtra(EXTRA_STREAM_ACTION, action)
        )
        finish()
    }

    private fun submitAddonAction(action: String, url: String) {
        if (action !in setOf("install", "remove") || url.isBlank() || url.length > 2_048) return
        setResult(
            Activity.RESULT_OK,
            Intent().putExtra(EXTRA_ADDONS_ACTION, action).putExtra(EXTRA_ADDONS_URL, url)
        )
        finish()
    }

    private fun saveSettings(payload: String) {
        if (payload.length > 2_000) return
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(EXTRA_SETTINGS_RESULT, payload)
                .putExtra(EXTRA_SETTINGS_ACTION, "save")
        )
        finish()
    }

    private fun returnSettingsAction(action: String) {
        if (action !in setOf("library", "export_diagnostics")) return
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_SETTINGS_ACTION, action))
        finish()
    }

    private fun removeLibraryItem(id: String) {
        val safeId = id.takeIf { it.isNotBlank() && it.length <= 256 } ?: return
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_LIBRARY_REMOVE_ID, safeId))
        finish()
    }

    private fun submitSearch(rawQuery: String) {
        val query = ComposeSearchPolicy.normalizeQuery(rawQuery) ?: return
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_SEARCH_QUERY, query))
        finish()
    }

    private fun updateLastFocusedNode(node: ComposeShellFocusPolicy.Node) {
        lastFocusedNodeName = node.name
    }

    private fun navigate(route: String) {
        val safeRoute = ComposeNavigationPolicy.normalize(route) ?: return
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_NAVIGATION_ROUTE, safeRoute))
        finish()
    }

    private fun selectItem(item: PreviewItem) {
        selectDetailAction("open", item.id, item.kind, item.contentKind)
    }

    private fun selectDetailAction(action: String, id: String, kind: String, contentKind: String) {
        if (action !in setOf("sources", "episode", "open")) return
        val selection = ComposeDetailSelectionPolicy.normalize(id, kind, contentKind) ?: return
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(EXTRA_DETAIL_ID, selection.id)
                .putExtra(EXTRA_DETAIL_KIND, selection.kind)
                .putExtra(EXTRA_CONTENT_KIND, selection.contentKind)
                .putExtra(EXTRA_DETAIL_ACTION, action)
        )
        finish()
    }
}

@Composable
private fun CineHubSystemBarsContent(isGoogleTv: Boolean, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isGoogleTv) {
                    Modifier
                } else {
                    Modifier.background(Color(0xFF090B12))
                }
            )
    ) {
        Box(
            modifier = if (isGoogleTv) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            }
        ) {
            ProvideCineHubAdaptiveLayout(content = content)
        }
    }
}

@Composable
private fun CineHubComposeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8B5CF6),
            secondary = Color(0xFF38BDF8),
            background = Color(0xFF090B12),
            surface = Color(0xFF151925)
        ),
        content = content
    )
}

@Composable
private fun CineHubSettingsScreen(
    isGoogleTv: Boolean,
    payload: String,
    onClose: () -> Unit,
    onSave: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onTorrentStatsRefresh: () -> Unit,
    onUpdaterAction: (String, String) -> Unit = { _, _ -> },
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    val settingsContent: @Composable () -> Unit = {
        CineHubComposeSettings(
            isGoogleTv = isGoogleTv,
            payload = payload,
            onClose = onClose,
            onSave = onSave,
            onOpenLibrary = onOpenLibrary,
            onExportDiagnostics = onExportDiagnostics,
            onTorrentStatsRefresh = onTorrentStatsRefresh,
            onUpdaterAction = onUpdaterAction,
            windowSizeClass = windowSizeClass
        )
    }
    if (isGoogleTv) {
        CineHubTvTheme {
            CineHubComposeTheme(content = settingsContent)
        }
    } else {
        CineHubComposeTheme(content = settingsContent)
    }
}

internal fun isAllowedPosterUrl(raw: String): Boolean = runCatching {
    val uri = java.net.URI(raw.trim())
    val scheme = uri.scheme ?: return@runCatching false
    val portIsValid = uri.port == -1 || uri.port in 1..65_535
    when {
        scheme.equals("https", ignoreCase = true) ->
            !uri.host.isNullOrBlank() && uri.userInfo == null && portIsValid
        scheme.equals("http", ignoreCase = true) ->
            uri.host == "127.0.0.1" &&
                uri.port in 1..65_535 &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null &&
                Regex("^/image/[a-fA-F0-9]{32}$").matches(uri.path.orEmpty())
        else -> false
    }
}.getOrDefault(false)

internal data class PreviewItem(
    val id: String,
    val kind: String,
    val contentKind: String,
    val title: String,
    val subtitle: String,
    val poster: String? = null,
    val backdrop: String? = null,
    val logo: String? = null,
    val genres: List<String> = emptyList(),
    val rating: String = ""
)

internal data class PreviewCatalog(
    val title: String,
    val items: List<PreviewItem>,
    val id: String = ""
)

private fun catalogItemFocusKey(catalogIdentity: String, item: PreviewItem): String =
    "catalog-item-$catalogIdentity-${item.kind}-${item.contentKind}-${item.id}"

internal data class HomeCustomizationRow(
    val id: String,
    val title: String,
    val hidden: Boolean,
    val order: Int
)

internal fun filterPreviewCatalogs(
    catalogs: List<PreviewCatalog>,
    category: String
): List<PreviewCatalog> {
    if (category == "all") return catalogs
    return catalogs.mapNotNull { catalog ->
        val filteredItems = catalog.items.filter { item ->
            when (category) {
                "movie" -> item.kind == "movie" && item.contentKind != "anime"
                "series" -> item.kind == "series" && item.contentKind != "anime"
                "anime" -> item.contentKind == "anime" || item.kind == "anime"
                else -> false
            }
        }
        filteredItems.takeIf { it.isNotEmpty() }?.let {
            catalog.copy(items = it)
        }
    }
}

internal data class ComposeStreamOption(
    val name: String,
    val title: String,
    val addon: String,
    val note: String,
    val playable: Boolean,
    val external: Boolean
)

internal data class ComposeStreamsData(
    val heading: String,
    val title: String,
    val retryLabel: String,
    val options: List<ComposeStreamOption>,
    val errorCount: Int,
    val message: String = "",
    val isBusy: Boolean = false
)

internal fun parseComposeStreams(payload: String): ComposeStreamsData {
    if (payload.isBlank() || payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
        return ComposeStreamsData("Fontes", "", "Buscar fontes novamente", emptyList(), 0)
    }
    return try {
        val root = org.json.JSONObject(payload)
        val heading = root.optString("heading", "Fontes").trim().take(80).ifBlank { "Fontes" }
        val title = root.optString("title", "").trim().take(160)
        val retryLabel = root.optString("retryLabel", "Buscar fontes novamente").trim().take(80)
        val errors = root.optInt("errorCount", 0).coerceIn(0, 100)
        val rows =
            root.optJSONArray("options")
                ?: return ComposeStreamsData(heading, title, retryLabel, emptyList(), errors)
        val options = buildList {
            for (index in 0 until minOf(rows.length(), CineHubComposeShellActivity.MAX_STREAMS)) {
                val item = rows.optJSONObject(index) ?: continue
                add(
                    ComposeStreamOption(
                        name = item.optString("name").trim().take(120).ifBlank { "Fonte" },
                        title = item.optString("title").trim().take(180),
                        addon = item.optString("addon").trim().take(80),
                        note = item.optString("note").trim().take(180),
                        playable = item.optBoolean("playable", false),
                        external = item.optBoolean("external", false)
                    )
                )
            }
        }
        ComposeStreamsData(
            heading,
            title,
            retryLabel,
            options,
            errors,
            root.optString("message", "").trim().take(240),
            root.optBoolean("isBusy", false)
        )
    } catch (_: Exception) {
        ComposeStreamsData("Fontes", "", "Buscar fontes novamente", emptyList(), 0)
    }
}

internal fun parsePreviewCatalogs(payload: String?): List<PreviewCatalog> {
    if (payload.isNullOrBlank() || payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
        return emptyList()
    }

    return try {
        val rows = org.json.JSONObject(payload).optJSONArray("rows") ?: return emptyList()
        buildList {
            for (rowIndex in 0 until minOf(rows.length(), CineHubComposeShellActivity.MAX_ROWS)) {
                val row = rows.optJSONObject(rowIndex) ?: continue
                val title = row.optString("title").trim().take(100)
                val rowId = row.optString("id").trim().take(256)
                val metas = row.optJSONArray("metas") ?: continue
                if (title.isBlank()) continue
                val items = buildList {
                    for (itemIndex in 0 until
                        minOf(metas.length(), CineHubComposeShellActivity.MAX_ITEMS_PER_ROW)) {
                        val meta = metas.optJSONObject(itemIndex) ?: continue
                        val name = meta.optString("name").trim().take(120)
                        val selection = ComposeDetailSelectionPolicy.normalize(
                            meta.optString("id"),
                            meta.optString("type"),
                            meta.optString("catalogKind")
                        ) ?: continue
                        if (name.isBlank()) continue
                        val release = meta.optString("releaseInfo").trim().take(40)
                        add(
                            PreviewItem(
                                id = selection.id,
                                kind = selection.kind,
                                contentKind = selection.contentKind,
                                title = name,
                                subtitle = listOf(
                                    release,
                                    selection.kind
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                poster = meta.optString("poster")
                                    .trim()
                                    .take(2_048)
                                    .takeIf(::isAllowedPosterUrl),
                                backdrop = meta.optString("background")
                                    .trim()
                                    .take(2_048)
                                    .takeIf(::isAllowedPosterUrl),
                                logo = meta.optString("logo")
                                    .trim()
                                    .take(2_048)
                                    .takeIf(::isAllowedPosterUrl),
                                genres = meta.optJSONArray("genres")?.let { values ->
                                    buildList {
                                        for (genreIndex in 0 until minOf(values.length(), 8)) {
                                            values.optString(genreIndex).trim().take(40)
                                                .takeIf(String::isNotBlank)?.let(::add)
                                        }
                                    }
                                }.orEmpty(),
                                rating = meta.optString("imdbRating").trim()
                                    .takeIf { value ->
                                        value.toDoubleOrNull()?.let { it in 0.0..10.0 } == true
                                    }
                                    ?.take(4).orEmpty()
                            )
                        )
                    }
                }
                if (items.isNotEmpty()) add(PreviewCatalog(title, items, rowId))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun ComposeShellFocusPolicy.Node.requester(
    featuredFocus: FocusRequester,
    catalogFocus: FocusRequester,
    closeFocus: FocusRequester
): FocusRequester = when (this) {
    ComposeShellFocusPolicy.Node.FEATURED -> featuredFocus
    ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE -> catalogFocus
    ComposeShellFocusPolicy.Node.CLOSE -> closeFocus
}

internal data class ComposeDetailEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int
)

internal data class ComposeDetailData(
    val id: String,
    val kind: String,
    val contentKind: String,
    val name: String,
    val description: String,
    val subtitle: String,
    val genres: List<String>,
    val episodes: List<ComposeDetailEpisode>
)

internal fun parseComposeDetail(payload: String?): ComposeDetailData? {
    if (payload.isNullOrBlank() ||
        payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS
    ) {
        return null
    }
    return try {
        val json = org.json.JSONObject(payload)
        val selection = ComposeDetailSelectionPolicy.normalize(
            json.optString("id"),
            json.optString("kind"),
            json.optString("contentKind")
        ) ?: return null
        val name = json.optString("name").trim().take(160)
        if (name.isBlank()) return null
        val genresJson = json.optJSONArray("genres")
        val genres = buildList {
            for (index in 0 until minOf(genresJson?.length() ?: 0, 12)) {
                val genre = genresJson?.optString(index)?.trim()?.take(48).orEmpty()
                if (genre.isNotBlank()) add(genre)
            }
        }
        val videos = json.optJSONArray("videos")
        val episodes = buildList {
            for (index in 0 until
                minOf(videos?.length() ?: 0, CineHubComposeShellActivity.MAX_DETAIL_EPISODES)) {
                val video = videos?.optJSONObject(index) ?: continue
                val episodeId = video.optString("id").trim().take(256)
                if (episodeId.isBlank()) continue
                val episodeTitle = video.optString("title").trim().take(160)
                add(
                    ComposeDetailEpisode(
                        id = episodeId,
                        title = episodeTitle.ifBlank { "Episódio ${index + 1}" },
                        season = video.optInt("season", 0).coerceAtLeast(0),
                        episode = video.optInt("episode", 0).coerceAtLeast(0)
                    )
                )
            }
        }
        val release = json.optString("releaseInfo").trim().take(80)
        val rating = json.optString("imdbRating").trim().take(24)
        ComposeDetailData(
            id = selection.id,
            kind = selection.kind,
            contentKind = selection.contentKind,
            name = name,
            description = json.optString("description").trim().take(1600),
            subtitle = listOf(release, rating.takeIf { it.isNotBlank() }?.let { "IMDb $it" })
                .filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
            genres = genres,
            episodes = episodes
        )
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun CineHubComposeSearchScreen(onSearch: (String) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { searchFocus.requestFocus() }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(
                horizontal = LocalCineHubAdaptiveLayout.current.horizontalInset,
                vertical = LocalCineHubAdaptiveLayout.current.verticalInset
            ),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Pesquisar",
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Button(onClick = onClose) { Text("Voltar") }
            }
            Text(
                "Busque em todos os catálogos instalados. " +
                    "A pesquisa é executada pelo backend Rust.",
                color = Color(0xFFCBD5E1),
                fontSize = 15.sp
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(200) },
                modifier = Modifier.fillMaxWidth().focusRequester(
                    searchFocus
                ).testTag("compose-search-input"),
                singleLine = true,
                label = { Text("Nome do filme, série ou anime") },
                placeholder = { Text("Digite sua pesquisa") }
            )
            Button(
                onClick = { onSearch(query) },
                modifier = Modifier.testTag("compose-search-submit"),
                enabled = query.isNotBlank()
            ) {
                Text("Pesquisar")
            }
        }
    }
}

@Composable
private fun CineHubComposeSearchResults(
    catalogs: List<PreviewCatalog>,
    onClose: () -> Unit,
    onSelect: (PreviewItem) -> Unit
) {
    val results =
        remember(catalogs) { catalogs.flatMap { it.items }.take(ComposeSearchPolicy.MAX_RESULTS) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalCineHubAdaptiveLayout.current.horizontalInset,
                end = LocalCineHubAdaptiveLayout.current.horizontalInset,
                top = LocalCineHubAdaptiveLayout.current.verticalInset,
                bottom = LocalCineHubAdaptiveLayout.current.bottomInset
            ),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            )
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Resultados da pesquisa",
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onClose) { Text("Voltar") }
                }
                Text(
                    if (results.isEmpty()) {
                        "Nenhum resultado encontrado."
                    } else {
                        results.size.toString() + " resultados disponíveis"
                    },
                    color = Color(0xFFCBD5E1),
                    fontSize = 14.sp
                )
            }
            itemsIndexed(results) { index, item ->
                Button(
                    onClick = { onSelect(item) },
                    modifier = Modifier.fillMaxWidth().testTag("compose-search-result-$index"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B2231))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(item.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                        if (item.subtitle.isNotBlank()) {
                            Text(item.subtitle, color = Color(0xFF9CA3AF), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

private fun parseComposeSettings(payload: String): ComposeSettingsState = try {
    val json = org.json.JSONObject(payload)
    ComposeSettingsPolicy.normalize(
        theme = json.optString("theme").takeIf { it.isNotBlank() },
        subtitleLanguage = json.optString("subtitleLanguage").takeIf { it.isNotBlank() },
        skipSegments = json.optBoolean("skipSegments", true),
        telemetryEnabled = json.optBoolean("telemetryEnabled", false),
        showTorrentStats = json.optBoolean("showTorrentStats", false)
    )
} catch (_: Exception) {
    ComposeSettingsPolicy.normalize(null, null, null, null)
}

@Composable
private fun CineHubComposeAddons(
    payload: String,
    onClose: () -> Unit,
    onAction: (String, String) -> Unit,
    onManualInstall: (String) -> Unit = { url -> onAction("install", url) },
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    val displayProfile = resolveCineHubDisplayProfile(windowSizeClass)
    val root = remember(payload) { runCatching { org.json.JSONObject(payload) }.getOrNull() }
    val installed = remember(root) { root?.optJSONArray("installed") ?: org.json.JSONArray() }
    val community = remember(root) { root?.optJSONArray("community") ?: org.json.JSONArray() }
    val statusMessage = root?.optString("message").orEmpty().take(240)
    var manualUrl by remember { mutableStateOf("") }
    var communityQuery by remember { mutableStateOf("") }
    val filteredCommunity = remember(payload, communityQuery) {
        (0 until community.length()).mapNotNull { index ->
            val entry = community.optJSONObject(index) ?: return@mapNotNull null
            val query = communityQuery.trim()
            if (query.isNotEmpty() &&
                !entry.optString("name").contains(query, ignoreCase = true) &&
                !entry.optString("description").contains(query, ignoreCase = true)
            ) {
                null
            } else {
                index
            }
        }
    }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalCineHubAdaptiveLayout.current.horizontalInset,
                end = LocalCineHubAdaptiveLayout.current.horizontalInset,
                top = LocalCineHubAdaptiveLayout.current.verticalInset,
                bottom = LocalCineHubAdaptiveLayout.current.bottomInset
            ),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            )
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Addons",
                        color = Color.White,
                        fontSize = displayProfile.headerTitleSp.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onClose,
                        modifier = Modifier.testTag("compose-addons-back")
                    ) { Text("Voltar") }
                }
                Text(
                    "A instalação e a validação são executadas pelo backend Rust.",
                    color = Color(0xFFCBD5E1)
                )
            }
            if (statusMessage.isNotBlank()) {
                item {
                    Text(
                        statusMessage,
                        color = Color(0xFFCBD5E1),
                        fontSize = 13.sp,
                        modifier = Modifier.testTag("compose-addons-status")
                    )
                }
            }
            item {
                Text(
                    "Instalados (${installed.length()})",
                    color = Color(0xFFB69CFF),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (installed.length() == 0) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = Color(0xFF20283A)
                        )
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(
                                LocalCineHubAdaptiveLayout.current.cardPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(
                                LocalCineHubAdaptiveLayout.current.itemSpacing
                            )
                        ) {
                            Text(
                                "Nenhum addon instalado.",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "O CineHub tenta configurar automaticamente os catálogos padrão " +
                                    "ao iniciar. " +
                                    "Se eles não aparecerem, confira sua conexão e use o " +
                                    "catálogo da comunidade " +
                                    "ou a instalação manual abaixo.",
                                color = Color(0xFFCBD5E1),
                                fontSize = 13.sp,
                                modifier = Modifier.testTag("compose-addons-onboarding")
                            )
                        }
                    }
                }
            }
            itemsIndexed((0 until installed.length()).toList()) { _, index ->
                val entry = installed.optJSONObject(index)
                val name = entry?.optString("name").orEmpty().ifBlank { "Addon" }
                val addonId = entry?.optString("id").orEmpty()
                val description = entry?.optString("description").orEmpty()
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF20283A))) {
                    Row(
                        Modifier.fillMaxWidth().padding(
                            LocalCineHubAdaptiveLayout.current.cardPadding
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(
                                LocalCineHubAdaptiveLayout.current.compactSpacing
                            )
                        ) {
                            Text(name, color = Color.White, fontWeight = FontWeight.Bold)
                            if (description.isNotBlank()) {
                                Text(
                                    description,
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 12.sp,
                                    maxLines = 2
                                )
                            }
                        }
                        Button(
                            onClick = {
                                onAction("remove", addonId)
                            },
                            enabled = addonId.isNotBlank(),
                            modifier = Modifier.testTag(
                                "compose-addon-remove-" + index
                            ),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF633344)
                            )
                        ) {
                            Text("Remover")
                        }
                    }
                }
            }
            item {
                Text(
                    "Catálogo da comunidade",
                    color = Color(0xFFB69CFF),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = communityQuery,
                    onValueChange = { communityQuery = it.take(80) },
                    modifier = Modifier.fillMaxWidth().testTag("compose-addon-search"),
                    label = { Text("Buscar addons") },
                    singleLine = true
                )
            }
            itemsIndexed(filteredCommunity) { _, index ->
                val entry = community.optJSONObject(index)
                val name = entry?.optString("name").orEmpty().ifBlank { "Addon" }
                val description = entry?.optString("description").orEmpty()
                val addonId = entry?.optString("id").orEmpty()
                val installedAddon = entry?.optBoolean("installed", false) == true
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF20283A))) {
                    Column(
                        Modifier.fillMaxWidth().padding(
                            LocalCineHubAdaptiveLayout.current.cardPadding
                        ),
                        verticalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        Text(name, color = Color.White, fontWeight = FontWeight.Bold)
                        if (description.isNotBlank()) {
                            Text(
                                description,
                                color = Color(0xFFCBD5E1),
                                fontSize = 12.sp
                            )
                        }
                        Button(
                            onClick = { onAction("install", addonId) },
                            enabled = addonId.isNotBlank() && !installedAddon,
                            modifier = Modifier.testTag("compose-addon-community-install-" + index)
                        ) { Text(if (installedAddon) "Instalado" else "Instalar") }
                    }
                }
            }
            item {
                Text(
                    "Instalação manual",
                    color = Color(0xFFB69CFF),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(value = manualUrl, onValueChange = {
                    manualUrl = it.take(2_048)
                }, modifier = Modifier.fillMaxWidth().testTag("compose-addon-url"), label = {
                    Text("URL do manifest.json ou stremio://")
                }, singleLine = true)
                Button(
                    onClick = {
                        onManualInstall(manualUrl.trim())
                    },
                    enabled =
                    manualUrl.trim().startsWith("https://") ||
                        manualUrl.trim().startsWith("http://") ||
                        manualUrl.trim().startsWith("stremio://"),
                    modifier = Modifier.testTag(
                        "compose-addon-install"
                    )
                ) {
                    Text("Instalar addon")
                }
            }
        }
    }
}

@Composable
internal fun CineHubComposeTelemetryConsent(
    onDecision: (Boolean) -> Unit,
    message: String = "",
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    val displayProfile = resolveCineHubDisplayProfile(windowSizeClass)
    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF090B12)) {
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = LocalCineHubAdaptiveLayout.current.horizontalInset,
                    vertical = LocalCineHubAdaptiveLayout.current.verticalInset
                ),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            ),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                "Ajude a melhorar o CineHub",
                color = Color.White,
                fontSize = displayProfile.headerTitleSp.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Você permite o envio de diagnósticos técnicos para ajudar a identificar erros " +
                    "e melhorar o aplicativo?",
                color = Color(0xFFCBD5E1),
                fontSize = displayProfile.catalogTitleSp.sp
            )
            if (message.isNotBlank()) {
                Text(
                    message.take(240),
                    color = Color(0xFFFCA5A5),
                    fontSize = 14.sp,
                    modifier = Modifier.testTag("compose-telemetry-consent-status")
                )
            }
            Text(
                "A participação é opcional e fica desativada por padrão. São enviados somente " +
                    "categorias técnicas de erros, versão do app quando disponível e plataforma. " +
                    "Não enviamos títulos assistidos, histórico, addons, URLs, magnets, " +
                    "arquivos, mensagens brutas ou seu endereço IP para o GitHub.",
                color = Color(0xFFCBD5E1),
                fontSize = 14.sp
            )
            Text(
                "Para limitar abusos, o serviço recebe o endereço de rede da conexão, calcula " +
                    "um hash temporário e mantém essa chave no Cloudflare KV por até 2 minutos. " +
                    "A infraestrutura da Cloudflare também pode processar metadados de conexão. " +
                    "O hash não é incluído nas Issues. O envio pode consumir dados móveis. " +
                    "Você pode mudar sua escolha em Configurações → Dados e privacidade.",
                color = Color(0xFF9CA3AF),
                fontSize = if (displayProfile.widthClass == CineHubWidthClass.COMPACT) {
                    12.sp
                } else {
                    13.sp
                }
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(
                    LocalCineHubAdaptiveLayout.current.itemSpacing
                )
            ) {
                Button(
                    onClick = { onDecision(false) },
                    modifier = Modifier.testTag("compose-telemetry-consent-deny")
                ) { Text("Não permitir") }
                Button(
                    onClick = { onDecision(true) },
                    modifier = Modifier.testTag("compose-telemetry-consent-allow")
                ) { Text("Permitir") }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.dpadFocusTrace(target: String, selectedState: Boolean? = null): Modifier {
    var isFocused by remember(target) { mutableStateOf(false) }
    return this
        .onFocusChanged { state ->
            isFocused = state.isFocused
            Log.d(
                "CineHubFocusDiag",
                "settings focus target=$target focused=${state.isFocused}"
            )
        }
        .testTag(if (isFocused) "cinehub-focus-$target" else "cinehub-target-$target")
        .semantics {
            selectedState?.let { this.selected = it }
        }
}

/**
 * Handles horizontal (Left & Right) D-Pad Keys and consumes the event(s) so that the focus doesn't
 * accidentally move to another element.
 */
fun Modifier.handleDPadKeyEvents(
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    onEnter: (() -> Unit)? = null
) = onPreviewKeyEvent {
    fun onActionUp(block: () -> Unit) {
        if (it.nativeKeyEvent.action == KeyEvent.ACTION_UP) block()
    }

    when (it.nativeKeyEvent.keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT -> {
            onLeft?.apply {
                onActionUp(::invoke)
                return@onPreviewKeyEvent true
            }
        }

        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT -> {
            onRight?.apply {
                onActionUp(::invoke)
                return@onPreviewKeyEvent true
            }
        }

        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
            onEnter?.apply {
                onActionUp(::invoke)
                return@onPreviewKeyEvent true
            }
        }
    }

    false
}

/**
 * Handles all D-Pad Keys.
 */
fun Modifier.handleDPadKeyEvents(
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    onEnter: (() -> Unit)? = null
) = onKeyEvent {
    if (it.nativeKeyEvent.action == KeyEvent.ACTION_UP) {
        when (it.nativeKeyEvent.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_LEFT -> {
                onLeft?.invoke().also { return@onKeyEvent true }
            }

            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_RIGHT -> {
                onRight?.invoke().also { return@onKeyEvent true }
            }

            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_UP -> {
                onUp?.invoke().also { return@onKeyEvent true }
            }

            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_SYSTEM_NAVIGATION_DOWN -> {
                onDown?.invoke().also { return@onKeyEvent true }
            }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                onEnter?.invoke().also { return@onKeyEvent true }
            }
        }
    }
    false
}

/**
 * Declares the preferred spatial destination for each D-pad direction.
 *
 * Compose's focus system already moves focus on the directional key event.
 * Do not issue a second request from ACTION_UP: that would advance twice for
 * one physical press and leave the expected destination without focus.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.dpadRoute(
    up: FocusRequester? = null,
    down: FocusRequester? = null,
    left: FocusRequester? = null,
    right: FocusRequester? = null
): Modifier = focusProperties {
    up?.let { this.up = it }
    down?.let { this.down = it }
    left?.let { this.left = it }
    right?.let { this.right = it }
}

/**
 * Records D-pad delivery without consuming the event or changing focus behavior.
 * This lets instrumented tests distinguish a missing key event from a failed route.
 */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.dpadInputTrace(source: String): Modifier = onPreviewKeyEvent { event ->
    val nativeEvent = event.nativeKeyEvent
    when (nativeEvent.keyCode) {
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
            Log.i(
                "CineHubFocusDiag",
                "tv dpad source=$source key=${nativeEvent.keyCode} " +
                    "action=${nativeEvent.action}"
            )
        }
    }
    false
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CineHubSettingsButton(
    isGoogleTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    if (isGoogleTv) {
        TvButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            content = content
        )
    } else {
        Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            content = content
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun CineHubComposeSettings(
    payload: String,
    onClose: () -> Unit,
    onSave: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onExportDiagnostics: () -> Unit,
    onTorrentStatsRefresh: () -> Unit,
    onUpdaterAction: (String, String) -> Unit = { _, _ -> },
    isGoogleTv: Boolean = false,
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    val displayProfile = if (isGoogleTv) {
        null
    } else {
        resolveCineHubDisplayProfile(windowSizeClass)
    }
    val initial = remember(payload) { parseComposeSettings(payload) }
    var theme by remember { mutableStateOf(initial.theme) }
    var subtitleLanguage by remember { mutableStateOf(initial.subtitleLanguage) }
    var skipSegments by remember { mutableStateOf(initial.skipSegments) }
    var telemetryEnabled by remember { mutableStateOf(initial.telemetryEnabled) }
    var showTorrentStats by remember { mutableStateOf(initial.showTorrentStats) }
    var advancedExpanded by remember { mutableStateOf(false) }
    var showUpdateConfirmation by remember { mutableStateOf(false) }
    var updateDialogWasOpen by remember { mutableStateOf(false) }
    val initialFocusRequester = remember { FocusRequester() }
    val themeFocusRequester = remember { FocusRequester() }
    val subtitleFocusRequester = remember { FocusRequester() }
    val skipFocusRequester = remember { FocusRequester() }
    val consentFocusRequester = remember { FocusRequester() }
    val torrentFocusRequester = remember { FocusRequester() }
    val torrentRefreshFocusRequester = remember { FocusRequester() }
    val advancedFocusRequester = remember { FocusRequester() }
    val libraryFocusRequester = remember { FocusRequester() }
    val exportFocusRequester = remember { FocusRequester() }
    val updaterCheckFocusRequester = remember { FocusRequester() }
    val stableChannelFocusRequester = remember { FocusRequester() }
    val betaChannelFocusRequester = remember { FocusRequester() }
    val updaterNotificationsFocusRequester = remember { FocusRequester() }
    val updaterPermissionFocusRequester = remember { FocusRequester() }
    val updaterSignatureFocusRequester = remember { FocusRequester() }
    val updaterCopyFocusRequester = remember { FocusRequester() }
    val saveFocusRequester = remember { FocusRequester() }
    val inputModeManager = LocalInputModeManager.current
    val composeHostView = LocalView.current
    LaunchedEffect(showUpdateConfirmation) {
        if (showUpdateConfirmation) {
            updateDialogWasOpen = true
        } else if (updateDialogWasOpen) {
            // Aguarde o AlertDialog sair da composição antes de devolver o foco.
            composeHostView.post {
                if (composeHostView.isAttachedToWindow) {
                    val failure = runCatching {
                        inputModeManager.requestInputMode(InputMode.Keyboard)
                        updaterCheckFocusRequester.requestFocus()
                    }.exceptionOrNull()
                    Log.i(
                        "CineHubFocusDiag",
                        "settings updater focus_restore requested=${failure == null} " +
                            "windowFocus=${composeHostView.hasWindowFocus()} " +
                            "error=${failure?.javaClass?.simpleName ?: "none"}"
                    )
                }
            }
            updateDialogWasOpen = false
        }
    }
    var initialFocusTargetReady by remember { mutableStateOf(false) }
    var initialFocusRequestSubmitted by remember { mutableStateOf(false) }
    var initialFocusObserved by remember { mutableStateOf(false) }

    // onGloballyPositioned informa que o botão foi medido, mas não garante que
    // a árvore de foco já esteja pronta para receber a solicitação. Faça poucas
    // tentativas em frames consecutivos; pare imediatamente quando onFocusChanged
    // confirmar a aquisição, para nunca roubar foco durante navegação D-pad.
    LaunchedEffect(initialFocusTargetReady) {
        if (initialFocusTargetReady) {
            for (attempt in 0 until 8) {
                withFrameNanos { }
                if (initialFocusObserved) break
                if (composeHostView.isAttachedToWindow) {
                    runCatching {
                        inputModeManager.requestInputMode(InputMode.Keyboard)
                        initialFocusRequestSubmitted = true
                        initialFocusRequester.requestFocus()
                    }.onFailure { error ->
                        initialFocusRequestSubmitted = false
                        Log.w(
                            "CineHubFocusDiag",
                            "settings initialFocus retry failed attempt=${attempt + 1} " +
                                "error=${error.javaClass.simpleName}",
                            error
                        )
                    }
                }
            }
        }
    }

    // O FocusRequester.requestFocus() retorna Unit: a conclusão da chamada
    // confirma somente que a solicitação foi enviada. A aquisição real é
    // confirmada exclusivamente pelo onFocusChanged do botão Voltar.
    //
    // Um único listener coordena a tentativa inicial e a recuperação da janela.
    // Isso evita duas solicitações concorrentes (LaunchedEffect + listener) e
    // impede que o callback de janela roube o foco após a primeira aquisição.
    DisposableEffect(
        composeHostView,
        initialFocusRequester,
        initialFocusTargetReady,
        initialFocusObserved
    ) {
        if (!initialFocusTargetReady || initialFocusObserved) {
            onDispose {}
        } else {
            fun requestInitialFocusIfNeeded(trigger: String) {
                composeHostView.post {
                    if (
                        initialFocusObserved ||
                        initialFocusRequestSubmitted ||
                        !initialFocusTargetReady ||
                        !composeHostView.isAttachedToWindow
                    ) {
                        return@post
                    }

                    // Marque antes de solicitar para que callbacks já enfileirados
                    // não disparem uma segunda solicitação no mesmo ciclo da janela.
                    initialFocusRequestSubmitted = true
                    val requestFailure = runCatching {
                        inputModeManager.requestInputMode(InputMode.Keyboard)
                        initialFocusRequester.requestFocus()
                    }.exceptionOrNull()

                    if (requestFailure != null) {
                        initialFocusRequestSubmitted = false
                        Log.w(
                            "CineHubFocusDiag",
                            "settings initialFocus requestSubmitted=false trigger=$trigger " +
                                "observed=$initialFocusObserved " +
                                "error=${requestFailure.javaClass.simpleName}",
                            requestFailure
                        )
                    } else {
                        Log.i(
                            "CineHubFocusDiag",
                            "settings initialFocus requestSubmitted=true trigger=$trigger " +
                                "observed=$initialFocusObserved"
                        )
                    }
                }
            }

            val observer = composeHostView.viewTreeObserver
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) {
                    if (!initialFocusObserved) {
                        // Uma tentativa feita durante o layout pode ter ocorrido
                        // antes de a janela ganhar foco. Reenvie ao retornar.
                        initialFocusRequestSubmitted = false
                    }
                    requestInitialFocusIfNeeded("window_regained")
                } else if (!initialFocusObserved) {
                    // Se a janela perder foco antes da aquisição, permita uma
                    // nova tentativa quando o usuário retornar ao aplicativo.
                    initialFocusRequestSubmitted = false
                }
            }
            observer.addOnWindowFocusChangeListener(focusListener)

            onDispose {
                if (observer.isAlive) {
                    observer.removeOnWindowFocusChangeListener(focusListener)
                }
            }
        }
    }
    val updater = remember(payload) { runCatching { org.json.JSONObject(payload) }.getOrNull() }
    val torrentStats = updater?.optJSONObject("torrentStats")
    val updateChannel = updater?.optString("updateChannel", "stable") ?: "stable"
    val updateStatus = updater?.optString("updateStatus").orEmpty()
    val updateNotes = updater?.optString("updateNotes").orEmpty()
    val updateDiagnostic = updater?.optString("updateDiagnostic").orEmpty()
    val updateAvailable = updater?.optBoolean("updateAvailable", false) == true
    val updatePermissionRequired = updater?.optBoolean("updatePermissionRequired", false) == true
    val updateBusy = updater?.optBoolean("updateBusy", false) == true
    val updateDownloading = updater?.optBoolean("updateDownloading", false) == true
    val updateProgress = updater?.optJSONObject("updateProgress")
    val updateProgressPercent = updateProgress?.optInt("percent", -1) ?: -1
    val updateDownloadedBytes = updateProgress?.optLong("downloadedBytes", 0L) ?: 0L
    val updateTotalBytes = updateProgress?.optLong("totalBytes", 0L) ?: 0L
    val updateProgressPhase = updateProgress?.optString("phase", "download") ?: "download"
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            // A coluna eager mantém todos os alvos DPAD compostos; a rolagem
            // preserva o acesso aos controles sem depender de itens lazy.
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = LocalCineHubAdaptiveLayout.current.horizontalInset,
                        end = LocalCineHubAdaptiveLayout.current.horizontalInset,
                        top = LocalCineHubAdaptiveLayout.current.verticalInset,
                        bottom = LocalCineHubAdaptiveLayout.current.bottomInset
                    )
                )
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            )
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Configurações",
                        color = Color.White,
                        fontSize = (displayProfile?.headerTitleSp ?: 28).sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    CineHubSettingsButton(
                        isGoogleTv = isGoogleTv,
                        onClick = onClose,
                        modifier = Modifier
                            .testTag("compose-settings-back")
                            .focusRequester(initialFocusRequester)
                            .dpadFocusTrace("back")
                            .onFocusChanged { state ->
                                if (state.isFocused) {
                                    initialFocusObserved = true
                                    initialFocusRequestSubmitted = false
                                }
                                Log.i(
                                    "CineHubFocusDiag",
                                    "settings back onFocusChanged isFocused=${state.isFocused} " +
                                        "hasFocus=${state.hasFocus} " +
                                        "targetReady=$initialFocusTargetReady " +
                                        "requestSubmitted=$initialFocusRequestSubmitted " +
                                        "focusObserved=$initialFocusObserved"
                                )
                            }
                            .dpadRoute(down = themeFocusRequester)
                            .onGloballyPositioned {
                                initialFocusTargetReady = true
                                Log.i(
                                    "CineHubFocusDiag",
                                    "settings back positioned " +
                                        "size=${it.size.width}x${it.size.height} " +
                                        "attached=${composeHostView.isAttachedToWindow} " +
                                        "windowFocus=${composeHostView.hasWindowFocus()} " +
                                        "hostViewFocus=${composeHostView.hasFocus()} " +
                                        "requestSubmitted=$initialFocusRequestSubmitted " +
                                        "focusObserved=$initialFocusObserved"
                                )
                            }
                    ) { Text("Voltar") }
                }
            }
            val settingsMessage = updater?.optString("message").orEmpty().take(240)
            if (settingsMessage.isNotBlank()) {
                Column {
                    Text(
                        settingsMessage,
                        color = Color(0xFFCBD5E1),
                        fontSize = 13.sp,
                        modifier = Modifier.testTag("compose-settings-status")
                    )
                }
            }
            Column {
                Text(
                    "Aparência · Tema",
                    color = Color(0xFF8B5CF6),
                    fontSize = (displayProfile?.catalogTitleSp ?: 18).sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(
                        LocalCineHubAdaptiveLayout.current.itemSpacing
                    )
                ) {
                    listOf(
                        "system" to "Automático",
                        "dark" to "Escuro",
                        "light" to "Claro"
                    ).forEach { option ->
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { theme = option.first },
                            modifier = Modifier
                                .then(
                                    if (option.first == "system") {
                                        Modifier.focusRequester(
                                            themeFocusRequester
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .dpadRoute(down = subtitleFocusRequester)
                                .dpadFocusTrace("theme")
                        ) { Text((if (theme == option.first) "✓ " else "") + option.second) }
                    }
                }
            }
            Column {
                Text(
                    "Reprodução · Idioma das legendas",
                    color = Color(0xFF8B5CF6),
                    fontSize = (displayProfile?.catalogTitleSp ?: 18).sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(
                        LocalCineHubAdaptiveLayout.current.itemSpacing
                    )
                ) {
                    listOf(
                        "pt" to "Português",
                        "en" to "Inglês",
                        "off" to "Desativadas"
                    ).forEach { option ->
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { subtitleLanguage = option.first },
                            modifier = Modifier
                                .then(
                                    if (option.first == "pt") {
                                        Modifier.focusRequester(
                                            subtitleFocusRequester
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .dpadRoute(up = themeFocusRequester, down = skipFocusRequester)
                                .dpadFocusTrace("subtitle")
                        ) {
                            Text(
                                (if (subtitleLanguage == option.first) "✓ " else "") + option.second
                            )
                        }
                    }
                }
                CineHubSettingsButton(
                    isGoogleTv = isGoogleTv,
                    onClick = { skipSegments = !skipSegments },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(skipFocusRequester)
                        .dpadRoute(up = subtitleFocusRequester, down = consentFocusRequester)
                        .dpadFocusTrace("skip")
                ) {
                    Text(
                        "Pular abertura e créditos: " + if (skipSegments) "Ligado" else "Desligado"
                    )
                }
            }
            Column {
                Text(
                    "Dados e privacidade",
                    color = Color(0xFF8B5CF6),
                    fontSize = (displayProfile?.catalogTitleSp ?: 18).sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "O envio de diagnósticos é opcional e desativado por padrão.",
                    color = Color(0xFFCBD5E1)
                )
                CineHubSettingsButton(
                    isGoogleTv = isGoogleTv,
                    onClick = { telemetryEnabled = !telemetryEnabled },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(consentFocusRequester)
                        .dpadRoute(up = skipFocusRequester, down = torrentFocusRequester)
                        // O estado ligado/desligado já é exposto pelo texto do botão.
                        // Não sobrescreva o contentDescription de dpadFocusTrace:
                        // o teste e a acessibilidade precisam observar o foco real.
                        .dpadFocusTrace("consent")
                        .testTag("compose-settings-telemetry-consent")
                ) {
                    Text(
                        "Compartilhar diagnósticos técnicos: " +
                            if (telemetryEnabled) "Ligado" else "Desligado"
                    )
                }
            }
            Column {
                Text(
                    "Rede e torrent",
                    color = Color(0xFF8B5CF6),
                    fontSize = (displayProfile?.catalogTitleSp ?: 18).sp,
                    fontWeight = FontWeight.Bold
                )
                CineHubSettingsButton(
                    isGoogleTv = isGoogleTv,
                    onClick = { showTorrentStats = !showTorrentStats },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(torrentFocusRequester)
                        .dpadFocusTrace("torrent")
                        .dpadRoute(
                            up = consentFocusRequester,
                            down = if (showTorrentStats) {
                                torrentRefreshFocusRequester
                            } else {
                                advancedFocusRequester
                            }
                        )
                ) {
                    Text(
                        "Estatísticas de rede do torrent: " +
                            if (showTorrentStats) "Ligado" else "Desligado"
                    )
                }
                Text(
                    "As estatísticas são consultadas somente enquanto esta opção está ligada.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 12.sp
                )
            }
            if (showTorrentStats) {
                Column {
                    Text(
                        "Atividade do torrent",
                        color = Color(0xFFCBD5E1),
                        fontWeight = FontWeight.SemiBold
                    )
                    when {
                        torrentStats == null -> Text(
                            "Toque em Atualizar para consultar o estado do torrent.",
                            color = Color(0xFF9CA3AF),
                            fontSize = 12.sp
                        )
                        !torrentStats.optBoolean("active", false) -> Text(
                            torrentStats.optString(
                                "error"
                            ).ifBlank { "Nenhum torrent ativo no momento." },
                            color = Color(0xFF9CA3AF),
                            fontSize = 12.sp
                        )
                        else -> {
                            Text(
                                "Download: ${torrentStats.optString(
                                    "download"
                                )} · Upload: ${torrentStats.optString("upload")}",
                                color = Color.White,
                                fontSize = 14.sp
                            )
                            Text(
                                "Peers: ${torrentStats.optInt(
                                    "peers"
                                )} conectados · ${torrentStats.optInt("peersSeen")} descobertos",
                                color = Color(0xFFCBD5E1),
                                fontSize = 12.sp
                            )
                            Text(
                                "Baixado: ${torrentStats.optString(
                                    "downloaded"
                                )} / ${torrentStats.optString(
                                    "total"
                                )} · ${torrentStats.optString("state")}",
                                color = Color(0xFFCBD5E1),
                                fontSize = 12.sp
                            )
                            if (torrentStats.optString("error").isNotBlank()) {
                                Text(
                                    torrentStats.optString("error").take(160),
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    CineHubSettingsButton(
                        isGoogleTv = isGoogleTv,
                        onClick = onTorrentStatsRefresh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(torrentRefreshFocusRequester)
                            .dpadRoute(up = torrentFocusRequester, down = advancedFocusRequester)
                            .testTag("compose-torrent-stats-refresh")
                    ) {
                        Text("Atualizar estatísticas")
                    }
                }
            }
            Column {
                CineHubSettingsButton(
                    isGoogleTv = isGoogleTv,
                    onClick = { advancedExpanded = !advancedExpanded },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(advancedFocusRequester)
                        .dpadFocusTrace("advanced")
                        .dpadRoute(
                            up = if (showTorrentStats) {
                                torrentRefreshFocusRequester
                            } else {
                                torrentFocusRequester
                            },
                            down = if (advancedExpanded) {
                                libraryFocusRequester
                            } else if (updater?.has("updateChannel") == true && !updateBusy) {
                                stableChannelFocusRequester
                            } else {
                                saveFocusRequester
                            }
                        )
                        .testTag("compose-settings-advanced")
                ) {
                    Text(if (advancedExpanded) "Ocultar opções avançadas" else "Mais configurações")
                }
            }
            if (advancedExpanded) {
                Column {
                    Text(
                        "Dados, privacidade e suporte",
                        color = Color(0xFF8B5CF6),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "O estado da biblioteca, o progresso e as preferências permanecem locais " +
                            "neste aparelho. O consentimento de diagnósticos é opcional; quando " +
                            "autorizado, são enviados apenas campos técnicos permitidos. " +
                            "Títulos assistidos, histórico, addons, URLs de mídia, magnets, " +
                            "tokens, arquivos e mensagens brutas não são enviados.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 13.sp
                    )
                    Text(
                        "Para proteção contra abuso, o endpoint pode receber " +
                            "metadados de conexão " +
                            "para gerar um hash temporário de rede, mantido no Cloudflare KV por " +
                            "até 2 minutos. Esse hash não é incluído nas Issues. O envio pode " +
                            "consumir dados móveis.",
                        color = Color(0xFF9CA3AF),
                        fontSize = 12.sp
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = onOpenLibrary,
                            modifier = Modifier
                                .focusRequester(libraryFocusRequester)
                                .dpadFocusTrace("library")
                                .dpadRoute(up = advancedFocusRequester, down = exportFocusRequester)
                                .testTag("compose-settings-open-library")
                        ) {
                            Text("Abrir biblioteca")
                        }
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = onExportDiagnostics,
                            modifier = Modifier
                                .focusRequester(exportFocusRequester)
                                .dpadFocusTrace("export")
                                .dpadRoute(
                                    up = libraryFocusRequester,
                                    down = if (updater?.has("updateChannel") == true &&
                                        !updateBusy
                                    ) {
                                        stableChannelFocusRequester
                                    } else {
                                        saveFocusRequester
                                    }
                                )
                                .testTag("compose-settings-export-diagnostics")
                        ) {
                            Text("Exportar diagnóstico")
                        }
                    }
                }
            }
            if (updater?.has("updateChannel") == true) {
                Column {
                    Text(
                        "Atualizações do CineHub",
                        color = Color(0xFF8B5CF6),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "A instalação só começa após sua confirmação e sempre usa o instalador " +
                            "oficial do Android.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { onUpdaterAction("channel", "stable") },
                            enabled = !updateBusy,
                            modifier = Modifier
                                .focusRequester(stableChannelFocusRequester)
                                .dpadFocusTrace(
                                    "update-channel-stable",
                                    selectedState = updateChannel == "stable"
                                )
                                .dpadRoute(
                                    up = if (advancedExpanded) {
                                        exportFocusRequester
                                    } else {
                                        advancedFocusRequester
                                    },
                                    down = updaterCheckFocusRequester,
                                    right = betaChannelFocusRequester
                                )
                                .testTag("compose-update-channel-stable")
                        ) {
                            TvText((if (updateChannel == "stable") "✓ " else "") + "Estável")
                        }
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { onUpdaterAction("channel", "beta") },
                            enabled = !updateBusy,
                            modifier = Modifier
                                .focusRequester(betaChannelFocusRequester)
                                .dpadFocusTrace(
                                    "update-channel-beta",
                                    selectedState = updateChannel == "beta"
                                )
                                .dpadRoute(
                                    left = stableChannelFocusRequester,
                                    down = updaterCheckFocusRequester
                                )
                                .testTag("compose-update-channel-beta")
                        ) {
                            TvText((if (updateChannel == "beta") "✓ " else "") + "Beta")
                        }
                    }
                    Text(
                        updateStatus.ifBlank {
                            "Toque em Verificar para consultar atualizações."
                        },
                        color = Color(0xFFCBD5E1),
                        fontSize = 13.sp
                    )
                    if (updateNotes.isNotBlank()) {
                        Text("Novidades: $updateNotes", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                    }
                    if (updateDownloading) {
                        val progressLabel = when (updateProgressPhase) {
                            "verify" -> "Download concluído · verificando integridade e assinatura"
                            "ready" -> "APK verificado · preparando instalador"
                            else -> if (updateProgressPercent >= 0) {
                                "Baixando APK · $updateProgressPercent%"
                            } else {
                                "Conectando para baixar o APK…"
                            }
                        }
                        Text(progressLabel, color = Color(0xFFCBD5E1), fontSize = 12.sp)
                        if (updateProgressPercent >= 0 && updateProgressPhase == "download") {
                            LinearProgressIndicator(
                                progress = updateProgressPercent.coerceIn(0, 100) / 100f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("compose-update-download-progress")
                            )
                            val downloadedMb = updateDownloadedBytes / (1024L * 1024L)
                            val totalMb = updateTotalBytes / (1024L * 1024L)
                            Text(
                                "$downloadedMb MB de $totalMb MB",
                                color = Color(0xFF9CA3AF),
                                fontSize = 11.sp
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("compose-update-download-progress")
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = {
                                if (updateAvailable) {
                                    showUpdateConfirmation = true
                                } else {
                                    onUpdaterAction("check", "none")
                                }
                            },
                            enabled = !updateBusy,
                            modifier = Modifier
                                .focusRequester(updaterCheckFocusRequester)
                                .dpadFocusTrace("updater")
                                .dpadRoute(
                                    up = if (advancedExpanded) {
                                        exportFocusRequester
                                    } else {
                                        betaChannelFocusRequester
                                    },
                                    down = updaterNotificationsFocusRequester
                                )
                                .testTag("compose-updater-check")
                        ) {
                            Text(
                                if (updateBusy) {
                                    "Aguarde…"
                                } else if (updateAvailable) {
                                    "Atualizar"
                                } else {
                                    "Verificar"
                                }
                            )
                        }
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { onUpdaterAction("notifications", "none") },
                            enabled = !updateBusy,
                            modifier = Modifier
                                .focusRequester(updaterNotificationsFocusRequester)
                                .dpadRoute(
                                    up = updaterCheckFocusRequester,
                                    down = if (updatePermissionRequired) {
                                        updaterPermissionFocusRequester
                                    } else {
                                        updaterSignatureFocusRequester
                                    }
                                )
                                .testTag("compose-updater-notifications")
                        ) { Text("Notificações") }
                    }
                    if (updatePermissionRequired) {
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { onUpdaterAction("permission", "none") },
                            enabled = !updateBusy,
                            modifier = Modifier
                                .focusRequester(updaterPermissionFocusRequester)
                                .dpadRoute(
                                    up = updaterNotificationsFocusRequester,
                                    down = updaterSignatureFocusRequester
                                )
                                .testTag("compose-updater-permission")
                        ) { Text("Permitir instalação") }
                        Text(
                            "Libere a permissão de instalação nas configurações do Android " +
                                "e retorne ao CineHub.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        "Diagnóstico da assinatura",
                        color = Color(0xFFCBD5E1),
                        fontWeight = FontWeight.SemiBold
                    )
                    if (updateDiagnostic.isNotBlank()) {
                        Text(
                            updateDiagnostic.take(1_800),
                            color = Color(0xFF9CA3AF),
                            fontSize = 11.sp
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { onUpdaterAction("signature", "none") },
                            enabled = !updateBusy,
                            modifier = Modifier
                                .focusRequester(updaterSignatureFocusRequester)
                                .dpadRoute(
                                    up = if (updatePermissionRequired) {
                                        updaterPermissionFocusRequester
                                    } else {
                                        updaterNotificationsFocusRequester
                                    },
                                    down = if (updateDiagnostic.isNotBlank()) {
                                        updaterCopyFocusRequester
                                    } else {
                                        saveFocusRequester
                                    }
                                )
                        ) { Text("Consultar") }
                        CineHubSettingsButton(
                            isGoogleTv = isGoogleTv,
                            onClick = { onUpdaterAction("copy_signature", "none") },
                            enabled = !updateBusy && updateDiagnostic.isNotBlank(),
                            modifier = Modifier
                                .focusRequester(updaterCopyFocusRequester)
                                .dpadRoute(
                                    up = updaterSignatureFocusRequester,
                                    down = saveFocusRequester
                                )
                        ) { Text("Copiar") }
                    }
                }
            }
            Column {
                CineHubSettingsButton(
                    isGoogleTv = isGoogleTv,
                    onClick = {
                        onSave(
                            org.json.JSONObject()
                                .put("theme", theme)
                                .put("subtitleLanguage", subtitleLanguage)
                                .put("skipSegments", skipSegments)
                                .put("telemetryEnabled", telemetryEnabled)
                                .put("showTorrentStats", showTorrentStats)
                                .toString()
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(saveFocusRequester)
                        .dpadFocusTrace("save")
                        .dpadRoute(
                            up = when {
                                updater?.has("updateChannel") == true &&
                                    !updateBusy &&
                                    updateDiagnostic.isNotBlank() -> updaterCopyFocusRequester
                                updater?.has(
                                    "updateChannel"
                                ) == true &&
                                    !updateBusy -> updaterSignatureFocusRequester
                                advancedExpanded -> exportFocusRequester
                                else -> advancedFocusRequester
                            }
                        )
                        .testTag("compose-settings-save")
                ) {
                    Text("Salvar configurações")
                }
            }
        }
    }
    if (showUpdateConfirmation) {
        AlertDialog(
            onDismissRequest = { showUpdateConfirmation = false },
            title = { Text("Confirmar atualização") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(
                        LocalCineHubAdaptiveLayout.current.itemSpacing
                    )
                ) {
                    Text(updateStatus.ifBlank { "Uma nova versão do CineHub está disponível." })
                    if (updateNotes.isNotBlank()) {
                        Text(
                            updateNotes,
                            modifier = Modifier.testTag("compose-updater-confirm-notes")
                        )
                    }
                    Text(
                        "O download e a preparação do APK só começam após sua confirmação. " +
                            "O instalador oficial do Android ainda poderá solicitar " +
                            "confirmação final."
                    )
                }
            },
            confirmButton = {
                CineHubSettingsButton(
                    isGoogleTv = isGoogleTv,
                    onClick = {
                        showUpdateConfirmation = false
                        onUpdaterAction("install", "none")
                    },
                    modifier = Modifier.testTag("compose-updater-confirm-install")
                ) { Text("Baixar e preparar") }
            },
            dismissButton = {
                CineHubSettingsButton(
                    isGoogleTv = isGoogleTv,
                    onClick = { showUpdateConfirmation = false },
                    modifier = Modifier.testTag("compose-updater-cancel-install")
                ) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun CineHubComposeLibrary(
    catalogs: List<PreviewCatalog>,
    onClose: () -> Unit,
    onSelect: (PreviewItem) -> Unit,
    onRemove: (String) -> Unit,
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    val displayProfile = resolveCineHubDisplayProfile(windowSizeClass)
    val items = remember(catalogs) { catalogs.flatMap { it.items }.take(216) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalCineHubAdaptiveLayout.current.horizontalInset,
                end = LocalCineHubAdaptiveLayout.current.horizontalInset,
                top = LocalCineHubAdaptiveLayout.current.verticalInset,
                bottom = LocalCineHubAdaptiveLayout.current.bottomInset
            ),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            )
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Biblioteca",
                        color = Color.White,
                        fontSize = displayProfile.headerTitleSp.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onClose) { Text("Voltar") }
                }
                Text(
                    if (items.isEmpty()) {
                        "Sua biblioteca está vazia."
                    } else {
                        items.size.toString() + " títulos salvos neste aparelho"
                    },
                    color = Color(0xFFCBD5E1),
                    fontSize = 14.sp
                )
            }
            itemsIndexed(items) { index, item ->
                Row(
                    modifier = Modifier.fillMaxWidth().background(
                        Color(0xFF1B2231),
                        RoundedCornerShape(LocalCineHubAdaptiveLayout.current.cornerRadius)
                    ).padding(LocalCineHubAdaptiveLayout.current.cardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(
                        LocalCineHubAdaptiveLayout.current.itemSpacing
                    )
                ) {
                    Button(
                        onClick = { onSelect(item) },
                        modifier = Modifier.weight(1f).testTag("compose-library-item-" + index),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(item.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                            if (item.subtitle.isNotBlank()) {
                                Text(
                                    item.subtitle,
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { onRemove(item.id) },
                        modifier = Modifier.testTag("compose-library-remove-" + index),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3A2630))
                    ) { Text("Remover") }
                }
            }
        }
    }
}

@Composable
private fun CineHubComposeStreams(
    heading: String,
    title: String,
    retryLabel: String,
    options: List<ComposeStreamOption>,
    errorCount: Int,
    message: String = "",
    isBusy: Boolean = false,
    onClose: () -> Unit,
    onSelect: (Int, String) -> Unit,
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    val displayProfile = resolveCineHubDisplayProfile(windowSizeClass)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalCineHubAdaptiveLayout.current.horizontalInset,
                end = LocalCineHubAdaptiveLayout.current.horizontalInset,
                top = LocalCineHubAdaptiveLayout.current.verticalInset,
                bottom = LocalCineHubAdaptiveLayout.current.bottomInset
            ),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            )
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            heading,
                            color = Color.White,
                            fontSize = displayProfile.headerTitleSp.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(title, color = Color(0xFFCBD5E1), fontSize = 14.sp)
                    }
                    Button(onClick = onClose) { Text("Voltar") }
                }
            }
            if (isBusy) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().testTag("compose-streams-loading"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.width(
                                LocalCineHubAdaptiveLayout.current.controlSize
                            ).height(LocalCineHubAdaptiveLayout.current.controlSize),
                            strokeWidth = LocalCineHubAdaptiveLayout.current.controlStrokeWidth
                        )
                        Text(
                            message.ifBlank { "Preparando torrent…" },
                            color = Color(0xFFCBD5E1),
                            fontSize = 14.sp
                        )
                    }
                }
            }
            if (retryLabel.isNotBlank() || errorCount > 0) {
                item {
                    if (retryLabel.isNotBlank()) {
                        Button(
                            onClick = { onSelect(-1, "retry") },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth().testTag("compose-streams-retry")
                        ) { Text(retryLabel) }
                    }
                    if (errorCount > 0) {
                        Text(
                            "$errorCount addons não responderam. " +
                                "As demais fontes continuam disponíveis.",
                            color = Color(0xFFFBBF24),
                            fontSize = 13.sp
                        )
                    }
                }
            }
            if (message.isNotBlank() && !isBusy) {
                item { Text(message, color = Color(0xFFFCA5A5), fontSize = 14.sp) }
            }
            if (options.isEmpty()) {
                item {
                    Text(
                        "Nenhuma fonte reproduzível encontrada. " +
                            "Verifique os addons instalados ou tente novamente.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 16.sp
                    )
                }
            } else {
                itemsIndexed(options) { index, option ->
                    val enabled = option.playable || option.external
                    Button(
                        onClick = {
                            if (enabled) {
                                onSelect(
                                    index,
                                    if (option.playable) "play" else "external"
                                )
                            }
                        },
                        enabled = enabled && !isBusy,
                        modifier = Modifier.fillMaxWidth().testTag("compose-stream-option-$index"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1B2231),
                            disabledContainerColor = Color(0xFF151925)
                        )
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(option.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                            if (option.title.isNotBlank()) {
                                Text(option.title, color = Color(0xFFCBD5E1), fontSize = 13.sp)
                            }
                            val details = listOf(
                                option.addon,
                                option.note
                            ).filter { it.isNotBlank() }.joinToString(" · ")
                            if (details.isNotBlank()) {
                                Text(
                                    details,
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 12.sp
                                )
                            }
                            if (!enabled) {
                                Text(
                                    "Fonte indisponível",
                                    color = Color(0xFFFCA5A5),
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CineHubComposeDetailScreen(
    detail: ComposeDetailData,
    onClose: () -> Unit,
    onSelect: (String, String, String, String) -> Unit,
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    val displayProfile = resolveCineHubDisplayProfile(windowSizeClass)
    val seasons = detail.episodes.map { it.season }.distinct().sorted()
    var selectedSeason by remember {
        mutableStateOf(seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull() ?: 0)
    }
    val visibleEpisodes = detail.episodes.filter {
        it.season == selectedSeason
    }.sortedBy { it.episode }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = LocalCineHubAdaptiveLayout.current.horizontalInset,
                end = LocalCineHubAdaptiveLayout.current.horizontalInset,
                top = LocalCineHubAdaptiveLayout.current.verticalInset,
                bottom = LocalCineHubAdaptiveLayout.current.bottomInset
            ),
            verticalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.sectionSpacing
            )
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "CineHub",
                        color = Color.White,
                        fontSize = displayProfile.catalogTitleSp.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onClose) { Text("Voltar") }
                }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(
                            Color(0xFF20283A),
                            RoundedCornerShape(LocalCineHubAdaptiveLayout.current.largeCornerRadius)
                        )
                        .padding(LocalCineHubAdaptiveLayout.current.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(
                        LocalCineHubAdaptiveLayout.current.itemSpacing
                    )
                ) {
                    Text(
                        detail.name,
                        color = Color.White,
                        fontSize = displayProfile.headerTitleSp.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (detail.subtitle.isNotBlank()) {
                        Text(
                            detail.subtitle,
                            color = Color(0xFFCBD5E1),
                            fontSize = 14.sp
                        )
                    }
                    if (detail.genres.isNotEmpty()) {
                        Text(
                            detail.genres.joinToString(" · "),
                            color = Color(0xFF9CA3AF),
                            fontSize = 13.sp
                        )
                    }
                    if (detail.description.isNotBlank()) {
                        Text(
                            detail.description,
                            color = Color(0xFFE5E7EB),
                            fontSize = 16.sp
                        )
                    }
                    if (detail.episodes.isEmpty()) {
                        Button(
                            onClick = {
                                onSelect(
                                    "sources",
                                    detail.id,
                                    detail.kind,
                                    detail.contentKind
                                )
                            }
                        ) {
                            Text("Ver fontes disponíveis")
                        }
                    } else {
                        Text(
                            "${detail.episodes.size} episódios",
                            color = Color(0xFFCBD5E1),
                            fontSize = 14.sp
                        )
                    }
                }
            }
            if (seasons.size > 1) {
                item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        Text(
                            "Temporadas",
                            color = Color.White,
                            fontSize = displayProfile.catalogTitleSp.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth().focusGroup(),
                            horizontalArrangement = Arrangement.spacedBy(
                                LocalCineHubAdaptiveLayout.current.itemSpacing
                            ),
                            contentPadding = PaddingValues(
                                end = LocalCineHubAdaptiveLayout.current.horizontalInset
                            )
                        ) {
                            itemsIndexed(seasons) { _, season ->
                                val isSelected = season == selectedSeason
                                Button(
                                    onClick = { selectedSeason = season },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isSelected) {
                                            Color(0xFF6D28D9)
                                        } else {
                                            Color(0xFF30394B)
                                        },
                                        contentColor = Color.White
                                    )
                                ) {
                                    Text(
                                        text = if (season == 0) {
                                            "Especiais"
                                        } else {
                                            "Temporada $season"
                                        },
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (detail.episodes.isNotEmpty()) {
                item {
                    Text(
                        if (selectedSeason == 0) "Especiais" else "Temporada $selectedSeason",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                itemsIndexed(visibleEpisodes) { _, episode ->
                    Button(
                        onClick = {
                            val episodeKind = ComposeDetailSelectionPolicy.episodeKind(
                                detail.kind,
                                detail.contentKind
                            )
                            onSelect("episode", episode.id, episodeKind, detail.contentKind)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B2231))
                    ) {
                        Text(
                            text = if (episode.episode > 0) {
                                "${episode.episode}. ${episode.title}"
                            } else {
                                episode.title
                            },
                            color = Color.White,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComposeHomeLoadStatus(
    state: ComposeHomeLoadState,
    selectedCategory: String,
    isGoogleTv: Boolean,
    onRetry: (String) -> Unit,
    retryFocusRequester: FocusRequester? = null,
    retryUpFocusRequester: FocusRequester? = null,
    retryDownFocusRequester: FocusRequester? = null
) {
    val isFailed = selectedCategory in state.failedKinds
    val isPending = state.pendingKinds.isNotEmpty()
    val isRetrying = selectedCategory in state.retryingKinds
    if (
        state.status == "ready" ||
        state.status == "empty" ||
        (
            !isFailed &&
                !isPending &&
                !isRetrying &&
                state.status !in setOf("partial", "offline", "timeout", "error", "loading")
            )
    ) {
        return
    }
    val message = state.message.ifBlank {
        when (state.status) {
            "loading" -> "Carregando catálogos…"
            "offline" -> "Sem conexão. Verifique a rede e tente novamente."
            "timeout" -> "A consulta demorou mais que o esperado. Tente novamente."
            "error" -> "Não foi possível carregar os catálogos."
            else -> "Alguns catálogos ainda estão carregando ou não responderam."
        }
    }
    if (isGoogleTv) {
        val visibleMessage = message.take(240)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("compose-tv-home-load-status")
                .semantics(mergeDescendants = true) {
                    contentDescription = visibleMessage
                },
            horizontalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.itemSpacing
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.width(
                        LocalCineHubAdaptiveLayout.current.controlSize
                    ).height(LocalCineHubAdaptiveLayout.current.controlSize),
                    strokeWidth = LocalCineHubAdaptiveLayout.current.controlStrokeWidth
                )
            }
            TvText(
                visibleMessage,
                color = Color(0xFFCBD5E1)
            )
            if (isFailed || isRetrying) {
                TvButton(
                    onClick = {
                        if (!isPending && !isRetrying) onRetry(selectedCategory)
                    },
                    modifier = Modifier
                        .then(
                            retryFocusRequester?.let { Modifier.focusRequester(it) }
                                ?: Modifier
                        )
                        .then(
                            retryUpFocusRequester?.let {
                                Modifier.dpadRoute(up = it, down = retryDownFocusRequester)
                            } ?: Modifier
                        )
                        .testTag("compose-tv-home-retry-$selectedCategory")
                ) {
                    TvText(if (isRetrying) "Tentando novamente…" else "Tentar novamente")
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("compose-mobile-home-load-status"),
            horizontalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.itemSpacing
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.width(
                        LocalCineHubAdaptiveLayout.current.controlSize
                    ).height(LocalCineHubAdaptiveLayout.current.controlSize),
                    strokeWidth = LocalCineHubAdaptiveLayout.current.controlStrokeWidth
                )
            }
            Text(
                message.take(240),
                color = Color(0xFFCBD5E1),
                modifier = Modifier.weight(1f)
            )
            if (isFailed || isRetrying) {
                Button(
                    enabled = !isPending && !isRetrying,
                    onClick = { onRetry(selectedCategory) },
                    modifier = Modifier.testTag("compose-mobile-home-retry-$selectedCategory")
                ) {
                    Text(if (isRetrying) "Tentando novamente…" else "Tentar novamente")
                }
            }
        }
    }
}

internal data class ComposeHomeLoadState(
    val status: String = "ready",
    val pendingKinds: List<String> = emptyList(),
    val failedKinds: List<String> = emptyList(),
    val retryingKinds: List<String> = emptyList(),
    val message: String = ""
)

internal data class ComposeSessionSnapshot(
    val screen: String = "home",
    val title: String = "CineHub",
    val catalogs: List<PreviewCatalog> = emptyList(),
    val detail: ComposeDetailData? = null,
    val streams: ComposeStreamsData? = null,
    val addonsPayload: String? = null,
    val settingsPayload: String? = null,
    val homeCustomizationRows: List<HomeCustomizationRow> = emptyList(),
    val homeLoadState: ComposeHomeLoadState = ComposeHomeLoadState(),
    val telemetryConsentRequired: Boolean = false,
    val message: String = ""
)

private fun parseComposeHomeLoadState(root: org.json.JSONObject): ComposeHomeLoadState {
    val source = root.optJSONObject("homeLoadState") ?: return ComposeHomeLoadState()
    val allowedKinds = setOf("movie", "series", "anime")
    fun readKinds(key: String): List<String> {
        val values = source.optJSONArray(key) ?: return emptyList()
        return buildList {
            for (index in 0 until minOf(values.length(), 16)) {
                val kind = values.optString(index)
                if (
                    kind in allowedKinds &&
                    kind !in this &&
                    size < allowedKinds.size
                ) {
                    add(kind)
                }
            }
        }
    }
    val pendingKinds = readKinds("pendingKinds")
    val failedKinds = readKinds("failedKinds")
    val retryingKinds = readKinds("retryingKinds")
    val status = source.optString("status", "ready").takeIf {
        it in setOf("loading", "partial", "ready", "empty", "offline", "timeout", "error")
    } ?: if (pendingKinds.isNotEmpty()) "loading" else "ready"
    return ComposeHomeLoadState(
        status = status,
        pendingKinds = pendingKinds,
        failedKinds = failedKinds,
        retryingKinds = retryingKinds,
        message = source.optString("message", "").trim().take(240)
    )
}

internal fun parseComposeSessionSnapshot(screen: String, payload: String): ComposeSessionSnapshot? {
    if (screen !in
        setOf(
            "home",
            "search",
            "details",
            "streams",
            "library",
            "addons",
            "settings",
            "home_customize"
        )
    ) {
        return null
    }
    if (payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) return null
    return try {
        val root = org.json.JSONObject(payload.ifBlank { "{}" })
        val title = root.optString("title", "CineHub").trim().take(120).ifBlank { "CineHub" }
        val detail = if (screen == "details") parseComposeDetail(payload) else null
        val streams = if (screen == "streams") parseComposeStreams(payload) else null
        val addonsPayload = if (screen == "addons") payload else null
        val settingsPayload = if (screen == "settings") payload else null
        if (screen == "details" && detail == null) return null
        if (screen == "streams" && streams == null) return null
        ComposeSessionSnapshot(
            screen = screen,
            title = title,
            catalogs = if (screen in setOf("details", "streams")) {
                emptyList()
            } else {
                parsePreviewCatalogs(
                    payload
                )
            },
            detail = detail,
            streams = streams,
            addonsPayload = addonsPayload,
            settingsPayload = settingsPayload,
            homeLoadState = if (screen == "home") {
                parseComposeHomeLoadState(root)
            } else {
                ComposeHomeLoadState()
            },
            homeCustomizationRows = if (screen == "home_customize") {
                val rows = root.optJSONArray("customizationRows")
                buildList {
                    val seenIds = mutableSetOf<String>()
                    if (rows != null) {
                        for (index in 0 until minOf(
                            rows.length(),
                            CineHubComposeShellActivity.MAX_ROWS
                        )) {
                            val item = rows.optJSONObject(index) ?: continue
                            val id = item.optString("id").trim()
                            val title = item.optString("title").trim().take(100)
                            if (
                                id.matches(Regex("catalog-[a-f0-9]{16}")) &&
                                title.isNotBlank() &&
                                seenIds.add(id)
                            ) {
                                add(
                                    HomeCustomizationRow(
                                        id = id,
                                        title = title,
                                        hidden = item.optBoolean("hidden", false),
                                        order = item.optInt("order", index).coerceIn(0, 255)
                                    )
                                )
                            }
                        }
                    }
                }.sortedBy { it.order }
            } else {
                emptyList()
            },
            telemetryConsentRequired = root.optBoolean("telemetryConsentRequired", false),
            message = root.optString("message", "").trim().take(240)
        )
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun CineHubPlatformSessionScreen(
    isGoogleTv: Boolean,
    isActivityResumed: Boolean = true,
    snapshot: ComposeSessionSnapshot,
    initialHomeUiState: ComposeHomeUiState,
    onHomeUiStateChanged: (ComposeHomeUiState) -> Unit,
    onNavigate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelect: (PreviewItem) -> Unit,
    onStreamSelect: (String, String, String, String) -> Unit,
    onStreamPick: (Int, String) -> Unit,
    onAddonAction: (String, String) -> Unit,
    onAddonManualInstall: (String) -> Unit,
    onSettingsSave: (String) -> Unit,
    onUpdaterAction: (String, String) -> Unit,
    onTelemetryConsent: (Boolean) -> Unit,
    onDiagnosticsExport: () -> Unit,
    onTorrentStatsRefresh: () -> Unit,
    onHomePreferencesSave: (String) -> Unit,
    onHomeRetry: (String) -> Unit = {},
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
) {
    if (snapshot.telemetryConsentRequired) {
        if (isGoogleTv) {
            CineHubTvTheme {
                CineHubTvTelemetryConsent(snapshot.message, onTelemetryConsent)
            }
        } else {
            CineHubComposeTheme {
                CineHubComposeTelemetryConsent(
                    onDecision = onTelemetryConsent,
                    message = snapshot.message,
                    windowSizeClass = windowSizeClass
                )
            }
        }
        return
    }
    if (snapshot.screen == "home_customize") {
        val content: @Composable () -> Unit = {
            CineHubHomeCustomizationScreen(
                rows = snapshot.homeCustomizationRows,
                isGoogleTv = isGoogleTv,
                onClose = { onNavigate("back") },
                onSave = onHomePreferencesSave
            )
        }
        if (isGoogleTv) {
            CineHubTvTheme(content = content)
        } else {
            CineHubComposeTheme(content = content)
        }
        return
    }
    if (snapshot.screen == "settings" && snapshot.settingsPayload != null) {
        CineHubSettingsScreen(
            isGoogleTv = isGoogleTv,
            payload = snapshot.settingsPayload,
            onClose = { onNavigate("back") },
            onSave = onSettingsSave,
            onOpenLibrary = { onNavigate("library") },
            onExportDiagnostics = onDiagnosticsExport,
            onTorrentStatsRefresh = onTorrentStatsRefresh,
            onUpdaterAction = onUpdaterAction,
            windowSizeClass = windowSizeClass
        )
        return
    }
    if (isGoogleTv) {
        CineHubTvTheme {
            if (snapshot.screen == "library") {
                CineHubTvLibraryScreen(
                    catalogs = snapshot.catalogs,
                    onClose = { onNavigate("back") },
                    onSelect = onSelect
                )
            } else {
                CineHubTvSessionScreen(
                    isActivityResumed = isActivityResumed,
                    snapshot = snapshot,
                    initialHomeUiState = initialHomeUiState,
                    onHomeUiStateChanged = onHomeUiStateChanged,
                    onNavigate = onNavigate,
                    onSearch = onSearch,
                    onSelect = onSelect,
                    onStreamSelect = onStreamSelect,
                    onStreamPick = onStreamPick,
                    onAddonAction = onAddonAction,
                    onAddonManualInstall = onAddonManualInstall,
                    onTelemetryConsent = onTelemetryConsent,
                    onHomeRetry = onHomeRetry
                )
            }
        }
        return
    }
    val displayProfile = resolveCineHubDisplayProfile(windowSizeClass)
    CineHubComposeTheme {
        var query by remember(snapshot.screen) { mutableStateOf("") }
        var selectedCategory by remember { mutableStateOf(initialHomeUiState.selectedCategory) }
        LaunchedEffect(selectedCategory) {
            onHomeUiStateChanged(initialHomeUiState.copy(selectedCategory = selectedCategory))
        }
        val visibleCatalogs = remember(snapshot.catalogs, selectedCategory, snapshot.screen) {
            if (snapshot.screen == "home") {
                filterPreviewCatalogs(snapshot.catalogs, selectedCategory)
            } else {
                snapshot.catalogs
            }
        }
        val featuredItem =
            visibleCatalogs.firstOrNull { it.items.isNotEmpty() }?.items?.firstOrNull()
        if (snapshot.screen == "home" && snapshot.telemetryConsentRequired) {
            CineHubComposeTelemetryConsent(
                onDecision = onTelemetryConsent,
                message = snapshot.message,
                windowSizeClass = windowSizeClass
            )
            return@CineHubComposeTheme
        }
        if (snapshot.screen == "streams" && snapshot.streams != null) {
            CineHubComposeStreams(
                heading = snapshot.streams.heading, title = snapshot.streams.title,
                retryLabel = snapshot.streams.retryLabel, options = snapshot.streams.options,
                errorCount = snapshot.streams.errorCount, message = snapshot.streams.message,
                isBusy = snapshot.streams.isBusy,
                onClose = { onNavigate("back") },
                onSelect = onStreamPick,
                windowSizeClass = windowSizeClass
            )
            return@CineHubComposeTheme
        }
        if (snapshot.screen == "addons" && snapshot.addonsPayload != null) {
            CineHubComposeAddons(
                payload = snapshot.addonsPayload,
                onClose = { onNavigate("back") },
                onAction = onAddonAction,
                onManualInstall = onAddonManualInstall,
                windowSizeClass = windowSizeClass
            )
            return@CineHubComposeTheme
        }
        if (snapshot.screen == "details" && snapshot.detail != null) {
            CineHubComposeDetailScreen(
                detail = snapshot.detail,
                onClose = { onNavigate("back") },
                onSelect = onStreamSelect,
                windowSizeClass = windowSizeClass
            )
            return@CineHubComposeTheme
        }
        Surface(
            modifier = Modifier.fillMaxSize().testTag("compose-mobile-root"),
            color = Color(0xFF030305)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(
                    horizontal = LocalCineHubAdaptiveLayout.current.horizontalInset,
                    vertical = LocalCineHubAdaptiveLayout.current.verticalInset
                ),
                verticalArrangement = Arrangement.spacedBy(
                    LocalCineHubAdaptiveLayout.current.sectionSpacing
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.compactSpacing
                        )
                    ) {
                        Text(
                            "CineHub",
                            color = Color.White,
                            fontSize = displayProfile.headerTitleSp.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (snapshot.screen == "home") {
                            Text(
                                "Seu próximo filme começa aqui",
                                color = Color(0xFFAAA3BC),
                                fontSize = 12.sp
                            )
                        } else {
                            Text(snapshot.title, color = Color(0xFFAAA3BC), fontSize = 12.sp)
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .testTag("compose-mobile-search-action")
                            .clip(RoundedCornerShape(50))
                            .clickable { onNavigate("search") },
                        color = Color(0xFF1B1D24),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            "⌕",
                            modifier = Modifier.padding(
                                horizontal =
                                    LocalCineHubAdaptiveLayout.current
                                        .fieldHorizontalPadding,
                                vertical =
                                    LocalCineHubAdaptiveLayout.current
                                        .fieldVerticalPadding
                            ),
                            color = Color(0xFFA88BFA),
                            fontSize = 23.sp
                        )
                    }
                    if (snapshot.screen == "home") {
                        Button(
                            onClick = { onNavigate("home_customize") },
                            modifier = Modifier.testTag("compose-mobile-customize-home")
                        ) { Text("Personalizar") }
                    }
                }
                if (snapshot.screen == "search") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it.take(200) },
                            label = { Text("Pesquisar") },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(
                            onClick = { onSearch(query) },
                            enabled = query.isNotBlank()
                        ) { Text("Buscar") }
                    }
                }
                if (snapshot.message.isNotBlank()) {
                    Text(snapshot.message, color = Color.LightGray, maxLines = 2)
                }
                if (snapshot.screen == "home") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Color(0xFF121318),
                                RoundedCornerShape(
                                    LocalCineHubAdaptiveLayout.current.largeCornerRadius
                                )
                            )
                            .padding(LocalCineHubAdaptiveLayout.current.compactSpacing),
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.compactSpacing
                        )
                    ) {
                        listOf("movie" to "Filmes", "series" to "Séries", "anime" to "Animes")
                            .forEach { (category, label) ->
                                val selected = selectedCategory == category
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("compose-mobile-category-$category")
                                        .clip(
                                            RoundedCornerShape(
                                                LocalCineHubAdaptiveLayout.current.cornerRadius
                                            )
                                        )
                                        .clickable { selectedCategory = category },
                                    color = if (selected) Color(0xFFA88BFA) else Color.Transparent,
                                    shape = RoundedCornerShape(
                                        LocalCineHubAdaptiveLayout.current.cornerRadius
                                    )
                                ) {
                                    Box(
                                        modifier = Modifier.padding(
                                            vertical =
                                                LocalCineHubAdaptiveLayout.current
                                                    .fieldVerticalPadding
                                        ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            label,
                                            color = if (selected) {
                                                Color.White
                                            } else {
                                                Color(0xFFAAAAB5)
                                            },
                                            fontSize = 14.sp,
                                            fontWeight = if (selected) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Medium
                                            }
                                        )
                                    }
                                }
                            }
                    }
                }
                if (snapshot.screen == "home") {
                    ComposeHomeLoadStatus(
                        state = snapshot.homeLoadState,
                        selectedCategory = selectedCategory,
                        isGoogleTv = false,
                        onRetry = onHomeRetry
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("compose-mobile-catalog"),
                    contentPadding = PaddingValues(
                        bottom = LocalCineHubAdaptiveLayout.current.bottomInset
                    ),
                    verticalArrangement = Arrangement.spacedBy(
                        LocalCineHubAdaptiveLayout.current.sectionSpacing
                    )
                ) {
                    if (snapshot.screen == "home" && featuredItem != null) {
                        item {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(
                                    LocalCineHubAdaptiveLayout.current.itemSpacing
                                )
                            ) {
                                Text(
                                    "EM DESTAQUE",
                                    color = Color(0xFFA88BFA),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.8.sp
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(LocalCineHubAdaptiveLayout.current.featuredHeight)
                                        .clip(
                                            RoundedCornerShape(
                                                LocalCineHubAdaptiveLayout.current.largeCornerRadius
                                            )
                                        )
                                        .background(Color(0xFF1B1D24))
                                        .testTag("compose-mobile-featured")
                                ) {
                                    featuredItem.poster?.let { poster ->
                                        AsyncImage(
                                            model = poster,
                                            contentDescription = "Imagem de " + featuredItem.title,
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color.Transparent,
                                                        Color(0xCC030305),
                                                        Color(0xFF030305)
                                                    )
                                                )
                                            )
                                    )
                                    Column(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .padding(
                                                LocalCineHubAdaptiveLayout.current.cardPadding
                                            ),
                                        verticalArrangement = Arrangement.spacedBy(
                                            LocalCineHubAdaptiveLayout.current.itemSpacing
                                        )
                                    ) {
                                        Text(
                                            featuredItem.title,
                                            modifier = Modifier
                                                .testTag("compose-mobile-featured-title"),
                                            color = Color.White,
                                            fontSize = 25.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 2
                                        )
                                        if (featuredItem.subtitle.isNotBlank()) {
                                            Text(
                                                featuredItem.subtitle,
                                                color = Color(0xFFD0CDD7),
                                                fontSize = 12.sp,
                                                maxLines = 1
                                            )
                                        }
                                        Button(
                                            onClick = { onSelect(featuredItem) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Color.White,
                                                contentColor = Color(0xFF17131F)
                                            ),
                                            modifier = Modifier.testTag(
                                                "compose-mobile-featured-action"
                                            )
                                        ) {
                                            Text("Ver detalhes", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(visibleCatalogs) { _, catalog ->
                        Column(
                            verticalArrangement = Arrangement.spacedBy(
                                LocalCineHubAdaptiveLayout.current.itemSpacing
                            )
                        ) {
                            Text(
                                catalog.title,
                                color = Color(0xFFE9E1F7),
                                fontSize = displayProfile.catalogTitleSp.sp,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(
                                    LocalCineHubAdaptiveLayout.current.itemSpacing
                                ),
                                contentPadding = PaddingValues(
                                    end = LocalCineHubAdaptiveLayout.current.horizontalInset
                                )
                            ) {
                                itemsIndexed(catalog.items) { _, item ->
                                    Column(
                                        modifier = Modifier
                                            .width(LocalCineHubAdaptiveLayout.current.posterWidth)
                                            .clickable { onSelect(item) }
                                            .focusable()
                                            .testTag("compose-catalog-item-${item.id}"),
                                        verticalArrangement = Arrangement.spacedBy(
                                            LocalCineHubAdaptiveLayout.current.compactSpacing
                                        )
                                    ) {
                                        Card(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(
                                                    LocalCineHubAdaptiveLayout.current.posterHeight
                                                ),
                                            shape = RoundedCornerShape(
                                                LocalCineHubAdaptiveLayout.current.cornerRadius
                                            ),
                                            colors = CardDefaults.cardColors(
                                                containerColor = Color(0xFF1B1D24)
                                            )
                                        ) {
                                            if (item.poster != null) {
                                                AsyncImage(
                                                    model = item.poster,
                                                    contentDescription =
                                                    "Pôster de ${item.title}",
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            } else {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(Color(0xFF252832)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        "CineHub",
                                                        color = Color(0xFFA88BFA),
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            item.title,
                                            color = Color.White,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = displayProfile.posterTitleSp.sp,
                                            maxLines = 2
                                        )
                                        if (item.subtitle.isNotBlank()) {
                                            Text(
                                                item.subtitle,
                                                color = Color(0xFF9CA3AF),
                                                fontSize = displayProfile.posterSubtitleSp.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (
                        visibleCatalogs.isEmpty() &&
                        selectedCategory !in snapshot.homeLoadState.pendingKinds &&
                        selectedCategory !in snapshot.homeLoadState.failedKinds
                    ) {
                        item {
                            Text(
                                "Nenhum título disponível nesta categoria.",
                                color = Color(0xFF9CA3AF)
                            )
                        }
                    }
                }
                Surface(
                    color = Color(0xFF121318),
                    shape = RoundedCornerShape(
                        topStart = LocalCineHubAdaptiveLayout.current.largeCornerRadius,
                        topEnd = LocalCineHubAdaptiveLayout.current.largeCornerRadius
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("compose-mobile-bottom-nav")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = LocalCineHubAdaptiveLayout.current.compactSpacing,
                                vertical = LocalCineHubAdaptiveLayout.current.compactSpacing
                            ),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(
                            Triple("home", "⌂", "Início"),
                            Triple("search", "⌕", "Buscar"),
                            Triple("library", "▤", "Biblioteca"),
                            Triple("addons", "⊞", "Addons"),
                            Triple("settings", "⚙", "Ajustes")
                        ).forEach { (route, symbol, label) ->
                            val isSelected = snapshot.screen == route
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(
                                        RoundedCornerShape(
                                            LocalCineHubAdaptiveLayout.current.cornerRadius
                                        )
                                    )
                                    .clickable { onNavigate(route) }
                                    .semantics {
                                        role = Role.Tab
                                        selected = isSelected
                                    }
                                    .padding(
                                        vertical = LocalCineHubAdaptiveLayout.current.compactSpacing
                                    )
                                    .testTag("compose-mobile-nav-$route"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(
                                    LocalCineHubAdaptiveLayout.current.compactSpacing
                                )
                            ) {
                                Text(
                                    symbol,
                                    color = if (isSelected) {
                                        Color(0xFFA88BFA)
                                    } else {
                                        Color(0xFF858092)
                                    },
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    label,
                                    color = if (isSelected) {
                                        Color(0xFFE9E1F7)
                                    } else {
                                        Color(0xFF9691A2)
                                    },
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    fontWeight = if (isSelected) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Normal
                                    }
                                )
                                if (isSelected) {
                                    Box(
                                        Modifier
                                            .width(
                                                LocalCineHubAdaptiveLayout.current.indicatorWidth
                                            )
                                            .height(
                                                LocalCineHubAdaptiveLayout.current
                                                    .controlStrokeWidth
                                            )
                                            .clip(
                                                RoundedCornerShape(
                                                    LocalCineHubAdaptiveLayout.current
                                                        .controlStrokeWidth
                                                )
                                            )
                                            .background(Color(0xFFA88BFA))
                                    )
                                } else {
                                    Spacer(
                                        Modifier.height(
                                            LocalCineHubAdaptiveLayout.current
                                                .controlStrokeWidth
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CineHubHomeCustomizationScreen(
    rows: List<HomeCustomizationRow>,
    isGoogleTv: Boolean,
    onClose: () -> Unit,
    onSave: (String) -> Unit
) {
    var editedRows by remember(rows) { mutableStateOf(rows.sortedBy { it.order }) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF090B12))
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = LocalCineHubAdaptiveLayout.current.horizontalInset,
                vertical = LocalCineHubAdaptiveLayout.current.verticalInset
            ),
        verticalArrangement = Arrangement.spacedBy(
            LocalCineHubAdaptiveLayout.current.sectionSpacing
        )
    ) {
        Text(
            "Personalizar Home",
            color = Color.White,
            fontSize = if (isGoogleTv) 30.sp else 24.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            "Reordene, oculte ou renomeie fileiras. Continuar assistindo permanece fixo no topo.",
            color = Color(0xFFB7B4C2)
        )
        editedRows.forEachIndexed { index, row ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2231))
            ) {
                Column(
                    modifier = Modifier.padding(LocalCineHubAdaptiveLayout.current.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(
                        LocalCineHubAdaptiveLayout.current.itemSpacing
                    )
                ) {
                    OutlinedTextField(
                        value = row.title,
                        onValueChange = { value ->
                            editedRows = editedRows.map { current ->
                                if (current.id == row.id) {
                                    current.copy(title = value.take(64))
                                } else {
                                    current
                                }
                            }
                        },
                        label = { Text("Nome da fileira") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                            .testTag("compose-home-customization-title-$index")
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(
                            LocalCineHubAdaptiveLayout.current.itemSpacing
                        )
                    ) {
                        if (isGoogleTv) {
                            TvButton(
                                onClick = {
                                    val currentIndex = editedRows.indexOfFirst { it.id == row.id }
                                    if (currentIndex > 0) {
                                        editedRows = editedRows.toMutableList().apply {
                                            add(currentIndex - 1, removeAt(currentIndex))
                                        }
                                    }
                                },
                                enabled = index > 0,
                                modifier = Modifier.testTag(
                                    "compose-home-customization-move-up-$index"
                                )
                            ) { TvText("↑") }
                            TvButton(
                                onClick = {
                                    val currentIndex = editedRows.indexOfFirst { it.id == row.id }
                                    if (currentIndex >= 0 && currentIndex < editedRows.lastIndex) {
                                        editedRows = editedRows.toMutableList().apply {
                                            add(currentIndex + 1, removeAt(currentIndex))
                                        }
                                    }
                                },
                                enabled = index < editedRows.lastIndex,
                                modifier = Modifier.testTag(
                                    "compose-home-customization-move-down-$index"
                                )
                            ) { TvText("↓") }
                            TvButton(
                                onClick = {
                                    editedRows = editedRows.map { current ->
                                        if (current.id == row.id) {
                                            current.copy(hidden = !current.hidden)
                                        } else {
                                            current
                                        }
                                    }
                                },
                                modifier = Modifier.testTag(
                                    "compose-home-customization-toggle-$index"
                                )
                            ) { TvText(if (row.hidden) "Mostrar" else "Ocultar") }
                        } else {
                            Button(
                                onClick = {
                                    val currentIndex = editedRows.indexOfFirst { it.id == row.id }
                                    if (currentIndex > 0) {
                                        editedRows = editedRows.toMutableList().apply {
                                            add(currentIndex - 1, removeAt(currentIndex))
                                        }
                                    }
                                },
                                enabled = index > 0,
                                modifier = Modifier.testTag(
                                    "compose-home-customization-move-up-$index"
                                )
                            ) { Text("↑") }
                            Button(
                                onClick = {
                                    val currentIndex = editedRows.indexOfFirst { it.id == row.id }
                                    if (currentIndex >= 0 && currentIndex < editedRows.lastIndex) {
                                        editedRows = editedRows.toMutableList().apply {
                                            add(currentIndex + 1, removeAt(currentIndex))
                                        }
                                    }
                                },
                                enabled = index < editedRows.lastIndex,
                                modifier = Modifier.testTag(
                                    "compose-home-customization-move-down-$index"
                                )
                            ) { Text("↓") }
                            Button(
                                onClick = {
                                    editedRows = editedRows.map { current ->
                                        if (current.id == row.id) {
                                            current.copy(hidden = !current.hidden)
                                        } else {
                                            current
                                        }
                                    }
                                },
                                modifier = Modifier.testTag(
                                    "compose-home-customization-toggle-$index"
                                )
                            ) { Text(if (row.hidden) "Mostrar" else "Ocultar") }
                        }
                    }
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(
                LocalCineHubAdaptiveLayout.current.itemSpacing
            )
        ) {
            if (isGoogleTv) {
                TvButton(onClick = onClose) { TvText("Cancelar") }
                TvButton(
                    onClick = {
                        val payload = org.json.JSONArray().apply {
                            editedRows.forEachIndexed { index, row ->
                                put(
                                    org.json.JSONObject()
                                        .put("id", row.id)
                                        .put("hidden", row.hidden)
                                        .put("title", row.title.trim())
                                        .put("order", index)
                                )
                            }
                        }.toString()
                        onSave(payload)
                    },
                    modifier = Modifier.testTag("compose-home-customization-save")
                ) { TvText("Salvar") }
            } else {
                Button(onClick = onClose) { Text("Cancelar") }
                Button(
                    onClick = {
                        val payload = org.json.JSONArray().apply {
                            editedRows.forEachIndexed { index, row ->
                                put(
                                    org.json.JSONObject()
                                        .put("id", row.id)
                                        .put("hidden", row.hidden)
                                        .put("title", row.title.trim())
                                        .put("order", index)
                                )
                            }
                        }.toString()
                        onSave(payload)
                    },
                    modifier = Modifier.testTag("compose-home-customization-save")
                ) { Text("Salvar") }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CineHubTvLibraryScreen(
    catalogs: List<PreviewCatalog>,
    onClose: () -> Unit,
    onSelect: (PreviewItem) -> Unit
) {
    val items = remember(catalogs) { catalogs.flatMap { it.items }.take(216) }
    val backFocusRequester = remember { FocusRequester() }
    LaunchedEffect(backFocusRequester) {
        withFrameNanos { backFocusRequester.requestFocus() }
    }
    Surface(
        modifier = Modifier.fillMaxSize().testTag("compose-tv-library-root"),
        color = Color(0xFF090B12)
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
                .testTag("compose-tv-library-constraint-space")
        ) {
            val displayProfile = remember(maxWidth, maxHeight) {
                resolveCineHubTvDisplayProfile(
                    widthDp = maxWidth.value.toInt(),
                    heightDp = maxHeight.value.toInt()
                )
            }
            val posterWidth = displayProfile.libraryPosterWidthDp.dp
            val posterHeight = displayProfile.libraryPosterHeightDp.dp
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().padding(
                    horizontal = displayProfile.safeHorizontalMarginDp.dp,
                    vertical = displayProfile.safeVerticalMarginDp.dp
                )
            ) {
                val librarySectionSpacingDp = (maxHeight.value * 0.037f)
                    .roundToInt().coerceAtLeast(0)
                Column(
                    modifier = Modifier.fillMaxSize()
                        .testTag("compose-tv-library-content"),
                    verticalArrangement = Arrangement.spacedBy(librarySectionSpacingDp.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .testTag("compose-tv-library-heading-row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            TvText(
                                "Biblioteca",
                                style = TvMaterialTheme.typography.headlineLarge,
                                color = Color.White
                            )
                            TvText(
                                if (items.isEmpty()) {
                                    "Sua biblioteca está vazia."
                                } else {
                                    "${items.size} títulos salvos neste aparelho"
                                },
                                color = Color(0xFFCBD5E1)
                            )
                        }
                        TvButton(
                            onClick = onClose,
                            modifier = Modifier
                                .focusRequester(backFocusRequester)
                                .testTag("compose-tv-library-back")
                        ) { TvText("Voltar") }
                    }
                    if (items.isEmpty()) {
                        TvText(
                            "Adicione títulos à biblioteca a partir dos detalhes.",
                            color = Color(0xFF9CA3AF),
                            modifier = Modifier.testTag("compose-tv-library-empty")
                        )
                    } else {
                        BoxWithConstraints(
                            modifier = Modifier.weight(1f).fillMaxWidth()
                                .testTag("compose-tv-library-list-constraint-space")
                        ) {
                            val libraryItemSpacingDp = (maxHeight.value * 0.0185f)
                                .roundToInt().coerceAtLeast(0)
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .focusRestorer { backFocusRequester }
                                    .testTag("compose-tv-library-items-viewport"),
                                verticalArrangement = Arrangement.spacedBy(libraryItemSpacingDp.dp)
                            ) {
                                itemsIndexed(
                                    items,
                                    key = { index, item -> "${item.id}-$index" }
                                ) { index, item ->
                                    TvButton(
                                        onClick = { onSelect(item) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("compose-tv-library-item-$index")
                                    ) {
                                        BoxWithConstraints(
                                            modifier = Modifier.fillMaxWidth()
                                                .testTag(
                                                    "compose-tv-library-item-constraints-$index"
                                                )
                                        ) {
                                            val libraryCardSpacingDp = (maxWidth.value * 0.0167f)
                                                .roundToInt().coerceAtLeast(0)
                                            Row(
                                                modifier = Modifier.fillMaxWidth()
                                                    .testTag("compose-tv-library-item-row-$index"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(
                                                    libraryCardSpacingDp.dp
                                                )
                                            ) {
                                                if (item.poster != null) {
                                                    AsyncImage(
                                                        model = item.poster,
                                                        contentDescription =
                                                        "Pôster de ${item.title}",
                                                        modifier = Modifier
                                                            .width(posterWidth)
                                                            .height(posterHeight)
                                                            .clip(
                                                                RoundedCornerShape(
                                                                    posterWidth * 0.05f
                                                                )
                                                            ),
                                                        contentScale = ContentScale.Crop
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    TvText(item.title)
                                                    if (item.subtitle.isNotBlank()) {
                                                        TvText(
                                                            item.subtitle,
                                                            color = Color.LightGray
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CineHubTvTheme(content: @Composable () -> Unit) {
    TvMaterialTheme(
        colorScheme = TvColorScheme(
            primary = Color(0xFFB69CFF),
            onPrimary = Color(0xFF24134A),
            primaryContainer = Color(0xFF493879),
            onPrimaryContainer = Color(0xFFEADDFF),
            inversePrimary = Color(0xFFD0BCFF),
            secondary = Color(0xFF38BDF8),
            onSecondary = Color(0xFF003548),
            secondaryContainer = Color(0xFF164E63),
            onSecondaryContainer = Color(0xFFC5EFFF),
            tertiary = Color(0xFF80CBC4),
            onTertiary = Color(0xFF003731),
            tertiaryContainer = Color(0xFF20504B),
            onTertiaryContainer = Color(0xFFB6F2E9),
            background = Color(0xFF090B12),
            onBackground = Color(0xFFE6E8F0),
            surface = Color(0xFF151925),
            onSurface = Color(0xFFE6E8F0),
            surfaceVariant = Color(0xFF252B3A),
            onSurfaceVariant = Color(0xFFCBD5E1),
            surfaceTint = Color(0xFFB69CFF),
            inverseSurface = Color(0xFFE6E8F0),
            inverseOnSurface = Color(0xFF252B3A),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
            border = Color(0xFF64748B),
            borderVariant = Color(0xFF334155),
            scrim = Color(0xFF000000)
        ),
        content = content
    )
}

@Composable
private fun CineHubTvTelemetryConsent(message: String, onDecision: (Boolean) -> Unit) {
    val denyFocusRequester = remember { FocusRequester() }
    LaunchedEffect(denyFocusRequester) {
        denyFocusRequester.requestFocus()
    }
    // A decisão inicial é uma barreira de primeira execução: a navegação
    // principal nem sequer é composta enquanto a escolha estiver pendente.
    Surface(
        modifier = Modifier.fillMaxSize().testTag("compose-tv-telemetry-consent"),
        color = Color(0xFF090B12)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val displayProfile = remember(maxWidth, maxHeight) {
                resolveCineHubTvDisplayProfile(
                    widthDp = maxWidth.value.toInt(),
                    heightDp = maxHeight.value.toInt()
                )
            }
            val consentActionSpacing = minOf(maxWidth * 0.012f, maxHeight * 0.02f)
            Column(
                modifier = Modifier.fillMaxSize().padding(
                    horizontal = displayProfile.safeHorizontalMarginDp.dp,
                    vertical = displayProfile.safeVerticalMarginDp.dp
                ),
                verticalArrangement = Arrangement.spacedBy(displayProfile.sectionSpacingDp.dp),
                horizontalAlignment = Alignment.Start
            ) {
                TvText(
                    "Ajude a melhorar o CineHub",
                    style = TvMaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                TvText(
                    "Você permite o envio de diagnósticos técnicos para ajudar a " +
                        "identificar erros " +
                        "e melhorar o aplicativo?",
                    color = Color(0xFFE2E8F0)
                )
                TvText(
                    "A participação é opcional e fica desativada por padrão. " +
                        "São enviados somente " +
                        "categorias técnicas de erros, versão do app quando disponível e " +
                        "plataforma. Não enviamos títulos assistidos, histórico, addons, URLs, " +
                        "magnets, arquivos, " +
                        "mensagens brutas ou seu endereço IP para o GitHub.",
                    color = Color(0xFFE2E8F0)
                )
                TvText(
                    "Para limitar abusos, o serviço recebe o endereço de rede da conexão, " +
                        "calcula " +
                        "um hash temporário e mantém essa chave no Cloudflare KV por " +
                        "até 2 minutos. " +
                        "A infraestrutura da Cloudflare também pode processar " +
                        "metadados de conexão. " +
                        "O hash não é incluído nas Issues. O envio pode consumir dados móveis. " +
                        "Você pode mudar sua escolha em Configurações → Dados e privacidade.",
                    color = Color(0xFFCBD5E1)
                )
                if (message.isNotBlank()) {
                    TvText(message.take(240), color = Color(0xFFFCA5A5))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(consentActionSpacing)) {
                    TvButton(
                        onClick = { onDecision(false) },
                        modifier = Modifier
                            .focusRequester(denyFocusRequester)
                            .testTag("compose-tv-consent-deny")
                    ) { TvText("Não permitir") }
                    TvButton(
                        onClick = { onDecision(true) },
                        modifier = Modifier.testTag("compose-tv-consent-allow")
                    ) { TvText("Permitir") }
                }
            }
        }
    }
}

/**
 * Catalog poster artwork uses the official Compose for TV vertical card ratio.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CineHubTvCatalogImage(item: PreviewItem, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(TvCardDefaults.VerticalImageAspectRatio)
            .testTag("compose-tv-card-artwork-${item.id}"),
        contentAlignment = Alignment.Center
    ) {
        if (!item.poster.isNullOrBlank()) {
            AsyncImage(
                model = item.poster,
                contentDescription = "Pôster de ${item.title}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF252B3A), Color(0xFF111827))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                TvText(
                    item.title.trim().take(2).uppercase().ifBlank { "CH" },
                    modifier = Modifier.testTag(
                        "compose-tv-card-artwork-fallback-${item.id}"
                    ),
                    color = Color(0xFFE2E8F0),
                    style = TvMaterialTheme.typography.headlineLarge
                )
            }
        }
    }
}

@Composable
private fun CineHubTvCatalogPreview(
    item: PreviewItem,
    horizontalPadding: Int,
    verticalSpacingDp: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = horizontalPadding.dp)
            .testTag("compose-tv-card-preview-${item.id}"),
        verticalArrangement = Arrangement.spacedBy(verticalSpacingDp.dp)
    ) {
        if (item.genres.isNotEmpty()) {
            TvText(
                item.genres.joinToString(" · "),
                color = Color(0xFFE2E8F0),
                style = TvMaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose-tv-card-preview-genres-${item.id}")
            )
        }
        if (item.rating.isNotBlank()) {
            TvText(
                "IMDb ${item.rating}/10",
                color = Color(0xFFFFD166),
                style = TvMaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose-tv-card-preview-rating-${item.id}")
            )
        }
    }
}

@Composable
private fun CineHubTvArtwork(
    model: String?,
    title: String,
    description: String,
    fallbackTestTag: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    SubcomposeAsyncImage(
        model = model,
        contentDescription = description,
        modifier = modifier,
        contentScale = contentScale
    ) {
        if (painter.state is AsyncImagePainter.State.Success) {
            SubcomposeAsyncImageContent()
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF252B3A), Color(0xFF111827))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                TvText(
                    title.trim().take(2).uppercase().ifBlank { "CH" },
                    modifier = Modifier.testTag(fallbackTestTag),
                    color = Color(0xFFE2E8F0),
                    style = TvMaterialTheme.typography.headlineLarge
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CineHubTvFeaturedHero(
    item: PreviewItem,
    slideIndex: Int,
    slideCount: Int,
    focusRequester: FocusRequester,
    onFocusUp: FocusRequester,
    onFocusDown: FocusRequester,
    onFocused: () -> Unit,
    onTargetPositioned: () -> Unit,
    onSelect: (PreviewItem) -> Unit,
    heroHeightDp: Int,
    isCompact: Boolean,
    heroCopyHorizontalPaddingDp: Int,
    heroCopyVerticalPaddingDp: Int,
    heroContentSpacingDp: Int,
    heroLogoHeightDp: Int
) {
    val featuredCopyWidthFraction = if (item.backdrop.isNullOrBlank()) {
        // The right-aligned artwork fallback occupies the final 42% of the hero.
        // Keep a 4% gutter so the copy column never overlaps it, even without a poster.
        0.54f
    } else {
        0.62f
    }

    val heroCornerRadius = (heroHeightDp * 0.15f).dp
    val heroBorderWidth = (heroHeightDp * 0.0167f).dp
    val indicatorHorizontalPadding = (heroHeightDp * 0.025f).dp
    val indicatorActiveWidth = (heroHeightDp * 0.1833f).dp
    val indicatorInactiveWidth = (heroHeightDp * 0.0583f).dp
    val indicatorHeight = (heroHeightDp * 0.0417f).dp

    val compactHeroCopy = isCompact ||
        heroHeightDp < (
            heroLogoHeightDp + heroCopyVerticalPaddingDp * 2 + heroContentSpacingDp
            )
    val effectiveHeroCopyVerticalPaddingDp = if (compactHeroCopy) {
        minOf(heroCopyVerticalPaddingDp, (heroHeightDp * 0.04f).roundToInt())
    } else {
        heroCopyVerticalPaddingDp
    }
    val effectiveHeroContentSpacingDp = if (compactHeroCopy) {
        minOf(heroContentSpacingDp, (heroHeightDp * 0.02f).roundToInt())
    } else {
        heroContentSpacingDp
    }
    val effectiveHeroLogoHeightDp = if (compactHeroCopy) {
        minOf(heroLogoHeightDp, (heroHeightDp * 0.32f).roundToInt())
    } else {
        heroLogoHeightDp
    }

    Column(verticalArrangement = Arrangement.spacedBy(effectiveHeroContentSpacingDp.dp)) {
        TvButton(
            onClick = { onSelect(item) },
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeightDp.dp)
                .focusRequester(focusRequester)
                .onGloballyPositioned { onTargetPositioned() }
                .dpadInputTrace("hero")
                .dpadRoute(up = onFocusUp, down = onFocusDown)
                .onFocusChanged { state ->
                    Log.i(
                        "CineHubFocusDiag",
                        "tv focus state target=hero " +
                            "focused=${state.isFocused} hasFocus=${state.hasFocus}"
                    )
                    if (state.isFocused) onFocused()
                }
                .testTag("compose-tv-featured-hero"),
            scale = TvButtonDefaults.scale(focusedScale = 1f),
            shape = TvButtonDefaults.shape(shape = RoundedCornerShape(heroCornerRadius)),
            colors = TvButtonDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = Color.White,
                focusedContainerColor = Color.Transparent,
                focusedContentColor = Color.White,
                pressedContainerColor = Color.Transparent,
                pressedContentColor = Color.White
            ),
            border = TvButtonDefaults.border(
                border = TvBorder.None,
                focusedBorder = TvBorder(
                    border = BorderStroke(heroBorderWidth, Color(0xFFA88BFA)),
                    shape = RoundedCornerShape(heroCornerRadius)
                ),
                pressedBorder = TvBorder(
                    border = BorderStroke(heroBorderWidth, Color(0xFFC4B5FD)),
                    shape = RoundedCornerShape(heroCornerRadius)
                )
            ),
            contentPadding = PaddingValues()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(heroCornerRadius))
                    .background(Color(0xFF111827))
            ) {
                if (!item.backdrop.isNullOrBlank()) {
                    CineHubTvArtwork(
                        model = item.backdrop,
                        title = item.title,
                        description = "Imagem de fundo de ${item.title}",
                        fallbackTestTag = "compose-tv-featured-backdrop-fallback",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxWidth(0.42f)
                            .fillMaxHeight()
                            .testTag("compose-tv-featured-art")
                    ) {
                        CineHubTvArtwork(
                            model = item.poster,
                            title = item.title,
                            description = "Pôster de ${item.title}",
                            fallbackTestTag = "compose-tv-featured-artwork-fallback",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to Color(0xE6090B12),
                                0.58f to Color(0x88090B12),
                                1f to Color(0x33090B12)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.55f to Color(0x22090B12),
                                1f to Color(0xCC090B12)
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(featuredCopyWidthFraction)
                        .padding(
                            horizontal = heroCopyHorizontalPaddingDp.dp,
                            vertical = effectiveHeroCopyVerticalPaddingDp.dp
                        )
                        .testTag("compose-tv-featured-copy"),
                    verticalArrangement = if (isCompact) {
                        Arrangement.Top
                    } else {
                        Arrangement.spacedBy(effectiveHeroContentSpacingDp.dp)
                    },
                    horizontalAlignment = Alignment.Start
                ) {
                    if (isCompact) {
                        TvText(
                            item.title,
                            color = Color.White,
                            style = TvMaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("compose-tv-featured-title")
                        )
                    } else {
                        if (!compactHeroCopy) {
                            TvText(
                                "DESTAQUE",
                                color = Color(0xFFC4B5FD),
                                style = TvMaterialTheme.typography.labelLarge
                            )
                        }
                        if (!item.logo.isNullOrBlank()) {
                            AsyncImage(
                                model = item.logo,
                                contentDescription = "Logo de ${item.title}",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(effectiveHeroLogoHeightDp.dp),
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.CenterStart
                            )
                        } else {
                            TvText(
                                item.title,
                                color = Color.White,
                                style = if (compactHeroCopy) {
                                    TvMaterialTheme.typography.headlineSmall
                                } else {
                                    TvMaterialTheme.typography.headlineMedium
                                },
                                maxLines = if (compactHeroCopy) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("compose-tv-featured-title")
                            )
                        }
                        TvText(
                            item.genres.take(3).joinToString("  ·  ").ifBlank { item.subtitle },
                            color = Color(0xFFE2E8F0),
                            style = if (compactHeroCopy) {
                                TvMaterialTheme.typography.bodyMedium
                            } else {
                                TvMaterialTheme.typography.bodyLarge
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TvText(
                            "Ver detalhes",
                            color = Color(0xFFDDD6FE),
                            style = TvMaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            modifier = Modifier.testTag("compose-tv-featured-cta")
                        )
                    }
                }
            }
        }
        if (slideCount > 1 && !isCompact) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("compose-tv-featured-indicators"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(slideCount) { index ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = indicatorHorizontalPadding)
                            .width(
                                if (index == slideIndex) {
                                    indicatorActiveWidth
                                } else {
                                    indicatorInactiveWidth
                                }
                            )
                            .height(indicatorHeight)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (index == slideIndex) Color.White else Color(0xFF64748B)
                            )
                    )
                }
            }
        }
    }
}

@OptIn(
    ExperimentalComposeUiApi::class,
    ExperimentalFoundationApi::class,
    ExperimentalTvMaterial3Api::class
)
@Composable
internal fun CineHubTvSessionScreen(
    isActivityResumed: Boolean = true,
    snapshot: ComposeSessionSnapshot,
    initialHomeUiState: ComposeHomeUiState,
    onHomeUiStateChanged: (ComposeHomeUiState) -> Unit,
    onNavigate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelect: (PreviewItem) -> Unit,
    onStreamSelect: (String, String, String, String) -> Unit,
    onStreamPick: (Int, String) -> Unit,
    onAddonAction: (String, String) -> Unit,
    onAddonManualInstall: (String) -> Unit,
    onTelemetryConsent: (Boolean) -> Unit,
    onHomeRetry: (String) -> Unit = {}
) {
    var query by remember(snapshot.screen) { mutableStateOf("") }
    var manualUrl by remember(snapshot.screen) { mutableStateOf("") }
    var communityQuery by remember(snapshot.screen) { mutableStateOf("") }
    // Preserve Home selection and focus across snapshot updates and Activity recreation.
    var selectedCategory by rememberSaveable {
        mutableStateOf(initialHomeUiState.selectedCategory)
    }
    var focusedCategoryIndex by rememberSaveable {
        mutableIntStateOf(initialHomeUiState.focusedCategoryIndex)
    }
    var focusedHomeTarget by rememberSaveable {
        mutableStateOf(initialHomeUiState.focusedHomeTarget)
    }
    var focusedItemKey by rememberSaveable {
        mutableStateOf(initialHomeUiState.focusedCatalogItemKey)
    }
    var focusedDpadTarget by rememberSaveable { mutableStateOf("root_back") }
    val visibleCatalogs = remember(snapshot.catalogs, selectedCategory, snapshot.screen) {
        if (snapshot.screen == "home") {
            filterPreviewCatalogs(snapshot.catalogs, selectedCategory)
        } else {
            snapshot.catalogs
        }
    }
    val rootFocusRequester = remember { FocusRequester() }
    val firstFocusRequester = remember { FocusRequester() }
    val featuredFocusRequester = remember { FocusRequester() }
    val homeRetryFocusRequester = remember { FocusRequester() }
    val navigationFocusRequesters = remember { List(6) { FocusRequester() } }
    val topSearchFocusRequester = remember { FocusRequester() }
    val featuredItems = remember(visibleCatalogs) {
        visibleCatalogs.flatMap { it.items }.take(5)
    }
    var featuredIndex by rememberSaveable(selectedCategory) {
        mutableIntStateOf(
            if (selectedCategory == initialHomeUiState.selectedCategory) {
                initialHomeUiState.featuredIndex
            } else {
                0
            }
        )
    }
    LaunchedEffect(
        selectedCategory,
        featuredIndex,
        focusedCategoryIndex,
        focusedHomeTarget,
        focusedItemKey
    ) {
        onHomeUiStateChanged(
            ComposeHomeUiState(
                selectedCategory = selectedCategory,
                featuredIndex = featuredIndex,
                focusedCategoryIndex = focusedCategoryIndex,
                focusedHomeTarget = focusedHomeTarget,
                focusedCatalogItemKey = focusedItemKey
            )
        )
    }
    LaunchedEffect(snapshot.screen, featuredItems.size) {
        if (snapshot.screen == "home") {
            if (featuredItems.isEmpty()) {
                featuredIndex = 0
            } else if (featuredIndex >= featuredItems.size) {
                featuredIndex %= featuredItems.size
            }
        }
    }
    LaunchedEffect(snapshot.screen, featuredItems, isActivityResumed) {
        if (snapshot.screen != "home" || !isActivityResumed) return@LaunchedEffect
        if (featuredItems.size > 1) {
            while (true) {
                delay(8_000)
                featuredIndex = (featuredIndex + 1) % featuredItems.size
            }
        } else {
            featuredIndex = 0
        }
    }
    val featuredItem = featuredItems.getOrNull(featuredIndex)
        ?: featuredItems.firstOrNull()
    // Cada categoria mantém seu próprio requester para preservar o retorno do foco.
    val categoryRequesters = remember { List(3) { FocusRequester() } }
    val catalogListFocusRequester = remember { FocusRequester() }
    val catalogListState = rememberLazyListState()
    val catalogRowStates = remember {
        mutableMapOf<String, androidx.compose.foundation.lazy.LazyListState>()
    }
    val focusMap = remember { mutableMapOf<String, FocusRequester>() }
    var restoredCatalogKey by remember { mutableStateOf<String?>(null) }
    val firstCatalogFocusRequester = remember { FocusRequester() }
    val secondCatalogFocusRequester = remember { FocusRequester() }
    val streamsListFocusRequester = remember { FocusRequester() }
    val firstStreamFocusRequester = remember { FocusRequester() }
    val episodesListFocusRequester = remember { FocusRequester() }
    val episodesListState = rememberLazyListState()
    val episodeItemFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var lastFocusedEpisodeKey by remember { mutableStateOf<String?>(null) }
    val firstEpisodeFocusRequester = remember { FocusRequester() }
    val secondEpisodeFocusRequester = remember { FocusRequester() }
    val searchListFocusRequester = remember { FocusRequester() }
    val firstSearchItemFocusRequester = remember { FocusRequester() }
    val addonsListFocusRequester = remember { FocusRequester() }
    val firstAddonFocusRequester = remember { FocusRequester() }
    val inputModeManager = LocalInputModeManager.current
    val composeHostView = LocalView.current
    var initialFocusObserved by remember(snapshot.screen) { mutableStateOf(false) }
    var initialFocusRequestSubmitted by remember(snapshot.screen) { mutableStateOf(false) }
    var initialFocusTarget by remember(
        snapshot.screen,
        featuredItem?.id,
        visibleCatalogs.size,
        snapshot.detail?.id,
        snapshot.telemetryConsentRequired
    ) { mutableStateOf<FocusRequester?>(null) }
    val firstVisibleCatalogIndexForFocus = visibleCatalogs.indexOfFirst { it.items.isNotEmpty() }
    val visibleEpisodesToRestore = snapshot.detail?.episodes
        ?.take(CineHubComposeShellActivity.MAX_DETAIL_EPISODES)
        .orEmpty()
    val episodePositionToRestore = remember(visibleEpisodesToRestore, lastFocusedEpisodeKey) {
        var targetIndex: Int? = null
        visibleEpisodesToRestore.forEachIndexed { index, episode ->
            if ("episode-${episode.id}-$index" == lastFocusedEpisodeKey) {
                targetIndex = index
            }
        }
        targetIndex
    }
    val catalogRestorePosition = remember(visibleCatalogs, focusedItemKey) {
        var target: Pair<Int, Int>? = null
        visibleCatalogs.forEachIndexed { catalogIndex, catalog ->
            catalog.items.forEachIndexed { itemIndex, item ->
                val catalogIdentity = catalog.id.ifBlank { "$catalogIndex-${catalog.title}" }
                val itemKey = catalogItemFocusKey(catalogIdentity, item)
                if (itemKey == focusedItemKey) target = catalogIndex to itemIndex
            }
        }
        target
    }
    LaunchedEffect(snapshot.screen) {
        if (snapshot.screen != "home") {
            restoredCatalogKey = null
        }
    }
    LaunchedEffect(snapshot.screen, focusedItemKey, catalogRestorePosition) {
        val itemKey = focusedItemKey
        val target = catalogRestorePosition
        if (
            snapshot.screen == "home" &&
            focusedHomeTarget == "catalog" &&
            itemKey != null &&
            target != null
        ) {
            val (catalogIndex, itemIndex) = target
            val catalog = visibleCatalogs.getOrNull(catalogIndex)
            if (catalog != null) {
                val catalogIdentity = catalog.id.ifBlank { "$catalogIndex-${catalog.title}" }
                val rowKey = "catalog-section-$catalogIdentity"
                catalogListState.scrollToItem(catalogIndex)
                var rowState = catalogRowStates[rowKey]
                repeat(12) {
                    if (rowState == null) {
                        withFrameNanos { }
                        rowState = catalogRowStates[rowKey]
                    }
                }
                rowState?.scrollToItem(itemIndex)
                var itemFocusRequester = focusMap[itemKey]
                repeat(12) {
                    if (itemFocusRequester == null) {
                        withFrameNanos { }
                        itemFocusRequester = focusMap[itemKey]
                    }
                }
                var focusRequestAttempts = 0
                for (attempt in 0 until 12) {
                    if (restoredCatalogKey == itemKey) break
                    withFrameNanos { }
                    val attachedRequester = focusMap[itemKey]
                    if (attachedRequester != null) {
                        itemFocusRequester = attachedRequester
                        focusRequestAttempts += 1
                        runCatching { attachedRequester.requestFocus() }
                            .onFailure { error ->
                                Log.w(
                                    "CineHubFocusDiag",
                                    "catalog focus request failed key=$itemKey " +
                                        "attempt=${attempt + 1}",
                                    error
                                )
                            }
                    }
                }
                Log.i(
                    "CineHubFocusDiag",
                    "tv restore catalog key=$itemKey rowReady=${rowState != null} " +
                        "requesterAttached=${itemFocusRequester != null} " +
                        "attempts=$focusRequestAttempts " +
                        "focusConfirmed=${restoredCatalogKey == itemKey}"
                )
            }
        }
    }
    LaunchedEffect(snapshot.screen, lastFocusedEpisodeKey, episodePositionToRestore) {
        val episodeKey = lastFocusedEpisodeKey
        val targetIndex = episodePositionToRestore
        if (snapshot.screen == "details" && episodeKey != null && targetIndex != null) {
            episodesListState.scrollToItem(targetIndex)
            var itemFocusRequester = episodeItemFocusRequesters[episodeKey]
            repeat(12) {
                if (itemFocusRequester == null) {
                    withFrameNanos { }
                    itemFocusRequester = episodeItemFocusRequesters[episodeKey]
                }
            }
            val requestSucceeded = itemFocusRequester
                ?.let { requester ->
                    runCatching { requester.requestFocus() }.getOrDefault(false)
                }
                ?: false
            Log.i(
                "CineHubFocusDiag",
                "tv restore episode key=$episodeKey index=$targetIndex " +
                    "requesterReady=${itemFocusRequester != null} " +
                    "requestSucceeded=$requestSucceeded"
            )
        }
    }
    val restoringCatalogItem =
        snapshot.screen == "home" &&
            focusedHomeTarget == "catalog" &&
            focusedItemKey != null &&
            catalogRestorePosition != null &&
            restoredCatalogKey != focusedItemKey
    val restoringEpisode =
        snapshot.screen == "details" &&
            lastFocusedEpisodeKey != null &&
            episodePositionToRestore != null

    // The initial request can run before Android grants window focus. Retry only
    // until Compose confirms real focus; never request again after D-pad navigation.
    LaunchedEffect(
        initialFocusTarget,
        initialFocusObserved,
        restoringCatalogItem,
        restoringEpisode
    ) {
        val target = initialFocusTarget
        if (
            target != null &&
            !initialFocusObserved &&
            !restoringCatalogItem &&
            !restoringEpisode
        ) {
            repeat(12) { attempt ->
                withFrameNanos { }
                if (initialFocusObserved) return@LaunchedEffect
                if (composeHostView.isAttachedToWindow && composeHostView.hasWindowFocus()) {
                    runCatching {
                        inputModeManager.requestInputMode(InputMode.Keyboard)
                    }
                    val requestSucceeded = runCatching { target.requestFocus() }.isSuccess
                    initialFocusRequestSubmitted = requestSucceeded
                    Log.i(
                        "CineHubFocusDiag",
                        "tv initial focus attempt=${attempt + 1} " +
                            "requestSucceeded=$requestSucceeded " +
                            "windowFocus=${composeHostView.hasWindowFocus()} " +
                            "targetReady=true"
                    )
                }
            }
        }
    }

    DisposableEffect(
        composeHostView,
        initialFocusTarget,
        initialFocusObserved,
        restoringCatalogItem,
        restoringEpisode
    ) {
        val target = initialFocusTarget
        if (
            target == null ||
            initialFocusObserved ||
            restoringCatalogItem ||
            restoringEpisode
        ) {
            onDispose {}
        } else {
            fun retryAfterWindowFocus() {
                composeHostView.post {
                    if (
                        !initialFocusObserved &&
                        !initialFocusRequestSubmitted &&
                        composeHostView.isAttachedToWindow &&
                        composeHostView.hasWindowFocus()
                    ) {
                        runCatching {
                            inputModeManager.requestInputMode(InputMode.Keyboard)
                        }
                        val requestSucceeded = runCatching { target.requestFocus() }.isSuccess
                        initialFocusRequestSubmitted = requestSucceeded
                        Log.i(
                            "CineHubFocusDiag",
                            "tv initial focus window_retry requestSucceeded=$requestSucceeded"
                        )
                    }
                }
            }

            val observer = composeHostView.viewTreeObserver
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (hasFocus && !initialFocusObserved) {
                    initialFocusRequestSubmitted = false
                    retryAfterWindowFocus()
                } else if (!hasFocus && !initialFocusObserved) {
                    initialFocusRequestSubmitted = false
                }
            }
            observer.addOnWindowFocusChangeListener(focusListener)
            retryAfterWindowFocus()

            onDispose {
                if (observer.isAlive) observer.removeOnWindowFocusChangeListener(focusListener)
            }
        }
    }
    if (snapshot.screen == "home" && snapshot.telemetryConsentRequired) {
        CineHubTvTelemetryConsent(message = snapshot.message, onDecision = onTelemetryConsent)
        return
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(Color(0xFF090B12)).testTag("compose-tv-root")
    ) {
        val displayProfile = remember(maxWidth, maxHeight) {
            resolveCineHubTvDisplayProfile(
                widthDp = maxWidth.value.toInt(),
                heightDp = maxHeight.value.toInt()
            )
        }
        var mainContentWidthPx by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        val measuredMainContentWidthDp = with(density) { mainContentWidthPx.toDp() }.value
        val mainContentAvailableWidthDp = if (mainContentWidthPx > 0) {
            measuredMainContentWidthDp
        } else {
            (
                maxWidth.value -
                    2f * displayProfile.safeHorizontalMarginDp -
                    displayProfile.navigationRailWidthDp
                ).coerceAtLeast(0f)
        }
        val mainContentAvailableHeightDp =
            (maxHeight.value - 2f * displayProfile.safeVerticalMarginDp).coerceAtLeast(0f)
        val mainContentSectionSpacingDp =
            (mainContentAvailableHeightDp * 0.0185f).roundToInt().coerceAtLeast(0)
        val mainContentHorizontalSpacingDp =
            (mainContentAvailableWidthDp * 0.0125f).coerceAtLeast(0f)
        val mainContentFieldVerticalPaddingDp =
            (mainContentAvailableHeightDp * 0.018f).coerceAtLeast(0f)
        val mainContentControlSizeDp =
            (minOf(mainContentAvailableWidthDp, mainContentAvailableHeightDp) * 0.03f)
                .coerceAtLeast(0f)
        val mainContentIndicatorStrokeWidthDp =
            (mainContentControlSizeDp * 0.08f).coerceAtLeast(0f)
        val mainContentPosterCornerRadiusDp =
            (mainContentControlSizeDp * 0.24f).coerceAtLeast(0f)
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    horizontal = displayProfile.safeHorizontalMarginDp.dp,
                    vertical = displayProfile.safeVerticalMarginDp.dp
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .wrapContentWidth()
                    .focusGroup()
                    .testTag("compose-tv-navigation-rail"),
                verticalArrangement = Arrangement.spacedBy(mainContentSectionSpacingDp.dp)
            ) {
                TvText(
                    "CineHub",
                    style = TvMaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    modifier = Modifier
                        .padding(bottom = mainContentSectionSpacingDp.dp)
                        .testTag("compose-tv-rail-brand")
                )
                listOf(
                    "home" to "Início",
                    "search" to "Pesquisar",
                    "library" to "Biblioteca",
                    "addons" to "Addons",
                    "settings" to "Configurações"
                ).forEachIndexed { index, (route, label) ->
                    TvButton(
                        onClick = { onNavigate(route) },
                        modifier = Modifier
                            .focusRequester(navigationFocusRequesters[index])
                            .dpadRoute(
                                up = navigationFocusRequesters.getOrNull(index - 1),
                                down = navigationFocusRequesters[index + 1],
                                right = firstFocusRequester
                            )
                            .testTag("compose-tv-nav-$route")
                    ) {
                        TvText(if (snapshot.screen == route) "●  $label" else label)
                    }
                }
                Spacer(Modifier.weight(1f))
                TvButton(
                    onClick = { onNavigate("home_customize") },
                    modifier = Modifier
                        .focusRequester(navigationFocusRequesters[5])
                        .dpadRoute(
                            up = navigationFocusRequesters[4],
                            right = firstFocusRequester
                        )
                        .testTag("compose-tv-nav-home-customize")
                ) {
                    TvText("Personalizar Home")
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRequester(rootFocusRequester)
                    .onGloballyPositioned { mainContentWidthPx = it.size.width }
                    .focusGroup()
                    .testTag("compose-tv-main-content"),
                verticalArrangement = Arrangement.spacedBy(mainContentSectionSpacingDp.dp)
            ) {
                Row(
                    modifier = Modifier.testTag("compose-tv-main-header"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (snapshot.screen != "home") {
                        TvText(
                            "CineHub",
                            style = TvMaterialTheme.typography.titleLarge,
                            color = Color.White,
                            modifier = Modifier.testTag("compose-tv-brand")
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    TvButton(
                        onClick = {
                            rootFocusRequester.saveFocusedChild()
                            onNavigate("back")
                        },
                        modifier = Modifier
                            .focusRequester(firstFocusRequester)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    initialFocusObserved = true
                                    initialFocusRequestSubmitted = false
                                    focusedDpadTarget = "root_back"
                                }
                                Log.i(
                                    "CineHubFocusDiag",
                                    "tv focus target=root_back focused=${it.isFocused} " +
                                        "hasFocus=${it.hasFocus} screen=${snapshot.screen}"
                                )
                            }
                            .onGloballyPositioned {
                                // Home waits for its actual entry target; other screens
                                // enter at Back.
                                if (snapshot.screen != "home") {
                                    initialFocusTarget = firstFocusRequester
                                }
                            }
                            .dpadInputTrace("root_back")
                            .dpadRoute(
                                left = navigationFocusRequesters.first(),
                                right = topSearchFocusRequester,
                                down = when {
                                    snapshot.screen == "home" && featuredItem != null ->
                                        featuredFocusRequester
                                    snapshot.screen == "home" &&
                                        !snapshot.telemetryConsentRequired ->
                                        categoryRequesters[
                                            focusedCategoryIndex.coerceIn(0, 2)
                                        ]
                                    snapshot.screen == "details" &&
                                        snapshot.detail?.episodes?.isNotEmpty() == true ->
                                        firstEpisodeFocusRequester
                                    snapshot.screen == "streams" &&
                                        snapshot.streams?.let { streams ->
                                            !streams.isBusy &&
                                                streams.options.any { it.playable || it.external }
                                        } == true -> firstStreamFocusRequester
                                    else -> null
                                }
                            )
                            .testTag("compose-tv-root-back")
                    ) { TvText("Voltar") }
                    TvButton(
                        onClick = { onNavigate("search") },
                        modifier = Modifier
                            .focusRequester(topSearchFocusRequester)
                            .dpadRoute(
                                left = firstFocusRequester,
                                down = if (snapshot.screen == "home" && featuredItem != null) {
                                    featuredFocusRequester
                                } else {
                                    null
                                }
                            )
                            .testTag("compose-tv-top-search")
                    ) {
                        TvText("Pesquisar")
                    }
                }
                if (snapshot.screen == "home" && featuredItem != null) {
                    val compactHero = focusedHomeTarget != "featured"
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(if (compactHero) 0.22f else 0.45f)
                            .testTag("compose-tv-featured-available-space")
                    ) {
                        CineHubTvFeaturedHero(
                            item = featuredItem,
                            slideIndex = featuredIndex,
                            slideCount = featuredItems.size,
                            heroHeightDp = (
                                maxHeight.value -
                                    if (featuredItems.size > 1 && !compactHero) {
                                        maxHeight.value * 0.12f
                                    } else {
                                        0f
                                    }
                                ).roundToInt(),
                            isCompact = compactHero,
                            heroCopyHorizontalPaddingDp =
                            (maxWidth.value * 0.025f).roundToInt(),
                            heroCopyVerticalPaddingDp =
                            (maxHeight.value * 0.06f).roundToInt(),
                            heroContentSpacingDp = (maxHeight.value * 0.06f).roundToInt(),
                            heroLogoHeightDp = (maxHeight.value * 0.32f).roundToInt(),
                            focusRequester = featuredFocusRequester,
                            onFocusUp = firstFocusRequester,
                            onFocusDown = categoryRequesters[
                                focusedCategoryIndex.coerceIn(0, 2)
                            ],
                            onFocused = {
                                initialFocusObserved = true
                                initialFocusRequestSubmitted = false
                                focusedHomeTarget = "featured"
                                focusedDpadTarget = "featured"
                            },
                            onTargetPositioned = {
                                if (focusedHomeTarget != "category" &&
                                    focusedHomeTarget != "catalog"
                                ) {
                                    initialFocusTarget = featuredFocusRequester
                                }
                            },
                            onSelect = onSelect
                        )
                    }
                }
                if (snapshot.message.isNotBlank()) {
                    TvText(
                        snapshot.message.take(240),
                        color = Color(0xFFFCA5A5)
                    )
                }
                when {
                    snapshot.screen == "home" && snapshot.telemetryConsentRequired -> {
                        TvText(
                            "Ajude a melhorar o CineHub",
                            style = TvMaterialTheme.typography.headlineMedium
                        )
                        TvText(
                            "Você permite o envio de diagnósticos técnicos para ajudar a " +
                                "identificar erros e melhorar o aplicativo?"
                        )
                        TvText(
                            "A participação é opcional e fica desativada por " +
                                "padrão. São enviados " +
                                "somente categorias técnicas de erros, versão do app " +
                                "quando " +
                                "disponível e plataforma. Não enviamos títulos assistidos, " +
                                "histórico, addons, URLs, magnets, arquivos, mensagens brutas " +
                                "ou seu endereço IP para o GitHub."
                        )
                        TvText(
                            "Para limitar abusos, o serviço recebe o endereço de rede " +
                                "da conexão, " +
                                "calcula um hash temporário e mantém essa chave no " +
                                "Cloudflare KV por " +
                                "até 2 minutos. A infraestrutura da Cloudflare também " +
                                "pode processar " +
                                "metadados de conexão. O hash não é incluído nas Issues. " +
                                "O envio pode " +
                                "consumir dados móveis. Você pode mudar sua escolha " +
                                "em Configurações " +
                                "→ Dados e privacidade.",
                            color = Color(0xFF9CA3AF)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(
                                mainContentHorizontalSpacingDp.dp
                            )
                        ) {
                            TvButton(onClick = { onTelemetryConsent(false) }) {
                                TvText("Não permitir")
                            }
                            TvButton(onClick = { onTelemetryConsent(true) }) {
                                TvText("Permitir")
                            }
                        }
                    }

                    snapshot.screen == "addons" -> {
                        val root =
                            remember(snapshot.addonsPayload) {
                                runCatching {
                                    org.json.JSONObject(
                                        snapshot.addonsPayload.orEmpty()
                                    )
                                }.getOrNull()
                            }
                        val installed = root?.optJSONArray("installed") ?: org.json.JSONArray()
                        val community = root?.optJSONArray("community") ?: org.json.JSONArray()
                        val firstCommunityActionIndex = if (installed.length() == 0) {
                            (0 until community.length()).firstOrNull { index ->
                                val entry = community.optJSONObject(index)
                                val name = entry?.optString("name").orEmpty().ifBlank { "Addon" }
                                entry?.optBoolean("installed", false) != true &&
                                    (
                                        communityQuery.isBlank() ||
                                            name.contains(communityQuery, true)
                                        )
                            }
                        } else {
                            null
                        }
                        val hasAddonFocusTarget =
                            installed.length() > 0 || firstCommunityActionIndex != null
                        TvText(
                            "Addons instalados (${installed.length()})",
                            style = TvMaterialTheme.typography.titleLarge
                        )
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(addonsListFocusRequester)
                                .then(
                                    if (hasAddonFocusTarget) {
                                        Modifier.focusRestorer { firstAddonFocusRequester }
                                    } else {
                                        Modifier.focusRestorer()
                                    }
                                ),
                            verticalArrangement = Arrangement.spacedBy(
                                mainContentSectionSpacingDp.dp
                            )
                        ) {
                            itemsIndexed((0 until installed.length()).toList()) { _, index ->
                                val entry = installed.optJSONObject(index)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        TvText(
                                            entry?.optString("name").orEmpty().ifBlank { "Addon" }
                                        )
                                        TvText(
                                            entry?.optString("description").orEmpty(),
                                            color = Color.LightGray
                                        )
                                    }
                                    TvButton(
                                        onClick = {
                                            addonsListFocusRequester.saveFocusedChild()
                                            rootFocusRequester.saveFocusedChild()
                                            onAddonAction(
                                                "remove",
                                                entry?.optString("id").orEmpty()
                                            )
                                        },
                                        modifier = if (index == 0) {
                                            Modifier.focusRequester(firstAddonFocusRequester)
                                        } else {
                                            Modifier
                                        }
                                    ) { TvText("Remover") }
                                }
                            }
                            item {
                                TvText(
                                    "Catálogo da comunidade",
                                    style = TvMaterialTheme.typography.titleLarge
                                )
                            }
                            itemsIndexed((0 until community.length()).toList()) { _, index ->
                                val entry = community.optJSONObject(index)
                                val name = entry?.optString("name").orEmpty().ifBlank { "Addon" }
                                if (
                                    communityQuery.isBlank() ||
                                    name.contains(communityQuery, true)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TvText(name, modifier = Modifier.weight(1f))
                                        TvButton(
                                            enabled = entry?.optBoolean("installed", false) != true,
                                            onClick = {
                                                addonsListFocusRequester.saveFocusedChild()
                                                rootFocusRequester.saveFocusedChild()
                                                onAddonAction(
                                                    "install",
                                                    entry?.optString("id").orEmpty()
                                                )
                                            },
                                            modifier = if (index == firstCommunityActionIndex) {
                                                Modifier.focusRequester(firstAddonFocusRequester)
                                            } else {
                                                Modifier
                                            }
                                        ) { TvText("Instalar") }
                                    }
                                }
                            }
                        }
                        TvText("Buscar addons")
                        BasicTextField(
                            value = communityQuery,
                            onValueChange = {
                                communityQuery = it.take(80)
                            },
                            modifier = Modifier.fillMaxWidth().background(
                                Color(0xFF20283A)
                            ).padding(
                                horizontal = mainContentHorizontalSpacingDp.dp,
                                vertical = mainContentFieldVerticalPaddingDp.dp
                            ),
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White)
                        )
                        TvText("URL de instalação manual")
                        BasicTextField(
                            value = manualUrl,
                            onValueChange = {
                                manualUrl = it.take(2_048)
                            },
                            modifier = Modifier.fillMaxWidth().background(
                                Color(0xFF20283A)
                            ).padding(
                                horizontal = mainContentHorizontalSpacingDp.dp,
                                vertical = mainContentFieldVerticalPaddingDp.dp
                            ),
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White)
                        )
                        TvButton(
                            enabled =
                            manualUrl.startsWith("https://") ||
                                manualUrl.startsWith("http://") ||
                                manualUrl.startsWith("stremio://"),
                            onClick = { onAddonManualInstall(manualUrl.trim()) }
                        ) { TvText("Instalar addon") }
                    }
                    snapshot.screen == "streams" && snapshot.streams != null -> {
                        TvText(
                            snapshot.streams.heading,
                            style = TvMaterialTheme.typography.headlineMedium
                        )
                        TvText(snapshot.streams.title, color = Color.LightGray)
                        if (snapshot.streams.isBusy) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(
                                    mainContentHorizontalSpacingDp.dp
                                )
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .width(mainContentControlSizeDp.dp)
                                        .height(mainContentControlSizeDp.dp),
                                    strokeWidth = mainContentIndicatorStrokeWidthDp.dp
                                )
                                TvText(
                                    snapshot.streams.message.ifBlank { "Preparando torrent…" },
                                    color = Color(0xFFCBD5E1)
                                )
                            }
                        } else if (snapshot.streams.message.isNotBlank()) {
                            TvText(
                                snapshot.streams.message,
                                color = Color(0xFFFCA5A5)
                            )
                        }
                        if (snapshot.streams.errorCount > 0) {
                            TvText(
                                "${snapshot.streams.errorCount} addons não responderam."
                            )
                        }
                        if (!snapshot.streams.isBusy && snapshot.streams.retryLabel.isNotBlank()) {
                            TvButton(
                                onClick = { onStreamPick(-1, "retry") }
                            ) { TvText(snapshot.streams.retryLabel) }
                        }
                        val firstStreamFocusableIndex =
                            snapshot.streams.options.indexOfFirst { it.playable || it.external }
                        LazyColumn(
                            modifier = Modifier.weight(1f)
                                .focusRequester(streamsListFocusRequester)
                                .then(
                                    if (firstStreamFocusableIndex >= 0) {
                                        Modifier.focusRestorer { firstStreamFocusRequester }
                                    } else {
                                        Modifier.focusRestorer()
                                    }
                                ),
                            verticalArrangement = Arrangement.spacedBy(
                                mainContentSectionSpacingDp.dp
                            )
                        ) {
                            itemsIndexed(snapshot.streams.options) { index, option ->
                                TvButton(
                                    enabled = !snapshot.streams.isBusy &&
                                        (option.playable || option.external),
                                    onClick = {
                                        streamsListFocusRequester.saveFocusedChild()
                                        rootFocusRequester.saveFocusedChild()
                                        onStreamPick(
                                            index,
                                            if (option.playable) "play" else "external"
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                        .testTag("compose-stream-option-$index")
                                        .then(
                                            if (index == firstStreamFocusableIndex) {
                                                Modifier
                                                    .focusRequester(firstStreamFocusRequester)
                                                    .dpadRoute(up = firstFocusRequester)
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    Column(Modifier.fillMaxWidth()) {
                                        TvText(option.name)
                                        if (option.title.isNotBlank()) {
                                            TvText(
                                                option.title,
                                                color = Color.LightGray
                                            )
                                        }
                                        if (option.note.isNotBlank()) {
                                            TvText(
                                                option.note,
                                                color = Color.LightGray
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    snapshot.screen == "details" && snapshot.detail != null -> {
                        TvText(
                            snapshot.detail.name,
                            style = TvMaterialTheme.typography.headlineLarge
                        )
                        TvText(snapshot.detail.subtitle, color = Color.LightGray)
                        TvText(snapshot.detail.description, color = Color(0xFFCBD5E1))
                        if (snapshot.detail.episodes.isEmpty()) {
                            TvButton(onClick = {
                                onStreamSelect(
                                    "sources",
                                    snapshot.detail.id,
                                    snapshot.detail.kind,
                                    snapshot.detail.contentKind
                                )
                            }) { TvText("Ver fontes disponíveis") }
                        } else {
                            LazyColumn(
                                state = episodesListState,
                                modifier = Modifier.weight(1f)
                                    .focusRequester(episodesListFocusRequester),
                                verticalArrangement = Arrangement.spacedBy(
                                    mainContentSectionSpacingDp.dp
                                )
                            ) {
                                itemsIndexed(
                                    visibleEpisodesToRestore,
                                    key = { index, episode -> "episode-${episode.id}-$index" }
                                ) { episodeIndex, episode ->
                                    val episodeItemKey = "episode-${episode.id}-$episodeIndex"
                                    val episodeItemFocusRequester = when (episodeIndex) {
                                        0 -> firstEpisodeFocusRequester
                                        1 -> secondEpisodeFocusRequester
                                        else -> remember(episodeItemKey) { FocusRequester() }
                                    }
                                    episodeItemFocusRequesters[episodeItemKey] =
                                        episodeItemFocusRequester
                                    DisposableEffect(episodeItemKey, episodeItemFocusRequester) {
                                        onDispose {
                                            if (
                                                episodeItemFocusRequesters[episodeItemKey] ===
                                                episodeItemFocusRequester
                                            ) {
                                                episodeItemFocusRequesters.remove(episodeItemKey)
                                            }
                                        }
                                    }
                                    // LazyColumn owns vertical traversal so recycled off-screen
                                    // items are never referenced by a stale FocusRequester.
                                    val episodeFocusModifier = Modifier
                                    TvButton(
                                        onClick = {
                                            val kind = ComposeDetailSelectionPolicy.episodeKind(
                                                snapshot.detail.kind,
                                                snapshot.detail.contentKind
                                            )
                                            episodesListFocusRequester.saveFocusedChild()
                                            rootFocusRequester.saveFocusedChild()
                                            onStreamSelect(
                                                "episode",
                                                episode.id,
                                                kind,
                                                snapshot.detail.contentKind
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(episodeItemFocusRequester)
                                            .then(episodeFocusModifier)
                                            .dpadInputTrace("episode:$episodeIndex")
                                            .onFocusChanged { state ->
                                                Log.i(
                                                    "CineHubFocusDiag",
                                                    "tv focus state target=episode:$episodeIndex " +
                                                        "focused=${state.isFocused} " +
                                                        "hasFocus=${state.hasFocus}"
                                                )
                                                if (state.isFocused) {
                                                    focusedDpadTarget = "episode:$episodeIndex"
                                                    lastFocusedEpisodeKey = episodeItemKey
                                                }
                                            }
                                            .testTag("compose-tv-detail-episode-$episodeIndex")
                                    ) {
                                        TvText(
                                            episode.title,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                    snapshot.screen == "search" -> {
                        TvText("Pesquisar em todos os catálogos")
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it.take(200) },
                            modifier = Modifier.fillMaxWidth().background(
                                Color(0xFF20283A)
                            ).padding(
                                horizontal = mainContentHorizontalSpacingDp.dp,
                                vertical = mainContentFieldVerticalPaddingDp.dp
                            ),
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = Color.White,
                                fontSize = 20.sp
                            )
                        )
                        TvButton(
                            enabled = query.isNotBlank(),
                            onClick = { onSearch(query) }
                        ) { TvText("Buscar") }
                        val firstSearchCatalogIndex =
                            snapshot.catalogs.indexOfFirst { it.items.isNotEmpty() }
                        LazyColumn(
                            modifier = Modifier.weight(1f)
                                .focusRequester(searchListFocusRequester)
                                .then(
                                    if (firstSearchCatalogIndex >= 0) {
                                        Modifier.focusRestorer { firstSearchItemFocusRequester }
                                    } else {
                                        Modifier.focusRestorer()
                                    }
                                ),
                            verticalArrangement = Arrangement.spacedBy(
                                mainContentSectionSpacingDp.dp
                            )
                        ) {
                            snapshot.catalogs.forEachIndexed { catalogIndex, catalog ->
                                item(key = "search-header-$catalogIndex-${catalog.title}") {
                                    TvText(
                                        catalog.title,
                                        style = TvMaterialTheme.typography.titleLarge
                                    )
                                }
                                itemsIndexed(
                                    catalog.items,
                                    key = { itemIndex, item ->
                                        "search-item-$catalogIndex-${item.id}-$itemIndex"
                                    }
                                ) { itemIndex, item ->
                                    TvButton(
                                        onClick = {
                                            searchListFocusRequester.saveFocusedChild()
                                            rootFocusRequester.saveFocusedChild()
                                            onSelect(item)
                                        },
                                        modifier = Modifier.fillMaxWidth().then(
                                            if (catalogIndex == firstSearchCatalogIndex &&
                                                itemIndex == 0
                                            ) {
                                                Modifier.focusRequester(
                                                    firstSearchItemFocusRequester
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(
                                                mainContentHorizontalSpacingDp.dp
                                            ),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (item.poster != null) {
                                                AsyncImage(
                                                    model = item.poster,
                                                    contentDescription = "Pôster de ${item.title}",
                                                    modifier = Modifier
                                                        .width(
                                                            displayProfile.libraryPosterWidthDp.dp
                                                        )
                                                        .height(
                                                            displayProfile.libraryPosterHeightDp.dp
                                                        )
                                                        .clip(
                                                            RoundedCornerShape(
                                                                mainContentPosterCornerRadiusDp.dp
                                                            )
                                                        ),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }
                                            Column(Modifier.weight(1f)) {
                                                TvText(item.title)
                                                if (item.subtitle.isNotBlank()) {
                                                    TvText(item.subtitle, color = Color.LightGray)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        val firstVisibleCatalogIndex =
                            visibleCatalogs.indexOfFirst { it.items.isNotEmpty() }
                        if (snapshot.screen == "home") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusGroup()
                                    .testTag("compose-tv-category-actions"),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                listOf(
                                    "movie" to "Filmes",
                                    "series" to "Séries",
                                    "anime" to "Animes"
                                )
                                    .forEachIndexed { index, (category, label) ->
                                        TvButton(
                                            onClick = { selectedCategory = category },
                                            modifier = Modifier
                                                .focusRequester(categoryRequesters[index])
                                                .onGloballyPositioned {
                                                    if (
                                                        (
                                                            featuredItem == null ||
                                                                focusedHomeTarget == "category"
                                                            ) &&
                                                        index == focusedCategoryIndex.coerceIn(
                                                            0,
                                                            2
                                                        )
                                                    ) {
                                                        initialFocusTarget =
                                                            categoryRequesters[index]
                                                    }
                                                }
                                                .onFocusChanged { state ->
                                                    if (state.isFocused) {
                                                        initialFocusObserved = true
                                                        initialFocusRequestSubmitted = false
                                                        focusedDpadTarget = "category:$index"
                                                        focusedHomeTarget = "category"
                                                        focusedCategoryIndex = index
                                                        Log.i(
                                                            "CineHubFocusDiag",
                                                            "tv focus target=category_$category " +
                                                                "focused=true"
                                                        )
                                                    }
                                                }
                                                .dpadInputTrace("category:$category")
                                                .onPreviewKeyEvent { event ->
                                                    val nativeEvent = event.nativeKeyEvent
                                                    when (nativeEvent.keyCode) {
                                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                                        KeyEvent.KEYCODE_ENTER,
                                                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                                                            if (
                                                                nativeEvent.action ==
                                                                KeyEvent.ACTION_UP
                                                            ) {
                                                                selectedCategory = category
                                                            }
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                }
                                                .semantics {
                                                    selected = selectedCategory == category
                                                }
                                                .dpadRoute(
                                                    up = if (featuredItem != null) {
                                                        featuredFocusRequester
                                                    } else {
                                                        firstFocusRequester
                                                    },
                                                    down = if (
                                                        category == selectedCategory &&
                                                        (
                                                            selectedCategory in
                                                                snapshot.homeLoadState
                                                                    .failedKinds ||
                                                                selectedCategory in
                                                                snapshot.homeLoadState.retryingKinds
                                                            )
                                                    ) {
                                                        homeRetryFocusRequester
                                                    } else if (firstVisibleCatalogIndex >= 0) {
                                                        firstCatalogFocusRequester
                                                    } else {
                                                        null
                                                    },
                                                    left = categoryRequesters.getOrNull(
                                                        index - 1
                                                    ),
                                                    right = categoryRequesters.getOrNull(
                                                        index + 1
                                                    )
                                                )
                                                .testTag("compose-category-$category")
                                        ) {
                                            TvText(
                                                if (selectedCategory == category) {
                                                    "✓ $label"
                                                } else {
                                                    label
                                                }
                                            )
                                        }
                                    }
                            }
                        }
                        if (snapshot.screen == "home") {
                            ComposeHomeLoadStatus(
                                state = snapshot.homeLoadState,
                                selectedCategory = selectedCategory,
                                isGoogleTv = true,
                                onRetry = onHomeRetry,
                                retryFocusRequester = homeRetryFocusRequester,
                                retryUpFocusRequester = categoryRequesters[
                                    focusedCategoryIndex.coerceIn(0, 2)
                                ],
                                retryDownFocusRequester = if (firstVisibleCatalogIndex >= 0) {
                                    firstCatalogFocusRequester
                                } else {
                                    null
                                }
                            )
                        }
                        if (
                            visibleCatalogs.isEmpty() &&
                            selectedCategory !in snapshot.homeLoadState.pendingKinds &&
                            selectedCategory !in snapshot.homeLoadState.failedKinds
                        ) {
                            TvText(
                                if (snapshot.screen == "home") {
                                    "Nenhum título disponível nesta categoria."
                                } else {
                                    "Nenhum catálogo disponível."
                                }
                            )
                        }
                        BoxWithConstraints(
                            modifier = Modifier.weight(1f).fillMaxWidth()
                                .testTag("compose-tv-catalog-constraint-space")
                        ) {
                            // The catalog list uses its own finite measured viewport.
                            val catalogSectionSpacingDp =
                                (maxHeight.value * 0.037f).roundToInt().coerceAtLeast(0)
                            val catalogHeaderSpacingDp =
                                (catalogSectionSpacingDp / 2f).roundToInt()
                            val catalogBringIntoViewSpec = remember {
                                object : BringIntoViewSpec {
                                    override fun calculateScrollDistance(
                                        offset: Float,
                                        size: Float,
                                        containerSize: Float
                                    ): Float {
                                        val desiredLeadingEdge = containerSize * 0.3f
                                        val maximumLeadingEdge =
                                            (containerSize - size).coerceAtLeast(0f)
                                        return offset - desiredLeadingEdge.coerceAtMost(
                                            maximumLeadingEdge
                                        )
                                    }
                                }
                            }
                            CompositionLocalProvider(
                                LocalBringIntoViewSpec provides catalogBringIntoViewSpec
                            ) {
                                LazyColumn(
                                    state = catalogListState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .focusRequester(catalogListFocusRequester)
                                        .then(
                                            if (firstVisibleCatalogIndex >= 0) {
                                                Modifier.focusRestorer(
                                                    fallback = firstCatalogFocusRequester
                                                )
                                            } else {
                                                Modifier.focusRestorer()
                                            }
                                        )
                                        .testTag("compose-tv-catalog-viewport"),
                                    verticalArrangement = Arrangement.spacedBy(
                                        catalogSectionSpacingDp.dp
                                    )
                                ) {
                                    itemsIndexed(
                                        visibleCatalogs,
                                        key = { catalogIndex, catalog ->
                                            "catalog-section-${catalog.id.ifBlank {
                                                "$catalogIndex-${catalog.title}"
                                            }}"
                                        }
                                    ) { catalogIndex, catalog ->
                                        val catalogIdentity = catalog.id.ifBlank {
                                            "$catalogIndex-${catalog.title}"
                                        }
                                        val rowKey = "catalog-section-$catalogIdentity"
                                        val rowState = rememberLazyListState()
                                        DisposableEffect(rowKey, rowState) {
                                            catalogRowStates[rowKey] = rowState
                                            onDispose {
                                                if (catalogRowStates[rowKey] === rowState) {
                                                    catalogRowStates.remove(rowKey)
                                                }
                                            }
                                        }
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(
                                                catalogHeaderSpacingDp.dp
                                            )
                                        ) {
                                            TvText(
                                                catalog.title,
                                                style = TvMaterialTheme.typography.titleLarge,
                                                color = Color(0xFFB69CFF),
                                                modifier = Modifier.testTag(
                                                    "compose-tv-catalog-section-title-" +
                                                        catalogIdentity
                                                )
                                            )
                                            if (catalog.items.isEmpty()) {
                                                if (
                                                    snapshot.screen != "home" ||
                                                    (
                                                        selectedCategory !in
                                                            snapshot.homeLoadState.pendingKinds &&
                                                            selectedCategory !in
                                                            snapshot.homeLoadState.failedKinds
                                                        )
                                                ) {
                                                    TvText(
                                                        "Nenhum título disponível nesta seção.",
                                                        color = Color(0xFF94A3B8)
                                                    )
                                                }
                                            } else {
                                                BoxWithConstraints(
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    // Use this row viewport for horizontal gutters.
                                                    val catalogCardSpacingDp =
                                                        (maxWidth.value * 0.0167f).roundToInt()
                                                    val inset = (catalogCardSpacingDp / 2).dp
                                                    val previewInset = catalogCardSpacingDp / 2
                                                    val previewGap = catalogHeaderSpacingDp / 3
                                                    val rowTag = catalogRowTag(catalogIdentity)
                                                    val t = TvMaterialTheme.typography.titleMedium
                                                    val s = TvMaterialTheme.typography.bodySmall
                                                    CompositionLocalProvider(
                                                        LocalBringIntoViewSpec provides
                                                            CINEHUB_DEFAULT_TV_BRING_INTO_VIEW_SPEC
                                                    ) {
                                                        LazyRow(
                                                            state = rowState,
                                                            contentPadding = PaddingValues(
                                                                start =
                                                                    (catalogCardSpacingDp / 2).dp,
                                                                end =
                                                                    (catalogCardSpacingDp / 2).dp,
                                                                bottom =
                                                                    (
                                                                        catalogHeaderSpacingDp
                                                                            * 1.5f
                                                                    ).dp
                                                            ),
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .focusGroup()
                                                                .testTag(rowTag),
                                                            horizontalArrangement =
                                                                Arrangement.spacedBy(
                                                                catalogCardSpacingDp.dp
                                                            )
                                                        ) {
                                                            itemsIndexed(
                                                                catalog.items,
                                                                key = { _, item ->
                                                                    catalogItemFocusKey(
                                                                        catalogIdentity,
                                                                        item
                                                                    )
                                                                }
                                                            ) { itemIndex, item ->
                                                                val itemKey =
                                                                    catalogItemFocusKey(
                                                                        catalogIdentity,
                                                                        item
                                                                    )
                                                                val isFirstSection =
                                                                    catalogIndex ==
                                                                        firstVisibleCatalogIndex
                                                                val itemFocusRequester = when {
                                                                    isFirstSection &&
                                                                        isFirstItem ->
                                                                        firstCatalogFocusRequester
                                                                    isFirstSection &&
                                                                        isSecondItem ->
                                                                        secondCatalogFocusRequester
                                                                    else -> remember(itemKey) {
                                                                        FocusRequester()
                                                                    }
                                                                }
                                                                DisposableEffect(
                                                                    itemKey,
                                                                    itemFocusRequester
                                                                ) {
                                                                    onDispose {
                                                                        if (
                                                                            focusMap[itemKey] ===
                                                                            itemFocusRequester
                                                                        ) {
                                                                            focusMap
                                                                                .remove(itemKey)
                                                                        }
                                                                    }
                                                                }
                                                                var cardFocused by remember(
                                                                    itemKey
                                                                ) {
                                                                    mutableStateOf(false)
                                                                }
                                                                val isFirstItem = itemIndex == 0
                                                                val isSecondItem = itemIndex == 1
                                                                val target =
                                                                    firstCatalogFocusRequester
                                                                val catalogFocusModifier = when {
                                                                    isFirstSection &&
                                                                        isFirstItem ->
                                                                        Modifier.dpadRoute(
                                                                            up =
                                                                                categoryRequesters[
                                                                                focusedCategoryIndex
                                                                                    .coerceIn(
                                                                                        0,
                                                                                        2
                                                                                    )
                                                                            ]
                                                                        )
                                                                    isFirstSection &&
                                                                        isSecondItem ->
                                                                        Modifier.dpadRoute(
                                                                            left = target
                                                                        )
                                                                    else -> Modifier
                                                                }
                                                                val canRestoreFirst =
                                                                    catalogRestorePosition == null
                                                                val focusTarget =
                                                                    catalogFocusTarget(
                                                                        catalogIndex,
                                                                        itemIndex
                                                                    )
                                                                val cardHasPreview =
                                                                    item.genres.isNotEmpty() ||
                                                                        item.rating.isNotBlank()
                                                                val titleTag =
                                                                    catalogTitleTag(item.id)
                                                                val subtitleTag =
                                                                    catalogSubtitleTag(item.id)
                                                                val isLast =
                                                                    itemKey == focusedItemKey
                                                                val mayUpdateFocusedItem =
                                                                    !restoringCatalogItem || isLast
                                                                ClassicCard(
                                                                    onClick = {
                                                                        catalogListFocusRequester
                                                                            .saveFocusedChild()
                                                                        rootFocusRequester
                                                                            .saveFocusedChild()
                                                                        onSelect(item)
                                                                    },
                                                                    // Keep measured bounds aligned.
                                                                    // Keep focus border visible.
                                                                    scale = TvCardDefaults.scale(
                                                                        focusedScale = 1f
                                                                    ),
                                                                    image = {
                                                                        CineHubTvCatalogImage(
                                                                            item = item,
                                                                            modifier = Modifier
                                                                                .fillMaxWidth()
                                                                        )
                                                                    },
                                                                    title = {
                                                                        TvText(
                                                                            item.title,
                                                                            color = Color.White,
                                                                            style = t,
                                                                            modifier = Modifier
                                                                                .padding(
                                                                                    horizontal =
                                                                                    inset
                                                                                )
                                                                                .testTag(
                                                                                    titleTag
                                                                                )
                                                                        )
                                                                    },
                                                                    subtitle = {
                                                                        if (
                                                                            item.subtitle
                                                                                .isNotBlank()
                                                                        ) {
                                                                            TvText(
                                                                                item.subtitle,
                                                                                color =
                                                                                    Color.LightGray,
                                                                                style = s,
                                                                                modifier = Modifier
                                                                                    .padding(
                                                                                        horizontal =
                                                                                        inset
                                                                                    )
                                                                                    .testTag(
                                                                                        subtitleTag
                                                                                    )
                                                                            )
                                                                        }
                                                                    },
                                                                    description = {
                                                                        if (
                                                                            cardFocused &&
                                                                                cardHasPreview
                                                                        ) {
                                                                            CineHubTvCatalogPreview(
                                                                                item = item,
                                                                                horizontalPadding =
                                                                                previewInset,
                                                                                verticalSpacingDp =
                                                                                previewGap
                                                                            )
                                                                        }
                                                                    },
                                                                    modifier = Modifier
                                                                        .fillParentMaxWidth(
                                                                            fraction = 0.154f
                                                                        )
                                                                        .focusRequester(
                                                                            itemFocusRequester
                                                                        )
                                                                        .then(catalogFocusModifier)
                                                                        .onGloballyPositioned {
                                                                            focusMap[itemKey] =
                                                                                itemFocusRequester
                                                                            if (
                                                                                snapshot.screen ==
                                                                                    "home" &&
                                                                                focusedHomeTarget ==
                                                                                    "catalog" &&
                                                                                "catalog" &&
                                                                                canRestoreFirst &&
                                                                                isFirstSection &&
                                                                                itemIndex == 0
                                                                            ) {
                                                                                initialFocusTarget =
                                                                                    target
                                                                            }
                                                                        }
                                                                        .onFocusChanged { state ->
                                                                            cardFocused =
                                                                                state.isFocused
                                                                            if (
                                                                                state.isFocused &&
                                                                                mayUpdateFocusedItem
                                                                            ) {
                                                                                focusedDpadTarget =
                                                                                    focusTarget
                                                                                focusedHomeTarget =
                                                                                    "catalog"
                                                                                    "catalog"
                                                                                focusedItemKey =
                                                                                    itemKey
                                                                                    itemKey
                                                                                restoredCatalogKey =
                                                                                    itemKey
                                                                                    itemKey
                                                                                Log.i(
                                                                                    FOCUS_LOG_TAG,
                                                                                    "focus=$itemKey"
                                                                                )
                                                                            }
                                                                        }
                                                                        .testTag(
                                                                            when {
                                                                                isFirstSection &&
                                                                                    isFirstItem ->
                                                                                    FIRST_ITEM_TAG
                                                                                isFirstSection &&
                                                                                    isSecondItem ->
                                                                                    SECOND_ITEM_TAG
                                                                                else ->
                                                                                    catalogItemTag(
                                                                                        item.id
                                                                                    )
                                                                            }
                                                                        )
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
