package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoDecoderTypeTest {
    @Test
    fun recognizesKnownSoftwareDecoderNamesOnOlderAndroidVersions() {
        assertEquals("Software (estimado)", VideoDecoderType.describe("OMX.google.h264.decoder", 28))
        assertEquals("Software (estimado)", VideoDecoderType.describe("c2.android.avc.decoder", 28))
        assertEquals("Software (estimado)", VideoDecoderType.describe("ffmpeg.video", 28))
    }

    @Test
    fun treatsVendorDecoderAsProbableHardwareOnlyOnOlderAndroidVersions() {
        assertEquals("Provável hardware (estimado)", VideoDecoderType.describe("OMX.qcom.video.decoder.avc", 28))
    }
}