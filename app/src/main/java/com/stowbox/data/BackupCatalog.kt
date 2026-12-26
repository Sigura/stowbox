// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.data

import android.content.Context
import com.stowbox.core.BackupManifest
import com.stowbox.core.BackupNames
import com.stowbox.core.Check
import com.stowbox.core.Compatibility
import com.stowbox.core.InstalledVersion
import com.stowbox.core.ManifestException
import com.stowbox.core.ManifestJson
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

/** One version of a package found in a backup folder. */
data class CatalogEntry(val manifest: BackupManifest, val check: Check)

data class CatalogPackage(
    val packageName: String,
    val label: String,
    /** Newest first. */
    val versions: List<CatalogEntry>,
)

data class Catalog(
    val packages: List<CatalogPackage>,
    /** Manifests that couldn't be read, with the reason. */
    val problems: List<String>,
    val files: Map<String, SafEntry>,
)

object BackupCatalog {
    /** Reads every manifest in [folder] and marks each version for this phone. Blocking: call on Dispatchers.IO. */
    suspend fun read(context: Context, folder: SafFolder): Catalog {
        val files = folder.list()
        val device = InstalledApps.device(context)
        val problems = mutableListOf<String>()
        val entries = mutableListOf<CatalogEntry>()
        val installed = HashMap<String, InstalledVersion?>()
        for ((name, entry) in files.entries.sortedBy { it.key }) {
            currentCoroutineContext().ensureActive()
            val key = BackupNames.parseManifest(name) ?: continue
            val manifest = try {
                ManifestJson.decode(folder.openRead(entry.uri).bufferedReader().use { it.readText() })
            } catch (e: ManifestException) {
                problems += "$name: ${e.message}"
                continue
            } catch (e: IOException) {
                problems += "$name: ${e.message}"
                continue
            }
            if (manifest.packageName != key.packageName || manifest.versionCode != key.versionCode) {
                problems += "$name: describes ${manifest.packageName} ${manifest.versionCode}"
                continue
            }
            val missing = manifest.files.filter { it.name !in files }.map { it.name }
            if (missing.isNotEmpty()) {
                problems += "$name: missing ${missing.joinToString(", ")}"
                continue
            }
            val inst = installed.getOrPut(manifest.packageName) { installedVersion(context, manifest.packageName) }
            entries += CatalogEntry(manifest, Compatibility.check(manifest, device, inst))
        }
        val packages = entries.groupBy { it.manifest.packageName }.map { (pkg, list) ->
            val sorted = list.sortedByDescending { it.manifest.versionCode }
            CatalogPackage(pkg, sorted.first().manifest.label, sorted)
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        return Catalog(packages, problems, files)
    }

    fun installedVersion(context: Context, packageName: String): InstalledVersion? {
        val code = InstalledApps.versionCode(context, packageName) ?: return null
        return InstalledVersion(code, InstalledApps.signers(context, packageName))
    }
}
