// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import com.jobeen.hime.base.speech.external.ExternalVoiceSwitchStore
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守门测试（D 批 VA-M1）：两开关共用 [BooleanFileSwitch]，但缺省读口径
 * 必须分叉——语音开关默认开（损坏文件读成开，不断现有行为），外部
 * 开关默认关（损坏文件不得误读成开，外部接口默认不对第三方开放）。
 * 合并后任一口径串味即红。
 */
class BooleanFileSwitchDivergenceTest {

    @Test
    fun corruptContent_voiceDefaultsOn_externalDefaultsOff() {
        val dir = Files.createTempDirectory("switch-divergence").toFile()
        try {
            val voiceFile = File(dir, VoiceInputSwitchStore.FILE_NAME)
            voiceFile.writeText("xyz")
            assertTrue(VoiceInputSwitchStore(voiceFile).enabled)
            val externalFile = File(dir, ExternalVoiceSwitchStore.FILE_NAME)
            externalFile.writeText("xyz")
            assertFalse(ExternalVoiceSwitchStore(externalFile).enabled)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun explicitZeroAndOne_readSameOnBoth() {
        val dir = Files.createTempDirectory("switch-divergence").toFile()
        try {
            val voiceFile = File(dir, VoiceInputSwitchStore.FILE_NAME)
            voiceFile.writeText("0")
            assertFalse(VoiceInputSwitchStore(voiceFile).enabled)
            voiceFile.writeText("1")
            assertTrue(VoiceInputSwitchStore(voiceFile).enabled)
            val externalFile = File(dir, ExternalVoiceSwitchStore.FILE_NAME)
            externalFile.writeText("0")
            assertFalse(ExternalVoiceSwitchStore(externalFile).enabled)
            externalFile.writeText("1")
            assertTrue(ExternalVoiceSwitchStore(externalFile).enabled)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingFile_voiceDefaultsOn_externalDefaultsOff() {
        val dir = Files.createTempDirectory("switch-divergence").toFile()
        try {
            assertTrue(VoiceInputSwitchStore(File(dir, VoiceInputSwitchStore.FILE_NAME)).enabled)
            assertFalse(ExternalVoiceSwitchStore(File(dir, ExternalVoiceSwitchStore.FILE_NAME)).enabled)
        } finally {
            dir.deleteRecursively()
        }
    }
}
