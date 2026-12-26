// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "settings")

class Settings(context: Context) {
    private val app = context.applicationContext
    private val store = app.dataStore

    val backupFolder: Flow<Uri?> = store.data.map { p -> p[FOLDER]?.let(Uri::parse) }
    val scheduleOn: Flow<Boolean> = store.data.map { it[SCHEDULE] ?: false }
    val scheduleDays: Flow<Int> = store.data.map { it[SCHEDULE_DAYS] ?: 7 }
    val lastScheduledRun: Flow<String?> = store.data.map { it[LAST_RUN] }

    suspend fun folder(): Uri? = backupFolder.first()

    /** Keeps the permission across restarts and gives up the old folder's. */
    suspend fun setBackupFolder(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        app.contentResolver.takePersistableUriPermission(uri, flags)
        val old = folder()
        store.edit { it[FOLDER] = uri.toString() }
        if (old != null && old != uri) {
            try {
                app.contentResolver.releasePersistableUriPermission(old, flags)
            } catch (e: SecurityException) {
                // Already gone (the user revoked it in system settings): nothing to give up.
            }
        }
    }

    /** True if the saved folder's permission is still held. */
    fun hasPermission(uri: Uri): Boolean =
        app.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }

    suspend fun setScheduleOn(on: Boolean) = store.edit { it[SCHEDULE] = on }

    suspend fun setScheduleDays(days: Int) = store.edit { it[SCHEDULE_DAYS] = days }

    suspend fun setLastScheduledRun(text: String) = store.edit { it[LAST_RUN] = text }

    private companion object {
        val FOLDER: Preferences.Key<String> = stringPreferencesKey("backup_folder")
        val SCHEDULE: Preferences.Key<Boolean> = booleanPreferencesKey("schedule_weekly")
        val LAST_RUN: Preferences.Key<String> = stringPreferencesKey("schedule_last_run")
        val SCHEDULE_DAYS: Preferences.Key<Int> = intPreferencesKey("schedule_days")
    }
}
