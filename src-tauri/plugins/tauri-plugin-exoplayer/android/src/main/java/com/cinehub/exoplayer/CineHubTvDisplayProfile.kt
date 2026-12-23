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

internal fun resolveCineHubTvCatalogCardWidth(availableWidthDp: Int): Int {
    return (availableWidthDp.coerceAtLeast(1) * 0.154f).roundToInt().coerceIn(80, 220)
}

internal fun resolveCineHubTvCatalogPosterHeight(cardWidthDp: Int): Int {
    return (cardWidthDp.coerceAtLeast(1) * (16f / 10.5f)).roundToInt()
}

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

    // Match JetStream Compose TV's vertical poster ratio (10.5:16), while
    // constraining card width by both available width and height.
    // Reserve enough vertical room for the first catalog row on 720p/1080p TVs.
    // The content viewport is shorter than the physical canvas because rail, hero,
    // category chips and safe margins all consume space above the catalog.
    val cardWidth = minOf(
        (availableWidth * 0.154f).roundToInt().coerceAtLeast(80),
        (availableHeight * 0.18f).roundToInt().coerceAtLeast(80),
        catalogWidth
    ).coerceIn(80, 220)
    val posterHeight = (cardWidth * (16f / 10.5f)).roundToInt()
    // Two-line titles plus the metadata line need a real footer budget.
    // The previous 72dp allocation clipped the second title line/metadata on TV.
    val libraryPosterWidth = (cardWidth * 0.4324f).roundToInt()
    val libraryPosterHeight = (libraryPosterWidth * (16f / 10.5f)).roundToInt()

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
