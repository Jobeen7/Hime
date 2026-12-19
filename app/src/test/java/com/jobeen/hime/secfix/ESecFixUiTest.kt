package com.jobeen.hime.secfix

import com.jobeen.hime.ui.collectSearchMatches
import com.jobeen.hime.ui.safeDictFileBase
import com.jobeen.hime.ui.screen.effectivePort
import com.jobeen.hime.ui.screen.fuzzyContains
import com.jobeen.hime.ui.screen.isAppCustomSoundFile
import com.jobeen.hime.ui.screen.isPlainSchemaId
import com.jobeen.hime.ui.screen.newImageFileName
import com.jobeen.hime.ui.screen.readStatsImportText
import com.jobeen.hime.ui.screen.zipHasAnyLuaScript
import com.jobeen.hime.ui.settings.DictionaryLookup
import com.jobeen.hime.ui.settings.isUnderRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ESecFixUiTest {

    @Test
    fun customSoundDelete_onlyAppCreatedFileInFilesDir() {
        val dir = Files.createTempDirectory("e-sound").toFile()
        assertTrue(isAppCustomSoundFile(dir, File(dir, "custom_key_sound.mp3").path))
        assertFalse(isAppCustomSoundFile(dir, File(dir, "databases/user.db").path))
        assertFalse(isAppCustomSoundFile(dir, "/data/data/other/custom_key_sound.mp3"))
        assertFalse(isAppCustomSoundFile(dir, ""))
    }

    @Test
    fun zipLuaCheck_topLevelRimeLuaCounts() {
        val dir = Files.createTempDirectory("e-zip").toFile()
        val zip = File(dir, "pkg.zip")
        ZipOutputStream(zip.outputStream()).use {
            it.putNextEntry(ZipEntry("rime.lua")); it.write("return {}".toByteArray()); it.closeEntry()
            it.putNextEntry(ZipEntry("x.schema.yaml")); it.write("a: b".toByteArray()); it.closeEntry()
        }
        assertTrue(zipHasAnyLuaScript(zip))
        val clean = File(dir, "clean.zip")
        ZipOutputStream(clean.outputStream()).use {
            it.putNextEntry(ZipEntry("x.schema.yaml")); it.write("a: b".toByteArray()); it.closeEntry()
        }
        assertFalse(zipHasAnyLuaScript(clean))
    }

    @Test
    fun plainSchemaId_rejectsTraversal() {
        assertTrue(isPlainSchemaId("wanxiang_lite"))
        assertFalse(isPlainSchemaId("../../etc/passwd"))
        assertFalse(isPlainSchemaId("a/b"))
        assertFalse(isPlainSchemaId(""))
    }

    @Test
    fun toolbarImageName_sanitizesExtension() {
        assertTrue(newImageFileName(null, "images/photo").endsWith(".bin"))
        assertTrue(newImageFileName(null, "png").endsWith(".png"))
        assertTrue(newImageFileName("image/png", "evil/x").endsWith(".png"))
    }

    @Test
    fun dictionaryLookup_importTablesCannotEscapeOrCycle() {
        val root = Files.createTempDirectory("e-dict").toFile()
        val dicts = File(root, "dicts").apply { mkdirs() }
        File(root, "outside.dict.yaml").writeText("---\n...\nsecret\tcode\n")
        File(dicts, "main.dict.yaml").writeText(
            "import_tables:\n  - ../outside\n  - main\n  - sub\n...\nword\tcode\n",
        )
        File(dicts, "sub.dict.yaml").writeText("import_tables:\n  - main\n...\n")
        val tables = DictionaryLookup.builtInTables(dicts, "main").map { it.name }
        assertEquals(listOf("main.dict.yaml", "sub.dict.yaml"), tables)
    }

    @Test
    fun fuzzyContains_longQueryRejectedTypoStillMatches() {
        assertFalse(fuzzyContains("键盘", "键".repeat(100_000)))
        assertTrue(fuzzyContains("keyboard", "keybord"))
    }

    @Test
    fun statsImportText_smallRoundTrips() {
        assertEquals("{}", readStatsImportText(ByteArrayInputStream("{}".toByteArray())))
    }

    @Test
    fun searchMatches_symlinkOutsideRootNotEnumerated() {
        val root = Files.createTempDirectory("e-search").toFile()
        val outside = Files.createTempDirectory("e-outside").toFile()
        File(outside, "secret-match.txt").writeText("x")
        File(root, "match.txt").writeText("x")
        com.jobeen.hime.testsupport.createSymlinkOrAssumeOnWindows(File(root, "link").toPath(), outside.toPath())
        val names = collectSearchMatches(root, "match").map { it.name }
        assertEquals(listOf("match.txt"), names)
        assertFalse(isUnderRoot(root, File(root, "link/secret-match.txt")))
        assertTrue(isUnderRoot(root, File(root, "match.txt")))
    }

    @Test
    fun dictFileBase_andEffectivePort() {
        assertEquals("a_b_c", safeDictFileBase("a/b\\c"))
        assertEquals(443, effectivePort(URL("https://example.com/x")))
        assertEquals(8443, effectivePort(URL("https://example.com:8443/x")))
    }
}
