// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayLogicTest {
    @Test
    fun limiterAllowsABurstThenOnePerInterval() = runTest {
        val limiter = RateLimiter(intervalMillis = 2000, burst = 3, now = { testScheduler.currentTime })
        val times = mutableListOf<Long>()
        repeat(5) { launch { limiter.acquire(); times += testScheduler.currentTime } }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(0L, 0L, 0L, 2000L, 4000L), times)
    }

    @Test
    fun limiterRefillsWhileIdle() = runTest {
        val limiter = RateLimiter(intervalMillis = 1000, burst = 2, now = { testScheduler.currentTime })
        limiter.acquire()
        limiter.acquire()
        testScheduler.advanceTimeBy(5000)
        val start = testScheduler.currentTime
        limiter.acquire()
        limiter.acquire()
        assertEquals(start, testScheduler.currentTime)
    }

    @Test
    fun updatesAreOnlyHigherVersionsOnPlay() {
        val installed = listOf(
            UpdateCheck.Installed("a", "A", 5),
            UpdateCheck.Installed("b", "B", 5),
            UpdateCheck.Installed("c", "C", 5),
            UpdateCheck.Installed("d", "D", 5),
        )
        val play = listOf(
            UpdateCheck.Available("a", 6, "2.0"),
            UpdateCheck.Available("b", 5, "1.0"),
            UpdateCheck.Available("c", 4, "0.9"),
        )
        assertEquals(listOf(UpdateCheck.Update("a", "A", 5, 6, "2.0")), UpdateCheck.updates(installed, play))
    }

    @Test
    fun batchesOfFifty() {
        assertEquals(listOf(50, 50, 20), UpdateCheck.batches((1..120).toList()).map { it.size })
    }

    @Test
    fun packageNamesAreOpenedOtherTextIsSearched() {
        assertTrue(PlayQuery.isPackageName("org.example.notes"))
        assertTrue(PlayQuery.isPackageName(" com.my_app.v2 "))
        assertFalse(PlayQuery.isPackageName("notes"))
        assertFalse(PlayQuery.isPackageName("google maps"))
        assertFalse(PlayQuery.isPackageName("v1.2"))
        assertFalse(PlayQuery.isPackageName("org..example"))
    }

    @Test
    fun certificateHashIsUrlSafeSha1WithoutPadding() {
        // SHA-1("abc") = a9993e364706816aba3e25717850c26c9cd0d89d
        assertEquals("qZk-NkcGgWq6PiVxeFDCbJzQ2J0", PlayCertificate.hash("abc".toByteArray()))
    }
}
