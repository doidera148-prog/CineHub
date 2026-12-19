package com.cinehub.exoplayer

import androidx.media3.ui.AspectRatioFrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerTouchGesturePolicyTest {
    @Test
    fun seekTargetClampsToMediaBounds() {
        assertEquals(
            0L,
            PlayerTouchGesturePolicy.seekTarget(5_000L, 20_000L, -10_000L),
        )
        assertEquals(
            20_000L,
            PlayerTouchGesturePolicy.seekTarget(15_000L, 20_000L, 10_000L),
        )
        assertEquals(
            12_000L,
            PlayerTouchGesturePolicy.seekTarget(10_000L, 20_000L, 2_000L),
        )
    }

    @Test
    fun holdSpeedIsBoundedAndChangesInQuarterSteps() {
        assertEquals(1.25f, PlayerTouchGesturePolicy.speedFromDelta(-10_000f, 36f))
        assertEquals(2.25f, PlayerTouchGesturePolicy.speedFromDelta(36f, 36f))
        assertEquals(4f, PlayerTouchGesturePolicy.speedFromDelta(10_000f, 36f))
        assertEquals(2f, PlayerTouchGesturePolicy.speedFromDelta(0f, 0f))
    }

    @Test
    fun pinchRequiresIntentionalScaleAndSelectsFitOrZoom() {
        assertEquals(
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            PlayerTouchGesturePolicy.zoomTarget(1.2f),
        )
        assertEquals(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            PlayerTouchGesturePolicy.zoomTarget(0.8f),
        )
        assertNull(PlayerTouchGesturePolicy.zoomTarget(1.05f))
    }
}
