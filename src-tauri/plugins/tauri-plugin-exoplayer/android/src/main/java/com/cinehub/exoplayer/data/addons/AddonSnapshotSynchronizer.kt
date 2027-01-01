package com.cinehub.exoplayer.data.addons

import kotlinx.coroutines.CancellationException

/**
 * Keeps Rust's in-memory addon catalog aligned with Kotlin's durable addon store.
 *
 * The file is the source of truth; Rust only holds a rebuildable runtime snapshot. A failed or
 * ambiguous publication therefore marks the cache dirty and blocks the next mutation until the
 * durable snapshot has been published successfully.
 */
internal fun interface AddonSnapshotPublisher {
    fun publish(snapshotJson: String)
}

internal class AddonSnapshotSynchronizer(
    private val repository: AddonsRepository,
    private val publisher: AddonSnapshotPublisher
) {
    private var needsReconciliation = true

    @Synchronized
    fun loadAndSync(): Result<List<InstalledAddon>> = execute {
        val installed = repository.load()
        publishDurableSnapshot()
        installed
    }

    @Synchronized
    fun installAndSync(addon: InstalledAddon): Result<List<InstalledAddon>> = execute {
        reconcileBeforeMutation()
        val installed = repository.install(addon)
        publishDurableSnapshot()
        installed
    }

    @Synchronized
    fun removeByIdAndSync(manifestId: String): Result<List<InstalledAddon>> = execute {
        reconcileBeforeMutation()
        val installed = repository.removeById(manifestId)
        publishDurableSnapshot()
        installed
    }

    private fun reconcileBeforeMutation() {
        if (needsReconciliation) publishDurableSnapshot()
    }

    private fun publishDurableSnapshot() {
        needsReconciliation = true
        publisher.publish(repository.snapshotJson())
        needsReconciliation = false
    }

    private inline fun <T> execute(operation: () -> T): Result<T> =
        try {
            Result.success(operation())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } catch (error: LinkageError) {
            Result.failure(error)
        }
}
