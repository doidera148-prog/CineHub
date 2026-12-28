package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubTvDisplayAdapterTest {
    @Test
    fun referenceCanvasUsesProportionalSafeMarginsAndMetrics() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)

        assertEquals(48, profile.safeHorizontalMarginDp)
        assertEquals(27, profile.safeVerticalMarginDp)
        assertEquals(164, profile.navigationRailWidthDp)
        assertEquals(24, profile.navigationGapDp)
        assertEquals(97, profile.featuredHeroHeightDp)
        assertEquals(62, profile.compactFeaturedHeroHeightDp)
        assertEquals(8, profile.heroCopyVerticalPaddingDp)
        assertEquals(44, profile.heroLogoHeightDp)
    }

    @Test
    fun everyWindowMetricScalesWithAvailableWindowRatherThanClampingToDpBounds() {
        val reference = resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)
        val doubled = resolveCineHubTvDisplayProfile(widthDp = 1920, heightDp = 1080)

        assertEquals(reference.safeHorizontalMarginDp * 2, doubled.safeHorizontalMarginDp)
        assertEquals(reference.safeVerticalMarginDp * 2, doubled.safeVerticalMarginDp)
        assertEquals(reference.navigationRailWidthDp * 2, doubled.navigationRailWidthDp)
        assertEquals(reference.navigationGapDp * 2, doubled.navigationGapDp)
        assertEquals(reference.featuredHeroHeightDp * 2, doubled.featuredHeroHeightDp)
        assertEquals(
            reference.compactFeaturedHeroHeightDp * 2,
            doubled.compactFeaturedHeroHeightDp
        )
        assertEquals(reference.heroLogoHeightDp * 2, doubled.heroLogoHeightDp)
        assertEquals(reference.catalogCardSpacingDp * 2, doubled.catalogCardSpacingDp)
    }

    @Test
    fun equivalentLogicalTvCanvasesProduceEquivalentMetricsAcrossDensities() {
        val profiles = listOf(
            resolveCineHubTvDisplayProfile(widthDp = 962, heightDp = 541),
            resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540),
            resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)
        )
        val reference = profiles[1]

        profiles.forEach { profile ->
            assertTrue(kotlin.math.abs(
                profile.safeHorizontalMarginDp - reference.safeHorizontalMarginDp
            ) <= 1)
            assertTrue(kotlin.math.abs(
                profile.safeVerticalMarginDp - reference.safeVerticalMarginDp
            ) <= 1)
            assertTrue(kotlin.math.abs(
                profile.navigationRailWidthDp - reference.navigationRailWidthDp
            ) <= 1)
            assertTrue(kotlin.math.abs(
                profile.featuredHeroHeightDp - reference.featuredHeroHeightDp
            ) <= 1)
        }
    }

    @Test
    fun libraryArtworkPreservesItsAspectRatioAndRespectsAvailableCatalogWidth() {
        val smaller = resolveCineHubTvDisplayProfile(widthDp = 720, heightDp = 405)
        val reference = resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)
        val larger = resolveCineHubTvDisplayProfile(widthDp = 1920, heightDp = 1080)

        assertTrue(smaller.libraryPosterWidthDp < reference.libraryPosterWidthDp)
        assertTrue(reference.libraryPosterWidthDp < larger.libraryPosterWidthDp)
        listOf(smaller, reference, larger).forEach { profile ->
            assertTrue(profile.libraryPosterWidthDp >= 0)
            assertTrue(profile.libraryPosterHeightDp >= profile.libraryPosterWidthDp)
            assertTrue(
                profile.libraryPosterWidthDp <=
                    profile.navigationRailWidthDp + profile.catalogCardSpacingDp +
                    profile.safeHorizontalMarginDp * 2 +
                    profile.libraryPosterWidthDp
            )
        }
    }

    @Test
    fun invalidOrVerySmallConstraintsNeverProduceNegativeDimensions() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 0, heightDp = -1)

        assertTrue(profile.safeHorizontalMarginDp >= 0)
        assertTrue(profile.safeVerticalMarginDp >= 0)
        assertTrue(profile.navigationRailWidthDp >= 0)
        assertTrue(profile.featuredHeroHeightDp >= 0)
        assertTrue(profile.compactFeaturedHeroHeightDp >= 0)
        assertTrue(profile.libraryPosterWidthDp >= 0)
        assertTrue(profile.libraryPosterHeightDp >= 0)
    }
}
