// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import android.app.Application
import android.content.ClipData
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aurora.gplayapi.model.App
import com.stowbox.core.BackupManifest
import com.stowbox.core.BackupNames
import com.stowbox.core.ManifestException
import com.stowbox.core.ManifestJson
import com.stowbox.core.UpdateCheck
import com.stowbox.data.InstalledApps
import com.stowbox.data.SafFolder
import com.stowbox.data.Settings
import com.stowbox.install.RestoreQueue
import com.stowbox.play.DownloadJobs
import com.stowbox.play.DownloadState
import com.stowbox.play.PlayError
import com.stowbox.play.PlayRepository
import com.stowbox.play.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

data class Details(
    val app: App,
    /** null while the purchase history is being read, or for a free app. */
    val owned: Boolean?,
    val installedVersionCode: Long?,
    /** This version's manifest in the backup folder, if it was downloaded already. */
    val downloaded: BackupManifest?,
) {
    val canDownload: Boolean get() = app.isFree || owned == true
}

/** Whether Play serves [versionCode]: the file count and size, or Play's refusal. */
data class VersionCheck(val versionCode: Long, val ok: Boolean, val text: String)

data class UpdateRow(val update: UpdateCheck.Update, val app: App)

class PlayViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    val email: StateFlow<String?> = PlayRepository.email
    val profileId: StateFlow<String> = PlayRepository.profileId
    val download: StateFlow<DownloadState?> = DownloadJobs.state

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _details = MutableStateFlow<Details?>(null)
    val details: StateFlow<Details?> = _details.asStateFlow()
    /** null until a search ran. */
    private val _results = MutableStateFlow<List<App>?>(null)
    val results: StateFlow<List<App>?> = _results.asStateFlow()
    private val _versionCheck = MutableStateFlow<VersionCheck?>(null)
    val versionCheck: StateFlow<VersionCheck?> = _versionCheck.asStateFlow()
    private val _updates = MutableStateFlow<List<UpdateRow>?>(null)
    val updates: StateFlow<List<UpdateRow>?> = _updates.asStateFlow()

    private var work: Job? = null

    init {
        viewModelScope.launch {
            PlayRepository.init(ctx)?.let { _error.value = it }
            _profiles.value = PlayRepository.profiles(ctx)
            if (PlayRepository.signedIn) {
                launchTask("Checking the stored sign-in") {
                    if (!PlayRepository.validate()) {
                        PlayRepository.signOut()
                        _error.value = "Play no longer accepts the stored sign-in; sign in again"
                    }
                }
            }
        }
        viewModelScope.launch {
            DownloadJobs.state.collect { s ->
                val d = _details.value ?: return@collect
                s?.manifests?.firstOrNull { it.packageName == d.app.packageName && it.versionCode == d.app.versionCode }?.let { m ->
                    _details.value = d.copy(downloaded = m)
                }
            }
        }
    }

    /** One request at a time; its errors are shown with Play's own text. */
    private fun launchTask(what: String, block: suspend () -> Unit) {
        work?.cancel()
        lateinit var task: Job
        task = viewModelScope.launch {
            _busy.value = what
            _error.value = null
            try {
                block()
            } catch (e: IOException) {
                _error.value = e.message ?: e.javaClass.simpleName
            } finally {
                // A replaced task can finish after its replacement started; the busy line is the replacement's.
                if (work === task) _busy.value = null
            }
        }
        work = task
    }

    fun stop() {
        work?.cancel()
    }

    fun dismissError() {
        _error.value = null
    }

    fun signIn(email: String, token: String, profileId: String) = launchTask("Signing in") {
        PlayRepository.signIn(ctx, email, token, profileId)
    }

    fun signInWithGoogle(email: String, oauthToken: String, profileId: String) = launchTask("Signing in") {
        PlayRepository.signInWithGoogle(ctx, email, oauthToken, profileId)
    }

    fun signOut() {
        work?.cancel()
        viewModelScope.launch {
            PlayRepository.signOut()
            clearPlayData()
        }
    }

    private fun clearPlayData() {
        _details.value = null
        _results.value = null
        _updates.value = null
        _versionCheck.value = null
    }

    fun clearResults() {
        _results.value = null
    }

    fun clearUpdates() {
        _updates.value = null
    }

    /** Results, updates and checks came from the old profile's Play answers, so they go; open details are read again. */
    fun useProfile(id: String) = launchTask("Switching device profile") {
        val open = _details.value?.app?.packageName
        PlayRepository.useProfile(ctx, id)
        clearPlayData()
        open?.let { loadDetails(it) }
    }

    fun open(packageName: String) = launchTask("Reading $packageName") { loadDetails(packageName) }

    private suspend fun loadDetails(packageName: String) {
        _versionCheck.value = null
        val app = PlayRepository.details(packageName.trim())
        val installed = InstalledApps.versionCode(ctx, app.packageName)
        _details.value = Details(app, null, installed, downloadedManifest(app))
        if (!app.isFree) _details.value = _details.value?.copy(owned = PlayRepository.owns(app.packageName))
    }

    fun checkVersion(app: App, versionCode: Long) = launchTask("Asking Play for version $versionCode") {
        _versionCheck.value = null
        _versionCheck.value = try {
            val files = PlayRepository.files(app.copy(versionCode = versionCode), InstalledApps.playCertificateHash(ctx, app.packageName))
            VersionCheck(versionCode, true, "Play serves it: ${files.size} files, ${formatSize(files.sumOf { it.size })}")
        } catch (e: PlayError) {
            // Shown next to the field instead of the error dialog: a refusal is the expected answer for most old versions.
            VersionCheck(versionCode, false, "Play doesn't serve it: ${e.message}")
        }
    }

    fun closeDetails() {
        _details.value = null
    }

    fun search(query: String) = launchTask("Searching") {
        _results.value = PlayRepository.search(query.trim())
    }

    fun checkUpdates() = launchTask("Checking for updates") {
        val installed = withContext(Dispatchers.IO) { InstalledApps.list(ctx) }
        val apps = mutableListOf<App>()
        for (batch in UpdateCheck.batches(installed.map { it.packageName })) apps += PlayRepository.details(batch)
        val byPkg = apps.associateBy { it.packageName }
        val updates = UpdateCheck.updates(
            installed.map { UpdateCheck.Installed(it.packageName, it.label, it.versionCode) },
            apps.map { UpdateCheck.Available(it.packageName, it.versionCode, it.versionName) },
        )
        _updates.value = updates.map { UpdateRow(it, byPkg.getValue(it.packageName)) }
    }

    fun download(apps: List<App>) {
        if (!DownloadJobs.start(ctx, apps)) _error.value = if (apps.isEmpty()) "Nothing to download" else "A download is already running"
    }

    fun cancelDownload() = DownloadJobs.cancel()
    fun dismissDownload() = DownloadJobs.clear()

    fun install(manifests: List<BackupManifest>) {
        viewModelScope.launch {
            val uri = Settings(ctx).backupFolder.first() ?: return@launch
            try {
                val folder = SafFolder(ctx, uri)
                val files = withContext(Dispatchers.IO) { folder.list() }
                if (!RestoreQueue.start(ctx, folder, files, manifests)) _error.value = "An install is already running"
            } catch (e: IOException) {
                _error.value = e.message
            }
        }
    }

    /** A share sheet for the APK files of [m] in the backup folder. */
    fun share(m: BackupManifest, start: (Intent) -> Unit) {
        viewModelScope.launch {
            val uri = Settings(ctx).folder() ?: return@launch
            try {
                val files = withContext(Dispatchers.IO) { SafFolder(ctx, uri).list() }
                val uris = m.files.mapNotNull { files[it.name]?.uri }
                if (uris.size != m.files.size) {
                    _error.value = "Some files of ${m.label} ${m.versionCode} are missing from the folder"
                    return@launch
                }
                val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "application/vnd.android.package-archive"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                    // The read grant reaches the receiving app only through ClipData.
                    clipData = ClipData.newRawUri(m.label, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                start(Intent.createChooser(send, "Share ${m.label} APKs"))
            } catch (e: IOException) {
                _error.value = e.message
            }
        }
    }

    private suspend fun downloadedManifest(app: App): BackupManifest? = withContext(Dispatchers.IO) {
        val uri = Settings(ctx).folder() ?: return@withContext null
        val folder = SafFolder(ctx, uri)
        val entry = folder.list()[BackupNames.manifest(app.packageName, app.versionCode)] ?: return@withContext null
        try {
            ManifestJson.decode(folder.openRead(entry.uri).bufferedReader().use { it.readText() })
        } catch (e: ManifestException) {
            null
        }
    }
}
