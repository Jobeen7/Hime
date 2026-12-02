// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalVoiceSwitchStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("ext-voice-store").toFile()

    @Test fun defaultIsOffWhenFileMissing() {
        val dir = tempDir()
        val store = ExternalVoiceSwitchStore(File(dir, ExternalVoiceSwitchStore.FILE_NAME))
        assertFalse(store.enabled)
    }

    @Test fun defaultIsOffWhenFileCorrupt() {
        val dir = tempDir()
        File(dir, ExternalVoiceSwitchStore.FILE_NAME).writeText("garbage")
        val store = ExternalVoiceSwitchStore(File(dir, ExternalVoiceSwitchStore.FILE_NAME))
        assertFalse(store.enabled)
    }

    @Test fun setEnabledPersistsAndReloads() {
        val dir = tempDir()
        val file = File(dir, ExternalVoiceSwitchStore.FILE_NAME)
        val store = ExternalVoiceSwitchStore(file)
        assertTrue(store.setEnabled(true))
        assertTrue(store.enabled)
        assertEquals("1", file.readText())
        // 新实例重读磁盘：开保持开。
        val reloaded = ExternalVoiceSwitchStore(file)
        assertTrue(reloaded.enabled)
        assertTrue(reloaded.setEnabled(false))
        assertFalse(reloaded.enabled)
        assertEquals("0", file.readText())
    }

    @Test fun setEnabledSameValueIsNoopTrue() {
        val dir = tempDir()
        val store = ExternalVoiceSwitchStore(File(dir, ExternalVoiceSwitchStore.FILE_NAME))
        assertTrue(store.setEnabled(false))
        assertFalse(store.enabled)
    }

    @Test fun sharedReturnsSameInstanceForSamePath() {
        val dir = tempDir()
        val file = File(dir, ExternalVoiceSwitchStore.FILE_NAME)
        assertTrue(ExternalVoiceSwitchStore.shared(file) === ExternalVoiceSwitchStore.shared(file))
    }
}
