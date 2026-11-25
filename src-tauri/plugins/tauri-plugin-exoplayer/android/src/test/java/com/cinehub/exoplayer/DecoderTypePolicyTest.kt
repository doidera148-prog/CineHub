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
