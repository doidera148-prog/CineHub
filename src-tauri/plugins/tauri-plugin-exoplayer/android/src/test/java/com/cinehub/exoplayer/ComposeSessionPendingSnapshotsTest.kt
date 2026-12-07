package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeSessionPendingSnapshotsTest {
    @Test
    fun newestSnapshotWinsAcrossDifferentScreens() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put("home", """{"revision":1}""")
        pending.put("details", """{"revision":2}""")
        pending.put("home", """{"revision":3}""")

        assertEquals(mapOf("home" to """{"revision":3}"""), pending.latest())
    }

    @Test
    fun latestSnapshotSurvivesActivityReattachmentUntilExplicitlyDrained() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put("details", """{"episode":1}""")
        assertEquals(mapOf("details" to """{"episode":1}"""), pending.latest())
        assertEquals(mapOf("details" to """{"episode":1}"""), pending.latest())
        assertEquals(mapOf("details" to """{"episode":1}"""), pending.drain())
        assertTrue(pending.latest().isEmpty())
    }

    @Test
    fun newestSnapshotReplacesPreviousScreenState() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put("home", """{"rows":[]}""")
        pending.put("details", """{"episode":2}""")

        assertEquals(mapOf("details" to """{"episode":2}"""), pending.drain())
        assertTrue(pending.drain().isEmpty())
    }
}
