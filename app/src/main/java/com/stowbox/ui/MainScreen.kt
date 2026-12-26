// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.sp

private enum class Tab(val title: String, val glyph: String) {
    Play("Play", "▶"),
    Backup("Backup", "⇩"),
    Restore("Restore", "⇧"),
    Settings("Settings", "⚙"),
}

@Composable
fun MainScreen(pickFolder: Boolean = false) {
    var tab by rememberSaveable { mutableStateOf(if (pickFolder) Tab.Settings else Tab.Play) }
    InstallConfirmations()
    val saved = rememberSaveableStateHolder()
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        // The label names the tab; the glyph would be read out as a symbol.
                        icon = { Text(t.glyph, fontSize = 20.sp, modifier = Modifier.clearAndSetSemantics { }) },
                        label = { Text(t.title) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        // Keeps each tab's fields and choices while another tab is shown.
        saved.SaveableStateProvider(tab.name) {
            when (tab) {
                Tab.Backup -> BackupScreen(modifier)
                Tab.Restore -> RestoreScreen(modifier)
                Tab.Play -> PlayScreen(modifier)
                Tab.Settings -> SettingsScreen(modifier, pickOnStart = pickFolder)
            }
        }
    }
}
