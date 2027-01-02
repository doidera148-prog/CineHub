package com.cinehub.exoplayer

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaSourceUriPolicyTest {
    @Test
    fun acceptsProxyTokensAndOnlySupportedLocalResourceSchemes() {
        listOf(
            "http://127.0.0.1:43127/media/0123456789abcdef0123456789abcdef",
            "content://com.android.providers.downloads.documents/document/1234",
            "asset:///subtitles/default.vtt",
            "rawresource:///213123",
            "android.resource://com.cinehub.app/raw/default_subtitle"
        ).forEach { uri ->
            assertTrue("URI local deveria ser aceita: $uri", LocalMediaSourceUriPolicy.isAllowed(uri))
        }
    }

    @Test
    fun allowsFilesOnlyInsideTheAppPrivateRoots() {
        val root = Files.createTempDirectory("cinehub-media-").toFile()
        val subtitle = File(root, "subtitles/default.vtt")
        subtitle.parentFile?.mkdirs()
        subtitle.writeText("WEBVTT")

        try {
            assertTrue(
                LocalMediaSourceUriPolicy.isAllowed(
                    subtitle.toURI().toString(),
                    listOf(root)
                )
            )
            assertTrue(
                LocalMediaSourceUriPolicy.isAllowed(
                    subtitle.absolutePath,
                    listOf(root)
                )
            )
            assertFalse(
                LocalMediaSourceUriPolicy.isAllowed(
                    File(root, "../outside.vtt").toURI().toString(),
                    listOf(root)
                )
            )
            assertFalse(LocalMediaSourceUriPolicy.isAllowed("file:///storage/emulated/0/video.mkv"))
            assertFalse(
                LocalMediaSourceUriPolicy.isAllowed("/storage/emulated/0/video.mkv")
            )
            assertFalse(
                LocalMediaSourceUriPolicy.isAllowed(File(root, "../outside.vtt").absolutePath, listOf(root))
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsAlternativeNetworkInlineAndRemoteFileSchemesBeforeDefaultRouting() {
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
