// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.backup

import android.content.Context
import android.net.Uri
import com.stowbox.BuildConfig
import com.stowbox.core.BackupManifest
import com.stowbox.core.BackupNames
import com.stowbox.core.CreatedBy
import com.stowbox.core.HashingCopy
import com.stowbox.core.ManifestFile
import com.stowbox.core.ManifestJson
import com.stowbox.data.InstalledApp
import com.stowbox.data.InstalledApps
import com.stowbox.data.SafEntry
import com.stowbox.data.SafFolder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Copies one installed app's APKs into the flat backup folder and writes its manifest last. */
class BackupWriter(private val context: Context, private val folder: SafFolder) {

    interface Listener {
        fun file(index: Int, count: Int)
        fun bytes(appDone: Long)
    }

    private data class Source(val path: String, val split: String?, val target: String)

    /**
     * [existing] is the folder listing; it is updated with what this call writes and deletes.
     * Blocking I/O: call on Dispatchers.IO. On failure or cancel, every file this call created is
     * deleted again and the exception is rethrown.
     */
    suspend fun backUp(app: InstalledApp, existing: MutableMap<String, SafEntry>, listener: Listener): BackupManifest {
        val pkg = app.packageName
        val code = app.versionCode
        val sources = listOf(Source(app.sourceDir, null, BackupNames.base(pkg, code))) +
            app.splitPaths.mapIndexed { i, path ->
                Source(path, app.splitNames[i], BackupNames.split(File(path).name, pkg, code))
            }
        val manifestName = BackupNames.manifest(pkg, code)
        // A rewrite of this version starts by dropping its manifest, so a half rewrite never counts as a backup.
        existing.remove(manifestName)?.let { folder.delete(it.uri) }
        (sources.map { it.target } + manifestName).forEach { name ->
            existing.remove(BackupNames.partial(name))?.let { folder.delete(it.uri) }
        }

        val created = mutableListOf<Uri>()
        try {
            val files = ArrayList<ManifestFile>(sources.size)
            var appDone = 0L
            sources.forEachIndexed { i, src ->
                listener.file(i, sources.size)
                val before = appDone
                val hashed = writeFile(src.target, existing, created) { out ->
                    FileInputStream(src.path).use { input ->
                        HashingCopy.copy(input, out) { listener.bytes(before + it) }
                    }
                }
                appDone += hashed.size
                files += ManifestFile(src.target, src.split, hashed.size, hashed.sha256)
            }
            if (InstalledApps.versionCode(context, pkg) != code) {
                throw IOException("${app.label} was updated or removed during the backup")
            }
            val (minSdk, targetSdk) = InstalledApps.sdkRange(context, pkg)
            val manifest = BackupManifest(
                createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                createdBy = CreatedBy(versionName = BuildConfig.VERSION_NAME, source = CreatedBy.SOURCE_DEVICE),
                packageName = pkg,
                label = app.label,
                versionName = app.versionName,
                versionCode = code,
                installer = InstalledApps.installer(context, pkg),
                minSdk = minSdk,
                targetSdk = targetSdk,
                signers = InstalledApps.signers(context, pkg),
                nativeAbis = InstalledApps.nativeAbis(app.sourceDir),
                files = files,
                device = InstalledApps.device(context),
            )
            val bytes = ManifestJson.encode(manifest).toByteArray()
            writeFile(manifestName, existing, created) { out -> HashingCopy.copy(ByteArrayInputStream(bytes), out) }
            return manifest
        } catch (t: Throwable) {
            withContext(NonCancellable) {
                created.forEach { folder.delete(it) }
                existing.values.removeAll { it.uri in created }
            }
            throw t
        }
    }

    /** Writes [name] through a hidden `.part` file, then replaces any file of that name. */
    private suspend fun writeFile(
        name: String,
        existing: MutableMap<String, SafEntry>,
        created: MutableList<Uri>,
        write: suspend (java.io.OutputStream) -> com.stowbox.core.Hashed,
    ): com.stowbox.core.Hashed {
        val partName = BackupNames.partial(name)
        val part = folder.create(partName)
        created += part
        val hashed = folder.openWrite(part).use { write(it) }
        existing.remove(name)?.let { folder.delete(it.uri) }
        val final = folder.rename(part, name)
        created[created.indexOf(part)] = final
        existing[name] = SafEntry(name, hashed.size, final)
        return hashed
    }
}
