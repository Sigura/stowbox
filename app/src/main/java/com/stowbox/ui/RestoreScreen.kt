// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stowbox.core.BackupManifest
import com.stowbox.core.Compatibility
import com.stowbox.core.Mark
import com.stowbox.data.CatalogEntry
import com.stowbox.data.CatalogPackage
import com.stowbox.install.ItemStatus
import com.stowbox.install.QueueState
import com.stowbox.install.RestoreQueue

@Composable
fun RestoreScreen(modifier: Modifier = Modifier, vm: RestoreViewModel = viewModel()) {
    val catalog by vm.catalog.collectAsState()
    val loading by vm.loading.collectAsState()
    val error by vm.error.collectAsState()
    val folderName by vm.folderName.collectAsState()
    val chosen by vm.chosen.collectAsState()
    val queue by vm.queue.collectAsState()
    val query by vm.query.collectAsState()
    val context = LocalContext.current

    var canInstall by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    LifecycleResumeEffect(Unit) {
        canInstall = context.packageManager.canRequestPackageInstalls()
        onPauseOrDispose { }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) vm.useFolder(uri) }
    var cleanUp by rememberSaveable { mutableStateOf(false) }
    if (cleanUp) CleanUpDialog(vm::oldVersions, onDelete = { keep -> cleanUp = false; vm.prune(keep) }, onDismiss = { cleanUp = false })

    val q = queue

    val chosenSize = remember(catalog, chosen) {
        val keys = chosen.toSet()
        catalog?.packages.orEmpty().flatMap { it.versions }.map { it.manifest }
            .filter { "${it.packageName}:${it.versionCode}" in keys }.sumOf { it.totalSize }
    }
    val shown = remember(catalog, query) {
        val q = query.trim()
        catalog?.packages.orEmpty().filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) || it.packageName.contains(q, ignoreCase = true) }
    }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NoDataBanner()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (vm.usingOtherFolder) "Restore from another folder" else "Restore from the backup folder", style = MaterialTheme.typography.labelMedium)
                    Text(folderName ?: "—", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (vm.usingOtherFolder) TextButton(onClick = vm::useBackupFolder) { Text("Backup folder") }
                OutlinedButton(onClick = { pickFolder.launch(null) }) { Text("Other…") }
            }
            if (!canInstall) {
                Card {
                    Column(Modifier.padding(12.dp)) {
                        Text("Android needs your permission for Stowbox to install apps.")
                        TextButton(onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()),
                            )
                        }) { Text("Allow installing apps") }
                    }
                }
            }
            q?.let { QueueCard(it, onCancel = vm::cancel, onSkip = vm::skipCurrent, onDismiss = vm::dismissQueue) }
            val running = q?.running == true
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = chosen.isNotEmpty() && !running && canInstall, onClick = vm::install) {
                    Text(if (chosen.isEmpty()) "Install" else "Install ${chosen.size}, ${formatSize(chosenSize)}")
                }
                TextButton(enabled = catalog != null, onClick = { vm.chooseAllInstallable(shown) }) { Text("Choose all missing or older") }
                if (chosen.isNotEmpty()) TextButton(onClick = vm::clearChoice) { Text("Clear") }
                TextButton(onClick = vm::reload) { Text("Reload") }
                if (catalog?.packages?.any { it.versions.size > 1 } == true) {
                    TextButton(enabled = !running, onClick = { cleanUp = true }) { Text("Clean up…") }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (catalog?.packages?.isNotEmpty() == true) {
                OutlinedTextField(
                    value = query,
                    onValueChange = vm::setQuery,
                    singleLine = true,
                    placeholder = { Text("Search by name or package") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        val c = catalog
        when {
            loading && c == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            c == null -> Unit
            c.packages.isEmpty() && c.problems.isEmpty() -> Text("No backups in this folder", Modifier.padding(16.dp))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.packageName }) { p ->
                    PackageRow(p, chosen) { vc -> vm.toggle(p.packageName, vc) }
                }
                if (c.problems.isNotEmpty()) {
                    item(key = "problems") {
                        Column(Modifier.padding(12.dp)) {
                            Text("Not listed", style = MaterialTheme.typography.titleSmall)
                            c.problems.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PackageRow(p: CatalogPackage, chosen: List<String>, onToggle: (Long) -> Unit) {
    val chosenCode = chosen.firstOrNull { it.substringBeforeLast(':') == p.packageName }?.substringAfterLast(':')?.toLongOrNull()
    var shownCode by rememberSaveable(p.packageName) { mutableStateOf(chosenCode ?: p.versions.first().manifest.versionCode) }
    val entry: CatalogEntry = p.versions.firstOrNull { it.manifest.versionCode == shownCode } ?: p.versions.first()
    val m = entry.manifest
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = entry.check.installable) { onToggle(m.versionCode) }.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = chosenCode == m.versionCode, enabled = entry.check.installable, onCheckedChange = { onToggle(m.versionCode) })
        AppIcon(p.packageName, m.versionCode)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val splits = m.files.size - 1
            Text(
                "${m.versionName ?: "?"} (${m.versionCode}) · ${formatSize(m.totalSize)}" + (if (splits > 0) " · $splits splits" else "") +
                    if (m.createdBy.source == "play") " · from Play" else "",
                style = MaterialTheme.typography.bodySmall,
            )
            val bad = !entry.check.installable
            Text(
                Compatibility.describe(entry.check.mark),
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    bad -> MaterialTheme.colorScheme.error
                    entry.check.mark is Mark.OlderInstalled || entry.check.mark is Mark.NotInstalled -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            entry.check.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        if (p.versions.size > 1) {
            Box {
                TextButton(onClick = { menu = true }) { Text("${p.versions.size} versions") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    p.versions.forEach { v ->
                        DropdownMenuItem(
                            text = { Text("${v.manifest.versionName ?: "?"} (${v.manifest.versionCode}) · ${v.manifest.createdAt.take(10)}") },
                            onClick = {
                                menu = false
                                shownCode = v.manifest.versionCode
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Runs [install], or first opens Android's "Install unknown apps" page for Stowbox. */
internal fun installOrAskPermission(context: Context, install: () -> Unit) {
    if (context.packageManager.canRequestPackageInstalls()) {
        install()
    } else {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
    }
}

/** Opens the system confirmation for the install whose turn it is, once, whichever tab is shown. */
@Composable
internal fun InstallConfirmations() {
    val queue by RestoreQueue.state.collectAsState()
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    val q = queue
    LaunchedEffect(q) {
        val i = q?.items?.indexOfFirst { it.status is ItemStatus.NeedsConfirmation && !(it.status as ItemStatus.NeedsConfirmation).shown } ?: -1
        if (q != null && i >= 0) {
            RestoreQueue.markConfirmationShown(i)
            confirm.launch((q.items[i].status as ItemStatus.NeedsConfirmation).intent)
        }
    }
}

@Composable
internal fun QueueCard(q: QueueState, onCancel: () -> Unit, onSkip: () -> Unit, onDismiss: () -> Unit) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val finished = q.items.count { it.status !is ItemStatus.Waiting && it.status !is ItemStatus.Writing && it.status !is ItemStatus.Installing && it.status !is ItemStatus.NeedsConfirmation }
            Text(if (q.running) "Installing ${finished + 1} of ${q.items.size}" else "Restore finished", style = MaterialTheme.typography.titleSmall)
            q.items.forEach { item ->
                val label = item.manifest.label
                when (val s = item.status) {
                    ItemStatus.Waiting -> Text("$label — waiting", style = MaterialTheme.typography.bodySmall)
                    is ItemStatus.Writing -> {
                        Text("$label — checking and writing, ${formatSize(s.done)} of ${formatSize(s.total)}", style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f }, modifier = Modifier.fillMaxWidth())
                    }
                    is ItemStatus.NeedsConfirmation -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$label — waiting for your confirmation", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = onSkip) { Text("Skip") }
                    }
                    ItemStatus.Installing -> Text("$label — installing", style = MaterialTheme.typography.bodySmall)
                    is ItemStatus.Installed -> Text("$label — installed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    is ItemStatus.Failed -> Text(
                        "$label — ${s.status}" + (s.message?.let { ": $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    ItemStatus.Skipped -> Text("$label — skipped", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (q.running) OutlinedButton(onClick = onCancel) { Text("Stop") } else TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}

@Composable
private fun CleanUpDialog(oldVersions: (Int) -> List<BackupManifest>, onDelete: (Int) -> Unit, onDismiss: () -> Unit) {
    var keep by rememberSaveable { mutableIntStateOf(2) }
    val old = remember(keep) { oldVersions(keep) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clean up old versions") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Keep the newest versions of each app:")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3).forEach { n -> FilterChip(selected = keep == n, onClick = { keep = n }, label = { Text("$n") }) }
                }
                Text(
                    if (old.isEmpty()) "Nothing to delete." else "Deletes ${old.size} older backups, ${formatSize(old.sumOf { it.totalSize })}. Their APKs and manifests go; this can't be undone.",
                )
            }
        },
        confirmButton = { TextButton(enabled = old.isNotEmpty(), onClick = { onDelete(keep) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
