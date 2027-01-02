package com.cinehub.exoplayer.data.addons

import com.cinehub.exoplayer.data.addons.network.AddonHttpDataSource
import com.cinehub.exoplayer.data.addons.network.parseAddonUrl
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

private const val MAX_STREAM_OPTIONS = 50
private const val MAX_STREAM_RESPONSE_BYTES = 1024 * 1024
private const val MAX_PROXY_HEADERS = 32
private const val MAX_PROXY_HEADER_BYTES = 8 * 1024
private const val MAX_PROXY_HEADER_NAME_LENGTH = 128
private const val MAX_PROXY_HEADER_VALUE_LENGTH = 4 * 1024
private const val HEADER_NAME_SPECIALS = "!#$%&'*+-.^_`|~"

/** The location type advertised by one Stremio stream object. */
internal enum class MediaStreamSourceType {
    DIRECT_URL,
    TORRENT,
    YOUTUBE,
    EXTERNAL
}

/**
 * Bounded, typed subset of Stremio's stream object.
 *
 * URLs and proxy headers remain untrusted input. This layer only transports the data; playback
 * must still route direct media through the validated local proxy and isolate credentials per
 * selected stream.
 */
internal data class MediaStream(
    val name: String?,
    val title: String?,
    val description: String?,
    val sourceType: MediaStreamSourceType,
    val url: String?,
    val infoHash: String?,
    val fileIndex: Int?,
    val youtubeId: String?,
    val externalUrl: String?,
    val behaviorHints: MediaStreamBehaviorHints
)

internal data class MediaStreamBehaviorHints(
    val notWebReady: Boolean?,
    val filename: String?,
    val bingeGroup: String?,
    val proxyRequestHeaders: Map<String, String>,
    val proxyResponseHeaders: Map<String, String>
)

/**
 * Fetches streams only from the addon that supplied the selected media metadata.
 *
 * Stream responses are never cached: links, torrent availability and provider credentials can
 * change between attempts. The shared HTTP source enforces the existing 8 MiB cap, public DNS,
 * redirect validation, timeout and bounded retry policy.
 */
internal class StreamRepository(
    private val http: AddonHttpDataSource = AddonHttpDataSource()
) {
    suspend fun fetchStreams(
        addon: InstalledAddon,
        type: String,
        id: String
    ): List<MediaStream> {
        val response = http.get(streamUrl(addon, type, id))
        require(response.size <= MAX_STREAM_RESPONSE_BYTES) {
            "Resposta de streams excede o limite de leitura."
        }
        return withContext(Dispatchers.Default) {
            val rawJson = response.openStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseMediaStreams(rawJson)
        }
    }

    internal fun streamUrl(addon: InstalledAddon, type: String, id: String): String {
        require(type.isNotBlank()) { "Tipo de mídia inválido." }
        require(id.isNotBlank()) { "Identificador de mídia inválido." }
        require(addon.manifest.supportsResource("stream", type, id)) {
            "Este addon não oferece streams para este tipo de mídia."
        }

        val manifestUrl = parseAddonUrl(addon.transportUrl)
        val basePath = manifestUrl.encodedPath
            .removeSuffix("/manifest.json")
            .trimEnd('/')
        return manifestUrl.newBuilder()
            .encodedPath(
                "$basePath/stream/${encodePathSegment(type)}/${encodePathSegment(id)}.json"
            )
            .fragment(null)
            .build()
            .toString()
    }
}

/**
 * Parses a Stremio { "streams": [...] } response.
 *
 * Invalid entries are dropped independently. A missing/non-array streams member matches the
 * existing Rust client behavior and produces an empty list. The UI never receives more than
 * [MAX_STREAM_OPTIONS] options from one provider.
 */
internal fun parseMediaStreams(rawJson: String): List<MediaStream> {
    val root = try {
        Json.parseToJsonElement(rawJson) as? JsonObject
            ?: throw IllegalArgumentException("Resposta de streams inválida.")
    } catch (error: SerializationException) {
        throw IllegalArgumentException("Resposta de streams inválida.", error)
    }
    val streams = root["streams"] as? JsonArray ?: return emptyList()
    return streams.asSequence()
        .take(MAX_STREAM_OPTIONS)
        .mapNotNull { element ->
            val streamObject = element as? JsonObject ?: return@mapNotNull null
            parseMediaStream(streamObject)
        }
        .toList()
}

