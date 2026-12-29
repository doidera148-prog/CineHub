package com.cinehub.exoplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class CineHubTvDpadTestHostActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SETTINGS_TEST = "com.cinehub.exoplayer.SETTINGS_TEST"
    }

    internal var selectedItemId by mutableStateOf<String?>(null)
    internal var isGoogleTv by mutableStateOf(true)
    internal var isActivityResumed by mutableStateOf(false)
        private set
    internal var lastNavigation by mutableStateOf<String?>(null)
    internal var lastHomeRetryKind by mutableStateOf<String?>(null)
    internal var lastHomePreferencesSave by mutableStateOf<String?>(null)
    internal var selectedDetailAction by mutableStateOf<String?>(null)
    internal var selectedDetailId by mutableStateOf<String?>(null)
    internal var selectedDetailKind by mutableStateOf<String?>(null)
    internal var selectedDetailContentKind by mutableStateOf<String?>(null)
    internal var selectedStreamIndex by mutableStateOf<Int?>(null)
    internal var selectedStreamAction by mutableStateOf<String?>(null)
    internal var lastBackEvent by mutableStateOf<String?>(null)
    internal var lastBackPayload by mutableStateOf<Map<String, String>>(emptyMap())
    internal var lastTelemetryConsentDecision by mutableStateOf<Boolean?>(null)
    internal var backSessionId: String? = "compose-test-session-1234567890"

    internal var snapshot by mutableStateOf(
        ComposeSessionSnapshot(
            screen = "home",
            catalogs = listOf(
                PreviewCatalog(
                    "Catálogo de teste",
                    listOf(
                        PreviewItem(
                            "tt123",
                            "movie",
                            "",
                            "Primeiro filme",
                            "",
                            poster = "https://example.com/poster.jpg"
                        ),
                        PreviewItem("tt456", "movie", "", "Segundo filme", ""),
                        PreviewItem("tt789", "series", "", "Série de teste", ""),
                        PreviewItem("anime-1", "series", "anime", "Anime de teste", "")
                    )
                )
            )
        )
    )
        private set

    internal fun showSnapshot(value: ComposeSessionSnapshot) {
        snapshot = value
    }

    internal var updateChannel by mutableStateOf("stable")
        private set

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
    }

    override fun onPause() {
        isActivityResumed = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ComposePlatformHooks.installBackHandler(
            activity = this,
            sessionId = { backSessionId },
            screen = { snapshot.screen },
            emit = { sessionId, event, payload ->
                if (sessionId != backSessionId) {
                    false
                } else {
                    lastBackEvent = event
                    lastBackPayload = payload
                    true
                }
            }
        )
        setContent {
            ProvideCineHubAdaptiveLayout {
                if (intent?.hasExtra(EXTRA_SETTINGS_TEST) == true) {
                    CineHubTvTheme {
                        CineHubComposeSettings(
                            payload = org.json.JSONObject()
                                .put("updateChannel", updateChannel)
                                .toString(),
                            onClose = {},
                            onSave = {},
                            onOpenLibrary = {},
                            onExportDiagnostics = {},
                            onTorrentStatsRefresh = {},
                            onUpdaterAction = { action, value ->
                                if (action == "channel" && value in setOf("stable", "beta")) {
                                    updateChannel = value
                                }
                            },
                            isGoogleTv = true
                        )
                    }
                } else {
                    CineHubPlatformSessionScreen(
                        isGoogleTv = isGoogleTv,
                        isActivityResumed = isActivityResumed,
                        snapshot = snapshot,
                        initialHomeUiState = ComposeHomeUiState(),
                        onHomeUiStateChanged = {},
                        onNavigate = { route ->
                            lastNavigation = route
                            if (route != "back") {
                                showSnapshot(snapshot.copy(screen = route, title = route))
                            }
                        },
                        onSearch = {},
                        onSelect = { selectedItemId = it.id },
                        onStreamSelect = { action, id, kind, contentKind ->
                            selectedDetailAction = action
                            selectedDetailId = id
                            selectedDetailKind = kind
                            selectedDetailContentKind = contentKind
                        },
                        onStreamPick = { index, action ->
                            selectedStreamIndex = index
                            selectedStreamAction = action
                        },
                        onAddonAction = { _, _ -> },
                        onAddonManualInstall = {},
                        onSettingsSave = {},
                        onUpdaterAction = { _, _ -> },
                        onTelemetryConsent = { allowed ->
                            lastTelemetryConsentDecision = allowed
                            showSnapshot(snapshot.copy(telemetryConsentRequired = false))
                        },
                        onDiagnosticsExport = {},
                        onTorrentStatsRefresh = {},
                        onHomePreferencesSave = { lastHomePreferencesSave = it },
                        onHomeRetry = { lastHomeRetryKind = it }
                    )
                }
            }
        }
    }
}
