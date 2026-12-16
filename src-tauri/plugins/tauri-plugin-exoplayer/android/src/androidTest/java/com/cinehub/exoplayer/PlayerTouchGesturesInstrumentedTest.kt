package com.cinehub.exoplayer

import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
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
        val container: FrameLayout,
        val player: ExoPlayer,
        val playerView: PlayerView,
        val feedback: TextView,
        val gestures: PlayerTouchGestures,
        val screenOrigin: Pair<Int, Int>,
        val seeks: MutableList<Long>,
        val forwardedTouchActions: MutableList<Int>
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
        lateinit var container: FrameLayout
        lateinit var player: ExoPlayer
        lateinit var playerView: PlayerView
        lateinit var feedback: TextView
        lateinit var gestures: PlayerTouchGestures
        var screenOrigin = 0 to 0
        val seeks = mutableListOf<Long>()
        val forwardedTouchActions = mutableListOf<Int>()
        composeRule.runOnIdle {
            val activity = composeRule.activity
            player = ExoPlayer.Builder(activity).build()
            playerView = object : PlayerView(activity) {
                override fun onTouchEvent(event: MotionEvent): Boolean {
                    forwardedTouchActions.add(event.actionMasked)
                    return super.onTouchEvent(event)
                }
            }.apply {
                this.player = player
                useController = true
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            feedback = TextView(activity)
            container = FrameLayout(activity).apply {
                addView(playerView)
                addView(
                    feedback,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.CENTER
                    )
                )
            }
            activity.addContentView(
                container,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            playerView.requestFocus()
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
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(
                "PlayerView must be attached to the Activity window",
                playerView.isAttachedToWindow
            )
            assertTrue(
                "PlayerView must have real measured bounds",
                playerView.width > 0 && playerView.height > 0
            )
            assertTrue(
                "Fixture must bind the same ExoPlayer instance",
                playerView.player === player
            )
            val location = IntArray(2)
            playerView.getLocationOnScreen(location)
            screenOrigin = location[0] to location[1]
        }
        return Fixture(
            container,
            player,
            playerView,
            feedback,
            gestures,
            screenOrigin,
            seeks,
            forwardedTouchActions
        )
    }

    private fun dispatchSingle(
        fixture: Fixture,
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        eventTime: Long
    ) {
        val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0).apply {
            source = InputDevice.SOURCE_TOUCHSCREEN
            offsetLocation(
                fixture.screenOrigin.first.toFloat(),
                fixture.screenOrigin.second.toFloat()
            )
        }
        try {
            InstrumentationRegistry.getInstrumentation().sendPointerSync(event)
        } finally {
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
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        ).apply {
            offsetLocation(
                fixture.screenOrigin.first.toFloat(),
                fixture.screenOrigin.second.toFloat()
            )
        }
        try {
            InstrumentationRegistry.getInstrumentation().sendPointerSync(event)
        } finally {
            event.recycle()
        }
    }

    private fun release(fixture: Fixture) {
        composeRule.runOnIdle {
            fixture.gestures.release()
            fixture.playerView.setOnTouchListener(null)
            (fixture.container.parent as? ViewGroup)?.removeView(fixture.container)
            fixture.player.release()
        }
    }

    @Test
    fun doubleTapAndHorizontalDragSeekThroughPlayerViewTouchListener() {
        assumeMobileDevice()
        val fixture = createFixture()
        try {
            val leftX = fixture.playerView.width * 0.15f
            val rightX = fixture.playerView.width * 0.85f
            val centerX = fixture.playerView.width * 0.5f
            val centerY = fixture.playerView.height * 0.5f
            var downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, leftX, centerY, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                leftX,
                centerY,
                downTime,
                SystemClock.uptimeMillis()
            )
            Thread.sleep(70L)
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, leftX, centerY, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                leftX,
                centerY,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(listOf(20_000L), fixture.seeks)
                assertEquals(2, fixture.forwardedTouchActions.count { it == MotionEvent.ACTION_DOWN })
                assertEquals(2, fixture.forwardedTouchActions.count { it == MotionEvent.ACTION_UP })
            }

            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 80).toLong())
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, rightX, centerY, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                rightX,
                centerY,
                downTime,
                SystemClock.uptimeMillis()
            )
            Thread.sleep(70L)
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, rightX, centerY, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                rightX,
                centerY,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(listOf(20_000L, 40_000L), fixture.seeks)
            }

            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 80).toLong())
            downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, centerX, centerY, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_MOVE,
                fixture.playerView.width * 0.75f,
                centerY,
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                fixture.playerView.width * 0.75f,
                centerY,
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
            val startX = fixture.playerView.width * 0.25f
            val startY = fixture.playerView.height * 0.5f
            val secondStartX = fixture.playerView.width * 0.55f
            val secondEndX = fixture.playerView.width * 0.75f
            var downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, startX, startY, downTime, downTime)
            dispatchPointers(
                fixture,
                MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(startX to startY, secondStartX to startY),
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchPointers(
                fixture,
                MotionEvent.ACTION_MOVE,
                listOf(startX to startY, secondEndX to startY),
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchPointers(
                fixture,
                MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                listOf(startX to startY, secondEndX to startY),
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                startX,
                startY,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertEquals(
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    fixture.playerView.resizeMode
                )
            }

            downTime = SystemClock.uptimeMillis()
            val holdX = fixture.playerView.width * 0.4f
            val holdY = fixture.playerView.height * 0.5f
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, holdX, holdY, downTime, downTime)
            Thread.sleep((ViewConfiguration.getLongPressTimeout() + 150).toLong())
            composeRule.runOnIdle {
                assertEquals(2f, fixture.player.playbackParameters.speed, 0.001f)
                assertEquals(android.view.View.VISIBLE, fixture.feedback.visibility)
            }
            val speedMoveX = holdX + 72f * composeRule.activity.resources.displayMetrics.density
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_MOVE,
                speedMoveX,
                holdY,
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
                holdY,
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
            val swipeX = fixture.playerView.width * 0.15f
            val swipeY = fixture.playerView.height * 0.5f
            val downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, swipeX, swipeY, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_MOVE,
                swipeX,
                swipeY - fixture.playerView.height * 0.18f,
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
                swipeX,
                swipeY,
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
