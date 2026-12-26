// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

data class DownloadRequest(val packageName: String, val label: String, val versionCode: Long, val estimatedSize: Long)

/**
 * Downloads apps one at a time, the files of each in plan order. [resolve] is called for every
 * app right before its files, because Play's URLs expire; [finish] writes the manifest once all
 * of an app's files are in. Errors of one app (any [IOException]) are its result, and the queue
 * goes on; cancelling stops at once and leaves `.part` files for a later resume.
 */
class DownloadQueue(
    private val transport: Transport,
    private val store: PartStore,
    private val resolve: suspend (DownloadRequest) -> List<PlannedFile>,
    private val finish: suspend (DownloadRequest, List<Downloaded>) -> Unit,
) {
    suspend fun run(
        requests: List<DownloadRequest>,
        onProgress: (JobProgress) -> Unit = {},
        onResult: (AppResult) -> Unit = {},
    ): List<AppResult> {
        val tracker = ProgressTracker(requests.map { it.label }, requests.map { it.estimatedSize })
        val results = mutableListOf<AppResult>()
        for ((i, req) in requests.withIndex()) {
            currentCoroutineContext().ensureActive()
            onProgress(tracker.startApp(i, 0, req.estimatedSize))
            val outcome = try {
                val files = resolve(req)
                val total = files.sumOf { it.size }
                onProgress(tracker.startApp(i, files.size, total))
                val done = ArrayList<Downloaded>(files.size)
                var before = 0L
                files.forEachIndexed { f, file ->
                    onProgress(tracker.startFile(f))
                    val base = before
                    done += Downloader.download(file, transport, store) { onProgress(tracker.bytes(base + it)) }
                    before += file.size
                }
                finish(req, done)
                Outcome.Done(done.size, done.sumOf { it.size })
            } catch (e: CancellationException) {
                val r = AppResult(req.packageName, req.label, req.versionCode, Outcome.Cancelled)
                results += r
                onResult(r)
                throw e
            } catch (e: IOException) {
                Outcome.Failed(e.message ?: e.javaClass.simpleName)
            }
            val r = AppResult(req.packageName, req.label, req.versionCode, outcome)
            results += r
            onResult(r)
            onProgress(tracker.finishApp(if (outcome is Outcome.Done) outcome.bytes else 0))
        }
        return results
    }
}

/** Play's newer versions of installed apps, for the update check. */
object UpdateCheck {
    data class Installed(val packageName: String, val label: String, val versionCode: Long)
    data class Available(val packageName: String, val versionCode: Long, val versionName: String)
    data class Update(val packageName: String, val label: String, val installed: Long, val available: Long, val versionName: String)

    fun updates(installed: List<Installed>, play: List<Available>): List<Update> {
        val byPkg = play.associateBy { it.packageName }
        return installed.mapNotNull { app ->
            val p = byPkg[app.packageName] ?: return@mapNotNull null
            if (p.versionCode > app.versionCode) Update(app.packageName, app.label, app.versionCode, p.versionCode, p.versionName) else null
        }
    }

    fun <T> batches(items: List<T>, size: Int = 50): List<List<T>> = items.chunked(size)
}

object PlayQuery {
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /** Whether the Play field's text is a package name to open rather than words to search for. */
    fun isPackageName(text: String): Boolean = packageName.matches(text.trim())
}

object PlayCertificate {
    /** The `ch` value Play's delivery wants: SHA-1 of the signing certificate's DER bytes, URL-safe Base64 without padding. */
    fun hash(der: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-1").digest(der))
}
