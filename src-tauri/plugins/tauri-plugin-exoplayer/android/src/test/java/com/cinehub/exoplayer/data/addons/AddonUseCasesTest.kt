package com.cinehub.exoplayer.data.addons

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonUseCasesTest {
    @Test
    fun installNormalizesBeforeFetchingAndPersistsOnlyFetchedManifest() = runBlocking {
        val manifest = sampleManifest()
        val source = FakeManifestSource(manifest)
        val store = FakeAddonStore()
        val useCase = InstallAddonUseCase(source, store)

        val result = useCase("stremio://addon.example")

        assertTrue(result is AddonOperationResult.Synchronized)
        assertEquals("https://addon.example/manifest.json", source.fetchedUrl)
        assertEquals(
            InstalledAddon("https://addon.example/manifest.json", manifest),
            store.installed.single()
        )
    }

    @Test
    fun failedManifestFetchDoesNotMutateAddonStore() = runBlocking {
        val store = FakeAddonStore()
        val source = FakeManifestSource(sampleManifest(), fetchError = IllegalStateException("offline"))

        val result = InstallAddonUseCase(source, store)("https://addon.example/manifest.json")

        assertTrue(result is AddonOperationResult.Failed)
        assertTrue(store.installed.isEmpty())
    }

    @Test
    fun cancellationIsNotConvertedIntoAResult() = runBlocking {
        val store = FakeAddonStore()
        val source = FakeManifestSource(
            sampleManifest(),
            fetchError = CancellationException("cancelled")
        )

        try {
            InstallAddonUseCase(source, store)("https://addon.example/manifest.json")
            throw AssertionError("Cancellation must propagate.")
        } catch (_: CancellationException) {
            assertFalse(store.installCalled)
        }
    }

    @Test
    fun loadConvertsUnexpectedStoreFailureIntoFailedResult() = runBlocking {
        val store = FakeAddonStore(loadError = IllegalStateException("disk unavailable"))

        val result = LoadAddonsUseCase(store)()

        assertTrue(result is AddonOperationResult.Failed)
        assertEquals("disk unavailable", (result as AddonOperationResult.Failed).cause.message)
    }

    @Test
    fun loadPropagatesCancellation() = runBlocking {
        val store = FakeAddonStore(loadError = CancellationException("cancelled"))

        try {
            LoadAddonsUseCase(store)()
            throw AssertionError("Cancellation must propagate.")
        } catch (_: CancellationException) {
            assertTrue(true)
        }
    }

    @Test
    fun removeRejectsBlankManifestIdWithoutCallingStore() = runBlocking {
        val store = FakeAddonStore()

        val result = RemoveAddonUseCase(store)(" ")

        assertTrue(result is AddonOperationResult.Failed)
        assertFalse(store.removeCalled)
    }

    private class FakeManifestSource(
        private val manifest: AddonManifest,
        private val fetchError: Exception? = null
    ) : AddonManifestSource {
        var fetchedUrl: String? = null

        override fun normalizeTransportUrl(rawUrl: String): String =
            "https://addon.example/manifest.json"

        override suspend fun fetchManifest(canonicalTransportUrl: String): AddonManifest {
            fetchedUrl = canonicalTransportUrl
            fetchError?.let { throw it }
            return manifest
        }
    }

    private class FakeAddonStore(
        private val loadError: Exception? = null
    ) : AddonStore {
        val installed = mutableListOf<InstalledAddon>()
        var installCalled = false
        var removeCalled = false

        override suspend fun loadAndSync(): AddonOperationResult<List<InstalledAddon>> {
            loadError?.let { throw it }
            return AddonOperationResult.Synchronized(installed.toList())
        }

        override suspend fun installAndSync(addon: InstalledAddon): AddonOperationResult<List<InstalledAddon>> {
            installCalled = true
            installed.add(addon)
            return AddonOperationResult.Synchronized(installed.toList())
        }

        override suspend fun removeByIdAndSync(
            manifestId: String
        ): AddonOperationResult<List<InstalledAddon>> {
            removeCalled = true
            installed.removeAll { it.manifest.id == manifestId }
            return AddonOperationResult.Synchronized(installed.toList())
        }
    }

    private fun sampleManifest() = AddonManifest(
        id = "community.example",
        version = "1.0.0",
        name = "Example",
        description = null,
        logo = null,
        types = listOf("movie"),
        idPrefixes = null,
        resources = listOf(AddonResource.Name("catalog")),
        catalogs = emptyList()
    )
}
