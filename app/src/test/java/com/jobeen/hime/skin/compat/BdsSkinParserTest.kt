// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.testsupport.tempDir
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 皮肤包直读验收（合成装置，按参考实现的构造方式现场生成）：
 * Info.txt + light/port/py_26.ini + light/res/default.css + .til + .png，
 * stored 与 deflate 各一；覆盖多变体、切图、缺失资源警告、CRC 损坏拒收、
 * 加密拒收、穿越路径拒收。
 */
class BdsSkinParserTest {

    /** 1x1 透明 PNG（真实 PNG 字节，供背景资产解码断言用）。 */
    private val onePxPng: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    )

    /**
     * 合成皮肤包。keys: (label, center, up?) 三元组；两行（y=0 / y=270），每行 5 键，
     * 面板 1080x540，键宽 108 → widthWeight 0.1（M-F2 分数制）。
     */
    private fun makeBds(
        stored: Boolean = false,
        includeDark: Boolean = false,
        includeLight: Boolean = true,
        includeLightCss: Boolean = true,
        includeLightGen: Boolean = true,
        keys: List<Triple<String, String, String?>> = listOf(
            Triple("q", "q", "w"),
            Triple("w", "w", null),
            Triple("e", "e", null),
            Triple("r", "r", null),
            Triple("t", "t", null),
            Triple("a", "a", null),
            Triple("s", "s", null),
            Triple("d", "d", null),
            Triple("f", "f", null),
            Triple("g", "g", null),
        ),
        withBackspace: Boolean = true,
        infoName: String = "TestSkin",
        bgPng: ByteArray? = onePxPng,
        genIniOverride: String? = null,
        extraPngs: List<String> = emptyList(),
        /** M-F8：按 KEY 序号覆盖 VIEW_RECT（"x,y,w,h"），未覆盖的键走默认排布。 */
        rects: Map<Int, String>? = null,
    ): File {
        val file = File.createTempFile("bds-test", ".bds")
        val pageIni = buildString {
            append("[PANEL]\n")
            var i = 0
            for ((row, y) in listOf(0 to 0, 1 to 270)) {
                @Suppress("UNUSED_VARIABLE")
                val r = row
                for (col in 0 until 5) {
                    val idx = row * 5 + col
                    if (idx >= keys.size) break
                    val (label, center, up) = keys[idx]
                    append("[KEY$i]\n")
                    append("VIEW_RECT=${rects?.get(i) ?: "${col * 108},$y,108,270"}\n")
                    append("CENTER=$center\n")
                    if (up != null) append("UP=$up\n")
                    append("BACK_STYLE=1\n")
                    i++
                }
            }
            if (withBackspace) {
                append("[KEY$i]\n")
                append("VIEW_RECT=${rects?.get(i) ?: "540,270,108,270"}\n")
                append("CENTER=F36\n")
            }
        }
        val genIni = genIniOverride ?: "[PANEL]\nSIZE=1080,540\nBACK_STYLE=1\n"
        val css = "[STYLE1]\nNM_IMG=bg,0\n"
        val til = "[IMG0]\nSOURCE_RECT=0,0,1,1\n"
        ZipOutputStream(file.outputStream()).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                val e = ZipEntry(name)
                if (stored) {
                    e.method = ZipEntry.STORED
                    e.size = bytes.size.toLong()
                    e.crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(e)
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("Info.txt", "Name=$infoName\nAuthor=Tester\n".toByteArray())
            if (includeLight) {
                if (includeLightGen) entry("light/port/gen.ini", genIni.toByteArray())
                entry("light/port/py_26.ini", pageIni.toByteArray())
                if (includeLightCss) entry("light/res/default.css", css.toByteArray())
                entry("light/res/bg.til", til.toByteArray())
                if (bgPng != null) entry("light/res/bg.png", bgPng)
                for (name in extraPngs) entry("light/res/$name", onePxPng)
            }
            if (includeDark) {
                entry("dark/port/gen.ini", genIni.toByteArray())
                entry("dark/port/py_26.ini", pageIni.toByteArray())
                entry("dark/res/default.css", css.toByteArray())
                entry("dark/res/bg.til", til.toByteArray())
                entry("dark/res/bg.png", onePxPng)
            }
        }
        return file
    }

    @Test fun bdsParsesStoredAndDeflate() {
        for (stored in listOf(false, true)) {
            val dir = tempDir()
            val file = makeBds(stored = stored)
            try {
                val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
                val snap = result.snapshot
                assertNotNull("stored=$stored issues=${result.issues}", snap)
                snap!!
                assertEquals("TestSkin", snap.name)
                assertEquals(2, snap.layout.rows.size)
                assertEquals(11, snap.layout.keyCount)
                assertEquals(listOf(5, 6), snap.layout.rows.map { it.size })
                assertEquals("q", snap.layout.rows[0][0].label)
                // M-F2：旧断言 10.0 钉的是百分制 bug；分数制下 108/1080 = 0.1。
                assertEquals(0.1, snap.layout.rows[0][0].widthWeight, 0.001)
                assertEquals("退格", snap.layout.rows[1][5].label)
                assertTrue(snap.layout.rows[1][5].tap is com.jobeen.hime.skin.model.SkinAction.Command)
                assertNotNull(snap.style.backgroundImage)
                val bgFile = File(dir, "assets/light-res-bg.png")
                assertTrue(bgFile.isFile)
                assertEquals(onePxPng.size, bgFile.length().toInt())
                assertEquals(1 to 1, BdsSkinParser.pngDimensions(onePxPng))
            } finally {
                file.delete()
                dir.deleteRecursively()
            }
        }
    }

    /**
     * M-F2 守门（报告 FMT-M2 失败测试草图）：BDS 宽度须为分数制，与
     * LayoutEditorValidator 同口径（单键 ≤ 1.0、行和 ≤ 1.0）。
     * 现状是百分制（键宽 108 / 面板 1080 → 10.0），走编辑器校验即全红，
     * 且 JSON 往返会把行和归一、悄悄改单位。
     */
    @Test fun bdsWidthsAreFractions() {
        val dir = tempDir()
        val file = makeBds()
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            val snap = result.snapshot
            assertNotNull("issues=${result.issues}", snap)
            snap!!
            val weights = snap.layout.rows.flatten().map { it.widthWeight }
            assertTrue(weights.all { it in 0.0..1.0 })
            assertEquals(0.1, snap.layout.rows[0][0].widthWeight, 0.001)
            assertTrue(snap.layout.rows.all { row -> row.sumOf { it.widthWeight } <= 1.0 + 1e-9 })
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    /**
     * M-F3 守门（报告 FMT-M3 失败测试草图）：浅色变体缺 css/gen.ini 时
     * 不抛、不整包拒收，应回落深色变体。现状：`readVariant` 的两处
     * `zip.text` 未包 runCatching，缺条目即抛，`parse()` 外层转
     * `invalid_archive`，深色根本没机会试。
     */
    @Test fun bdsMissingLightCss_fallsBackToDark() {
        val dir = tempDir()
        val file = makeBds(includeDark = true, includeLightCss = false)
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            val snap = result.snapshot
            assertNotNull("issues=${result.issues}", snap)
            snap!!
            assertEquals(2, snap.layout.rows.size)
            assertEquals("q", snap.layout.rows[0][0].label)
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    @Test fun bdsMissingLightGen_fallsBackToDark() {
        val dir = tempDir()
        val file = makeBds(includeDark = true, includeLightGen = false)
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            assertNotNull("issues=${result.issues}", result.snapshot)
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    @Test fun bdsNoLightAtAll_fallsBackToDark() {
        val dir = tempDir()
        val file = makeBds(includeDark = true, includeLight = false)
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            val snap = result.snapshot
            assertNotNull("issues=${result.issues}", snap)
            assertEquals(2, snap!!.layout.rows.size)
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    /**
     * M-F8 守门（报告 FMT-M9 失败测试草图，推导级）：行分组按容差聚类，
     * y=100.9 与 y=101.1（差 0.2px）须同行。现状按 boxY.toInt() 截断，
     * 100 与 101 分属两行。
     */
    @Test fun bdsRowGrouping_toleratesSubPixelJitter() {
        val dir = tempDir()
        val file = makeBds(
            rects = mapOf(
                0 to "0,100.9,108,270",
                1 to "108,101.1,108,270",
            ),
        )
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            val snap = result.snapshot
            assertNotNull("issues=${result.issues}", snap)
            snap!!
            // 行：y=0（e/r/t）、y≈101（q/w）、y=270（a/s/d/f/g/退格）。
            assertEquals(3, snap.layout.rows.size)
            val jitterRow = snap.layout.rows.first { row -> row.any { it.label == "q" } }
            assertTrue(jitterRow.any { it.label == "w" })
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    /** S9 导入校验层：单边超 4096 px 的图只记 issue、不落盘，布局本身仍解析。 */
    @Test fun bdsOversizeSideImageSkipped() {
        val dir = tempDir()
        val wide = onePxPng.copyOf().also { bytes ->
            // IHDR 宽（大端，偏移 16..19）改成 5000，字节数仍很小。
            bytes[16] = 0
            bytes[17] = 0
            bytes[18] = 0x13
            bytes[19] = 0x88.toByte()
        }
        assertEquals(5000 to 1, BdsSkinParser.pngDimensions(wide))
        val file = makeBds(bgPng = wide)
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            assertNotNull(result.snapshot)
            assertNull(result.snapshot!!.style.backgroundImage)
            assertTrue(result.issues.any { it.code == "image_too_large" })
            assertFalse(File(dir, "assets/light-res-bg.png").isFile)
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    /** S9 导入校验层：单文件超 1 MiB 的图只记 issue、不落盘。 */
    @Test fun bdsOversizeBytesImageSkipped() {
        val dir = tempDir()
        val big = onePxPng + ByteArray(1_048_576)
        val file = makeBds(bgPng = big)
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            assertNotNull(result.snapshot)
            assertNull(result.snapshot!!.style.backgroundImage)
            assertTrue(result.issues.any { it.code == "image_too_large" })
            assertFalse(File(dir, "assets/light-res-bg.png").isFile)
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    @Test fun bdsDarkBackgroundKeptSeparate() {
        val dir = tempDir()
        val file = makeBds(includeDark = true)
        try {
            val snap = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1").snapshot
            assertNotNull(snap)
            assertNotNull(snap!!.style.backgroundImage)
            assertNotNull(snap.style.darkBackgroundImage)
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    @Test fun bdsMissingChinesePageRejected() {
        val file = File.createTempFile("bds-test", ".bds")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("Info.txt"))
                zip.write("Name=X\n".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("light/port/en_26.ini"))
                zip.write("[KEY0]\nVIEW_RECT=0,0,108,270\nCENTER=q\n".toByteArray())
                zip.closeEntry()
            }
            val result = BdsSkinParser.parse(file, "x", tempDir(), "h")
            assertNull(result.snapshot)
            assertTrue(result.issues.any { it.code == "no_chinese_page" })
        } finally {
            file.delete()
        }
    }

    @Test fun bdsTooFewKeysRejected() {
        val dir = tempDir()
        val file = makeBds(keys = listOf(Triple("q", "q", null)), withBackspace = false)
        try {
            val result = BdsSkinParser.parse(file, "x", File(dir, "assets"), "h")
            assertNull(result.snapshot)
            assertTrue(result.issues.any { it.code == "too_few_keys" })
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    @Test fun bdsTraversalRejected() {
        val file = File.createTempFile("bds-test", ".bds")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry("../evil.txt"))
                zip.write("pwn".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("Info.txt"))
                zip.write("Name=X\n".toByteArray())
                zip.closeEntry()
            }
            val result = BdsSkinParser.parse(file, "x", tempDir(), "h")
            assertNull(result.snapshot)
        } finally {
            file.delete()
        }
    }

    /** 按名定位某条目的本地头，返回其数据区首字节偏移（未找到抛错）。 */
    private fun localDataOffset(bytes: ByteArray, entryName: String): Int {
        val sig = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        var i = 0
        while (i <= bytes.size - 4) {
            if (bytes.sliceArray(i until i + 4).contentEquals(sig)) {
                val nameLen = (bytes[i + 26].toInt() and 0xFF) or ((bytes[i + 27].toInt() and 0xFF) shl 8)
                val extraLen = (bytes[i + 28].toInt() and 0xFF) or ((bytes[i + 29].toInt() and 0xFF) shl 8)
                val name = bytes.sliceArray(i + 30 until i + 30 + nameLen).toString(Charsets.UTF_8)
                if (name == entryName) return i + 30 + nameLen + extraLen
            }
            i++
        }
        error("entry not found: $entryName")
    }

    private fun localHeaderOffset(bytes: ByteArray, entryName: String): Int {
        val sig = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        var i = 0
        while (i <= bytes.size - 4) {
            if (bytes.sliceArray(i until i + 4).contentEquals(sig)) {
                val nameLen = (bytes[i + 26].toInt() and 0xFF) or ((bytes[i + 27].toInt() and 0xFF) shl 8)
                val name = bytes.sliceArray(i + 30 until i + 30 + nameLen).toString(Charsets.UTF_8)
                if (name == entryName) return i
            }
            i++
        }
        error("entry not found: $entryName")
    }

    @Test fun bdsCorruptCrcRejected() {
        // 破坏布局条目 py_26.ini 的数据（CRC 失配）→ 整包拒收，且不落盘。
        val file = makeBds(stored = true)
        val dir = tempDir()
        val assetDir = File(dir, "assets")
        try {
            val bytes = file.readBytes()
            val dataAt = localDataOffset(bytes, "light/port/py_26.ini")
            bytes[dataAt] = (bytes[dataAt].toInt() xor 0x20).toByte()
            file.writeBytes(bytes)
            val result = BdsSkinParser.parse(file, "x", assetDir, "h")
            assertNull("issues=${result.issues}", result.snapshot)
            assertTrue(result.issues.any { it.code == "invalid_archive" })
            assertFalse("拒收后资产目录须清理", assetDir.exists())
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    @Test fun bdsInfoCorruptFallsBackToId() {
        // Info.txt 损坏只影响显示名（软回落为皮肤 id），布局仍可用。
        val file = makeBds(stored = true)
        try {
            val bytes = file.readBytes()
            val dataAt = localDataOffset(bytes, "Info.txt")
            bytes[dataAt] = (bytes[dataAt].toInt() xor 0x20).toByte()
            file.writeBytes(bytes)
            val result = BdsSkinParser.parse(file, "x", tempDir(), "h")
            assertNotNull(result.snapshot)
            assertEquals("x", result.snapshot!!.name)
            assertTrue(result.issues.any { it.code == "info_missing" })
        } finally {
            file.delete()
        }
    }

    @Test fun bdsEncryptedRejected() {
        // 布局条目本地头置加密位 → 整包拒收。
        val file = makeBds(stored = true)
        try {
            val bytes = file.readBytes()
            val headerAt = localHeaderOffset(bytes, "light/port/py_26.ini")
            bytes[headerAt + 6] = 1 // 本地头通用标志位 bit0 = 加密
            file.writeBytes(bytes)
            val result = BdsSkinParser.parse(file, "x", tempDir(), "h")
            assertNull(result.snapshot)
        } finally {
            file.delete()
        }
    }

    @Test fun bdsTooManyEntriesRejected() {
        val file = File.createTempFile("bds-test", ".bds")
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                for (i in 0..BdsArchive.MAX_ENTRIES) {
                    zip.putNextEntry(ZipEntry("e$i.txt"))
                    zip.closeEntry()
                }
            }
            val result = BdsSkinParser.parse(file, "x", tempDir(), "h")
            assertNull(result.snapshot)
        } finally {
            file.delete()
        }
    }

    @Test fun bdsEmptyFileRejected() {
        val file = File.createTempFile("bds-test", ".bds")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            val result = BdsSkinParser.parse(file, "x", tempDir(), "h")
            assertNull(result.snapshot)
        } finally {
            file.delete()
        }
    }

    @Test fun bdsIniDecoySectionsIgnored() {
        val ini = BdsIni("[KEY1]\nCENTER=q\n[KEY2\u200b]\nCENTER=z\n[KEY3]\nCENTER=e\nCENTRE=x")
        assertEquals("q", ini["KEY1"]["CENTER"])
        assertEquals("e", ini["KEY3"]["CENTER"])
        assertTrue(ini["KEY2"].isEmpty())
    }

    // E1：FMT-m11 —— 段行尾随注释不再作废整个段；值内联注释被剥离。
    // 红（旧代码）：`[PANEL] ; 注释` 不匹配段头，SIZE 键被丢弃。
    @Test fun bdsIni_trailingCommentDoesNotVoidSection() {
        val ini = BdsIni("[PANEL] ; 注释\nSIZE=1080, 540 ; x\nBACK_STYLE=1 # y\n")
        assertEquals("1080, 540", ini["PANEL"]["SIZE"])
        assertEquals("1", ini["PANEL"]["BACK_STYLE"])
        val ini2 = BdsIni("[PANEL];comment\nSIZE=1080,540\n")
        assertEquals("1080,540", ini2["PANEL"]["SIZE"])
    }

    // E1：FMT-m12 —— 背景回落优先取 background/bg 特征名文件。
    // 红（旧代码）：按名字排序取首张，keycap.png 会被当作背景图。
    @Test fun bdsBackgroundFallback_prefersBackgroundNamedPng() {
        val dir = tempDir()
        val file = makeBds(
            bgPng = null,
            genIniOverride = "[PANEL]\nSIZE=1080,540\n",
            extraPngs = listOf("keycap.png", "background.png"),
        )
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            val snap = result.snapshot
            assertNotNull("issues=${result.issues}", snap)
            assertTrue(
                "background should be background.png, got ${snap!!.style.backgroundImage}",
                snap.style.backgroundImage?.contains("background") == true,
            )
            assertTrue(result.issues.none { it.code == "background_image_guessed" })
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    // E1：FMT-m12 —— 无特征名文件时仍取首张（行为不变），但记一条 issue。
    @Test fun bdsBackgroundFallback_guessedSpriteIsReported() {
        val dir = tempDir()
        val file = makeBds(
            bgPng = null,
            genIniOverride = "[PANEL]\nSIZE=1080,540\n",
            extraPngs = listOf("keycap.png"),
        )
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            val snap = result.snapshot
            assertNotNull("issues=${result.issues}", snap)
            assertTrue(snap!!.style.backgroundImage?.contains("keycap") == true)
            assertTrue(result.issues.any { it.code == "background_image_guessed" })
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }

    // E1：FMT-m13 —— BACK_STYLE 超 20 层不再静默截断，记一条 issue。
    // 红（旧代码）：第 21 层起无声丢弃，issues 里无记录。
    @Test fun bdsBackStyle_overTwentyLayersIsReported() {
        val dir = tempDir()
        val ids = (1..21).joinToString(",")
        val file = makeBds(genIniOverride = "[PANEL]\nSIZE=1080,540\nBACK_STYLE=$ids\n")
        try {
            val result = BdsSkinParser.parse(file, "testskin", File(dir, "assets"), "hash1")
            assertNotNull("issues=${result.issues}", result.snapshot)
            val truncated = result.issues.filter { it.code == "back_style_truncated" }
            assertEquals(1, truncated.size)
            assertEquals(listOf(1), truncated[0].args)
        } finally {
            file.delete()
            dir.deleteRecursively()
        }
    }
}
