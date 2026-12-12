// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 死层删除守门（全仓重审修复批 6）：断言引用关系而非源码文本——
 * 已删死层类不得再出现在类路径上，MergeWiring 死桥方法不得复活；
 * 同时流通路径（真备份、端点配置）必须仍在，
 * 防止删过头。类名以字符串拼接构造，避免守门自身成为引用方。
 */
class DeadLayerRemovalGuardTest {

    private fun assertClassAbsent(name: String) {
        try {
            Class.forName(name)
            fail("dead class still present: $name")
        } catch (expected: ClassNotFoundException) {
            // 期望：死层已删。
        }
    }

    @Test
    fun deadLayerClasses_areAbsent() {
        val merge = "com.jobeen.hime.data.merge."
        val dead = listOf(
            "com.jobeen.hime.data.backup.Portable" + "Backup",
            merge + "Unified" + "Backup",
            merge + "Backup" + "Codec",
            merge + "Backup" + "Real",
            merge + "Backup" + "Io",
            merge + "Engine" + "Socket",
            merge + "Engine" + "Transport",
            merge + "Layout" + "Schema",
            merge + "Pair" + "Symbol",
            merge + "WebEditor" + "Guard",
            "com.jobeen.hime.engine.rime.core.Rime" + "KeyEvent",
            // 多语言引擎整删（2026-12-12）：引擎/安装/目录/下载与释义种子不得复活。
            merge + "Multi" + "langEngine",
            merge + "Multi" + "langInstall",
            merge + "Multi" + "langSchemes",
            "com.jobeen.hime.ui.screen.Multi" + "langDownloadRunner",
            // 外部引擎整删（2026-12-12）：通道/会话/端点编解码与输入域不得复活。
            merge + "Engine" + "Link",
            merge + "External" + "Engine",
            merge + "External" + "Session",
            merge + "External" + "EndpointCodec",
            "com.jobeen.hime.input.KeyAction" + "External",
            merge + "Jyutping" + "GlossSeed",
            merge + "Gloss" + "Table",
        )
        dead.forEach(::assertClassAbsent)
    }

    @Test
    fun mergeWiringDeadBridges_areAbsent() {
        val wiring = Class.forName("com.jobeen.hime.data.merge.MergeWiring")
        val methods = wiring.methods.map { it.name }.toSet()
        val dead = listOf(
            "fuzzyNormalize",
            "floatingSize",
            "hardwareCandidatePlacement",
            "hardwareKeyboardStatusText",
            "presetExternalMapping",
            "backupBuild",
            "backupVerify",
            "backupPack",
            "backupUnpack",
            "backupPackEncrypted",
            "backupUnpackEncrypted",
            "backupUnpackEncryptedForRestore",
            "backupFullCreate",
            "backupFullRestore",
            "peekSnapshot",
            "statusLines",
            "snapshotMergePrefsNow",
            "restoreMergePrefsSnapshot",
            "multi" + "langRoute",
            "inputSequenceDecision",
            "isJyutpingActive",
            "clipboardSyncSnapshot",
            "external" + "Endpoint",
            "setExternal" + "Endpoint",
            "external" + "Target",
            "external" + "Encode",
            "external" + "Decode",
        )
        val revived = dead.filter { it in methods }
        assertTrue("dead bridges revived: $revived", revived.isEmpty())
    }

    @Test
    fun livePaths_arePresent() {
        // 真备份唯一入口、符号配对生产实现仍在。
        assertNotNull(Class.forName("com.jobeen.hime.data.backup.BackupManager"))
        assertNotNull(Class.forName("com.jobeen.hime.input.PairingPolicy"))
        // 端点配置入口的读写桥仍在（值有流通消费方，不是仅保存）。
        val wiring = Class.forName("com.jobeen.hime.data.merge.MergeWiring")
        val methods = wiring.methods.map { it.name }.toSet()
        assertTrue("assistantEndpoint" in methods)
        assertTrue("setAssistantEndpoint" in methods)
    }
}
