// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aurora.gplayapi.model.App
import com.stowbox.core.Outcome
import com.stowbox.core.PlayQuery
import com.stowbox.install.RestoreQueue
import com.stowbox.play.DownloadState
import com.stowbox.play.PlayRepository
import com.stowbox.play.Profile
import kotlinx.coroutines.launch

@Composable
fun PlayScreen(modifier: Modifier = Modifier, vm: PlayViewModel = viewModel()) {
    val email by vm.email.collectAsState()
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()
    val profiles by vm.profiles.collectAsState()
    val profileId by vm.profileId.collectAsState()

    Column(modifier.fillMaxSize()) {
        busy?.let {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$it…", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = vm::stop) { Text("Stop") }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 12.dp))
        }
        if (email == null) {
            SignIn(profiles, onSignIn = vm::signIn, enabled = busy == null)
        } else {
            SignedIn(vm, email!!, profiles, profileId)
        }
    }
    error?.let {
        AlertDialog(
            onDismissRequest = vm::dismissError,
            confirmButton = { TextButton(onClick = vm::dismissError) { Text("OK") } },
            title = { Text("Play") },
            text = { Text(it) },
        )
    }
}

@Composable
private fun SignIn(profiles: List<Profile>, enabled: Boolean, onSignIn: (String, String, String) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    // The token stays out of saved state, which Android may write to disk.
    var token by remember { mutableStateOf("") }
    var profile by rememberSaveable { mutableStateOf(PlayRepository.NATIVE) }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Sign in to Google Play", style = MaterialTheme.typography.titleMedium)
        Text(
            "Paste your account's email and an AAS token. gplayapi signs in only this way; get the token with " +
                "whyorean's Authenticator or AASTokenGrabber. It is stored encrypted with a key in the Android Keystore.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = email, onValueChange = { email = it }, singleLine = true, label = { Text("Email") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = token, onValueChange = { token = it }, singleLine = true, label = { Text("AAS token") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                TextButton(onClick = {
                    scope.launch {
                        val clip = clipboard.getClipEntry()?.clipData
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                        if (!text.isNullOrEmpty()) token = text
                    }
                }) { Text("Paste") }
            },
        )
        ProfilePicker(profiles, profile) { profile = it }
        Button(enabled = enabled && email.isNotBlank() && token.isNotBlank(), onClick = { onSignIn(email, token, profile) }) { Text("Sign in") }
        Text(
            "Google may flag accounts that use unofficial clients. Requests are spaced out to lower that risk; it is not zero.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ProfilePicker(profiles: List<Profile>, selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = profiles.firstOrNull { it.id == selected }?.name ?: "This phone"
    Box {
        OutlinedButton(onClick = { open = true }) { Text("Device profile: $name") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            profiles.forEach { p ->
                DropdownMenuItem(text = { Text(p.name) }, onClick = {
                    open = false
                    onPick(p.id)
                })
            }
        }
    }
}

