package com.cinehub.exoplayer

import androidx.media3.common.PlaybackException

/**
 * Converts Media3 error codes into a small, privacy-safe telemetry vocabulary.
 *
 * Do not add exception messages, media identifiers, URLs, or errorCodeName here:
 * this policy is intentionally limited to stable error-code categories.
 */
internal object PlaybackErrorPolicy {
    internal data class Classification(
        val message: String,
        val phase: String,
        val codeRef: String
    )

    fun classify(errorCode: Int): Classification =
        when (errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                Classification(
                    "timeout rede android",
                    "network_request",
                    "android.exoplayer.network.timeout"
                )

            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                Classification(
                    "falha rede android",
                    "network_request",
                    "android.exoplayer.network.request_error"
                )

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                Classification(
                    "formato midia invalido",
                    "media_parsing",
                    "android.exoplayer.media.parse_error"
                )

            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ->
                Classification(
                    "falha decoder android",
                    "decoder_initialization",
                    "android.exoplayer.decoder.initialize"
                )

            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                Classification(
                    "falha decoder android",
                    "decoder_decoding",
                    "android.exoplayer.decoder.decode"
                )

            else ->
                Classification(
                    "falha player android",
                    "playback_runtime",
                    "android.exoplayer.playback.listener_error"
                )
        }
}
