// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

object Hex {
    private val digits = "0123456789abcdef".toCharArray()

    fun of(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        bytes.forEachIndexed { i, b ->
            out[i * 2] = digits[(b.toInt() shr 4) and 0xF]
            out[i * 2 + 1] = digits[b.toInt() and 0xF]
        }
        return String(out)
    }
}

data class Hashed(val size: Long, val sha256: String)

object HashingCopy {
    const val CHUNK = 1 shl 20

    /**
     * Copies [input] to [output] (or only reads it when [output] is null) and hashes it in the same
     * pass. Blocking I/O: call from Dispatchers.IO. Checks for cancellation before every chunk and
     * reports the bytes done so far through [onProgress].
     */
    suspend fun copy(input: InputStream, output: OutputStream?, onProgress: (Long) -> Unit = {}): Hashed {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(CHUNK)
        var done = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) continue
            digest.update(buffer, 0, n)
            output?.write(buffer, 0, n)
            done += n
            onProgress(done)
        }
        output?.flush()
        return Hashed(done, Hex.of(digest.digest()))
    }
}
