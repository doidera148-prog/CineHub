package com.cinehub.exoplayer

/**
 * Wire contract for the long-lived Compose UI session.
 *
 * Only identifiers and user intent cross this boundary. Media URLs, magnet links,
 * headers, filesystem paths and playback tokens are deliberately absent. A
 * user-entered addon manifest URL is the sole URL exception and is scheme/size
 * checked here before the Rust addon installer performs its own validation.
 */
internal data class ComposeSessionEvent(
    val sessionId: String,
    val sequence: Long,
    val type: String,
    val payload: Map<String, String>
)

internal object ComposeSessionEventPolicy {
    const val MAX_SESSION_ID_CHARS = 64
    const val MAX_PAYLOAD_CHARS = 4_096
    const val MAX_VALUE_CHARS = 2_048

    private val eventFields = mapOf(
        "navigate" to setOf("route"),
        "search_submit" to setOf("query"),
        "detail_open" to setOf("id", "kind", "contentKind"),
        "stream_select" to setOf("action", "id", "kind", "contentKind"),
        "stream_pick" to setOf("index", "action"),
        "library_remove" to setOf("id"),
        "home_preferences_save" to setOf("preferences"),
        "home_catalog_retry" to setOf("kind"),
        "settings_save" to
            setOf(
                "theme",
                "subtitleLanguage",
                "skipSegments",
                "telemetryEnabled",
                "showTorrentStats"
            ),
        "telemetry_consent" to setOf("allowed"),
        "diagnostics_export" to emptySet(),
        "torrent_stats_refresh" to emptySet(),
        "addon_action" to setOf("action", "addonId"),
        "addon_manual_install" to setOf("url"),
        "updater_action" to setOf("action", "value"),
        "focus_changed" to setOf("node"),
        "exit" to emptySet()
    )

    fun normalize(event: ComposeSessionEvent?): ComposeSessionEvent? {
        event ?: return null
        if (!event.sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))) return null
        if (event.sequence <= 0L) return null
        val allowedFields = eventFields[event.type] ?: return null
        if (event.payload.keys != allowedFields) return null
        if (event.payload.values.any { it.isBlank() } &&
            event.type != "exit" &&
            !(
                event.type in setOf("detail_open", "stream_select") &&
                    event.payload["contentKind"] == ""
                )
        ) {
            return null
        }
        if (event.type == "navigate" &&
            event.payload["route"] !in
            setOf("home", "search", "library", "addons", "settings", "home_customize", "back")
        ) {
            return null
        }
        if (event.type == "detail_open" &&
            (
                event.payload["kind"] !in setOf("movie", "series", "anime") ||
                    event.payload["contentKind"] !in setOf("", "anime")
                )
        ) {
            return null
        }
        if (event.type == "stream_select" &&
            (
                event.payload["action"] !in setOf("sources", "episode") ||
                    event.payload["kind"] !in setOf("movie", "series", "anime") ||
                    event.payload["contentKind"] !in setOf("", "anime")
                )
        ) {
            return null
        }
        if (event.type == "stream_pick") {
            val index = event.payload["index"]?.toIntOrNull() ?: return null
            if (event.payload["action"] !in setOf("play", "external", "retry") ||
                index !in -1..199 ||
                (event.payload["action"] == "retry") != (index == -1)
            ) {
                return null
            }
        }
        if (event.type == "home_catalog_retry" &&
            event.payload["kind"] !in setOf("movie", "series", "anime")
        ) {
            return null
        }
        if (event.type == "telemetry_consent" &&
            event.payload["allowed"] !in setOf("true", "false")
        ) {
            return null
        }
        if (event.type == "settings_save" &&
            (
                event.payload["theme"] !in setOf("system", "dark", "light") ||
                    event.payload["subtitleLanguage"] !in setOf("pt", "en", "off") ||
                    event.payload["skipSegments"] !in setOf("true", "false") ||
                    event.payload["telemetryEnabled"] !in setOf("true", "false") ||
                    event.payload["showTorrentStats"] !in setOf("true", "false")
                )
        ) {
            return null
        }
        val maxValueChars = if (event.type == "home_preferences_save") 8_192 else MAX_VALUE_CHARS
        if (event.payload.values.any { it.length > maxValueChars }) return null
        val payloadSize = event.payload.entries.sumOf { it.key.length + it.value.length }
        val maxPayloadChars = if (event.type == "home_preferences_save") {
            8_192
        } else {
            MAX_PAYLOAD_CHARS
        }
        if (payloadSize > maxPayloadChars) return null
        if (event.type == "addon_action" &&
            (
                event.payload["action"] !in setOf("install", "remove") ||
                    !event.payload["addonId"].orEmpty().matches(
                        Regex("(community|installed)-[0-9]{1,3}")
                    )
                )
        ) {
            return null
        }
        if (event.type == "updater_action" &&
            (
                event.payload["action"] !in
                    setOf(
                        "check",
                        "install",
                        "permission",
                        "notifications",
                        "channel",
                        "signature",
                        "copy_signature"
                    ) ||
                    (
                        event.payload["action"] == "channel" &&
                            event.payload["value"] !in setOf("stable", "beta")
                        ) ||
                    (event.payload["action"] != "channel" && event.payload["value"] != "none")
                )
        ) {
            return null
        }
        if (event.type == "addon_manual_install") {
            val url = event.payload["url"].orEmpty()
            if (url.length !in 10..2_048 ||
                !url.matches(Regex("^(https?://|stremio://)[^\\s]+$", RegexOption.IGNORE_CASE)) ||
                Regex("://[^/@]+@").containsMatchIn(url)
            ) {
                return null
            }
        }
        if (event.payload.values.any { value ->
                (value.contains("://") && event.type != "addon_manual_install") ||
                    value.startsWith("magnet:", ignoreCase = true) ||
                    value.contains("Bearer ", ignoreCase = true)
            }
        ) {
            return null
        }

        return event.copy(payload = event.payload.toMap())
    }
}

/**
 * Screens accepted by the long-lived JS -> Compose snapshot contract.
 *
 * Keep this list aligned with parseComposeSessionSnapshot and the native route
 * renderer. Activity-based one-shot screens are intentionally not inferred here.
 */
internal object ComposeSessionScreenPolicy {
    private val supportedScreens = setOf(
        "home",
        "search",
        "details",
        "streams",
        "library",
        "addons",
        "settings",
        "home_customize"
    )

    fun accepts(screen: String): Boolean = screen in supportedScreens
}

/** Rejects duplicate and out-of-order callbacks after Activity recreation/reconnect. */
internal class ComposeSessionSequenceGuard(private val sessionId: String) {
    private var lastSequence = 0L

    fun accept(event: ComposeSessionEvent?): Boolean {
        val normalized = ComposeSessionEventPolicy.normalize(event) ?: return false
        if (normalized.sessionId != sessionId || normalized.sequence <= lastSequence) return false
        lastSequence = normalized.sequence
        return true
    }
}
