// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.pack.SkinBundleArchive
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalSkinSoundConverterTest {
    @Test fun actionSoundIsWrittenToConvertedThemeAndArchived() {
        val config = """{"name":"ActionSound","pinyin":{"phone":{"portrait":"main"}},"keySound":{"actions":[{"action":"space","url":"space.wav"}]}}"""
        val layout = """{"keyboardHeight":216,"keyboardLayout":[{"HStack":{"subviews":[{"Cell":"spaceButton"},{"Cell":"enterButton"}]}}],"spaceButton":{"action":"space"},"enterButton":{"action":"enter"}}"""
        val audio = byteArrayOf(1, 2, 3, 4)
        val entries = mapOf(
            "Demo/config.yaml" to config.toByteArray(),
            "Demo/light/main.yaml" to layout.toByteArray(),
            "Demo/dark/main.yaml" to layout.toByteArray(),
            "Demo/sound/space.wav" to audio,
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((path, bytes) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val converted = ExternalSkinPackConverter.convert(out.toByteArray())
        assertNotNull(converted)
        val json = Json.parseToJsonElement(converted!!.components.lightThemeJson!!.toString(Charsets.UTF_8)).jsonObject
        val reference = json.getValue("keySounds").jsonObject.getValue("actions")
            .jsonObject.getValue("space").jsonPrimitive.content
        assertEquals("sounds/action-0.wav", reference)
        assertArrayEquals(audio, converted.components.sounds[reference])
        val archive = SkinBundleArchive.export(converted.components)
        assertNotNull(archive)
        val imported = SkinBundleArchive.import(archive!!)
        assertNotNull(imported)
        assertEquals(reference, imported!!.lightTheme!!.keySounds.actions["space"])
        assertArrayEquals(audio, imported.sounds[reference])
    }

    @Test fun importsCskinTierAndDedicatedSpaceEnterActions() {
        val config = LayoutImport.parseTree(
            """
            keySound:
              input: GENERIC_KEY.wav
              delete: BACKSPACE.wav
              system: GENERIC_KEY.wav
              actions:
                - action: space
                  url: SPACE.wav
                - action: enter
                  url: ENTER.wav
            """.trimIndent(),
        ) as LayoutImport.MapNode
        val files = mapOf(
            "sound/GENERIC_KEY.wav" to byteArrayOf(1),
            "sound/BACKSPACE.wav" to byteArrayOf(2),
            "sound/SPACE.wav" to byteArrayOf(3),
            "sound/ENTER.wav" to byteArrayOf(4),
        )
        val issues = mutableListOf<String>()
        val soundConfig = config.entries.toMap()["keySound"]
        val result = ExternalSkinSoundConverter.convert(
            soundConfig, { files[it] }, issues::add,
        )
        assertEquals(
            mapOf("click" to "sounds/click.wav", "delete" to "sounds/delete.wav", "modifier" to "sounds/click.wav"),
            result.refs,
        )
        assertEquals(
            mapOf("space" to "sounds/action-0.wav", "enter" to "sounds/action-1.wav"),
            result.actions,
        )
        assertEquals(setOf("sounds/click.wav", "sounds/delete.wav", "sounds/action-0.wav", "sounds/action-1.wav"), result.files.keys)
        assertTrue(issues.isEmpty())
    }

    @Test fun importsCharacterAndShortcutSelectorsAndReportsUnsupportedDeclarations() {
        val config = LayoutImport.parseTree(
            """
            keySound:
              actions:
                - action:
                    character: "1"
                  url: one.wav
                - action:
                    shortcut: "#copy"
                  url: copy.wav
                - action:
                    shortcut: "#notSupported"
                  url: ignored.wav
            """.trimIndent(),
        ) as LayoutImport.MapNode
        val files = mapOf(
            "sound/one.wav" to byteArrayOf(1),
            "sound/copy.wav" to byteArrayOf(2),
        )
        val issues = mutableListOf<String>()
        val result = ExternalSkinSoundConverter.convert(
            config.entries.toMap()["keySound"], { files[it] }, issues::add,
        )
        assertEquals(
            mapOf("character:1" to "sounds/action-0.wav", "copy" to "sounds/action-1.wav"),
            result.actions,
        )
        assertTrue(issues.single().contains("不支持"))
        assertEquals(setOf("sounds/action-0.wav", "sounds/action-1.wav"), result.files.keys)
    }
}
