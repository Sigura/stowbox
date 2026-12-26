// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressTrackerTest {
    @Test
    fun addsUpOverAppsAndDropsSkippedOnes() {
        val t = ProgressTracker(listOf("A", "B", "C"), listOf(100, 50, 30))
        assertEquals(180, t.snapshot().total)

        t.startApp(0, fileCount = 2, appTotal = 100)
        t.startFile(1)
        val mid = t.bytes(40)
        assertEquals("A", mid.label)
        assertEquals(1, mid.fileIndex)
        assertEquals(40, mid.totalDone)
        assertEquals(0.4f, mid.appFraction, 0.0001f)
        assertEquals(100, t.bytes(100).totalDone)
        assertEquals(100, t.finishApp(100).totalDone)

        t.startApp(1, fileCount = 1, appTotal = 50)
        val skipped = t.finishApp(0)
        assertEquals(130, skipped.total)
        assertEquals(100, skipped.totalDone)

        t.startApp(2, fileCount = 1, appTotal = 30)
        val end = t.finishApp(30)
        assertEquals(130, end.totalDone)
        assertEquals(1f, end.totalFraction, 0f)
    }

    @Test
    fun appSizeAtStartReplacesTheEstimate() {
        val t = ProgressTracker(listOf("A"), listOf(10))
        assertEquals(25, t.startApp(0, 1, 25).total)
    }

    @Test
    fun emptyJobHasNoProgress() {
        val p = ProgressTracker(emptyList(), emptyList()).snapshot()
        assertEquals(0f, p.totalFraction, 0f)
        assertEquals(0, p.appCount)
    }
}
