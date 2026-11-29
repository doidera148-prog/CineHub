package com.cinehub.updater

import java.io.File

/**
 * Keeps the verified APK only until PackageInstaller has copied it into its session.
 * Cleanup also runs when preparing or committing the installer session fails.
 */
internal inline fun <T> withStagedApk(
    apk: File,
    install: (File) -> T,
    onCleanupFailure: () -> Unit,
): T {
    try {
        return install(apk)
    } finally {
        if (apk.exists() && !apk.delete()) {
            onCleanupFailure()
        }
    }
}