@Composable
private fun SignedIn(vm: PlayViewModel, email: String, profiles: List<Profile>, profileId: String) {
    val details by vm.details.collectAsState()
    val results by vm.results.collectAsState()
    val updates by vm.updates.collectAsState()
    val download by vm.download.collectAsState()
    val installs by RestoreQueue.state.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val isPackage = PlayQuery.isPackageName(query)
    val native = profileId == PlayRepository.NATIVE
    BackHandler(enabled = details != null, onBack = vm::closeDetails)

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "account") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(email, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = vm::signOut) { Text("Sign out") }
            }
            ProfilePicker(profiles, profileId, vm::useProfile)
            if (!native) Text("Files are fetched for that phone; Install is off.", style = MaterialTheme.typography.bodySmall)
        }
        item(key = "open") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    query, { query = it }, singleLine = true, label = { Text("App name or package name") }, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = if (isPackage) ImeAction.Go else ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onGo = { vm.open(query) },
                        onSearch = { if (query.isNotBlank()) vm.search(query) },
                    ),
                )
                TextButton(enabled = query.isNotBlank(), onClick = { if (isPackage) vm.open(query) else vm.search(query) }) {
                    Text(if (isPackage) "Open" else "Search")
                }
            }
            TextButton(onClick = vm::checkUpdates) { Text("Check installed apps for updates") }
        }
        download?.let { d -> item(key = "download") { DownloadCard(d, native, vm) } }
        installs?.let { q -> item(key = "installs") { QueueCard(q, onCancel = RestoreQueue::cancel, onSkip = RestoreQueue::skipCurrent, onDismiss = RestoreQueue::clear) } }
        details?.let { d -> item(key = "details") { DetailsCard(d, native, download?.running == true, vm) } }
        updates?.let { list ->
            item(key = "updates-title") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (list.isEmpty()) "No updates on Play" else "${list.size} updates on Play", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    if (list.isNotEmpty()) TextButton(enabled = download?.running != true, onClick = { vm.download(list.map { it.app }) }) { Text("Download all") }
                }
            }
            items(list, key = { "u:" + it.update.packageName }) { u ->
                Row(Modifier.fillMaxWidth().clickable { vm.open(u.update.packageName) }.padding(vertical = 4.dp)) {
                    AppIcon(u.update.packageName, 0)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(u.update.label)
                        Text("${u.update.installed} → ${u.update.available} (${u.update.versionName})", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (results.isNotEmpty()) {
            item(key = "results-title") { Text("Search results", style = MaterialTheme.typography.titleSmall) }
            items(results, key = { "r:" + it.packageName }) { app -> ResultRow(app) { vm.open(app.packageName) } }
        }
    }
}

@Composable
private fun ResultRow(app: App, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 6.dp)) {
        Text(app.displayName.ifBlank { app.packageName }, style = MaterialTheme.typography.bodyLarge)
        Text(
            "${app.packageName} · ${app.developerName}" + if (!app.isFree && app.price.isNotBlank()) " · ${app.price}" else "",
            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailsCard(d: Details, native: Boolean, downloading: Boolean, vm: PlayViewModel) {
    val app = d.app
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text(app.displayName.ifBlank { app.packageName }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = vm::closeDetails) { Text("✕") }
            }
            Text(app.packageName, style = MaterialTheme.typography.bodySmall)
            Text("Version ${app.versionName} (${app.versionCode}) · ${formatSize(app.size)}")
            val price = when {
                app.isFree -> "Free"
                d.owned == null -> "${app.price} · checking purchases…"
                d.owned -> "${app.price} · bought by this account"
                else -> "${app.price} · not bought by this account"
            }
            Text(price, color = if (!d.canDownload && d.owned == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Text(
                when (val v = d.installedVersionCode) {
                    null -> "Not installed"
                    app.versionCode -> "This version is installed"
                    else -> "Installed: $v"
                },
                style = MaterialTheme.typography.bodySmall,
            )
            HorizontalDivider()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = d.canDownload && !downloading, onClick = { vm.download(listOf(app)) }) {
                    Text(if (d.downloaded != null) "Download again" else "Download")
                }
                val context = LocalContext.current
                d.downloaded?.let { m ->
                    OutlinedButton(enabled = native, onClick = { installOrAskPermission(context) { vm.install(listOf(m)) } }) { Text("Install") }
                    TextButton(onClick = { vm.share(m) { context.startActivity(it) } }) { Text("Share") }
                }
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=${app.packageName}".toUri()))
                }) { Text("Open in Play Store") }
            }
            d.downloaded?.let { m ->
                Text("In the backup folder; Restore lists it too.", style = MaterialTheme.typography.bodySmall)
                SelectionContainer {
                    Column {
                        m.files.forEach { f -> Text("${f.name} · ${formatSize(f.size)}\nSHA-256 ${f.sha256}", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 28 && d.installedVersionCode != null) {
                Text("⚠ Downloads send the installed app's certificate hash to Play.", style = MaterialTheme.typography.bodySmall)
            }
            val check by vm.versionCheck.collectAsState()
            var otherCode by rememberSaveable(app.packageName) { mutableStateOf("") }
            val code = otherCode.toLongOrNull()?.takeIf { it > 0 && it != app.versionCode }
            val checked = check?.takeIf { it.versionCode == code }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    otherCode, { otherCode = it.filter(Char::isDigit) }, singleLine = true, label = { Text("Other version code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                )
                TextButton(enabled = d.canDownload && code != null, onClick = { code?.let { vm.checkVersion(app, it) } }) { Text("Check") }
                TextButton(enabled = d.canDownload && !downloading && checked?.ok == true, onClick = {
                    code?.let { vm.download(listOf(app.copy(versionCode = it, versionName = ""))) }
                }) { Text("Download") }
            }
            Text(
                checked?.text ?: "Check asks Play whether it still serves that version.",
                style = MaterialTheme.typography.bodySmall,
                color = if (checked?.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DownloadCard(s: DownloadState, native: Boolean, vm: PlayViewModel) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val p = s.progress
            if (s.running) {
                Text(if (p == null) "Starting…" else "App ${p.appIndex + 1} of ${p.appCount}: ${p.label}")
                if (p != null) {
                    Text("File ${minOf(p.fileIndex + 1, p.fileCount.coerceAtLeast(1))} of ${p.fileCount} · ${formatSize(p.appDone)} of ${formatSize(p.appTotal)}", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { p.appFraction }, modifier = Modifier.fillMaxWidth())
                    LinearProgressIndicator(progress = { p.totalFraction }, modifier = Modifier.fillMaxWidth())
                }
                OutlinedButton(onClick = vm::cancelDownload) { Text("Cancel") }
            } else {
                Text(s.error ?: "Download finished", style = MaterialTheme.typography.titleSmall)
            }
            s.results.forEach { r ->
                val (text, bad) = when (val o = r.outcome) {
                    is Outcome.Done -> "downloaded, ${o.files} files, ${formatSize(o.bytes)}" to false
                    is Outcome.Failed -> o.message to true
                    is Outcome.Skipped -> o.reason to false
                    Outcome.Cancelled -> "cancelled; Download again resumes it" to true
                }
                Text("${r.label} — $text", style = MaterialTheme.typography.bodySmall, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            if (!s.running) {
                val context = LocalContext.current
                Row {
                    if (s.manifests.isNotEmpty() && native) TextButton(onClick = { installOrAskPermission(context) { vm.install(s.manifests) } }) { Text("Install ${s.manifests.size}") }
                    TextButton(onClick = vm::dismissDownload) { Text("Dismiss") }
                }
            }
        }
    }
}
