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
 * Component dimensions are derived from the constraints offered to each screen root.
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
            headerTitleSp = 26,
            catalogTitleSp = 18,
            posterTitleSp = 12,
            posterSubtitleSp = 10
        )
        CineHubWidthClass.MEDIUM -> CineHubDisplayProfile(
            widthClass = widthClass,
            heightClass = heightClass,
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
            headerTitleSp = 32,
            catalogTitleSp = 21,
            posterTitleSp = 14,
            posterSubtitleSp = 12
        )
    }
}
