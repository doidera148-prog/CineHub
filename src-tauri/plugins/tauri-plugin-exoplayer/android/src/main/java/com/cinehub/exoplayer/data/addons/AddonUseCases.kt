package com.cinehub.exoplayer.data.addons

import kotlinx.coroutines.CancellationException

/** Installs only after canonical URL validation and manifest retrieval succeed. */
internal class InstallAddonUseCase(
    private val manifestDataSource: AddonManifestSource,
    private val addonStore: AddonStore
) {
    suspend operator fun invoke(rawUrl: String): AddonOperationResult<List<InstalledAddon>> =
        try {
            val canonicalUrl = manifestDataSource.normalizeTransportUrl(rawUrl)
            val manifest = manifestDataSource.fetchManifest(canonicalUrl)
            addonStore.installAndSync(InstalledAddon(canonicalUrl, manifest))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AddonOperationResult.Failed(error)
        } catch (error: LinkageError) {
            AddonOperationResult.Failed(error)
        }
}

internal class RemoveAddonUseCase(private val addonStore: AddonStore) {
    suspend operator fun invoke(manifestId: String): AddonOperationResult<List<InstalledAddon>> =
        try {
            require(manifestId.isNotBlank()) { "ID do addon é obrigatório." }
            addonStore.removeByIdAndSync(manifestId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AddonOperationResult.Failed(error)
        } catch (error: LinkageError) {
            AddonOperationResult.Failed(error)
        }
}

internal class LoadAddonsUseCase(private val addonStore: AddonStore) {
    suspend operator fun invoke(): AddonOperationResult<List<InstalledAddon>> =
        try {
            addonStore.loadAndSync()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AddonOperationResult.Failed(error)
        } catch (error: LinkageError) {
            AddonOperationResult.Failed(error)
        }
}
