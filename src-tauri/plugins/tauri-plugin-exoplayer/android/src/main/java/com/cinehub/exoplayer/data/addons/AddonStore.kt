package com.cinehub.exoplayer.data.addons

/** Single-writer boundary for Android addon persistence and native catalog snapshot publication. */
internal interface AddonStore {
    suspend fun loadAndSync(): Result<List<InstalledAddon>>

    suspend fun installAndSync(addon: InstalledAddon): Result<List<InstalledAddon>>

    suspend fun removeByIdAndSync(manifestId: String): Result<List<InstalledAddon>>
}
