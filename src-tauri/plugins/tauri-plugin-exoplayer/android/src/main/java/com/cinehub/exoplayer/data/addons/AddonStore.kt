package com.cinehub.exoplayer.data.addons

/** Single-writer boundary for durable Android addon state and Rust snapshot publication. */
internal interface AddonStore {
    suspend fun loadAndSync(): AddonOperationResult<List<InstalledAddon>>
    suspend fun installAndSync(addon: InstalledAddon): AddonOperationResult<List<InstalledAddon>>
    suspend fun removeByIdAndSync(manifestId: String): AddonOperationResult<List<InstalledAddon>>
}
