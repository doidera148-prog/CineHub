package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun invalidSnapshotDoesNotReplaceLastValidRecoveryState() {
        val pending = ComposeSessionPendingSnapshots()
        val validPayload = """{"revision":1}"""
        assertTrue(pending.put(1, "home", validPayload))

        val rejected = pending.putIfValid(2, "details", """{"invalid":""") {
            null
        }

        assertNull(rejected)
        assertEquals(
            ComposeSessionPendingSnapshots.Snapshot(1, "home", validPayload),
            pending.current()
        )
    }

    @Test
    fun invalidSnapshotDoesNotConsumeRevisionForValidRetry() {
        val pending = ComposeSessionPendingSnapshots()
        val firstPayload = """{"revision":1}"""
        val retryPayload = """{"revision":2,"screen":"details"}"""
        assertTrue(pending.put(1, "home", firstPayload))

        val rejected = pending.putIfValid(2, "details", """{"invalid":""") {
            null
        }

        assertNull(rejected)
        assertEquals(
            ComposeSessionPendingSnapshots.Snapshot(1, "home", firstPayload),
            pending.current()
        )

        val accepted = pending.putIfValid(2, "details", retryPayload) {
            "validated"
        }

        assertEquals("validated", accepted)
        assertEquals(
            ComposeSessionPendingSnapshots.Snapshot(2, "details", retryPayload),
            pending.current()
        )
        assertFalse(pending.put(2, "home", """{"revision":2,"stale":true}"""))
        assertEquals(
            ComposeSessionPendingSnapshots.Snapshot(2, "details", retryPayload),
            pending.current()
        )
    }

    @Test
    fun staleSnapshotIsRejectedWithoutRunningValidator() {
        val pending = ComposeSessionPendingSnapshots()
        pending.put(3, "details", """{"revision":3}""")
        var validatorCalled = false

        val result = pending.putIfValid(2, "home", """{"revision":2}""") {
            validatorCalled = true
            "valid"
        }

        assertNull(result)
        assertFalse(validatorCalled)
        assertEquals(3L, pending.current()?.revision)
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
