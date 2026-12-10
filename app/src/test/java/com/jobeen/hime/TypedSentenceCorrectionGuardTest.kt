package com.jobeen.hime

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * §3.2-17 邻键纠错（原生补丁）守卫：补丁只含打对句保位核心
 * （逐位置名额分离 + 去纠错词图二次搜索），不含同捆的辅助码 /
 * T9 定宽 beam / 前缀图缓存；生成端走默认纠错器，lite 方案开
 * enable_correction，t9 保持关闭。
 *
 * 补丁针对 Hime 实际 vendored 的 librime 1.17.0
 * （748 行 script_translator.cc）重写——来源补丁文件本身针对
 * 另一棵 2600 行的 script_translator.cc，不能直接应用。
 */
class TypedSentenceCorrectionGuardTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate
            dir = current.parentFile
        }
        fail("找不到 $relative（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    private fun patchFile() =
        repoFile("app/src/main/cpp/patches/librime-typed-sentence-correction.patch")

    private fun patchText(): String = patchFile().readText()

    @Test
    fun patchFileExists() {
        assertTrue("原生补丁文件必须存在", patchFile().isFile)
    }

    @Test
    fun patchContainsCoreMechanism() {
        val text = patchText()
        for (marker in listOf(
            "HasCorrectionSpelling",
            "TypedGraph",
            "MakeTypedSentence",
            "WithTypedSentences",
            "take_corrected",
            "kScanAfterFull",
            "correction_spelling_",
        )) {
            assertTrue("补丁必须包含 $marker", text.contains(marker))
        }
    }

    @Test
    fun patchReturnsOriginalSentencesWhenTypedEmpty() {
        // S1：打对图搜不到句时原列表原样返回（与 TypedGraph 返回 false
        // 时的早退同口径），否则合并循环只留纠错句、原非纠错句全丢。
        val text = patchText()
        assertTrue(
            "打对图为空时必须早退、原样返回原句",
            text.contains("if (typed.empty()) return sentences;"),
        )
        // N1：typed_best_ 只写不读的死状态必须已删（成员与两次赋值）。
        assertFalse("补丁不得再含只写不读的 typed_best_", text.contains("typed_best_"))
    }

    @Test
    fun patchHunkHeadersMatchBodies() {
        // S1 修复教训：改 patch 内容行必须同步改 hunk 头计数，否则
        // patch(1) 报 malformed、CMake 原生构建失败；而 dry-run 测试
        // 在 vendored librime 不在树内时跳过，拦不住这类错误。
        // 本测试只读 patch 文本、恒跑：每段 @@ 头的 old/new 行数必须
        // 与段内实际行数一致，且 new 起始行 = old 起始行 + 此前累计差。
        val lines = patchText().lines()
        val header = Regex("""^@@ -(\d+),(\d+) \+(\d+),(\d+) @@""")
        var cumDelta = 0
        var hunks = 0
        var i = 0
        while (i < lines.size) {
            val m = header.find(lines[i]) ?: run { i++; continue }
            val g = m.groupValues
            val os = g[1].toInt()
            val olH = g[2].toInt()
            val nsH = g[3].toInt()
            val nlH = g[4].toInt()
            var ol = 0
            var nl = 0
            var j = i + 1
            while (j < lines.size && !lines[j].startsWith("@@ ") &&
                !lines[j].startsWith("diff --git ")
            ) {
                if (lines[j].startsWith(" ") || lines[j].startsWith("-")) ol++
                if (lines[j].startsWith(" ") || lines[j].startsWith("+")) nl++
                j++
            }
            assertEquals("hunk @$os old 行数与头不符", olH, ol)
            assertEquals("hunk @$os new 行数与头不符", nlH, nl)
            assertEquals("hunk @$os new 起始行与累计差不符", os + cumDelta, nsH)
            cumDelta += nl - ol
            hunks++
            i = j
        }
        assertTrue("补丁至少含 1 个 hunk", hunks > 0)
    }

    @Test
    fun patchTouchesOnlyScriptTranslatorCc() {
        val text = patchText()
        val diffHeaders = text.lines().filter { it.startsWith("diff --git ") }
        assertEquals("补丁只能改一个文件", 1, diffHeaders.size)
        assertTrue(
            "补丁只能改 src/rime/gear/script_translator.cc",
            diffHeaders[0].contains("src/rime/gear/script_translator.cc"),
        )
    }

    @Test
    fun patchExcludesBundledExtras() {
        val text = patchText()
        for (banned in listOf(
            "MakeAuxSentences",
            "kT9SentenceBeamWidth",
            "FindPrefixGraph",
            "RememberPrefixGraph",
            "skip_doubled",
            "HasFuzzySpelling",
            "MakeExactSentence",
            "UserDictionary::Batch",
            "sentence_word_homophones",
            "sentence_char_homophones",
            "sentence_near_homophone_margin",
        )) {
            assertFalse("补丁不得包含同捆无关内容 $banned", text.contains(banned))
        }
    }

    @Test
    fun cmakeAppliesPatchWithGuard() {
        val cmake = repoFile("app/src/main/cpp/CMakeLists.txt").readText()
        assertTrue(
            "CMakeLists 必须引用新补丁",
            cmake.contains("librime-typed-sentence-correction.patch"),
        )
        assertTrue(
            "CMakeLists 必须用 patch -p1 --forward 打补丁",
            cmake.contains("patch -p1 --forward"),
        )
        assertTrue(
            "CMakeLists 守卫必须以 correction_spelling_ 为已打标记",
            cmake.contains("correction_spelling_"),
        )
    }

    @Test
    fun liteSchemaEnablesCorrection() {
        val lines = repoFile("tools/wanxiang-builtin/wanxiang_lite.schema.yaml")
            .readLines()
        assertTrue(
            "lite 方案必须启用 enable_correction: true",
            lines.any {
                it.contains("enable_correction: true") &&
                    !it.trimStart().startsWith("#")
            },
        )
    }

    @Test
    fun t9SchemaKeepsCorrectionOff() {
        val lines = repoFile("tools/wanxiang-builtin/wanxiang_t9.schema.yaml")
            .readLines()
        assertTrue(
            "t9 方案必须保持 enable_correction: false",
            lines.any {
                it.contains("enable_correction: false") &&
                    !it.trimStart().startsWith("#")
            },
        )
        assertFalse(
            "t9 方案不得启用纠错",
            lines.any {
                it.contains("enable_correction: true") &&
                    !it.trimStart().startsWith("#")
            },
        )
    }

    @Test
    fun patchAppliesCleanlyToVendoredLibrime() {
        val vendored = File(System.getProperty("user.dir"))
        var dir: File? = vendored
        var source: File? = null
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(
                current,
                "app/src/main/cpp/deps/librime/src/rime/gear/script_translator.cc",
            )
            if (candidate.isFile) source = candidate
            dir = current.parentFile
        }
        assumeTrue("vendored librime 不在树内时跳过 dry-run", source != null)
        val patch = patchFile()
        val work = Files.createTempDirectory("typed-sentence-dry-run").toFile()
        try {
            val targetDir = File(work, "src/rime/gear").apply { mkdirs() }
            val copied = File(targetDir, "script_translator.cc")
            source!!.copyTo(copied)
            // 与 CMakeLists 守卫同口径：已打过补丁的树不再 dry-run，
            // 只核对核心标记在位（否则 --forward 的重复应用返回 1）。
            if (copied.readText().contains("correction_spelling_")) {
                assertTrue(
                    "已打补丁的树必须含打对句核心",
                    copied.readText().contains("MakeTypedSentence"),
                )
                return
            }
            val which = ProcessBuilder("which", "patch").start()
            assumeTrue("无 patch(1) 时跳过 dry-run", which.waitFor() == 0)
            val proc = ProcessBuilder(
                "patch", "--dry-run", "-p1", "--forward", "--silent",
                "-i", patch.absolutePath,
            ).directory(work).redirectErrorStream(true).start()
            val finished = proc.waitFor()
            val output = proc.inputStream.bufferedReader().readText()
            assertTrue(
                "补丁必须能干净应用到 vendored librime（exit=$finished）: $output",
                finished == 0,
            )
        } finally {
            work.deleteRecursively()
        }
    }
}
