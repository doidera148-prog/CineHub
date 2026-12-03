package com.cinehub.exoplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class CineHubTvDpadTestHostActivity : ComponentActivity() {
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CineHubTvTheme {
                CineHubTvSessionScreen(
                    snapshot = snapshot,
                    onNavigate = {},
                    onSearch = {},
                    onSelect = {},
                    onStreamSelect = { _, _, _, _ -> },
                    onStreamPick = { _, _ -> },
                    onAddonAction = { _, _ -> },
                    onAddonManualInstall = {},
                    onTelemetryConsent = {}
                )
            }
        }
    }
}
