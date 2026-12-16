package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeSessionEventPolicyTest {
    private fun event(
        sequence: Long = 1,
        type: String = "navigate",
        payload: Map<String, String> = mapOf("route" to "search"),
        sessionId: String = "session_0123456789"
    ) = ComposeSessionEvent(sessionId, sequence, type, payload)

    @Test
    fun acceptsAllowlistedEvent() {
        assertTrue(ComposeSessionEventPolicy.normalize(event()) != null)
    }

    @Test
    fun rejectsUnknownEventAndFields() {
        assertFalse(ComposeSessionEventPolicy.normalize(event(type = "execute")) != null)
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(payload = mapOf("route" to "search", "url" to "https://example.test"))
            ) != null
        )
    }

    @Test
    fun rejectsInvalidSessionAndSequence() {
        assertFalse(ComposeSessionEventPolicy.normalize(event(sessionId = "short")) != null)
        assertFalse(ComposeSessionEventPolicy.normalize(event(sequence = 0)) != null)
    }

    @Test
    fun rejectsSensitiveMediaReferences() {
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "detail_open", payload = mapOf("id" to "magnet:?xt=urn:btih:abc"))
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "search_submit", payload = mapOf("query" to "https://private.test"))
            ) != null
        )
    }

    @Test
    fun rejectsOversizedValues() {
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    payload = mapOf(
                        "route" to "x".repeat(ComposeSessionEventPolicy.MAX_VALUE_CHARS + 1)
                    )
                )
            ) != null
        )
    }

    @Test
    fun validatesHomeCustomizationPayloadAndNavigation() {
        val validPreferences =
            """[{"id":"catalog-0123456789abcdef","hidden":true,"title":"Meus filmes","order":0}]"""
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "home_preferences_save",
                    payload = mapOf("preferences" to validPreferences)
                )
            ) != null
        )
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(type = "navigate", payload = mapOf("route" to "home_customize"))
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "home_preferences_save",
                    payload = mapOf("preferences" to "x".repeat(8_193))
                )
            ) != null
        )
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

    @Test
    fun rejectsMissingRequiredFieldsAndUnknownNavigationRoutes() {
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "search_submit", payload = emptyMap())
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "navigate", payload = mapOf("route" to "open_url"))
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "detail_open", payload = mapOf("id" to "tt123", "kind" to "movie"))
            ) != null
        )
    }

    @Test
    fun validatesConsentAndAdvancedSettingsActions() {
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(type = "telemetry_consent", payload = mapOf("allowed" to "false"))
            ) != null
        )
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(type = "telemetry_consent", payload = mapOf("allowed" to "true"))
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "telemetry_consent", payload = mapOf("allowed" to "yes"))
            ) != null
        )
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(type = "diagnostics_export", payload = emptyMap())
            ) != null
        )
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(type = "torrent_stats_refresh", payload = emptyMap())
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "diagnostics_export",
                    payload = mapOf("url" to "https://example.test")
                )
            ) != null
        )
    }

    @Test
    fun validatesSettingsValues() {
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "settings_save",
                    payload = mapOf(
                        "theme" to "dark",
                        "subtitleLanguage" to "pt",
                        "skipSegments" to "true",
                        "telemetryEnabled" to "maybe",
                        "showTorrentStats" to "false"
                    )
                )
            ) != null
        )
    }

    @Test
    fun rejectsManualAddonCredentialsAndOversizedUrls() {
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "addon_manual_install",
                    payload = mapOf("url" to "https://user:pass@addons.example/manifest.json")
                )
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "addon_manual_install",
                    payload = mapOf("url" to "https://a.example/" + "x".repeat(2_050))
                )
            ) != null
        )
    }

    @Test
    fun validatesAddonActionsAndManualInstallSchemes() {
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "addon_action",
                    payload = mapOf("action" to "install", "addonId" to "community-2")
                )
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "addon_action",
                    payload = mapOf("action" to "install", "addonId" to "https://evil.test")
                )
            ) != null
        )
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "addon_manual_install",
                    payload = mapOf("url" to "https://addons.example/manifest.json")
                )
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "addon_manual_install",
                    payload = mapOf("url" to "file:///etc/passwd")
                )
            ) != null
        )
    }

    @Test
    fun validatesExtendedSettingsBooleans() {
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "settings_save",
                    payload = mapOf(
                        "theme" to "dark",
                        "subtitleLanguage" to "pt",
                        "skipSegments" to "true",
                        "telemetryEnabled" to "false",
                        "showTorrentStats" to "true"
                    )
                )
            ) != null
        )
    }

    @Test
    fun validatesUpdaterActionsAndChannels() {
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "updater_action",
                    payload = mapOf("action" to "check", "value" to "none")
                )
            ) != null
        )
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "updater_action",
                    payload = mapOf("action" to "channel", "value" to "beta")
                )
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "updater_action",
                    payload = mapOf("action" to "channel", "value" to "https://evil.test")
                )
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "updater_action",
                    payload = mapOf("action" to "install", "value" to "beta")
                )
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "updater_action",
                    payload = mapOf("action" to "open_url", "value" to "none")
                )
            ) != null
        )
    }

    @Test
    fun acceptsValidStreamSelectionAndRejectsInvalidActions() {
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "stream_select",
                    payload = mapOf(
                        "action" to "episode",
                        "id" to "episode-1",
                        "kind" to "series",
                        "contentKind" to ""
                    )
                )
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(
                    type = "stream_select",
                    payload = mapOf(
                        "action" to "play-url",
                        "id" to "episode-1",
                        "kind" to "series",
                        "contentKind" to ""
                    )
                )
            ) != null
        )
    }

    @Test
    fun acceptsBoundedStreamPickAndRejectsInvalidIndicesOrActionPairs() {
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(type = "stream_pick", payload = mapOf("index" to "0", "action" to "play"))
            ) != null
        )
        assertTrue(
            ComposeSessionEventPolicy.normalize(
                event(type = "stream_pick", payload = mapOf("index" to "-1", "action" to "retry"))
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "stream_pick", payload = mapOf("index" to "200", "action" to "play"))
            ) != null
        )
        assertFalse(
            ComposeSessionEventPolicy.normalize(
                event(type = "stream_pick", payload = mapOf("index" to "-1", "action" to "play"))
            ) != null
        )
    }

    @Test
    fun sessionScreenAllowlistIncludesEverySupportedComposeRoute() {
        listOf(
            "home",
            "search",
            "details",
            "streams",
            "library",
            "addons",
            "settings",
            "home_customize"
        ).forEach { screen ->
            assertTrue(
                "Expected supported session screen: $screen",
                ComposeSessionScreenPolicy.accepts(screen)
            )
        }
        assertFalse(ComposeSessionScreenPolicy.accepts("open_url"))
        assertFalse(ComposeSessionScreenPolicy.accepts("unknown"))
    }

    @Test
    fun sequenceGuardRejectsDuplicatesOldEventsAndForeignSessions() {
        val guard = ComposeSessionSequenceGuard("session_0123456789")
        assertTrue(guard.accept(event(sequence = 1)))
        assertFalse(guard.accept(event(sequence = 1)))
        assertFalse(guard.accept(event(sequence = 2, sessionId = "session_9876543210")))
        assertTrue(guard.accept(event(sequence = 3)))
        assertFalse(guard.accept(event(sequence = 2)))
    }
}
