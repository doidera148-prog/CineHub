package com.cinehub.exoplayer

/**
 * Single native gate for telemetry emitted by Media3.
 *
 * Keep this vocabulary aligned with web/telemetry.js and the Worker allowlists.
 * Only fixed, non-sensitive labels are accepted; dynamic media data never enters this policy.
 */
internal object PlaybackTelemetryPayloadPolicy {
    private val allowedMessages = setOf(
        "falha decoder hardware",
        "falha decoder software",
        "falha decoder desconhecido",
        "falha player android",
        "falha codec video",
        "falha codec audio",
        "anomalia quadros descartados",
        "anomalia player lento",
        "timeout rede android",
        "falha rede android",
        "midia nao encontrada",
        "formato midia invalido"
    )

    private val allowedPhases = setOf(
        "argument_validation",
        "media_validation",
        "player_initialization",
        "subtitle_configuration",
        "media_item_setup",
        "seek",
        "prepare",
        "decoder_initialization",
        "decoder_decoding",
        "decoder_runtime",
        "playback_runtime",
        "network_request",
        "media_parsing",
        "request_start",
        "resource_loading",
        "data_parsing"
    )

    private val allowedCodeRefs = setOf(
        "android.exoplayer.play.validate_args",
        "android.exoplayer.play.validate_media",
        "android.exoplayer.player.build",
        "android.exoplayer.subtitles.configure",
        "android.exoplayer.media_item.set",
        "android.exoplayer.player.seek",
        "android.exoplayer.player.prepare",
        "android.exoplayer.decoder.initialize",
        "android.exoplayer.decoder.decode",
        "android.exoplayer.playback.listener_error",
        "android.exoplayer.network.timeout",
        "android.exoplayer.network.request_error",
        "android.exoplayer.network.resource_not_found",
        "android.exoplayer.media.parse_error",
        "android.exoplayer.analytics.audio_codec_error",
        "android.exoplayer.analytics.video_codec_error",
        "android.exoplayer.analytics.dropped_frames",
        "android.exoplayer.analytics.startup_latency",
        "android.exoplayer.analytics.rebuffering"
    )

    fun isAllowed(message: String, phase: String, codeRef: String, source: String): Boolean =
        message in allowedMessages &&
            phase in allowedPhases &&
            codeRef in allowedCodeRefs &&
            source in setOf("application_log", "slow_operation")
}
