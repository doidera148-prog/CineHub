package com.cinehub.exoplayer.data.addons

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray

/**
 * Stable, typed subset of the Stremio Meta contract used by native Android UI.
 *
 * Unknown provider fields are deliberately ignored. Optional descriptive fields stay nullable:
 * addons frequently return partial metadata and must not make an otherwise valid catalog fail.
 */
internal data class MediaMeta(
    val id: String,
    val type: String?,
    val name: String?,
    val poster: String?,
    val background: String?,
    val logo: String?,
    val description: String?,
    val releaseInfo: String?,
    val imdbRating: Double?,
    val runtime: String?,
    val genres: List<String>,
    val links: List<MediaMetaLink>
)

internal data class MediaMetaLink(
    val name: String,
    val category: String?,
    val url: String?
)

/**
 * Parse the Stremio catalog envelope. Invalid individual entries are discarded instead of
 * poisoning the whole page; an invalid envelope remains a protocol error.
 */
internal fun parseMediaMetaCatalog(rawJson: String): List<MediaMeta> {
    val root = try {
        kotlinx.serialization.json.Json.parseToJsonElement(rawJson) as? JsonObject
            ?: throw IllegalArgumentException("Resposta de catálogo inválida.")
    } catch (error: Exception) {
        throw IllegalArgumentException("Resposta de catálogo inválida.", error)
    }
    val metas = root["metas"] as? JsonArray ?: return emptyList()
    return metas.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val id = item.string("id")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        MediaMeta(
            id = id,
            type = item.string("type"),
            name = item.string("name"),
            poster = item.string("poster"),
            background = item.string("background"),
            logo = item.string("logo"),
            description = item.string("description"),
            releaseInfo = item.string("releaseInfo"),
            imdbRating = item.number("imdbRating"),
            runtime = item.string("runtime"),
            genres = item.stringList("genres"),
            links = item.objectList("links").mapNotNull { link ->
                val name = link.string("name")?.takeIf(String::isNotBlank)
                    ?: return@mapNotNull null
                MediaMetaLink(
                    name = name,
                    category = link.string("category"),
                    url = link.string("url")
                )
            }
        )
    }
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)
        ?.takeUnless { it is JsonNull || !it.isString }
        ?.contentOrNull

private fun JsonObject.number(key: String): Double? =
    (this[key] as? JsonPrimitive)?.doubleOrNull
        ?.takeIf(Double::isFinite)

private fun JsonObject.stringList(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { value ->
        (value as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.contentOrNull
            ?.takeIf(String::isNotBlank)
    }

private fun JsonObject.objectList(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())
