package com.cinehub.exoplayer

/**
 * Versioned, local-only player snapshot shared by native players and the web UI.
 * Values are scalar metadata only: never URLs, paths, headers, stream IDs or media buffers.
 */
internal data class PlayerDiagnosticsSnapshot(
    val version: Int = 1,
    val source: String = "media3",
    val droppedVideoFrames: Long = 0L,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val videoMimeType: String? = null,
    val videoCodec: String? = null,
    val videoBitrateBps: Long? = null,
    val videoBitrateKind: String? = null,
    val hdrType: String? = null,
    val videoDecoderType: String? = null,
    val audioMimeType: String? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val audioSampleRateHz: Int? = null,
    val bufferedDurationMs: Long? = null
)

/**
 * Accumulates scalar Media3 metrics without polling or retaining media objects.
 * Counters saturate at Long.MAX_VALUE and reset at media-item transitions.
 */
internal class PlayerDiagnosticsPolicy {
    private var droppedVideoFrames = 0L
    private var lastPublishAtMs: Long? = null
    private var videoWidth: Int? = null
    private var videoHeight: Int? = null
    private var videoMimeType: String? = null
    private var videoCodec: String? = null
    private var videoBitrateBps: Long? = null
    private var videoBitrateKind: String? = null
    private var hdrType: String? = null
    private var videoDecoderType: String? = null
    private var audioMimeType: String? = null
    private var audioCodec: String? = null
    private var audioChannels: Int? = null
    private var audioSampleRateHz: Int? = null
    private var bufferedDurationMs: Long? = null

    fun onDroppedVideoFrames(count: Int): Long = onDroppedVideoFrames(count.toLong())

    internal fun onDroppedVideoFrames(count: Long): Long {
        if (count > 0L) {
            droppedVideoFrames =
                if (Long.MAX_VALUE - droppedVideoFrames < count) {
                    Long.MAX_VALUE
                } else {
                    droppedVideoFrames + count
                }
        }
        return droppedVideoFrames
    }

    fun droppedVideoFrames(): Long = droppedVideoFrames

    fun updateVideoFormat(
        mimeType: String?,
        codec: String?,
        width: Int?,
        height: Int?,
        bitrateBps: Int?,
        hdr: String?
    ) {
        videoMimeType = safeMediaToken(mimeType, MIME_TYPE_MAX_LENGTH)
        videoCodec = safeMediaToken(codec, CODEC_MAX_LENGTH)
        videoWidth = width?.takeIf { it > 0 }
        videoHeight = height?.takeIf { it > 0 }
        videoBitrateBps = bitrateBps?.takeIf { it > 0 }?.toLong()
        videoBitrateKind = videoBitrateBps?.let { "format" }
        hdrType = hdr?.takeIf { it == "PQ" || it == "HLG" }
    }

    fun updateAudioFormat(
        mimeType: String?,
        codec: String?,
        channels: Int?,
        sampleRateHz: Int?
    ) {
        audioMimeType = safeMediaToken(mimeType, MIME_TYPE_MAX_LENGTH)
        audioCodec = safeMediaToken(codec, CODEC_MAX_LENGTH)
        audioChannels = channels?.takeIf { it > 0 }
        audioSampleRateHz = sampleRateHz?.takeIf { it > 0 }
    }

    fun updateVideoDecoderType(type: String?) {
        videoDecoderType = type?.takeIf {
            it == DecoderTypePolicy.HARDWARE ||
                it == DecoderTypePolicy.SOFTWARE ||
                it == DecoderTypePolicy.UNKNOWN
        }
    }

    fun updateBufferedDuration(durationMs: Long) {
        bufferedDurationMs = durationMs.takeIf { it >= 0L }
    }

    fun currentSnapshot(): PlayerDiagnosticsSnapshot =
        PlayerDiagnosticsSnapshot(
            droppedVideoFrames = droppedVideoFrames,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            videoMimeType = videoMimeType,
            videoCodec = videoCodec,
            videoBitrateBps = videoBitrateBps,
            videoBitrateKind = videoBitrateKind,
            hdrType = hdrType,
            videoDecoderType = videoDecoderType,
            audioMimeType = audioMimeType,
            audioCodec = audioCodec,
            audioChannels = audioChannels,
            audioSampleRateHz = audioSampleRateHz,
            bufferedDurationMs = bufferedDurationMs
        )

    /**
     * Allows at most one UI publication per second. The first publication is immediate.
     * The caller must provide a monotonic clock.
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
        videoWidth = null
        videoHeight = null
        videoMimeType = null
        videoCodec = null
        videoBitrateBps = null
        videoBitrateKind = null
        hdrType = null
        videoDecoderType = null
        audioMimeType = null
        audioCodec = null
        audioChannels = null
        audioSampleRateHz = null
        bufferedDurationMs = null
    }

    private fun safeMediaToken(value: String?, maxLength: Int): String? {
        val token = value?.trim()?.takeIf { it.length in 1..maxLength } ?: return null
        return token.takeIf { SAFE_MEDIA_TOKEN.matches(it) }
    }

    companion object {
        const val PUBLISH_INTERVAL_MS = 1_000L
        private const val MIME_TYPE_MAX_LENGTH = 80
        private const val CODEC_MAX_LENGTH = 80
        private val SAFE_MEDIA_TOKEN = Regex("^[A-Za-z0-9][A-Za-z0-9._,+/ -]{0,79}$")
    }
}
