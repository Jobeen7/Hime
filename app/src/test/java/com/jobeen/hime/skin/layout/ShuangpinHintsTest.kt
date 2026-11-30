// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 双拼提示（C19）单测：模型部分移植自上游 `ShuangpinHintsTest`
 * （同一断言口径）；解析（[ShuangpinHints.resolveHints]）与
 * 覆盖层（[ShuangpinHintOverlay.hintForKey]）为 Hime 接线用例。
 * 键盘视图刷新（BaseKeyboard.updateShuangpinHints）需 Android
 * 视图，不在 JVM 单测覆盖——其逐键决策即本文件的 hintForKey。
 */
class ShuangpinHintsTest {
    private val diy =
        ShuangpinHintPreset(
            id = "my-diy",
            name = "我的提示",
            hints =
                mapOf(
                    'q' to "iq",
                    'w' to "ua",
                    'e' to "e",
                    'z' to "ei",
                ),
        )

    private fun problem(block: () -> Unit): ShuangpinHintException =
        try {
            block()
            throw AssertionError("expected a refusal")
        } catch (e: ShuangpinHintException) {
            e
        }

    @Test
    fun theBuiltinPresetCarriesTheXiaoheTable() {
        val builtin = ShuangpinHintPresets.builtinXiaohe
        assertEquals("xiaohe-26", builtin.id)
        assertEquals(24, builtin.hints.size)
        assertEquals("iang/uang", builtin.hints['l'])
        assertEquals(ShuangpinAlphabet - setOf('a', 'e'), builtin.hints.keys)
        builtin.validate()
    }

    @Test
    fun theDefaultIsOffAndPointsAtTheBuiltinPreset() {
        val snapshot = ShuangpinHintSnapshot()
        assertFalse(snapshot.enabled)
        assertNull(snapshot.activePreset)
        assertEquals(listOf("xiaohe-26"), snapshot.presets.map { it.id })
        assertTrue(snapshot.userPresets.isEmpty())
    }

    @Test
    fun aSnapshotRoundTripsThroughTheStrictDecoder() {
        val snapshot =
            ShuangpinHintSnapshot(
                enabled = true,
                selectedPresetId = diy.id,
                presets = listOf(ShuangpinHintPresets.builtinXiaohe, diy),
            )
        val decoded = ShuangpinHintSnapshot.decode(snapshot.encoded())
        assertEquals(snapshot, decoded)
        assertEquals(diy.hints, decoded.activePreset?.hints)
        assertEquals(diy, ShuangpinHintPreset.decode(diy.encoded()))
    }

    /** The document an iOS export writes, field names and all. */
    @Test
    fun anIosSettingsFileImportsThePresetInUse() {
        val text =
            """
            {"enabled": true, "presets": [
              {"hints": {"q": "iu"}, "id": "xiaohe-26", "name": "小鹤双拼提示", "version": 1},
              {"hints": {"Q": "iq"}, "id": "my-diy", "name": "我的提示", "version": 1}
            ], "selectedPresetID": "my-diy", "version": 1}
            """.trimIndent()
        assertEquals(mapOf('q' to "iq"), ShuangpinHintSnapshot.decodePresetFile(text).hints)
        val off =
            text
                .replace(
                    "\"enabled\": true",
                    "\"enabled\": false",
                ).replace("\"selectedPresetID\": \"my-diy\"", "\"selectedPresetID\": \"xiaohe-26\"")
        assertEquals("my-diy", ShuangpinHintSnapshot.decodePresetFile(off).id)
    }

    @Test
    fun anInconsistentSnapshotIsRefusedNotRepaired() {
        val unknown = ShuangpinHintSnapshot(selectedPresetId = "gone")
        assertEquals(ShuangpinHintProblem.MISSING_SELECTION, problem { unknown.validate() }.problem)
        val twice =
            ShuangpinHintSnapshot(
                presets = listOf(ShuangpinHintPresets.builtinXiaohe, ShuangpinHintPresets.builtinXiaohe),
            )
        assertEquals(ShuangpinHintProblem.DUPLICATE_PRESET, problem { twice.validate() }.problem)
    }

