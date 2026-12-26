package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubTvDisplayAdapterTest {
    @Test
    fun referenceTvCanvasUsesGoogleOverscanMarginsAndCineHubBaselineMetrics() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)

        // Google TV layout guidance: 5% overscan-safe margins on a 960x540 dp canvas.
        assertEquals(48, profile.safeHorizontalMarginDp)
        assertEquals(27, profile.safeVerticalMarginDp)

        // These component dimensions are CineHub presentation tokens, not Google mandates.
        assertEquals(164, profile.navigationRailWidthDp)
        assertEquals(24, profile.navigationGapDp)
        assertEquals(97, profile.featuredHeroHeightDp)
        assertEquals(62, profile.compactFeaturedHeroHeightDp)
        assertEquals(8, profile.heroCopyVerticalPaddingDp)
        assertEquals(44, profile.heroLogoHeightDp)
        assertEquals(45, profile.libraryPosterWidthDp)
        assertEquals(69, profile.libraryPosterHeightDp)
    }

    @Test
    fun smallerAvailableWindowReducesHomeFootprint() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 720, heightDp = 405)

        assertEquals(36, profile.safeHorizontalMarginDp)
        assertEquals(20, profile.safeVerticalMarginDp)
        assertEquals(96, profile.featuredHeroHeightDp)
        assertEquals(48, profile.compactFeaturedHeroHeightDp)
    }

    @Test
    fun largeAvailableWindowUsesBoundedMarginsAndLargerComponents() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 1920, heightDp = 1080)

        assertEquals(58, profile.safeHorizontalMarginDp)
        assertEquals(28, profile.safeVerticalMarginDp)
        assertEquals(220, profile.navigationRailWidthDp)
        assertEquals(194, profile.featuredHeroHeightDp)
        assertEquals(72, profile.compactFeaturedHeroHeightDp)
        assertTrue(profile.libraryPosterHeightDp > 98)
    }

    @Test
    fun libraryArtworkScalesIndependentlyOfHomeCatalogSizing() {
        val smaller = resolveCineHubTvDisplayProfile(widthDp = 720, heightDp = 405)
        val reference = resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)
        val larger = resolveCineHubTvDisplayProfile(widthDp = 1920, heightDp = 1080)

        assertEquals(35, smaller.libraryPosterWidthDp)
        assertEquals(53, smaller.libraryPosterHeightDp)
        assertEquals(45, reference.libraryPosterWidthDp)
        assertEquals(69, reference.libraryPosterHeightDp)
        assertEquals(89, larger.libraryPosterWidthDp)
        assertEquals(136, larger.libraryPosterHeightDp)
        assertTrue(smaller.libraryPosterWidthDp < reference.libraryPosterWidthDp)
        assertTrue(reference.libraryPosterWidthDp < larger.libraryPosterWidthDp)
    }

    @Test
    fun standardTvResolutionDensitiesKeepWindowMetricsEquivalentInDp() {
        // The reference TV canvas is 960x540 dp. 720p/tvdpi rounds to 962x541 dp;
        // 1080p/xhdpi and 4K/xxxhdpi resolve to 960x540 dp.
        val profiles = listOf(
            resolveCineHubTvDisplayProfile(widthDp = 962, heightDp = 541),
            resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540),
            resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)
        )
        val reference = profiles[1]

        profiles.forEachIndexed { index, profile ->
            assertEquals(
                "safe horizontal margin for display profile $index",
                reference.safeHorizontalMarginDp,
                profile.safeHorizontalMarginDp
            )
            assertEquals(
                "safe vertical margin for display profile $index",
                reference.safeVerticalMarginDp,
                profile.safeVerticalMarginDp
            )
            assertTrue(
                "navigation rail width should vary by at most 1 dp for profile $index",
                kotlin.math.abs(
                    profile.navigationRailWidthDp - reference.navigationRailWidthDp
                ) <= 1
            )
            assertEquals(reference.navigationGapDp, profile.navigationGapDp)
            assertEquals(reference.featuredHeroHeightDp, profile.featuredHeroHeightDp)
            assertEquals(
                reference.compactFeaturedHeroHeightDp,
                profile.compactFeaturedHeroHeightDp
            )
            assertEquals(reference.heroLogoHeightDp, profile.heroLogoHeightDp)
            assertEquals(reference.libraryPosterWidthDp, profile.libraryPosterWidthDp)
            assertEquals(reference.libraryPosterHeightDp, profile.libraryPosterHeightDp)
        }
    }

    @Test
    fun invalidOrVerySmallConstraintsNeverProduceNegativeDimensions() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 0, heightDp = -1)

        assertTrue(profile.safeHorizontalMarginDp > 0)
        assertTrue(profile.safeVerticalMarginDp > 0)
        assertTrue(profile.navigationRailWidthDp > 0)
        assertTrue(profile.featuredHeroHeightDp > 0)
        assertTrue(profile.compactFeaturedHeroHeightDp > 0)
    }
}
