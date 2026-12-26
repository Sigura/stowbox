// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

private fun hex(alg: String, b: ByteArray) = Hex.of(MessageDigest.getInstance(alg).digest(b))

class MemoryStore : PartStore {
    val parts = HashMap<String, ByteArray>()
    val files = HashMap<String, ByteArray>()
    override fun partSize(target: String) = parts[target]?.size?.toLong() ?: 0L
    override fun readPart(target: String): InputStream = ByteArrayInputStream(parts.getValue(target))
    override fun writePart(target: String, append: Boolean): OutputStream = object : ByteArrayOutputStream() {
        override fun close() {
            parts[target] = (if (append) parts[target] ?: ByteArray(0) else ByteArray(0)) + toByteArray()
        }
    }
    override fun deletePart(target: String) {
        parts.remove(target)
    }
    override fun commit(target: String) {
        files[target] = parts.remove(target)!!
    }
}

/** Serves byte arrays by URL; honours ranges unless [ignoreRange]. */
class FakeTransport(private val data: Map<String, ByteArray>, var ignoreRange: Boolean = false) : Transport {
    val calls = mutableListOf<Pair<String, Long>>()
    var cutAfter: Int? = null
    override suspend fun get(url: String, from: Long): TransportResponse {
        calls += url to from
        val bytes = data[url] ?: return TransportResponse(404, null, ByteArrayInputStream(ByteArray(0)), "Not Found")
        val ranged = from > 0 && !ignoreRange
        var body = if (ranged) bytes.copyOfRange(from.toInt(), bytes.size) else bytes
        cutAfter?.let { body = body.copyOf(minOf(it, body.size)) }
        return TransportResponse(if (ranged) 206 else 200, if (ranged) from else null, ByteArrayInputStream(body))
    }
}

class DownloadsTest {
    private val pkg = "org.example"
    private val base = ByteArray(3000) { it.toByte() }
    private val split = ByteArray(1200) { (it * 7).toByte() }
    private val remote = listOf(
        RemoteFile("config.arm64_v8a.apk", "u/split", split.size.toLong(), hex("SHA-1", split), hex("SHA-256", split), false),
        RemoteFile("base.apk", "u/base", base.size.toLong(), hex("SHA-1", base), hex("SHA-256", base).uppercase(), true),
    )

    @Test
    fun planPutsBaseFirstWithBackupNames() {
        val plan = DownloadPlan.plan(pkg, 5, remote)
        assertEquals(listOf("base_org.example_5.apk", "split_config.arm64_v8a_org.example_5.apk"), plan.map { it.target })
        assertEquals(listOf(null, "config.arm64_v8a"), plan.map { it.split })
        assertEquals(ExpectedHash("SHA-256", hex("SHA-256", base)), plan[0].expected)
    }

    @Test
    fun planNeedsOneBaseAndAHash() {
        assertThrows(DownloadException::class.java) { DownloadPlan.plan(pkg, 5, remote.filter { !it.isBase }) }
        val noHash = remote.map { it.copy(sha1 = "", sha256 = "") }
        assertThrows(DownloadException::class.java) { DownloadPlan.plan(pkg, 5, noHash) }
    }

    @Test
    fun sha1IsTheFallback() = runBlocking {
        val f = remote[1].copy(sha256 = "")
        val planned = DownloadPlan.plan(pkg, 5, listOf(f)).single()
        assertEquals("SHA-1", planned.expected.algorithm)
        val store = MemoryStore()
        val d = Downloader.download(planned, FakeTransport(mapOf("u/base" to base)), store)
        assertEquals(hex("SHA-256", base), d.sha256)
        assertArrayEquals(base, store.files["base_org.example_5.apk"])
    }

    @Test
    fun resumesFromThePartFile() = runBlocking {
        val planned = DownloadPlan.plan(pkg, 5, remote)[0]
        val store = MemoryStore()
        store.parts[planned.target] = base.copyOf(1000)
        val t = FakeTransport(mapOf("u/base" to base))
        val progress = mutableListOf<Long>()
        val d = Downloader.download(planned, t, store) { progress += it }
        assertEquals(listOf("u/base" to 1000L), t.calls)
        assertArrayEquals(base, store.files[planned.target])
        assertEquals(hex("SHA-256", base), d.sha256)
        assertEquals(3000L, progress.last())
    }

    @Test
    fun aWhole200AnswerStartsOver() = runBlocking {
        val planned = DownloadPlan.plan(pkg, 5, remote)[0]
        val store = MemoryStore()
        store.parts[planned.target] = base.copyOf(1000)
        Downloader.download(planned, FakeTransport(mapOf("u/base" to base), ignoreRange = true), store)
        assertArrayEquals(base, store.files[planned.target])
    }

