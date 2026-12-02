package com.cinehub.exoplayer

/** Safe identifier-only selection returned from the native Compose catalog. */
internal data class ComposeDetailSelection(
    val id: String,
    val kind: String,
    val contentKind: String
)

internal object ComposeDetailSelectionPolicy {
    private const val MAX_ID_LENGTH = 256
    private val supportedKinds = setOf("movie", "series", "anime")

    fun normalize(id: String?, kind: String?, contentKind: String?): ComposeDetailSelection? {
        val safeId =
            id?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_ID_LENGTH } ?: return null
        val safeKind = kind?.trim()?.lowercase()?.takeIf { it in supportedKinds } ?: return null
        val safeContentKind = contentKind?.trim()?.lowercase().orEmpty()
        if (safeContentKind.isNotEmpty() && safeContentKind != "anime") return null
        return ComposeDetailSelection(safeId, safeKind, safeContentKind)
    }

    /** Resolve anime stream IDs even when Stremio metadata reports the parent kind as series. */
    fun episodeKind(kind: String?, contentKind: String?): String =
        if (kind?.trim()?.lowercase() == "anime" || contentKind?.trim()?.lowercase() == "anime") {
            "anime"
        } else {
            "series"
        }
}
