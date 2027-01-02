package com.cinehub.exoplayer.data.addons

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonsRepositoryTest {
    @Test
    fun missingStoreLoadsAsEmpty() {
        val directory = Files.createTempDirectory("cinehub-addons-missing").toFile()
        try {
            assertTrue(AddonsRepository(File(directory, "addons.json")).load().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun roundTripPreservesRustJsonContract() {
        val directory = Files.createTempDirectory("cinehub-addons-roundtrip").toFile()
        try {
            val file = File(directory, "addons.json")
            val addon = sampleAddon().copy(
                manifest = sampleAddon().manifest.copy(
                    catalogs = listOf(
                        AddonCatalog(
                            type = "movie",
                            id = "popular",
                            name = "Popular",
                            extra = listOf(
                                AddonExtra("genre", false, listOf("Drama"))
                            )
                        )
                    )
                )
            )
            val repository = AddonsRepository(file)

            repository.install(addon)

            val root = Json.parseToJsonElement(file.readText()).jsonArray.single().jsonObject
            assertEquals(addon.transportUrl, root["transport_url"]?.jsonPrimitive?.content)
            val manifest = root["manifest"]!!.jsonObject
            assertEquals("tt", manifest["idPrefixes"]!!.jsonArray.single().jsonPrimitive.content)
            val catalog = manifest["catalogs"]!!.jsonArray.single().jsonObject
            assertEquals("movie", catalog["type"]!!.jsonPrimitive.content)
            val extra = catalog["extra"]!!.jsonArray.single().jsonObject
            assertEquals(false, extra["isRequired"]!!.jsonPrimitive.content.toBoolean())
            assertFalse(
                "Rust's persisted ExtraDef must not gain an options field",
                "options" in extra
            )

            val persistedAddon = addon.copy(
                manifest = addon.manifest.copy(
                    catalogs = addon.manifest.catalogs.map { catalog ->
                        catalog.copy(
                            extra = catalog.extra.map { extra -> extra.copy(options = emptyList()) }
                        )
                    }
                )
            )
            assertEquals(listOf(persistedAddon), repository.load())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun snapshotJsonMatchesThePersistedRustContract() {
        val directory = Files.createTempDirectory("cinehub-addons-snapshot").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val addon = sampleAddon()
            repository.install(addon)

            val persisted = Json.parseToJsonElement(
                File(directory, "addons.json").readText()
            )
            val snapshot = Json.parseToJsonElement(repository.snapshotJson())

            assertEquals(persisted, snapshot)
            assertEquals(1, snapshot.jsonArray.size)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun installingSameUrlReplacesExistingAddon() {
        val directory = Files.createTempDirectory("cinehub-addons-replace").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val first = sampleAddon()
            val replacement = first.copy(manifest = first.manifest.copy(name = "Updated"))

            repository.install(first)
            assertEquals(listOf(replacement), repository.install(replacement))
            assertEquals("Updated", repository.load().single().manifest.name)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun duplicateManifestIdAtDifferentUrlIsRejected() {
        val directory = Files.createTempDirectory("cinehub-addons-duplicate").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val first = sampleAddon()
            val duplicate = first.copy(transportUrl = "https://other.example/manifest.json")

            repository.install(first)
            try {
                repository.install(duplicate)
                throw AssertionError("Duplicate manifest ID should be rejected.")
            } catch (_: IllegalStateException) {
                assertEquals(listOf(first), repository.load())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun removeSupportsTransportUrlAndManifestId() {
        val directory = Files.createTempDirectory("cinehub-addons-remove").toFile()
        try {
            val repository = AddonsRepository(File(directory, "addons.json"))
            val first = sampleAddon()
            val second = first.copy(
                transportUrl = "https://second.example/manifest.json",
                manifest = first.manifest.copy(id = "second")
            )
            repository.install(first)
            repository.install(second)

            assertEquals(listOf(second), repository.removeByTransportUrl(first.transportUrl))
            assertTrue(repository.removeById("second").isEmpty())
            assertTrue(repository.load().isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun corruptStoreIsMovedToCorruptBackup() {
        val directory = Files.createTempDirectory("cinehub-addons-corrupt").toFile()
        try {
            val file = File(directory, "addons.json")
            file.writeText("{ broken")
            assertTrue(AddonsRepository(file).load().isEmpty())
            assertFalse(file.exists())
            assertEquals("{ broken", File(directory, "addons.json.corrupt").readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun corruptStoreIsPreservedWhenBackupAlreadyExists() {
        val directory = Files.createTempDirectory("cinehub-addons-backup").toFile()
        try {
            val file = File(directory, "addons.json")
            file.writeText("{ broken")
            File(directory, "addons.json.corrupt").writeText("previous backup")

            try {
                AddonsRepository(file).load()
                throw AssertionError("Existing corrupt backup must prevent recovery.")
            } catch (_: IOException) {
                assertEquals("{ broken", file.readText())
                assertEquals("previous backup", File(directory, "addons.json.corrupt").readText())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun readIoFailureIsNotTreatedAsEmptyStore() {
        val directory = Files.createTempDirectory("cinehub-addons-read-error").toFile()
        try {
            val file = File(directory, "addons.json")
            assertTrue(file.mkdir())
            try {
                AddonsRepository(file).load()
                throw AssertionError("Reading a directory must fail.")
            } catch (_: IOException) {
                assertTrue(file.isDirectory)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun failedAtomicReplacePreservesExistingDestination() {
        val directory = Files.createTempDirectory("cinehub-addons-write-error").toFile()
        try {
            val file = File(directory, "addons.json")
            assertTrue(file.mkdir())
            val sentinel = File(file, "preserve-me")
            sentinel.writeText("original")

            try {
                AddonsRepository(file).install(sampleAddon())
                throw AssertionError("Replacing a directory must fail.")
            } catch (_: IOException) {
                assertEquals("original", sentinel.readText())
                assertTrue(file.isDirectory)
            }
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
