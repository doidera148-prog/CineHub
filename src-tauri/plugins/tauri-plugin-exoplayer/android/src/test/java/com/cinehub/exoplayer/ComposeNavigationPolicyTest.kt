package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeNavigationPolicyTest {
    @Test
    fun acceptsOnlySupportedApplicationRoutes() {
        listOf("search", "library", "addons", "settings").forEach { route ->
            assertEquals(route, ComposeNavigationPolicy.normalize(route))
        }
    }

    @Test
    fun normalizesWhitespaceAndCase() {
        assertEquals("search", ComposeNavigationPolicy.normalize(" SEARCH "))
    }

    @Test
    fun rejectsUnknownAndMalformedRoutes() {
        listOf(null, "", " ", "../settings", "detail", "player", "https://example.com")
            .forEach { route -> assertNull(ComposeNavigationPolicy.normalize(route)) }
    }
}
