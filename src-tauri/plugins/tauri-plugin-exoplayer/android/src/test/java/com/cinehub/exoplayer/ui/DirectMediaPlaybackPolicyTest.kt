package com.cinehub.exoplayer.ui

import androidx.media3.common.MimeTypes
import com.cinehub.exoplayer.data.addons.MediaStream
import com.cinehub.exoplayer.data.addons.MediaStreamBehaviorHints
import com.cinehub.exoplayer.data.addons.MediaStreamSourceType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DirectMediaPlaybackPolicyTest {
    @Test
    fun infersHlsFromPathAndIgnoresQueryString() {
        assertEquals(
            MimeTypes.APPLICATION_M3U8,
            DirectMediaPlaybackPolicy.mimeTypeForUrl(
                "https://cdn.example/master.M3U8?session=secret"
            )
        )
        assertNull(
            DirectMediaPlaybackPolicy.mimeTypeForUrl(
                "https://cdn.example/video.mp4?format=.m3u8"
            )
        )
        assertNull(
            DirectMediaPlaybackPolicy.mimeTypeForUrl("https://cdn.example/video.mkv")
        )
    }

    @Test
    fun rejectsDashAndNonHttpSourcesBeforeProxyRegistration() {
        assertThrows(IllegalArgumentException::class.java) {
            DirectMediaPlaybackPolicy.mimeTypeForUrl("https://cdn.example/manifest.mpd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DirectMediaPlaybackPolicy.mimeTypeForUrl("ftp://cdn.example/video.mkv")
        }
        assertThrows(IllegalArgumentException::class.java) {
            DirectMediaPlaybackPolicy.mimeTypeForUrl("https://user:password@cdn.example/video.mkv")
        }
    }

    @Test
    fun forwardsOnlyRequestHeadersIntoRustProxyHints() {
        val stream = MediaStream(
            name = null,
            title = "Protected source",
            description = null,
            sourceType = MediaStreamSourceType.DIRECT_URL,
            url = "https://cdn.example/video.mkv",
            infoHash = null,
            fileIndex = null,
            youtubeId = null,
            externalUrl = null,
            behaviorHints = MediaStreamBehaviorHints(
                notWebReady = null,
                filename = null,
                bingeGroup = null,
                proxyRequestHeaders = mapOf("Authorization" to "Bearer test-token"),
                proxyResponseHeaders = mapOf("X-Ignored" to "response-value")
            )
        )
        val hints = Json.parseToJsonElement(
            DirectMediaPlaybackPolicy.behaviorHintsJson(stream)
        )
        val proxyHeaders = hints.jsonObject.getValue("proxyHeaders").jsonObject
        assertEquals(
            "\"Bearer test-token\"",
            proxyHeaders.getValue("request").jsonObject
                .getValue("Authorization").toString()
        )
        assertEquals(false, proxyHeaders.containsKey("response"))
    }
}
