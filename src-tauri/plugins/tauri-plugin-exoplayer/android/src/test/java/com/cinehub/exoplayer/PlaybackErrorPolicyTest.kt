package com.cinehub.exoplayer

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackErrorPolicyTest {
    @Test
    fun networkTimeoutHasDedicatedClassification() {
        val result = PlaybackErrorPolicy.classify(
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        )

        assertEquals("timeout rede android", result.message)
        assertEquals("network_request", result.phase)
        assertEquals("android.exoplayer.network.timeout", result.codeRef)
    }

    @Test
    fun networkAndHttpFailuresAreClassifiedWithoutServerDetails() {
        val codes = listOf(
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        )

        codes.forEach { code ->
            val result = PlaybackErrorPolicy.classify(code)
            assertEquals("falha rede android", result.message)
            assertEquals("network_request", result.phase)
            assertEquals("android.exoplayer.network.request_error", result.codeRef)
        }
    }

    @Test
    fun missingMediaFallsBackToGenericPlaybackRuntime() {
        val result = PlaybackErrorPolicy.classify(
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        )

        assertEquals("falha player android", result.message)
        assertEquals("playback_runtime", result.phase)
        assertEquals("android.exoplayer.playback.listener_error", result.codeRef)
    }

    @Test
    fun malformedAndUnsupportedContainersAreClassifiedAsMediaParsing() {
        val codes = listOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
        )

        codes.forEach { code ->
            val result = PlaybackErrorPolicy.classify(code)
            assertEquals("formato midia invalido", result.message)
            assertEquals("media_parsing", result.phase)
            assertEquals("android.exoplayer.media.parse_error", result.codeRef)
        }
    }

    @Test
    fun decoderInitializationIsSeparatedFromRuntimeDecoding() {
        val initialization = PlaybackErrorPolicy.classify(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
        )
        assertEquals("decoder_initialization", initialization.phase)
        assertEquals("android.exoplayer.decoder.initialize", initialization.codeRef)

        val decodingCodes = listOf(
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
        )
        decodingCodes.forEach { code ->
            val result = PlaybackErrorPolicy.classify(code)
            assertEquals("decoder_decoding", result.phase)
            assertEquals("android.exoplayer.decoder.decode", result.codeRef)
        }
    }

    @Test
    fun unknownCodesFallBackToGenericPlaybackRuntime() {
        val result = PlaybackErrorPolicy.classify(Int.MIN_VALUE)

        assertEquals("falha player android", result.message)
        assertEquals("playback_runtime", result.phase)
        assertEquals("android.exoplayer.playback.listener_error", result.codeRef)
    }

    @Test
    fun telemetryVocabularyContainsNoDynamicMediaData() {
        val result = PlaybackErrorPolicy.classify(
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
        )

        assertEquals(
            PlaybackErrorPolicy.Classification(
                message = "falha rede android",
                phase = "network_request",
                codeRef = "android.exoplayer.network.request_error"
            ),
            result
        )
    }
}
