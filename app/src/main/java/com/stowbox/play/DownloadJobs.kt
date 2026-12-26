// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.play

import android.content.Context
import com.aurora.gplayapi.model.App
import com.stowbox.BuildConfig
import com.stowbox.core.AppResult
import com.stowbox.core.BackupManifest
import com.stowbox.core.BackupNames
import com.stowbox.core.CreatedBy
import com.stowbox.core.DownloadPlan
import com.stowbox.core.DownloadQueue
import com.stowbox.core.DownloadRequest
import com.stowbox.core.JobProgress
import com.stowbox.core.ManifestFile
import com.stowbox.core.ManifestJson
import com.stowbox.core.Outcome
import com.stowbox.core.PartStore
import com.stowbox.core.Transport
import com.stowbox.core.TransportResponse
import com.stowbox.data.InstalledApps
import com.stowbox.data.SafEntry
import com.stowbox.data.SafFolder
import com.stowbox.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.temporal.ChronoUnit

data class DownloadState(
    val id: Long,
    val running: Boolean,
    val progress: JobProgress?,
    val results: List<AppResult>,
    /** Manifests written by this job, so the screen can offer Install. */
    val manifests: List<BackupManifest>,
    val error: String? = null,
)

/** OkHttp GET with `Range` for resumes and Play's download cookies. Blocking I/O on Dispatchers.IO. */
private object OkTransport : Transport {
    override suspend fun get(url: String, from: Long): TransportResponse = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).apply {
            if (from > 0) header("Range", "bytes=$from-")
            PlayRepository.cookies[url]?.let { header("Cookie", it) }
        }.build()
        val call = PlayRepository.http.newCall(req)
        currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) call.cancel() }
        val resp = call.execute()
        val start = resp.header("Content-Range")?.removePrefix("bytes ")?.substringBefore('-')?.toLongOrNull()
        TransportResponse(resp.code, if (resp.code == 206) start else null, resp.body.byteStream(), resp.message)
    }
}

/** `.part` files and their targets in the flat backup folder. */
private class SafPartStore(private val folder: SafFolder) : PartStore {
    private val entries: MutableMap<String, SafEntry> = folder.list().toMutableMap()

    private fun part(target: String) = BackupNames.partial(target)

    override fun partSize(target: String): Long = entries[part(target)]?.size?.coerceAtLeast(0) ?: 0

    override fun readPart(target: String): InputStream = folder.openRead(entries.getValue(part(target)).uri)

    override fun writePart(target: String, append: Boolean): OutputStream {
        val name = part(target)
        val uri = entries[name]?.uri ?: folder.create(name)
        val out = folder.openWrite(uri, append)
        return object : OutputStream() {
            var written = if (append) entries[name]?.size?.coerceAtLeast(0) ?: 0 else 0L
            override fun write(b: Int) {
                out.write(b)
                written++
            }
            override fun write(b: ByteArray, off: Int, len: Int) {
                out.write(b, off, len)
                written += len
            }
            override fun flush() = out.flush()
            override fun close() {
                out.close()
                entries[name] = SafEntry(name, written, uri)
            }
        }
    }

    override fun deletePart(target: String) {
        entries.remove(part(target))?.let { folder.delete(it.uri) }
    }

    override fun commit(target: String) {
        val p = entries.remove(part(target)) ?: throw IOException("$target: the part file is gone")
        entries.remove(target)?.let { folder.delete(it.uri) }
        val uri = folder.rename(p.uri, target)
        entries[target] = SafEntry(target, p.size, uri)
    }

    fun put(name: String, bytes: ByteArray) {
        val partName = BackupNames.partial(name)
        entries.remove(partName)?.let { folder.delete(it.uri) }
        val uri = folder.create(partName)
        folder.openWrite(uri).use { it.write(bytes) }
        entries.remove(name)?.let { folder.delete(it.uri) }
        entries[name] = SafEntry(name, bytes.size.toLong(), folder.rename(uri, name))
    }
}

