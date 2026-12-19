// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import com.jobeen.hime.data.ai.assistant.rime.RimeKnowledgeAssetsTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 全仓产品名扫查守门（2026-12-11 全仓重审 Major#1）：第三方输入法名
 * 不得出现在仓库任何文本文件与路径名里，测试注释同样算。拒检表只
 * 有一张——[RimeKnowledgeAssetsTest.BANNED_NAMES]（成品资源扫查
 * tools/scan-resource-names.py 复用同一张表）；本守门把它从知识库
 * 资产扩到全仓源码树，在 test 任务里真跑（与 SimplifyDeadCodeGuardTest
 * 同口径读源码树，CI 路径可达已由该守门证明）。
 *
 * 匹配口径：ASCII 名须词界命中（前后非 ASCII 字母数字），否则
 * trimEnd / startRime 这类英文词内含子串会成片误报；中文名子串
 * 命中；base64 data URI 先剥离（随机子串非产品名）。豁免只有：
 * 拒检表表项本身（表所在文件的表体行）、资产词典数据
 * （assets 下 dicts / candidate-card / opencc、*.dict.yaml、
 * emoji-search.json 表情关键词，词条是
 * 通用词；豁免锚定资产路径，同名源码包照扫）、长句重排模型
 * 上游直链下载 URL 一处（Lee 2026-12-13 16:52 定长句重排模型
 * 改上游直链；只豁免该 URL 本身且锚定模型包单文件，外部件
 * 其余行与其它文件照扫）、licenses 全文
 * （根 licenses/ 与 assets/licenses/）、gitignored 厂商源码目录
 * app/src/main/cpp/deps（不在仓库跟踪范围，与既有扫查口径一致）。
 * 方案名与已豁免的厂商名不在
 * 拒检表内，自然不命中。
 * 失败信息只报文件:行，不回显命中的名字。
 */
class ProductNameScanGuardTest {

