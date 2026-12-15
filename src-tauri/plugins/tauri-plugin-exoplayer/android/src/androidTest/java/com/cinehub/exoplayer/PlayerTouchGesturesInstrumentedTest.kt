package com.cinehub.exoplayer

import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

@OptIn(UnstableApi::class)
class PlayerTouchGesturesInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubTvDpadTestHostActivity>()

    private data class Fixture(
        val player: ExoPlayer,
        val playerView: PlayerView,
        val feedback: TextView,
        val gestures: PlayerTouchGestures,
        val seeks: MutableList<Long>
    )

    private fun assumeMobileDevice() {
        val packageManager =
            InstrumentationRegistry.getInstrumentation().targetContext.packageManager
        assumeFalse(
            "Player touch gesture tests require a non-Leanback device",
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        )
    }

    private fun createFixture(): Fixture {
        lateinit var player: ExoPlayer
        lateinit var playerView: PlayerView
        lateinit var feedback: TextView
        lateinit var gestures: PlayerTouchGestures
        val seeks = mutableListOf<Long>()
        composeRule.runOnIdle {
            val activity = composeRule.activity
            player = ExoPlayer.Builder(activity).build()
            playerView = PlayerView(activity).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                measure(
                    android.view.View.MeasureSpec.makeMeasureSpec(
                        600,
                        android.view.View.MeasureSpec.EXACTLY
                    ),
                    android.view.View.MeasureSpec.makeMeasureSpec(
                        800,
                        android.view.View.MeasureSpec.EXACTLY
                    )
                )
                layout(0, 0, 600, 800)
            }
            feedback = TextView(activity)
            gestures = PlayerTouchGestures(
                window = activity.window,
                playerView = playerView,
                player = player,
                feedback = feedback,
                mediaDurationMs = { 120_000L },
                mediaPositionMs = { 30_000L },
                seekTo = { position -> seeks.add(position) }
            )
            playerView.setOnTouchListener(gestures)
        }
        return Fixture(player, playerView, feedback, gestures, seeks)
    }

    private fun dispatchSingle(
        fixture: Fixture,
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        eventTime: Long
    ) {
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        composeRule.runOnIdle {
            fixture.playerView.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun dispatchPointers(
        fixture: Fixture,
        action: Int,
        points: List<Pair<Float, Float>>,
        downTime: Long,
        eventTime: Long
    ) {
        val properties = Array(points.size) { index ->
            MotionEvent.PointerProperties().apply {
                id = index
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coordinates = Array(points.size) { index ->
            MotionEvent.PointerCoords().apply {
                x = points[index].first
                y = points[index].second
                pressure = 1f
                size = 1f
            }
        }
        val event = MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            points.size,
            properties,
            coordinates,
            0,
            0,
            1f,
            1f,
            0,
            0,
            0,
            0
        )
        composeRule.runOnIdle {
            fixture.playerView.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun release(fixture: Fixture) {
        composeRule.runOnIdle {
            fixture.gestures.release()
            fixture.playerView.setOnTouchListener(null)
            fixture.player.release()
        }
    }

    @Test
    fun doubleTapAndHorizontalDragSeekThroughPlayerViewTouchListener() {
        assumeMobileDevice()
        val fixture = createFixture()
        try {
            var downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 100f, 400f, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                100f,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            Thread.sleep(70L)
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 100f, 400f, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                100f,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(listOf(20_000L), fixture.seeks)
            }

            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 80).toLong())
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 500f, 400f, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                500f,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            Thread.sleep(70L)
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 500f, 400f, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                500f,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(listOf(20_000L, 40_000L), fixture.seeks)
            }

            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 80).toLong())
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 300f, 400f, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_MOVE,
                450f,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                450f,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(listOf(20_000L, 40_000L, 60_000L), fixture.seeks)
            }
        } finally {
            release(fixture)
        }
    }

    @Test
    fun pinchZoomAndTemporarySpeedAreAppliedAndRestored() {
        assumeMobileDevice()
        val fixture = createFixture()
        try {
            var downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 200f, 400f, downTime, downTime)
            dispatchPointers(
                fixture,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(200f to 400f, 400f to 400f),
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchPointers(
                fixture,
                MotionEvent.ACTION_MOVE,
                listOf(200f to 400f, 520f to 400f),
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchPointers(
                fixture,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(200f to 400f, 520f to 400f),
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                200f,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, fixture.playerView.resizeMode)
            }

            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 250f, 400f, downTime, downTime)
            Thread.sleep((ViewConfiguration.getLongPressTimeout() + 150).toLong())
            composeRule.runOnIdle {
                assertEquals(2f, fixture.player.playbackParameters.speed, 0.001f)
                assertEquals(android.view.View.VISIBLE, fixture.feedback.visibility)
            }
            val speedMoveX = 250f + 72f * composeRule.activity.resources.displayMetrics.density
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_MOVE,
                speedMoveX,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(2.5f, fixture.player.playbackParameters.speed, 0.001f)
            }
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                speedMoveX,
                400f,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(1f, fixture.player.playbackParameters.speed, 0.001f)
                assertEquals(android.view.View.GONE, fixture.feedback.visibility)
            }
        } finally {
            release(fixture)
        }
    }

    @Test
    fun longPressCleanupRestoresPlaybackSpeedWhenTouchSequenceIsInterrupted() {
        assumeMobileDevice()
        val fixture = createFixture()
        try {
            val downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 250f, 400f, downTime, downTime)
            Thread.sleep((ViewConfiguration.getLongPressTimeout() + 150).toLong())
            composeRule.runOnIdle {
                assertEquals(2f, fixture.player.playbackParameters.speed, 0.001f)
                fixture.gestures.release()
                assertEquals(1f, fixture.player.playbackParameters.speed)
                assertEquals(android.view.View.GONE, fixture.feedback.visibility)
            }
        } finally {
            release(fixture)
        }
    }

    @Test
    fun verticalSwipeChangesWindowBrightnessAndKeepsPlayerSeekPositionUntouched() {
        assumeMobileDevice()
        val fixture = createFixture()
        var originalBrightness = -1f
        try {
            composeRule.runOnIdle {
                val attributes = composeRule.activity.window.attributes
                originalBrightness = attributes.screenBrightness
                composeRule.activity.window.attributes = attributes.apply {
                    screenBrightness = 0.5f
                }
            }
            val downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, 100f, 400f, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_MOVE,
                100f,
                250f,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertTrue(composeRule.activity.window.attributes.screenBrightness > 0.5f)
                assertTrue(fixture.seeks.isEmpty())
            }
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                100f,
                250f,
                downTime,
                SystemClock.uptimeMillis()
            )
        } finally {
            composeRule.runOnIdle {
                composeRule.activity.window.attributes =
                    composeRule.activity.window.attributes.apply {
                        screenBrightness = originalBrightness
                    }
            }
            release(fixture)
        }
    }
}
