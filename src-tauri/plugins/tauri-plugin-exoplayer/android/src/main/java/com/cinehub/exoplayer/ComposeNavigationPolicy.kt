package com.cinehub.exoplayer

/** Allowlisted routes that the native Compose shell may hand back to the Tauri router. */
internal object ComposeNavigationPolicy {
    private val supportedRoutes = setOf("search", "library", "addons", "settings")

    fun normalize(route: String?): String? =
        route?.trim()?.lowercase()?.takeIf { it in supportedRoutes }
}
