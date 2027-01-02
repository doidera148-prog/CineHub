package com.cinehub.exoplayer.data.addons

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * Android-owned persistence for installed addons.
 *
 * The JSON shape intentionally matches Rust's Installed/Manifest serde contract. Network URL
 * URL normalization belongs to AddonUrlNormalizer; transport-level destination validation belongs
 * to AddonHttpDataSource. This repository only persists canonical transport URLs and manifests.
 */
internal data class InstalledAddon(
    val transportUrl: String,
    val manifest: AddonManifest
)

internal class AddonsRepository(
    private val file: File,
    private val json: Json = Json { prettyPrint = true }
) {
    @Synchronized
    fun load(): List<InstalledAddon> {
        if (!file.exists()) return emptyList()

        val text = file.readText(Charsets.UTF_8)
        val installed = try {
            decodeInstalledAddons(text)
        } catch (error: SerializationException) {
            return recoverCorruptFile(error)
        } catch (error: IllegalArgumentException) {
            return recoverCorruptFile(error)
        }

        return installed
    }

    @Synchronized
    fun snapshotJson(): String = json.encodeToString(encodeInstalledAddons(load()))

    @Synchronized
    fun install(addon: InstalledAddon): List<InstalledAddon> {
        require(addon.transportUrl.isNotBlank()) { "Addon transport URL is required." }
        require(addon.manifest.id.isNotBlank()) { "Addon manifest ID is required." }

        val current = load().toMutableList()
        val sameUrlIndex = current.indexOfFirst { it.transportUrl == addon.transportUrl }
        val duplicateId = current.any {
            it.manifest.id == addon.manifest.id && it.transportUrl != addon.transportUrl
        }
        check(!duplicateId) {
            "An addon with this manifest ID is already installed from another URL."
        }

        if (sameUrlIndex >= 0) {
            current[sameUrlIndex] = addon
        } else {
            current.add(addon)
        }
        save(current)
        return current
    }

    @Synchronized
    fun removeByTransportUrl(transportUrl: String): List<InstalledAddon> {
        val current = load().filterNot { it.transportUrl == transportUrl }
        save(current)
        return current
    }

    @Synchronized
    fun removeById(manifestId: String): List<InstalledAddon> {
        val current = load().filterNot { it.manifest.id == manifestId }
        save(current)
        return current
    }

    private fun recoverCorruptFile(error: Exception): List<InstalledAddon> {
        val backup = File(file.parentFile, "${file.name}.corrupt")
        if (backup.exists()) {
            throw IOException(
                "Addon store is corrupt and backup ${backup.name} already exists; " +
                    "original preserved.",
                error
            )
        }
        if (!file.renameTo(backup)) {
            throw IOException("Unable to preserve corrupt addon store as ${backup.name}.", error)
        }
        return emptyList()
    }

    private fun save(addons: List<InstalledAddon>) {
        val parent = file.absoluteFile.parentFile
            ?: throw IOException("Addon store parent directory is unavailable.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Unable to create addon store directory.")
        }

        val content = json.encodeToString(encodeInstalledAddons(addons))
            .toByteArray(Charsets.UTF_8)
        val temporary = File.createTempFile("addons-", ".tmp", parent)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(content)
                output.fd.sync()
            }
            // The temporary file is in the same directory: Android's filesystem rename is atomic
            // and replaces the previous regular file without exposing a partial JSON document.
            if (!temporary.renameTo(file)) {
                throw IOException("Unable to atomically replace addon store.")
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }
}

private fun decodeInstalledAddons(rawJson: String): List<InstalledAddon> {
    val root = Json.parseToJsonElement(rawJson) as? JsonArray
        ?: throw IllegalArgumentException("Addon store root must be an array.")

    return root.map { value ->
        val installed = value as? JsonObject
            ?: throw IllegalArgumentException("Invalid installed addon entry.")
        val transportUrl = installed.requiredString("transport_url")
        val manifest = installed["manifest"] as? JsonObject
            ?: throw IllegalArgumentException("Installed addon manifest must be an object.")
        InstalledAddon(
            transportUrl = transportUrl,
            manifest = parseAddonManifest(manifest.toString())
        )
    }
}

private fun encodeInstalledAddons(addons: List<InstalledAddon>): JsonArray = buildJsonArray {
    addons.forEach { addon ->
        add(
            buildJsonObject {
                put("transport_url", JsonPrimitive(addon.transportUrl))
                put("manifest", addon.manifest.toJson())
            }
        )
    }
}

private fun AddonManifest.toJson(): JsonObject = buildJsonObject {
    put("id", JsonPrimitive(id))
    put("version", JsonPrimitive(version))
    put("name", JsonPrimitive(name))
    putNullableString("description", description)
    putNullableString("logo", logo)
    putStringArray("types", types)
    putNullableStringArray("idPrefixes", idPrefixes)
    put(
        "resources",
        buildJsonArray {
            resources.forEach { resource ->
                when (resource) {
                    is AddonResource.Name -> add(JsonPrimitive(resource.name))
                    is AddonResource.Detailed -> add(
                        buildJsonObject {
                            put("name", JsonPrimitive(resource.name))
                            putStringArray("types", resource.types)
                            putStringArray("idPrefixes", resource.idPrefixes)
                        }
                    )
                }
            }
        }
    )
    put(
        "catalogs",
        buildJsonArray {
            catalogs.forEach { catalog ->
                add(
                    buildJsonObject {
                        put("type", JsonPrimitive(catalog.type))
                        put("id", JsonPrimitive(catalog.id))
                        putNullableString("name", catalog.name)
                        put(
                            "extra",
                            buildJsonArray {
                                catalog.extra.forEach { extra ->
                                    add(
                                        buildJsonObject {
                                            put("name", JsonPrimitive(extra.name))
                                            put("isRequired", JsonPrimitive(extra.isRequired))
                                            // Rust's persisted ExtraDef has no options field.
                                        }
                                    )
                                }
                            }
                        )
                    }
                )
            }
        }
    )
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putNullableString(
    key: String,
    value: String?
) {
    put(key, value?.let(::JsonPrimitive) ?: JsonNull)
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putStringArray(
    key: String,
    values: List<String>?
) {
    put(key, values?.let { items -> buildJsonArray { items.forEach { add(JsonPrimitive(it)) } } }
        ?: JsonNull)
}

private fun kotlinx.serialization.json.JsonObjectBuilder.putNullableStringArray(
    key: String,
    values: List<String>?
) {
    putStringArray(key, values)
}

private fun JsonObject.requiredString(key: String): String =
    this[key]?.let { value ->
        val primitive = value as? JsonPrimitive
            ?: throw IllegalArgumentException("Installed addon field '$key' must be a string.")
        if (!primitive.isString || primitive.content.isBlank()) {
            throw IllegalArgumentException(
                "Installed addon field '$key' must be a non-empty string."
            )
        }
        primitive.content
    } ?: throw IllegalArgumentException("Installed addon field '$key' is required.")