/** "2 downloaded, 1 failed", "Cancelled", or the job's error. */
fun DownloadState.summary(): String = error ?: listOfNotNull(
    results.count { it.outcome is Outcome.Done }.takeIf { it > 0 }?.let { "$it downloaded" },
    results.count { it.outcome is Outcome.Skipped }.takeIf { it > 0 }?.let { "$it skipped" },
    results.count { it.outcome is Outcome.Failed }.takeIf { it > 0 }?.let { "$it failed" },
    results.count { it.outcome == Outcome.Cancelled }.takeIf { it > 0 }?.let { "$it cancelled" },
).joinToString(", ").ifEmpty { "Cancelled" }

/** The one download job of the process, run like [com.stowbox.backup.BackupJobs]. */
object DownloadJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<DownloadState?>(null)
    val state: StateFlow<DownloadState?> = _state.asStateFlow()
    private var job: Job? = null
    private var nextId = 1L
    private var requested: List<App> = emptyList()

    val isRunning: Boolean get() = _state.value?.running == true

    @Synchronized
    fun start(context: Context, apps: List<App>): Boolean {
        if (isRunning || apps.isEmpty()) return false
        val app = context.applicationContext
        val id = nextId++
        requested = apps
        _state.value = DownloadState(id, true, null, emptyList(), emptyList())
        DownloadService.start(app)
        job = scope.launch { run(app, id, apps) }
        return true
    }

    fun cancel() {
        job?.cancel()
    }

    /** Apps of the finished job that didn't download: failed, cancelled, or not reached. */
    fun unfinished(): List<App> {
        val s = _state.value?.takeIf { !it.running } ?: return emptyList()
        val done = s.results.filter { it.outcome is Outcome.Done || it.outcome is Outcome.Skipped }.mapTo(HashSet()) { it.packageName }
        return requested.filter { it.packageName !in done }
    }

    fun clear() {
        if (!isRunning) _state.value = null
    }

    private fun update(id: Long, change: (DownloadState) -> DownloadState) =
        _state.update { if (it != null && it.id == id) change(it) else it }

    private suspend fun run(context: Context, id: Long, apps: List<App>) {
        try {
            val uri = Settings(context).folder() ?: throw IOException("Pick a backup folder first")
            val folder = SafFolder(context, uri)
            val store = SafPartStore(folder)
            val profile = PlayRepository.profile(context, PlayRepository.profileId.value)
            val byPkg = apps.associateBy { it.packageName }
            val queue = DownloadQueue(
                OkTransport, store,
                resolve = { req ->
                    val app = byPkg.getValue(req.packageName)
                    DownloadPlan.plan(app.packageName, app.versionCode, PlayRepository.files(app, InstalledApps.playCertificateHash(context, app.packageName)))
                },
                finish = { req, files ->
                    val app = byPkg.getValue(req.packageName)
                    val manifest = BackupManifest(
                        createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
                        createdBy = CreatedBy(versionName = BuildConfig.VERSION_NAME, source = CreatedBy.SOURCE_PLAY),
                        packageName = app.packageName,
                        label = app.displayName.ifBlank { app.packageName },
                        versionName = app.versionName.ifBlank { null },
                        versionCode = app.versionCode,
                        minSdk = app.minSdk.coerceAtLeast(1),
                        targetSdk = app.targetSdk,
                        files = files.map { ManifestFile(it.file.target, it.file.split, it.size, it.sha256) },
                        device = profile.deviceInfo(),
                    )
                    val name = BackupNames.manifest(app.packageName, app.versionCode)
                    store.put(name, ManifestJson.encode(manifest).toByteArray())
                    update(id) { it.copy(manifests = it.manifests + manifest) }
                },
            )
            val requests = apps.map { DownloadRequest(it.packageName, it.displayName.ifBlank { it.packageName }, it.versionCode, it.size) }
            queue.run(
                requests,
                onProgress = { p -> update(id) { it.copy(progress = p) } },
                onResult = { r -> update(id) { it.copy(results = it.results + r) } },
            )
            update(id) { it.copy(running = false) }
        } catch (e: CancellationException) {
            update(id) { it.copy(running = false) }
            throw e
        } catch (e: IOException) {
            update(id) { it.copy(running = false, error = e.message) }
        }
    }
}
