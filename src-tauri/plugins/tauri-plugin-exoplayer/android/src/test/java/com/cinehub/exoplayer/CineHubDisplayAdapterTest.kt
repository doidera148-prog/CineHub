package com.cinehub.exoplayer

import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXTRA_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_MEDIUM_LOWER_BOUND
import org.junit.Assert.assertEquals
import org.junit.Test

class CineHubDisplayAdapterTest {
    private fun profile(widthDp: Int, heightDp: Int = 900) =
        resolveCineHubDisplayProfile(WindowSizeClass(widthDp, heightDp))

    @Test
    fun usesOfficialWidthSizeClassBreakpoints() {
        assertEquals(
            CineHubWidthClass.COMPACT,
            profile(WIDTH_DP_MEDIUM_LOWER_BOUND - 1).widthClass
        )
        assertEquals(
            CineHubWidthClass.MEDIUM,
            profile(WIDTH_DP_MEDIUM_LOWER_BOUND).widthClass
        )
        assertEquals(
            CineHubWidthClass.EXPANDED,
            profile(WIDTH_DP_EXPANDED_LOWER_BOUND).widthClass
        )
        assertEquals(
            CineHubWidthClass.LARGE,
            profile(WIDTH_DP_LARGE_LOWER_BOUND).widthClass
        )
        assertEquals(
            CineHubWidthClass.EXTRA_LARGE,
            profile(WIDTH_DP_EXTRA_LARGE_LOWER_BOUND).widthClass
        )
    }

    @Test
    fun usesOfficialHeightSizeClassBreakpointsIndependently() {
        assertEquals(
            CineHubHeightClass.COMPACT,
            profile(
                widthDp = WIDTH_DP_EXPANDED_LOWER_BOUND,
                heightDp = HEIGHT_DP_MEDIUM_LOWER_BOUND - 1
            ).heightClass
        )
        assertEquals(
            CineHubHeightClass.MEDIUM,
            profile(
                widthDp = WIDTH_DP_EXPANDED_LOWER_BOUND,
                heightDp = HEIGHT_DP_MEDIUM_LOWER_BOUND
            ).heightClass
        )
        assertEquals(
            CineHubHeightClass.EXPANDED,
            profile(
                widthDp = WIDTH_DP_EXPANDED_LOWER_BOUND,
                heightDp = HEIGHT_DP_EXPANDED_LOWER_BOUND
            ).heightClass
        )
    }

    @Test
    fun largeWidthClassesRetainTheirOfficialClassification() {
        assertEquals(
            CineHubWidthClass.LARGE,
            profile(
                WIDTH_DP_LARGE_LOWER_BOUND,
                HEIGHT_DP_EXPANDED_LOWER_BOUND
            ).widthClass
        )
        assertEquals(
            CineHubWidthClass.EXTRA_LARGE,
            profile(
                WIDTH_DP_EXTRA_LARGE_LOWER_BOUND,
                HEIGHT_DP_EXPANDED_LOWER_BOUND
            ).widthClass
        )
    }
}
