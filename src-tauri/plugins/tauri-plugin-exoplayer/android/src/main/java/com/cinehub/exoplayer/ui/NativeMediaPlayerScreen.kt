package com.cinehub.exoplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Text as TvText
import com.cinehub.exoplayer.Media3PlayerSession
import com.cinehub.exoplayer.Media3PlayerSessionOwner
import com.cinehub.exoplayer.data.addons.MediaStream
import com.cinehub.exoplayer.data.addons.MediaStreamSourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * One Compose playback surface shared by Mobile and Google TV.
 *
 * A direct addon source is registered first. Media3 receives only the local token URL; the source
 * URL and addon credentials remain inside CineHubNativeMediaProxyRepository/Rust.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun NativeMediaPlayerScreen(
    title: String,
    mediaId: String,
    stream: MediaStream,
    television: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val proxyRepository = remember { CineHubNativeMediaProxyRepository() }
    var player by remember(stream) { mutableStateOf<ExoPlayer?>(null) }
    var isLoading by remember(stream) { mutableStateOf(true) }
    var isPlaying by remember(stream) { mutableStateOf(false) }
    var playbackError by remember(stream) { mutableStateOf<String?>(null) }
    var currentPositionMs by remember(stream) { mutableLongStateOf(0L) }
    var durationMs by remember(stream) { mutableLongStateOf(0L) }

    BackHandler(enabled = true, onBack = onBack)

    LaunchedEffect(stream, mediaId) {
        val playbackJob = currentCoroutineContext()[Job]
        var proxyUrl: String? = null
        var session: Media3PlayerSession? = null
        var listener: Player.Listener? = null
        isLoading = true
        playbackError = null
        player = null

        try {
            require(stream.sourceType == MediaStreamSourceType.DIRECT_URL) {
                "Este tipo de fonte ainda não é compatível com a reprodução nativa."
            }
            val remoteUrl = stream.url ?: error("A fonte não contém uma URL direta.")
            val mimeType = DirectMediaPlaybackPolicy.mimeTypeForUrl(remoteUrl)

            // Keep registration non-cancellable until its returned token is stored locally.
            // If this screen is replaced during the blocking JNI call, finally still revokes it.
            withContext(NonCancellable) {
                proxyUrl = proxyRepository.register(
                    url = remoteUrl,
                    behaviorHintsJson = DirectMediaPlaybackPolicy.behaviorHintsJson(stream),
                    mimeType = mimeType
                ).getOrThrow()
                if (playbackJob?.isActive == false) {
                    throw CancellationException("A reprodução foi substituída.")
                }
            }
            currentCoroutineContext().ensureActive()

            val activeSession = Media3PlayerSessionOwner.replaceWithProxyPlayback(context)
            session = activeSession
            val activePlayer = activeSession.player
            val mediaItemBuilder = MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(proxyUrl ?: error("Token local do proxy ausente."))
            if (mimeType != null) {
                mediaItemBuilder.setMimeType(mimeType)
            }

            activePlayer.setMediaItem(mediaItemBuilder.build())
            val playbackListener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlayerError(error: PlaybackException) {
                    playbackError = error.message
                        ?: "O player não conseguiu decodificar esta fonte."
                }
            }
            listener = playbackListener
            activePlayer.addListener(playbackListener)
            activePlayer.prepare()
            activePlayer.playWhenReady = true
            player = activePlayer
            isLoading = false
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            playbackError = error.message ?: "Não foi possível iniciar a reprodução."
            isLoading = false
        } finally {
            player = null
            listener?.let { activeListener ->
                session?.player?.removeListener(activeListener)
            }
            session?.let { activeSession ->
                Media3PlayerSessionOwner.release(activeSession)
            }
            proxyUrl?.let { registeredUrl ->
                withContext(NonCancellable) {
                    proxyRepository.close(registeredUrl)
                }
            }
        }
    }

    LaunchedEffect(player) {
        val activePlayer = player ?: return@LaunchedEffect
        while (isActive) {
            currentPositionMs = activePlayer.currentPosition.coerceAtLeast(0L)
            durationMs = activePlayer.duration.takeIf { it > 0L } ?: 0L
            isPlaying = activePlayer.isPlaying
            delay(500)
        }
    }

    val contentPadding = if (television) 32.dp else 16.dp
    Column(
        modifier = Modifier.fillMaxSize().padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(if (television) 20.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (television) {
            TvText(title, style = TvMaterialTheme.typography.headlineMedium)
        } else {
            Text(title, style = MaterialTheme.typography.headlineSmall)
        }

        val activePlayer = player
        val videoModifier = if (television) {
            Modifier.weight(1f).fillMaxWidth()
        } else {
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        }
        if (activePlayer != null) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        keepScreenOn = true
                        player = activePlayer
                    }
                },
                modifier = videoModifier,
                update = { view -> view.player = activePlayer },
                onRelease = { view ->
                    view.player = null
                    view.keepScreenOn = false
                }
            )
        } else {
            Box(
                modifier = videoModifier,
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator()
                } else {
                    Text("Player indisponível")
                }
            }
        }

        playbackError?.let { message ->
            if (television) {
                TvText(message, color = TvMaterialTheme.colorScheme.error)
            } else {
                Text(message, color = MaterialTheme.colorScheme.error)
            }
        }

        val timeLabel =
            "${formatPlaybackTime(currentPositionMs)} / ${formatPlaybackTime(durationMs)}"
        if (television) {
            TvText(timeLabel, style = TvMaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(onClick = onBack) { TvText("Voltar") }
                TvButton(
                    onClick = {
                        activePlayer?.let { current ->
                            current.seekTo(
                                (current.currentPosition - SEEK_INTERVAL_MS).coerceAtLeast(0L)
                            )
                        }
                    },
                    enabled = activePlayer != null
                ) {
                    TvText("−10 s")
                }
                TvButton(
                    onClick = {
                        activePlayer?.let { current ->
                            val target = current.currentPosition + SEEK_INTERVAL_MS
                            val boundedTarget = current.duration.takeIf { it > 0L }
                                ?.let(target::coerceAtMost) ?: target
                            current.seekTo(boundedTarget)
                        }
                    },
                    enabled = activePlayer != null
                ) {
                    TvText("+10 s")
                }
                TvButton(
                    onClick = { if (isPlaying) activePlayer?.pause() else activePlayer?.play() },
                    enabled = activePlayer != null
                ) {
                    TvText(if (isPlaying) "Pausar" else "Retomar")
                }
            }
        } else {
            Text(timeLabel, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onBack) { Text("Voltar") }
                Button(
                    onClick = {
                        activePlayer?.let { current ->
                            current.seekTo(
                                (current.currentPosition - SEEK_INTERVAL_MS).coerceAtLeast(0L)
                            )
                        }
                    },
                    enabled = activePlayer != null
                ) {
                    Text("−10 s")
                }
                Button(
                    onClick = {
                        activePlayer?.let { current ->
                            val target = current.currentPosition + SEEK_INTERVAL_MS
                            val boundedTarget = current.duration.takeIf { it > 0L }
                                ?.let(target::coerceAtMost) ?: target
                            current.seekTo(boundedTarget)
                        }
                    },
                    enabled = activePlayer != null
                ) {
                    Text("+10 s")
                }
                Button(
                    onClick = { if (isPlaying) activePlayer?.pause() else activePlayer?.play() },
                    enabled = activePlayer != null
                ) {
                    Text(if (isPlaying) "Pausar" else "Retomar")
                }
            }
        }
    }
}

private const val SEEK_INTERVAL_MS = 10_000L

private fun formatPlaybackTime(positionMs: Long): String {
    val totalSeconds = positionMs.coerceAtLeast(0L) / 1_000L
    val seconds = totalSeconds % 60L
    val totalMinutes = totalSeconds / 60L
    val minutes = totalMinutes % 60L
    val hours = totalMinutes / 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
