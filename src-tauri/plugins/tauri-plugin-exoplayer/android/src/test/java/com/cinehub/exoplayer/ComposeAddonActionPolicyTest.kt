package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeAddonActionPolicyTest {
    @Test
    fun acceptsHttpInstallAndNormalizesWhitespace() {
        assertEquals(
            ComposeAddonAction("install", "https://example.com/manifest.json"),
            ComposeAddonActionPolicy.normalize("install", "  https://example.com/manifest.json  ")
        )
    }

    @Test
    fun acceptsStremioSchemeForRustNormalization() {
        assertEquals(
            "stremio://example.com",
            ComposeAddonActionPolicy.normalize("install", "stremio://example.com")?.url
        )
    }

    @Test
    fun acceptsRemoveOnlyWithAnExplicitActionAndUrl() {
        assertEquals(
            "remove",
            ComposeAddonActionPolicy.normalize(
                "remove",
                "https://example.com/manifest.json"
            )?.action
        )
        assertNull(ComposeAddonActionPolicy.normalize("remove", null))
    }

    @Test
    fun rejectsUnknownActionsAndSchemes() {
        assertNull(
            ComposeAddonActionPolicy.normalize("execute", "https://example.com/manifest.json")
        )
        assertNull(ComposeAddonActionPolicy.normalize("install", "file:///etc/passwd"))
        assertNull(ComposeAddonActionPolicy.normalize("install", "javascript:alert(1)"))
    }

    @Test
    fun rejectsBlankWhitespaceAndOversizedUrls() {
        assertNull(ComposeAddonActionPolicy.normalize("install", "  "))
        assertNull(ComposeAddonActionPolicy.normalize("install", "https://exa mple.com"))
        assertNull(
            ComposeAddonActionPolicy.normalize(
                "install",
                "https://example.com/" + "a".repeat(2_048)
            )
        )
    }

    @Test
    fun rejectsMissingOrInvalidAction() {
        assertNull(ComposeAddonActionPolicy.normalize(null, "https://example.com/manifest.json"))
        assertNull(ComposeAddonActionPolicy.normalize("", "https://example.com/manifest.json"))
    }
}
