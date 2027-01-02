package com.cinehub.exoplayer.data.addons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MetaRepositoryTest {
    private val repository = MetaRepository()

    @Test
    fun buildsMetaUrlFromTheOriginalAddonAndEncodesPathSegments() {
        val addon = installedAddon(
            transportUrl = "https://addon.example/cfg/token/manifest.json?key=secret",
            resources = """["catalog", "meta"]"""
        )

        assertEquals(
            "https://addon.example/cfg/token/meta/series/tt123.json?key=secret",
            repository.metaUrl(addon, "series", "tt123")
        )
        assertEquals(
            "https://addon.example/cfg/token/meta/series/anime%20one%2Ftwo.json?key=secret",
            repository.metaUrl(addon, "series", "anime one/two")
        )
    }

    @Test
    fun enforcesDetailedResourceTypeAndIdPrefixBeforeBuildingUrl() {
        val addon = installedAddon(
            resources = """[{"name":"meta","types":["movie"],"idPrefixes":["tt"]}]"""
        )

        assertEquals(
            "https://addon.example/meta/movie/tt123.json",
            repository.metaUrl(addon, "movie", "tt123")
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(addon, "series", "tt123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(addon, "movie", "kitsu123")
        }
    }

    @Test
    fun appliesManifestTypeAndPrefixDefaultsToStringResources() {
        val addon = installedAddon(
            types = """["movie"]""",
            idPrefixes = """["tt"]""",
            resources = """["meta"]"""
        )

        assertEquals(
            "https://addon.example/meta/movie/tt123.json",
            repository.metaUrl(addon, "movie", "tt123")
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(addon, "series", "tt123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(addon, "movie", "kitsu123")
        }
    }

    @Test
    fun detailedResourceFiltersOverrideManifestDefaultsAndCanExplicitlyDenyAll() {
        val addon = installedAddon(
            types = """["movie", "series"]""",
            idPrefixes = """["tt"]""",
            resources = """[{"name":"meta","types":["series"],"idPrefixes":["kitsu"]}]"""
        )

        assertEquals(
            "https://addon.example/meta/series/kitsu123.json",
            repository.metaUrl(addon, "series", "kitsu123")
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(addon, "movie", "tt123")
        }

        val deniedAddon = installedAddon(
            types = """["movie"]""",
            resources = """[{"name":"meta","types":[]}]"""
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(deniedAddon, "movie", "tt123")
        }
    }

    @Test
    fun rejectsMissingMetaResourceAndBlankIdentifiers() {
        val addon = installedAddon(resources = """["catalog"]""")

        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(addon, "movie", "tt123")
        }
        val metaAddon = installedAddon(resources = """["meta"]""")
        assertThrows(IllegalArgumentException::class.java) {
            repository.metaUrl(metaAddon, "movie", " ")
        }
    }

    private fun installedAddon(
        transportUrl: String = "https://addon.example/manifest.json",
        types: String = """["movie", "series"]""",
        idPrefixes: String? = null,
        resources: String
    ): InstalledAddon {
        val prefixField = idPrefixes?.let { """, "idPrefixes": $it""" }.orEmpty()
        val manifest = parseAddonManifest(
            """
            {
              "id": "addon.meta",
              "version": "1",
              "name": "Meta Provider",
              "types": $types$prefixField,
              "resources": $resources
            }
            """.trimIndent()
        )
        return InstalledAddon(transportUrl, manifest)
    }
}
