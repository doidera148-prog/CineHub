package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeStreamsDataTest {
    @Test
    fun parsesTorrentBusyStateAndStatusMessage() {
        val snapshot = """
            {
                "heading": "Fontes",
                "title": "Episódio",
                "isBusy": true,
                "message": "Preparando torrent…",
                "options": [
                    {"name": "Fonte 1", "playable": true}
                ]
            }
        """.trimIndent()
        val streams = parseComposeStreams(snapshot)

        assertTrue(streams.isBusy)
        assertEquals("Preparando torrent…", streams.message)
        assertEquals(1, streams.options.size)
        assertTrue(streams.options.first().playable)
    }

    @Test
    fun defaultsBusyStateToFalseForExistingSnapshots() {
        val snapshot = """
            {
                "heading": "Fontes",
                "title": "Episódio",
                "options": [
                    {"name": "Fonte 1", "playable": true}
                ]
            }
        """.trimIndent()
        val streams = parseComposeStreams(snapshot)

        assertFalse(streams.isBusy)
    }
}
