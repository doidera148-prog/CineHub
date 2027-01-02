package com.cinehub.exoplayer.ui

import androidx.media3.common.MimeTypes
import com.cinehub.exoplayer.data.addons.MediaStream
import java.net.URI
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Produces only metadata needed by native Media3 and the Rust proxy.
 *
 * The remote URL is used here only to detect protocol/MIME. It is never used to create a
 * MediaItem; Media3 receives the loopback URL returned by CineHubNativeMediaProxyRepository.
 */
internal object DirectMediaPlaybackPolicy {
    fun mimeTypeForUrl(rawUrl: String): String? {
        val uri = URI(rawUrl)
        require(uri.scheme.equals("http", ignoreCase = true) ||
            uri.scheme.equals("https", ignoreCase = true)
        ) {
            "A fonte precisa usar HTTP ou HTTPS."
        }
        require(uri.host != null && uri.rawUserInfo == null) {
            "A URL da fonte é inválida."
        }

        val path = uri.path.orEmpty().lowercase()
        require(!path.endsWith(".mpd")) {
            "DASH ainda não é suportado pelo proxy de mídia."
        }
        return if (path.endsWith(".m3u8")) MimeTypes.APPLICATION_M3U8 else null
    }

    fun behaviorHintsJson(stream: MediaStream): String {
        // Rust currently consumes only proxyHeaders.request, applying its own allowlist.
        val requestHeaders = JsonObject(
            stream.behaviorHints.proxyRequestHeaders.mapValues { (_, value) ->
                JsonPrimitive(value)
            }
        )
        return JsonObject(
            mapOf(
                "proxyHeaders" to JsonObject(
                    mapOf("request" to requestHeaders)
                )
            )
        ).toString()
    }
}
