package com.cinehub.exoplayer

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Accepts only tokenized URLs served by this process' loopback media proxy.
 *
 * Addon URLs and addon-provided headers must never be passed to this data source. The Rust proxy
 * owns remote DNS, redirect validation, credentials and HLS child-token isolation.
 */
internal object LocalMediaProxyUrlPolicy {
    private val mediaPath = Regex("/media/[0-9a-fA-F]{32}")

    fun isAllowed(rawUrl: String): Boolean = try {
        val uri = URI(rawUrl)
        !uri.isOpaque &&
            uri.scheme == "http" &&
            uri.host == LOOPBACK_HOST &&
            uri.port in 1..65_535 &&
            uri.rawUserInfo == null &&
            uri.rawQuery == null &&
            uri.rawFragment == null &&
            uri.rawPath == uri.path &&
            mediaPath.matches(uri.path.orEmpty())
    } catch (_: Exception) {
        false
    }

    private const val LOOPBACK_HOST = "127.0.0.1"
}

/**
 * Filters schemes before DefaultDataSource can route UDP, RTMP or inline data internally.
 * HTTP is allowed only for our tokenized loopback proxy; remaining schemes are app-local.
 */
internal object LocalMediaSourceUriPolicy {
    fun isAllowed(rawUri: String, allowedFileRoots: List<File> = emptyList()): Boolean = try {
        val uri = URI(rawUri)
        if (uri.isOpaque || uri.rawUserInfo != null) {
            false
        } else {
            when (uri.scheme?.lowercase()) {
                "http" -> LocalMediaProxyUrlPolicy.isAllowed(rawUri)
                "file" -> isPrivateAppFile(uri, allowedFileRoots)
                "content" -> !uri.host.isNullOrBlank()
                "asset", "rawresource" -> uri.host == null && uri.rawAuthority == null
                "android.resource" -> !uri.host.isNullOrBlank()
                null -> isPrivateAppFile(uri, allowedFileRoots)
                else -> false
            }
        }
    } catch (_: Exception) {
        false
    }

    private fun isPrivateAppFile(uri: URI, allowedRoots: List<File>): Boolean {
        if (uri.host != null || uri.rawAuthority != null) return false
        val path = if (uri.scheme.equals("file", ignoreCase = true)) {
            File(uri).path
        } else {
            uri.path?.takeIf(String::isNotBlank) ?: return false
        }
        val target = File(path).canonicalFile
        return allowedRoots.any { root ->
            val rootPath = root.canonicalFile.path
            target.path.startsWith(rootPath + File.separator)
        }
    }
}

/** App-local schemes are delegated; only a validated proxy token can reach the HTTP delegate. */
@UnstableApi
internal class LocalMediaOnlyDataSourceFactory(context: Context) : DataSource.Factory {
    private val applicationContext = context.applicationContext
    private val allowedFileRoots = listOfNotNull(
        applicationContext.filesDir,
        applicationContext.cacheDir,
        applicationContext.externalCacheDir
    )
    private val delegateFactory = DefaultDataSource.Factory(
        applicationContext,
        MediaProxyDataSourceFactory()
    )

    override fun createDataSource(): DataSource =
        LocalMediaOnlyDataSource(delegateFactory.createDataSource(), allowedFileRoots)
}

@UnstableApi
private class LocalMediaOnlyDataSource(
    private val delegate: DataSource,
    private val allowedFileRoots: List<File>
) : DataSource {
    override fun addTransferListener(
        transferListener: androidx.media3.datasource.TransferListener
    ) {
        delegate.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        if (!LocalMediaSourceUriPolicy.isAllowed(dataSpec.uri.toString(), allowedFileRoots)) {
            throw IOException(
                "Esquema bloqueado: somente proxy local e recursos locais são aceitos."
            )
        }
        return delegate.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        delegate.read(buffer, offset, length)

    override fun getUri(): Uri? = delegate.uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

    override fun close() {
        delegate.close()
    }
}

/** Factory intentionally has no configurable host, DNS resolver, cookie jar or request headers. */
@UnstableApi
internal class MediaProxyDataSourceFactory(
    private val client: OkHttpClient = defaultClient()
) : DataSource.Factory {
    override fun createDataSource(): DataSource = MediaProxyDataSource(client)

    private companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }
}

