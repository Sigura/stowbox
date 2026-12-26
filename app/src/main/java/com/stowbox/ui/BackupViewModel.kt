// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.stowbox.backup.BackupJobs
import com.stowbox.backup.BackupState
import com.stowbox.core.BackupNames
import com.stowbox.data.InstalledApp
import com.stowbox.data.InstalledApps
import com.stowbox.data.SafFolder
import com.stowbox.data.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class FolderInfo(val uri: Uri, val name: String, val accessible: Boolean)

class BackupViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val settings = Settings(app)

    private val _apps = MutableStateFlow<List<InstalledApp>?>(null)
    val apps: StateFlow<List<InstalledApp>?> = _apps.asStateFlow()

    private val _folder = MutableStateFlow<FolderInfo?>(null)
    val folder: StateFlow<FolderInfo?> = _folder.asStateFlow()

    /** Manifest names in the folder, to mark apps whose installed version is backed up. */
    private val _backedUp = MutableStateFlow<Set<String>>(emptySet())
    val backedUp: StateFlow<Set<String>> = _backedUp.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val selected: StateFlow<List<String>> = saved.getStateFlow<List<String>>(KEY_SELECTED, ArrayList())
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val notBackedUpOnly: StateFlow<Boolean> = saved.getStateFlow(KEY_NOT_BACKED_UP, false)

    val job: StateFlow<BackupState?> = BackupJobs.state

    init {
        refreshApps()
        viewModelScope.launch {
            settings.backupFolder.collect { uri -> readFolder(uri) }
        }
        // After a job ends, the folder has new files.
        viewModelScope.launch {
            BackupJobs.state.filterNotNull().distinctUntilChangedBy { it.id to it.running }.collect { s ->
                if (!s.running) readFolder(_folder.value?.uri)
            }
        }
    }

    fun refreshApps() {
        viewModelScope.launch {
            _apps.value = withContext(Dispatchers.IO) { InstalledApps.list(getApplication()) }
        }
    }

    private suspend fun readFolder(uri: Uri?) {
        if (uri == null) {
            _folder.value = null
            _backedUp.value = emptySet()
            return
        }
        withContext(Dispatchers.IO) {
            val folder = SafFolder(getApplication(), uri)
            val ok = settings.hasPermission(uri)
            _folder.value = FolderInfo(uri, folder.displayName(), ok)
            _backedUp.value = if (!ok) {
                emptySet()
            } else {
                try {
                    folder.list().keys.filterTo(HashSet()) { BackupNames.parseManifest(it) != null }
                } catch (e: IOException) {
                    _message.value = e.message
                    emptySet()
                }
            }
        }
    }

    fun setFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                settings.setBackupFolder(uri)
            } catch (e: SecurityException) {
                _message.value = "Couldn't keep access to that folder: ${e.message}"
            }
        }
    }

    fun setQuery(q: String) {
        saved[KEY_QUERY] = q
    }

    fun setNotBackedUpOnly(on: Boolean) {
        saved[KEY_NOT_BACKED_UP] = on
    }

    fun toggle(packageName: String) {
        val cur = selected.value
        saved[KEY_SELECTED] = ArrayList(if (packageName in cur) cur - packageName else cur + packageName)
    }

    fun selectAll(packages: List<String>) {
        saved[KEY_SELECTED] = ArrayList((selected.value + packages).distinct())
    }

    fun clearSelection() {
        saved[KEY_SELECTED] = ArrayList<String>()
    }

    fun backUp(apps: List<InstalledApp>, changedOnly: Boolean) {
        if (_folder.value?.accessible != true) {
            _message.value = "Pick a backup folder first"
            return
        }
        if (!BackupJobs.start(getApplication(), apps, changedOnly)) _message.value = "A backup is already running"
    }

    fun backUpSelected() {
        val chosen = selected.value.toSet()
        backUp(_apps.value.orEmpty().filter { it.packageName in chosen }, changedOnly = false)
    }

    fun cancel() = BackupJobs.cancel()

    fun dismissJob() = BackupJobs.clear()

    fun dismissMessage() {
        _message.value = null
    }

    private companion object {
        const val KEY_SELECTED = "selected"
        const val KEY_QUERY = "query"
        const val KEY_NOT_BACKED_UP = "not_backed_up_only"
    }
}
