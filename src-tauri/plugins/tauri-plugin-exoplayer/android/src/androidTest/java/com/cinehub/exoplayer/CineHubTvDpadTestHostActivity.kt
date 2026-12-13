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
    internal var lastNavigation by mutableStateOf<String?>(null)
    internal var selectedDetailAction by mutableStateOf<String?>(null)
    internal var selectedDetailId by mutableStateOf<String?>(null)
    internal var selectedDetailKind by mutableStateOf<String?>(null)
    internal var selectedDetailContentKind by mutableStateOf<String?>(null)
    internal var selectedStreamIndex by mutableStateOf<Int?>(null)
    internal var selectedStreamAction by mutableStateOf<String?>(null)

    internal var snapshot by mutableStateOf(
        ComposeSessionSnapshot(
            screen = "home",
            catalogs = listOf(
                PreviewCatalog(
                    "Catálogo de teste",
                    listOf(
                        PreviewItem("tt123", "movie", "", "Primeiro filme", ""),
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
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
                    snapshot = snapshot,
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
                    onTelemetryConsent = {},
                    onDiagnosticsExport = {},
                    onTorrentStatsRefresh = {},
                    onHomePreferencesSave = {}
                )
            }
        }
    }
}
