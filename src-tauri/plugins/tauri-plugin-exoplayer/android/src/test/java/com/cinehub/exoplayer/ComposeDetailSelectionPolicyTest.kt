package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeDetailSelectionPolicyTest {
    @Test
    fun acceptsSupportedMovieAndAnimeSelections() {
        assertEquals(
            ComposeDetailSelection("tt123", "movie", ""),
            ComposeDetailSelectionPolicy.normalize(" tt123 ", "MOVIE", null),
        )
        assertEquals(
            ComposeDetailSelection("anime:42", "series", "anime"),
            ComposeDetailSelectionPolicy.normalize("anime:42", "series", "anime"),
        )
    }

    @Test
    fun rejectsMissingOrOversizedIdentifiers() {
        assertNull(ComposeDetailSelectionPolicy.normalize(null, "movie", null))
        assertNull(ComposeDetailSelectionPolicy.normalize(" ", "movie", null))
        assertNull(ComposeDetailSelectionPolicy.normalize("x".repeat(257), "movie", null))
    }

    @Test
    fun resolvesAnimeEpisodeKindFromCatalogContextEvenWhenMetadataKindIsSeries() {
        assertEquals("anime", ComposeDetailSelectionPolicy.episodeKind("series", "anime"))
        assertEquals("anime", ComposeDetailSelectionPolicy.episodeKind("anime", ""))
        assertEquals("series", ComposeDetailSelectionPolicy.episodeKind("series", ""))
        assertEquals("series", ComposeDetailSelectionPolicy.episodeKind("movie", null))
    }

    @Test
    fun rejectsUnsupportedKindsAndContentContexts() {
        assertNull(ComposeDetailSelectionPolicy.normalize("tt123", "stream", null))
        assertNull(ComposeDetailSelectionPolicy.normalize("tt123", "movie", "series"))
    }
}
