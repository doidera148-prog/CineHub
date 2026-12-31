package com.cinehub.exoplayer.data.addons

import com.cinehub.exoplayer.data.addons.network.AddonHttpDataSource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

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

/**
 * Fetches and decodes Stremio manifests. HTTP safety and the 8 MiB response cap are enforced
 * by [AddonHttpDataSource] before JSON parsing begins.
 */
internal class AddonManifestDataSource(
    private val http: AddonHttpDataSource = AddonHttpDataSource()
) {
    suspend fun fetchManifest(url: String): AddonManifest {
        val body = http.get(url)
        val json = body.openStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseAddonManifest(json)
    }
}

internal fun parseAddonManifest(rawJson: String): AddonManifest {
    try {
        val root = JSONObject(rawJson)
        val id = root.requiredString("id")
        val version = root.requiredString("version")
        val name = root.requiredString("name")

        return AddonManifest(
            id = id,
            version = version,
            name = name,
            description = root.optionalString("description"),
            logo = root.optionalString("logo"),
            types = root.optionalStringArray("types") ?: emptyList(),
            idPrefixes = root.optionalStringArray("idPrefixes"),
            resources = root.optionalArray("resources") { value ->
                when (value) {
                    is String -> AddonResource.Name(value)
                    is JSONObject -> AddonResource.Detailed(
                        name = value.requiredString("name"),
                        types = value.optionalStringArray("types"),
                        idPrefixes = value.optionalStringArray("idPrefixes")
                    )
                    else -> throw IllegalArgumentException("Invalid addon resource.")
                }
            } ?: emptyList(),
            catalogs = root.optionalArray("catalogs") { value ->
                val catalog = value as? JSONObject
                    ?: throw IllegalArgumentException("Invalid addon catalog.")
                AddonCatalog(
                    type = catalog.requiredString("type"),
                    id = catalog.requiredString("id"),
                    name = catalog.optionalString("name"),
                    extra = catalog.optionalArray("extra") { extraValue ->
                        val extra = extraValue as? JSONObject
                            ?: throw IllegalArgumentException("Invalid addon catalog extra.")
                        AddonExtra(
                            name = extra.requiredString("name"),
                            isRequired = extra.optBoolean("isRequired", false),
                            options = extra.optionalStringArray("options") ?: emptyList()
                        )
                    } ?: emptyList()
                )
            } ?: emptyList()
        )
    } catch (error: JSONException) {
        throw IllegalArgumentException("Invalid Stremio addon manifest.", error)
    }
}

private fun JSONObject.requiredString(key: String): String {
    val value = optionalString(key)
    require(!value.isNullOrBlank()) { "Addon manifest field '$key' is required." }
    return value
}

private fun JSONObject.optionalString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = opt(key) as? String
        ?: throw IllegalArgumentException("Addon manifest field '$key' must be a string.")
    return value
}

private fun JSONObject.optionalStringArray(key: String): List<String>? =
    optionalArray(key) { value ->
        value as? String
            ?: throw IllegalArgumentException("Addon manifest field '$key' must contain strings.")
    }

private fun <T> JSONObject.optionalArray(key: String, decode: (Any) -> T): List<T>? {
    if (!has(key) || isNull(key)) return null
    val array = optJSONArray(key)
        ?: throw IllegalArgumentException("Addon manifest field '$key' must be an array.")
    return array.decodeValues(decode)
}

private fun <T> JSONArray.decodeValues(decode: (Any) -> T): List<T> =
    buildList(length()) {
        for (index in 0 until length()) {
            val value = get(index)
            add(decode(value))
        }
    }
