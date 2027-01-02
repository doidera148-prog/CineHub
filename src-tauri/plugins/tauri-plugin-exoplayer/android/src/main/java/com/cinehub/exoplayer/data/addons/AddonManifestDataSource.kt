package com.cinehub.exoplayer.data.addons

import com.cinehub.exoplayer.data.addons.network.AddonHttpDataSource
import com.cinehub.exoplayer.data.addons.network.AddonUrlNormalizer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal data class AddonManifest(
    val id: String,
    val version: String,
    val name: String,
    val description: String?,
    val logo: String?,
    val types: List<String>,
    val idPrefixes: List<String>?,
    val resources: List<AddonResource>,
    val catalogs: List<AddonCatalog>
)

internal sealed interface AddonResource {
    val name: String

    data class Name(override val name: String) : AddonResource

    data class Detailed(
        override val name: String,
        val types: List<String>?,
        val idPrefixes: List<String>?
    ) : AddonResource
}

internal data class AddonCatalog(
    val type: String,
    val id: String,
    val name: String?,
    val extra: List<AddonExtra>
) {
    val requiresExtra: Boolean
        get() = extra.any(AddonExtra::isRequired)

    val supportsSearch: Boolean
        get() = extra.any { it.name == "search" }

    val supportsSkip: Boolean
        get() = extra.any { it.name == "skip" }
}

internal data class AddonExtra(
    val name: String,
    val isRequired: Boolean,
    val options: List<String>
)

internal interface AddonManifestSource {
    fun normalizeTransportUrl(rawUrl: String): String

    suspend fun fetchManifest(canonicalTransportUrl: String): AddonManifest
}

/**
 * Fetches and decodes Stremio manifests. HTTP safety and the 8 MiB response cap are enforced
 * by [AddonHttpDataSource] before JSON parsing begins.
 */
internal class AddonManifestDataSource(
    private val http: AddonHttpDataSource = AddonHttpDataSource()
) : AddonManifestSource {
    override fun normalizeTransportUrl(rawUrl: String): String = AddonUrlNormalizer.normalize(rawUrl)

    /**
     * Fetches a manifest using an already canonical transport URL.
     * Call [normalizeTransportUrl] at the installation boundary before invoking this method.
     */
    override suspend fun fetchManifest(canonicalTransportUrl: String): AddonManifest {
        val body = http.get(canonicalTransportUrl)
        val json = body.openStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseAddonManifest(json)
    }
}

internal fun parseAddonManifest(rawJson: String): AddonManifest {
    val root = try {
        Json.parseToJsonElement(rawJson) as? JsonObject
            ?: throw IllegalArgumentException("Addon manifest root must be an object.")
    } catch (error: SerializationException) {
        throw IllegalArgumentException("Invalid Stremio addon manifest.", error)
    }

    return AddonManifest(
        id = root.requiredString("id"),
        version = root.requiredString("version"),
        name = root.requiredString("name"),
        description = root.optionalString("description"),
        logo = root.optionalString("logo"),
        types = root.optionalStringArray("types") ?: emptyList(),
        idPrefixes = root.optionalStringArray("idPrefixes"),
        resources = root.optionalArray("resources") { value ->
            when (value) {
                is JsonPrimitive -> {
                    require(value.isString) { "Invalid addon resource." }
                    AddonResource.Name(value.content)
                }
                is JsonObject -> AddonResource.Detailed(
                    name = value.requiredString("name"),
                    types = value.optionalStringArray("types"),
                    idPrefixes = value.optionalStringArray("idPrefixes")
                )
                else -> throw IllegalArgumentException("Invalid addon resource.")
            }
        } ?: emptyList(),
        catalogs = root.optionalArray("catalogs") { value ->
            val catalog = value as? JsonObject
                ?: throw IllegalArgumentException("Invalid addon catalog.")
            AddonCatalog(
                type = catalog.requiredString("type"),
                id = catalog.requiredString("id"),
                name = catalog.optionalString("name"),
                extra = catalog.optionalArray("extra") { extraValue ->
                    val extra = extraValue as? JsonObject
                        ?: throw IllegalArgumentException("Invalid addon catalog extra.")
                    val required = extra["isRequired"]
                    AddonExtra(
                        name = extra.requiredString("name"),
                        isRequired = when (required) {
                            null, JsonNull -> false
                            is JsonPrimitive -> required.booleanOrNull
                                ?: throw IllegalArgumentException(
                                    "Invalid addon extra isRequired."
                                )
                            else -> throw IllegalArgumentException(
                                "Invalid addon extra isRequired."
                            )
                        },
                        options = extra.optionalStringArray("options") ?: emptyList()
                    )
                } ?: emptyList()
            )
        } ?: emptyList()
    )
}

/**
 * Mirrors the Stremio/Rust Manifest::supports contract. Detailed resource filters override
 * manifest defaults; omitted filters inherit the top-level types and idPrefixes.
 */
internal fun AddonManifest.supportsResource(
    resourceName: String,
    type: String,
    id: String
): Boolean = resources.any { resource ->
    if (resource.name != resourceName) {
        false
    } else {
        val detailed = resource as? AddonResource.Detailed
        val allowedTypes = detailed?.types ?: types
        val allowedPrefixes = detailed?.idPrefixes ?: idPrefixes
        allowedTypes.any { it == type } &&
            (allowedPrefixes == null || allowedPrefixes.any { id.startsWith(it) })
    }
}

private fun JsonObject.requiredString(key: String): String {
    val value = optionalString(key)
    return value?.takeIf(String::isNotBlank)
        ?: throw IllegalArgumentException("Addon manifest field '$key' is required.")
}

private fun JsonObject.optionalString(key: String): String? {
    val value = this[key] ?: return null
    if (value == JsonNull) return null
    val primitive = value as? JsonPrimitive
        ?: throw IllegalArgumentException("Addon manifest field '$key' must be a string.")
    require(primitive.isString) { "Addon manifest field '$key' must be a string." }
    return primitive.contentOrNull
}

private fun JsonObject.optionalStringArray(key: String): List<String>? =
    optionalArray(key) { value ->
        val primitive = value as? JsonPrimitive
            ?: throw IllegalArgumentException("Addon manifest field '$key' must contain strings.")
        require(primitive.isString) {
            "Addon manifest field '$key' must contain strings."
        }
        primitive.content
    }

private fun <T> JsonObject.optionalArray(
    key: String,
    decode: (JsonElement) -> T
): List<T>? {
    val value = this[key] ?: return null
    if (value == JsonNull) return null
    val array = value as? JsonArray
        ?: throw IllegalArgumentException("Addon manifest field '$key' must be an array.")
    return array.map(decode)
}
