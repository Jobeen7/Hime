// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.store

import com.jobeen.hime.skin.compat.BdsSkinParser
import com.jobeen.hime.testsupport.tempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 坏包导入不得删已装皮肤：探查解析只写 staging，解析失败时
 * 已装皮肤目录/资产/登记原样保留；登记写失败不上报成功。
 */
class SkinImporterBdsSafetyTest {

    private val onePxPng: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    )

    @Test fun badPackageWithInstalledHint_keepsInstalledSkinIntact() {
        val root = tempDir()
        try {
            val good = SkinImporter.import(
                root, makeBdsBytes("Installed", keyCount = 8), "good.bds",
                hintId = "installed1",
            )
            assertEquals("installed1", good.skinId)
            val skinDir = SkinCatalog.skinDir(root, "installed1")
            File(skinDir, "keep.txt").writeText("keep")
            val assetMarker = File(SkinCatalog.assetDir(root, "installed1"), "marker.txt")
            assetMarker.parentFile?.mkdirs()
            assetMarker.writeText("asset-keep")

            // 键数不足的坏包：解析会先提取资产再拒收，hint 指向已装皮肤。
            val bad = SkinImporter.import(
                root, makeBdsBytes("Installed", keyCount = 4), "bad.bds",
                hintId = "installed1",
            )
            assertNull(bad.skinId)
            assertNull(bad.snapshot)
            assertTrue("已装皮肤文件不得被删", File(skinDir, "keep.txt").isFile)
            assertTrue("已装资产不得被删", assetMarker.isFile)
            assertTrue("源文件不得被删", File(skinDir, "skin.bds").isFile)
            assertEquals(
                "登记条目须保留",
                "installed1", SkinCatalog.get(root, "installed1")?.id,
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun parserFailure_doesNotDeleteCallerAssetDir() {
        val root = tempDir()
        try {
            val assetDir = File(root, "assets").apply { mkdirs() }
            File(assetDir, "marker.txt").writeText("keep")
            val archive = File(root, "bad.bds").apply {
                writeBytes(makeBdsBytes("Bad", keyCount = 4))
            }
            val result = BdsSkinParser.parse(archive, "bad1", assetDir, "hash")
            assertNull(result.snapshot)
            assertTrue(
                "解析失败不得删调用方资产目录",
                File(assetDir, "marker.txt").isFile,
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun catalogWriteFailure_reportsInstallFailedNotSuccess() {
        val root = tempDir()
        try {
            // skins.json 是非空目录：登记原子写必失败。
            File(root, SkinCatalog.FILE_NAME).apply {
                mkdirs()
                File(this, "blocker").writeText("x")
            }
            val result = SkinImporter.import(
                root, makeBdsBytes("NewSkin", keyCount = 8), "new.bds",
            )
            assertNull("登记写失败不得上报 skinId", result.skinId)
            assertNull(result.snapshot)
            assertTrue(
                "应报 install_failed：${result.issues.map { it.code }}",
                result.issues.any { it.code == "install_failed" },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    /** 最小 BDS（Info + light 单变体 + N 键），与既有 BDS 测试同构。 */
    private fun makeBdsBytes(infoName: String, keyCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("Info.txt", "Name=$infoName\nAuthor=Tester\n".toByteArray())
            entry("light/port/gen.ini", "[PANEL]\nSIZE=1080,540\nBACK_STYLE=1\n".toByteArray())
            val labels = listOf("q", "w", "e", "r", "t", "a", "s", "d")
            val keysIni = buildString {
                append("[PANEL]\n")
                for (i in 0 until keyCount) {
                    append("[KEY$i]\nVIEW_RECT=${i * 108},0,108,270\n")
                    append("CENTER=${labels[i]}\nBACK_STYLE=1\n")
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
