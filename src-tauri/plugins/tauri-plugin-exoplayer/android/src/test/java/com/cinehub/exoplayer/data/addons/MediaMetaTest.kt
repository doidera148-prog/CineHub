package com.cinehub.exoplayer.data.addons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaMetaTest {
    @Test
    fun parsesTypedMetadataAndIgnoresUnknownProviderFields() {
        val metas = parseMediaMetaCatalog(
            """
            {
              "metas": [{
                "id": "tt123",
                "type": "movie",
                "name": "Example",
                "poster": "https://cdn.example/poster.jpg",
                "background": "https://cdn.example/background.jpg",
                "logo": "https://cdn.example/logo.png",
                "description": "A film",
                "releaseInfo": "2026",
                "imdbRating": 8.4,
                "runtime": "120 min",
                "genres": ["Drama", "Sci-Fi", "", 42],
                "links": [
                  {"name": "IMDb", "category": "imdb", "url": "https://imdb.example/title/tt123"},
                  {"category": "invalid-without-name"},
                  "not-an-object"
                ],
                "providerSpecificField": {"nested": true}
              }]
            }
            """.trimIndent()
        )

        val meta = metas.single()
        assertEquals("tt123", meta.id)
        assertEquals("movie", meta.type)
        assertEquals("Example", meta.name)
        assertEquals("https://cdn.example/poster.jpg", meta.poster)
        assertEquals("2026", meta.releaseInfo)
        assertEquals(8.4, meta.imdbRating!!, 0.001)
        assertEquals(listOf("Drama", "Sci-Fi"), meta.genres)
        assertEquals(
            listOf(MediaMetaLink("IMDb", "imdb", "https://imdb.example/title/tt123")),
            meta.links
        )
    }

    @Test
    fun toleratesMissingOptionalFieldsAndDropsEntriesWithoutIds() {
        val metas = parseMediaMetaCatalog(
            """
            {
              "metas": [
                {"id": "minimal"},
                {"name": "missing id"},
                null,
                42,
                {"id": "partial", "imdbRating": "not-a-number", "genres": "not-an-array"}
              ]
            }
            """.trimIndent()
        )

        assertEquals(listOf("minimal", "partial"), metas.map(MediaMeta::id))
        assertNull(metas.first().name)
        assertNull(metas.first().poster)
        assertNull(metas.last().imdbRating)
        assertTrue(metas.last().genres.isEmpty())
    }

    @Test
    fun parsesSingleMetaEnvelopeAndRejectsMissingOrMismatchedEnvelope() {
        val meta = parseMediaMetaResponse(
            """{"meta":{"id":"tt123","type":"movie","name":"Example","genres":["Drama"]}}"""
        )

        assertEquals("tt123", meta.id)
        assertEquals("Example", meta.name)
        assertEquals(listOf("Drama"), meta.genres)
        assertThrows(IllegalArgumentException::class.java) {
            parseMediaMetaResponse("""{"metas":[]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseMediaMetaResponse("""[]""")
        }
    }

    @Test
    fun preservesEmptyCatalogFallbackAndRejectsInvalidEnvelope() {
        assertTrue(parseMediaMetaCatalog("""{"metas":{}}""").isEmpty())
        assertTrue(parseMediaMetaCatalog("""{"other":[]}""").isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            parseMediaMetaCatalog("""[]""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseMediaMetaCatalog("""{"metas":""")
        }
    }
}
