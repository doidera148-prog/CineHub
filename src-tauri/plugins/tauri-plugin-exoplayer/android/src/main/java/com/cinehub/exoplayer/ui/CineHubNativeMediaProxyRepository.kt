package com.cinehub.exoplayer.ui

import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/**
 * Android playback boundary for addon media.
 *
 * Only the Rust loopback proxy URL leaves this repository. The original remote URL and
 * per-stream request headers are never handed to Media3's HTTP data source.
 */
internal class CineHubNativeMediaProxyRepository {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun register(
        url: String,
        behaviorHintsJson: String? = null,
        mimeType: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            require(url.isNotBlank() && url.toByteArray(Charsets.UTF_8).size <= MAX_URL_BYTES) {
                "URL de mídia vazia ou acima de 8 KiB"
            }
            val hints = behaviorHintsJson.orEmpty()
            require(hints.toByteArray(Charsets.UTF_8).size <= MAX_HINTS_BYTES) {
                "behaviorHints excede 16 KiB"
            }
            val mime = mimeType.orEmpty()
            require(mime.toByteArray(Charsets.UTF_8).size <= MAX_MIME_BYTES) {
                "MIME type excede 256 bytes"
            }

            val envelope = json.decodeFromString<NativeProxyUrlEnvelope>(
                CineHubRustBridge.nativeMediaProxyUrl(url, hints, mime)
            )
            check(envelope.ok) { envelope.error ?: "falha ao registrar mídia no proxy" }
            val proxyUrl = envelope.data
                ?: error("backend não retornou a URL local do proxy")
            check(isLocalProxyUrl(proxyUrl)) {
                "backend retornou uma URL de proxy fora do loopback"
            }
            Result.success(proxyUrl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            Result.failure(error)
        }
    }

    /** Safe to call from multiple cleanup paths; Rust revocation is idempotent. */
    suspend fun close(proxyUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(isLocalProxyUrl(proxyUrl)) {
                "URL não pertence ao proxy local do CineHub"
            }
            val envelope = json.decodeFromString<NativeBridgeAck>(
                CineHubRustBridge.nativeMediaProxyClose(proxyUrl)
            )
            check(envelope.ok) { envelope.error ?: "falha ao encerrar sessão do proxy" }
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            Result.failure(error)
        }
    }

    private fun isLocalProxyUrl(raw: String): Boolean = try {
        val uri = URI(raw)
        uri.scheme == "http" &&
            uri.host == LOOPBACK_HOST &&
            uri.port in 1..65535 &&
            uri.rawUserInfo == null &&
            uri.rawQuery == null &&
            uri.rawFragment == null &&
            LOCAL_MEDIA_PATH.matches(uri.path.orEmpty())
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val MAX_URL_BYTES = 8 * 1024
        const val MAX_HINTS_BYTES = 16 * 1024
        const val MAX_MIME_BYTES = 256
        const val LOOPBACK_HOST = "127.0.0.1"
        val LOCAL_MEDIA_PATH = Regex("/media/[0-9a-fA-F]{32}")
    }
}

@Serializable
private data class NativeProxyUrlEnvelope(
    val ok: Boolean,
    val data: String? = null,
    val error: String? = null
)
