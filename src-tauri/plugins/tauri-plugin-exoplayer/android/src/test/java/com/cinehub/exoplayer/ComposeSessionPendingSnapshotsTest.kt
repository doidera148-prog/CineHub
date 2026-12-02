package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeSessionPendingSnapshotsTest {
    @Test
    fun latestSnapshotPerScreenWinsUntilActivityAttaches() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put("home", """{"revision":1}""")
        pending.put("settings", """{"revision":2}""")
        pending.put("home", """{"revision":3}""")

        assertEquals(
            mapOf(
                "home" to """{"revision":3}""",
                "settings" to """{"revision":2}""",
            ),
            pending.drain(),
        )
        assertTrue(pending.drain().isEmpty())
    }

    @Test
    fun queuedSnapshotsAreIndependentAcrossScreens() {
        val pending = ComposeSessionPendingSnapshots()

        pending.put("home", """{"rows":[]}""")
        val firstDrain = pending.drain()
        pending.put("home", """{"rows":[1]}""")

        assertEquals("""{"rows":[]}""", firstDrain["home"])
        assertEquals("""{"rows":[1]}""", pending.drain()["home"])
    }
}
