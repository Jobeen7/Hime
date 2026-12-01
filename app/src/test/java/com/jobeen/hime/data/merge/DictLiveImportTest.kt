// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F01 词库进 live：行格式解析、编码派生、live 文本组装（纯函数核）。 */
class DictLiveImportTest {

    @Test fun parsePlainRows() {
        val parsed = DictLiveImport.parseImportText("你好 100\n世界\n# 注释\n\n坏行 a b c\n")
        assertEquals(2, parsed.entries.size)
        assertEquals(DictLiveImport.ImportEntry("你好", 100, null), parsed.entries[0])
        assertEquals(DictLiveImport.ImportEntry("世界", 1, null), parsed.entries[1])
        assertEquals(1, parsed.skipped)
        assertEquals("你好 100\n世界 1", parsed.plainText)
    }

    @Test fun parseRimeTabRows() {
        val parsed = DictLiveImport.parseImportText("你好\tni hao\t5\n世界\tshi jie\n")
        assertEquals(2, parsed.entries.size)
        assertEquals(DictLiveImport.ImportEntry("你好", 5, "ni hao"), parsed.entries[0])
        assertEquals(DictLiveImport.ImportEntry("世界", 1, "shi jie"), parsed.entries[1])
        assertEquals(0, parsed.skipped)
        assertEquals("你好 5\n世界 1", parsed.plainText)
    }

    @Test fun parseSkipsBadRows() {
        val parsed = DictLiveImport.parseImportText(
            "你好\tn1 h@o\n" + // 编码含非法字符
                "超长词超长词超长词超长词超长词超长词超长词超长词超长词超长词超长词\tni hao\n" + // 词超 20 字
                "你好 -5\n" + // 负权重
                "你好\tx\n", // 单列码非法（x 是合法码……应通过）
        )
        // 最后一行「你好\tx」编码合法，应通过；前三行跳过。
        assertEquals(1, parsed.entries.size)
        assertEquals(DictLiveImport.ImportEntry("你好", 1, "x"), parsed.entries[0])
        assertEquals(3, parsed.skipped)
    }

    @Test fun stripToneMarks() {
        assertEquals("yi", DictLiveImport.stripToneMarks("yī"))
        assertEquals("lv", DictLiveImport.stripToneMarks("lǘ"))
        assertEquals("nv", DictLiveImport.stripToneMarks("nǚ"))
        assertEquals("shang", DictLiveImport.stripToneMarks("shǎng"))
        assertEquals("yu", DictLiveImport.stripToneMarks("yǔ"))
        assertEquals("er", DictLiveImport.stripToneMarks("èr"))
        assertEquals("dian", DictLiveImport.stripToneMarks("diǎn"))
    }

    @Test fun codeForWordPrefersPhraseReading() {
        val phraseOf: (String) -> String? = { if (it == "汉语") "hàn yǔ" else null }
        val charOf: (String) -> String? = { mapOf("汉" to "hàn", "语" to "yǔ / yù", "的" to "dì / de")[it] }
        assertEquals("han yu", DictLiveImport.codeForWord("汉语", phraseOf, charOf))
        assertEquals("di", DictLiveImport.codeForWord("的", phraseOf, charOf))
        assertNull(DictLiveImport.codeForWord("汉a", phraseOf, charOf))
        assertNull(DictLiveImport.codeForWord("未知字", phraseOf, charOf))
    }

    @Test fun buildLiveImportTextSkipsCodeless() {
        val entries = listOf(
            DictLiveImport.ImportEntry("你好", 100, "ni hao"),
            DictLiveImport.ImportEntry("世界", 1, null),
        )
        val (text, skipped) = DictLiveImport.buildLiveImportText(entries) { entry ->
            entry.code ?: DictLiveImport.codeForWord(
                entry.word,
                { null },
                { null },
            )
        }
        assertEquals("你好\tni hao\t100", text)
        assertEquals(1, skipped)
    }

    @Test fun safeDictNameMirrorsDiskWriter() {
        assertEquals("wanxiang", DictLiveImport.safeDictName("wanxiang"))
        assertEquals("my_dict-1", DictLiveImport.safeDictName("my_dict-1"))
        assertEquals("a_b", DictLiveImport.safeDictName("a/b"))
        // 与磁盘写盘同口径：非法字符逐个替换为 _，仅空串回落默认名。
        assertEquals("___", DictLiveImport.safeDictName("///"))
        assertEquals("wanxiang", DictLiveImport.safeDictName(""))
    }

    @Test fun liveImportEmptyWhenNoCode() {
        val (text, skipped) = DictLiveImport.buildLiveImportText(
            listOf(DictLiveImport.ImportEntry("世界", 1, null)),
        ) { null }
        assertEquals("", text)
        assertEquals(1, skipped)
        assertTrue(text.isBlank())
    }
}
