// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.skin.compat.BdsSkinParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * 快照工厂验收：导入 → 缓存 peek → 深浅翻转代次 +1 → 外观/布局按 id 配对。
 * 全部走临时目录，不碰真机皮肤库。
 */
class SkinSnapshotFactoryTest {

    private fun tempRoot(): File =
        File(System.getProperty("java.io.tmpdir"), "hime-factory-${System.nanoTime()}").apply { mkdirs() }

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.readBytes()

    @Test fun importPeekAndDarkModeGeneration() {
        val root = tempRoot()
        try {
            SkinSnapshotFactory.configure(root)
            val yaml = resource("user_theme_ref.yaml")
            val result = SkinImporter.import(root, yaml, "theme.yaml", "yamlskin")
            assertNotNull(result.snapshot)
            assertEquals("yamlskin", result.skinId)
            val snap = result.snapshot!!
            assertEquals(35, snap.layout.keyCount)
            assertEquals(1, snap.generation)
            // 缓存 peek：同一实例。
            assertEquals(snap, SkinSnapshotFactory.peek("yamlskin"))
            // 深浅首次通知不翻代次；翻转才 +1。
            assertEquals(false, SkinSnapshotFactory.noteDarkMode(false))
            assertEquals(1, SkinSnapshotFactory.peek("yamlskin")!!.generation)
            assertEquals(false, SkinSnapshotFactory.noteDarkMode(false))
            // 激活后翻转才影响代次（未激活时 peekActive 为 null，代次不动）。
            assertTrue(SkinCatalog.setActivated(root, "yamlskin"))
            assertEquals(true, SkinSnapshotFactory.noteDarkMode(true))
            assertEquals(2, SkinSnapshotFactory.peek("yamlskin")!!.generation)
            assertEquals(2, SkinSnapshotFactory.peekActive()!!.generation)
            // 登记表落盘。
            assertTrue(File(root, "skins.json").isFile)
            assertEquals("yamlskin", SkinCatalog.active(root)?.id)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun appearanceThenLayoutPairById() {
        val root = tempRoot()
        try {
            SkinSnapshotFactory.configure(root)
            // 先导外观（无布局）：快照为 null，登记样式待配对。
            val appearance = SkinImporter.import(
                root, resource("appearance-paper.json"), "appearance.json", "builtin-paper",
            )
            assertNull(appearance.snapshot)
            assertEquals("builtin-paper", appearance.skinId)
            assertTrue(appearance.issues.any { it.code == "style_stored_pending_layout" })
            assertNull(SkinSnapshotFactory.peek("builtin-paper"))
            // 再导同 id 布局：快照合并外观样式。
            val layout = SkinImporter.import(
                root, resource("layout-qwerty26.json"), "layout.json", "builtin-paper",
            )
            val snap = layout.snapshot
            assertNotNull(snap)
            snap!!
            assertEquals(31, snap.layout.keyCount)
            assertEquals("#FFFCF6", snap.style.colors["key"])
            assertEquals("#2E261D", snap.style.colors["text"])
            assertEquals(6.0, snap.style.keycap.cornerRadius)
            // 缓存失效后从源文件重建，结果一致。
            SkinSnapshotFactory.invalidate("builtin-paper")
            val rebuilt = SkinSnapshotFactory.peek("builtin-paper")
            assertNotNull(rebuilt)
            assertEquals(31, rebuilt!!.layout.keyCount)
            assertEquals("#FFFCF6", rebuilt.style.colors["key"])
        } finally {
            root.deleteRecursively()
        }
    }

    /**
     * M-I13 守门（报告 F-13 草图）：内存缓存快照后，还原写盘同 id 新内容
     * → peek 即新内容。注意口径变化：F-13 的旧 bug（未失效前 peek 仍是
     * 旧快照）已由 P-05 的源文件 stat 检查关闭——peek 在源文件 mtime／
     * 长度变化时自行重建；M-I13 的还原时显式 invalidateAll 仍保留
     * （跨进程／stat 同值时的兜底）。本测试钉 P-05 的自愈行为：
     * 改文件（改色值并推后 mtime 保证 stat 一定变化——同长替换在
     * 同一毫秒内写盘时 mtime 可能不变）后不调失效即读到新内容；
     * 再显式 invalidateAll 后仍是新内容。
     */
    @Test fun restoreSameIdNewContent_peekReturnsNewAfterInvalidate() {
        val root = tempRoot()
        try {
            SkinSnapshotFactory.configure(root)
            val appearance = SkinImporter.import(
                root, resource("appearance-paper.json"), "appearance.json", "builtin-paper",
            )
            assertNull(appearance.snapshot)
            val layout = SkinImporter.import(
                root, resource("layout-qwerty26.json"), "layout.json", "builtin-paper",
            )
            val snap = layout.snapshot
            assertNotNull(snap)
            assertEquals("#FFFCF6", snap!!.style.colors["key"])
            // 缓存 peek：同一实例。
            assertEquals(snap, SkinSnapshotFactory.peek("builtin-paper"))
            // 还原写盘：同 id 新内容（改 key 色）。
            val appearanceFile = File(root, "skins/builtin-paper/appearance.json")
            assertTrue(appearanceFile.isFile)
            val original = appearanceFile.readText()
            val rewritten = original.replace("#FFFCF6", "#112233")
            assertTrue(rewritten != original)
            appearanceFile.writeText(rewritten)
            appearanceFile.setLastModified(System.currentTimeMillis() + 5000)
            // P-05：源文件 stat 变了，peek 自行重建，不再返回旧快照。
            assertEquals("#112233", SkinSnapshotFactory.peek("builtin-paper")!!.style.colors["key"])
            // 还原后失效：再 peek 仍是新内容。
            SkinSnapshotFactory.invalidateAll()
            assertEquals("#112233", SkinSnapshotFactory.peek("builtin-paper")!!.style.colors["key"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun unknownFormatRejected() {
        val root = tempRoot()
        try {
            val result = SkinImporter.import(root, "hello world".toByteArray(), "note.txt")
            assertNull(result.snapshot)
            assertNull(result.skinId)
            assertTrue(result.issues.any { it.code == "unknown_format" })
            assertTrue(SkinCatalog.list(root).isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    // E1：F-16 —— 入口上限与 BDS 解析层对齐为 64 MiB（此前 256 MiB，
    // 64–256 MiB 的包必在解析层被拒，却已先占满内存）。
    @Test fun importLimitAlignedWithBdsArchive() {
        assertEquals(64 * 1024 * 1024, SkinImporter.MAX_SKIN_IMPORT_BYTES)
        val root = tempRoot()
        try {
            val big = ByteArray(SkinImporter.MAX_SKIN_IMPORT_BYTES + 1)
            val result = SkinImporter.import(root, big, "big.bds")
            assertNull(result.snapshot)
            assertTrue(result.issues.any { it.code == "file_too_large" })
        } finally {
            root.deleteRecursively()
        }
    }

    // E1：F-17 —— 空 ZIP（PK\x05\x06）与分卷标记（PK\x07\x08）走 BDS
    // 分支报 invalid_archive，不再报“未知格式”。
    @Test fun sniffKind_emptyZipGoesToBdsBranch() {
        assertEquals(
            com.jobeen.hime.skin.model.SkinSource.BDS,
            SkinImporter.sniffKind(byteArrayOf(0x50, 0x4B, 0x05, 0x06, 0, 0)),
        )
        assertEquals(
            com.jobeen.hime.skin.model.SkinSource.BDS,
            SkinImporter.sniffKind(byteArrayOf(0x50, 0x4B, 0x07, 0x08, 0, 0)),
        )
        val root = tempRoot()
        try {
            val result = SkinImporter.import(
                root, byteArrayOf(0x50, 0x4B, 0x05, 0x06) + ByteArray(18), "empty.zip",
            )
            assertNull(result.snapshot)
            assertTrue(result.issues.any { it.code == "invalid_archive" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun sniffKinds() {
        val zipMagic = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0, 0)
        assertEquals(
            com.jobeen.hime.skin.model.SkinSource.BDS,
            SkinImporter.sniffKind(zipMagic),
        )
        assertEquals(
            com.jobeen.hime.skin.model.SkinSource.YAML_THEME,
            SkinImporter.sniffKind(resource("user_theme_ref.yaml")),
        )
        assertEquals(
            com.jobeen.hime.skin.model.SkinSource.APPEARANCE_JSON,
            SkinImporter.sniffKind(resource("layout-qwerty26.json")),
        )
        assertEquals(
            com.jobeen.hime.skin.model.SkinSource.APPEARANCE_JSON,
            SkinImporter.sniffKind(resource("appearance-paper.json")),
        )
    }

    @Test fun bdsImportRoundTrip() {
        // 最小合成包经导入器走完整链路（与 BdsSkinParserTest 的装置同形、更小）。
        val root = tempRoot()
        try {
            val bytes = buildMinimalBds()
            val result = SkinImporter.import(root, bytes, "mini.bds", "minibds")
            assertNotNull(result.snapshot)
            assertEquals(8, result.snapshot!!.layout.keyCount)
            assertTrue(File(root, "skins/minibds/skin.bds").isFile)
            assertTrue(File(root, "skins.json").isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun buildMinimalBds(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("Info.txt", "Name=Mini\nAuthor=T\n".toByteArray())
            entry("light/port/gen.ini", "[PANEL]\nSIZE=1080,540\nBACK_STYLE=1\n".toByteArray())
            val ini = buildString {
                for (i in 0 until 8) {
                    append("[KEY$i]\nVIEW_RECT=${i * 108},0,108,270\nCENTER=${'a' + i}\n")
                }
            }
            entry("light/port/py_26.ini", ini.toByteArray())
            entry("light/res/default.css", "[STYLE1]\nNM_IMG=bg,0\n".toByteArray())
            entry("light/res/bg.til", "[IMG0]\nSOURCE_RECT=0,0,1,1\n".toByteArray())
            val png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
            )
            entry("light/res/bg.png", png)
        }
        return out.toByteArray()
    }

    @Test fun import_oversizedBytes_rejected() {
        // P2-1：超 MAX_SKIN_IMPORT_BYTES 的皮肤文件在入口即拒，不解析、不落盘。
        val root = tempRoot()
        try {
            SkinSnapshotFactory.configure(root)
            val bytes = ByteArray(SkinImporter.MAX_SKIN_IMPORT_BYTES + 1)
            val result = SkinImporter.import(root, bytes, "big.zip", "bigskin")
            assertNull(result.snapshot)
            assertNull(result.skinId)
            assertTrue(result.issues.any { it.code == "file_too_large" })
        } finally {
            root.deleteRecursively()
        }
    }
}
