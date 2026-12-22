/*
 * Android TV layout metrics based on the official 960 x 540 dp design canvas.
 * Safe margins follow the Android TV layout guide's 5% overscan guidance.
 *
 * Resolve from the actual Compose constraints (available window area), not the
 * physical panel resolution or a manufacturer/model identifier.
 */
package com.cinehub.exoplayer

import kotlin.math.roundToInt

internal data class CineHubTvDisplayProfile(
    val safeHorizontalMarginDp: Int,
    val safeVerticalMarginDp: Int,
    val navigationRailWidthDp: Int,
    val navigationGapDp: Int,
    val sectionSpacingDp: Int,
    val featuredHeroHeightDp: Int,
    val heroCopyHorizontalPaddingDp: Int,
    val heroCopyVerticalPaddingDp: Int,
    val heroContentSpacingDp: Int,
    val heroLogoHeightDp: Int,
    val categorySpacingDp: Int,
    val catalogSectionSpacingDp: Int,
    val catalogHeaderSpacingDp: Int,
    val catalogCardSpacingDp: Int,
    val catalogCardWidthDp: Int,
    val catalogCardHeightDp: Int,
    val catalogPosterHeightDp: Int,
    val focusedCatalogCardHeightDp: Int,
    val libraryPosterWidthDp: Int,
    val libraryPosterHeightDp: Int
)

internal fun resolveCineHubTvDisplayProfile(
    widthDp: Int,
    heightDp: Int
): CineHubTvDisplayProfile {
    val availableWidth = widthDp.coerceAtLeast(1)
    val availableHeight = heightDp.coerceAtLeast(1)

    val cardWidth = (availableWidth * 0.192f).roundToInt().coerceIn(160, 220)
    val cardHeight = (cardWidth * 1.1087f).roundToInt()
    val posterHeight = (cardWidth * 0.7391f).roundToInt()

    return CineHubTvDisplayProfile(
        safeHorizontalMarginDp = (availableWidth * 0.05f).roundToInt().coerceIn(24, 58),
        safeVerticalMarginDp = (availableHeight * 0.05f).roundToInt().coerceIn(16, 28),
        navigationRailWidthDp = (availableWidth * 0.171f).roundToInt().coerceIn(136, 220),
        navigationGapDp = (availableWidth * 0.025f).roundToInt().coerceIn(16, 32),
        sectionSpacingDp = (availableHeight * 0.0185f).roundToInt().coerceIn(8, 16),
        featuredHeroHeightDp = (availableHeight * 0.34f).roundToInt().coerceIn(156, 240),
        heroCopyHorizontalPaddingDp = (availableWidth * 0.025f).roundToInt().coerceIn(16, 32),
        heroCopyVerticalPaddingDp = (availableHeight * 0.024f).roundToInt().coerceIn(10, 18),
        heroContentSpacingDp = (availableHeight * 0.012f).roundToInt().coerceIn(6, 9),
        heroLogoHeightDp = (availableHeight * 0.102f).roundToInt().coerceIn(48, 76),
        categorySpacingDp = (availableWidth * 0.0125f).roundToInt().coerceIn(10, 16),
        catalogSectionSpacingDp = (availableHeight * 0.037f).roundToInt().coerceIn(14, 20),
        catalogHeaderSpacingDp = (availableHeight * 0.0185f).roundToInt().coerceIn(8, 16),
        catalogCardSpacingDp = (availableWidth * 0.0167f).roundToInt().coerceIn(12, 20),
        catalogCardWidthDp = cardWidth,
        catalogCardHeightDp = cardHeight,
        catalogPosterHeightDp = posterHeight,
        focusedCatalogCardHeightDp = cardHeight + 76,
        libraryPosterWidthDp = (cardWidth * 0.348f).roundToInt(),
        libraryPosterHeightDp = (posterHeight * 0.676f).roundToInt()
    )
}