    @Test
    fun badFieldsAreRefusedWithTheFieldNamed() {
        fun doc(body: String) = "{\"id\": \"x\", \"name\": \"n\", $body}"
        assertEquals("extra", problem { ShuangpinHintPreset.decode(doc("\"extra\": 1")) }.field)
        assertEquals(
            ShuangpinHintProblem.UNSUPPORTED_VERSION,
            problem {
                ShuangpinHintPreset.decode(doc("\"version\": 2"))
            }.problem,
        )
        assertEquals(
            ShuangpinHintProblem.WRONG_TYPE,
            problem { ShuangpinHintPreset.decode(doc("\"version\": true")) }.problem,
        )
        assertEquals(
            ShuangpinHintProblem.WRONG_TYPE,
            problem { ShuangpinHintPreset.decode(doc("\"version\": 1.5")) }.problem,
        )
        assertEquals(
            ShuangpinHintProblem.INVALID_LETTER,
            problem {
                ShuangpinHintPreset.decode(doc("\"hints\": {\"ab\": \"x\"}"))
            }.problem,
        )
        assertEquals(
            ShuangpinHintProblem.DUPLICATE_LETTER,
            problem {
                ShuangpinHintPreset.decode(doc("\"hints\": {\"a\": \"x\", \"A\": \"y\"}"))
            }.problem,
        )
        assertEquals(
            ShuangpinHintProblem.HINT_TOO_LONG,
            problem {
                ShuangpinHintPreset.decode(doc("\"hints\": {\"a\": \"${"x".repeat(17)}\"}"))
            }.problem,
        )
        assertEquals(
            ShuangpinHintProblem.INVALID_ID,
            problem {
                ShuangpinHintPreset.decode("{\"id\": \"a b\", \"name\": \"n\"}")
            }.problem,
        )
        assertEquals(
            ShuangpinHintProblem.MISSING_FIELD,
            problem { ShuangpinHintPreset.decode("{\"id\": \"a\"}") }.problem,
        )
        assertEquals(ShuangpinHintProblem.MALFORMED, problem { ShuangpinHintPreset.decode("[1]") }.problem)
        assertEquals(
            ShuangpinHintProblem.WRONG_TYPE,
            problem {
                ShuangpinHintSnapshot.decode("{\"enabled\": 1, \"selectedPresetID\": \"x\"}")
            }.problem,
        )
    }

    @Test
    fun blankHintsAreDroppedAndSixteenBytesAreAccepted() {
        val preset =
            ShuangpinHintPreset(
                id = "a",
                name = "n",
                hints = mapOf('a' to "  ", 'b' to "x".repeat(16)),
            ).normalized()
        assertEquals(setOf('b'), preset.hints.keys)
        preset.validate()
    }

    @Test
    fun aDuplicateGetsANewIdentityAndKeepsTheHints() {
        val copy = diy.duplicate("我的提示 副本")
        assertNotEquals(diy.id, copy.id)
        assertEquals(diy.hints, copy.hints)
        copy.validate()
    }

    @Test
    fun aMergedKeyGetsOneHintPerLetterAndAnAuthoredCornerLabelWins() {
        val labels = ShuangpinHintPresets.builtinXiaohe.hints
        assertEquals(
            listOf("iu", "ei"),
            ShuangpinHintOverlay.hintsForLetters(
                listOf('q', 'w'), labels,
                preservingSecondaryLabel = false, hasSecondaryLabel = true,
            ),
        )
        assertEquals(
            listOf(null, null),
            ShuangpinHintOverlay.hintsForLetters(
                listOf('q', 'w'), labels,
                preservingSecondaryLabel = true, hasSecondaryLabel = true,
            ),
        )
        assertEquals(
            listOf<String?>(null),
            ShuangpinHintOverlay.hintsForLetters(
                listOf('a'), labels,
                preservingSecondaryLabel = false, hasSecondaryLabel = false,
            ),
        )
        assertTrue(
            ShuangpinHintOverlay.hintsForLetters(
                null, labels,
                preservingSecondaryLabel = false, hasSecondaryLabel = false,
            ).isEmpty(),
        )
    }

