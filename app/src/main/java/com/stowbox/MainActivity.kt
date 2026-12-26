// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.stowbox.backup.ScheduledBackup
import com.stowbox.crash.CrashActivity
import com.stowbox.crash.CrashHandler
import com.stowbox.ui.MainScreen
import com.stowbox.ui.StowboxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (CrashHandler.hasPending(this)) {
            startActivity(Intent(this, CrashActivity::class.java))
            finish()
            return
        }
        enableEdgeToEdge()
        val pickFolder = savedInstanceState == null && intent.getBooleanExtra(ScheduledBackup.EXTRA_PICK_FOLDER, false)
        setContent {
            StowboxTheme {
                MainScreen(pickFolder)
            }
        }
    }
}
