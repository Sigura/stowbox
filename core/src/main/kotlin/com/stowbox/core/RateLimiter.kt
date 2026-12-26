// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Token bucket for Play requests: [burst] calls at once, then one per [intervalMillis]. Calls
 * wait their turn in order; nothing is retried here.
 */
class RateLimiter(
    private val intervalMillis: Long = 2_000,
    private val burst: Int = 3,
    private val now: () -> Long = System::currentTimeMillis,
) {
    init {
        require(intervalMillis > 0 && burst > 0)
    }

    private val mutex = Mutex()
    private var tokens = burst.toDouble()
    private var last = -1L

    suspend fun acquire() = mutex.withLock {
        while (true) {
            val t = now()
            if (last >= 0) tokens = minOf(burst.toDouble(), tokens + (t - last).toDouble() / intervalMillis)
            last = t
            if (tokens >= 1.0) {
                tokens -= 1.0
                return@withLock
            }
            delay(((1.0 - tokens) * intervalMillis).toLong().coerceAtLeast(1))
        }
    }

    suspend fun <T> run(block: suspend () -> T): T {
        acquire()
        return block()
    }
}
