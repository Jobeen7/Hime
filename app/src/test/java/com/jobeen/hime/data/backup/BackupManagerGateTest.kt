// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.backup

import com.jobeen.hime.data.merge.MergeFeatureGate
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Test

/** 备份门控接真链：关时创建备份在采集/落盘前即拒绝（还原不受门控管）。 */
class BackupManagerGateTest {

    @After
    fun tearDown() {
        MergeFeatureGate.clearAll()
    }

    @Test
    fun createBackup_gateOff_throwsBeforeCollecting() = runBlocking {
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.BACKUP, false)
        assertThrows(BackupManager.BackupException::class.java) {
            runBlocking { BackupManager.createBackup("password123".toCharArray()) }
        }
        Unit
    }
}
