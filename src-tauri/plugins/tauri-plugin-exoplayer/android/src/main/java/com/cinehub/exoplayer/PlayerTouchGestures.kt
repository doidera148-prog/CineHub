package com.cinehub.exoplayer

import android.annotation.SuppressLint
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.Window
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal object PlayerTouchGesturePolicy {
    fun seekTarget(positionMs: Long, durationMs: Long, deltaMs: Long): Long {
        val duration = durationMs.coerceAtLeast(0L)
        val position = positionMs.coerceIn(0L, duration)
        val target = when {
            deltaMs > 0L && position > Long.MAX_VALUE - deltaMs -> Long.MAX_VALUE
            deltaMs < 0L && position < Long.MIN_VALUE - deltaMs -> Long.MIN_VALUE
            else -> position + deltaMs
        }
        return target.coerceIn(0L, duration)
    }

    fun speedFromDelta(deltaX: Float, stepPx: Float): Float {
        if (stepPx <= 0f) return 2f
        val steps = (deltaX / stepPx).roundToInt()
        return (2f + steps * 0.25f).coerceIn(1.25f, 4f)
    }

    fun zoomTarget(scale: Float): Int? = when {
        scale > 1.12f -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        scale < 0.88f -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        else -> null
    }
}

/** Gestos exclusivos do player Mobile; os controles padrão Media3 e o D-pad continuam disponíveis. */
@OptIn(UnstableApi::class)
internal class PlayerTouchGestures(
    private val window: Window,
    private val playerView: PlayerView,
    private val player: ExoPlayer,
    private val feedback: TextView,
    private val mediaDurationMs: () -> Long = { player.duration },
    private val mediaPositionMs: () -> Long = { player.currentPosition },
    private val seekTo: (Long) -> Unit = { position -> player.seekTo(position) },
    private val onGestureTrace: (String) -> Unit = {}
) : View.OnTouchListener {
    private enum class Drag { NONE, SEEK, BRIGHTNESS, VOLUME }

    private val handler = Handler(Looper.getMainLooper())
    private val audio = window.context.getSystemService(AudioManager::class.java)
    private val density = window.context.resources.displayMetrics.density
    private val touchSlop = 24f * density
    private val speedStep = 36f * density
    private var drag = Drag.NONE
    private var startPosition = 0L
    private var targetPosition = 0L
    private var startBrightness = 0.5f
    private var startVolume = 0
    private var pinchScale = 1f
    private var initialPinchSpan = 0f
    private var holdingForSpeed = false
    private var originalSpeed = 1f
    private var currentSpeed = 2f
    private var holdStartX = 0f
    private var feedbackGeneration = 0
    private var gestureOwnsSequence = false

    private val taps = GestureDetector(
        window.context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent): Boolean = true

            override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                playerView.showController()
                return true
            }

            override fun onDoubleTap(event: MotionEvent): Boolean {
                gestureOwnsSequence = true
                onGestureTrace("GestureDetector.onDoubleTap")
                if (event.x < playerView.width * 0.35f) {
                    seekBy(-10_000L)
                } else if (event.x > playerView.width * 0.65f) {
                    seekBy(10_000L)
                }
                return true
            }

            override fun onLongPress(event: MotionEvent) {
                onGestureTrace("GestureDetector.onLongPress")
                if (drag != Drag.NONE || scale.isInProgress) return
                holdingForSpeed = true
                gestureOwnsSequence = true
                originalSpeed = player.playbackParameters.speed
                currentSpeed = 2f
                holdStartX = event.x
                player.setPlaybackSpeed(currentSpeed)
                playerView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                showFeedback(speedLabel(currentSpeed), 60_000L)
            }

            override fun onScroll(
                first: MotionEvent?,
                current: MotionEvent,
                distanceX: Float,
                distanceY: Float
            ): Boolean {
                onGestureTrace("GestureDetector.onScroll")
                val start = first ?: return false
                val moveX = current.x - start.x
                val moveY = current.y - start.y
                if (drag == Drag.NONE) {
                    val edge = playerView.height * 0.08f
                    if (start.y < edge || start.y > playerView.height - edge) return false
                    if (abs(moveX) < touchSlop && abs(moveY) < touchSlop) return false
                    drag = when {
                        abs(moveX) > abs(moveY) -> Drag.SEEK
                        start.x < playerView.width / 2f -> Drag.BRIGHTNESS
                        else -> Drag.VOLUME
                    }
                    onGestureTrace("Drag.selected=$drag")
                    startPosition = mediaPositionMs().coerceAtLeast(0L)
                    targetPosition = startPosition
                    startBrightness = window.attributes.screenBrightness.takeIf { it >= 0f }
                        ?: systemBrightness()
                    startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
                when (drag) {
                    Drag.SEEK -> {
                        val duration = mediaDurationMs()
                        if (duration == C.TIME_UNSET || duration <= 0L || playerView.width <= 0) {
                            return true
                        }
                        val span = minOf(duration, 180_000L)
                        targetPosition = PlayerTouchGesturePolicy.seekTarget(
                            startPosition,
                            duration,
                            (moveX / playerView.width * span).toLong()
                        )
                        val delta = targetPosition - startPosition
                        val feedback = buildString {
                            append(clock(targetPosition))
                            append("   ")
                            append(if (delta >= 0) "+" else "−")
                            append(clock(abs(delta)))
                        }
                        showFeedback(feedback, 60_000L)
                    }
                    Drag.BRIGHTNESS -> {
                        val level = (startBrightness - moveY / (playerView.height * 0.8f))
                            .coerceIn(0.01f, 1f)
                        window.attributes = window.attributes.apply { screenBrightness = level }
                        onGestureTrace("Drag.BRIGHTNESS level=$level")
                        showFeedback("Brilho ${(level * 100).roundToInt()}%", 60_000L)
                    }
                    Drag.VOLUME -> {
                        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        val level = (startVolume - moveY / (playerView.height * 0.8f) * max)
                            .roundToInt().coerceIn(0, max)
                        if (level != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0)
                        }
                        showFeedback("Volume ${level * 100 / max.coerceAtLeast(1)}%", 60_000L)
                    }
                    Drag.NONE -> Unit
                }
                return true
            }
        }
    )

    private val scale = ScaleGestureDetector(
        window.context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                onGestureTrace("ScaleGestureDetector.onScaleBegin")
                gestureOwnsSequence = true
                if (initialPinchSpan <= 0f) {
                    initialPinchSpan = detector.currentSpan
                    pinchScale = 1f
                }
                drag = Drag.NONE
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                onGestureTrace("ScaleGestureDetector.onScale")
                val span = detector.currentSpan
                if (initialPinchSpan > 0f && span > 0f) {
                    pinchScale = span / initialPinchSpan
                }
                onGestureTrace(
                    "ScaleGestureDetector.totalScale=$pinchScale " +
                        "currentSpan=$span initialSpan=$initialPinchSpan " +
                        "detectorFactor=${detector.scaleFactor}"
                )
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                onGestureTrace("ScaleGestureDetector.onScaleEnd")
                val mode = PlayerTouchGesturePolicy.zoomTarget(pinchScale) ?: return
                playerView.resizeMode = mode
                showFeedback(
                    if (mode == AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
                        "Zoom para preencher"
                    } else {
                        "Imagem completa"
                    },
                    1_000L
                )
            }
        }
    )

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View, event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            gestureOwnsSequence = false
        }

        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount >= 2) {
            // A pinch is not a tap. Cancel the pending single/double-tap sequence explicitly:
            // GestureDetector otherwise never sees POINTER_DOWN and can retain the first finger's
            // long-press/tap state across the multi-touch stream.
            val cancelledTap = MotionEvent.obtain(event).apply {
                action = MotionEvent.ACTION_CANCEL
            }
            try {
                taps.onTouchEvent(cancelledTap)
            } finally {
                cancelledTap.recycle()
            }
        }

        if (holdingForSpeed) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val speed = PlayerTouchGesturePolicy.speedFromDelta(
                        event.x - holdStartX,
                        speedStep
                    )
                    if (speed != currentSpeed) {
                        currentSpeed = speed
                        player.setPlaybackSpeed(speed)
                        playerView.performHapticFeedback(
                            android.view.HapticFeedbackConstants.CLOCK_TICK
                        )
                        showFeedback(speedLabel(speed), 60_000L)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    holdingForSpeed = false
                    gestureOwnsSequence = false
                    player.setPlaybackSpeed(originalSpeed)
                    clearFeedback()
                }
            }
            return true
        }

        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount >= 2) {
            initialPinchSpan = pointerSpan(event)
            pinchScale = 1f
            onGestureTrace("Pinch.initialSpan=$initialPinchSpan")
        } else if (event.actionMasked == MotionEvent.ACTION_MOVE && event.pointerCount >= 2) {
            val currentSpan = pointerSpan(event)
            if (initialPinchSpan > 0f && currentSpan > 0f) {
                pinchScale = currentSpan / initialPinchSpan
                onGestureTrace(
                    "Pinch.totalScale=$pinchScale currentSpan=$currentSpan " +
                        "initialSpan=$initialPinchSpan"
                )
            }
        }

        scale.onTouchEvent(event)
        if (!scale.isInProgress && event.pointerCount == 1) taps.onTouchEvent(event)

        val terminalEvent = event.actionMasked == MotionEvent.ACTION_UP ||
            event.actionMasked == MotionEvent.ACTION_CANCEL
        val consumedByGesture = gestureOwnsSequence || drag != Drag.NONE || scale.isInProgress

        if (terminalEvent) {
            when (drag) {
                Drag.SEEK -> {
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        seekTo(targetPosition)
                        showFeedback(clock(targetPosition), 800L)
                    } else {
                        clearFeedback()
                    }
                }
                Drag.BRIGHTNESS, Drag.VOLUME -> clearFeedback()
                Drag.NONE -> Unit
            }
            drag = Drag.NONE
            gestureOwnsSequence = false
        }

        if (event.actionMasked == MotionEvent.ACTION_POINTER_UP ||
            event.actionMasked == MotionEvent.ACTION_CANCEL ||
            event.actionMasked == MotionEvent.ACTION_UP
        ) {
            if (!scale.isInProgress) initialPinchSpan = 0f
        }

        // Keep this listener as the owner of the pointer stream. Calling onTouchEvent()
        // directly from inside dispatchTouchEvent() re-enters PlayerView and can prevent
        // subsequent taps from being delivered to this listener. A confirmed single tap
        // shows the Media3 controller explicitly; child controls still receive their events.
        return true
    }

    private fun pointerSpan(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val deltaX = event.getX(1) - event.getX(0)
        val deltaY = event.getY(1) - event.getY(0)
        return hypot(deltaX.toDouble(), deltaY.toDouble()).toFloat()
    }

    private fun seekBy(deltaMs: Long) {
        val duration = mediaDurationMs()
        if (duration == C.TIME_UNSET || duration <= 0L) return
        val target = PlayerTouchGesturePolicy.seekTarget(mediaPositionMs(), duration, deltaMs)
        seekTo(target)
        showFeedback(if (deltaMs < 0) "−10 segundos" else "+10 segundos", 800L)
    }

    private fun systemBrightness(): Float = runCatching {
        android.provider.Settings.System.getInt(
            window.context.contentResolver,
            android.provider.Settings.System.SCREEN_BRIGHTNESS
        ) / 255f
    }.getOrDefault(0.5f)

    private fun showFeedback(message: String, durationMs: Long) {
        feedbackGeneration++
        val generation = feedbackGeneration
        handler.removeCallbacksAndMessages(null)
        if (message.isBlank()) {
            feedback.visibility = View.GONE
            return
        }
        feedback.text = message
        feedback.visibility = View.VISIBLE
        if (durationMs < 60_000L) {
            handler.postDelayed({
                if (feedbackGeneration == generation) feedback.visibility = View.GONE
            }, durationMs)
        }
    }

    private fun clearFeedback() {
        feedbackGeneration++
        handler.removeCallbacksAndMessages(null)
        feedback.visibility = View.GONE
    }

    private fun speedLabel(speed: Float): String =
        "${if (speed % 1f == 0f) speed.toInt() else speed}x  ▶▶"

    private fun clock(milliseconds: Long): String {
        val totalSeconds = milliseconds.coerceAtLeast(0L) / 1_000L
        val hours = totalSeconds / 3_600L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, totalSeconds / 60L % 60L, totalSeconds % 60L)
        } else {
            "%d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
        }
    }

    fun release() {
        if (holdingForSpeed) player.setPlaybackSpeed(originalSpeed)
        holdingForSpeed = false
        handler.removeCallbacksAndMessages(null)
        feedback.visibility = View.GONE
    }
}
