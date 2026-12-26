// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.play

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.stowbox.Notifications
import com.stowbox.R
import com.stowbox.backup.BackupService
import com.stowbox.core.Outcome
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keeps the process in the foreground while [DownloadJobs] runs. */
class DownloadService : LifecycleService() {
    private var watching: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_CANCEL) {
            DownloadJobs.cancel()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this,
            Notifications.DOWNLOAD_PROGRESS_ID,
            notification("Starting", 0),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        // Every start delivers here; one watcher is enough, or the summary would be posted twice.
        if (watching == null) watching = lifecycleScope.launch {
            DownloadJobs.state.collect { s ->
                if (s == null || !s.running) {
                    if (s != null && Notifications.allowed(this@DownloadService)) {
                        val done = s.results.count { it.outcome is Outcome.Done }
                        val failed = s.results.count { it.outcome is Outcome.Failed }
                        val text = s.error ?: "$done downloaded" + if (failed > 0) ", $failed failed" else ""
                        NotificationManagerCompat.from(this@DownloadService).notify(
                            Notifications.DOWNLOAD_RESULT_ID,
                            NotificationCompat.Builder(this@DownloadService, Notifications.CHANNEL_RESULTS)
                                .setSmallIcon(R.drawable.ic_notification)
                                .setContentTitle("Play download finished")
                                .setContentText(text)
                                .setContentIntent(BackupService.openApp(this@DownloadService))
                                .setAutoCancel(true)
                                .build(),
                        )
                    }
                    ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                val p = s.progress ?: return@collect
                if (Notifications.allowed(this@DownloadService)) {
                    NotificationManagerCompat.from(this@DownloadService).notify(
                        Notifications.DOWNLOAD_PROGRESS_ID,
                        notification("${p.appIndex + 1} of ${p.appCount}: ${p.label}", (p.totalFraction * 100).toInt()),
                    )
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(text: String, percent: Int) = NotificationCompat.Builder(this, Notifications.CHANNEL_PROGRESS)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("Downloading from Play")
        .setContentText(text)
        .setProgress(100, percent, percent == 0)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(BackupService.openApp(this))
        .addAction(
            0, "Cancel",
            PendingIntent.getService(
                this, 3, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()

    companion object {
        private const val ACTION_CANCEL = "com.stowbox.CANCEL_DOWNLOAD"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }
}
