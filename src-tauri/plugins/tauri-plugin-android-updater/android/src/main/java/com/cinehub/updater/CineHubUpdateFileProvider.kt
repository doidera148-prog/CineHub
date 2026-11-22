package com.cinehub.updater

import androidx.core.content.FileProvider

/**
 * Dedicated, non-exported provider for the one-time handoff of a verified update APK.
 */
class CineHubUpdateFileProvider : FileProvider()
