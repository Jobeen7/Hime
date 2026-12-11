// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.store

import com.jobeen.hime.testsupport.tempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I2 守门：BDS 导入探查目录改名（probeId → 最终 skinId）失败时，
 * 不得静默吞掉——失败即整包失败，删探查目录与暂存文件，不上登记，
 * 并报 rename_failed issue（原因可见）。
 */
class SkinImporterBdsRenameTest {

    private val onePxPng: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    )

    @Test fun renameFailure_failsWholeImport_noGhostEntry_noOrphanProbeDir() {
        val root = tempDir()
        try {
            // 最终 id 由皮肤名派生（无 hint 时）；预置同名非空目录使改名失败。
            val target = File(root, "skins/FinalSkin").apply {
                mkdirs()
                File(this, "keep.txt").writeText("pre-existing")
            }
            val bytes = makeBdsBytes(infoName = "FinalSkin")
            val result = SkinImporter.import(root, bytes, "final.bds")
            assertNull(result.skinId)
            assertNull(result.snapshot)
            assertTrue(
                "改名失败应报 rename_failed issue：${result.issues.map { it.code }}",
                result.issues.any { it.code == "rename_failed" },
            )
            assertTrue("登记表不得留幽灵条目", SkinCatalog.load(root).entries.isEmpty())
            assertFalse(
                "探查目录不得成孤儿占盘",
                File(root, "skins").listFiles()?.any { it.name.startsWith("skin-") } == true,
            )
            assertTrue("预置目标目录不得被删", target.isDirectory)
        } finally {
            root.deleteRecursively()
        }
    }

    /** 最小可解析 BDS（Info + light 单变体 + 8 键，达 MIN_KEYS=8 下限），与 BdsSkinParserTest 同构。 */
    private fun makeBdsBytes(infoName: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("Info.txt", "Name=$infoName\nAuthor=Tester\n".toByteArray())
            entry("light/port/gen.ini", "[PANEL]\nSIZE=1080,540\nBACK_STYLE=1\n".toByteArray())
            // 8 键一行（q/w/e/r/t/a/s/d），达 BdsSkinParser.MIN_KEYS 下限，
            // 否则解析在改名前即以 too_few_keys 拒收，测不到改名失败。
            val keysIni = buildString {
                append("[PANEL]\n")
                val labels = listOf("q", "w", "e", "r", "t", "a", "s", "d")
                for ((i, label) in labels.withIndex()) {
                    append("[KEY$i]\nVIEW_RECT=${i * 108},0,108,270\nCENTER=$label\nBACK_STYLE=1\n")
                }
            }
            entry("light/port/py_26.ini", keysIni.toByteArray())
            entry("light/res/default.css", "[STYLE1]\nNM_IMG=bg,0\n".toByteArray())
            entry("light/res/bg.til", "[IMG0]\nSOURCE_RECT=0,0,1,1\n".toByteArray())
            entry("light/res/bg.png", onePxPng)
        }
        return out.toByteArray()
    }
}
