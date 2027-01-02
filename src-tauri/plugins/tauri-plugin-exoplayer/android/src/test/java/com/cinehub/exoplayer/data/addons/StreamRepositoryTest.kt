package com.cinehub.exoplayer.data.addons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamRepositoryTest {
    private val repository = StreamRepository()

    @Test
    fun buildsStreamUrlFromTheOriginalAddonAndPreservesItsQuery() {
        val addon = installedAddon(
            transportUrl = "https://addon.example/cfg/token/manifest.json?key=secret"
        )

        assertEquals(
            "https://addon.example/cfg/token/stream/series/tt123.json?key=secret",
            repository.streamUrl(addon, "series", "tt123")
        )
        assertEquals(
            "https://addon.example/cfg/token/stream/series/anime%20one%2Ftwo.json?key=secret",
            repository.streamUrl(addon, "series", "anime one/two")
        )
    }

    @Test
    fun enforcesManifestResourceTypesAndPrefixesBeforeBuildingStreamUrl() {
        val addon = installedAddon(
            types = """["movie"]""",
            idPrefixes = """["tt"]"""
        )

        assertEquals(
            "https://addon.example/stream/movie/tt123.json",
            repository.streamUrl(addon, "movie", "tt123")
        )
        assertThrows(IllegalArgumentException::class.java) {
            repository.streamUrl(addon, "series", "tt123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            repository.streamUrl(addon, "movie", "kitsu123")
        }
    }

    @Test
    fun parsesDirectTorrentYoutubeAndExternalStreams() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val streams = parseMediaStreams(
            """
            {
              "streams": [
                {
                  "name": "Direct",
                  "title": "1080p WEB-DL",
                  "url": "https://cdn.example/video.m3u8",
                  "behaviorHints": {
                    "notWebReady": true,
                    "filename": "episode.mkv",
                    "bingeGroup": "show.1080p",
                    "proxyHeaders": {
                      "request": {"Referer": "https://provider.example", "Cookie": "sid=abc"},
                      "response": {"Content-Type": "application/vnd.apple.mpegurl"}
                    }
                  }
                },
                {"name": "Torrent", "infoHash": "$hash", "fileIdx": 3},
                {"ytId": "dQw4w9WgXcQ"},
                {"externalUrl": "https://player.example/watch/1"},
                {"name": "No playable locator"},
                null,
                42
              ]
            }
            """.trimIndent()
        )

        assertEquals(4, streams.size)
        assertEquals(MediaStreamSourceType.DIRECT_URL, streams[0].sourceType)
        assertEquals("1080p WEB-DL", streams[0].title)
        assertTrue(streams[0].behaviorHints.notWebReady == true)
        assertEquals("episode.mkv", streams[0].behaviorHints.filename)
        assertEquals(
            "https://provider.example",
            streams[0].behaviorHints.proxyRequestHeaders["Referer"]
        )
        assertEquals(
            "application/vnd.apple.mpegurl",
            streams[0].behaviorHints.proxyResponseHeaders["Content-Type"]
        )

        assertEquals(MediaStreamSourceType.TORRENT, streams[1].sourceType)
        assertEquals(hash, streams[1].infoHash)
        assertEquals(3, streams[1].fileIndex)

        assertEquals(MediaStreamSourceType.YOUTUBE, streams[2].sourceType)
        assertEquals("dQw4w9WgXcQ", streams[2].youtubeId)
        assertEquals(MediaStreamSourceType.EXTERNAL, streams[3].sourceType)
        assertEquals("https://player.example/watch/1", streams[3].externalUrl)
    }

    @Test
    fun discardsMalformedLocatorsAndUntrustedProxyHeaders() {
        val streams = parseMediaStreams(
            """
            {
              "streams": [
                {"infoHash": "not-a-40-character-hash"},
                {"url": "https://cdn.example/video.m3u8"},
                {
                  "url": "https://cdn.example/episode.m3u8",
                  "behaviorHints": {
                    "proxyHeaders": {
                      "request": {
                        "Good-Header": "ok",
                        "Bad Header": "space in name",
                        "Injected": "value\r\nX-Evil: true",
                        "Duplicate": "first",
                        "duplicate": "second"
                      }
                    }
                  }
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(2, streams.size)
        assertEquals(
            mapOf("Good-Header" to "ok", "Duplicate" to "first"),
            streams.last().behaviorHints.proxyRequestHeaders
        )
        assertTrue(streams.first().infoHash == null)
    }

    @Test
    fun capsVisibleOptionsAndTreatsMissingStreamsAsEmpty() {
        val items = (0 until 60).joinToString(",") { """{"ytId":"video-$it"}""" }
        val streams = parseMediaStreams("""{"streams":[$items]}""")

        assertEquals(50, streams.size)
        assertTrue(parseMediaStreams("""{"other":[]}""").isEmpty())
        assertTrue(parseMediaStreams("""{"streams":{}}""").isEmpty())
        assertThrows(IllegalArgumentException::class.java) {
            parseMediaStreams("[]")
        }
    }

    @Test
    fun rejectsAddonsWithoutTheStreamResource() {
        val addon = installedAddon(resources = """["meta"]""")

        assertThrows(IllegalArgumentException::class.java) {
            repository.streamUrl(addon, "movie", "tt123")
        }
    }

    private fun installedAddon(
        transportUrl: String = "https://addon.example/manifest.json",
        types: String = """["movie", "series"]""",
        idPrefixes: String? = null,
        resources: String = """["stream"]"""
    ): InstalledAddon {
        val prefixField = idPrefixes?.let { """, "idPrefixes": $it""" }.orEmpty()
        val manifest = parseAddonManifest(
            """
            {
              "id": "addon.stream",
              "version": "1",
              "name": "Stream Provider",
              "types": $types$prefixField,
              "resources": $resources
            }
            """.trimIndent()
        )
        return InstalledAddon(transportUrl, manifest)
    }
}
