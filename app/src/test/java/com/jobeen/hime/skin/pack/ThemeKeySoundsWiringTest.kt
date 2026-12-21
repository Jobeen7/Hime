// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.base.feedback.KeySoundKind
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.keySoundKindForPressAction
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-Y1 守门（Y 组 M1，决定书 SK-N3）：主题级按键音接线。
 * 切主题时安装包音、切走时卸载；按键 DOWN 按档位播放；
 * `.caf` 等 SoundPool 不支持的扩展名在解析期即报原因，不静默回退。
 */
class ThemeKeySoundsWiringTest {

    @Test fun themeKeySoundRegistry_installAndClear() {
        val dir = Files.createTempDirectory("theme-key-sounds-wiring").toFile()
        try {
            File(dir, "sounds").mkdirs()
            File(dir, "sounds/click.wav").writeBytes(byteArrayOf(1, 2, 3))
            File(dir, "sounds/delete.wav").writeBytes(byteArrayOf(4, 5))
            val sounds = ThemeKeySounds(
                click = "sounds/click.wav",
                delete = "sounds/delete.wav",
                actions = mapOf("enter" to "sounds/delete.wav", "space" to "sounds/missing.wav"),
            )
            val files = sounds.installFiles("pack:x", dir)
            InputFeedbacks.installThemeKeySoundRegistry(
                sounds.assetIds("pack:x"), files, sounds.actionAssetIds("pack:x"),
            )
            val installed = InputFeedbacks.themeKeySoundAssetIdsForTest()
            assertEquals("pack:x/sounds/click.wav", installed[KeySoundKind.Click])
            assertEquals("pack:x/sounds/delete.wav", installed[KeySoundKind.Delete])
            assertNull(installed[KeySoundKind.Modifier])
            assertEquals(
                mapOf("enter" to "pack:x/sounds/delete.wav"),
                InputFeedbacks.themeActionSoundAssetIdsForTest(),
            )
            InputFeedbacks.clearSkinSounds()
            assertTrue(InputFeedbacks.themeKeySoundAssetIdsForTest().isEmpty())
            assertTrue(InputFeedbacks.themeActionSoundAssetIdsForTest().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun keySoundKindForPressAction_mapping() {
        assertEquals(
            KeySoundKind.Delete,
            keySoundKindForPressAction(KeyboardAction.BackspaceAction),
        )
        assertEquals(
            KeySoundKind.Delete,
            keySoundKindForPressAction(KeyboardAction.DeleteForwardAction),
        )
        assertEquals(
            KeySoundKind.Modifier,
            keySoundKindForPressAction(KeyboardAction.CapsAction),
        )
        assertEquals(
            KeySoundKind.Click,
            keySoundKindForPressAction(KeyboardAction.KeySequenceAction("q")),
        )
        assertEquals(
            KeySoundKind.Click,
            keySoundKindForPressAction(KeyboardAction.SpaceAction),
        )
        assertEquals(
            KeySoundKind.Click,
            keySoundKindForPressAction(KeyboardAction.ReturnAction()),
        )
    }

    @Test fun cafSoundRef_failsParseWithReason() {
        val result = ThemePackParser.parse(
            packJson("""{"click": "sounds/click.caf"}""").toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        assertEquals("unsupported_sound_format", (result as ThemePackResult.Failed).reason)
    }

    @Test fun wavMp3OggSoundRefs_parseOk() {
        for (ref in listOf("sounds/click.wav", "sounds/click.mp3", "sounds/click.ogg")) {
            val result = ThemePackParser.parse(
                packJson("""{"click": "$ref"}""").toByteArray(),
                "pack:x", "skin/bundled/themes/x.json",
            )
            assertTrue("expected Ok for $ref, got $result", result is ThemePackResult.Ok)
        }
    }

    @Test fun activationWiring_callsInstallAndClear() {
        val applier = mainSource("skin/pack/ThemeBindingApplier.kt")
        assertTrue(applier.contains("installSkinSounds"))
        assertTrue(applier.contains("clearSkinSounds"))
        val prefs = mainSource("skin/library/SkinLibraryPrefs.kt")
        assertTrue(prefs.contains("installThemeKeySounds"))
        val startup = mainSource("engine/AppStartup.kt")
        assertTrue(startup.contains("installThemeKeySounds"))
        val view = mainSource("input/keyboard/key/CustomGestureView.kt")
        assertTrue(view.contains("themeKeySoundEffect"))
        assertTrue(view.contains("themeKeySoundKind"))
        val base = mainSource("input/keyboard/impl/BaseKeyboard.kt")
        assertTrue(base.contains("themeKeySoundKind"))
    }

    private fun packJson(keySoundsFragment: String): String = buildString {
        append("""{"name": "X", "isDark": false""")
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
        append(""", "keySounds": $keySoundsFragment""")
        append("}")
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }
}