    // ---- Hime 接线：kind 判定与解析 ----

    @Test
    fun shuangpinKindMatchesTheEngineSplitterPredicate() {
        assertTrue(ShuangpinHints.isShuangpinKind("DoublePinyin"))
        assertTrue(ShuangpinHints.isShuangpinKind("wanxiang_doublepinyin"))
        assertFalse(ShuangpinHints.isShuangpinKind("PinYin"))
        assertFalse(ShuangpinHints.isShuangpinKind(""))
        assertFalse(ShuangpinHints.isShuangpinKind(null))
    }

    @Test
    fun resolveHintsIsDrivenBySchemaKind() {
        // 未存文档：双拼 kind → 内置表；全拼 kind → 空。
        val builtin = ShuangpinHints.resolveHints(null, "DoublePinyin")
        assertEquals("iu", builtin['q'])
        assertEquals("ong/iong", builtin['s'])
        assertEquals(24, builtin.size)
        assertTrue(ShuangpinHints.resolveHints(null, "PinYin").isEmpty())
        assertTrue(ShuangpinHints.resolveHints(null, null).isEmpty())
    }

    @Test
    fun resolveHintsHonoursTheStoredSwitchAndRefusesDamagedDocuments() {
        val offDoc = ShuangpinHintSnapshot(enabled = false).encoded()
        assertTrue(ShuangpinHints.resolveHints(offDoc, "DoublePinyin").isEmpty())
        val onDoc = ShuangpinHintSnapshot(
            enabled = true,
            selectedPresetId = diy.id,
            presets = listOf(ShuangpinHintPresets.builtinXiaohe, diy),
        ).encoded()
        assertEquals(mapOf('q' to "iq", 'w' to "ua", 'e' to "e", 'z' to "ei"), ShuangpinHints.resolveHints(onDoc, "DoublePinyin"))
        // 损坏文档画不出提示（不回落默认表、不崩）。
        assertTrue(ShuangpinHints.resolveHints("{not json", "DoublePinyin").isEmpty())
        assertTrue(ShuangpinHints.resolveHints("{\"enabled\": true}", "DoublePinyin").isEmpty())
    }

    // ---- Hime 接线：覆盖层逐键决策 ----

    @Test
    fun hintForKeyCoversSingleAndMergedLetters() {
        val labels = ShuangpinHintPresets.builtinXiaohe.hints
        // 出厂板：副标是长按标点数字，提示顶替显示。
        assertEquals("iu", ShuangpinHintOverlay.hintForKey("q", "1", labels, preservingSecondaryLabel = false))
        // 合并键：每字母一位，空格分隔。
        assertEquals("iu ei", ShuangpinHintOverlay.hintForKey("qw", "", labels, preservingSecondaryLabel = false))
        // 无提示的字母（a/e 不在内置表）不画。
        assertNull(ShuangpinHintOverlay.hintForKey("a", "1", labels, preservingSecondaryLabel = false))
        // 作者自带副标的布局：保留作者副标，不画提示。
        assertNull(ShuangpinHintOverlay.hintForKey("q", "1", labels, preservingSecondaryLabel = true))
        // 九宫格键（3 字母）与非字母键不参与。
        assertNull(ShuangpinHintOverlay.hintForKey("abc", "", labels, preservingSecondaryLabel = false))
        assertNull(ShuangpinHintOverlay.hintForKey(" ", "", labels, preservingSecondaryLabel = false))
        assertNull(ShuangpinHintOverlay.hintForKey("q", "1", emptyMap(), preservingSecondaryLabel = false))
    }
}
