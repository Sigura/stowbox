// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stowbox.backup.BackupService
import com.stowbox.backup.BackupState
import com.stowbox.core.BackupNames
import com.stowbox.core.Outcome
import com.stowbox.data.Icons
import com.stowbox.data.InstalledApp
import com.stowbox.Notifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun BackupScreen(modifier: Modifier = Modifier, vm: BackupViewModel = viewModel()) {
    val apps by vm.apps.collectAsState()
    val folder by vm.folder.collectAsState()
    val backedUp by vm.backedUp.collectAsState()
    val selected by vm.selected.collectAsState()
    val query by vm.query.collectAsState()
    val notBackedUpOnly by vm.notBackedUpOnly.collectAsState()
    val job by vm.job.collectAsState()
    val message by vm.message.collectAsState()
    val context = LocalContext.current

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setFolder(uri)
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun start(block: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 33 && !Notifications.allowed(context)) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        block()
    }

    fun isBackedUp(app: InstalledApp) = BackupNames.manifest(app.packageName, app.versionCode) in backedUp
    val notBackedUp = remember(apps, backedUp) { apps.orEmpty().count { !isBackedUp(it) } }
    val selectedSize = remember(apps, selected) { apps.orEmpty().filter { it.packageName in selected }.sumOf { it.size } }
    var largestFirst by rememberSaveable { mutableStateOf(false) }
    val shown = remember(apps, query, notBackedUpOnly, backedUp, largestFirst) {
        val q = query.trim()
        apps.orEmpty().filter {
            (q.isEmpty() || it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true)) &&
                (!notBackedUpOnly || !isBackedUp(it))
        }.let { list -> if (largestFirst) list.sortedByDescending { it.size } else list }
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NoDataBanner()
            FolderRow(folder) { pickFolder.launch(folder?.uri) }
            val running = job?.running == true
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(enabled = !running && apps != null, onClick = { start { vm.backUp(apps.orEmpty(), changedOnly = true) } }) {
                    Text(if (apps == null || folder?.accessible != true) "Back up changed only" else "Back up changed only ($notBackedUp)")
                }
                OutlinedButton(enabled = !running && apps != null, onClick = { start { vm.backUp(apps.orEmpty(), changedOnly = false) } }) {
                    Text("Back up all")
                }
                if (selected.isNotEmpty()) {
                    OutlinedButton(enabled = !running, onClick = { start { vm.backUpSelected() } }) { Text("Back up ${selected.size} selected, ${formatSize(selectedSize)}") }
                    TextButton(onClick = vm::clearSelection) { Text("Clear selection") }
                } else if (shown.isNotEmpty()) {
                    TextButton(onClick = { vm.selectAll(shown.map { it.packageName }) }) { Text("Select shown") }
                }
            }
            job?.let { JobCard(it, onCancel = vm::cancel, onDismiss = vm::dismissJob) }
            OutlinedTextField(
                value = query,
                onValueChange = vm::setQuery,
                singleLine = true,
                placeholder = { Text("Search by name or package") },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = notBackedUpOnly,
                    onClick = { vm.setNotBackedUpOnly(!notBackedUpOnly) },
                    label = { Text("Not backed up ($notBackedUp)") },
                )
                FilterChip(selected = largestFirst, onClick = { largestFirst = !largestFirst }, label = { Text("Largest first") })
            }
        }
        val list = apps
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.packageName }) { app ->
                    AppRow(
                        app = app,
                        selected = app.packageName in selected,
                        backedUp = isBackedUp(app),
                        onToggle = { vm.toggle(app.packageName) },
                        onBackUp = { start { vm.backUp(listOf(app), changedOnly = false) } },
                        canBackUp = job?.running != true,
                    )
                }
            }
        }
    }

    message?.let {
        AlertDialog(
            onDismissRequest = vm::dismissMessage,
            confirmButton = { TextButton(onClick = vm::dismissMessage) { Text("OK") } },
            text = { Text(it) },
        )
    }
}

