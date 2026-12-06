package com.cinehub.exoplayer

import androidx.media3.common.Player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackTelemetryPolicyTest {
    @Test
    fun reportsStartupOnlyAfterFirstRenderedFrameAndOnlyWhenSlow() {
        val policy = PlaybackTelemetryPolicy(1_000L)

        assertEquals(10_000L, policy.onRenderedFirstFrame(11_000L))
        assertNull(policy.onRenderedFirstFrame(12_000L))
    }

    @Test
    fun doesNotReportNormalStartup() {
        val policy = PlaybackTelemetryPolicy(1_000L)

        assertNull(policy.onRenderedFirstFrame(9_000L))
    }

    @Test
    fun ignoresInitialBufferingBeforeFirstFrame() {
        val policy = PlaybackTelemetryPolicy(0L)

        assertNull(policy.onPlaybackStateChanged(Player.STATE_BUFFERING, true, 2_000L))
        assertNull(policy.onPlaybackStateChanged(Player.STATE_READY, true, 3_000L))
    }

    @Test
    fun reportsLongRebufferingOnceWhenPlaybackReturnsToReady() {
        val policy = PlaybackTelemetryPolicy(0L)
        policy.onRenderedFirstFrame(500L)

        assertNull(policy.onPlaybackStateChanged(Player.STATE_BUFFERING, true, 1_000L))
        assertNull(policy.onPlaybackStateChanged(Player.STATE_BUFFERING, true, 1_500L))
        assertEquals(
            2_000L,
            policy.onPlaybackStateChanged(Player.STATE_READY, true, 3_000L)
        )
        assertNull(policy.onPlaybackStateChanged(Player.STATE_READY, true, 4_000L))
    }

    @Test
    fun ignoresShortRebufferingAndPausedBuffering() {
        val policy = PlaybackTelemetryPolicy(0L)
        policy.onRenderedFirstFrame(100L)

        assertNull(policy.onPlaybackStateChanged(Player.STATE_BUFFERING, true, 1_000L))
        assertNull(policy.onPlaybackStateChanged(Player.STATE_READY, true, 2_000L))

        assertNull(policy.onPlaybackStateChanged(Player.STATE_BUFFERING, false, 3_000L))
        assertNull(policy.onPlaybackStateChanged(Player.STATE_READY, false, 8_000L))
    }

    @Test
    fun restartsRebufferTimingWhenPlaybackResumesWhileStillBuffering() {
        val policy = PlaybackTelemetryPolicy(0L)
        policy.onRenderedFirstFrame(100L)

        assertNull(policy.onPlaybackStateChanged(Player.STATE_BUFFERING, true, 1_000L))
        policy.onPlayWhenReadyChanged(false, Player.STATE_BUFFERING, 1_500L)
        policy.onPlayWhenReadyChanged(true, Player.STATE_BUFFERING, 5_000L)

        assertEquals(
            2_000L,
            policy.onPlaybackStateChanged(Player.STATE_READY, true, 7_000L)
        )
    }

    @Test
    fun resetsStartupAndRebufferStateForNewMediaItem() {
        val policy = PlaybackTelemetryPolicy(0L)
        policy.onRenderedFirstFrame(500L)
        policy.onPlaybackStateChanged(Player.STATE_BUFFERING, true, 1_000L)

        policy.resetForMediaItem(5_000L)

        assertNull(policy.onPlaybackStateChanged(Player.STATE_BUFFERING, true, 6_000L))
        assertNull(policy.onRenderedFirstFrame(10_000L))
    }

    @Test
    fun usesMonotonicDurationsAndClampsNegativeClockDeltas() {
        val policy = PlaybackTelemetryPolicy(10_000L)

        assertNull(policy.onRenderedFirstFrame(9_000L))
    }
}
