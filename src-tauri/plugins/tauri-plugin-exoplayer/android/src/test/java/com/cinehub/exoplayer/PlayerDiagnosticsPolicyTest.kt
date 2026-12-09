package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerDiagnosticsPolicyTest {
    @Test
    fun accumulatesDroppedFramesAcrossAnalyticsWindows() {
        val policy = PlayerDiagnosticsPolicy()

        assertEquals(12L, policy.onDroppedVideoFrames(12))
        assertEquals(19L, policy.onDroppedVideoFrames(7))
        assertEquals(19L, policy.droppedVideoFrames())
    }

    @Test
    fun ignoresNegativeAndZeroDroppedFrameCounts() {
        val policy = PlayerDiagnosticsPolicy()

        assertEquals(0L, policy.onDroppedVideoFrames(-4))
        assertEquals(0L, policy.onDroppedVideoFrames(0))
    }

    @Test
    fun saturatesCounterInsteadOfOverflowing() {
        val policy = PlayerDiagnosticsPolicy()

        assertEquals(
            Long.MAX_VALUE - 2L,
            policy.onDroppedVideoFrames(Long.MAX_VALUE - 2L)
        )
        assertEquals(Long.MAX_VALUE, policy.onDroppedVideoFrames(10L))
        assertEquals(Long.MAX_VALUE, policy.droppedVideoFrames())
    }

    @Test
    fun throttlesPublicationsToAtMostOnePerSecond() {
        val policy = PlayerDiagnosticsPolicy()

        assertTrue(policy.shouldPublish(10_000L))
        assertFalse(policy.shouldPublish(10_999L))
        assertTrue(policy.shouldPublish(11_000L))
        assertFalse(policy.shouldPublish(11_500L))
        assertTrue(policy.shouldPublish(12_000L))
    }

    @Test
    fun doesNotPublishWhenMonotonicClockMovesBackwards() {
        val policy = PlayerDiagnosticsPolicy()

        assertTrue(policy.shouldPublish(5_000L))
        assertFalse(policy.shouldPublish(4_000L))
        assertFalse(policy.shouldPublish(5_500L))
        assertTrue(policy.shouldPublish(6_000L))
    }

    @Test
    fun resetsCounterAndThrottleForNewMediaItem() {
        val policy = PlayerDiagnosticsPolicy()
        policy.onDroppedVideoFrames(23)
        assertTrue(policy.shouldPublish(10_000L))

        policy.resetForMediaItem()

        assertEquals(0L, policy.droppedVideoFrames())
        assertTrue(policy.shouldPublish(10_001L))
    }
}
