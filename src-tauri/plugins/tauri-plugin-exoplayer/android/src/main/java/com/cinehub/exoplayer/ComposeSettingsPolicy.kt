package com.cinehub.exoplayer

internal data class ComposeSettingsState(
    val theme: String,
    val subtitleLanguage: String,
    val skipSegments: Boolean,
    val telemetryEnabled: Boolean,
    val showTorrentStats: Boolean,
)

/** Applies the same allowlist/defaults to every settings snapshot before Compose renders it. */
internal object ComposeSettingsPolicy {
    fun normalize(
        theme: String?,
        subtitleLanguage: String?,
        skipSegments: Boolean?,
        telemetryEnabled: Boolean?,
        showTorrentStats: Boolean? = null,
    ): ComposeSettingsState = ComposeSettingsState(
        theme = theme?.takeIf { it in setOf("system", "dark", "light") } ?: "system",
        subtitleLanguage = subtitleLanguage?.takeIf { it in setOf("pt", "en", "off") } ?: "pt",
        skipSegments = skipSegments ?: true,
        telemetryEnabled = telemetryEnabled ?: false,
        showTorrentStats = showTorrentStats ?: false,
    )
}
