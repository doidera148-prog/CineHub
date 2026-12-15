package com.cinehub.exoplayer

import android.app.Activity
import android.app.PictureInPictureParams
import android.os.Build
import android.util.Rational
import android.view.View
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Regras independentes do framework para manter a geometria do PiP dentro dos limites Android. */
internal object PlayerPictureInPicturePolicy {
    fun isSupported(apiLevel: Int): Boolean = apiLevel >= Build.VERSION_CODES.O

    fun shouldEnter(apiLevel: Int, isPlaying: Boolean): Boolean =
        isSupported(apiLevel) && isPlaying

    fun aspectRatio(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val ratio = width.toDouble() / height.toDouble()
        return when {
            ratio > 2.39 -> 239 to 100
            ratio < 1.0 / 2.39 -> 100 to 239
            else -> width to height
        }
    }
}

/**
 * Encaminha callbacks da Activity Compose para o player ativo sem reter referências após dismiss.
 */
@OptIn(UnstableApi::class)
internal object PlayerPictureInPictureBridge {
    private data class ActivePlayer(
        val activity: Activity,
        val player: ExoPlayer,
        val playerView: PlayerView,
        val overlayControls: List<View>,
        var savedVisibility: List<Int>? = null
    )

    @Volatile
    private var active: ActivePlayer? = null

    fun attach(
        activity: Activity,
        player: ExoPlayer,
        playerView: PlayerView,
        overlayControls: List<View>
    ) {
        active = ActivePlayer(activity, player, playerView, overlayControls)
    }

    fun detach(player: ExoPlayer) {
        if (active?.player === player) active = null
    }

    fun onUserLeaveHint(activity: Activity) {
        val current = active ?: return
        val shouldEnter = PlayerPictureInPicturePolicy.shouldEnter(
            Build.VERSION.SDK_INT,
            current.player.isPlaying
        )
        if (current.activity !== activity || !shouldEnter) {
            return
        }
        val size = current.player.videoSize
        val (width, height) = PlayerPictureInPicturePolicy.aspectRatio(size.width, size.height)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(width, height))
            .build()
        runCatching { activity.enterPictureInPictureMode(params) }
    }

    fun onPictureInPictureModeChanged(activity: Activity, inPictureInPicture: Boolean) {
        val current = active ?: return
        if (current.activity !== activity) return
        current.playerView.useController = !inPictureInPicture
        if (inPictureInPicture) {
            current.savedVisibility = current.overlayControls.map { it.visibility }
            current.overlayControls.forEach { it.visibility = View.GONE }
        } else {
            current.savedVisibility?.forEachIndexed { index, visibility ->
                current.overlayControls.getOrNull(index)?.visibility = visibility
            }
            current.savedVisibility = null
            if (current.player.isPlaying) current.playerView.showController()
        }
    }
}