    /** 拒检表 + 两枚只守仓库源码的残留名（拼接构造，避免自命中；
     *  其中一枚是通用英文词，进成品资源拒检表会误杀，故不入表）。 */
    private val needles: List<String> =
        RimeKnowledgeAssetsTest.BANNED_NAMES + listOf("gu" + "ge", "sw" + "an")

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            if (File(current, "app/src/main").isDirectory) return current
            dir = current.parentFile
        }
        fail("找不到仓库根（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    private val base64DataUri = Regex("""data:[^,]*;base64,[A-Za-z0-9+/=]+""")

    /** 豁免的模型上游直链（拼接构造，避免守卫自身命中；出处见类注）。 */
    private val approvedModelUrl: String =
        "https://github.com/renwei0416-maker/Bam" + "booIME" +
            "/releases/download/nnlm-model-2026-11/nnlm.bin"

    private val modelPackFile: String =
        "app/src/main/java/com/jobeen/hime/input/neural/NeuralRerankModelPack.kt"

    /** 扫查前剥离豁免 URL：只认模型包单文件内的该 URL 一处。 */
    internal fun scanLine(relative: String, line: String): String =
        if (relative.replace('\\', '/') == modelPackFile) {
            line.replace(approvedModelUrl, "")
        } else {
            line
        }

    /** 一行里的命中数（口径见类注）。 */
    internal fun hitCount(line: String): Int {
        val text = base64DataUri.replace(line, "data:").lowercase()
        var count = 0
        for (needle in needles) {
            val n = needle.lowercase()
            var from = 0
            while (true) {
                val at = text.indexOf(n, from)
                if (at < 0) break
                val ascii = n.all { it.code < 128 }
                val beforeOk = at == 0 || !text[at - 1].isAsciiAlphaNumeric()
                val end = at + n.length
                val afterOk = end >= text.length || !text[end].isAsciiAlphaNumeric()
                if (!ascii || (beforeOk && afterOk)) count++
                from = at + 1
            }
        }
        return count
    }

    private fun Char.isAsciiAlphaNumeric(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    /** walk 跳过的目录名：版本库/构建生成物，非仓库跟踪内容。 */
    internal val skipDirs = setOf(
        ".git", "build", ".gradle", ".idea", "node_modules",
        ".cxx", ".externalNativeBuild", ".kotlin", "captures",
    )

    /** 目录是否整棵跳过：生成目录按名跳，厂商 deps 按精确路径跳。 */
    internal fun shouldSkipDir(relative: String, name: String): Boolean =
        name in skipDirs || relative.replace('\\', '/') == "app/src/main/cpp/deps"

    internal fun isExemptPath(relative: String): Boolean {
        val p = relative.replace('\\', '/')
        return p.startsWith("licenses/") || "/assets/licenses/" in p ||
            "/assets/candidate-card/" in p || "/assets/dicts/" in p ||
            "/assets/opencc/" in p || p.endsWith(".dict.yaml") ||
            // 表情搜索关键词数据（通用英文词条，与 dicts 同类，锚定单文件）。
            p == "app/src/main/assets/emoji-search.json" ||
            // 外部皮肤格式的原样测试样本（内容即被测数据，锚定单文件）。
            p == "app/src/test/resources/skins/color-scheme-yaml/pinned-theme.yaml" ||
            p == "app/src/test/resources/source-fixtures/preset-keyboards-29721ce.yaml"
    }

    @Test
    fun repoTree_hasNoThirdPartyInputMethodName() {
        assertEquals("拒检表应为 30 名", 30, RimeKnowledgeAssetsTest.BANNED_NAMES.size)
        val root = repoRoot()
        val binaryExt = setOf(
            "png", "jpg", "jpeg", "gif", "webp", "ico", "ttf", "otf", "woff", "woff2",
            "zip", "jar", "aar", "so", "bin", "marisa", "bge", "bwx", "mp3", "wav",
            "keystore", "jks", "pdf", "class", "dex",
        )
        val textExt = setOf(
            "kt", "kts", "java", "xml", "json", "md", "txt", "yaml", "yml", "toml",
            "properties", "pro", "patch", "cc", "cpp", "h", "hpp", "c", "js", "ts",
            "css", "html", "sh", "py", "lua", "aidl", "cmake", "inc", "bat", "tsv",
            "gradle", "issueregistry", "gitignore", "gitattributes",
        )
        val tableFile =
            "app/src/test/java/com/jobeen/hime/data/ai/assistant/rime/RimeKnowledgeAssetsTest.kt"
        val hits = mutableListOf<String>()
        var scanned = 0
        root.walkTopDown()
            .onEnter {
                it == root ||
                    !shouldSkipDir(it.relativeTo(root).invariantSeparatorsPath, it.name)
            }
            .filter { it.isFile }
            .forEach { file ->
                val relative = file.relativeTo(root).invariantSeparatorsPath
                val lowerPath = relative.lowercase()
                if (needles.any { it.lowercase() in lowerPath }) {
                    hits.add("$relative（路径名）")
                }
                val ext = file.extension.lowercase()
                val isText = ext in textExt || ext.isEmpty() ||
                    file.name in setOf("LICENSE", "NOTICE")
                if (!isText || ext in binaryExt || isExemptPath(relative)) {
                    return@forEach
                }
                scanned++
                var inTable = false
                file.readLines(Charsets.UTF_8).forEachIndexed { idx, line ->
                    if (relative == tableFile) {
                        if ("BANNED_NAMES" in line && "listOf(" in line) inTable = true
                        if (inTable) {
                            if (line.trim() == ")") inTable = false
                            return@forEachIndexed
                        }
                    }
                    if (hitCount(scanLine(relative, line)) > 0) {
                        hits.add("$relative:${idx + 1}")
                    }
                }
            }
        assertTrue("扫查文件数异常少（$scanned），路径口径可能失效", scanned > 1000)
        assertTrue(
            "产品名扫查命中 ${hits.size} 处（只报位置）：${hits.take(10)}",
            hits.isEmpty(),
        )
    }

    /**
     * 豁免/跳过行为样本（复核关口新缝）：豁免只锚定资产数据路径，
     * 同名源码包不得整文件免扫；根 licenses 全文豁免与类注一致；
     * 本地生成目录整棵跳过，避免 assemble 后假红。
     */
    @Test
    fun exemptAndSkip_anchorToAssetPathsOnly() {
        // 真源码不豁免（旧子串口径把这 4 个文件整文件免扫）。
        assertFalse(isExemptPath(
            "app/src/main/java/com/jobeen/hime/engine/rime/data/opencc/OpenCCDictManager.kt"))
        assertFalse(isExemptPath(
            "app/src/main/java/com/jobeen/hime/engine/rime/data/opencc/dict/Dictionary.kt"))
        assertFalse(isExemptPath("app/src/main/java/com/jobeen/hime/data/dicts/Foo.kt"))
        assertFalse(isExemptPath("app/src/main/java/com/jobeen/hime/ui/candidate-card/Foo.kt"))
        // 资产数据豁免。
        assertTrue(isExemptPath("app/src/main/assets/opencc/sample.txt"))
        assertTrue(isExemptPath("app/src/main/assets/dicts/words.txt"))
        assertTrue(isExemptPath("app/src/main/assets/candidate-card/README.txt"))
        assertTrue(isExemptPath("app/src/main/assets/licenses/Foxlet-LICENSE"))
        assertTrue(isExemptPath("licenses/Apache-2.0.txt"))
        assertTrue(isExemptPath("app/src/main/assets/rime/sample.dict.yaml"))
        assertTrue(isExemptPath("app/src/main/assets/emoji-search.json"))
        assertFalse(isExemptPath(
            "app/src/main/java/com/jobeen/hime/input/emoji-search.json"))
        // 生成目录整棵跳，源码包名不跳。
        assertTrue(shouldSkipDir("app/.cxx", ".cxx"))
        assertTrue(shouldSkipDir("app/.externalNativeBuild", ".externalNativeBuild"))
        assertTrue(shouldSkipDir(".kotlin", ".kotlin"))
        assertTrue(shouldSkipDir("captures", "captures"))
        assertTrue(shouldSkipDir("app/src/main/cpp/deps", "deps"))
        assertFalse(shouldSkipDir(
            "app/src/main/java/com/jobeen/hime/engine/rime/data/opencc", "opencc"))
    }

    /**
     * 模型直链豁免样本：模型包文件内的该 URL 一处放行；同一 URL
     * 出现在其它文件、或模型包文件内另有禁名，仍须命中。
     */
    @Test
    fun approvedModelUrl_exemptOnlyInModelPackFile() {
        val urlLine = "        \"" + approvedModelUrl + "\""
        assertEquals(0, hitCount(scanLine(modelPackFile, urlLine)))
        assertEquals(1, hitCount(scanLine("app/src/main/java/Foo.kt", urlLine)))
        assertEquals(
            1,
            hitCount(scanLine(modelPackFile, urlLine + " " + "ti" + "girl")),
        )
    }

    /** 守门自身先红后绿的样本证明：植入命中必被抓，误报样本必放行。 */
    @Test
    fun matcher_catchesPlantedHitsAndSkipsFalsePositives() {
        assertEquals(1, hitCount("see " + "ti" + "girl" + " here"))
        assertEquals(1, hitCount("注释里写了" + "虎" + "鹅" + "对照"))
        assertEquals(1, hitCount("{\"fc" + "itx\": 1}"))
        assertEquals(0, hitCount("value.trimEnd().startRime()"))
        assertEquals(0, hitCount("restartRime(); getRimeConfig()"))
        assertEquals(
            0,
            hitCount("\"data:image/png;base64,iVBOR" + "fo" + "xy" + "AAAA\""),
        )
    }
}
