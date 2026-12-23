package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubTvDisplayAdapterTest {
    @Test
    fun referenceTvCanvasUsesAndroidTvSafeAreaAndBaselineDimensions() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 960, heightDp = 540)

        assertEquals(48, profile.safeHorizontalMarginDp)
        assertEquals(27, profile.safeVerticalMarginDp)
        assertEquals(164, profile.navigationRailWidthDp)
        assertEquals(24, profile.navigationGapDp)
        assertEquals(97, profile.featuredHeroHeightDp)
        assertEquals(62, profile.compactFeaturedHeroHeightDp)
        assertEquals(8, profile.heroCopyVerticalPaddingDp)
        assertEquals(44, profile.heroLogoHeightDp)
        assertEquals(97, profile.catalogCardWidthDp)
        assertEquals(236, profile.catalogCardHeightDp)
        assertEquals(148, profile.catalogPosterHeightDp)
        assertEquals(45, profile.libraryPosterWidthDp)
        assertEquals(69, profile.libraryPosterHeightDp)
        assertEquals(
            10.5f / 16f,
            profile.catalogCardWidthDp.toFloat() / profile.catalogPosterHeightDp,
            0.01f
        )
    }

    @Test
    fun smallerAvailableWindowReducesHomeFootprintWithoutBreakingCardRatio() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 720, heightDp = 405)

        assertEquals(36, profile.safeHorizontalMarginDp)
        assertEquals(20, profile.safeVerticalMarginDp)
        assertEquals(96, profile.featuredHeroHeightDp)
        assertEquals(48, profile.compactFeaturedHeroHeightDp)
        assertEquals(80, profile.catalogCardWidthDp)
        assertEquals(122, profile.catalogPosterHeightDp)
        assertEquals(210, profile.catalogCardHeightDp)
    }

    @Test
    fun largeAvailableWindowUsesBoundedMarginsAndLargerCards() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 1920, heightDp = 1080)

        assertEquals(58, profile.safeHorizontalMarginDp)
        assertEquals(28, profile.safeVerticalMarginDp)
        assertEquals(220, profile.navigationRailWidthDp)
        assertEquals(194, profile.featuredHeroHeightDp)
        assertEquals(72, profile.compactFeaturedHeroHeightDp)
        assertEquals(194, profile.catalogCardWidthDp)
        assertTrue(profile.catalogPosterHeightDp > 226)
        assertTrue(profile.libraryPosterHeightDp > 98)
    }

    @Test
    fun standardTvResolutionDensitiesKeepHomeLayoutEquivalentInDp() {
        // Google recommends a 960x540 dp canvas. The 720p/tvdpi profile rounds
        // to 962x541 dp; 1080p/xhdpi and 4K/xxxhdpi both resolve to 960x540 dp.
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
            assertEquals(reference.catalogCardWidthDp, profile.catalogCardWidthDp)
            assertEquals(reference.catalogCardHeightDp, profile.catalogCardHeightDp)
            assertEquals(reference.catalogPosterHeightDp, profile.catalogPosterHeightDp)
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
        assertTrue(profile.catalogCardWidthDp > 0)
        assertTrue(profile.catalogPosterHeightDp > 0)
        assertTrue(profile.catalogCardHeightDp > profile.catalogPosterHeightDp)
    }
}
