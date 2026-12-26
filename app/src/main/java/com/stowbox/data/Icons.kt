// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.data

import android.content.Context
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

/** App icons for visible rows, keyed by package and lastUpdateTime so an update shows its new icon. */
object Icons {
    private val cache = LruCache<String, ImageBitmap>(200)

    fun cached(packageName: String, lastUpdateTime: Long): ImageBitmap? = cache.get(key(packageName, lastUpdateTime))

    /** Blocking: call off the main thread. */
    fun load(context: Context, packageName: String, lastUpdateTime: Long, sizePx: Int): ImageBitmap? {
        val key = key(packageName, lastUpdateTime)
        cache.get(key)?.let { return it }
        val drawable = try {
            context.packageManager.getApplicationIcon(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        val bitmap = drawable.toBitmap(sizePx, sizePx).asImageBitmap()
        cache.put(key, bitmap)
        return bitmap
    }

    private fun key(packageName: String, lastUpdateTime: Long) = "$packageName@$lastUpdateTime"
}
