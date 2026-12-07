// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.KeystoreCrypto
import com.jobeen.hime.base.speech.cloud.KeystoreStringCodec

/**
 * 外部引擎端点 token 的落盘形态（G7-P1-1）：[KeystoreStringCodec] 的薄委托，
 * 别名 `hime_external`（第七处收敛，与 AiTokenCodec／ClipSyncPasswordCodec 同口径）。
 *
 * 偏好里存的是**落盘形态**：空串，或 `host:port`（无 token），或
 * `host:port|enc:v1:…`（token 经 [KeystoreCrypto] AES-GCM 加密，`|` 不在
 * Base64 字母表内，密文含 `:` 不含 `|`，可安全拼在 `|` 后）。内存形态
 * （`host:port|token` 明文）只在 [MergeWiring] 的读写边界与设置页出现，
 * 绝不进备份文件（偏好文件本身亦由备份规则排除，双保险）、日志与诊断导出。
 *
 * 旧明文存量读侧原样返回（调用方负责在设置页进入时加密回写，见
 * [MergeWiring.migrateLegacyExternalEndpointIfNeeded]）；Keystore
 * 不可用时加密返回 null，调用方不得回退明文落盘（见 [KeystoreCrypto] 的 KDoc）。
 */
object ExternalEndpointCodec {

    /** 内存形态（明文 token）→ 落盘形态（见 [KeystoreStringCodec]）。 */
    fun encryptForStorage(plain: String): String? =
        KeystoreStringCodec.encryptForStorage(KeystoreCrypto.EXTERNAL_ALIAS, plain)

    /** 落盘形态 → 内存形态（明文 token）（见 [KeystoreStringCodec]）。 */
    fun decryptFromStorage(stored: String): String =
        KeystoreStringCodec.decryptFromStorage(KeystoreCrypto.EXTERNAL_ALIAS, stored)

    /** 落盘值是否已加密（`enc:v1:` 前缀），与别名无关。 */
    fun isEncrypted(stored: String?): Boolean = KeystoreStringCodec.isEncrypted(stored)

    /** 该密文是否只在旧别名下可解（须由调用方加密回写到新别名）。 */
    fun needsAliasMigration(stored: String): Boolean =
        KeystoreStringCodec.needsAliasMigration(KeystoreCrypto.EXTERNAL_ALIAS, stored)

    /**
     * 端点字面量（内存形态）→ 落盘形态：空→空；非法格式→null（不保存）；
     * 无 token→原样 `host:port`；有 token→`host:port|enc:v1:…`，加密
     * 返 null 时整个返回 null（Keystore 不可用→不保存）。
     */
    fun encodeStored(plainLiteral: String): String? {
        val literal = plainLiteral.trim()
        if (literal.isEmpty()) return ""
        val target = EngineLink.parseTarget(literal) ?: return null
        val hostPort = "${target.host}:${target.port}"
        val token = target.authToken ?: return hostPort
        val encrypted = encryptForStorage(token) ?: return null
        return "$hostPort|$encrypted"
    }

    /**
     * 落盘形态 → 端点字面量（内存形态）：空→空；无 `|`→原样；`|` 后是
     * `enc:v1:`→解密，失败返 `host:port`（去 token 位，绝不把密文当
     * token 发出去）；`|` 后是明文存量→原样返回（读侧兼容）。
     */
    fun decodeStored(stored: String): String {
        val s = stored.trim()
        if (s.isEmpty() || '|' !in s) return s
        val idx = s.indexOf('|')
        val hostPort = s.substring(0, idx)
        val tokenPart = s.substring(idx + 1)
        if (tokenPart.isEmpty()) return hostPort
        if (!isEncrypted(tokenPart)) return s
        val plain = decryptFromStorage(tokenPart)
        return if (plain.isEmpty()) hostPort else "$hostPort|$plain"
    }
}
