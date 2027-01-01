package com.cinehub.exoplayer.ui

import com.cinehub.exoplayer.data.addons.AddonStore
import com.cinehub.exoplayer.data.addons.AddonsRepository
import com.cinehub.exoplayer.data.addons.InstalledAddon
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Narrow JNI surface; native calls must never execute on the Android main thread. */
internal object CineHubRustBridge {
    init {
        System.loadLibrary("cinehub_lib")
    }

    @JvmStatic
    external fun nativeHomeCatalogs(kind: String): String

    @JvmStatic
    external fun nativeAddonStorePath(): String

    @JvmStatic
    external fun nativeReplaceAddonSnapshot(snapshotJson: String): String
}

@Serializable
internal data class NativeBridgeEnvelope(
    val ok: Boolean,
    val data: NativeHomeCatalogs? = null,
    val error: String? = null
)

@Serializable
internal data class NativeHomeCatalogs(
    val rows: List<NativeHomeCatalog> = emptyList()
)

@Serializable
internal data class NativeHomeCatalog(
    val title: String,
    val addon: String,
    val addonId: String,
    val transportUrl: String,
    val type: String,
    val contentKind: String,
    val catalogId: String,
    val pageable: Boolean
)

/** Repository boundary used by Android ViewModels; all JNI work runs on Dispatchers.IO. */
internal class CineHubNativeCatalogRepository {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun homeCatalogs(kind: String): Result<List<NativeHomeCatalog>> =
        withContext(Dispatchers.IO) {
            try {
                require(kind == "movie" || kind == "series" || kind == "anime") {
                    "tipo de catálogo não suportado"
                }
                val envelope = json.decodeFromString<NativeBridgeEnvelope>(
                    CineHubRustBridge.nativeHomeCatalogs(kind)
                )
                check(envelope.ok) { envelope.error ?: "falha ao consultar catálogos" }
                Result.success(envelope.data?.rows.orEmpty())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            } catch (error: LinkageError) {
                Result.failure(error)
            }
        }
}

/** Android addon-store boundary: path comes from Tauri and Rust receives read-only snapshots. */
internal object CineHubNativeAddonStore : AddonStore {
    private val json = Json { ignoreUnknownKeys = true }
    private val operationMutex = Mutex()
    // One process-wide repository and operation lock prevent stale snapshot publication.
    private val repository by lazy {
        AddonsRepository(File(CineHubRustBridge.nativeAddonStorePath()))
    }

    override suspend fun loadAndSync(): Result<List<InstalledAddon>> = withContext(Dispatchers.IO) {
        operationMutex.withLock {
            try {
                val installed = repository.load()
                publishSnapshot(repository.snapshotJson()).getOrThrow()
                Result.success(installed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            } catch (error: LinkageError) {
                Result.failure(error)
            }
        }
    }

    override suspend fun installAndSync(addon: InstalledAddon): Result<List<InstalledAddon>> =
        withContext(Dispatchers.IO) {
            operationMutex.withLock {
                try {
                    val installed = repository.install(addon)
                    publishSnapshot(repository.snapshotJson()).getOrThrow()
                    Result.success(installed)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Result.failure(error)
                } catch (error: LinkageError) {
                    Result.failure(error)
                }
            }
        }

    override suspend fun removeByIdAndSync(manifestId: String): Result<List<InstalledAddon>> =
        withContext(Dispatchers.IO) {
            operationMutex.withLock {
                try {
                    val installed = repository.removeById(manifestId)
                    publishSnapshot(repository.snapshotJson()).getOrThrow()
                    Result.success(installed)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Result.failure(error)
                } catch (error: LinkageError) {
                    Result.failure(error)
                }
            }
        }

    private suspend fun publishSnapshot(snapshotJson: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val envelope = json.decodeFromString<NativeBridgeAck>(
                    CineHubRustBridge.nativeReplaceAddonSnapshot(snapshotJson)
                )
                check(envelope.ok) { envelope.error ?: "falha ao sincronizar addons" }
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            } catch (error: LinkageError) {
                Result.failure(error)
            }
        }
}
@Serializable
internal data class NativeBridgeAck(
    val ok: Boolean,
    val error: String? = null
)
