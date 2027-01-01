package com.cinehub.exoplayer.data.addons

import com.cinehub.exoplayer.data.addons.network.AddonHttpDataSource
import com.cinehub.exoplayer.data.addons.network.CappedResponseBody
import com.cinehub.exoplayer.data.addons.network.parseAddonUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal data class HomeCatalog(
    val title: String,
    val addonName: String,
    val addonId: String,
    val transportUrl: String,
    val type: String,
    val contentKind: String,
    val catalogId: String,
    val pageable: Boolean,
    val addon: InstalledAddon
)

/**
 * Android-owned Stremio catalog discovery and transport.
 *
 * Catalog selection mirrors the existing desktop contract, including anime addons that publish
 * their catalogs as series/movie. The installed Kotlin store is the only source of manifests.
 */
internal class HomeCatalogRepository(
    private val http: AddonHttpDataSource = AddonHttpDataSource(),
    private val json: Json = Json
) {
    fun homeCatalogs(
        installed: List<InstalledAddon>,
        requestedKind: String
    ): List<HomeCatalog> {
        require(requestedKind in SUPPORTED_KINDS) {
            "tipo de catálogo não suportado"
        }

        return installed.flatMap { addon ->
            addon.manifest.catalogs.mapNotNull { catalog ->
                if (!catalogMatchesKind(addon, catalog, requestedKind) ||
                    catalog.requiresExtra
                ) {
                    null
                } else {
                    HomeCatalog(
                        title = catalog.name ?: catalog.id,
                        addonName = addon.manifest.name,
                        addonId = addon.manifest.id,
                        transportUrl = addon.transportUrl,
                        type = catalog.type,
                        contentKind = if (catalogMatchesKind(addon, catalog, "anime")) {
                            "anime"
                        } else {
                            catalog.type
                        },
                        catalogId = catalog.id,
                        pageable = catalog.supportsSkip,
                        addon = addon
                    )
                }
            }
        }
    }

    suspend fun fetchPage(
        catalog: HomeCatalog,
        skip: Int = 0
    ): List<JsonElement> {
        require(skip >= 0) { "skip não pode ser negativo." }
        require(skip == 0 || catalog.pageable) {
            "Este catálogo não oferece paginação."
        }
        val extra = if (skip == 0) null else "skip=$skip"
        return parseCatalogMetas(http.get(catalogUrl(catalog, extra)))
    }

    suspend fun search(
        catalog: HomeCatalog,
        query: String
    ): List<JsonElement> {
        val needle = normalizeSearchQuery(query)
        if (needle.isEmpty()) return emptyList()
        require(catalog.addon.manifest.catalogs.any {
            it.type == catalog.type &&
                it.id == catalog.catalogId &&
                it.supportsSearch
        }) { "Este catálogo não oferece busca." }

        val url = catalogUrl(catalog, "search=${encodePathValue(needle)}")
        return parseCatalogMetas(http.get(url))
    }

    internal fun normalizeSearchQuery(query: String): String {
        val codePoints = query.trim()
            .codePoints()
            .limit(MAX_QUERY_CHARS.toLong())
            .toArray()
        return String(codePoints, 0, codePoints.size)
    }

    internal fun catalogUrl(catalog: HomeCatalog, extra: String? = null): String {
        val manifestUrl = parseAddonUrl(catalog.transportUrl)
        val basePath = manifestUrl.encodedPath
            .removeSuffix("/manifest.json")
            .trimEnd('/')
        val kind = encodePathValue(catalog.type)
        val id = encodePathValue(catalog.catalogId)
        val resourcePath = if (extra == null) {
            "$basePath/catalog/$kind/$id.json"
        } else {
            "$basePath/catalog/$kind/$id/$extra"
        }

        return manifestUrl.newBuilder()
            .encodedPath(resourcePath.ifEmpty { "/" })
            .query(null)
            .fragment(null)
            .build()
            .toString()
    }

    private fun catalogMatchesKind(
        addon: InstalledAddon,
        catalog: AddonCatalog,
        requestedKind: String
    ): Boolean {
        val addonName = addon.manifest.name.lowercase()
        val catalogName = catalog.name.orEmpty().lowercase()
        val catalogId = catalog.id.lowercase()
        val isAnime = catalog.type == "anime" ||
            addonName.contains("anime") ||
            catalogName.contains("anime") ||
            catalogId.contains("anime")

        return if (requestedKind == "anime") {
            isAnime && catalog.type in ANIME_COMPATIBLE_KINDS
        } else {
            catalog.type == requestedKind && !isAnime
        }
    }

    private fun parseCatalogMetas(body: CappedResponseBody): List<JsonElement> =
        body.openStream().bufferedReader(Charsets.UTF_8).use { reader ->
            parseCatalogMetas(reader.readText())
        }

    internal fun parseCatalogMetas(rawJson: String): List<JsonElement> {
        val root = try {
            json.parseToJsonElement(rawJson) as? JsonObject
                ?: throw IllegalArgumentException("Resposta de catálogo inválida.")
        } catch (error: Exception) {
            throw IllegalArgumentException("Resposta de catálogo inválida.", error)
        }
        val metas = root["metas"] as? JsonArray ?: return emptyList()
        return metas.toList()
    }

    private fun encodePathValue(value: String): String = buildString {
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

    private companion object {
        const val MAX_QUERY_CHARS = 200
        const val HEX = "0123456789ABCDEF"
        val SUPPORTED_KINDS = setOf("movie", "series", "anime")
        val ANIME_COMPATIBLE_KINDS = setOf("anime", "series", "movie")
    }
}
