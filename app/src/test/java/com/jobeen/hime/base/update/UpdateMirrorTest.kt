// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import com.jobeen.hime.base.net.redactUrlUserInfo
import com.jobeen.hime.base.update.UpdateMirror.MirrorRuleValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C14 更新镜像：保存前校验必须在保存时拦住下载时才爆的错。
 * 只编译 pattern 不够——replacement 的组引用在替换时才求值。
 */
class UpdateMirrorTest {

    @Test
    fun validRuleIsAccepted() {
        assertEquals(
            MirrorRuleValidation.VALID,
            UpdateMirror.validateMirrorRule("github\\.com", "mirror.example"),
        )
    }

    @Test
    fun groupReferenceWithMatchingGroupIsAccepted() {
        assertEquals(
            MirrorRuleValidation.VALID,
            UpdateMirror.validateMirrorRule(
                "https://(github\\.com)",
                "https://mirror.example/\$1",
            ),
        )
    }

    @Test
    fun illegalGroupReferenceIsRejected() {
        // Pattern 无捕获组，replacement 里的 $1 越界。
        assertEquals(
            MirrorRuleValidation.REPLACEMENT_INVALID,
            UpdateMirror.validateMirrorRule("github\\.com", "mirror.example/\$1"),
        )
    }

    @Test
    fun trailingBackslashInReplacementIsRejected() {
        assertEquals(
            MirrorRuleValidation.REPLACEMENT_INVALID,
            UpdateMirror.validateMirrorRule("github\\.com", "mirror.example\\"),
        )
    }

    @Test
    fun unparseablePatternIsRejected() {
        assertEquals(
            MirrorRuleValidation.PATTERN_INVALID,
            UpdateMirror.validateMirrorRule("(unclosed", "mirror.example"),
        )
    }

    @Test
    fun overlongPatternIsRejected() {
        val huge = "a".repeat(UpdateMirror.MAX_MIRROR_PATTERN_LENGTH + 1)
        assertEquals(
            MirrorRuleValidation.PATTERN_INVALID,
            UpdateMirror.validateMirrorRule(huge, "mirror.example"),
        )
    }

    @Test
    fun applyMirrorRewritesTheUrl() {
        val rule = MirrorRule("id", "name", "github\\.com", "mirror.example")
        assertEquals(
            "https://mirror.example/owner/repo/releases/download/v1/app.apk",
            UpdateMirror.applyMirror(
                "https://github.com/owner/repo/releases/download/v1/app.apk",
                rule,
            ),
        )
    }

    @Test
    fun applyMirrorRefusesHttpsDowngrade() {
        val rule = MirrorRule("id", "name", "https://github\\.com", "http://mirror.example")
        val url = "https://github.com/owner/repo/releases/download/v1/app.apk"
        assertEquals(url, UpdateMirror.applyMirror(url, rule))
    }

    @Test
    fun downgradingRuleIsRejectedAtValidation() {
        assertEquals(
            MirrorRuleValidation.REPLACEMENT_INVALID,
            UpdateMirror.validateMirrorRule("https://github\\.com", "http://mirror.example"),
        )
    }

    @Test
    fun httpsToHttpsMirrorStillApplies() {
        val rule = MirrorRule("id", "name", "https://github\\.com", "https://mirror.example")
        val url = "https://github.com/owner/repo/releases/download/v1/app.apk"
        assertEquals(
            "https://mirror.example/owner/repo/releases/download/v1/app.apk",
            UpdateMirror.applyMirror(url, rule),
        )
        assertEquals(
            MirrorRuleValidation.VALID,
            UpdateMirror.validateMirrorRule("https://github\\.com", "https://mirror.example"),
        )
    }

    @Test
    fun applyMirrorWithoutRuleIsIdentity() {
        val url = "https://github.com/owner/repo/releases/download/v1/app.apk"
        assertEquals(url, UpdateMirror.applyMirror(url, null))
    }

    @Test
    fun applyMirrorLeavesNonMatchingUrlAlone() {
        val rule = MirrorRule("id", "name", "github\\.com", "mirror.example")
        val url = "https://example.com/owner/repo/releases/latest"
        assertEquals(url, UpdateMirror.applyMirror(url, rule))
    }

    @Test
    fun applyMirrorDoesNotRewriteApiHost() {
        val rule = MirrorRule("id", "name", "github\\.com", "mirror.example")
        // 子串命中 api.github.com 里的 github.com：不改写，版本检查不受影响。
        assertEquals(
            "https://api.github.com/repos/owner/repo/releases",
            UpdateMirror.applyMirror(
                "https://api.github.com/repos/owner/repo/releases",
                rule,
            ),
        )
        assertEquals(
            "https://mirror.example/owner/repo/releases/download/v1/app.apk",
            UpdateMirror.applyMirror(
                "https://github.com/owner/repo/releases/download/v1/app.apk",
                rule,
            ),
        )
    }

