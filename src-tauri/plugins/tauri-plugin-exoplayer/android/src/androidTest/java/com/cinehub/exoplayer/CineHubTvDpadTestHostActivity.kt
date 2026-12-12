package com.cinehub.exoplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

class CineHubTvDpadTestHostActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SETTINGS_TEST = "com.cinehub.exoplayer.SETTINGS_TEST"
    }

    internal var selectedItemId by mutableStateOf<String?>(null)
    internal var isGoogleTv by mutableStateOf(true)
    internal var lastNavigation by mutableStateOf<String?>(null)
    internal var removedLibraryItemId by mutableStateOf<String?>(null)
    internal var lastSearchQuery by mutableStateOf("")
    internal var lastStreamIndex by mutableStateOf(-1)
    internal var lastStreamAction by mutableStateOf("")
    internal var lastDetailAction by mutableStateOf("")
    internal var lastAddonAction by mutableStateOf("")
    internal var lastSettingsPayload by mutableStateOf("")
    internal var lastTelemetryConsent by mutableStateOf<Boolean?>(null)

    internal var snapshot by mutableStateOf(homeSnapshot())
        private set

    internal fun showSnapshot(value: ComposeSessionSnapshot) {
        snapshot = value
    }

    internal fun showRoute(route: String) {
        lastNavigation = route
        val home = homeSnapshot()
        snapshot = when (route) {
            "home", "back" -> home
            "search" -> home.copy(screen = "search", title = "Pesquisar")
            "details" -> seriesDetailsSnapshot()
            "streams" -> streamsSnapshot()
            "streams-error" -> streamsErrorSnapshot()
            "library" -> home.copy(screen = "library", title = "Minha biblioteca")
            "addons" -> addonsSnapshot()
            "settings" -> settingsSnapshot()
            else -> home
        }
    }

    internal fun selectItem(item: PreviewItem) {
        selectedItemId = item.id
        val videos = if (item.kind == "series" || item.contentKind == "anime") {
            JSONArray()
                .put(
                    JSONObject()
                        .put("id", item.id + ":1:1")
                        .put("title", "Piloto")
                        .put("season", 1)
                        .put("episode", 1)
                )
                .put(
                    JSONObject()
                        .put("id", item.id + ":1:2")
                        .put("title", "Segundo episódio")
                        .put("season", 1)
                        .put("episode", 2)
                )
        } else {
            JSONArray()
        }
        val payload = JSONObject()
            .put("id", item.id)
            .put("kind", item.kind)
            .put("contentKind", item.contentKind)
            .put("name", if (videos.length() > 0) "Anime de teste" else "Filme de teste")
            .put("description", "Sinopse usada somente nos testes de jornada.")
            .put("videos", videos)
            .toString()
        snapshot = requireNotNull(parseComposeSessionSnapshot("details", payload))
    }

    private fun homeSnapshot() = ComposeSessionSnapshot(
        screen = "home",
        title = "CineHub",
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

    private fun seriesDetailsSnapshot(): ComposeSessionSnapshot {
        val videos = JSONArray()
            .put(
                JSONObject()
                    .put("id", "anime-test:1:1")
                    .put("title", "Piloto")
                    .put("season", 1)
                    .put("episode", 1)
            )
            .put(
                JSONObject()
                    .put("id", "anime-test:1:2")
                    .put("title", "Segundo episódio")
                    .put("season", 1)
                    .put("episode", 2)
            )
        val payload = JSONObject()
            .put("id", "anime-test")
            .put("kind", "series")
            .put("contentKind", "anime")
            .put("name", "Anime de teste")
            .put("description", "Sinopse do anime de teste.")
            .put("videos", videos)
            .toString()
        return requireNotNull(parseComposeSessionSnapshot("details", payload))
    }

    private fun streamsSnapshot(): ComposeSessionSnapshot {
        val payload = """
            {
              "heading": "Fontes disponíveis",
              "title": "Filme de teste",
              "retryLabel": "Buscar fontes novamente",
              "errorCount": 0,
              "options": [{
                "name": "Fonte de teste",
                "title": "H.264 · Português",
                "addon": "Addon de teste",
                "note": "Direto",
                "playable": true,
                "external": false
              }]
            }
        """.trimIndent()
        return requireNotNull(parseComposeSessionSnapshot("streams", payload))
    }

    private fun streamsErrorSnapshot(): ComposeSessionSnapshot {
        val payload = """
            {
              "heading": "Fontes disponíveis",
              "title": "Conteúdo sem fontes",
              "retryLabel": "Buscar fontes novamente",
              "errorCount": 1,
              "options": []
            }
        """.trimIndent()
        return requireNotNull(parseComposeSessionSnapshot("streams", payload))
    }

    private fun addonsSnapshot(): ComposeSessionSnapshot {
        val payload = """
            {
              "title": "Addons",
              "installed": [{
                "id": "installed-0",
                "name": "Addon instalado",
                "description": "Addon de teste para a jornada."
              }],
              "community": [{
                "id": "community-0",
                "name": "Addon da comunidade",
                "description": "Fonte demonstrativa.",
                "installed": false
              }],
              "message": "Addons carregados."
            }
        """.trimIndent()
        return requireNotNull(parseComposeSessionSnapshot("addons", payload))
            .copy(catalogs = homeSnapshot().catalogs)
    }

    private fun settingsSnapshot(): ComposeSessionSnapshot {
        val payload = """
            {
              "title": "Configurações",
              "theme": "system",
              "subtitleLanguage": "pt",
              "skipSegments": true,
              "telemetryEnabled": false,
              "updateChannel": "stable"
            }
        """.trimIndent()
        return requireNotNull(parseComposeSessionSnapshot("settings", payload))
            .copy(catalogs = homeSnapshot().catalogs)
    }

    internal var updateChannel by mutableStateOf("stable")
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            if (intent?.hasExtra(EXTRA_SETTINGS_TEST) == true) {
                CineHubTvTheme {
                    CineHubComposeSettings(
                        payload = JSONObject()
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
                    onNavigate = ::showRoute,
                    onSearch = { lastSearchQuery = it },
                    onSelect = ::selectItem,
                    onStreamSelect = { action, id, _, _ ->
                        lastDetailAction = action
                        selectedItemId = id
                        showRoute("streams")
                    },
                    onStreamPick = { index, action ->
                        lastStreamIndex = index
                        lastStreamAction = action
                    },
                    onAddonAction = { action, id ->
                        lastAddonAction = "$action:$id"
                    },
                    onAddonManualInstall = { url ->
                        lastAddonAction = "manual:$url"
                    },
                    onSettingsSave = { lastSettingsPayload = it },
                    onUpdaterAction = { action, value ->
                        if (action == "channel" && value in setOf("stable", "beta")) {
                            updateChannel = value
                        }
                    },
                    onTelemetryConsent = { lastTelemetryConsent = it },
                    onDiagnosticsExport = {},
                    onTorrentStatsRefresh = {},
                    onLibraryRemove = { removedLibraryItemId = it }
                )
            }
        }
    }
}
