package com.cinehub.exoplayer.data.addons.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AddonUrlNormalizerTest {
    @Test
    fun convertsStremioSchemeToHttps() {
        assertEquals(
            "https://addon.example/manifest.json",
            AddonUrlNormalizer.normalize("stremio://addon.example")
        )
        assertEquals(
            "https://addon.example/manifest.json",
            AddonUrlNormalizer.normalize("stremio://addon.example/manifest.json")
        )
    }

    @Test
    fun appendsManifestPathToRootAndCustomPaths() {
        assertEquals(
            "https://addon.example/manifest.json",
            AddonUrlNormalizer.normalize("https://addon.example/")
        )
        assertEquals(
            "https://addon.example/addon/manifest.json",
            AddonUrlNormalizer.normalize("https://addon.example/addon")
        )
    }

    @Test
    fun preservesExistingManifestPathAndQuery() {
        assertEquals(
            "https://addon.example/addon/manifest.json?token=abc",
            AddonUrlNormalizer.normalize(
                "https://addon.example/addon/manifest.json?token=abc"
            )
        )
        assertEquals(
            "https://addon.example/manifest.json?token=abc",
            AddonUrlNormalizer.normalize("https://addon.example?token=abc")
        )
    }

    @Test
    fun removesTrailingSlashesAndFragment() {
        assertEquals(
            "https://addon.example/addon/manifest.json",
            AddonUrlNormalizer.normalize("https://addon.example/addon///#ignored")
        )
        assertEquals(
            "https://addon.example/manifest.json",
            AddonUrlNormalizer.normalize("https://addon.example/manifest.json/#ignored")
        )
    }

    @Test
    fun trimsInputAndCanonicalizesHostAndDefaultPort() {
        assertEquals(
            "https://addon.example/manifest.json",
            AddonUrlNormalizer.normalize("  HTTPS://ADDON.EXAMPLE:443  ")
        )
    }

    @Test
    fun rejectsUnsupportedSchemesCredentialsAndOversizedInput() {
        assertThrows(IllegalArgumentException::class.java) {
            AddonUrlNormalizer.normalize("ftp://addon.example")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AddonUrlNormalizer.normalize("https://user:password@addon.example")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AddonUrlNormalizer.normalize("x".repeat(2_049))
        }
        assertThrows(IllegalArgumentException::class.java) {
            // The Rust contract limits UTF-8 bytes, not Unicode code points.
            AddonUrlNormalizer.normalize("https://a.example/" + "é".repeat(1_020))
        }
        assertThrows(IllegalArgumentException::class.java) {
            AddonUrlNormalizer.normalize("   ")
        }
    }
}
