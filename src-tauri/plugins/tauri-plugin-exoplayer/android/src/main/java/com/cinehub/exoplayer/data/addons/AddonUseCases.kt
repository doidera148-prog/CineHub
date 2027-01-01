package com.cinehub.exoplayer.data.addons

import kotlinx.coroutines.CancellationException

/** Installs an addon only after canonical URL validation and manifest retrieval succeed. */
internal class InstallAddonUseCase(
    private val manifestDataSource: AddonManifestDataSource,
    private val addonStore: AddonStore
) {
    suspend operator fun invoke(rawUrl: String): Result<List<InstalledAddon>> {
        return try {
            val canonicalUrl = manifestDataSource.normalizeTransportUrl(rawUrl)
            val manifest = manifestDataSource.fetchManifest(canonicalUrl)
            addonStore.installAndSync(InstalledAddon(canonicalUrl, manifest))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            Result.failure(error)
        }
    }
}

/** Removes by stable manifest ID, then publishes the resulting complete snapshot to Rust. */
internal class RemoveAddonUseCase(
    private val addonStore: AddonStore
) {
    suspend operator fun invoke(manifestId: String): Result<List<InstalledAddon>> {
        return try {
            require(manifestId.isNotBlank()) { "ID do addon é obrigatório." }
            addonStore.removeByIdAndSync(manifestId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            Result.failure(error)
        }
    }
}

/** Loads persisted addons and confirms Rust has the matching in-memory catalog snapshot. */
internal class LoadAddonsUseCase(
    private val addonStore: AddonStore
) {
    suspend operator fun invoke(): Result<List<InstalledAddon>> = addonStore.loadAndSync()
}
