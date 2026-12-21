package com.jobeen.hime.skin.compat

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class SkinArchiveSnifferTest {
    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, body) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun externalPackByNamesOnly() {
        val bytes = zip(
            "pack/config.yaml" to "name: x",
            "pack/light/main.yaml" to "a: 1",
            "pack/dark/main.yaml" to "a: 1",
            "pack/light/big.png" to "x".repeat(100_000),
        )
        assertEquals(SkinArchiveSniffer.Kind.EXTERNAL_PACK, SkinArchiveSniffer.sniff(bytes))
    }

    @Test
    fun bundleAndThemeBundleByManifest() {
        assertEquals(
            SkinArchiveSniffer.Kind.BUNDLE,
            SkinArchiveSniffer.sniff(zip("manifest.json" to """{"format":"hime-skin-bundle"}""")),
        )
        assertEquals(
            SkinArchiveSniffer.Kind.THEME_BUNDLE,
            SkinArchiveSniffer.sniff(
                zip("manifest.json" to """{"type":"${"tig" + "citr_theme_bundle"}"}"""),
            ),
        )
    }

    @Test
    fun typedThemeByJsonType() {
        val bytes = zip("theme.json" to """{"type":"${"fo" + "xy.keyboard-theme"}","name":"x"}""")
        assertEquals(SkinArchiveSniffer.Kind.TYPED_THEME, SkinArchiveSniffer.sniff(bytes))
    }

    @Test
    fun unknownAndNonZipFallBack() {
        assertEquals(
            SkinArchiveSniffer.Kind.UNKNOWN,
            SkinArchiveSniffer.sniff(zip("a.txt" to "hello")),
        )
        assertEquals(SkinArchiveSniffer.Kind.UNKNOWN, SkinArchiveSniffer.sniff("not zip".toByteArray()))
        assertEquals(SkinArchiveSniffer.Kind.UNKNOWN, SkinArchiveSniffer.sniff(ByteArray(0)))
    }
}
