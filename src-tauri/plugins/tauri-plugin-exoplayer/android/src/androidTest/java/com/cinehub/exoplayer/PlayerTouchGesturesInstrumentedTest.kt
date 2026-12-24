package com.cinehub.exoplayer

import android.app.Dialog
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test

@OptIn(UnstableApi::class)
class PlayerTouchGesturesInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<CineHubTvDpadTestHostActivity>()

    private data class Fixture(
        val dialog: Dialog,
        val container: FrameLayout,
        val player: ExoPlayer,
        val playerView: PlayerView,
        val feedback: TextView,
        val gestures: PlayerTouchGestures,
        val screenOrigin: Pair<Int, Int>,
        val seeks: MutableList<Long>,
        val eventTrace: MutableList<String>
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
        lateinit var dialog: Dialog
        lateinit var container: FrameLayout
        lateinit var player: ExoPlayer
        lateinit var playerView: PlayerView
        lateinit var feedback: TextView
        lateinit var gestures: PlayerTouchGestures
        var screenOrigin = 0 to 0
        val seeks = mutableListOf<Long>()
        val eventTrace = mutableListOf<String>()

        fun trace(stage: String, event: MotionEvent) {
            eventTrace.add(
                "$stage action=${event.actionMasked} pointers=${event.pointerCount} " +
                    "coords=${(0 until event.pointerCount).joinToString { index ->
                        "${event.getX(index)},${event.getY(index)}"
                    }} source=${event.source}"
            )
        }

        composeRule.runOnIdle {
            val activity = composeRule.activity
            player = ExoPlayer.Builder(activity).build()
            playerView = object : PlayerView(activity) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    trace("PlayerView.dispatch", event)
                    return super.dispatchTouchEvent(event)
                }

                override fun onTouchEvent(event: MotionEvent): Boolean {
                    trace("PlayerView.onTouchEvent", event)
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
            container = object : FrameLayout(activity) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    trace("Dialog.content", event)
                    return super.dispatchTouchEvent(event)
                }
            }.apply {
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
            dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
                setContentView(
                    container,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                setCancelable(false)
                show()
            }
            val dialogWindow = requireNotNull(dialog.window) {
                "Production-equivalent player Dialog must expose a Window"
            }
            gestures = PlayerTouchGestures(
                window = dialogWindow,
                playerView = playerView,
                player = player,
                feedback = feedback,
                mediaDurationMs = { 120_000L },
                mediaPositionMs = { 30_000L },
                seekTo = { position -> seeks.add(position) },
                onGestureTrace = { event -> eventTrace.add(event) }
            )
            playerView.setOnTouchListener { view, event ->
                trace("PlayerView.OnTouchListener", event)
                gestures.onTouch(view, event)
            }
            playerView.requestFocus()
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            assertTrue(
                "Player Dialog must be showing",
                dialog.isShowing
            )
            assertTrue(
                "PlayerView must be attached to the Dialog window",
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
            dialog,
            container,
            player,
            playerView,
            feedback,
            gestures,
            screenOrigin,
            seeks,
            eventTrace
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

    private fun dispatchTap(fixture: Fixture, x: Float, y: Float) {
        val downTime = SystemClock.uptimeMillis()
        dispatchSingle(fixture, MotionEvent.ACTION_DOWN, x, y, downTime, downTime)
        Thread.sleep(50L)
        dispatchSingle(
            fixture,
            MotionEvent.ACTION_UP,
            x,
            y,
            downTime,
            SystemClock.uptimeMillis()
        )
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
            fixture.dialog.dismiss()
            fixture.playerView.player = null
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
            val centerY = fixture.playerView.height * 0.5f
            dispatchTap(fixture, leftX, centerY)
            Thread.sleep(60L)
            dispatchTap(fixture, leftX, centerY)
            composeRule.runOnIdle {
                assertEquals(
                    "Touch route trace: ${fixture.eventTrace}",
                    listOf(20_000L),
                    fixture.seeks
                )
                assertTrue(
                    "GestureDetector did not recognize double tap: ${fixture.eventTrace}",
                    fixture.eventTrace.contains("GestureDetector.onDoubleTap")
                )
                assertEquals(
                    "Dialog content must receive exactly two DOWN events for a double tap: " +
                        fixture.eventTrace,
                    2,
                    fixture.eventTrace.count {
                        it.startsWith("Dialog.content action=${MotionEvent.ACTION_DOWN}")
                    }
                )
                assertEquals(
                    "PlayerView must dispatch exactly two DOWN events for a double tap: " +
                        fixture.eventTrace,
                    2,
                    fixture.eventTrace.count {
                        it.startsWith("PlayerView.dispatch action=${MotionEvent.ACTION_DOWN}")
                    }
                )
                assertEquals(
                    "OnTouchListener must receive exactly two DOWN events for a double tap: " +
                        fixture.eventTrace,
                    2,
                    fixture.eventTrace.count {
                        it.startsWith(
                            "PlayerView.OnTouchListener action=" +
                                "${MotionEvent.ACTION_DOWN}"
                        )
                    }
                )
            }

            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 80).toLong())
            dispatchTap(fixture, rightX, centerY)
            Thread.sleep(60L)
            dispatchTap(fixture, rightX, centerY)
            composeRule.runOnIdle {
                assertEquals(
                    "Touch route trace: ${fixture.eventTrace}",
                    listOf(20_000L, 40_000L),
                    fixture.seeks
                )
            }

            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 80).toLong())
            // Snapshot the measured bounds once: controller/layout updates after the
            // double taps must not change coordinates halfway through this drag.
            val dragWidth = fixture.playerView.width.toFloat()
            val dragHeight = fixture.playerView.height.toFloat()
            val dragStartX = dragWidth * 0.5f
            val dragEndX = dragWidth * 0.75f
            val dragY = dragHeight * 0.5f
            val downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, dragStartX, dragY, downTime, downTime)
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_MOVE,
                dragEndX,
                dragY,
                downTime,
                SystemClock.uptimeMillis()
            )
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                dragEndX,
                dragY,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                // InputDispatcher may interpolate/resample the synthetic MOVE event.
                // Assert the seek against the coordinate that PlayerView actually delivered,
                // not the coordinate requested by the test helper.
                val deliveredMoveX = fixture.eventTrace.lastOrNull {
                    it.startsWith(
                        "PlayerView.OnTouchListener action=${MotionEvent.ACTION_MOVE}"
                    )
                }?.substringAfter("coords=")
                    ?.substringBefore(",")
                    ?.toFloatOrNull()
                assertTrue(
                    "Horizontal drag MOVE was not delivered: ${fixture.eventTrace}",
                    deliveredMoveX != null
                )
                val expectedDragTarget = 30_000L +
                    (((requireNotNull(deliveredMoveX) - dragStartX) / dragWidth) * 120_000f)
                        .toLong()
                assertEquals(
                    "Touch route trace: ${fixture.eventTrace}",
                    listOf(20_000L, 40_000L, expectedDragTarget),
                    fixture.seeks
                )
                assertTrue(
                    "GestureDetector did not recognize horizontal drag: ${fixture.eventTrace}",
                    fixture.eventTrace.contains("GestureDetector.onScroll")
                )
            }
        } finally {
            release(fixture)
        }
    }

    @Test
    fun confirmedSingleTapShowsMedia3ControllerWithoutReentrantTouchDispatch() {
        assumeMobileDevice()
        val fixture = createFixture()
        try {
            val x = fixture.playerView.width * 0.5f
            val y = fixture.playerView.height * 0.5f
            // Use the same minimum inter-event spacing as the other tap tests. Sending DOWN
            // and UP back-to-back can race the emulator input queue and fail to confirm a tap.
            dispatchTap(fixture, x, y)
            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 100).toLong())
            composeRule.runOnIdle {
                assertTrue(
                    "A confirmed single tap must show the Media3 controller; " +
                        "touch trace: ${fixture.eventTrace}",
                    fixture.playerView.isControllerFullyVisible()
                )
                assertTrue(
                    "Single-tap ACTION_UP must reach the gesture listener; " +
                        "touch trace: ${fixture.eventTrace}",
                    fixture.eventTrace.any {
                        it.startsWith(
                            "PlayerView.OnTouchListener action=${MotionEvent.ACTION_UP}"
                        )
                    }
                )
                assertEquals(
                    "Single tap must be delivered once to the gesture listener",
                    1,
                    fixture.eventTrace.count {
                        it.startsWith(
                            "PlayerView.OnTouchListener action=" +
                                "${MotionEvent.ACTION_DOWN}"
                        )
                    }
                )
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
                listOf(startX to startY, (secondStartX + secondEndX) / 2f to startY),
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
                    "Touch route trace: ${fixture.eventTrace}",
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    fixture.playerView.resizeMode
                )
                assertTrue(
                    "ScaleGestureDetector did not begin: ${fixture.eventTrace}",
                    fixture.eventTrace.contains("ScaleGestureDetector.onScaleBegin")
                )
                assertTrue(
                    "ScaleGestureDetector did not end: ${fixture.eventTrace}",
                    fixture.eventTrace.contains("ScaleGestureDetector.onScaleEnd")
                )
                assertTrue(
                    "Pinch scale did not cross the zoom threshold: ${fixture.eventTrace}",
                    fixture.eventTrace.any { trace ->
                        (
                            trace.startsWith("Pinch.totalScale=") ||
                                trace.startsWith("ScaleGestureDetector.totalScale=")
                            ) &&
                            trace.substringAfter("=").substringBefore(" ").toFloatOrNull()
                                ?.let { it > 1.12f } == true
                    }
                )
            }

            // The pinch ends with a tap-like ACTION_UP. Let GestureDetector's double-tap
            // window expire before starting an independent long-press gesture; otherwise
            // this DOWN is intentionally classified as a possible second tap and long-press
            // recognition is suppressed by Android.
            Thread.sleep((ViewConfiguration.getDoubleTapTimeout() + 100).toLong())
            downTime = SystemClock.uptimeMillis()
            val holdX = fixture.playerView.width * 0.4f
            val holdY = fixture.playerView.height * 0.5f
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, holdX, holdY, downTime, downTime)
            Thread.sleep((ViewConfiguration.getLongPressTimeout() + 150).toLong())
            composeRule.runOnIdle {
                assertTrue(
                    "GestureDetector did not recognize the post-pinch long press: " +
                        fixture.eventTrace,
                    fixture.eventTrace.contains("GestureDetector.onLongPress")
                )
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
                val window = requireNotNull(fixture.dialog.window)
                val attributes = window.attributes
                originalBrightness = attributes.screenBrightness
                window.attributes = attributes.apply {
                    screenBrightness = 0.5f
                }
            }
            val swipeX = fixture.playerView.width * 0.15f
            val swipeY = fixture.playerView.height * 0.5f
            val swipeDistance = fixture.playerView.height * 0.18f
            val downTime = SystemClock.uptimeMillis()
            dispatchSingle(fixture, MotionEvent.ACTION_DOWN, swipeX, swipeY, downTime, downTime)

            // Deliver a realistic vertical gesture instead of one large synthetic jump.
            // This gives GestureDetector the same ordered motion samples it receives from touch.
            Thread.sleep(40L)
            repeat(3) { step ->
                val progress = (step + 1) / 3f
                dispatchSingle(
                    fixture,
                    MotionEvent.ACTION_MOVE,
                    swipeX,
                    swipeY - swipeDistance * progress,
                    downTime,
                    SystemClock.uptimeMillis()
                )
                Thread.sleep(24L)
            }

            composeRule.runOnIdle {
                val window = requireNotNull(fixture.dialog.window)
                val brightnessTrace = fixture.eventTrace.lastOrNull {
                    it.startsWith("Drag.BRIGHTNESS level=")
                }
                assertNotNull(
                    "Vertical swipe never entered the brightness route: ${fixture.eventTrace}",
                    brightnessTrace
                )
                val appliedBrightness = requireNotNull(brightnessTrace)
                    .substringAfter("level=")
                    .toFloat()
                assertTrue(
                    "Brightness target did not increase: target=$appliedBrightness; " +
                        "trace=${fixture.eventTrace}",
                    appliedBrightness > 0.5f
                )
                assertTrue(
                    "Window brightness was not updated: actual=" +
                        "${window.attributes.screenBrightness}; trace=${fixture.eventTrace}",
                    window.attributes.screenBrightness > 0.5f
                )
                assertTrue(
                    "Vertical swipe must not seek: ${fixture.seeks}; trace=${fixture.eventTrace}",
                    fixture.seeks.isEmpty()
                )
            }
            dispatchSingle(
                fixture,
                MotionEvent.ACTION_UP,
                swipeX,
                swipeY - swipeDistance,
                downTime,
                SystemClock.uptimeMillis()
            )
            composeRule.runOnIdle {
                assertTrue(
                    "Finishing a vertical brightness gesture must not seek: ${fixture.seeks}",
                    fixture.seeks.isEmpty()
                )
            }
        } finally {
            composeRule.runOnIdle {
                fixture.dialog.window?.let { window ->
                    window.attributes = window.attributes.apply {
                        screenBrightness = originalBrightness
                    }
                }
            }
            release(fixture)
        }
    }
}