private fun parseMediaStream(stream: JsonObject): MediaStream? {
    val url = stream.string("url")
    val infoHash = stream.string("infoHash")
        ?.takeIf(INFO_HASH_PATTERN::matches)
        ?.lowercase()
    val youtubeId = stream.string("ytId")
    val externalUrl = stream.string("externalUrl")
    val sourceType = when {
        url != null -> MediaStreamSourceType.DIRECT_URL
        infoHash != null -> MediaStreamSourceType.TORRENT
        youtubeId != null -> MediaStreamSourceType.YOUTUBE
        externalUrl != null -> MediaStreamSourceType.EXTERNAL
        else -> return null
    }
    val hints = stream["behaviorHints"] as? JsonObject

    return MediaStream(
        name = stream.string("name"),
        title = stream.string("title"),
        description = stream.string("description"),
        sourceType = sourceType,
        url = url,
        infoHash = infoHash,
        fileIndex = stream.int("fileIdx")?.takeIf { it >= 0 },
        youtubeId = youtubeId,
        externalUrl = externalUrl,
        behaviorHints = MediaStreamBehaviorHints(
            notWebReady = hints?.boolean("notWebReady"),
            filename = hints?.string("filename"),
            bingeGroup = hints?.string("bingeGroup"),
            proxyRequestHeaders = hints?.proxyHeaders("request").orEmpty(),
            proxyResponseHeaders = hints?.proxyHeaders("response").orEmpty()
        )
    )
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.contentOrNull
        ?.trim()
        ?.takeIf(String::isNotEmpty)

private fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.boolean(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

/**
 * Header values from addons are untrusted. Keep only bounded HTTP token names and values without
 * control characters; the player/proxy must still apply its own destination and header policy.
 */
private fun JsonObject.proxyHeaders(section: String): Map<String, String> {
    val headers = this["proxyHeaders"] as? JsonObject ?: return emptyMap()
    val values = headers[section] as? JsonObject ?: return emptyMap()
    val result = linkedMapOf<String, String>()
    var totalBytes = 0

    for ((name, rawValue) in values) {
        if (result.size >= MAX_PROXY_HEADERS) break
        if (!name.isValidHeaderName()) continue
        val value = (rawValue as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?: continue
        if (value.length > MAX_PROXY_HEADER_VALUE_LENGTH || !value.isValidHeaderValue()) {
            continue
        }
        val itemBytes = name.toByteArray(Charsets.UTF_8).size +
            value.toByteArray(Charsets.UTF_8).size
        if (totalBytes + itemBytes > MAX_PROXY_HEADER_BYTES) continue
        if (result.keys.any { it.equals(name, ignoreCase = true) }) continue

        result[name] = value
        totalBytes += itemBytes
    }

    return result
}

private fun String.isValidHeaderName(): Boolean =
    isNotEmpty() &&
        length <= MAX_PROXY_HEADER_NAME_LENGTH &&
        all { char ->
            char in 'a'..'z' ||
                char in 'A'..'Z' ||
                char in '0'..'9' ||
                char in HEADER_NAME_SPECIALS
        }

private fun String.isValidHeaderValue(): Boolean =
    all { char -> char == '\t' || (char.code >= 0x20 && char.code != 0x7f) }

private fun encodePathSegment(value: String): String = buildString {
    value.toByteArray(Charsets.UTF_8).forEach { byte ->
        val unsigned = byte.toInt() and 0xff
        if (unsigned in 'a'.code..'z'.code ||
            unsigned in 'A'.code..'Z'.code ||
            unsigned in '0'.code..'9'.code ||
            unsigned.toChar() in "-_.~:"
        ) {
            append(unsigned.toChar())
        } else {
            append('%')
            append(HEX[unsigned ushr 4])
            append(HEX[unsigned and 0x0f])
        }
    }
}

private const val HEX = "0123456789ABCDEF"
private val INFO_HASH_PATTERN = Regex("[0-9a-fA-F]{40}")
