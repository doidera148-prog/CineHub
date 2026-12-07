package com.cinehub.exoplayer

/**
 * Retains the latest session snapshot, not one snapshot per screen.
 *
 * A session has one visible screen at a time. Keeping multiple screens can replay
 * an older screen after a newer one (for example Home v3 followed by Details v2).
 * The single entry is also the recovery point when an Activity is detached while
 * a main-thread update is queued.
 */
internal class ComposeSessionPendingSnapshots {
    private var latestSnapshot: Pair<String, String>? = null

    @Synchronized
    fun put(screen: String, payload: String) {
        latestSnapshot = screen to payload
    }

    @Synchronized
    fun latest(): Map<String, String> =
        latestSnapshot?.let { mapOf(it.first to it.second) } ?: emptyMap()

    @Synchronized
    fun drain(): Map<String, String> {
        val pending = latest()
        latestSnapshot = null
        return pending
    }
}
