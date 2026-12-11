// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.manager.SchemeEnabled
import com.jobeen.hime.data.manager.bindImportedLayouts
import com.jobeen.hime.data.manager.determineDirName
import com.jobeen.hime.data.manager.injectOptionsSegments
import com.jobeen.hime.data.manager.injectT9Fields
import com.jobeen.hime.data.manager.isProtectedEntry
import com.jobeen.hime.data.manager.stripTopDir
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 新目录导入：解压、目录名、T9 注入、编排的纯逻辑与假依赖测试；不碰引擎与偏好。 */
class SchemeImportTest {

    private fun liteSchema(): String =
        "schema:\n" +
            "  schema_id: wanxiang_lite\n" +
            "  name: lite\n" +
            "  layout: Qwerty\n"

    @Test
    fun stripTopDir_sharedPrefix_mixed_empty() {
        assertEquals("pkg", stripTopDir(listOf("pkg/a.txt", "pkg/sub/b.txt")))
        assertEquals(null, stripTopDir(listOf("pkg/a.txt", "other/b.txt")))
        assertEquals(null, stripTopDir(emptyList()))
        assertEquals(null, stripTopDir(listOf("a.txt", "b.txt")))
        assertEquals(null, stripTopDir(listOf("/a.txt", "/b.txt")))
    }

