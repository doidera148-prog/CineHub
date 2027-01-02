package com.cinehub.exoplayer.data.addons.network

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AddonHttpDataSourceTest {
    @Test
    fun acceptsHttpAndHttpsAddonUrls() {
        assertEquals(
            "https://addon.example/manifest.json",
            parseAddonUrl("https://addon.example/manifest.json").toString()
        )
        assertEquals(
            "http://addon.example/manifest.json",
            parseAddonUrl("http://addon.example/manifest.json").toString()
        )
    }

    @Test
    fun rejectsUnsupportedSchemesAndLocalHostnames() {
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("file:///etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("ftp://addon.example/manifest.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("http://localhost/manifest.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("https://user:password@addon.example/manifest.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("https://router.local/manifest.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("https://service.localhost/manifest.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("http://10.0.0.1/manifest.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("https://100.64.0.1/manifest.json")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseAddonUrl("http://[::1]/manifest.json")
        }
    }

    @Test
    fun resolvesRelativeRedirectsAgainstTheCurrentUrl() {
        val current = parseAddonUrl("https://addon.example/config/manifest.json")

        val redirected = resolveAddonRedirect(current, "../v2/manifest.json")

        assertEquals("https://addon.example/v2/manifest.json", redirected.toString())
    }

    @Test
    fun redirectValidationRejectsLocalOrUnsupportedDestinations() {
        val current = parseAddonUrl("https://addon.example/manifest.json")

        assertThrows(IOException::class.java) {
            resolveAddonRedirect(current, "http://127.0.0.1/manifest.json")
        }
        assertThrows(IOException::class.java) {
            resolveAddonRedirect(current, "https://router.local/manifest.json")
        }
        assertThrows(IOException::class.java) {
            resolveAddonRedirect(current, "file:///etc/passwd")
        }
    }

    @Test
    fun boundedReaderAcceptsBodyAtLimitWithoutCopyingBeyondItsLogicalSize() {
        val expected = "12345678".toByteArray()

        val body = CappedResponseBody.read(
            input = ByteArrayInputStream(expected),
            maxBytes = expected.size,
            contentLength = expected.size.toLong()
        )

        assertEquals(expected.size, body.size)
        assertEquals("12345678", body.openStream().bufferedReader().use { it.readText() })
    }

    @Test
    fun boundedReaderRejectsChunkedBodyOverLimit() {
        assertThrows(IOException::class.java) {
            CappedResponseBody.read(
                input = ByteArrayInputStream("123456789".toByteArray()),
                maxBytes = 8,
                contentLength = -1
            )
        }
    }

    @Test
    fun boundedReaderRejectsOversizedContentLengthBeforeReading() {
        assertThrows(IOException::class.java) {
            CappedResponseBody.read(
                input = ByteArrayInputStream(byteArrayOf()),
                maxBytes = 8,
                contentLength = 9
            )
        }
    }

    @Test
    fun boundedReaderHandlesEmptyBody() {
        val body = CappedResponseBody.read(
            input = ByteArrayInputStream(byteArrayOf()),
            maxBytes = 8,
            contentLength = 0
        )

        assertEquals(0, body.size)
        assertEquals(-1, body.openStream().read())
    }
}
