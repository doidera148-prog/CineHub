package com.cinehub.exoplayer.data.addons.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Canonicalizes addon installation URLs using the same contract as Rust normalize_url().
 *
 * This deliberately performs URL-shape normalization only. Public-address validation remains
 * in AddonHttpDataSource so every initial request and redirect is checked at connection time.
 */
internal object AddonUrlNormalizer {
    private const val MAX_URL_BYTES = 2_048
    private const val STREMIO_SCHEME_PREFIX = "stremio://"
    private const val MANIFEST_SUFFIX = "/manifest.json"

    fun normalize(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty() && trimmed.toByteArray(Charsets.UTF_8).size <= MAX_URL_BYTES) {
            "Addon URL must contain at most 2048 UTF-8 bytes."
        }

        val candidate = if (trimmed.startsWith(STREMIO_SCHEME_PREFIX)) {
            "https://" + trimmed.removePrefix(STREMIO_SCHEME_PREFIX)
        } else {
            trimmed
        }
        val parsed = candidate.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid addon URL.")
        require(parsed.scheme == "http" || parsed.scheme == "https") {
            "Addon URL must use HTTP or HTTPS."
        }
        require(parsed.host.isNotBlank()) { "Addon URL must include a host." }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "Addon URL credentials are not permitted."
        }

        val path = parsed.encodedPath.trimEnd('/')
        val normalizedPath = if (path.endsWith(MANIFEST_SUFFIX) || path == "manifest.json") {
            if (path.isEmpty()) "/" else path
        } else if (path.isEmpty()) {
            MANIFEST_SUFFIX
        } else {
            "$path$MANIFEST_SUFFIX"
        }

        return parsed.newBuilder()
            .encodedPath(normalizedPath)
            .fragment(null)
            .build()
            .toString()
    }
}
