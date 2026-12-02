package com.cinehub.exoplayer

internal data class ComposeAddonAction(val action: String, val url: String)

/** Validates the narrow Activity Result contract; Rust still performs URL normalization and SSRF checks. */
internal object ComposeAddonActionPolicy {
    const val MAX_URL_CHARS = 2_048

    fun normalize(action: String?, rawUrl: String?): ComposeAddonAction? {
        if (action != "install" && action != "remove") return null
        val url =
            rawUrl?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_URL_CHARS } ?: return null
        if (!url.startsWith("https://") &&
            !url.startsWith("http://") &&
            !url.startsWith("stremio://")
        ) {
            return null
        }
        if (url.any(Char::isWhitespace)) return null
        return ComposeAddonAction(action, url)
    }
}
