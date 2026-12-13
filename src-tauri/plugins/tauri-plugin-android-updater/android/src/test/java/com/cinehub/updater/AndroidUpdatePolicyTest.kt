package com.cinehub.updater

import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidUpdatePolicyTest {
    @Test
    fun parsesOnlyPublishedBuildTags() {
        assertEquals(780L, AndroidUpdatePolicy.buildNumberFromTag("build-780"))
        assertEquals(781L, AndroidUpdatePolicy.buildNumberFromTag("beta-build-781"))
        assertNull(AndroidUpdatePolicy.buildNumberFromTag("build-latest"))
        assertNull(AndroidUpdatePolicy.buildNumberFromTag("v0.3.0"))
        assertNull(AndroidUpdatePolicy.buildNumberFromTag("build-0"))
    }

    @Test
    fun createsMonotonicVersionCodesAboveLegacySemverCode() {
        assertEquals(2_000_780L, AndroidUpdatePolicy.versionCodeFromTag("build-780"))
        assertTrue(
            AndroidUpdatePolicy.versionCodeFromTag("build-781")!! >
                AndroidUpdatePolicy.versionCodeFromTag("build-780")!!
        )
        assertNull(AndroidUpdatePolicy.versionCodeForBuildNumber(Long.MAX_VALUE))
    }

    @Test
    fun separatesStableAndBetaReleaseTags() {
        assertTrue(AndroidUpdatePolicy.isTagForChannel("build-780", "stable"))
        assertFalse(AndroidUpdatePolicy.isTagForChannel("beta-build-781", "stable"))
        assertTrue(AndroidUpdatePolicy.isTagForChannel("beta-build-781", "beta"))
        assertFalse(AndroidUpdatePolicy.isTagForChannel("build-780", "beta"))
        assertFalse(AndroidUpdatePolicy.isTagForChannel("build-780", "unknown"))
    }

    @Test
    fun choosesFirstSupportedAbiInDevicePreferenceOrder() {
        assertEquals(
            "app-arm64-release.apk",
            AndroidUpdatePolicy.apkNameForSupportedAbis(
                listOf("arm64-v8a", "armeabi-v7a", "x86_64")
            )
        )
        assertEquals(
            "app-x86_64-release.apk",
            AndroidUpdatePolicy.apkNameForSupportedAbis(listOf("mips", "x86_64", "x86"))
        )
        assertNull(AndroidUpdatePolicy.apkNameForSupportedAbis(listOf("riscv64")))
    }

    @Test
    fun acceptsOnlySha256Digests() {
        val digest = "a".repeat(64)
        assertEquals(digest, AndroidUpdatePolicy.normalizeSha256("sha256:$digest"))
        assertEquals(digest, AndroidUpdatePolicy.normalizeSha256(digest.uppercase()))
        assertNull(AndroidUpdatePolicy.normalizeSha256("sha1:$digest"))
        assertNull(AndroidUpdatePolicy.normalizeSha256("sha256:abc"))
    }

    @Test
    fun acceptsOnlyTheInstalledSignerCertificateSetRegardlessOfOrder() {
        val firstCertificate = byteArrayOf(0x30, 0x01, 0x02)
        val secondCertificate = byteArrayOf(0x30, 0x03, 0x04)

        assertTrue(
            AndroidUpdatePolicy.hasSameSignerCertificates(
                listOf(firstCertificate, secondCertificate),
                listOf(secondCertificate.copyOf(), firstCertificate.copyOf())
            )
        )
    }

    @Test
    fun exposesStableSha256FingerprintsForSignerDiagnostics() {
        val certificate = byteArrayOf(0x30, 0x01, 0x02)
        val fingerprints = AndroidUpdatePolicy.signerCertificateFingerprints(listOf(certificate))

        assertEquals(1, fingerprints.size)
        assertTrue(fingerprints.single().matches(Regex("^[a-f0-9]{64}$")))
        assertEquals(
            fingerprints,
            AndroidUpdatePolicy.signerCertificateFingerprints(listOf(certificate.copyOf()))
        )
    }

    @Test
    fun rejectsMissingOrDifferentSignerCertificates() {
        val installedCertificate = byteArrayOf(0x30, 0x01, 0x02)
        val differentCertificate = byteArrayOf(0x30, 0x01, 0x03)

        assertFalse(
            AndroidUpdatePolicy.hasSameSignerCertificates(
                listOf(installedCertificate),
                listOf(differentCertificate)
            )
        )
        assertFalse(
            AndroidUpdatePolicy.hasSameSignerCertificates(
                emptyList(),
                listOf(installedCertificate)
            )
        )
        assertFalse(
            AndroidUpdatePolicy.hasSameSignerCertificates(
                listOf(installedCertificate),
                emptyList()
            )
        )
    }

    @Test
    fun classifiesUpdaterNetworkFailuresWithoutLeakingMessages() {
        assertEquals(
            "SocketTimeoutException",
            AndroidUpdatePolicy.updaterErrorType(SocketTimeoutException("private host"))
        )
        assertEquals(
            "ConnectTimeoutException",
            AndroidUpdatePolicy.updaterErrorType(
                UpdaterNetworkTimeoutException(
                    "ConnectTimeoutException",
                    SocketTimeoutException("private host")
                )
            )
        )
        assertEquals(
            "ResponseTimeoutException",
            AndroidUpdatePolicy.updaterErrorType(
                UpdaterNetworkTimeoutException(
                    "ResponseTimeoutException",
                    SocketTimeoutException("private host")
                )
            )
        )
        assertEquals(
            "ReadTimeoutException",
            AndroidUpdatePolicy.updaterErrorType(
                UpdaterNetworkTimeoutException(
                    "ReadTimeoutException",
                    SocketTimeoutException("private host")
                )
            )
        )
        assertEquals(
            "UnknownHostException",
            AndroidUpdatePolicy.updaterErrorType(UnknownHostException("private host"))
        )
        assertEquals(
            "ConnectException",
            AndroidUpdatePolicy.updaterErrorType(ConnectException("private host"))
        )
        assertEquals(
            "SSLException",
            AndroidUpdatePolicy.updaterErrorType(SSLException("certificate detail"))
        )
        assertEquals(
            "IOException",
            AndroidUpdatePolicy.updaterErrorType(IOException("generic failure"))
        )
        assertEquals(
            "GitHubRateLimitException",
            AndroidUpdatePolicy.updaterErrorType(UpdaterHttpException(403, true))
        )
        assertEquals(
            "GitHubRateLimitException",
            AndroidUpdatePolicy.updaterErrorType(UpdaterHttpException(429, true))
        )
        assertEquals(
            "Http4xxException",
            AndroidUpdatePolicy.updaterErrorType(UpdaterHttpException(404, false))
        )
        assertEquals(
            "Http5xxException",
            AndroidUpdatePolicy.updaterErrorType(UpdaterHttpException(503, false))
        )
        assertEquals(
            "InvalidReleaseResponseException",
            AndroidUpdatePolicy.updaterErrorType(
                InvalidReleaseResponseException(org.json.JSONException("private response body"))
            )
        )
        assertEquals(
            "SocketTimeoutException",
            AndroidUpdatePolicy.updaterErrorType(
                IOException("wrapper", SocketTimeoutException("private host"))
            )
        )
        assertEquals(
            "IllegalStateException",
            AndroidUpdatePolicy.updaterErrorType(IllegalStateException("unexpected"))
        )
    }

    @Test
    fun retriesOnlyTransientGithubAndNetworkFailuresWithBoundedBackoff() {
        assertEquals(1_000L, AndroidUpdatePolicy.retryDelayMs(SocketTimeoutException(), 1))
        assertEquals(3_000L, AndroidUpdatePolicy.retryDelayMs(ConnectException(), 2))
        assertEquals(1_000L, AndroidUpdatePolicy.retryDelayMs(UpdaterHttpException(503, false), 1))
        assertEquals(5_000L, AndroidUpdatePolicy.retryDelayMs(UpdaterHttpException(429, true), 1))
        assertEquals(
            8_000L,
            AndroidUpdatePolicy.retryDelayMs(UpdaterHttpException(403, true, 8_000L), 1)
        )
        assertNull(AndroidUpdatePolicy.retryDelayMs(UpdaterHttpException(403, true, 45_000L), 1))
        assertNull(AndroidUpdatePolicy.retryDelayMs(UpdaterHttpException(404, false), 1))
        assertNull(AndroidUpdatePolicy.retryDelayMs(SSLException("certificate"), 1))
        assertNull(AndroidUpdatePolicy.retryDelayMs(SocketTimeoutException(), 3))
    }

    @Test
    fun parsesGithubRetryAfterAndRateLimitResetWithoutOverflowingTypicalValues() {
        assertEquals(5_000L, AndroidUpdatePolicy.retryAfterDelayMs("5", null, 100L))
        assertEquals(10_000L, AndroidUpdatePolicy.retryAfterDelayMs(null, "110", 100L))
        assertEquals(0L, AndroidUpdatePolicy.retryAfterDelayMs(null, "90", 100L))
        assertEquals(
            86_400_000L,
            AndroidUpdatePolicy.retryAfterDelayMs("999999999999999999", null, 100L)
        )
        assertNull(AndroidUpdatePolicy.retryAfterDelayMs(null, null, 100L))
        assertNull(AndroidUpdatePolicy.retryAfterDelayMs("invalid", "invalid", 100L))
    }

    @Test
    fun downloadProgressIsBoundedAndRequiresKnownTotalSize() {
        assertNull(AndroidUpdatePolicy.downloadProgressPercent(0L, 0L))
        assertNull(AndroidUpdatePolicy.downloadProgressPercent(100L, -1L))
        assertEquals(0, AndroidUpdatePolicy.downloadProgressPercent(0L, 1_000L))
        assertEquals(25, AndroidUpdatePolicy.downloadProgressPercent(250L, 1_000L))
        assertEquals(100, AndroidUpdatePolicy.downloadProgressPercent(1_000L, 1_000L))
        assertEquals(100, AndroidUpdatePolicy.downloadProgressPercent(2_000L, 1_000L))
        assertEquals(0, AndroidUpdatePolicy.downloadProgressPercent(-100L, 1_000L))
    }

    @Test
    fun onlyOffersStrictlyNewerBuilds() {
        assertTrue(AndroidUpdatePolicy.isUpdateAvailable(2_000_779L, 2_000_780L))
        assertFalse(AndroidUpdatePolicy.isUpdateAvailable(2_000_780L, 2_000_780L))
        assertFalse(AndroidUpdatePolicy.isUpdateAvailable(2_000_781L, 2_000_780L))
    }

    @Test
    fun updateNotificationsAreDeduplicatedByChannelVersion() {
        assertTrue(AndroidUpdatePolicy.shouldNotifyUpdate(2_000_779L, 2_000_780L, 0L))
        assertFalse(AndroidUpdatePolicy.shouldNotifyUpdate(2_000_779L, 2_000_780L, 2_000_780L))
        assertFalse(AndroidUpdatePolicy.shouldNotifyUpdate(2_000_780L, 2_000_780L, 0L))
        assertFalse(AndroidUpdatePolicy.shouldNotifyUpdate(2_000_781L, 2_000_780L, 0L))
        assertTrue(AndroidUpdatePolicy.shouldNotifyUpdate(2_000_780L, 2_000_781L, 2_000_780L))
    }

    @Test
    fun deletesStagedApkAfterInstallerSessionIsCommitted() {
        val apk = File.createTempFile("cinehub-staged-", ".apk")
        var cleanupWarningCalled = false

        val result = withStagedApk(
            apk,
            { stagedApk ->
                assertTrue(stagedApk.exists())
                "committed"
            },
            { cleanupWarningCalled = true }
        )

        assertEquals("committed", result)
        assertFalse(apk.exists())
        assertFalse(cleanupWarningCalled)
    }

    @Test
    fun deletesStagedApkWhenInstallerCommitFails() {
        val apk = File.createTempFile("cinehub-staged-", ".apk")
        var failure: IllegalStateException? = null

        try {
            withStagedApk(
                apk,
                { throw IllegalStateException("commit failed") },
                { }
            )
        } catch (error: IllegalStateException) {
            failure = error
        }

        assertEquals("commit failed", failure?.message)
        assertFalse(apk.exists())
    }
}
