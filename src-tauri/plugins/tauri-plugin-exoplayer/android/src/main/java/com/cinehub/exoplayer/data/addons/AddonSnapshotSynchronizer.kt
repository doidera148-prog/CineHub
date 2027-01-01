package com.cinehub.exoplayer.data.addons

import kotlinx.coroutines.CancellationException

/**
 * Result distinguishes a failed mutation from a durable mutation whose Rust cache is stale.
 * Kotlin's file is authoritative; the Rust snapshot is rebuildable.
 */
internal sealed interface AddonOperationResult<out T> {
    data class Synchronized<T>(val value: T) : AddonOperationResult<T>
    data class DurableStateSyncPending<T>(
        val value: T,
        val cause: Throwable
    ) : AddonOperationResult<T>
    data class Failed(val cause: Throwable) : AddonOperationResult<Nothing>
}

internal fun interface AddonSnapshotPublisher {
    fun publish(snapshotJson: String)
}

internal class AddonSnapshotSynchronizer(
    private val repository: AddonsRepository,
    private val publisher: AddonSnapshotPublisher
) {
    private var needsReconciliation = true

    @Synchronized
    fun loadAndSync(): AddonOperationResult<List<InstalledAddon>> {
        val installed = try {
            repository.load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return AddonOperationResult.Failed(error)
        } catch (error: LinkageError) {
            return AddonOperationResult.Failed(error)
        }
        return publishResult(installed)
    }

    @Synchronized
    fun installAndSync(addon: InstalledAddon): AddonOperationResult<List<InstalledAddon>> {
        reconcileBeforeMutation()?.let { return AddonOperationResult.Failed(it) }
        val installed = try {
            repository.install(addon)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return AddonOperationResult.Failed(error)
        } catch (error: LinkageError) {
            return AddonOperationResult.Failed(error)
        }
        return publishResult(installed)
    }

    @Synchronized
    fun removeByIdAndSync(manifestId: String): AddonOperationResult<List<InstalledAddon>> {
        reconcileBeforeMutation()?.let { return AddonOperationResult.Failed(it) }
        val installed = try {
            repository.removeById(manifestId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return AddonOperationResult.Failed(error)
        } catch (error: LinkageError) {
            return AddonOperationResult.Failed(error)
        }
        return publishResult(installed)
    }

    private fun reconcileBeforeMutation(): Throwable? {
        if (!needsReconciliation) return null
        return try {
            publishDurableSnapshot()
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            error
        } catch (error: LinkageError) {
            error
        }
    }

    private fun publishResult(
        installed: List<InstalledAddon>
    ): AddonOperationResult<List<InstalledAddon>> = try {
        publishDurableSnapshot()
        AddonOperationResult.Synchronized(installed)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        AddonOperationResult.DurableStateSyncPending(installed, error)
    } catch (error: LinkageError) {
        AddonOperationResult.DurableStateSyncPending(installed, error)
    }

    private fun publishDurableSnapshot() {
        needsReconciliation = true
        publisher.publish(repository.snapshotJson())
        needsReconciliation = false
    }
}
