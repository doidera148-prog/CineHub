package com.cinehub.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidUpdatePolicyTest {
    @Test
    fun parsesOnlyPublishedBuildTags() {
        assertEquals(780L, AndroidUpdatePolicy.buildNumberFromTag("build-780"))
        assertNull(AndroidUpdatePolicy.buildNumberFromTag("build-latest"))
        assertNull(AndroidUpdatePolicy.buildNumberFromTag("v0.3.0"))
        assertNull(AndroidUpdatePolicy.buildNumberFromTag("build-0"))
    }

    @Test
    fun createsMonotonicVersionCodesAboveLegacySemverCode() {
        assertEquals(2_000_780L, AndroidUpdatePolicy.versionCodeFromTag("build-780"))
        assertTrue(AndroidUpdatePolicy.versionCodeFromTag("build-781")!! >
            AndroidUpdatePolicy.versionCodeFromTag("build-780")!!)
        assertNull(AndroidUpdatePolicy.versionCodeForBuildNumber(Long.MAX_VALUE))
    }

    @Test
    fun choosesFirstSupportedAbiInDevicePreferenceOrder() {
        assertEquals(
            "app-arm64-release.apk",
            AndroidUpdatePolicy.apkNameForSupportedAbis(listOf("arm64-v8a", "armeabi-v7a", "x86_64"))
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
    fun onlyOffersStrictlyNewerBuilds() {
        assertTrue(AndroidUpdatePolicy.isUpdateAvailable(2_000_779L, 2_000_780L))
        assertFalse(AndroidUpdatePolicy.isUpdateAvailable(2_000_780L, 2_000_780L))
        assertFalse(AndroidUpdatePolicy.isUpdateAvailable(2_000_781L, 2_000_780L))
    }
}
