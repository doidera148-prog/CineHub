package com.cinehub.exoplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaSourceUriPolicyTest {
    @Test
    fun acceptsProxyTokensAndOnlySupportedLocalResourceSchemes() {
        listOf(
            "http://127.0.0.1:43127/media/0123456789abcdef0123456789abcdef",
            "file:///storage/emulated/0/Movies/video.mkv",
            "/storage/emulated/0/Movies/subtitle.vtt",
            "content://com.android.providers.downloads.documents/document/1234",
            "asset:///subtitles/default.vtt",
            "rawresource:///213123",
            "android.resource://com.cinehub.app/raw/default_subtitle"
        ).forEach { uri ->
            assertTrue("URI local deveria ser aceita: $uri", LocalMediaSourceUriPolicy.isAllowed(uri))
        }
    }

    @Test
    fun rejectsAllAlternativeNetworkAndInlineSchemesBeforeDefaultRouting() {
        listOf(
            "https://cdn.example/video.mkv",
            "http://media.example/video.mkv",
            "udp://192.168.1.20:1234/video",
            "rtmp://media.example/live",
            "rtsp://camera.example/live",
            "ftp://media.example/video.mkv",
            "data:video/mp4;base64,AAAA",
            "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
            "file://nas.example/share/video.mkv",
            "asset://unexpected-host/video.mkv",
            "rawresource://unexpected-host/213123"
        ).forEach { uri ->
            assertFalse("URI não deveria ser aceita: $uri", LocalMediaSourceUriPolicy.isAllowed(uri))
        }
    }
}
