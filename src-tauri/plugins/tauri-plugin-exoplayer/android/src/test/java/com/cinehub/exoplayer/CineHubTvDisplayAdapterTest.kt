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
        assertEquals(184, profile.featuredHeroHeightDp)
        assertEquals(13, profile.heroCopyVerticalPaddingDp)
        assertEquals(55, profile.heroLogoHeightDp)
        assertEquals(148, profile.catalogCardWidthDp)
        assertEquals(284, profile.catalogCardHeightDp)
        assertEquals(226, profile.catalogPosterHeightDp)
        assertEquals(64, profile.libraryPosterWidthDp)
        assertEquals(98, profile.libraryPosterHeightDp)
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
        assertEquals(156, profile.featuredHeroHeightDp)
        assertEquals(111, profile.catalogCardWidthDp)
        assertTrue(profile.catalogPosterHeightDp < 226)
        assertTrue(profile.catalogCardHeightDp < 284)
    }

    @Test
    fun largeAvailableWindowUsesBoundedMarginsAndLargerCards() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 1920, heightDp = 1080)

        assertEquals(58, profile.safeHorizontalMarginDp)
        assertEquals(28, profile.safeVerticalMarginDp)
        assertEquals(220, profile.navigationRailWidthDp)
        assertEquals(240, profile.featuredHeroHeightDp)
        assertEquals(220, profile.catalogCardWidthDp)
        assertTrue(profile.catalogPosterHeightDp > 226)
        assertTrue(profile.libraryPosterHeightDp > 98)
    }

    @Test
    fun invalidOrVerySmallConstraintsNeverProduceNegativeDimensions() {
        val profile = resolveCineHubTvDisplayProfile(widthDp = 0, heightDp = -1)

        assertTrue(profile.safeHorizontalMarginDp > 0)
        assertTrue(profile.safeVerticalMarginDp > 0)
        assertTrue(profile.navigationRailWidthDp > 0)
        assertTrue(profile.featuredHeroHeightDp > 0)
        assertTrue(profile.catalogCardWidthDp > 0)
        assertTrue(profile.catalogPosterHeightDp > 0)
        assertTrue(profile.catalogCardHeightDp > profile.catalogPosterHeightDp)
    }
}
