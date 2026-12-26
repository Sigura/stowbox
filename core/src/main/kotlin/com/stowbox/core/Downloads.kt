// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** A file Play's delivery lists, reduced to what a download needs. */
data class RemoteFile(
    /** Play's name: `base.apk` or `<split>.apk`. */
    val name: String,
    val url: String,
    val size: Long,
    val sha1: String,
    val sha256: String,
    val isBase: Boolean,
)

data class ExpectedHash(val algorithm: String, val hex: String)

data class PlannedFile(
    /** The name in the backup folder (docs/MANIFEST.md). */
    val target: String,
    val split: String?,
    val url: String,
    val size: Long,
    val expected: ExpectedHash,
)

class DownloadException(message: String) : IOException(message)

object DownloadPlan {
    /** Base first, then splits in Play's order, with the folder names backups use. */
    fun plan(packageName: String, versionCode: Long, files: List<RemoteFile>): List<PlannedFile> {
        val bases = files.filter { it.isBase }
        if (bases.size != 1) throw DownloadException("Play listed ${bases.size} base APKs for $packageName")
        return (bases + files.filter { !it.isBase }).map { f ->
            val split = if (f.isBase) null else f.name.removeSuffix(".apk")
            val target = if (split == null) BackupNames.base(packageName, versionCode) else BackupNames.split("split_$split.apk", packageName, versionCode)
            PlannedFile(target, split, f.url, f.size, expected(f))
        }
    }

    /** SHA-256 where Play gives it, else SHA-1. */
    fun expected(f: RemoteFile): ExpectedHash = when {
        f.sha256.isNotBlank() -> ExpectedHash("SHA-256", f.sha256.lowercase())
        f.sha1.isNotBlank() -> ExpectedHash("SHA-1", f.sha1.lowercase())
        else -> throw DownloadException("Play gave no hash for ${f.name}")
    }
}

/** An HTTP GET with an optional `Range: bytes=<from>-`. */
fun interface Transport {
    suspend fun get(url: String, from: Long): TransportResponse
}

class TransportResponse(
    val code: Int,
    /** First byte of a 206 answer's Content-Range, or null. */
    val rangeStart: Long?,
    val body: InputStream,
    val message: String = "",
) : AutoCloseable {
    override fun close() = body.close()
}

/** Where files go: the `.part` file of a target, then the target itself. */
interface PartStore {
    /** Bytes in the target's `.part` file, or 0 if there is none. */
    fun partSize(target: String): Long
    fun readPart(target: String): InputStream
    fun writePart(target: String, append: Boolean): OutputStream
    fun deletePart(target: String)
    /** Turns the finished `.part` into [target], replacing a file of that name. */
    fun commit(target: String)
}

data class Downloaded(val file: PlannedFile, val size: Long, val sha256: String)

object Downloader {
    /**
     * Downloads [file], resuming from its `.part` file when there is one. The bytes already there
     * are read into the hash first. A 200 answer to a range request starts the file over. On a hash
     * mismatch the part is deleted and the error names the file and both hashes.
     */
    suspend fun download(file: PlannedFile, transport: Transport, store: PartStore, onProgress: (Long) -> Unit = {}): Downloaded {
        var have = store.partSize(file.target)
        if (have > file.size) {
            store.deletePart(file.target)
            have = 0
        }
        val digest = MessageDigest.getInstance(file.expected.algorithm)
        val sha256 = if (file.expected.algorithm == "SHA-256") null else MessageDigest.getInstance("SHA-256")
        if (have > 0) {
            store.readPart(file.target).use { input -> feed(input, null, listOfNotNull(digest, sha256), have) { onProgress(it) } }
        }
        if (have < file.size) {
            transport.get(file.url, have).use { resp ->
                var append = true
                when {
                    resp.code == 206 && resp.rangeStart == have -> Unit
                    resp.code == 200 || resp.code == 206 -> {
                        // The server ignored or misread the range: start the file over.
                        append = false
                        have = 0
                        digest.reset()
                        sha256?.reset()
                    }
                    else -> throw DownloadException("${file.target}: HTTP ${resp.code} ${resp.message}".trim())
                }
                val start = have
                store.writePart(file.target, append).use { out ->
                    have = start + feed(resp.body, out, listOfNotNull(digest, sha256), Long.MAX_VALUE) { onProgress(start + it) }
                }
            }
        }
        if (have != file.size) {
            throw DownloadException("${file.target}: got $have bytes, Play said ${file.size}")
        }
        val actual = Hex.of(digest.digest())
        if (actual != file.expected.hex) {
            store.deletePart(file.target)
            throw DownloadException("${file.target}: ${file.expected.algorithm} $actual, Play says ${file.expected.hex}")
        }
        store.commit(file.target)
        return Downloaded(file, have, sha256?.let { Hex.of(it.digest()) } ?: actual)
    }

    private suspend fun feed(input: InputStream, out: OutputStream?, digests: List<MessageDigest>, limit: Long, onBytes: (Long) -> Unit): Long {
        val buffer = ByteArray(HashingCopy.CHUNK)
        var done = 0L
        while (done < limit) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - done).toInt())
            if (n < 0) break
            digests.forEach { it.update(buffer, 0, n) }
            out?.write(buffer, 0, n)
            done += n
            onBytes(done)
        }
        out?.flush()
        return done
    }
}
