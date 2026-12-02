package com.cinehub.exoplayer

/**
 * Keeps only the newest pending snapshot per screen while the Compose Activity attaches.
 * The number of entries is bounded by the screen allowlist enforced by the plugin command.
 */
internal class ComposeSessionPendingSnapshots {
    private val snapshots = linkedMapOf<String, String>()

    @Synchronized
    fun put(screen: String, payload: String) {
        snapshots[screen] = payload
    }

    @Synchronized
    fun drain(): Map<String, String> {
        val pending = snapshots.toMap()
        snapshots.clear()
        return pending
    }
}
