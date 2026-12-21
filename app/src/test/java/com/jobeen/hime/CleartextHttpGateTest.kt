// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 明文 http 门大小写守卫（G7-G6-P3-C）：ci.yml / release.yml 的
 * "No hardcoded cleartext http:// endpoints" 步只认小写 http://，
 * 大写 HTTP:// / 混合 Http:// 字面量会漏网（URL scheme 按 RFC 大小写
 * 不敏感）。夹具在 app/src/test/resources/ci-gates/（测试资源不在门
 * 的扫描范围内，不会反触发 CI 门）。行为断言按工作流文本实际所带的
 * grep 标志跑——门未加 -i 时，大写夹具命中 0，即红。
 */
class CleartextHttpGateTest {

    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir"))
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.exists()) return candidate
            dir = current.parentFile
        }
        fail("找不到 $relative（user.dir=${System.getProperty("user.dir")}）")
        error("unreachable")
    }

    private fun httpGateStep(workflow: String): String {
        val text = repoFile(".github/workflows/$workflow").readText()
        val start = text.indexOf("No hardcoded cleartext http:// endpoints")
        assertTrue("$workflow 缺明文 http 门", start >= 0)
        val end = text.indexOf("\n      - name: ", start + 1)
        return if (end >= 0) text.substring(start, end) else text.substring(start)
    }

    @Test
    fun httpGateIsCaseInsensitiveInBothWorkflows() {
        for (workflow in listOf("ci.yml", "release.yml")) {
            val step = httpGateStep(workflow)
            val count = Regex("grep -rni 'http://\\[A-Za-z0-9\\]'").findAll(step).count()
            assertEquals("$workflow 的明文 http 门三处 grep 均须带 -i", 3, count)
        }
    }

    @Test
    fun httpGateFlagsUppercaseFixturesAsConfigured() {
        val fixtureDir = repoFile("app/src/test/resources/ci-gates")
        for (workflow in listOf("ci.yml", "release.yml")) {
            val step = httpGateStep(workflow)
            // JVM regex 执行 grep 的同一 pattern/flags，避免依赖本机是否装了 GNU grep。
            val grep = Regex("grep\\s+-([a-z]+)\\s+'([^']+)'").find(step)
                ?: throw AssertionError("$workflow 明文 http 门的 grep 命令无法解析")
            val flags = grep.groupValues[1]
            val pattern = Regex(
                grep.groupValues[2],
                if ('i' in flags) setOf(RegexOption.IGNORE_CASE) else emptySet(),
            )
            val hits = fixtureDir.walkTopDown().filter { it.isFile }
                .filter { file -> file.readLines().any { pattern.containsMatchIn(it) } }
                .map { it.name }.toSet()
            assertTrue("$workflow 的门须拦住 HTTP:// 夹具", hits.contains("http-uppercase.kt"))
            assertTrue("$workflow 的门须拦住 Http:// 夹具", hits.contains("http-mixedcase.kt"))
            assertTrue("$workflow 的门不得误拦 https 夹具", !hits.contains("http-clean.kt"))
        }
    }
}
