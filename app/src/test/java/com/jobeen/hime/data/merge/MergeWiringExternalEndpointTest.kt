// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.testsupport.FakeContext
import com.jobeen.hime.testsupport.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外部引擎端点读写单测（G7-P1-1＋G7-P3-1 拼装函数）：
 * - 保存带 token 的端点：主机 Keystore 不可用时返 false 且旧值不变；
 *   无 token 的端点正常保存。
 * - 旧明文存量读回可用；迁移在主机上因 Keystore 不可用原样保留、不丢配置。
 * - buildExternalEndpointLiteral：留空保 token、新 token 替换、清配置、
 *   非法返 null。
 */
class MergeWiringExternalEndpointTest {

    private fun contextWith(vararg pairs: Pair<String, Any?>): Pair<FakeContext, FakePrefs> {
        val prefs = FakePrefs()
        for ((k, v) in pairs) prefs.values[k] = v
        return FakeContext(prefs) to prefs
    }

    @Test
    fun setExternalEndpoint_noToken_savesPlainHostPort() {
        val (ctx, prefs) = contextWith()
        assertTrue(MergeWiring.setExternalEndpoint(ctx, "127.0.0.1:9999"))
        assertEquals("127.0.0.1:9999", prefs.values[MergePrefs.KEY_EXTERNAL_ENDPOINT])
        assertEquals("127.0.0.1:9999", MergeWiring.externalEndpoint(ctx))
    }

    @Test
    fun setExternalEndpoint_withToken_returnsFalseOnHost_andKeepsOldValue() {
        val (ctx, prefs) = contextWith(MergePrefs.KEY_EXTERNAL_ENDPOINT to "127.0.0.1:9999")
        // 主机 Keystore 不可用：不写盘、返 false，旧值原样保留。
        assertFalse(MergeWiring.setExternalEndpoint(ctx, "127.0.0.1:9999|secret-token"))
        assertEquals("127.0.0.1:9999", prefs.values[MergePrefs.KEY_EXTERNAL_ENDPOINT])
    }

    @Test
    fun setExternalEndpoint_empty_clearsKey() {
        val (ctx, prefs) = contextWith(MergePrefs.KEY_EXTERNAL_ENDPOINT to "127.0.0.1:9999")
        assertTrue(MergeWiring.setExternalEndpoint(ctx, ""))
        assertFalse(prefs.values.containsKey(MergePrefs.KEY_EXTERNAL_ENDPOINT))
        assertEquals("", MergeWiring.externalEndpoint(ctx))
    }

    @Test
    fun setExternalEndpoint_invalidFormat_returnsFalseAndKeepsOldValue() {
        val (ctx, prefs) = contextWith(MergePrefs.KEY_EXTERNAL_ENDPOINT to "127.0.0.1:9999")
        assertFalse(MergeWiring.setExternalEndpoint(ctx, "not-an-endpoint"))
        assertEquals("127.0.0.1:9999", prefs.values[MergePrefs.KEY_EXTERNAL_ENDPOINT])
    }

    @Test
    fun externalEndpoint_legacyPlaintext_readable() {
        val (ctx, _) = contextWith(MergePrefs.KEY_EXTERNAL_ENDPOINT to "127.0.0.1:9999|old-plain-token")
        assertEquals("127.0.0.1:9999|old-plain-token", MergeWiring.externalEndpoint(ctx))
        assertEquals("127.0.0.1", MergeWiring.externalTarget(ctx)?.host)
        assertEquals(9999, MergeWiring.externalTarget(ctx)?.port)
        assertEquals("old-plain-token", MergeWiring.externalTarget(ctx)?.authToken)
    }

    @Test
    fun migrateLegacyExternalEndpoint_hostKeystoreUnavailable_keepsPlaintext() {
        // 主机上加密不可用：迁移 no-op，原样保留明文存量（读侧仍可用），不丢配置。
        val (ctx, prefs) = contextWith(MergePrefs.KEY_EXTERNAL_ENDPOINT to "127.0.0.1:9999|old-plain-token")
        MergeWiring.migrateLegacyExternalEndpointIfNeeded(ctx)
        assertEquals("127.0.0.1:9999|old-plain-token", prefs.values[MergePrefs.KEY_EXTERNAL_ENDPOINT])
    }

    @Test
    fun migrateLegacyExternalEndpoint_noToken_isNoop() {
        val (ctx, prefs) = contextWith(MergePrefs.KEY_EXTERNAL_ENDPOINT to "127.0.0.1:9999")
        MergeWiring.migrateLegacyExternalEndpointIfNeeded(ctx)
        assertEquals("127.0.0.1:9999", prefs.values[MergePrefs.KEY_EXTERNAL_ENDPOINT])
    }

    @Test
    fun buildExternalEndpointLiteral_blankToken_keepsPreserved() {
        assertEquals(
            "127.0.0.1:9999|old-token",
            MergeWiring.buildExternalEndpointLiteral("127.0.0.1:9999", "", "old-token"),
        )
        assertEquals(
            "127.0.0.1:9999",
            MergeWiring.buildExternalEndpointLiteral("127.0.0.1:9999", "", null),
        )
    }

    @Test
    fun buildExternalEndpointLiteral_newToken_replaces() {
        assertEquals(
            "127.0.0.1:9999|new-token",
            MergeWiring.buildExternalEndpointLiteral("127.0.0.1:9999", "new-token", "old-token"),
        )
    }

    @Test
    fun buildExternalEndpointLiteral_emptyHostAndToken_clears() {
        assertEquals("", MergeWiring.buildExternalEndpointLiteral("", "", "old-token"))
        assertEquals("", MergeWiring.buildExternalEndpointLiteral("   ", "  ", null))
    }

    @Test
    fun buildExternalEndpointLiteral_invalid_returnsNull() {
        assertNull(MergeWiring.buildExternalEndpointLiteral("not-an-endpoint", "", null))
        // 有 token 无 host：拼不出合法端点。
        assertNull(MergeWiring.buildExternalEndpointLiteral("", "new-token", null))
        assertNull(MergeWiring.buildExternalEndpointLiteral("127.0.0.1:abc", "", null))
    }
}
