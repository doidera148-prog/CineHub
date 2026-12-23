package com.cinehub.exoplayer

import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXTRA_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_MEDIUM_LOWER_BOUND

/**
 * CineHub presentation tokens selected from the AndroidX window size classes.
 *
 * The width and height classifications use Google's recommended WindowSizeClass breakpoints.
 * Spacing, typography, and image dimensions are product styling tokens: Google does not define
 * universal values for these individual CineHub components.
 */
internal enum class CineHubWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED,
    LARGE,
    EXTRA_LARGE
}

internal enum class CineHubHeightClass {
    COMPACT,
    MEDIUM,
    EXPANDED
}

internal data class CineHubDisplayProfile(
    val widthClass: CineHubWidthClass,
    val heightClass: CineHubHeightClass,
    val contentPaddingDp: Int,
    val verticalPaddingDp: Int,
    val sectionSpacingDp: Int,
    val posterSpacingDp: Int,
    val posterWidthDp: Int,
    val posterHeightDp: Int,
    val posterTextSpacingDp: Int,
    val headerTitleSp: Int,
    val catalogTitleSp: Int,
    val posterTitleSp: Int,
    val posterSubtitleSp: Int
)

internal fun resolveCineHubDisplayProfile(windowSizeClass: WindowSizeClass): CineHubDisplayProfile {
    val widthClass = when {
        windowSizeClass.isWidthAtLeastBreakpoint(WIDTH_DP_EXTRA_LARGE_LOWER_BOUND) ->
            CineHubWidthClass.EXTRA_LARGE
        windowSizeClass.isWidthAtLeastBreakpoint(WIDTH_DP_LARGE_LOWER_BOUND) ->
            CineHubWidthClass.LARGE
        windowSizeClass.isWidthAtLeastBreakpoint(WIDTH_DP_EXPANDED_LOWER_BOUND) ->
            CineHubWidthClass.EXPANDED
        windowSizeClass.isWidthAtLeastBreakpoint(WIDTH_DP_MEDIUM_LOWER_BOUND) ->
            CineHubWidthClass.MEDIUM
        else -> CineHubWidthClass.COMPACT
    }
    val heightClass = when {
        windowSizeClass.isHeightAtLeastBreakpoint(HEIGHT_DP_EXPANDED_LOWER_BOUND) ->
            CineHubHeightClass.EXPANDED
        windowSizeClass.isHeightAtLeastBreakpoint(HEIGHT_DP_MEDIUM_LOWER_BOUND) ->
            CineHubHeightClass.MEDIUM
        else -> CineHubHeightClass.COMPACT
    }

    return when (widthClass) {
        CineHubWidthClass.COMPACT -> CineHubDisplayProfile(
            widthClass = widthClass,
            heightClass = heightClass,
            contentPaddingDp = 12,
            verticalPaddingDp = 10,
            sectionSpacingDp = 10,
            posterSpacingDp = 10,
            posterWidthDp = 108,
            posterHeightDp = 154,
            posterTextSpacingDp = 6,
            headerTitleSp = 26,
            catalogTitleSp = 18,
            posterTitleSp = 12,
            posterSubtitleSp = 10
        )
        CineHubWidthClass.MEDIUM -> CineHubDisplayProfile(
            widthClass = widthClass,
            heightClass = heightClass,
            contentPaddingDp = 16,
            verticalPaddingDp = 12,
            sectionSpacingDp = 12,
            posterSpacingDp = 12,
            posterWidthDp = 122,
            posterHeightDp = 174,
            posterTextSpacingDp = 7,
            headerTitleSp = 29,
            catalogTitleSp = 19,
            posterTitleSp = 13,
            posterSubtitleSp = 11
        )
        CineHubWidthClass.EXPANDED,
        CineHubWidthClass.LARGE,
        CineHubWidthClass.EXTRA_LARGE -> CineHubDisplayProfile(
            widthClass = widthClass,
            heightClass = heightClass,
            contentPaddingDp = 24,
            verticalPaddingDp = 16,
            sectionSpacingDp = 16,
            posterSpacingDp = 16,
            posterWidthDp = 148,
            posterHeightDp = 210,
            posterTextSpacingDp = 8,
            headerTitleSp = 32,
            catalogTitleSp = 21,
            posterTitleSp = 14,
            posterSubtitleSp = 12
        )
    }
}
