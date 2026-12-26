// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApkFactsTest {
    @Test
    fun nativeAbisFromEntries() {
        val entries = sequenceOf(
            "AndroidManifest.xml", "lib/arm64-v8a/libfoo.so", "lib/arm64-v8a/libbar.so",
            "lib/x86_64/libfoo.so", "lib/readme.txt", "assets/lib/armeabi/x.so",
        )
        assertEquals(listOf("arm64-v8a", "x86_64"), ApkFacts.nativeAbis(entries))
        assertEquals(emptyList<String>(), ApkFacts.nativeAbis(sequenceOf("classes.dex")))
    }

    @Test
    fun splitAbiNames() {
        assertEquals("arm64-v8a", ApkFacts.splitAbi("config.arm64_v8a"))
        assertEquals("armeabi-v7a", ApkFacts.splitAbi("config.armeabi_v7a"))
        assertEquals("x86_64", ApkFacts.splitAbi("config.x86_64"))
        assertEquals("x86", ApkFacts.splitAbi("config.x86"))
        assertEquals("arm64-v8a", ApkFacts.splitAbi("feature_maps.config.arm64_v8a"))
        assertNull(ApkFacts.splitAbi("config.xxhdpi"))
        assertNull(ApkFacts.splitAbi("config.en"))
        assertNull(ApkFacts.splitAbi(null))
        assertNull(ApkFacts.splitAbi("feature_maps"))
    }

    @Test
    fun splitDensities() {
        assertEquals(480, ApkFacts.splitDensityDpi("config.xxhdpi"))
        assertNull(ApkFacts.splitDensityDpi("config.arm64_v8a"))
    }
}
