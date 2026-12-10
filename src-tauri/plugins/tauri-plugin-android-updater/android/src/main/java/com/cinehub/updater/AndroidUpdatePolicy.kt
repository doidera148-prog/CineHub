package com.cinehub.updater

import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal class UpdaterNetworkTimeoutException(
    val diagnosticType: String,
    cause: Throwable,
) : IOException("Updater network timeout", cause)

internal class UpdaterHttpException(
    val statusCode: Int,
    val rateLimited: Boolean,
    val retryAfterMs: Long? = null,
) : IOException("Updater HTTP response")

internal class InvalidReleaseResponseException(cause: Throwable) :
    IOException("Invalid release metadata", cause)

internal object AndroidUpdatePolicy {
    const val VERSION_CODE_BASE = 2_000_000L
    const val MAX_VERSION_CODE = 2_100_000_000L
    private val BUILD_TAG = Regex("^(?:build-|beta-build-)([0-9]+)$")
    private val SHA256 = Regex("^[a-fA-F0-9]{64}$")

    fun buildNumberFromTag(tag: String): Long? {
        val match = BUILD_TAG.matchEntire(tag) ?: return null
        return match.groupValues[1].toLongOrNull()?.takeIf { it > 0L }
    }

    fun versionCodeForBuildNumber(buildNumber: Long): Long? {
        if (buildNumber <= 0L) return null
        val result = VERSION_CODE_BASE + buildNumber
        return result.takeIf { it in 1L..MAX_VERSION_CODE }
    }

    fun versionCodeFromTag(tag: String): Long? =
        buildNumberFromTag(tag)?.let(::versionCodeForBuildNumber)

    fun isTagForChannel(tag: String, channel: String): Boolean = when (channel) {
        "stable" -> tag.startsWith("build-") && !tag.startsWith("beta-")
        "beta" -> tag.startsWith("beta-build-")
        else -> false
    }

    fun apkNameForAbi(abi: String): String? = when (abi) {
        "arm64-v8a" -> "app-arm64-release.apk"
        "armeabi-v7a" -> "app-arm-release.apk"
        "x86" -> "app-x86-release.apk"
        "x86_64" -> "app-x86_64-release.apk"
        else -> null
    }

    fun apkNameForSupportedAbis(abis: List<String>): String? {
        for (abi in abis) {
            val name = apkNameForAbi(abi)
            if (name != null) return name
        }
        return null
    }

    fun normalizeSha256(raw: String): String? {
        val value = raw.trim().removePrefix("sha256:").lowercase()
        return value.takeIf { SHA256.matches(it) }
    }

    fun isUpdateAvailable(currentVersionCode: Long, latestVersionCode: Long): Boolean =
        latestVersionCode > currentVersionCode

