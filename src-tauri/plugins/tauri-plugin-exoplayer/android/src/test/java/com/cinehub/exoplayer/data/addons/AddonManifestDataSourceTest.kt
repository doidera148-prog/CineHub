package com.cinehub.exoplayer.data.addons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonManifestDataSourceTest {
    @Test
    fun parsesStringAndDetailedResourcesAndCatalogExtras() {
        val manifest = parseAddonManifest(
            """
            {
              "id": "community.animestream",
              "version": "1.6.0",
              "name": "AnimeStream",
              "description": "Anime catalogs",
              "types": ["anime", "series", "movie"],
              "idPrefixes": ["tt", "kitsu", "mal"],
              "resources": [
                "catalog",
                {
                  "name": "meta",
                  "types": ["series", "movie", "anime"],
                  "idPrefixes": ["tt", "kitsu", "mal"]
                }
              ],
              "catalogs": [
                {
                  "type": "anime",
                  "id": "anime-season-releases",
                  "name": "Season Releases",
                  "extra": [
                    {
                      "name": "genre",
                      "options": ["2026 - Fall"],
                      "isRequired": false
                    },
                    {"name": "skip"}
                  ]
                },
                {
                  "type": "series",
                  "id": "anime-series-search",
                  "extra": [
                    {"name": "search", "isRequired": true},
                    {"name": "skip"}
                  ]
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals("community.animestream", manifest.id)
        assertEquals("1.6.0", manifest.version)
        assertEquals("AnimeStream", manifest.name)
        assertEquals(listOf("anime", "series", "movie"), manifest.types)
        assertEquals(2, manifest.resources.size)
        assertTrue(manifest.resources[0] is AddonResource.Name)
        val detailed = manifest.resources[1] as AddonResource.Detailed
        assertEquals("meta", detailed.name)
        assertEquals(listOf("anime", "series", "movie"), manifest.catalogs.map(AddonCatalog::type))
        assertFalse(manifest.catalogs[0].requiresExtra)
        assertTrue(manifest.catalogs[0].supportsSkip)
        assertTrue(manifest.catalogs[1].requiresExtra)
        assertTrue(manifest.catalogs[1].supportsSearch)
        assertEquals(listOf("2026 - Fall"), manifest.catalogs[0].extra[0].options)
    }

    @Test
    fun appliesDefaultsForOptionalManifestFields() {
        val manifest = parseAddonManifest(
            """{"id":"addon.test","version":"1","name":"Test"}"""
        )

        assertEquals(emptyList<String>(), manifest.types)
        assertEquals(emptyList<AddonResource>(), manifest.resources)
        assertEquals(emptyList<AddonCatalog>(), manifest.catalogs)
        assertEquals(null, manifest.description)
        assertEquals(null, manifest.logo)
        assertEquals(null, manifest.idPrefixes)
    }

    @Test
    fun rejectsInvalidRootAndMissingRequiredFields() {
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonManifest("""["not-an-object"]""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonManifest("""{"version":"1","name":"Missing ID"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonManifest("""{"id":" ","version":"1","name":"Invalid ID"}""")
        }
    }

    @Test
    fun rejectsInvalidResourceAndCatalogShapes() {
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonManifest(
                """{"id":"x","version":"1","name":"X","resources":[42]}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonManifest(
                """{"id":"x","version":"1","name":"X","catalogs":[{"id":"missing-type"}]}"""
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonManifest(
                """{"id":"x","version":"1","name":"X","types":[1]}"""
            )
        }
    }
}