@Composable
fun NoDataBanner() {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Text(
            "Only APK files are backed up, never app data (settings, logins, files). No root needed.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
fun FolderRow(folder: FolderInfo?, onPick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Download and backup folder", style = MaterialTheme.typography.labelMedium)
            when {
                folder == null -> Text("Not chosen yet", color = MaterialTheme.colorScheme.error)
                !folder.accessible -> Text("${folder.name}: no access any more, pick it again", color = MaterialTheme.colorScheme.error)
                else -> Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        OutlinedButton(onClick = onPick) { Text(if (folder == null) "Pick folder" else "Change") }
    }
}

@Composable
private fun JobCard(s: BackupState, onCancel: () -> Unit, onDismiss: () -> Unit) {
    var showResults by rememberSaveable { mutableStateOf(false) }
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val p = s.progress
            if (s.running) {
                Text(if (p == null) "Reading the backup folder…" else "App ${p.appIndex + 1} of ${p.appCount}: ${p.label}")
                if (p != null) {
                    Text("File ${minOf(p.fileIndex + 1, p.fileCount)} of ${p.fileCount}, ${formatSize(p.appDone)} of ${formatSize(p.appTotal)}", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { p.appFraction }, modifier = Modifier.fillMaxWidth())
                    Text("All: ${formatSize(p.totalDone)} of ${formatSize(p.total)}", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { p.totalFraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                OutlinedButton(onClick = onCancel) { Text("Stop") }
            } else {
                Text(s.error ?: BackupService.summary(s), style = MaterialTheme.typography.titleSmall)
                Row {
                    if (s.results.isNotEmpty()) TextButton(onClick = { showResults = !showResults }) { Text(if (showResults) "Hide details" else "Details") }
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }
            if (showResults || (s.running && s.results.any { it.outcome is Outcome.Failed })) {
                s.results.forEach { r ->
                    val (text, error) = when (val o = r.outcome) {
                        is Outcome.Done -> "backed up, ${o.files} files, ${formatSize(o.bytes)}" to false
                        is Outcome.Skipped -> "skipped: ${o.reason}" to false
                        is Outcome.Failed -> "failed: ${o.message}" to true
                        Outcome.Cancelled -> "cancelled" to true
                    }
                    Text(
                        "${r.label} — $text",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: InstalledApp,
    selected: Boolean,
    backedUp: Boolean,
    canBackUp: Boolean,
    onToggle: () -> Unit,
    onBackUp: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        AppIcon(app.packageName, app.lastUpdateTime)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(app.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val splits = if (app.splitPaths.isEmpty()) "" else " · ${app.splitPaths.size} splits"
            Text(
                "${app.versionName ?: "?"} (${app.versionCode}) · ${formatSize(app.size)}$splits" + if (backedUp) " · ✓ backed up" else "",
                style = MaterialTheme.typography.bodySmall,
                color = if (backedUp) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            TextButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = "More for ${app.label}" }) { Text("⋮") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Back up") }, enabled = canBackUp, onClick = {
                    menu = false
                    onBackUp()
                })
                val context = LocalContext.current
                DropdownMenuItem(text = { Text("App info") }, onClick = {
                    menu = false
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${app.packageName}".toUri()))
                })
            }
        }
    }
}

@Composable
fun AppIcon(packageName: String, lastUpdateTime: Long, sizeDp: Int = 40) {
    val context: Context = LocalContext.current
    val px = with(LocalDensity.current) { sizeDp.dp.roundToPx() }
    val icon by produceState<ImageBitmap?>(Icons.cached(packageName, lastUpdateTime), packageName, lastUpdateTime) {
        if (value == null) value = withContext(Dispatchers.IO) { Icons.load(context, packageName, lastUpdateTime, px) }
    }
    val bmp = icon
    if (bmp != null) {
        Image(bmp, contentDescription = null, modifier = Modifier.size(sizeDp.dp))
    } else {
        Spacer(Modifier.size(sizeDp.dp))
    }
}
