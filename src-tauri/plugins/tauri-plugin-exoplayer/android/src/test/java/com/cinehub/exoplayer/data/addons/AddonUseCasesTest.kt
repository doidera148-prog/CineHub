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

        assertTrue(result.isSuccess)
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

        assertTrue(result.isFailure)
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
    fun removeRejectsBlankManifestIdWithoutCallingStore() = runBlocking {
        val store = FakeAddonStore()

        val result = RemoveAddonUseCase(store)(" ")

        assertTrue(result.isFailure)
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

    private class FakeAddonStore : AddonStore {
        val installed = mutableListOf<InstalledAddon>()
        var installCalled = false
        var removeCalled = false

        override suspend fun loadAndSync(): Result<List<InstalledAddon>> =
            Result.success(installed.toList())

        override suspend fun installAndSync(addon: InstalledAddon): Result<List<InstalledAddon>> {
            installCalled = true
            installed.add(addon)
            return Result.success(installed.toList())
        }

        override suspend fun removeByIdAndSync(
            manifestId: String
        ): Result<List<InstalledAddon>> {
            removeCalled = true
            installed.removeAll { it.manifest.id == manifestId }
            return Result.success(installed.toList())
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
