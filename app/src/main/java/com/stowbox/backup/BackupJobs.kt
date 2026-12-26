// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.backup

import android.content.Context
import com.stowbox.core.AppResult
import com.stowbox.core.ChangedOnly
import com.stowbox.core.JobProgress
import com.stowbox.core.Outcome
import com.stowbox.core.ProgressTracker
import com.stowbox.data.InstalledApp
import com.stowbox.data.SafFolder
import com.stowbox.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

data class BackupState(
    val id: Long,
    val running: Boolean,
    val changedOnly: Boolean,
    val progress: JobProgress?,
    val results: List<AppResult>,
    /** Why the whole job stopped early (no folder, folder gone), or null. */
    val error: String? = null,
)

/**
 * The one backup job of the process. It lives outside any screen, so it goes on when the screen
 * is closed; [BackupService] keeps the process in the foreground meanwhile.
 */
object BackupJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<BackupState?>(null)
    val state: StateFlow<BackupState?> = _state.asStateFlow()
    private var job: Job? = null
    private var nextId = 1L

    val isRunning: Boolean get() = _state.value?.running == true

    /** Starts a job unless one is running; returns false if one was. */
    @Synchronized
    fun start(context: Context, apps: List<InstalledApp>, changedOnly: Boolean, foreground: Boolean = true): Boolean {
        if (isRunning) return false
        val app = context.applicationContext
        val id = nextId++
        _state.value = BackupState(id, running = true, changedOnly = changedOnly, progress = null, results = emptyList())
        if (foreground) BackupService.start(app)
        job = scope.launch { run(app, id, apps, changedOnly) }
        return true
    }

    /** Runs a job in the caller's coroutine (the scheduled worker); returns its results. */
    suspend fun runNow(context: Context, apps: List<InstalledApp>, changedOnly: Boolean): BackupState? {
        val id = synchronized(this) {
            if (isRunning) return null
            nextId++.also { _state.value = BackupState(it, true, changedOnly, null, emptyList()) }
        }
        run(context.applicationContext, id, apps, changedOnly)
        return _state.value
    }

    fun cancel() {
        job?.cancel()
    }

    fun clear() {
        if (!isRunning) _state.value = null
    }

    private fun update(id: Long, change: (BackupState) -> BackupState) {
        while (true) {
            val cur = _state.value ?: return
            // A finished job must not write over the job that replaced it.
            if (cur.id != id) return
            if (_state.compareAndSet(cur, change(cur))) return
        }
    }

    private suspend fun run(context: Context, id: Long, apps: List<InstalledApp>, changedOnly: Boolean) {
        val results = mutableListOf<AppResult>()
        try {
            val uri = Settings(context).folder() ?: throw IOException("Pick a backup folder first")
            val folder = SafFolder(context, uri)
            val existing = folder.list().toMutableMap()
            val writer = BackupWriter(context, folder)
            val tracker = ProgressTracker(apps.map { it.label }, apps.map { it.size })
            for ((i, app) in apps.withIndex()) {
                currentCoroutineContext().ensureActive()
                val files = 1 + app.splitPaths.size
                update(id) { it.copy(progress = tracker.startApp(i, files, app.size)) }
                val outcome = try {
                    val skip = if (changedOnly) {
                        ChangedOnly.decide(app.packageName, app.versionCode, existing.mapValues { it.value.size }) { name ->
                            folder.openRead(existing.getValue(name).uri).bufferedReader().use { it.readText() }
                        } as? ChangedOnly.Decision.Skip
                    } else {
                        null
                    }
                    if (skip != null) {
                        Outcome.Skipped(skip.reason)
                    } else {
                        val m = writer.backUp(app, existing, object : BackupWriter.Listener {
                            override fun file(index: Int, count: Int) = update(id) { it.copy(progress = tracker.startFile(index)) }
                            override fun bytes(appDone: Long) = update(id) { it.copy(progress = tracker.bytes(appDone)) }
                        })
                        Outcome.Done(m.files.size, m.totalSize)
                    }
                } catch (e: IOException) {
                    Outcome.Failed(e.message ?: e.javaClass.simpleName)
                } catch (e: SecurityException) {
                    Outcome.Failed(e.message ?: e.javaClass.simpleName)
                }
                results += AppResult(app.packageName, app.label, app.versionCode, outcome)
                val p = tracker.finishApp(if (outcome is Outcome.Done) outcome.bytes else 0L)
                update(id) { it.copy(progress = p, results = results.toList()) }
            }
            update(id) { it.copy(running = false, results = results.toList()) }
        } catch (e: CancellationException) {
            val current = _state.value?.progress
            if (current != null && results.size < apps.size) {
                val app = apps[results.size]
                results += AppResult(app.packageName, app.label, app.versionCode, Outcome.Cancelled)
            }
            update(id) { it.copy(running = false, results = results.toList()) }
            throw e
        } catch (e: IOException) {
            update(id) { it.copy(running = false, results = results.toList(), error = e.message) }
        }
    }
}
