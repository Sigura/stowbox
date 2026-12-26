// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import android.Manifest
import android.app.Application
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stowbox.BuildConfig
import com.stowbox.Notifications
import com.stowbox.backup.ScheduledBackup
import com.stowbox.data.Settings
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    val scheduleOn = settings.scheduleOn.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val lastRun = settings.lastScheduledRun.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val scheduleDays = settings.scheduleDays.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 7)
    val nextRun = ScheduledBackup.nextRun(app).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setSchedule(on: Boolean) {
        viewModelScope.launch {
            settings.setScheduleOn(on)
            ScheduledBackup.apply(getApplication(), on, settings.scheduleDays.first())
        }
    }

    fun setScheduleDays(days: Int) {
        viewModelScope.launch {
            settings.setScheduleDays(days)
            if (settings.scheduleOn.first()) ScheduledBackup.apply(getApplication(), true, days)
        }
    }
}

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    pickOnStart: Boolean = false,
    vm: SettingsViewModel = viewModel(),
    backup: BackupViewModel = viewModel(),
) {
    val on by vm.scheduleOn.collectAsState()
    val days by vm.scheduleDays.collectAsState()
    val last by vm.lastRun.collectAsState()
    val next by vm.nextRun.collectAsState()
    val folder by backup.folder.collectAsState()
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> if (uri != null) backup.setFolder(uri) }
    var picked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pickOnStart) {
        if (pickOnStart && !picked) {
            picked = true
            pickFolder.launch(null)
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FolderRow(folder) { pickFolder.launch(folder?.uri) }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Scheduled backup", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Backs up changed apps into the backup folder ${INTERVALS.firstOrNull { it.first == days }?.second?.lowercase() ?: "every $days days"}, only while charging.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = on, onCheckedChange = { v ->
                if (v && Build.VERSION.SDK_INT >= 33 && !Notifications.allowed(context)) {
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                vm.setSchedule(v)
            })
        }
        if (on) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                INTERVALS.forEach { (d, name) ->
                    FilterChip(selected = days == d, onClick = { vm.setScheduleDays(d) }, label = { Text(name) })
                }
            }
            Text(
                "Next run: " + (next?.let { DateFormat.getDateTimeInstance().format(Date(it)) + " or later, when charging" } ?: "not planned"),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text("Last scheduled run: ${last ?: "never"}", style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Text("Stowbox ${BuildConfig.VERSION_NAME} · GPL-3.0-or-later", style = MaterialTheme.typography.bodySmall)
        Text("App data is never backed up, only APK files. No root.", style = MaterialTheme.typography.bodySmall)
    }
}

private val INTERVALS = listOf(1 to "Daily", 7 to "Weekly", 30 to "Monthly")