    /** Returns null until the server provides a positive total byte count. */
    fun downloadProgressPercent(downloadedBytes: Long, totalBytes: Long): Int? {
        if (totalBytes <= 0L) return null
        val boundedBytes = downloadedBytes.coerceIn(0L, totalBytes)
        return ((boundedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
            .toInt()
            .coerceIn(0, 100)
    }

    fun retryAfterDelayMs(
        retryAfterHeader: String?,
        rateLimitResetHeader: String?,
        nowEpochSeconds: Long,
    ): Long? {
        val retryAfterSeconds = retryAfterHeader?.trim()?.toLongOrNull()
        if (retryAfterSeconds != null) {
            return retryAfterSeconds.coerceIn(0L, MAX_RETRY_AFTER_SECONDS) * 1_000L
        }
        val resetEpochSeconds = rateLimitResetHeader?.trim()?.toLongOrNull() ?: return null
        val delaySeconds = if (resetEpochSeconds <= nowEpochSeconds) {
            0L
        } else {
            (resetEpochSeconds - nowEpochSeconds).coerceAtMost(MAX_RETRY_AFTER_SECONDS)
        }
        return delaySeconds * 1_000L
    }

    /** Returns a bounded delay for at most two retries of transient network failures. */
    fun retryDelayMs(error: Throwable, retryNumber: Int): Long? {
        if (retryNumber !in 1..2) return null
        var current: Throwable? = error
        repeat(8) {
            val cause = current ?: return null
            when (cause) {
                is UpdaterHttpException -> {
                    if (cause.rateLimited) {
                        val serverDelay = cause.retryAfterMs ?: RATE_LIMIT_RETRY_DELAY_MS
                        return serverDelay.takeIf { it in 0..MAX_SERVER_RETRY_DELAY_MS }
                            ?.coerceAtLeast(MIN_RETRY_DELAY_MS)
                    }
                    if (cause.statusCode in 500..599) return transientBackoffMs(retryNumber)
                    return null
                }
                is UpdaterNetworkTimeoutException,
                is SocketTimeoutException,
                is UnknownHostException,
                is ConnectException -> return transientBackoffMs(retryNumber)
            }
            current = cause.cause?.takeIf { it !== cause }
        }
        return null
    }

    private fun transientBackoffMs(retryNumber: Int): Long = when (retryNumber) {
        1 -> 1_000L
        else -> 3_000L
    }

    private const val MIN_RETRY_DELAY_MS = 1_000L
    private const val RATE_LIMIT_RETRY_DELAY_MS = 5_000L
    private const val MAX_SERVER_RETRY_DELAY_MS = 30_000L
    private const val MAX_RETRY_AFTER_SECONDS = 86_400L

    fun shouldNotifyUpdate(
        currentVersionCode: Long,
        latestVersionCode: Long,
        lastNotifiedVersionCode: Long,
    ): Boolean =
        isUpdateAvailable(currentVersionCode, latestVersionCode) &&
            latestVersionCode > lastNotifiedVersionCode

    /**
     * Compares the exact set of APK signer certificates by their SHA-256 fingerprints.
     * An empty or unavailable signer set is never trusted.
     */
    fun hasSameSignerCertificates(
        installedCertificates: Collection<ByteArray>,
        downloadedCertificates: Collection<ByteArray>,
    ): Boolean {
        if (installedCertificates.isEmpty() || downloadedCertificates.isEmpty()) return false
        return signerCertificateFingerprints(installedCertificates) ==
            signerCertificateFingerprints(downloadedCertificates)
    }

    /** Returns stable SHA-256 fingerprints for diagnostics; never use empty sets as trusted. */
    fun signerCertificateFingerprints(certificates: Collection<ByteArray>): Set<String> =
        certificates.map { certificate ->
            MessageDigest.getInstance("SHA-256")
                .digest(certificate)
                .joinToString("") { byte -> (byte.toInt() and 0xff).toString(16).padStart(2, '0') }
        }.toSortedSet()

    /** Classifies network failures without exporting exception messages or URLs. */
    fun updaterErrorType(error: Throwable): String {
        var current: Throwable? = error
        repeat(8) {
            val cause = current ?: return "unknown"
            when (cause) {
                is UpdaterNetworkTimeoutException -> return cause.diagnosticType
                is UpdaterHttpException -> return when {
                    cause.rateLimited -> "GitHubRateLimitException"
                    cause.statusCode in 400..499 -> "Http4xxException"
                    cause.statusCode in 500..599 -> "Http5xxException"
                    else -> "IOException"
                }
                is InvalidReleaseResponseException -> return "InvalidReleaseResponseException"
                is SocketTimeoutException -> return "SocketTimeoutException"
                is InterruptedIOException -> return "InterruptedIOException"
                is UnknownHostException -> return "UnknownHostException"
                is ConnectException -> return "ConnectException"
                is SSLException -> return "SSLException"
                is SecurityException -> return "SecurityException"
                is IllegalArgumentException -> return "IllegalArgumentException"
                is IllegalStateException -> return "IllegalStateException"
                is IOException -> if (cause.cause == null) return "IOException"
            }
            current = cause.cause?.takeIf { it !== cause }
        }
        return "unknown"
    }

}
