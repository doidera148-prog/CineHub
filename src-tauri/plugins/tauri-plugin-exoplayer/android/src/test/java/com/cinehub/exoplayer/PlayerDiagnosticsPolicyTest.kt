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
    fun snapshotContainsOnlyValidatedScalarVideoMetadata() {
        val policy = PlayerDiagnosticsPolicy()

        policy.updateVideoFormat(
            mimeType = "video/avc",
            codec = "avc1.640028",
            width = 1920,
            height = 1080,
            bitrateBps = 8_000_000,
            hdr = "PQ"
        )

        val snapshot = policy.currentSnapshot()
        assertEquals(1, snapshot.version)
        assertEquals("media3", snapshot.source)
        assertEquals(1920, snapshot.videoWidth)
        assertEquals(1080, snapshot.videoHeight)
        assertEquals("video/avc", snapshot.videoMimeType)
        assertEquals("avc1.640028", snapshot.videoCodec)
        assertEquals(8_000_000L, snapshot.videoBitrateBps)
        assertEquals("format", snapshot.videoBitrateKind)
        assertEquals("PQ", snapshot.hdrType)
    }

    @Test
    fun snapshotRejectsInvalidDimensionsBitrateAndUntrustedMetadata() {
        val policy = PlayerDiagnosticsPolicy()

        policy.updateVideoFormat(
            mimeType = "https://private.example/secret",
            codec = "avc1.640028\nsecret",
            width = -1,
            height = 0,
            bitrateBps = -1,
            hdr = "DV"
        )

        val snapshot = policy.currentSnapshot()
        assertEquals(null, snapshot.videoMimeType)
        assertEquals(null, snapshot.videoCodec)
        assertEquals(null, snapshot.videoWidth)
        assertEquals(null, snapshot.videoHeight)
        assertEquals(null, snapshot.videoBitrateBps)
        assertEquals(null, snapshot.hdrType)
    }

    @Test
    fun snapshotIncludesAudioAndBufferedDurationWhenAvailable() {
        val policy = PlayerDiagnosticsPolicy()

        policy.updateAudioFormat(
            mimeType = "audio/eac3",
            codec = "ec-3",
            channels = 6,
            sampleRateHz = 48_000
        )
        policy.updateBufferedDuration(2_500L)
        policy.updateVideoDecoderType(DecoderTypePolicy.HARDWARE)

        val snapshot = policy.currentSnapshot()
        assertEquals("audio/eac3", snapshot.audioMimeType)
        assertEquals("ec-3", snapshot.audioCodec)
        assertEquals(6, snapshot.audioChannels)
        assertEquals(48_000, snapshot.audioSampleRateHz)
        assertEquals(2_500L, snapshot.bufferedDurationMs)
        assertEquals(DecoderTypePolicy.HARDWARE, snapshot.videoDecoderType)
    }

    @Test
    fun snapshotResetClearsMediaSpecificMetadata() {
        val policy = PlayerDiagnosticsPolicy()
        policy.updateVideoFormat("video/avc", "avc1.640028", 1920, 1080, 8_000_000, "HDR10")
        policy.updateAudioFormat("audio/eac3", "ec-3", 6, 48_000)
        policy.updateBufferedDuration(2_500L)
        policy.updateVideoDecoderType(DecoderTypePolicy.HARDWARE)
        policy.onDroppedVideoFrames(9)

        policy.resetForMediaItem()

        assertEquals(PlayerDiagnosticsSnapshot(), policy.currentSnapshot())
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
