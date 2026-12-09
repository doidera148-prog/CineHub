package com.cinehub.exoplayer

/**
 * Acumula métricas escalares do Media3 sem polling ou retenção de objetos de mídia.
 * O contador é limitado a Long.MAX_VALUE e reiniciado na troca de item.
 */
internal class PlayerDiagnosticsPolicy {
    private var droppedVideoFrames = 0L
    private var lastPublishAtMs: Long? = null

    fun onDroppedVideoFrames(count: Int): Long {
        if (count > 0) {
            droppedVideoFrames =
                if (Long.MAX_VALUE - droppedVideoFrames < count.toLong()) {
                    Long.MAX_VALUE
                } else {
                    droppedVideoFrames + count.toLong()
                }
        }
        return droppedVideoFrames
    }

    fun droppedVideoFrames(): Long = droppedVideoFrames

    /**
     * Permite no máximo uma publicação por segundo. A primeira publicação é imediata.
     * Relógio monotônico deve ser fornecido pelo chamador.
     */
    fun shouldPublish(nowMs: Long): Boolean {
        val previous = lastPublishAtMs
        if (previous != null && nowMs >= previous && nowMs - previous < PUBLISH_INTERVAL_MS) {
            return false
        }
        if (previous != null && nowMs < previous) return false
        lastPublishAtMs = nowMs
        return true
    }

    fun resetForMediaItem() {
        droppedVideoFrames = 0L
        lastPublishAtMs = null
    }

    companion object {
        const val PUBLISH_INTERVAL_MS = 1_000L
    }
}
