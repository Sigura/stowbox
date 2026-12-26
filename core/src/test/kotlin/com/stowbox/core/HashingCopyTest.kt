// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream

class HashingCopyTest {
    @Test
    fun knownVectors() = runBlocking {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HashingCopy.copy(ByteArrayInputStream(ByteArray(0)), null).sha256,
        )
        assertEquals(
            Hashed(3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
            HashingCopy.copy(ByteArrayInputStream("abc".toByteArray()), null),
        )
    }

    @Test
    fun copiesAcrossChunksAndReportsProgress() = runBlocking {
        val data = ByteArray(HashingCopy.CHUNK * 2 + 17) { (it * 31).toByte() }
        val out = ByteArrayOutputStream()
        val seen = mutableListOf<Long>()
        val result = HashingCopy.copy(ByteArrayInputStream(data), out) { seen += it }
        assertArrayEquals(data, out.toByteArray())
        assertEquals(data.size.toLong(), result.size)
        assertEquals(data.size.toLong(), seen.last())
        assertEquals(seen.sorted(), seen)
        val expected = Hex.of(java.security.MessageDigest.getInstance("SHA-256").digest(data))
        assertEquals(expected, result.sha256)
    }

    @Test
    fun stopsWhenCancelled() {
        val job = Job()
        var reads = 0
        val endless = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (++reads == 3) job.cancel()
                return len
            }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { withContext(job) { HashingCopy.copy(endless, null) } }
        }
        assertEquals(3, reads)
    }
}
