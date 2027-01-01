package com.cinehub.exoplayer.data.addons.network

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val ADDON_MAX_BODY_BYTES = 8 * 1024 * 1024
private const val ADDON_MAX_REDIRECTS = 5
private const val ADDON_MAX_ATTEMPTS = 2
private const val ADDON_RETRY_DELAY_MS = 400L
private const val ADDON_RATE_LIMIT_DEFAULT_DELAY_MS = 2_000L
private const val ADDON_RATE_LIMIT_MAX_DELAY_MS = 30_000L
private const val ADDON_TIMEOUT_SECONDS = 30L

/**
 * HTTP transport for public Stremio addons.
 *
 * Redirects are handled explicitly. Every destination is parsed before use, and every actual
 * socket connection passes through [PublicOnlyDns], which returns only public IP addresses.
 * The original hostname remains in the URL, preserving HTTP Host and TLS SNI validation.
 */
internal class AddonHttpDataSource private constructor(
    private val client: OkHttpClient
) {
    constructor() : this(sharedClient)

    /**
     * Executes a bounded GET, retrying transient network errors and HTTP 5xx responses twice.
     * HTTP 429 honors a numeric Retry-After value, clamped to 1–30 seconds.
     */
    suspend fun get(rawUrl: String): CappedResponseBody {
        val initialUrl = parseAddonUrl(AddonUrlNormalizer.normalize(rawUrl))
        var lastError: IOException? = null
        var retryDelayMs = ADDON_RETRY_DELAY_MS

        for (attempt in 0 until ADDON_MAX_ATTEMPTS) {
            if (attempt > 0) delay(retryDelayMs)

            val response = try {
                executeFollowingRedirects(initialUrl)
            } catch (error: CancellationException) {
                throw error
            } catch (error: NonRetryableAddonException) {
                throw error
            } catch (error: IOException) {
                lastError = IOException("Addon request failed.", error)
                retryDelayMs = ADDON_RETRY_DELAY_MS
                if (attempt == ADDON_MAX_ATTEMPTS - 1) throw requireNotNull(lastError)
                continue
            }

            when {
                response.statusCode in 200..299 -> return response.body
                response.statusCode == 429 -> {
                    lastError = IOException("Addon rate limit: HTTP 429.")
                    retryDelayMs = response.retryAfterMs ?: ADDON_RATE_LIMIT_DEFAULT_DELAY_MS
                }
                response.statusCode in 500..599 -> {
                    lastError = IOException("Addon server error: HTTP ${response.statusCode}.")
                    retryDelayMs = ADDON_RETRY_DELAY_MS
                }
                else -> throw IOException("Addon request rejected: HTTP ${response.statusCode}.")
            }

            if (attempt == ADDON_MAX_ATTEMPTS - 1) throw requireNotNull(lastError)
        }

        throw lastError ?: IOException("Addon request failed without a response.")
    }

    private suspend fun executeFollowingRedirects(initialUrl: HttpUrl): NetworkResponse {
        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(ADDON_TIMEOUT_SECONDS)
        var currentUrl = initialUrl
        var redirectsFollowed = 0

        while (true) {
            val response = executeOnce(currentUrl, deadlineNanos)
            if (response.statusCode !in 300..399) return response

            val location = response.location
                ?: throw NonRetryableAddonException("Addon redirect omitted its destination.")
            if (redirectsFollowed >= ADDON_MAX_REDIRECTS) {
                throw NonRetryableAddonException("Addon exceeded the redirect limit.")
            }

            currentUrl = resolveAddonRedirect(currentUrl, location)
            redirectsFollowed += 1
        }
    }

    private suspend fun executeOnce(url: HttpUrl, deadlineNanos: Long): NetworkResponse =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", "CineHub")
                .build()
            val call = client.newCall(request)
            call.timeout().deadlineNanoTime(deadlineNanos)

            continuation.invokeOnCancellation {
                call.cancel()
            }

            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, error: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(error)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            val result = response.use { received ->
                                val responseBody = received.body
                                val body = if (received.code in 200..299 && responseBody != null) {
                                    responseBody.byteStream().use { input ->
                                        CappedResponseBody.read(
                                            input = input,
                                            maxBytes = ADDON_MAX_BODY_BYTES,
                                            contentLength = responseBody.contentLength()
                                        )
                                    }
                                } else {
                                    CappedResponseBody.empty()
                                }

                                NetworkResponse(
                                    statusCode = received.code,
                                    location = received.header("Location"),
                                    retryAfterMs = parseRetryAfter(received.header("Retry-After")),
                                    body = body
                                )
                            }

                            if (continuation.isActive) continuation.resume(result)
                        } catch (error: Exception) {
                            if (continuation.isActive) {
                                val ioError = error as? IOException
                                    ?: IOException("Addon response could not be processed.", error)
                                continuation.resumeWithException(ioError)
                            }
                        }
                    }
                }
            )
        }

    private data class NetworkResponse(
        val statusCode: Int,
        val location: String?,
        val retryAfterMs: Long?,
        val body: CappedResponseBody
    )

    companion object {
        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .callTimeout(ADDON_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .connectTimeout(ADDON_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(ADDON_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(ADDON_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .proxy(Proxy.NO_PROXY)
                .dns(PublicOnlyDns())
                .build()
        }
    }
}

internal fun parseAddonUrl(rawUrl: String): HttpUrl {
    val parsed = rawUrl.trim().toHttpUrlOrNull()
        ?: throw IllegalArgumentException("Invalid addon URL.")

    require(parsed.scheme == "http" || parsed.scheme == "https") {
        "Addon URL must use HTTP or HTTPS."
    }
    require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
        "Addon URL credentials are not permitted."
    }
    require(!isLocalHostname(parsed.host)) {
        "Local addon hosts are not permitted."
    }
    if (isIpLiteral(parsed.host)) {
        val address = try {
            InetAddress.getByName(parsed.host)
        } catch (error: Exception) {
            throw IllegalArgumentException("Addon IP address is invalid.", error)
        }
        require(PublicAddressPolicy.isPublic(address)) {
            "Private or reserved addon IP addresses are not permitted."
        }
    }

    return parsed
}

private fun isIpLiteral(host: String): Boolean =
    host.contains(':') || host.all { it.isDigit() || it == '.' }

internal fun resolveAddonRedirect(currentUrl: HttpUrl, location: String): HttpUrl {
    val redirected = currentUrl.resolve(location)
        ?: throw NonRetryableAddonException("Addon redirect destination is invalid.")

    return try {
        parseAddonUrl(redirected.toString())
    } catch (error: IllegalArgumentException) {
        throw NonRetryableAddonException("Addon redirect destination is not permitted.", error)
    }
}

private fun parseRetryAfter(rawValue: String?): Long? {
    val seconds = rawValue?.trim()?.toLongOrNull() ?: return null
    return seconds.coerceIn(1L, ADDON_RATE_LIMIT_MAX_DELAY_MS / 1_000L) * 1_000L
}

/**
 * Stores a response in a bounded buffer without making a second full-size copy when the request
 * completes. Consumers can parse it through [openStream] and retain the 8 MiB ceiling.
 */
internal class CappedResponseBody private constructor(
    private val storage: ByteArray,
    val size: Int
) {
    fun openStream(): InputStream = ByteArrayInputStream(storage, 0, size)

    companion object {
        private const val INITIAL_BUFFER_BYTES = 8 * 1024

        fun empty(): CappedResponseBody = CappedResponseBody(ByteArray(0), 0)

        fun read(input: InputStream, maxBytes: Int, contentLength: Long): CappedResponseBody {
            require(maxBytes > 0) { "Body limit must be positive." }
            if (contentLength > maxBytes.toLong()) {
                throw BodyTooLargeException("Addon response exceeds the body limit.")
            }

            val buffer = BoundedBodyBuffer(maxBytes)
            val chunk = ByteArray(INITIAL_BUFFER_BYTES)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                if (count == 0) {
                    val singleByte = input.read()
                    if (singleByte < 0) break
                    buffer.append(singleByte.toByte())
                } else {
                    buffer.append(chunk, count)
                }
            }

            return CappedResponseBody(buffer.bytes(), buffer.size)
        }
    }
}

private open class NonRetryableAddonException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

private class BodyTooLargeException(message: String) :
    NonRetryableAddonException(message)

private class BoundedBodyBuffer(
    private val maxBytes: Int
) {
    private var buffer = ByteArray(minOf(8 * 1024, maxBytes))
    var size: Int = 0
        private set

    fun append(byte: Byte) {
        ensureCapacity(1)
        buffer[size] = byte
        size += 1
    }

    fun append(source: ByteArray, length: Int) {
        ensureCapacity(length)
        source.copyInto(
            destination = buffer,
            destinationOffset = size,
            startIndex = 0,
            endIndex = length
        )
        size += length
    }

    fun bytes(): ByteArray = buffer

    private fun ensureCapacity(incomingBytes: Int) {
        if (incomingBytes > maxBytes - size) {
            throw BodyTooLargeException("Addon response exceeds the body limit.")
        }

        val required = size + incomingBytes
        if (required <= buffer.size) return

        val doubled = (buffer.size * 2).coerceAtLeast(1)
        val newCapacity = maxOf(required, minOf(doubled, maxBytes))
        buffer = buffer.copyOf(newCapacity)
    }
}