@UnstableApi
private class MediaProxyDataSource(
    private val client: OkHttpClient
) : BaseDataSource(true) {
    private var currentSpec: DataSpec? = null
    private var activeCall: Call? = null
    private var activeResponse: Response? = null
    private var inputStream: java.io.InputStream? = null
    private var bytesRemaining = LENGTH_UNSET
    private var transferHasStarted = false

    override fun open(dataSpec: DataSpec): Long {
        check(currentSpec == null) { "DataSource já está aberto." }
        if (!LocalMediaProxyUrlPolicy.isAllowed(dataSpec.uri.toString())) {
            throw IOException("Media3 só pode abrir URLs do proxy local do CineHub.")
        }
        if (dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET || dataSpec.httpBody != null) {
            throw IOException("O proxy local aceita somente requisições GET.")
        }
        if (dataSpec.position < 0L || dataSpec.length < LENGTH_UNSET) {
            throw IOException("Range de mídia inválido.")
        }
        if (dataSpec.httpRequestHeaders.isNotEmpty()) {
            throw IOException(
                "Cabeçalhos de addon devem ser aplicados exclusivamente pelo proxy Rust."
            )
        }

        currentSpec = dataSpec
        transferInitializing(dataSpec)
        if (dataSpec.length == 0L) {
            bytesRemaining = 0L
            transferStarted(dataSpec)
            transferHasStarted = true
            return 0L
        }

        try {
            val request = buildRequest(dataSpec)
            val call = client.newCall(request)
            activeCall = call
            val response = call.execute()
            activeResponse = response

            if (response.code in 300..399) {
                throw IOException("Redirecionamento inesperado recebido do proxy local.")
            }
            if (response.code !in 200..299) {
                throw IOException("Proxy local retornou HTTP ${response.code}.")
            }

            val body = response.body ?: throw IOException("Resposta do proxy sem corpo.")
            val responseLength = body.contentLength()
            if (response.code == 206) {
                validateContentRange(response, dataSpec.position)
            }

            val stream = body.byteStream()
            val skippedBytes = if (response.code == 200 && dataSpec.position > 0L) {
                if (dataSpec.position > MAX_IGNORED_RANGE_SKIP_BYTES) {
                    throw IOException("Proxy não honrou o Range e o avanço solicitado é excessivo.")
                }
                skipFully(stream, dataSpec.position)
                dataSpec.position
            } else {
                0L
            }
            inputStream = stream

            val availableBytes = if (responseLength >= 0L) {
                (responseLength - skippedBytes).coerceAtLeast(0L)
            } else {
                LENGTH_UNSET
            }
            bytesRemaining = minKnownLength(dataSpec.length, availableBytes)

            transferStarted(dataSpec)
            transferHasStarted = true
            return bytesRemaining
        } catch (error: Exception) {
            closeResources()
            currentSpec = null
            if (error is IOException) throw error
            throw IOException("Falha ao abrir mídia pelo proxy local.", error)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        require(offset >= 0 && length >= 0 && offset + length <= buffer.size) {
            "Intervalo de leitura inválido."
        }
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

        val stream = inputStream ?: throw IOException("DataSource não está aberto.")
        val requestedLength = if (bytesRemaining == LENGTH_UNSET) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        val bytesRead = stream.read(buffer, offset, requestedLength)
        if (bytesRead == -1) {
            if (bytesRemaining != LENGTH_UNSET && bytesRemaining > 0L) {
                throw EOFException("Proxy encerrou a resposta antes do tamanho anunciado.")
            }
            return C.RESULT_END_OF_INPUT
        }

        if (bytesRemaining != LENGTH_UNSET) {
            bytesRemaining -= bytesRead.toLong()
        }
        bytesTransferred(bytesRead)
        return bytesRead
    }

    override fun getUri(): Uri? = currentSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        activeResponse?.headers?.toMultimap().orEmpty()

    override fun close() {
        closeResources()
        currentSpec = null
    }

    private fun buildRequest(dataSpec: DataSpec): Request {
        val builder = Request.Builder()
            .url(dataSpec.uri.toString())
            .header("Accept-Encoding", "identity")

        if (dataSpec.position > 0L || dataSpec.length != LENGTH_UNSET) {
            val end = if (dataSpec.length == LENGTH_UNSET) {
                ""
            } else {
                val exclusiveEnd = try {
                    Math.addExact(dataSpec.position, dataSpec.length)
                } catch (_: ArithmeticException) {
                    throw IOException("Range de mídia excede o limite de 64 bits.")
                }
                if (exclusiveEnd <= dataSpec.position) {
                    throw IOException("Range de mídia inválido.")
                }
                (exclusiveEnd - 1L).toString()
            }
            builder.header("Range", "bytes=${dataSpec.position}-$end")
        }

        return builder.get().build()
    }

    private fun validateContentRange(response: Response, expectedStart: Long) {
        val contentRange = response.header("Content-Range")
            ?: throw IOException("Proxy retornou HTTP 206 sem Content-Range.")
        val actualStart = contentRange
            .substringAfter("bytes ", missingDelimiterValue = "")
            .substringBefore('-')
            .toLongOrNull()
        if (actualStart != expectedStart) {
            throw IOException("Proxy retornou um intervalo de mídia inesperado.")
        }
    }

    private fun closeResources() {
        activeCall?.cancel()
        activeCall = null
        val stream = inputStream
        inputStream = null
        val response = activeResponse
        activeResponse = null
        bytesRemaining = LENGTH_UNSET
        try {
            stream?.close()
        } finally {
            try {
                response?.close()
            } finally {
                if (transferHasStarted) {
                    transferHasStarted = false
                    transferEnded()
                }
            }
        }
    }

    private fun skipFully(stream: java.io.InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val buffer = ByteArray(SKIP_BUFFER_SIZE)
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = stream.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read == -1) throw EOFException("Range inicia após o fim do recurso.")
                remaining -= read.toLong()
            }
        }
    }

    private fun minKnownLength(first: Long, second: Long): Long = when {
        first == LENGTH_UNSET -> second
        second == LENGTH_UNSET -> first
        else -> minOf(first, second)
    }

    private companion object {
        const val LENGTH_UNSET = -1L
        const val SKIP_BUFFER_SIZE = 8 * 1024
        const val MAX_IGNORED_RANGE_SKIP_BYTES = 8L * 1024 * 1024
    }
}
