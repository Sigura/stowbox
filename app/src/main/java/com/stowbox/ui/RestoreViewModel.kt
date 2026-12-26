// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.stowbox.data.BackupCatalog
import com.stowbox.data.Catalog
import com.stowbox.data.SafFolder
import com.stowbox.data.Settings
import com.stowbox.install.QueueState
import com.stowbox.install.RestoreQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class RestoreViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val settings = Settings(app)

    private val _catalog = MutableStateFlow<Catalog?>(null)
    val catalog: StateFlow<Catalog?> = _catalog.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _folderName = MutableStateFlow<String?>(null)
    val folderName: StateFlow<String?> = _folderName.asStateFlow()

    /** "package:versionCode" of each chosen backup. */
    val chosen: StateFlow<List<String>> = saved.getStateFlow<List<String>>(KEY_CHOSEN, ArrayList())
    private val otherFolder: Uri? get() = saved.get<String>(KEY_FOLDER)?.let(Uri::parse)

    val queue: StateFlow<QueueState?> = RestoreQueue.state
    private var loadJob: Job? = null

    init {
        reload()
        // An install changes the marks (Older installed → Same version).
        viewModelScope.launch {
            RestoreQueue.state.filterNotNull().distinctUntilChangedBy { it.id to it.running }.collect { if (!it.running) reload() }
        }
    }

    private suspend fun folderUri(): Uri? = otherFolder ?: settings.backupFolder.first()

    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val uri = folderUri()
            if (uri == null) {
                _catalog.value = null
                _error.value = "Pick a folder with backups"
                return@launch
            }
            _loading.value = true
            _error.value = null
            try {
                withContext(Dispatchers.IO) {
                    val folder = SafFolder(getApplication(), uri)
                    _folderName.value = folder.displayName()
                    _catalog.value = BackupCatalog.read(getApplication(), folder)
                }
            } catch (e: IOException) {
                _error.value = e.message
                _catalog.value = null
            } catch (e: SecurityException) {
                _error.value = "No access to the folder: ${e.message}"
                _catalog.value = null
            } finally {
                _loading.value = false
            }
        }
    }

    fun useFolder(uri: Uri) {
        saved[KEY_FOLDER] = uri.toString()
        saved[KEY_CHOSEN] = ArrayList<String>()
        reload()
    }

    fun useBackupFolder() {
        saved.remove<String>(KEY_FOLDER)
        saved[KEY_CHOSEN] = ArrayList<String>()
        reload()
    }

    val usingOtherFolder: Boolean get() = otherFolder != null

    fun toggle(packageName: String, versionCode: Long) {
        val key = "$packageName:$versionCode"
        val rest = chosen.value.filterNot { it.substringBeforeLast(':') == packageName }
        saved[KEY_CHOSEN] = ArrayList(if (key in chosen.value) rest else rest + key)
    }

    fun chooseAllInstallable() {
        val c = _catalog.value ?: return
        saved[KEY_CHOSEN] = ArrayList(c.packages.mapNotNull { p -> p.versions.firstOrNull { it.check.worthInstalling }?.let { "${p.packageName}:${it.manifest.versionCode}" } })
    }

    fun clearChoice() {
        saved[KEY_CHOSEN] = ArrayList<String>()
    }

    fun install() {
        val c = _catalog.value ?: return
        val keys = chosen.value.toSet()
        val manifests = c.packages.flatMap { it.versions }.map { it.manifest }.filter { "${it.packageName}:${it.versionCode}" in keys }
        viewModelScope.launch {
            val uri = folderUri() ?: return@launch
            if (RestoreQueue.start(getApplication(), SafFolder(getApplication(), uri), c.files, manifests)) clearChoice()
        }
    }

    fun cancel() = RestoreQueue.cancel()
    fun skipCurrent() = RestoreQueue.skipCurrent()
    fun dismissQueue() = RestoreQueue.clear()

    private companion object {
        const val KEY_CHOSEN = "chosen"
        const val KEY_FOLDER = "other_folder"
    }
}
