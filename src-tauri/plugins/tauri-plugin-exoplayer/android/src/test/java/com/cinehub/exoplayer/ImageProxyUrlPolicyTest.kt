package com.cinehub.exoplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageProxyUrlPolicyTest {
    @Test
    fun acceptsHttpsAndExactLoopbackImageProxyUrl() {
        assertTrue(isAllowedPosterUrl("https://cdn.example.org/poster.webp"))
        assertTrue(
            isAllowedPosterUrl(
                "http://127.0.0.1:43127/image/0123456789abcdef0123456789abcdef"
            )
        )
    }

    @Test
    fun rejectsRemoteHttpAndPrivateDestinations() {
        assertFalse(isAllowedPosterUrl("http://cdn.example.org/poster.webp"))
        assertFalse(
            isAllowedPosterUrl("http://192.168.1.10:43127/image/0123456789abcdef0123456789abcdef")
        )
        assertFalse(
            isAllowedPosterUrl("http://localhost:43127/image/0123456789abcdef0123456789abcdef")
        )
        assertFalse(
            isAllowedPosterUrl("http://127.0.0.2:43127/image/0123456789abcdef0123456789abcdef")
        )
    }

    @Test
    fun rejectsMalformedOrAmbiguousLoopbackProxyUrls() {
        assertFalse(isAllowedPosterUrl("http://127.0.0.1/image/0123456789abcdef0123456789abcdef"))
        assertFalse(
            isAllowedPosterUrl("http://127.0.0.1:70000/image/0123456789abcdef0123456789abcdef")
        )
        assertFalse(
            isAllowedPosterUrl("http://user@127.0.0.1:43127/image/0123456789abcdef0123456789abcdef")
        )
        assertFalse(isAllowedPosterUrl("http://127.0.0.1:43127/image/not-a-token"))
        assertFalse(
            isAllowedPosterUrl(
                "http://127.0.0.1:43127/image/0123456789abcdef0123456789abcdef?" +
                    "next=https://evil.example"
            )
        )
        assertFalse(isAllowedPosterUrl("file:///etc/passwd"))
    }
}
