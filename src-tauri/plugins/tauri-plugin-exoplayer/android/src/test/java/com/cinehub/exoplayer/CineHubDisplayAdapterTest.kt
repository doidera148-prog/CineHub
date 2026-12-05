package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class CineHubDisplayAdapterTest {
    @Test
    fun selectsCompactProfileBelow360Dp() {
        val profile = resolveCineHubDisplayProfile(widthDp = 359, isGoogleTv = false)

        assertEquals(CineHubWidthClass.COMPACT, profile.widthClass)
        assertEquals(108, profile.posterWidthDp)
        assertEquals(12, profile.contentPaddingDp)
    }

    @Test
    fun selectsMediumProfileFrom360Through599Dp() {
        assertEquals(
            CineHubWidthClass.MEDIUM,
            resolveCineHubDisplayProfile(360, false).widthClass
        )
        assertEquals(
            CineHubWidthClass.MEDIUM,
            resolveCineHubDisplayProfile(599, false).widthClass
        )
    }

    @Test
    fun selectsExpandedProfileFrom600Dp() {
        val profile = resolveCineHubDisplayProfile(widthDp = 600, isGoogleTv = false)

        assertEquals(CineHubWidthClass.EXPANDED, profile.widthClass)
        assertEquals(148, profile.posterWidthDp)
        assertEquals(24, profile.contentPaddingDp)
    }

    @Test
    fun leanbackProfileDoesNotDependOnReportedWindowWidth() {
        val narrow = resolveCineHubDisplayProfile(widthDp = 320, isGoogleTv = true)
        val wide = resolveCineHubDisplayProfile(widthDp = 1280, isGoogleTv = true)

        assertEquals(CineHubWidthClass.TV, narrow.widthClass)
        assertEquals(narrow, wide)
    }
}