    @Test
    fun applyMirrorDoesNotRewritePathSubstring() {
        val rule = MirrorRule("id", "name", "releases", "mirror.example")
        val url = "https://github.com/owner/repo/releases/download/v1/app.apk"
        assertEquals(url, UpdateMirror.applyMirror(url, rule))
    }

    @Test
    fun validateMirrorRuleRejectsApiRewritingRule() {
        assertEquals(
            MirrorRuleValidation.REPLACEMENT_INVALID,
            UpdateMirror.validateMirrorRule(".*github\\.com", "mirror.example"),
        )
        assertEquals(
            MirrorRuleValidation.REPLACEMENT_INVALID,
            UpdateMirror.validateMirrorRule("api\\.github\\.com", "api-mirror.example"),
        )
    }

    @Test
    fun compiledRegexIsCached() {
        val first = UpdateMirror.compiledRegex("github\\.com")
        assertTrue(first === UpdateMirror.compiledRegex("github\\.com"))
        assertEquals(null, UpdateMirror.compiledRegex("(unclosed"))
    }

    @Test
    fun hostSpanSkipsSchemeUserinfoAndPort() {
        assertEquals(8 until 18, UpdateMirror.hostSpan("https://github.com/owner/repo"))
        assertEquals(13 until 23, UpdateMirror.hostSpan("https://user@github.com:8443/x"))
        assertEquals(null, UpdateMirror.hostSpan("notaurl"))
        assertEquals(null, UpdateMirror.hostSpan("https://"))
    }

    /**
     * 守门测试（D 批 B-C7）：hostSpan 与 redactUrlUserInfo 共用
     * parseUrlAuthority 后，两者对同一 URL 的 authority 判定必须
     * 一致——脱敏去掉的恰是 hostSpan 跳过的 userinfo；无 userinfo
     * 时脱敏原样返回；IPv6 hostSpan 仍只认方括号内。
     */
    @Test
    fun hostSpanAndRedact_agreeOnAuthority() {
        val withUserinfo = "https://user:pass@github.com:8443/owner/repo"
        assertEquals("https://github.com:8443/owner/repo", redactUrlUserInfo(withUserinfo))
        val span = UpdateMirror.hostSpan(withUserinfo)
        assertEquals(18 until 28, span)
        assertEquals("github.com", withUserinfo.substring(span!!.first, span.last + 1))
        // 无 userinfo：脱敏原样返回。
        assertEquals("https://github.com/owner/repo", redactUrlUserInfo("https://github.com/owner/repo"))
        assertEquals("http://127.0.0.1:8080/x", redactUrlUserInfo("http://127.0.0.1:8080/x"))
        // IPv6：hostSpan 只认方括号内；脱敏不动方括号 host。
        assertEquals(8..20, UpdateMirror.hostSpan("https://[2001:db8::1]/x"))
        assertEquals("https://[2001:db8::1]/x", redactUrlUserInfo("https://[2001:db8::1]/x"))
        assertEquals("https://[2001:db8::1]/x", redactUrlUserInfo("https://user@[2001:db8::1]/x"))
        // 无 scheme：两路都不动。
        assertEquals(null, UpdateMirror.hostSpan("notaurl"))
        assertEquals("notaurl", redactUrlUserInfo("notaurl"))
    }

    @Test
    fun rulesRoundTripThroughJson() {
        val rules = listOf(
            MirrorRule("1", "主镜像", "github\\.com", "mirror.example"),
            MirrorRule("2", "备用", "api\\.github\\.com", "api-mirror.example"),
        )
        val decoded = UpdateMirror.decodeRules(UpdateMirror.encodeRules(rules))
        assertEquals(rules, decoded)
    }

    @Test
    fun corruptRulesDecodeToEmptyRatherThanThrow() {
        assertEquals(emptyList<MirrorRule>(), UpdateMirror.decodeRules("{not json"))
        assertEquals(emptyList<MirrorRule>(), UpdateMirror.decodeRules(""))
    }

    @Test
    fun hostsSourceUrlMustBeAbsoluteHttp() {
        assertTrue(UpdateMirror.isValidHttpUrl("https://mirror.example/hosts"))
        assertTrue(UpdateMirror.isValidHttpUrl("http://mirror.example/hosts"))
        // 无 scheme 的串若放进 OkHttp 会在深处抛 IllegalArgumentException，
        // 用户只会看到一句笼统的“更新失败”。
        assertFalse(UpdateMirror.isValidHttpUrl("mirror.example/hosts"))
        assertFalse(UpdateMirror.isValidHttpUrl(""))
        assertFalse(UpdateMirror.isValidHttpUrl("ftp://mirror.example/hosts"))
        assertFalse(UpdateMirror.isValidHttpUrl("https://"))
    }

    @Test
    fun mirrorPrefsFileMatchesSchemeUpdatePrefsFile() {
        // D13：模型下载器经 MIRROR_PREFS_NAME 读选中规则；与方案更新
        // 偏好文件同值才能读到同一份选中态，改任一处须同步另一处。
        assertEquals(
            WanxiangUpdateManager.PREFS_NAME,
            UpdateMirror.MIRROR_PREFS_NAME,
        )
    }
}
