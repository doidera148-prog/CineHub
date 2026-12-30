package com.cinehub.exoplayer

import androidx.window.core.layout.WindowSizeClass
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.HEIGHT_DP_MEDIUM_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXPANDED_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_EXTRA_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_LARGE_LOWER_BOUND
import androidx.window.core.layout.WindowSizeClass.Companion.WIDTH_DP_MEDIUM_LOWER_BOUND
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * CineHub presentation metrics derived from the actual measured screen bounds.
 *
 * Window size classes are retained only for qualitative typography decisions. Every spacing,
 * image, radius, icon, and control dimension is calculated from the available width or height;
 * none of the component dimensions is selected from a fixed dp table.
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
    val microSpacingDp: Int,
    val fineSpacingDp: Int,
    val smallSpacingDp: Int,
    val compactSpacingDp: Int,
    val mediumSpacingDp: Int,
    val regularSpacingDp: Int,
    val wideSpacingDp: Int,
    val largeSpacingDp: Int,
    val extraLargeSpacingDp: Int,
    val cardPaddingDp: Int,
    val inputPaddingDp: Int,
    val pageInsetDp: Int,
    val smallIconSizeDp: Int,
    val iconSizeDp: Int,
    val progressStrokeWidthDp: Int,
    val smallCornerRadiusDp: Int,
    val cardCornerRadiusDp: Int,
    val heroCornerRadiusDp: Int,
    val featuredHeightDp: Int,
    val featuredCopyPaddingDp: Int,
    val bottomNavHorizontalPaddingDp: Int,
    val bottomNavVerticalPaddingDp: Int,
    val bottomNavItemCornerRadiusDp: Int,
    val bottomNavItemSpacingDp: Int,
    val bottomNavIndicatorActiveWidthDp: Int,
    val bottomNavIndicatorInactiveWidthDp: Int,
    val bottomNavIndicatorHeightDp: Int,
    val bottomNavIndicatorGapDp: Int,
    val headerTitleSp: Int,
    val catalogTitleSp: Int,
    val posterTitleSp: Int,
    val posterSubtitleSp: Int
)

/**
 * Resolves dimensions from the content bounds provided by BoxWithConstraints.
 *
 * Ratios are CineHub presentation proportions, not Google-prescribed component sizes. The
 * aspect-ratio and available-height terms prevent portrait artwork and the featured panel from
 * expanding past the vertical space available in landscape windows.
 */
internal fun resolveCineHubDisplayProfile(widthDp: Int, heightDp: Int): CineHubDisplayProfile {
    val availableWidth = widthDp.coerceAtLeast(0)
    val availableHeight = heightDp.coerceAtLeast(0)
    val shortEdge = min(availableWidth, availableHeight).toFloat()
    val windowSizeClass = WindowSizeClass(availableWidth, availableHeight)

    fun fromShortEdge(fraction: Float): Int = (shortEdge * fraction).roundToInt()
    fun fromWidth(fraction: Float): Int = (availableWidth * fraction).roundToInt()
    fun fromHeight(fraction: Float): Int = (availableHeight * fraction).roundToInt()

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

    val posterWidth = min(fromWidth(0.30f), fromHeight(0.32f))
    val featuredHeight = min(fromWidth(0.86f), fromHeight(0.40f))

    return CineHubDisplayProfile(
        widthClass = widthClass,
        heightClass = heightClass,
        contentPaddingDp = fromWidth(0.04f),
        verticalPaddingDp = fromHeight(0.018f),
        sectionSpacingDp = fromHeight(0.0185f),
        posterSpacingDp = fromShortEdge(0.0278f),
        posterWidthDp = posterWidth,
        posterHeightDp = (posterWidth * (154f / 108f)).roundToInt(),
        posterTextSpacingDp = fromShortEdge(0.0167f),
        microSpacingDp = fromShortEdge(0.0056f),
        fineSpacingDp = fromShortEdge(0.0083f),
        smallSpacingDp = fromShortEdge(0.0139f),
        compactSpacingDp = fromShortEdge(0.0222f),
        mediumSpacingDp = fromShortEdge(0.0278f),
        regularSpacingDp = fromShortEdge(0.0333f),
        wideSpacingDp = fromShortEdge(0.0417f),
        largeSpacingDp = fromShortEdge(0.05f),
        extraLargeSpacingDp = fromShortEdge(0.0556f),
        cardPaddingDp = fromShortEdge(0.0222f),
        inputPaddingDp = fromShortEdge(0.0417f),
        pageInsetDp = fromWidth(0.05f),
        smallIconSizeDp = fromShortEdge(0.0556f),
        iconSizeDp = fromShortEdge(0.0667f),
        progressStrokeWidthDp = fromShortEdge(0.0056f),
        smallCornerRadiusDp = fromShortEdge(0.0222f),
        cardCornerRadiusDp = fromShortEdge(0.0333f),
        heroCornerRadiusDp = fromShortEdge(0.0667f),
        featuredHeightDp = featuredHeight,
        featuredCopyPaddingDp = fromShortEdge(0.0556f),
        bottomNavHorizontalPaddingDp = fromShortEdge(0.0194f),
        bottomNavVerticalPaddingDp = fromShortEdge(0.025f),
        bottomNavItemCornerRadiusDp = fromShortEdge(0.0361f),
        bottomNavItemSpacingDp = fromShortEdge(0.0083f),
        bottomNavIndicatorActiveWidthDp = fromShortEdge(0.0611f),
        bottomNavIndicatorInactiveWidthDp = fromShortEdge(0.0194f),
        bottomNavIndicatorHeightDp = fromShortEdge(0.0139f),
        bottomNavIndicatorGapDp = fromShortEdge(0.0056f),
        headerTitleSp = when (widthClass) {
            CineHubWidthClass.COMPACT -> 26
            CineHubWidthClass.MEDIUM -> 29
            CineHubWidthClass.EXPANDED,
            CineHubWidthClass.LARGE,
            CineHubWidthClass.EXTRA_LARGE -> 32
        },
        catalogTitleSp = when (widthClass) {
            CineHubWidthClass.COMPACT -> 18
            CineHubWidthClass.MEDIUM -> 19
            CineHubWidthClass.EXPANDED,
            CineHubWidthClass.LARGE,
            CineHubWidthClass.EXTRA_LARGE -> 21
        },
        posterTitleSp = when (widthClass) {
            CineHubWidthClass.COMPACT -> 12
            CineHubWidthClass.MEDIUM -> 13
            CineHubWidthClass.EXPANDED,
            CineHubWidthClass.LARGE,
            CineHubWidthClass.EXTRA_LARGE -> 14
        },
        posterSubtitleSp = when (widthClass) {
            CineHubWidthClass.COMPACT -> 10
            CineHubWidthClass.MEDIUM -> 11
            CineHubWidthClass.EXPANDED,
            CineHubWidthClass.LARGE,
            CineHubWidthClass.EXTRA_LARGE -> 12
        }
    )
}
