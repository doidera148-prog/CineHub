package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPictureInPicturePolicyTest {
    @Test
    fun pictureInPictureRequiresAndroidOreoAndActivePlayback() {
        assertFalse(PlayerPictureInPicturePolicy.isSupported(25))
        assertFalse(PlayerPictureInPicturePolicy.shouldEnter(25, true))
        assertFalse(PlayerPictureInPicturePolicy.shouldEnter(26, false))
        assertTrue(PlayerPictureInPicturePolicy.shouldEnter(26, true))
    }

    @Test
    fun aspectRatioUsesVideoDimensionsAndFallsBackWhenUnknown() {
        assertEquals(16 to 9, PlayerPictureInPicturePolicy.aspectRatio(0, 0))
        assertEquals(1920 to 1080, PlayerPictureInPicturePolicy.aspectRatio(1920, 1080))
    }

    @Test
    fun aspectRatioClampsExtremeLandscapeAndPortraitVideos() {
        assertEquals(239 to 100, PlayerPictureInPicturePolicy.aspectRatio(4000, 1000))
        assertEquals(100 to 239, PlayerPictureInPicturePolicy.aspectRatio(1000, 4000))
    }
}
