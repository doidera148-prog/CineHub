/*
 * Android TV layout metrics based on the official 960 x 540 dp design canvas.
 * Safe margins follow the Android TV layout guide's 5% overscan guidance.
 *
 * Resolve from the actual Compose constraints (available window area), not the
 * physical panel resolution or a manufacturer/model identifier.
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

internal fun resolveCineHubTvDisplayProfile(
    widthDp: Int,
    heightDp: Int
): CineHubTvDisplayProfile {
    val availableWidth = widthDp.coerceAtLeast(1)
    val availableHeight = heightDp.coerceAtLeast(1)
    val safeHorizontalMargin = (availableWidth * 0.05f).roundToInt().coerceIn(16, 58)
    val safeVerticalMargin = (availableHeight * 0.05f).roundToInt().coerceIn(12, 28)
    val navigationRailWidth = (availableWidth * 0.171f).roundToInt().coerceIn(112, 220)
    val navigationGap = (availableWidth * 0.025f).roundToInt().coerceIn(8, 32)
    val catalogWidth = (
        availableWidth - 2 * safeHorizontalMargin - navigationRailWidth - navigationGap
        ).coerceAtLeast(80)

    // Library artwork has its own adaptive envelope, separate from Home cards.
    // The fractions below are CineHub presentation tokens, not Google mandates.
    // Home cards measure against their LazyRow constraints; reusing that height
    // fraction here would silently resize Library posters when Home changes.
    val libraryLayoutWidth = minOf(
        (availableWidth * LIBRARY_LAYOUT_WIDTH_FRACTION).roundToInt().coerceAtLeast(80),
        (availableHeight * LIBRARY_LAYOUT_HEIGHT_FRACTION).roundToInt().coerceAtLeast(80),
        catalogWidth
    ).coerceIn(80, 220)
    val libraryPosterWidth = (libraryLayoutWidth * LIBRARY_POSTER_WIDTH_FRACTION).roundToInt()
    val libraryPosterHeight =
        (libraryPosterWidth * LIBRARY_POSTER_HEIGHT_TO_WIDTH_RATIO).roundToInt()

    return CineHubTvDisplayProfile(
        safeHorizontalMarginDp = safeHorizontalMargin,
        safeVerticalMarginDp = safeVerticalMargin,
        navigationRailWidthDp = navigationRailWidth,
        navigationGapDp = navigationGap,
        sectionSpacingDp = (availableHeight * 0.0185f).roundToInt().coerceIn(8, 16),
        featuredHeroHeightDp = (availableHeight * 0.18f).roundToInt().coerceIn(96, 220),
        compactFeaturedHeroHeightDp = (availableHeight * 0.115f).roundToInt().coerceIn(48, 72),
        heroCopyHorizontalPaddingDp = (availableWidth * 0.025f).roundToInt().coerceIn(16, 32),
        heroCopyVerticalPaddingDp = (availableHeight * 0.015f).roundToInt().coerceIn(8, 16),
        heroContentSpacingDp = (availableHeight * 0.012f).roundToInt().coerceIn(5, 8),
        heroLogoHeightDp = (availableHeight * 0.082f).roundToInt().coerceIn(36, 64),
        categorySpacingDp = (availableWidth * 0.0125f).roundToInt().coerceIn(10, 16),
        catalogSectionSpacingDp = (availableHeight * 0.037f).roundToInt().coerceIn(14, 20),
        catalogHeaderSpacingDp = (availableHeight * 0.0185f).roundToInt().coerceIn(8, 16),
        catalogCardSpacingDp = (availableWidth * 0.0167f).roundToInt().coerceIn(12, 20),
        libraryPosterWidthDp = libraryPosterWidth,
        libraryPosterHeightDp = libraryPosterHeight
    )
}