    @Test
    fun completePartNeedsNoRequest() = runBlocking {
        val planned = DownloadPlan.plan(pkg, 5, remote)[0]
        val store = MemoryStore()
        store.parts[planned.target] = base.copyOf()
        val t = FakeTransport(emptyMap())
        Downloader.download(planned, t, store)
        assertTrue(t.calls.isEmpty())
        assertArrayEquals(base, store.files[planned.target])
    }

    @Test
    fun mismatchDeletesThePartAndNamesBothHashes() = runBlocking {
        val planned = DownloadPlan.plan(pkg, 5, remote)[0]
        val store = MemoryStore()
        val wrong = base.copyOf().also { it[10] = 99 }
        val e = assertThrows(DownloadException::class.java) {
            runBlocking { Downloader.download(planned, FakeTransport(mapOf("u/base" to wrong)), store) }
        }
        assertTrue(e.message, e.message!!.contains(hex("SHA-256", wrong)) && e.message!!.contains(hex("SHA-256", base)))
        assertTrue(store.parts.isEmpty() && store.files.isEmpty())
    }

    @Test
    fun shortBodyKeepsThePartForResume() = runBlocking {
        val planned = DownloadPlan.plan(pkg, 5, remote)[0]
        val store = MemoryStore()
        val t = FakeTransport(mapOf("u/base" to base)).apply { cutAfter = 500 }
        assertThrows(DownloadException::class.java) { runBlocking { Downloader.download(planned, t, store) } }
        assertEquals(500L, store.partSize(planned.target))
        t.cutAfter = null
        Downloader.download(planned, t, store)
        assertEquals(listOf("u/base" to 0L, "u/base" to 500L), t.calls)
        assertArrayEquals(base, store.files[planned.target])
    }

    @Test
    fun httpErrorIsReportedWithCode() = runBlocking {
        val planned = DownloadPlan.plan(pkg, 5, remote)[0].copy(url = "u/missing")
        val e = assertThrows(DownloadException::class.java) { runBlocking { Downloader.download(planned, FakeTransport(emptyMap()), MemoryStore()) } }
        assertEquals("base_org.example_5.apk: HTTP 404 Not Found", e.message)
    }

    @Test
    fun queueRunsAppsInOrderAndGoesOnAfterAFailure() = runBlocking {
        val t = FakeTransport(mapOf("u/base" to base, "u/split" to split))
        val store = MemoryStore()
        val finished = mutableListOf<String>()
        val resolved = mutableListOf<String>()
        val queue = DownloadQueue(
            t, store,
            resolve = { r ->
                resolved += r.packageName
                if (r.packageName == "bad") throw DownloadException("AppNotPurchased: not bought")
                DownloadPlan.plan(r.packageName, r.versionCode, remote)
            },
            finish = { r, files -> finished += "${r.packageName}:${files.size}" },
        )
        val results = queue.run(
            listOf(DownloadRequest("a", "A", 1, 10), DownloadRequest("bad", "Bad", 1, 10), DownloadRequest("b", "B", 2, 10)),
        )
        assertEquals(listOf("a", "bad", "b"), resolved)
        assertEquals(listOf("a:2", "b:2"), finished)
        assertEquals(Outcome.Failed("AppNotPurchased: not bought"), results[1].outcome)
        assertEquals(Outcome.Done(2, 4200), results[2].outcome)
        assertTrue(store.files.keys.containsAll(listOf("base_a_1.apk", "split_config.arm64_v8a_b_2.apk")))
    }

    @Test
    fun cancelStopsTheQueueAndKeepsParts() {
        val job = Job()
        var reads = 0
        val slow = Transport { _, _ ->
            TransportResponse(200, null, object : InputStream() {
                override fun read(): Int = 1
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (++reads == 2) job.cancel()
                    return minOf(len, 100)
                }
            })
        }
        val store = MemoryStore()
        val results = mutableListOf<AppResult>()
        val queue = DownloadQueue(slow, store, { r -> DownloadPlan.plan(r.packageName, 1, remote) }, { _, _ -> })
        assertThrows(CancellationException::class.java) {
            runBlocking { withContext(job) { queue.run(listOf(DownloadRequest("a", "A", 1, 1), DownloadRequest("b", "B", 1, 1)), onResult = { results += it }) } }
        }
        assertEquals(listOf(Outcome.Cancelled), results.map { it.outcome })
        assertFalse(store.parts.isEmpty())
    }
}
