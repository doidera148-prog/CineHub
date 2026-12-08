package com.cinehub.exoplayer

/**
 * Runs a player cleanup only when its host Activity is destroyed.
 *
 * This deliberately does not react to onStop: background playback policy remains unchanged.
 */
internal class PlayerActivityDestroyGuard<T : Any>(
    private val hostActivity: T,
    private val cleanup: () -> Unit
) {
    private var cleaned = false

    @Synchronized
    fun onActivityDestroyed(activity: T) {
        if (cleaned || activity !== hostActivity) return
        cleaned = true
        cleanup()
    }
}
