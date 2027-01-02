package com.cinehub.exoplayer.data.addons

import com.cinehub.exoplayer.data.addons.network.AddonHttpDataSource
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCatalogRepositoryTest {
    private val repository = HomeCatalogRepository(
        http = AddonHttpDataSource(),
        json = Json
    )

    @Test
    fun discoversRegularCatalogsAndExcludesRequiredExtras() {
        val addon = installedAddon(
            name = "Movies",
            catalogs = """
                [
                  {"type":"movie","id":"popular","name":"Popular","extra":[{"name":"skip"}]},
                  {"type":"movie","id":"search","extra":[{"name":"search","isRequired":true}]},
                  {"type":"series","id":"series"}
                ]
            """.trimIndent()
        )

        val catalogs = repository.homeCatalogs(listOf(addon), "movie")

        assertEquals(1, catalogs.size)
        assertEquals("Popular", catalogs.single().title)
        assertEquals("movie", catalogs.single().contentKind)
        assertTrue(catalogs.single().pageable)
    }

    @Test
    fun includesSeriesAndMovieCatalogsMarkedAsAnimeInAnimeSection() {
        val addon = installedAddon(
            name = "Provider",
            catalogs = """
                [
                  {"type":"series","id":"season","name":"Anime Season"},
                  {"type":"movie","id":"anime-movies"},
                  {"type":"series","id":"regular-series","name":"Drama"}
                ]
            """.trimIndent()
        )

        val catalogs = repository.homeCatalogs(listOf(addon), "anime")

        assertEquals(listOf("season", "anime-movies"), catalogs.map { it.catalogId })
        assertTrue(catalogs.all { it.contentKind == "anime" })
    }

    @Test
    fun excludesAnimeCatalogsFromRegularSeries() {
        val addon = installedAddon(
            name = "Provider",
            catalogs = """
                [
                  {"type":"series","id":"anime-season"},
                  {"type":"series","id":"drama","name":"Drama"}
                ]
            """.trimIndent()
        )

        val catalogs = repository.homeCatalogs(listOf(addon), "series")

        assertEquals(listOf("drama"), catalogs.map { it.catalogId })
    }

    @Test
    fun rejectsPaginationWhenCatalogDoesNotAdvertiseSkip() {
        val addon = installedAddon(
            name = "Provider",
            catalogs = """[{"type":"movie","id":"featured"}]"""
        )
        val catalog = repository.homeCatalogs(listOf(addon), "movie").single()

        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking {
                repository.fetchPage(catalog, skip = 20)
            }
        }
    }

    @Test
    fun buildsStremioCatalogPathsAndPreservesManifestQuery() {
        val addon = installedAddon(
            name = "Provider",
            transportUrl = "https://addon.example/cfg/token/manifest.json?key=secret",
            catalogs = """[{"type":"series","id":"top list"}]"""
        )
        val catalog = repository.homeCatalogs(listOf(addon), "series").single()

        assertEquals(
            "https://addon.example/cfg/token/catalog/series/top%20list.json?key=secret",
            repository.catalogUrl(catalog)
        )
        assertEquals(
            "https://addon.example/cfg/token/catalog/series/top%20list/skip=40.json?key=secret",
            repository.catalogUrl(catalog, "skip=40")
        )
        assertEquals(
            "https://addon.example/cfg/token/catalog/series/top%20list/" +
            "search=the%20office.json?key=secret",
            repository.catalogUrl(catalog, "search=the%20office")
        )
    }

    @Test
    fun normalizesSearchByUnicodeCodePointAndCapsAtTwoHundred() {
        val query = "😀".repeat(205)
        val normalized = repository.normalizeSearchQuery(query)

        assertEquals(200, normalized.codePointCount(0, normalized.length))
        assertEquals(
            "ação & drama",
            repository.normalizeSearchQuery("  ação & drama  ")
        )
    }

    @Test
    fun parsesMetasAndMatchesRustFallbackForMissingOrNonArrayMetas() {
        val metas = repository.parseCatalogMetas(
            """{"metas":[{"id":"tt1","type":"movie"},{"id":"tt2"}]}"""
        )

        assertEquals(2, metas.size)
        assertTrue(repository.parseCatalogMetas("""{"metas":{}}""").isEmpty())
        assertTrue(repository.parseCatalogMetas("""{"other":[]}""").isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            repository.parseCatalogMetas("""[]""")
        }
    }

    private fun installedAddon(
        name: String,
        transportUrl: String = "https://addon.example/manifest.json",
        catalogs: String
    ): InstalledAddon {
        val manifest = parseAddonManifest(
            """
            {
              "id": "addon.$name",
              "version": "1",
              "name": "$name",
              "types": ["movie", "series", "anime"],
              "catalogs": $catalogs
            }
            """.trimIndent()
        )
        return InstalledAddon(transportUrl, manifest)
    }
}
