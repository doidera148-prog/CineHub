package com.cinehub.exoplayer.data.addons

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonSnapshotSynchronizerTest {
    @Test
    fun initialLoadPublishesDurableSnapshot() {
        val directory = Files.createTempDirectory("cinehub-addon-sync-startup").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val published = mutableListOf<String>()
            val synchronizer = AddonSnapshotSynchronizer(
                repository,
                AddonSnapshotPublisher { published.add(it) }
            )

            val result = synchronizer.loadAndSync()

            assertTrue(result is AddonOperationResult.Synchronized)
            assertEquals(1, published.size)
            assertEquals("[]", published.single())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun ambiguousPublicationIsReconciledBeforeNextMutation() {
        val directory = Files.createTempDirectory("cinehub-addon-sync-ambiguous").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val addon = sampleAddon()
            val published = mutableListOf<String>()
            var failAfterApplying = false
            val synchronizer = AddonSnapshotSynchronizer(
                repository,
                AddonSnapshotPublisher { snapshot ->
                    published.add(snapshot)
                    if (failAfterApplying) {
                        failAfterApplying = false
                        throw IllegalStateException("simulated lost JNI acknowledgement")
                    }
                }
            )
            assertTrue(synchronizer.loadAndSync() is AddonOperationResult.Synchronized)
            published.clear()
            failAfterApplying = true

            val install = synchronizer.installAndSync(addon)
            assertTrue(install is AddonOperationResult.DurableStateSyncPending)
            assertEquals(listOf(addon), repository.load())

            val remove = synchronizer.removeByIdAndSync(addon.manifest.id)

            assertTrue(remove is AddonOperationResult.Synchronized)
            assertTrue((remove as AddonOperationResult.Synchronized).value.isEmpty())
            assertEquals(3, published.size)
            assertEquals(published[0], published[1])
            assertEquals("[]", published[2])
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun failedPublicationIsRetriedBeforeFollowingMutation() {
        val directory = Files.createTempDirectory("cinehub-addon-sync-retry").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val addon = sampleAddon()
            val published = mutableListOf<String>()
            var failBeforeApplying = false
            val synchronizer = AddonSnapshotSynchronizer(
                repository,
                AddonSnapshotPublisher { snapshot ->
                    if (failBeforeApplying) {
                        failBeforeApplying = false
                        throw IllegalStateException("simulated JNI failure")
                    }
                    published.add(snapshot)
                }
            )
            assertTrue(synchronizer.loadAndSync() is AddonOperationResult.Synchronized)
            published.clear()
            failBeforeApplying = true

            assertTrue(synchronizer.installAndSync(addon) is AddonOperationResult.DurableStateSyncPending)
            assertEquals(listOf(addon), repository.load())

            val remove = synchronizer.removeByIdAndSync(addon.manifest.id)

            assertTrue(remove is AddonOperationResult.Synchronized)
            assertEquals(2, published.size)
            assertTrue(published.first().contains("community.example"))
            assertEquals("[]", published.last())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun cancellationPropagatesAndNextMutationReconcilesFirst() {
        val directory = Files.createTempDirectory("cinehub-addon-sync-cancellation").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val addon = sampleAddon()
            val published = mutableListOf<String>()
            var cancelFirstPublication = true
            val synchronizer = AddonSnapshotSynchronizer(
                repository,
                AddonSnapshotPublisher { snapshot ->
                    published.add(snapshot)
                    if (cancelFirstPublication) {
                        cancelFirstPublication = false
                        throw CancellationException("simulated cancellation")
                    }
                }
            )

            try {
                synchronizer.loadAndSync()
                throw AssertionError("Cancellation must propagate.")
            } catch (_: CancellationException) {
                assertTrue(repository.load().isEmpty())
            }

            val result = synchronizer.installAndSync(addon)

            assertTrue(result is AddonOperationResult.Synchronized)
            assertEquals(3, published.size)
            assertEquals("[]", published[1])
            assertTrue(published[2].contains("community.example"))
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun sampleAddon(): InstalledAddon = InstalledAddon(
        transportUrl = "https://addon.example/manifest.json",
        manifest = AddonManifest(
            id = "community.example",
            version = "1.0.0",
            name = "Example",
            description = null,
            logo = null,
            types = listOf("movie"),
            idPrefixes = listOf("tt"),
            resources = listOf(
                AddonResource.Name("catalog"),
                AddonResource.Detailed("meta", listOf("movie"), null)
            ),
            catalogs = emptyList()
        )
    )
}
