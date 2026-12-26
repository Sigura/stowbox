// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One backed-up app version; the format is described in docs/MANIFEST.md. */
@Serializable
data class BackupManifest(
    val format: Int = FORMAT,
    val createdAt: String,
    val createdBy: CreatedBy,
    @SerialName("package") val packageName: String,
    val label: String,
    val versionName: String? = null,
    val versionCode: Long,
    val installer: String? = null,
    val minSdk: Int = 1,
    val targetSdk: Int = 0,
    val signers: List<String> = emptyList(),
    val nativeAbis: List<String> = emptyList(),
    val files: List<ManifestFile>,
    val device: DeviceInfo,
) {
    val base: ManifestFile? get() = files.firstOrNull { it.split == null }
    val totalSize: Long get() = files.sumOf { it.size }

    companion object {
        const val FORMAT = 1
    }
}

@Serializable
data class CreatedBy(
    val app: String = "stowbox",
    val versionName: String,
    val source: String = SOURCE_DEVICE,
) {
    companion object {
        const val SOURCE_DEVICE = "device"
        const val SOURCE_PLAY = "play"
    }
}

@Serializable
data class ManifestFile(
    val name: String,
    val split: String? = null,
    val size: Long,
    val sha256: String,
)

@Serializable
data class DeviceInfo(
    val abis: List<String>,
    val densityDpi: Int,
    val sdk: Int,
    val model: String = "",
)

class ManifestException(message: String, cause: Throwable? = null) : Exception(message, cause)

object ManifestJson {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = true
    }

    fun encode(manifest: BackupManifest): String = json.encodeToString(BackupManifest.serializer(), manifest)

    /** Throws [ManifestException] with a readable reason for anything that isn't a manifest this app can read. */
    fun decode(text: String): BackupManifest {
        val root = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: SerializationException) {
            throw ManifestException("not JSON: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw ManifestException("not a JSON object", e)
        }
        val format = try {
            root["format"]?.jsonPrimitive?.int
        } catch (e: IllegalArgumentException) {
            throw ManifestException("format is not a number", e)
        } ?: throw ManifestException("no format field")
        if (format > BackupManifest.FORMAT) {
            throw ManifestException("format $format is newer than this app reads (${BackupManifest.FORMAT}); update Stowbox")
        }
        val manifest = try {
            json.decodeFromJsonElement(BackupManifest.serializer(), root)
        } catch (e: SerializationException) {
            throw ManifestException(e.message ?: "unreadable manifest", e)
        } catch (e: IllegalArgumentException) {
            throw ManifestException(e.message ?: "unreadable manifest", e)
        }
        if (manifest.files.count { it.split == null } != 1) throw ManifestException("manifest must list exactly one base file")
        return manifest
    }
}
