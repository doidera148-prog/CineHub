package com.cinehub.exoplayer

/**
 * Retains the latest session snapshot, not one snapshot per screen.
 *
 * A session has one visible screen at a time. Keeping multiple screens can replay
 * an older screen after a newer one. Revisions also reject late asynchronous updates.
 */
internal class ComposeSessionPendingSnapshots {
    data class Snapshot(val revision: Long, val screen: String, val payload: String)

    private var latestRevision = 0L
    private var latestSnapshot: Pair<String, String>? = null

    @Synchronized
    fun put(revision: Long, screen: String, payload: String): Boolean {
        if (revision <= latestRevision) return false
        latestRevision = revision
        latestSnapshot = screen to payload
        return true
    }

    @Synchronized
    fun latest(): Map<String, String> =
        latestSnapshot?.let { mapOf(it.first to it.second) } ?: emptyMap()

    @Synchronized
    fun current(): Snapshot? =
        latestSnapshot?.let { Snapshot(latestRevision, it.first, it.second) }

    @Synchronized
    fun drain(): Map<String, String> {
        val pending = latest()
        latestSnapshot = null
        return pending
    }
}
