package com.cinehub.exoplayer

/** Limites compartilhados da entrada de pesquisa nativa. */
internal object ComposeSearchPolicy {
    const val MAX_QUERY_CHARS = 200
    const val MAX_RESULTS = 216

    fun normalizeQuery(raw: String?): String? =
        raw?.trim()?.take(MAX_QUERY_CHARS)?.takeIf { it.isNotBlank() }
}
