package com.cinehub.exoplayer

import android.app.ActivityManager
import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns exactly one Media3 player instance and releases it at most once.
 *
 * The caller supplies the MediaSource.Factory deliberately: native Compose playback must inject
 * a proxy-backed factory for addon media rather than allowing this class to open addon URLs.
 */
internal class Media3PlayerSession private constructor(
    val player: ExoPlayer
) {
    private val released = AtomicBoolean(false)

    fun release() {
        if (released.compareAndSet(false, true)) {
            player.release()
        }
    }

    companion object {
        @OptIn(UnstableApi::class)
        fun createForNativeProxy(context: Context): Media3PlayerSession =
            create(
                context,
                DefaultMediaSourceFactory(
                    DefaultDataSource.Factory(
                        context.applicationContext,
                        MediaProxyDataSourceFactory()
                    )
                )
            )

        fun create(
            context: Context,
            mediaSourceFactory: MediaSource.Factory
        ): Media3PlayerSession {
            val applicationContext = context.applicationContext
            val activityManager = applicationContext.getSystemService(
                Context.ACTIVITY_SERVICE
            ) as? ActivityManager
            val bufferConfig = PlayerBufferPolicy.forDevice(
                activityManager?.isLowRamDevice == true
            )
            val renderers = DefaultRenderersFactory(applicationContext)
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    bufferConfig.minBufferMs,
                    bufferConfig.maxBufferMs,
                    bufferConfig.bufferForPlaybackMs,
                    bufferConfig.bufferForPlaybackAfterRebufferMs
                )
                .setTargetBufferBytes(bufferConfig.targetBufferBytes)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(0, false)
                .build()
            val player = ExoPlayer.Builder(applicationContext, renderers)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
            return Media3PlayerSession(player)
        }
    }
}

/**
 * Media3 allocator target, not a hard cap for total process RAM (codec, surface and OS memory
 * are separate). Keep one active player within a smaller, explicit buffering budget.
 */
internal data class PlayerBufferConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int
)

internal object PlayerBufferPolicy {
    const val LOW_RAM_TARGET_BYTES = 32 * 1024 * 1024
    const val NORMAL_TARGET_BYTES = 64 * 1024 * 1024

    fun forDevice(isLowRamDevice: Boolean): PlayerBufferConfig = if (isLowRamDevice) {
        PlayerBufferConfig(10_000, 20_000, 1_000, 2_500, LOW_RAM_TARGET_BYTES)
    } else {
        PlayerBufferConfig(15_000, 30_000, 1_000, 2_500, NORMAL_TARGET_BYTES)
    }
}
