package com.cinehub.updater

internal object AndroidUpdatePolicy {
    const val VERSION_CODE_BASE = 2_000_000L
    const val MAX_VERSION_CODE = 2_100_000_000L
    private val BUILD_TAG = Regex("^build-([0-9]+)$")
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
}
