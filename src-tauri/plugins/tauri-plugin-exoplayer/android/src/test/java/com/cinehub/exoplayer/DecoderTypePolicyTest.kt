package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class DecoderTypePolicyTest {
    @Test
    fun olderAndroidVersionsAreUnknownRatherThanGuessingFromCodecNames() {
        assertEquals(
            DecoderTypePolicy.UNKNOWN,
            DecoderTypePolicy.classify(24, true, false),
        )
        assertEquals(
            DecoderTypePolicy.UNKNOWN,
            DecoderTypePolicy.classify(28, false, true),
        )
    }

    @Test
    fun api29AndNewerUseThePlatformHardwareAccelerationFlags() {
        assertEquals(
            DecoderTypePolicy.HARDWARE,
            DecoderTypePolicy.classify(29, true, false),
        )
        assertEquals(
            DecoderTypePolicy.SOFTWARE,
            DecoderTypePolicy.classify(35, false, true),
        )
    }

    @Test
    fun ambiguousOrMissingCodecMetadataRemainsUnknown() {
        assertEquals(
            DecoderTypePolicy.UNKNOWN,
            DecoderTypePolicy.classify(35, null, null),
        )
        assertEquals(
            DecoderTypePolicy.UNKNOWN,
            DecoderTypePolicy.classify(35, true, true),
        )
        assertEquals(
            DecoderTypePolicy.UNKNOWN,
            DecoderTypePolicy.classify(35, false, false),
        )
    }
}


class PlayerBufferPolicyTest {
    @Test
    fun lowRamDevicesUseSmallerBoundedBuffers() {
        val policy = PlayerBufferPolicy.forDevice(isLowRamDevice = true)

        assertEquals(10_000, policy.minBufferMs)
        assertEquals(20_000, policy.maxBufferMs)
        assertEquals(1_000, policy.bufferForPlaybackMs)
        assertEquals(2_500, policy.bufferForPlaybackAfterRebufferMs)
        assertEquals(32 * 1024 * 1024, policy.targetBufferBytes)
    }

    @Test
    fun regularDevicesKeepMoreBufferHeadroomWithoutMedia3DefaultUnboundedTarget() {
        val policy = PlayerBufferPolicy.forDevice(isLowRamDevice = false)

        assertEquals(15_000, policy.minBufferMs)
        assertEquals(30_000, policy.maxBufferMs)
        assertEquals(1_000, policy.bufferForPlaybackMs)
        assertEquals(2_500, policy.bufferForPlaybackAfterRebufferMs)
        assertEquals(64 * 1024 * 1024, policy.targetBufferBytes)
        assertEquals(false, policy.targetBufferBytes <= 0)
    }
}