    @Test
    fun bindImportedLayouts_noLayoutFile_writesNothing() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: Qwerty\n",
            )
            val saved = mutableListOf<String>()
            val result = bindImportedLayouts(root, listOf("plain")) { layout ->
                saved.add(layout.layoutId)
                true
            }
            assertTrue(result.bound.isEmpty())
            assertTrue(result.skipped.isEmpty())
            assertTrue(saved.isEmpty())
        }
    }

    @Test
    fun bindImportedLayouts_stemLayoutFile_savedUnderStem() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: Qwerty\n",
            )
            File(root, "plain.layout.json").writeText(
                "{\"name\":\"My Layout\",\"rows\":[" +
                    "{\"keys\":[{\"label\":\"q\",\"text\":\"q\",\"width\":1}," +
                    "{\"label\":\"w\",\"text\":\"w\",\"width\":1}]}]}",
            )
            val saved = mutableListOf<com.jobeen.hime.skin.compat.CompatLayout>()
            val result = bindImportedLayouts(root, listOf("plain")) { layout ->
                saved.add(layout)
                true
            }
            assertEquals(listOf("plain"), result.bound)
            assertTrue(result.skipped.isEmpty())
            assertEquals(1, saved.size)
            assertEquals("plain", saved[0].layoutId)
            assertEquals("My Layout", saved[0].name)
            assertEquals(1, saved[0].rows.size)
            assertEquals("q", saved[0].rows[0][0].label)
            assertEquals("w", saved[0].rows[0][1].text)
        }
    }

    @Test
    fun bindImportedLayouts_customRef_bindsUnderReferencedId() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: custom:foo\n",
            )
            File(root, "foo.layout.json").writeText(
                "{\"name\":\"Foo\",\"rows\":[{\"keys\":[{\"label\":\"a\",\"text\":\"a\"}]}]}",
            )
            val saved = mutableListOf<String>()
            val result = bindImportedLayouts(root, listOf("plain")) { layout ->
                saved.add(layout.layoutId)
                true
            }
            assertEquals(listOf("foo"), result.bound)
            assertTrue(result.skipped.isEmpty())
            assertEquals(listOf("foo"), saved)
        }
    }

    @Test
    fun bindImportedLayouts_customRef_fallsBackToStemFile() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: custom:foo\n",
            )
            File(root, "plain.layout.json").writeText(
                "{\"name\":\"Plain\",\"rows\":[{\"keys\":[{\"label\":\"a\",\"text\":\"a\"}]}]}",
            )
            val saved = mutableListOf<String>()
            val result = bindImportedLayouts(root, listOf("plain")) { layout ->
                saved.add(layout.layoutId)
                true
            }
            assertEquals(listOf("foo"), result.bound)
            assertTrue(result.skipped.isEmpty())
            assertEquals(listOf("foo"), saved)
        }
    }

    @Test
    fun bindImportedLayouts_invalidJson_skippedNoWrite() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: Qwerty\n",
            )
            File(root, "plain.layout.json").writeText("{not json")
            val saved = mutableListOf<String>()
            val result = bindImportedLayouts(root, listOf("plain")) { layout ->
                saved.add(layout.layoutId)
                true
            }
            assertTrue(result.bound.isEmpty())
            assertEquals(listOf("plain"), result.skipped)
            assertTrue(saved.isEmpty())
        }
    }

    @Test
    fun bindImportedLayouts_saveReturnsFalse_skipped() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: Qwerty\n",
            )
            File(root, "plain.layout.json").writeText(
                "{\"name\":\"Plain\",\"rows\":[{\"keys\":[{\"label\":\"a\",\"text\":\"a\"}]}]}",
            )
            val result = bindImportedLayouts(root, listOf("plain")) { false }
            assertTrue(result.bound.isEmpty())
            assertEquals(listOf("plain"), result.skipped)
        }
    }

    @Test
    fun bindImportedLayouts_invalidTargetId_skippedNoWrite() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: custom:bad id!\n",
            )
            File(root, "plain.layout.json").writeText(
                "{\"name\":\"Plain\",\"rows\":[{\"keys\":[{\"label\":\"a\",\"text\":\"a\"}]}]}",
            )
            val saved = mutableListOf<String>()
            val result = bindImportedLayouts(root, listOf("plain")) { layout ->
                saved.add(layout.layoutId)
                true
            }
            assertTrue(result.bound.isEmpty())
            assertEquals(listOf("plain"), result.skipped)
            assertTrue(saved.isEmpty())
        }
    }

    @Test
    fun bindImportedLayouts_oversizeLayoutFile_skippedNoWrite() {
        runWithTempDir { root ->
            File(root, "plain.schema.yaml").writeText(
                "schema:\n  schema_id: plain\n  layout: Qwerty\n",
            )
            val layoutFile = File(root, "plain.layout.json")
            RandomAccessFile(layoutFile, "rw").use { it.setLength(1024L * 1024L + 1) }
            val saved = mutableListOf<String>()
            val result = bindImportedLayouts(root, listOf("plain")) { layout ->
                saved.add(layout.layoutId)
                true
            }
            assertTrue(result.bound.isEmpty())
            assertEquals(listOf("plain"), result.skipped)
            assertTrue(saved.isEmpty())
        }
    }

    @Test
    fun bindImportedLayouts_invalidStem_skippedNoRead() {
        // F7：stem 含 `../` 时不得读包目录外的 schema 文件。逃逸文件
        // 放在包目录之外（outside/x.*）：旧实现先读 `../x.schema.yaml`
        // 再判 id，逃逸布局会被读到（虽因 stem 非法最终不落存储，
        // 但读动作本身已越界）；修后非法 stem 直接记 skipped。
        runWithTempDir { tmp ->
            val outside = File(tmp, "outside").apply { mkdirs() }
            val root = File(outside, "pkg").apply { mkdirs() }
            File(outside, "x.schema.yaml").writeText(
                "schema:\n  schema_id: x\n  layout: custom:evil\n",
            )
            File(outside, "x.layout.json").writeText(
                "{\"name\":\"Evil\",\"rows\":[{\"keys\":[{\"label\":\"a\",\"text\":\"a\"}]}]}",
            )
            val saved = mutableListOf<String>()
            val result = bindImportedLayouts(root, listOf("../x")) { layout ->
                saved.add(layout.layoutId)
                true
            }
            assertTrue(result.bound.isEmpty())
            assertEquals(listOf("../x"), result.skipped)
            assertTrue(saved.isEmpty())
        }
    }

    @Test
    fun isProtectedEntry_rules() {
        assertTrue(isProtectedEntry("user.userdb"))
        assertTrue(isProtectedEntry("sub/dir/user.userdb"))
        assertTrue(isProtectedEntry("default.yaml"))
        assertFalse(isProtectedEntry("sub/default.yaml"))
        assertTrue(isProtectedEntry("x.custom.yaml"))
        assertTrue(isProtectedEntry("custom_phrase.txt"))
        assertTrue(isProtectedEntry("x.userdict.txt"))
        assertFalse(isProtectedEntry("wanxiang_lite.schema.yaml"))
        assertFalse(isProtectedEntry(""))
    }

    @Test
    fun injectT9Fields_t9_replacesAndInserts_othersUntouched() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_t9.schema.yaml")
            file.writeText(
                "# wanxiang_t9.schema.yaml\n" +
                    "schema:\n" +
                    "  schema_id: wanxiang_t9\n" +
                    "  name: \"t9\"\n" +
                    "  version: \"1.0\"\n" +
                    "  layout: Qwerty\n" +
                    "  punctuation: HalfWidth\n" +
                    "options:\n" +
                    "  ascii_mode: false\n" +
                    "speller:\n" +
                    "  alphabet: abc\n"
            )
            val result = injectT9Fields(root, listOf("wanxiang_t9"))
            assertEquals(1, result.injected)
            assertTrue(result.skipped.isEmpty())
            assertEquals(
                "# wanxiang_t9.schema.yaml\n" +
                    "schema:\n" +
                    "  schema_id: wanxiang_t9\n" +
                    "  name: \"t9\"\n" +
                    "  version: \"1.0\"\n" +
                    "  layout: \"T9\"\n" +
                    "  punctuation: \"FullWidth\"\n" +
                    "  kind: \"PinYin\"\n" +
                    "  candidateKind: \"T9PinYin\"\n" +
                    "options:\n" +
                    "  ascii_mode: false\n" +
                    "speller:\n" +
                    "  alphabet: abc\n",
                file.readText(),
            )
        }
    }

    @Test
    fun injectT9Fields_lite_replacesWrongCandidateKind() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_lite.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_lite\n" +
                    "  layout: Qwerty\n" +
                    "  punctuation: FullWidth\n" +
                    "  kind: PinYin\n" +
                    "  candidateKind: Wrong\n"
            )
            val result = injectT9Fields(root, listOf("wanxiang_lite"))
            assertEquals(1, result.injected)
            assertTrue(file.readText().contains("  candidateKind: \"PinYin\"\n"))
            assertFalse(file.readText().contains("Wrong"))
        }
    }

    @Test
    fun injectT9Fields_english_deletesCandidateKind() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_english.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_english\n" +
                    "  layout: Qwerty\n" +
                    "  punctuation: FullWidth\n" +
                    "  kind: Other\n" +
                    "  candidateKind: Something\n"
            )
            val result = injectT9Fields(root, listOf("wanxiang_english"))
            assertEquals(1, result.injected)
            val text = file.readText()
            assertFalse(text.contains("candidateKind"))
            assertTrue(text.contains("  punctuation: \"HalfWidth\"\n"))
            assertTrue(text.contains("  kind: \"English\"\n"))
        }
    }

    @Test
    fun injectT9Fields_mixedcode_insertsQwertyHalfWidthPinYin() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_mixedcode.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_mixedcode\n" +
                    "  name: \"mixed\"\n" +
                    "  version: \"LTS\"\n"
            )
            val result = injectT9Fields(root, listOf("wanxiang_mixedcode"))
            assertEquals(1, result.injected)
            assertTrue(result.skipped.isEmpty())
            val text = file.readText()
            assertTrue(text.contains("  layout: \"Qwerty\"\n"))
            assertTrue(text.contains("  punctuation: \"HalfWidth\"\n"))
            assertTrue(text.contains("  kind: \"PinYin\"\n"))
            // candidateKind 落在文件末行、joinToString 不补尾换行，故不断言尾 \n。
            assertTrue(text.contains("  candidateKind: \"PinYin\""))
            assertTrue(text.trimEnd().endsWith("  candidateKind: \"PinYin\""))
        }
    }

    @Test
    fun injectT9Fields_14key_insertsT14FullWidthPinYin() {
        // 14/17 键登记：companion schema 按 schema_id 命中注入，
        // 布局指到对应紧凑键盘（T14 与万象 14 键分组逐项一致）。
        runWithTempDir { root ->
            val file = File(root, "wanxiang_14key.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_14key\n" +
                    "  name: \"14key\"\n" +
                    "  version: \"LTS\"\n"
            )
            val result = injectT9Fields(root, listOf("wanxiang_14key"))
            assertEquals(1, result.injected)
            assertTrue(result.skipped.isEmpty())
            val text = file.readText()
            assertTrue(text.contains("  layout: \"T14\"\n"))
            assertTrue(text.contains("  punctuation: \"FullWidth\"\n"))
            assertTrue(text.contains("  kind: \"PinYin\"\n"))
            assertTrue(text.contains("  candidateKind: \"T9PinYin\""))
        }
    }

    @Test
    fun injectT9Fields_17key_insertsT17FullWidthPinYin() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_17key.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_17key\n" +
                    "  name: \"17key\"\n" +
                    "  version: \"LTS\"\n"
            )
            val result = injectT9Fields(root, listOf("wanxiang_17key"))
            assertEquals(1, result.injected)
            assertTrue(result.skipped.isEmpty())
            val text = file.readText()
            assertTrue(text.contains("  layout: \"T17\"\n"))
            assertTrue(text.contains("  punctuation: \"FullWidth\"\n"))
            assertTrue(text.contains("  kind: \"PinYin\"\n"))
            assertTrue(text.contains("  candidateKind: \"T9PinYin\""))
        }
    }

    @Test
    fun injectT9Fields_jyutping_insertsQwertyFullWidthPinYin() {
        runWithTempDir { root ->
            val file = File(root, "jyutping.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: jyutping\n" +
                    "  name: \"粵語拼音\"\n" +
                    "  version: \"0.15\"\n"
            )
            val result = injectT9Fields(root, listOf("jyutping"))
            assertEquals(1, result.injected)
            assertTrue(result.skipped.isEmpty())
            val text = file.readText()
            assertTrue(text.contains("  layout: \"Qwerty\"\n"))
            assertTrue(text.contains("  punctuation: \"FullWidth\"\n"))
            assertTrue(text.contains("  kind: \"PinYin\"\n"))
            assertTrue(text.contains("  candidateKind: \"PinYin\""))
        }
    }

    @Test
    fun injectT9Fields_nonTarget_untouched_noSchemaSkipped() {
        runWithTempDir { root ->
            val other = File(root, "other.schema.yaml")
            val otherText = "schema:\n  schema_id: other_foo\n  layout: Qwerty\n"
            other.writeText(otherText)
            val noschema = File(root, "plain.schema.yaml")
            noschema.writeText("name: x\n")
            val result = injectT9Fields(root, listOf("other", "plain"))
            assertEquals(0, result.injected)
            assertEquals(listOf("plain"), result.skipped)
            assertEquals(otherText, other.readText())
        }
    }

    @Test
    fun determineDirName_rules() {
        assertEquals("mypkg", determineDirName("mypkg", "fallback.zip"))
        assertEquals("mypkg", determineDirName(null, "mypkg.zip"))
        assertEquals("build-pkg", determineDirName("build", "fallback.zip"))
        assertEquals("imported", determineDirName(null, ".zip"))
        assertEquals("imported", determineDirName("", ""))
    }


    @Test
    fun injectT9Fields_t9i_addsCandidateKind() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_t9i.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_t9i\n" +
                    "  name: \"t9i\"\n"
            )
            val result = injectT9Fields(root, listOf("wanxiang_t9i"))
            assertEquals(1, result.injected)
            assertTrue(result.skipped.isEmpty())
            val text = file.readText()
            assertTrue(text.contains("  layout: \"T9\"\n"))
            // candidateKind 为段尾追加的最后一行（输入尾空行被段内
            // 空行消耗），文件末尾无换行，故不断言尾换行。
            assertTrue(text.contains("  candidateKind: \"T9PinYin\""))
        }
    }

    @Test
    fun injectOptionsSegments_14_15_17_missingSegment_appendedWithT9Locks() {
        // 14/15/17 companion schema 的 options 段三者相同，与 t9 同口径：
        // s2t lock:false、emoji lock:false、ascii_mode lock:true，value 全 false。
        // 缺 options 段的外部文件导入时，三项都应按此口径注入。
        runWithTempDir { root ->
            val ids = listOf("wanxiang_14key", "wanxiang_15key", "wanxiang_17key")
            for (id in ids) {
                File(root, "$id.schema.yaml").writeText(
                    "schema:\n" +
                        "  schema_id: $id\n" +
                        "  name: \"$id\"\n"
                )
            }
            val result = injectOptionsSegments(root, ids)
            assertEquals(3, result.injected)
            assertTrue(result.skipped.isEmpty())
            val expectedOptions =
                "options:\n" +
                    "  - name: traditional_chinese_enabled\n" +
                    "    key: s2t\n" +
                    "    keys: [s2s, s2t, s2hk, s2tw]\n" +
                    "    lock: false\n" +
                    "    value: false\n" +
                    "  - name: emoji_enabled\n" +
                    "    key: emoji\n" +
                    "    keys: [emoji]\n" +
                    "    lock: false\n" +
                    "    value: false\n" +
                    "  - name: ascii_mode_enabled\n" +
                    "    key: ascii_mode\n" +
                    "    keys: [ascii_mode]\n" +
                    "    lock: true\n" +
                    "    value: false"
            for (id in ids) {
                assertTrue(File(root, "$id.schema.yaml").readText().contains(expectedOptions))
            }
        }
    }

    @Test
    fun injectOptionsSegments_sixIds_produceIdenticalOptionsText() {
        // 守门测试（D 批 E-NEW-3）：t9/lite/t9i/14/15/17 六条 options 列表逐字相同，
        // 注入后六份文件的 options 段文本必须完全一致；english 单独保留不同口径。
        runWithTempDir { root ->
            val ids = listOf(
                "wanxiang_t9", "wanxiang_lite", "wanxiang_t9i",
                "wanxiang_14key", "wanxiang_15key", "wanxiang_17key",
            )
            for (id in ids) {
                File(root, "$id.schema.yaml").writeText(
                    "schema:\n" +
                        "  schema_id: $id\n" +
                        "  name: \"$id\"\n"
                )
            }
            val result = injectOptionsSegments(root, ids)
            assertEquals(6, result.injected)
            val segments = ids.map { id ->
                File(root, "$id.schema.yaml").readText().substringAfter("options:\n")
            }
            assertEquals(1, segments.toSet().size)
        }
    }

    @Test
    fun injectOptionsSegments_existingFourEntries_unchanged() {
        // 内置源行为不变：现有 4 条目口径不受 14/15/17 补项影响。
        // t9/lite/t9i：s2t lock:false、ascii_mode lock:true；
        // english：s2t lock:true、ascii_mode lock:false。
        runWithTempDir { root ->
            val ids = listOf("wanxiang_t9", "wanxiang_lite", "wanxiang_t9i", "wanxiang_english")
            for (id in ids) {
                File(root, "$id.schema.yaml").writeText(
                    "schema:\n" +
                        "  schema_id: $id\n" +
                        "  name: \"$id\"\n"
                )
            }
            val result = injectOptionsSegments(root, ids)
            assertEquals(4, result.injected)
            assertTrue(result.skipped.isEmpty())
            for (id in listOf("wanxiang_t9", "wanxiang_lite", "wanxiang_t9i")) {
                val text = File(root, "$id.schema.yaml").readText()
                assertTrue(text.contains("  - name: traditional_chinese_enabled\n    key: s2t\n    keys: [s2s, s2t, s2hk, s2tw]\n    lock: false\n"))
                assertTrue(text.contains("  - name: ascii_mode_enabled\n    key: ascii_mode\n    keys: [ascii_mode]\n    lock: true\n"))
            }
            val english = File(root, "wanxiang_english.schema.yaml").readText()
            assertTrue(english.contains("  - name: traditional_chinese_enabled\n    key: s2t\n    keys: [s2s, s2t, s2hk, s2tw]\n    lock: true\n"))
            assertTrue(english.contains("  - name: ascii_mode_enabled\n    key: ascii_mode\n    keys: [ascii_mode]\n    lock: false\n"))
        }
    }

    @Test
    fun injectOptionsSegments_english_missingSegment_appendedWithEnglishLocks() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_english.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_english\n" +
                    "  name: \"english\"\n"
            )
            val result = injectOptionsSegments(root, listOf("wanxiang_english"))
            assertEquals(1, result.injected)
            assertTrue(result.skipped.isEmpty())
            assertTrue(
                file.readText().contains(
                    "options:\n" +
                        "  - name: traditional_chinese_enabled\n" +
                        "    key: s2t\n" +
                        "    keys: [s2s, s2t, s2hk, s2tw]\n" +
                        "    lock: true\n" +
                        "    value: false\n" +
                        "  - name: emoji_enabled\n" +
                        "    key: emoji\n" +
                        "    keys: [emoji]\n" +
                        "    lock: false\n" +
                        "    value: false\n" +
                        "  - name: ascii_mode_enabled\n" +
                        "    key: ascii_mode\n" +
                        "    keys: [ascii_mode]\n" +
                        "    lock: false\n" +
                        "    value: false"
                )
            )
        }
    }

    @Test
    fun injectOptionsSegments_t9_wrongLockCorrected_unknownItemPreserved() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_t9.schema.yaml")
            file.writeText(
                "schema:\n" +
                    "  schema_id: wanxiang_t9\n" +
                    "  name: \"t9\"\n" +
                    "options:\n" +
                    "  - name: ascii_mode_enabled\n" +
                    "    key: ascii_mode\n" +
                    "    keys: [ascii_mode]\n" +
                    "    lock: false\n" +
                    "    value: false\n" +
                    "  - name: some_other\n" +
                    "    key: other\n" +
                    "    lock: true\n"
            )
            val result = injectOptionsSegments(root, listOf("wanxiang_t9"))
            assertEquals(1, result.injected)
            val text = file.readText()
            // t9 的 ascii 应为 lock:true（错锁纠正），未知条目原样保留。
            assertTrue(
                text.contains(
                    "  - name: ascii_mode_enabled\n" +
                        "    key: ascii_mode\n" +
                        "    keys: [ascii_mode]\n" +
                        "    lock: true\n" +
                        "    value: false"
                )
            )
            assertTrue(
                text.contains(
                    "  - name: some_other\n" +
                        "    key: other\n" +
                        "    lock: true\n"
                )
            )
            // 缺失的 trad/emoji 两项补齐。
            assertTrue(text.contains("  - name: traditional_chinese_enabled\n"))
            assertTrue(text.contains("  - name: emoji_enabled\n"))
        }
    }

    @Test
    fun injectOptionsSegments_alreadyCorrect_unchanged() {
        runWithTempDir { root ->
            val file = File(root, "wanxiang_english.schema.yaml")
            val original =
                "schema:\n" +
                    "  schema_id: wanxiang_english\n" +
                    "  name: \"english\"\n" +
                    "options:\n" +
                    "  - name: traditional_chinese_enabled\n" +
                    "    key: s2t\n" +
                    "    keys: [s2s, s2t, s2hk, s2tw]\n" +
                    "    lock: true\n" +
                    "    value: false\n" +
                    "  - name: emoji_enabled\n" +
                    "    key: emoji\n" +
                    "    keys: [emoji]\n" +
                    "    lock: false\n" +
                    "    value: false\n" +
                    "  - name: ascii_mode_enabled\n" +
                    "    key: ascii_mode\n" +
                    "    keys: [ascii_mode]\n" +
                    "    lock: false\n" +
                    "    value: false\n"
            file.writeText(original)
            val result = injectOptionsSegments(root, listOf("wanxiang_english"))
            assertEquals(1, result.injected)
            assertEquals(original, file.readText())
        }
    }

}
