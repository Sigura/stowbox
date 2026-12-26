// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.install

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.stowbox.core.BackupManifest
import com.stowbox.core.HashingCopy
import com.stowbox.data.SafEntry
import com.stowbox.data.SafFolder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface ItemStatus {
    data object Waiting : ItemStatus
    data class Writing(val done: Long, val total: Long) : ItemStatus
    /** The system confirmation is due; the screen opens [intent]. */
    data class NeedsConfirmation(val intent: Intent, val shown: Boolean) : ItemStatus
    data object Installing : ItemStatus
    data class Installed(val message: String?) : ItemStatus
    data class Failed(val status: String, val message: String?) : ItemStatus
    data object Skipped : ItemStatus
}

data class QueueItem(val manifest: BackupManifest, val status: ItemStatus = ItemStatus.Waiting)

data class QueueState(val id: Long, val items: List<QueueItem>, val running: Boolean) {
    val current: Int get() = items.indexOfFirst { it.status !is ItemStatus.Waiting && !it.status.isFinal() }.takeIf { it >= 0 } ?: -1
}

fun ItemStatus.isFinal() = this is ItemStatus.Installed || this is ItemStatus.Failed || this is ItemStatus.Skipped

/**
 * Installs backups one after another, each with a single PackageInstaller session holding the
 * base and every split. Each file is hashed while it is written into the session; a mismatch
 * abandons the session before anything is committed.
 */
object RestoreQueue {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<QueueState?>(null)
    val state: StateFlow<QueueState?> = _state.asStateFlow()
    private var job: Job? = null
    private var nextId = 1L
    private var skipCurrent: CompletableDeferred<Unit>? = null

    val isRunning: Boolean get() = _state.value?.running == true

    @Synchronized
    fun start(context: Context, folder: SafFolder, files: Map<String, SafEntry>, manifests: List<BackupManifest>): Boolean {
        if (isRunning || manifests.isEmpty()) return false
        val id = nextId++
        _state.value = QueueState(id, manifests.map { QueueItem(it) }, running = true)
        val app = context.applicationContext
        job = scope.launch { run(app, id, folder, files) }
        return true
    }

    /** Stops the queue; the current session is abandoned and the rest are skipped. */
    fun cancel() {
        job?.cancel()
    }

    /** Gives up on the app waiting for confirmation (the dialog was dismissed without an answer). */
    fun skipCurrent() {
        skipCurrent?.complete(Unit)
    }

    fun markConfirmationShown(index: Int) {
        val id = _state.value?.id ?: return
        setStatus(id, index) { s -> if (s is ItemStatus.NeedsConfirmation) s.copy(shown = true) else s }
    }

    fun clear() {
        if (!isRunning) _state.value = null
    }

    private fun setStatus(id: Long, index: Int, change: (ItemStatus) -> ItemStatus) {
        _state.update { s ->
            if (s == null || s.id != id) s else s.copy(items = s.items.mapIndexed { i, it -> if (i == index) it.copy(status = change(it.status)) else it })
        }
    }

    private suspend fun run(context: Context, id: Long, folder: SafFolder, files: Map<String, SafEntry>) {
        val count = _state.value?.items?.size ?: 0
        var index = 0
        try {
            while (index < count) {
                val manifest = _state.value?.takeIf { it.id == id }?.items?.get(index)?.manifest ?: return
                val result = try {
                    installOne(context, id, index, folder, files, manifest)
                } catch (e: IOException) {
                    ItemStatus.Failed("not installed", e.message)
                } catch (e: SecurityException) {
                    ItemStatus.Failed("not installed", e.message)
                }
                setStatus(id, index) { result }
                index++
            }
        } catch (e: CancellationException) {
            for (i in index until count) setStatus(id, i) { if (it.isFinal()) it else ItemStatus.Skipped }
            throw e
        } finally {
            _state.update { if (it?.id == id) it.copy(running = false) else it }
        }
    }

    private suspend fun installOne(
        context: Context,
        id: Long,
        index: Int,
        folder: SafFolder,
        files: Map<String, SafEntry>,
        manifest: BackupManifest,
    ): ItemStatus {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(manifest.packageName)
            setSize(manifest.totalSize)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE)
        }
        val sessionId = installer.createSession(params)
        val events = InstallEvents.open(sessionId)
        var answered = false
        try {
            installer.openSession(sessionId).use { session ->
                var done = 0L
                for (file in manifest.files) {
                    val entry = files[file.name] ?: throw IOException("${file.name} is missing from the folder")
                    val before = done
                    val hashed = folder.openRead(entry.uri).use { input ->
                        session.openWrite(file.name, 0, file.size).use { out ->
                            HashingCopy.copy(input, out) { setStatus(id, index) { _ -> ItemStatus.Writing(before + it, manifest.totalSize) } }
                                .also { session.fsync(out) }
                        }
                    }
                    if (hashed.sha256 != file.sha256 || hashed.size != file.size) {
                        return ItemStatus.Failed(
                            "hash mismatch",
                            "${file.name}: SHA-256 ${hashed.sha256} (${hashed.size} bytes), the manifest says ${file.sha256} (${file.size} bytes)",
                        )
                    }
                    done += hashed.size
                }
                setStatus(id, index) { ItemStatus.Installing }
                session.commit(statusReceiver(context, sessionId).intentSender)
            }
            while (true) {
                val skip = CompletableDeferred<Unit>().also { skipCurrent = it }
                val event = select<InstallEvent?> {
                    events.onReceive { it }
                    skip.onAwait { null }
                } ?: return ItemStatus.Skipped
                when (event.status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val intent = event.userAction ?: return ItemStatus.Failed(InstallEvents.statusName(event.status), "no confirmation screen was given")
                        setStatus(id, index) { ItemStatus.NeedsConfirmation(intent, shown = false) }
                    }
                    PackageInstaller.STATUS_SUCCESS -> {
                        answered = true
                        return ItemStatus.Installed(event.message)
                    }
                    else -> {
                        answered = true
                        return ItemStatus.Failed(InstallEvents.statusName(event.status), event.message)
                    }
                }
            }
        } finally {
            skipCurrent = null
            InstallEvents.close(sessionId)
            withContext(NonCancellable) {
                // Not answered: failed while writing, skipped at the confirmation, or cancelled.
                if (!answered) {
                    try {
                        installer.abandonSession(sessionId)
                    } catch (e: SecurityException) {
                        // The session is already finished and gone.
                    }
                }
            }
        }
    }

    private fun statusReceiver(context: Context, sessionId: Int): PendingIntent {
        val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
        // Mutable: PackageInstaller adds the status extras.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(context, sessionId, intent, flags)
    }
}
