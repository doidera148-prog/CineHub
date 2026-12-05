package com.cinehub.exoplayer

/**
 * Responsive dimensions for the native Android shell.
 *
 * Width is measured in dp (the actual available logical window width), not physical pixels.
 * Compose already applies Android density and font scaling; do not scale sp values by density.
 */
internal enum class CineHubWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED,
    TV
}

internal data class CineHubDisplayProfile(
    val widthClass: CineHubWidthClass,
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

internal fun resolveCineHubDisplayProfile(
    widthDp: Int,
    isGoogleTv: Boolean
): CineHubDisplayProfile {
    if (isGoogleTv) {
        return CineHubDisplayProfile(
            widthClass = CineHubWidthClass.TV,
            contentPaddingDp = 48,
            verticalPaddingDp = 24,
            sectionSpacingDp = 20,
            posterSpacingDp = 20,
            posterWidthDp = 180,
            posterHeightDp = 256,
            posterTextSpacingDp = 8,
            headerTitleSp = 32,
            catalogTitleSp = 24,
            posterTitleSp = 16,
            posterSubtitleSp = 13
        )
    }

    return when {
        widthDp < 360 -> CineHubDisplayProfile(
            widthClass = CineHubWidthClass.COMPACT,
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
        widthDp < 600 -> CineHubDisplayProfile(
            widthClass = CineHubWidthClass.MEDIUM,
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
        else -> CineHubDisplayProfile(
            widthClass = CineHubWidthClass.EXPANDED,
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
