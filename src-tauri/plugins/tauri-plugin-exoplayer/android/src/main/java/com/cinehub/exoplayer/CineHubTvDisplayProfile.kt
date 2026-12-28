/*
 * Android TV layout metrics derived from the actual Compose window constraints.
 * Safe margins follow the Android TV layout guide's proportional overscan guidance.
 *
 * These are relative presentation tokens, not device-resolution or manufacturer
 * presets. Component constraints remain the final authority during measurement.
 */
package com.cinehub.exoplayer

import kotlin.math.roundToInt

private const val LIBRARY_LAYOUT_WIDTH_FRACTION = 0.154f
private const val LIBRARY_LAYOUT_HEIGHT_FRACTION = 0.19f
private const val LIBRARY_POSTER_WIDTH_FRACTION = 0.4324f
private const val LIBRARY_POSTER_HEIGHT_TO_WIDTH_RATIO = 16f / 10.5f

internal data class CineHubTvDisplayProfile(
    val safeHorizontalMarginDp: Int,
    val safeVerticalMarginDp: Int,
    val navigationRailWidthDp: Int,
    val navigationGapDp: Int,
    val sectionSpacingDp: Int,
    val featuredHeroHeightDp: Int,
    val compactFeaturedHeroHeightDp: Int,
    val heroCopyHorizontalPaddingDp: Int,
    val heroCopyVerticalPaddingDp: Int,
    val heroContentSpacingDp: Int,
    val heroLogoHeightDp: Int,
    val categorySpacingDp: Int,
    val catalogSectionSpacingDp: Int,
    val catalogHeaderSpacingDp: Int,
    val catalogCardSpacingDp: Int,
    val libraryPosterWidthDp: Int,
    val libraryPosterHeightDp: Int
)

internal fun resolveCineHubTvDisplayProfile(widthDp: Int, heightDp: Int): CineHubTvDisplayProfile {
    val availableWidth = widthDp.coerceAtLeast(1)
    val availableHeight = heightDp.coerceAtLeast(1)
    val safeHorizontalMargin = (availableWidth * 0.05f).roundToInt()
    val safeVerticalMargin = (availableHeight * 0.05f).roundToInt()
    val navigationRailWidth = (availableWidth * 0.171f).roundToInt()
    val navigationGap = (availableWidth * 0.025f).roundToInt()
    val catalogWidth = (
        availableWidth - 2 * safeHorizontalMargin - navigationRailWidth - navigationGap
        ).coerceAtLeast(0)

    // Library artwork keeps its own proportional envelope, independent of Home cards.
    val libraryLayoutWidth = minOf(
        (availableWidth * LIBRARY_LAYOUT_WIDTH_FRACTION).roundToInt(),
        (availableHeight * LIBRARY_LAYOUT_HEIGHT_FRACTION).roundToInt(),
        catalogWidth
    ).coerceAtLeast(0)
    val libraryPosterWidth = (libraryLayoutWidth * LIBRARY_POSTER_WIDTH_FRACTION).roundToInt()
    val libraryPosterHeight =
        (libraryPosterWidth * LIBRARY_POSTER_HEIGHT_TO_WIDTH_RATIO).roundToInt()

    return CineHubTvDisplayProfile(
        safeHorizontalMarginDp = safeHorizontalMargin,
        safeVerticalMarginDp = safeVerticalMargin,
        navigationRailWidthDp = navigationRailWidth,
        navigationGapDp = navigationGap,
        sectionSpacingDp = (availableHeight * 0.0185f).roundToInt(),
        featuredHeroHeightDp = (availableHeight * 0.18f).roundToInt(),
        compactFeaturedHeroHeightDp = (availableHeight * 0.115f).roundToInt(),
        heroCopyHorizontalPaddingDp = (availableWidth * 0.025f).roundToInt(),
        heroCopyVerticalPaddingDp = (availableHeight * 0.015f).roundToInt(),
        heroContentSpacingDp = (availableHeight * 0.012f).roundToInt(),
        heroLogoHeightDp = (availableHeight * 0.082f).roundToInt(),
        categorySpacingDp = (availableWidth * 0.0125f).roundToInt(),
        catalogSectionSpacingDp = (availableHeight * 0.037f).roundToInt(),
        catalogHeaderSpacingDp = (availableHeight * 0.0185f).roundToInt(),
        catalogCardSpacingDp = (availableWidth * 0.0167f).roundToInt(),
        libraryPosterWidthDp = libraryPosterWidth,
        libraryPosterHeightDp = libraryPosterHeight
    )
}
