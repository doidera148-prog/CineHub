package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerBufferPolicyTest {
    @Test
    fun lowRamDevicesKeepTheSmallerBufferBudget() {
        assertEquals(
            PlayerBufferConfig(
                minBufferMs = 10_000,
                maxBufferMs = 20_000,
                bufferForPlaybackMs = 1_000,
                bufferForPlaybackAfterRebufferMs = 2_500,
                targetBufferBytes = 32 * 1024 * 1024
            ),
            PlayerBufferPolicy.forDevice(isLowRamDevice = true)
        )
    }

    @Test
    fun regularDevicesKeepTheExistingBufferBudget() {
        assertEquals(
            PlayerBufferConfig(
                minBufferMs = 15_000,
                maxBufferMs = 30_000,
                bufferForPlaybackMs = 1_000,
                bufferForPlaybackAfterRebufferMs = 2_500,
                targetBufferBytes = 64 * 1024 * 1024
            ),
            PlayerBufferPolicy.forDevice(isLowRamDevice = false)
        )
    }
}
