// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

/** "Back up changed only": whether an installed app version is already in the folder (docs/MANIFEST.md). */
object ChangedOnly {
    sealed interface Decision {
        val reason: String

        data class BackUp(override val reason: String) : Decision
        data class Skip(override val reason: String) : Decision
    }

    /**
     * [folderSizes] maps every file name in the backup folder to its size (-1 if the provider doesn't
     * know it). [readManifest] reads the manifest file's text; it is called only when the file exists.
     */
    fun decide(
        packageName: String,
        versionCode: Long,
        folderSizes: Map<String, Long>,
        readManifest: (String) -> String,
    ): Decision {
        val name = BackupNames.manifest(packageName, versionCode)
        if (name !in folderSizes) return Decision.BackUp("no backup of version $versionCode yet")
        val manifest = try {
            ManifestJson.decode(readManifest(name))
        } catch (e: ManifestException) {
            return Decision.BackUp("$name is unreadable: ${e.message}")
        }
        if (manifest.packageName != packageName || manifest.versionCode != versionCode) {
            return Decision.BackUp("$name describes ${manifest.packageName} ${manifest.versionCode}")
        }
        for (file in manifest.files) {
            val size = folderSizes[file.name] ?: return Decision.BackUp("${file.name} is missing")
            if (size >= 0 && size != file.size) {
                return Decision.BackUp("${file.name} is $size bytes, the manifest says ${file.size}")
            }
        }
        return Decision.Skip("version $versionCode is already backed up")
    }
}

/** Clean-up of a backup folder: each package keeps its newest versions. */
object Prune {
    /** The versions to delete so that each package keeps its [keep] highest versionCodes. */
    fun oldVersions(manifests: List<BackupManifest>, keep: Int): List<BackupManifest> {
        require(keep >= 1)
        return manifests.groupBy { it.packageName }.values.flatMap { versions -> versions.sortedByDescending { it.versionCode }.drop(keep) }
    }

    /** What to delete for [manifest], manifest first, so a half-deleted version never counts as a backup. */
    fun fileNames(manifest: BackupManifest): List<String> =
        listOf(BackupNames.manifest(manifest.packageName, manifest.versionCode)) + manifest.files.map { it.name }
}
