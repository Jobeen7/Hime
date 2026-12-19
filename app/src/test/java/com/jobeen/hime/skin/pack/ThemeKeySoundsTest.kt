// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.base.feedback.KeySoundKind
import com.jobeen.hime.base.feedback.ThemeSoundActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 每皮按键音字段单测（C 项）：主题包 `keySounds` 三档
 *（click / delete / modifier）解析 + 资产 id 推导 + 落盘文件映射
 * + 播放取用路径（[InputFeedbacks.resolveThemeKeySoundAssetId]）。
 * 全部纯函数/临时目录，不碰 Context、不碰真实皮肤库目录。
 */
class ThemeKeySoundsTest {

    private fun packJson(keySoundsFragment: String?): String = buildString {
        append("""{"name": "X", "isDark": false""")
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
        if (keySoundsFragment != null) append(""", "keySounds": $keySoundsFragment""")
        append("}")
    }

    private fun parseOk(keySoundsFragment: String?): ThemePack {
        val result = ThemePackParser.parse(
            packJson(keySoundsFragment).toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    private fun parseFailedReason(keySoundsFragment: String): String {
        val result = ThemePackParser.parse(
            packJson(keySoundsFragment).toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        return (result as ThemePackResult.Failed).reason
    }

    @Test fun keySoundsAbsentParsesEmpty() {
        val pack = parseOk(null)
        assertTrue(pack.keySounds.isEmpty)
        assertNull(pack.keySounds.click)
        assertNull(pack.keySounds.delete)
        assertNull(pack.keySounds.modifier)
        assertTrue(pack.keySounds.assetIds(pack.skinId).isEmpty())
        assertTrue(pack.keySounds.installFiles(pack.skinId, File("/nonexistent")).isEmpty())
    }

    @Test fun keySoundsAllThreeParse() {
        val pack = parseOk(
            """{"click": "sounds/click.wav", "delete": "sounds/delete.wav", "modifier": "sounds/modifier.wav"}""",
        )
        assertFalse(pack.keySounds.isEmpty)
        assertEquals("sounds/click.wav", pack.keySounds.click)
        assertEquals("sounds/delete.wav", pack.keySounds.delete)
        assertEquals("sounds/modifier.wav", pack.keySounds.modifier)
    }

    @Test fun perActionSoundsParsePersistAndResolveBeforeTierFallback() {
        val pack = parseOk(
            """{"click":"sounds/click.wav","actions":{"space":"sounds/space.wav","character:1":"sounds/one.wav"}}""",
        )
        assertEquals(
            mapOf("space" to "sounds/space.wav", "character:1" to "sounds/one.wav"),
            pack.keySounds.actions,
        )
        assertEquals(
            "pack:x/sounds/space.wav",
            InputFeedbacks.resolveThemeKeySoundAssetId(
                KeySoundKind.Click,
                com.jobeen.hime.input.keyboard.key.KeyboardAction.SpaceAction,
                pack.keySounds.actionAssetIds(pack.skinId),
                pack.keySounds.assetIds(pack.skinId),
            ),
        )
        assertEquals(
            "pack:x/sounds/click.wav",
            InputFeedbacks.resolveThemeKeySoundAssetId(
                KeySoundKind.Click,
                com.jobeen.hime.input.keyboard.key.KeyboardAction.KeySequenceAction("q"),
                pack.keySounds.actionAssetIds(pack.skinId),
                pack.keySounds.assetIds(pack.skinId),
            ),
        )
        val back = ThemePackParser.parse(
            UserThemePack.encode(pack), pack.skinId, pack.assetPath,
        ) as ThemePackResult.Ok
        assertEquals(pack.keySounds, back.pack.keySounds)
    }

    @Test fun perActionSelectorsAndSoundPathsAreValidated() {
        assertEquals("invalid_key_sounds", parseFailedReason("""{"actions":{"unsupported":"sounds/x.wav"}}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"actions":{"space":"../x.wav"}}"""))
        assertEquals("unsupported_sound_format", parseFailedReason("""{"actions":{"enter":"sounds/a.caf"}}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"actions":[]}"""))
        assertEquals("character:1", ThemeSoundActions.selectors(
            com.jobeen.hime.input.keyboard.key.KeyboardAction.KeySequenceAction("1"),
        ).first())
        assertEquals(listOf("enter", "character:\n"), ThemeSoundActions.selectors(
            com.jobeen.hime.input.keyboard.key.KeyboardAction.ReturnAction(),
        ))
    }

    @Test fun keySoundsPartialParseKeepsOnlyWrittenKinds() {
        val pack = parseOk("""{"click": "sounds/click.wav"}""")
        assertEquals("sounds/click.wav", pack.keySounds.click)
        assertNull(pack.keySounds.delete)
        assertNull(pack.keySounds.modifier)
        assertEquals("sounds/click.wav", pack.keySounds.refFor(KeySoundKind.Click))
        assertNull(pack.keySounds.refFor(KeySoundKind.Delete))
    }

    @Test fun keySoundsBlankValueMeansAbsent() {
        val pack = parseOk("""{"click": "  ", "delete": "sounds/delete.wav"}""")
        assertNull(pack.keySounds.click)
        assertEquals("sounds/delete.wav", pack.keySounds.delete)
    }

    @Test fun keySoundsUnknownKeyInsideObjectIsIgnored() {
        val pack = parseOk("""{"click": "sounds/click.wav", "unknownKind": "sounds/x.wav"}""")
        assertEquals("sounds/click.wav", pack.keySounds.click)
        assertTrue(pack.keySounds.assetIds(pack.skinId).keys == setOf(KeySoundKind.Click))
    }

    @Test fun keySoundsNotAnObjectFails() {
        assertEquals("invalid_key_sounds", parseFailedReason(""""sounds/click.wav""""))
        assertEquals("invalid_key_sounds", parseFailedReason("""["sounds/click.wav"]"""))
    }

    @Test fun keySoundsNonStringValueFails() {
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": 123}"""))
    }

    @Test fun keySoundsTraversalOrAbsoluteRefFails() {
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": "../evil.wav"}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": "sounds/../../evil.wav"}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": "/etc/evil.wav"}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": "sounds\\evil.wav"}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": "C:/sounds/evil.wav"}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": "sounds//evil.wav"}"""))
        assertEquals("invalid_key_sounds", parseFailedReason("""{"click": "sounds/./evil.wav"}"""))
    }

    @Test fun assetIdsArePackScopedAndStable() {
        val sounds = ThemeKeySounds(
            click = "sounds/click.wav",
            delete = "sounds/delete.wav",
            modifier = "sounds/click.wav",
        )
        val ids = sounds.assetIds("pack:x")
        assertEquals("pack:x/sounds/click.wav", ids[KeySoundKind.Click])
        assertEquals("pack:x/sounds/delete.wav", ids[KeySoundKind.Delete])
        // 两档引用同一文件时资产 id 相同：注册表只装一份样本，两档共用。
        assertEquals(ids[KeySoundKind.Click], ids[KeySoundKind.Modifier])
        assertEquals(3, ids.size)
        assertTrue(ThemeKeySounds().assetIds("pack:x").isEmpty())
    }

    @Test fun installFilesMapsOnlyFilesActuallyOnDisk() {
        val dir = Files.createTempDirectory("theme-key-sounds-test").toFile()
        try {
            File(dir, "sounds").mkdirs()
            File(dir, "sounds/click.wav").writeBytes(byteArrayOf(1, 2, 3))
            File(dir, "sounds/modifier.wav").writeBytes(byteArrayOf(4, 5))
            File(dir, "sounds/space.wav").writeBytes(byteArrayOf(6, 7))
            // delete.wav 故意不建：缺失文件不进安装表，播放时回退出厂音。
            val sounds = ThemeKeySounds(
                click = "sounds/click.wav",
                delete = "sounds/delete.wav",
                modifier = "sounds/modifier.wav",
                actions = mapOf("space" to "sounds/space.wav", "enter" to "sounds/enter.wav"),
            )
            val files = sounds.installFiles("pack:x", dir)
            assertEquals(
                setOf(
                    "pack:x/sounds/click.wav", "pack:x/sounds/modifier.wav",
                    "pack:x/sounds/space.wav",
                ),
                files.keys,
            )
            assertEquals(File(dir, "sounds/click.wav"), files["pack:x/sounds/click.wav"])
            assertEquals(File(dir, "sounds/modifier.wav"), files["pack:x/sounds/modifier.wav"])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun resolveThemeKeySoundAssetIdPicksKindOrNull() {
        val ids = mapOf(
            KeySoundKind.Click to "pack:x/sounds/click.wav",
            KeySoundKind.Delete to "pack:x/sounds/delete.wav",
        )
        assertEquals(
            "pack:x/sounds/click.wav",
            InputFeedbacks.resolveThemeKeySoundAssetId(KeySoundKind.Click, ids),
        )
        assertEquals(
            "pack:x/sounds/delete.wav",
            InputFeedbacks.resolveThemeKeySoundAssetId(KeySoundKind.Delete, ids),
        )
        // 未定义该档（modifier）返回 null：调用方回退标准音，不静默播错音。
        assertNull(InputFeedbacks.resolveThemeKeySoundAssetId(KeySoundKind.Modifier, ids))
        assertNull(InputFeedbacks.resolveThemeKeySoundAssetId(KeySoundKind.Click, emptyMap()))
    }
}
