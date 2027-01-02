package com.cinehub.exoplayer.data.addons

import com.cinehub.exoplayer.data.addons.network.AddonHttpDataSource
import com.cinehub.exoplayer.data.addons.network.CappedResponseBody
import com.cinehub.exoplayer.data.addons.network.parseAddonUrl

/**
 * Fetches one Stremio metadata record from the addon that supplied its catalog entry.
 *
 * Resource declarations are checked before network access; this prevents guessing unsupported
 * endpoints and keeps the provider identity attached to the selected catalog item.
 */
internal class MetaRepository(
    private val http: AddonHttpDataSource = AddonHttpDataSource()
) {
    suspend fun fetchMeta(addon: InstalledAddon, type: String, id: String): MediaMeta {
        require(type.isNotBlank()) { "Tipo de mídia inválido." }
        require(id.isNotBlank()) { "Identificador de mídia inválido." }
        require(addon.supportsMeta(type, id)) {
            "Este addon não oferece metadados para este tipo de mídia."
        }

        val response = http.get(metaUrl(addon, type, id))
        val rawJson = response.openStream().bufferedReader(Charsets.UTF_8).use { it.readText() }
        val meta = parseMediaMetaResponse(rawJson)
        require(meta.id == id) { "O addon retornou metadados para outro conteúdo." }
        return meta
    }

    internal fun metaUrl(addon: InstalledAddon, type: String, id: String): String {
        require(type.isNotBlank()) { "Tipo de mídia inválido." }
        require(id.isNotBlank()) { "Identificador de mídia inválido." }
        require(addon.supportsMeta(type, id)) {
            "Este addon não oferece metadados para este tipo de mídia."
        }

        val manifestUrl = parseAddonUrl(addon.transportUrl)
        val basePath = manifestUrl.encodedPath
            .removeSuffix("/manifest.json")
            .trimEnd('/')
        return manifestUrl.newBuilder()
            .encodedPath("$basePath/meta/${encodePathSegment(type)}/${encodePathSegment(id)}.json")
            .query(null)
            .fragment(null)
            .build()
            .toString()
    }

    private fun InstalledAddon.supportsMeta(type: String, id: String): Boolean =
        manifest.resources.any { resource ->
            when (resource) {
                is AddonResource.Name -> resource.name == "meta"
                is AddonResource.Detailed -> resource.name == "meta" &&
                    (resource.types == null || type in resource.types) &&
                    (resource.idPrefixes == null || resource.idPrefixes.any { prefix -> id.startsWith(prefix) })
            }
        }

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

    private companion object {
        const val HEX = "0123456789ABCDEF"
    }
}
