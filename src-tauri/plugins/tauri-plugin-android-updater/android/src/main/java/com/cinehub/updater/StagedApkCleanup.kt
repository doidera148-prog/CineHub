package com.cinehub.updater

import java.io.File

/**
 * Removes only APKs staged by this updater before starting another download.
 * The current APK is intentionally retained after ACTION_VIEW so the Android
 * package installer can read the content URI after the app has left the screen.
 */
internal fun cleanupStagedApks(
    directory: File,
    onCleanupFailure: (File) -> Unit,
) {
    directory.listFiles()?.forEach { file ->
        val isUpdaterApk = file.isFile &&
            file.name.startsWith("cinehub-") &&
            (file.name.endsWith(".apk") || file.name.endsWith(".apk.part"))
        if (isUpdaterApk && !file.delete()) {
            onCleanupFailure(file)
        }
    }
}
