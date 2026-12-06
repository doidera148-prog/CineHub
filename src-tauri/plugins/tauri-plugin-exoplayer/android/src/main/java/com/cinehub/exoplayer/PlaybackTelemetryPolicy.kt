package com.cinehub.exoplayer

import androidx.media3.common.Player

/**
 * Detecta somente lentidão real de reprodução. Usa relógio monotônico e estado escalar,
 * sem polling, buffers adicionais ou dependência de um player real nos testes.
 */
internal class PlaybackTelemetryPolicy(startedAtMs: Long) {
    companion object {
        const val SLOW_STARTUP_THRESHOLD_MS = 10_000L
        const val SLOW_REBUFFER_THRESHOLD_MS = 1_500L
    }

    private var playbackStartedAtMs = startedAtMs
    private var firstFrameRendered = false
    private var rebufferStartedAtMs: Long? = null

    fun onRenderedFirstFrame(nowMs: Long): Long? {
        if (firstFrameRendered) return null
        firstFrameRendered = true
        val duration = (nowMs - playbackStartedAtMs).coerceAtLeast(0L)
        return duration.takeIf { it >= SLOW_STARTUP_THRESHOLD_MS }
    }

    fun onPlaybackStateChanged(state: Int, playWhenReady: Boolean, nowMs: Long): Long? {
        if (!firstFrameRendered) return null

        if (state == Player.STATE_BUFFERING) {
            if (playWhenReady && rebufferStartedAtMs == null) {
                rebufferStartedAtMs = nowMs
            } else if (!playWhenReady) {
                rebufferStartedAtMs = null
            }
            return null
        }

        if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
            val startedAt = rebufferStartedAtMs
            rebufferStartedAtMs = null
            val duration = startedAt?.let { (nowMs - it).coerceAtLeast(0L) } ?: return null
            return duration.takeIf { it >= SLOW_REBUFFER_THRESHOLD_MS }
        }

        return null
    }

    fun onPlayWhenReadyChanged(playWhenReady: Boolean, playbackState: Int, nowMs: Long) {
        if (!firstFrameRendered) return

        if (!playWhenReady) {
            rebufferStartedAtMs = null
        } else if (playbackState == Player.STATE_BUFFERING && rebufferStartedAtMs == null) {
            rebufferStartedAtMs = nowMs
        }
    }

    fun resetForMediaItem(nowMs: Long) {
        playbackStartedAtMs = nowMs
        firstFrameRendered = false
        rebufferStartedAtMs = null
    }
}

