package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeSessionPendingSnapshotsTest {
    @Test
    fun newestSnapshotWinsAcrossDifferentScreens() {
        val pending = ComposeSessionPendingSnapshots()

        assertTrue(pending.put(1, "home", """{"revision":1}"""))
        assertTrue(pending.put(2, "details", """{"revision":2}"""))
        assertTrue(pending.put(3, "home", """{"revision":3}"""))

        assertEquals(mapOf("home" to """{"revision":3}"""), pending.latest())
    }

    @Test
    fun lateOlderSnapshotCannotReplaceNewerScreen() {
        val pending = ComposeSessionPendingSnapshots()

        assertTrue(pending.put(5, "details", """{"episode":5}"""))
        assertFalse(pending.put(4, "home", """{"revision":4}"""))

        assertEquals(mapOf("details" to """{"episode":5}"""), pending.latest())
    }

    @Test
    fun currentSnapshotExposesRevisionAndPayloadForWebViewRecovery() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put(7, "details", """{"episode":7}""")

        assertEquals(
            ComposeSessionPendingSnapshots.Snapshot(7, "details", """{"episode":7}"""),
            pending.current()
        )
    }

    @Test
    fun latestSnapshotSurvivesActivityReattachmentUntilExplicitlyDrained() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put(1, "details", """{"episode":1}""")
        assertEquals(mapOf("details" to """{"episode":1}"""), pending.latest())
        assertEquals(mapOf("details" to """{"episode":1}"""), pending.latest())
        assertEquals(mapOf("details" to """{"episode":1}"""), pending.drain())
        assertTrue(pending.latest().isEmpty())
    }

    @Test
    fun newestSnapshotReplacesPreviousScreenState() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put(1, "home", """{"rows":[]}""")
        pending.put(2, "details", """{"episode":2}""")

        assertEquals(mapOf("details" to """{"episode":2}"""), pending.drain())
        assertTrue(pending.drain().isEmpty())
    }
}
