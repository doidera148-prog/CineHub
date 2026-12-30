package com.cinehub.exoplayer

import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXTRA_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_MEDIUM_LOWER_BOUND
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubDisplayAdapterTest {
    @Test
    fun usesOfficialWidthSizeClassBreakpointsForQualitativeLayoutDecisions() {
        fun widthClass(widthDp: Int) = resolveCineHubDisplayProfile(widthDp, 900).widthClass

        assertEquals(CineHubWidthClass.COMPACT, widthClass(WIDTH_DP_MEDIUM_LOWER_BOUND - 1))
        assertEquals(CineHubWidthClass.MEDIUM, widthClass(WIDTH_DP_MEDIUM_LOWER_BOUND))
        assertEquals(CineHubWidthClass.EXPANDED, widthClass(WIDTH_DP_EXPANDED_LOWER_BOUND))
        assertEquals(CineHubWidthClass.LARGE, widthClass(WIDTH_DP_LARGE_LOWER_BOUND))
        assertEquals(CineHubWidthClass.EXTRA_LARGE, widthClass(WIDTH_DP_EXTRA_LARGE_LOWER_BOUND))
    }

    @Test
    fun usesOfficialHeightSizeClassBreakpointsIndependently() {
        fun heightClass(heightDp: Int) =
            resolveCineHubDisplayProfile(WIDTH_DP_EXPANDED_LOWER_BOUND, heightDp).heightClass

        assertEquals(CineHubHeightClass.COMPACT, heightClass(HEIGHT_DP_MEDIUM_LOWER_BOUND - 1))
        assertEquals(CineHubHeightClass.MEDIUM, heightClass(HEIGHT_DP_MEDIUM_LOWER_BOUND))
        assertEquals(CineHubHeightClass.EXPANDED, heightClass(HEIGHT_DP_EXPANDED_LOWER_BOUND))
    }

    @Test
    fun dimensionsFollowMeasuredWidthAndHeightRatherThanSizeClassTables() {
        val portrait = resolveCineHubDisplayProfile(widthDp = 360, heightDp = 800)
        val landscape = resolveCineHubDisplayProfile(widthDp = 720, heightDp = 400)

        assertEquals(14, portrait.contentPaddingDp)
        assertEquals(14, portrait.verticalPaddingDp)
        assertEquals(15, portrait.sectionSpacingDp)
        assertEquals(10, portrait.posterSpacingDp)
        assertEquals(108, portrait.posterWidthDp)
        assertEquals(154, portrait.posterHeightDp)
        assertEquals(310, portrait.featuredHeightDp)

        assertEquals(29, landscape.contentPaddingDp)
        assertEquals(7, landscape.verticalPaddingDp)
        assertEquals(7, landscape.sectionSpacingDp)
        assertEquals(128, landscape.posterWidthDp)
        assertEquals(183, landscape.posterHeightDp)
        assertEquals(160, landscape.featuredHeightDp)

        assertTrue(landscape.featuredHeightDp < portrait.featuredHeightDp)
        assertTrue(landscape.posterWidthDp > portrait.posterWidthDp)
    }

    @Test
    fun componentTokensScaleWithTheShorterAvailableEdge() {
        val smaller = resolveCineHubDisplayProfile(widthDp = 360, heightDp = 800)
        val larger = resolveCineHubDisplayProfile(widthDp = 720, heightDp = 1600)

        assertTrue(smaller.cardPaddingDp < larger.cardPaddingDp)
        assertTrue(smaller.inputPaddingDp < larger.inputPaddingDp)
        assertTrue(smaller.iconSizeDp < larger.iconSizeDp)
        assertTrue(smaller.progressStrokeWidthDp < larger.progressStrokeWidthDp)
        assertTrue(smaller.cardCornerRadiusDp < larger.cardCornerRadiusDp)
        assertTrue(
            smaller.bottomNavIndicatorActiveWidthDp <
                larger.bottomNavIndicatorActiveWidthDp
        )
    }

    @Test
    fun zeroOrNegativeConstraintsNeverProduceNegativeDimensions() {
        val profiles = listOf(
            resolveCineHubDisplayProfile(widthDp = 0, heightDp = 0),
            resolveCineHubDisplayProfile(widthDp = -1, heightDp = 800),
            resolveCineHubDisplayProfile(widthDp = 360, heightDp = -1)
        )

        profiles.forEach { profile ->
            val dimensions = listOf(
                profile.contentPaddingDp,
                profile.verticalPaddingDp,
                profile.sectionSpacingDp,
                profile.posterSpacingDp,
                profile.posterWidthDp,
                profile.posterHeightDp,
                profile.posterTextSpacingDp,
                profile.microSpacingDp,
                profile.fineSpacingDp,
                profile.pageInsetDp,
                profile.smallSpacingDp,
                profile.compactSpacingDp,
                profile.mediumSpacingDp,
                profile.regularSpacingDp,
                profile.wideSpacingDp,
                profile.largeSpacingDp,
                profile.extraLargeSpacingDp,
                profile.cardPaddingDp,
                profile.inputPaddingDp,
                profile.smallIconSizeDp,
                profile.iconSizeDp,
                profile.progressStrokeWidthDp,
                profile.smallCornerRadiusDp,
                profile.cardCornerRadiusDp,
                profile.heroCornerRadiusDp,
                profile.featuredHeightDp,
                profile.featuredCopyPaddingDp,
                profile.bottomNavHorizontalPaddingDp,
                profile.bottomNavVerticalPaddingDp,
                profile.bottomNavItemCornerRadiusDp,
                profile.bottomNavItemSpacingDp,
                profile.bottomNavIndicatorActiveWidthDp,
                profile.bottomNavIndicatorInactiveWidthDp,
                profile.bottomNavIndicatorHeightDp,
                profile.bottomNavIndicatorGapDp
            )
            assertTrue(dimensions.all { it >= 0 })
        }
    }

    @Test
    fun resolverUsesTheWindowSizeClassOnlyForQualitativeTypography() {
        val compact = resolveCineHubDisplayProfile(widthDp = 599, heightDp = 900)
        val medium = resolveCineHubDisplayProfile(widthDp = 600, heightDp = 900)
        val expanded = resolveCineHubDisplayProfile(widthDp = 840, heightDp = 900)

        assertEquals(CineHubWidthClass.COMPACT, compact.widthClass)
        assertEquals(CineHubWidthClass.MEDIUM, medium.widthClass)
        assertEquals(CineHubWidthClass.EXPANDED, expanded.widthClass)
        assertTrue(compact.headerTitleSp < medium.headerTitleSp)
        assertTrue(medium.headerTitleSp < expanded.headerTitleSp)
        assertTrue(compact.posterTitleSp < expanded.posterTitleSp)

        // At an identical measured width/height, the profile is deterministic.
        assertEquals(
            resolveCineHubDisplayProfile(widthDp = 599, heightDp = 900),
            compact
        )
    }
}
