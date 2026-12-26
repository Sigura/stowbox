// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.backup

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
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
import com.stowbox.MainActivity
import com.stowbox.Notifications
import com.stowbox.R
import com.stowbox.core.Outcome
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keeps the process in the foreground while [BackupJobs] runs, with progress and a Cancel action. */
class BackupService : LifecycleService() {
    private var watching: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_CANCEL) {
            BackupJobs.cancel()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this,
            Notifications.BACKUP_PROGRESS_ID,
            progressNotification(this, "Starting backup", 0, 0, ""),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        // Every start delivers here; one watcher is enough, or the summary would be posted twice.
        if (watching == null) watching = lifecycleScope.launch {
            BackupJobs.state.collect { s ->
                if (s == null || !s.running) {
                    if (s != null) showSummary(s)
                    ServiceCompat.stopForeground(this@BackupService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collect
                }
                val p = s.progress
                val text = if (p == null) "Reading the backup folder" else "${p.appIndex + 1} of ${p.appCount}: ${p.label}"
                val pct = ((p?.totalFraction ?: 0f) * 100).toInt()
                notifyProgress(progressNotification(this@BackupService, text, pct, 100, p?.let { "file ${it.fileIndex + 1} of ${it.fileCount}" }.orEmpty()))
            }
        }
        return START_NOT_STICKY
    }

    private fun notifyProgress(n: Notification) {
        if (Notifications.allowed(this)) NotificationManagerCompat.from(this).notify(Notifications.BACKUP_PROGRESS_ID, n)
    }

    private fun showSummary(s: BackupState) {
        if (!Notifications.allowed(this)) return
        val text = s.error ?: summary(s)
        val n = NotificationCompat.Builder(this, Notifications.CHANNEL_RESULTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Backup finished")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(this))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(Notifications.BACKUP_RESULT_ID, n)
    }

    companion object {
        private const val ACTION_CANCEL = "com.stowbox.CANCEL_BACKUP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, BackupService::class.java))
        }

        fun summary(s: BackupState): String {
            val done = s.results.count { it.outcome is Outcome.Done }
            val skipped = s.results.count { it.outcome is Outcome.Skipped }
            val failed = s.results.count { it.outcome is Outcome.Failed }
            val cancelled = s.results.any { it.outcome is Outcome.Cancelled }
            return buildString {
                append("$done backed up")
                if (skipped > 0) append(", $skipped unchanged")
                if (failed > 0) append(", $failed failed")
                if (cancelled) append(", cancelled")
            }
        }

        fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        fun progressNotification(context: Context, text: String, progress: Int, max: Int, sub: String): Notification {
            val cancel = PendingIntent.getService(
                context, 1,
                Intent(context, BackupService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            return NotificationCompat.Builder(context, Notifications.CHANNEL_PROGRESS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Backing up APKs")
                .setContentText(text)
                .setSubText(sub.ifEmpty { null })
                .setProgress(max, progress, max == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp(context))
                .addAction(0, "Cancel", cancel)
                .build()
        }
    }
}
