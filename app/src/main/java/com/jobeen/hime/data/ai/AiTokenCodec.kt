// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.base.speech.cloud.KeystoreCrypto

/**
 * AI 服务商 token 的落盘形态（2.4）。
 *
 * `AIProvider.apiToken` 存的是**落盘形态**：空串，或
 * [KeystoreCrypto]（全 App 唯一 Keystore 存储，AES-GCM）加密后的
 * `enc:v1:…` 密文，命名空间别名 `hime_ai`。内存形态（明文）只在
 * [AiRepository] 的读写边界与 [AiChatClient] 的请求构造里出现，绝不进
 * 备份文件（导出侧仍由 [AiBackupCodec] 清空）、日志与诊断导出。
 *
 * 旧单别名密文（别名 `hime_secret_store`，G2-D5 前的写法）读侧经
 * [KeystoreCrypto.decryptWithLegacyFallback] 回退可读，[AiRepository]
 * 首次访问时加密回写到新别名；本文件不写回。
 */
object AiTokenCodec {

    /**
     * 内存形态（明文）→ 落盘形态：空 stays 空；已是密文原样返回
     * （幂等，不二次加密）；Keystore 不可用时返回 null——调用方
     * 不得回退明文落盘（见 [KeystoreCrypto] 的 KDoc）。
     */
    fun encryptForStorage(plain: String): String? {
        if (plain.isEmpty()) return ""
        if (KeystoreCrypto.isEncrypted(plain)) return plain
        return KeystoreCrypto.encrypt(KeystoreCrypto.AI_ALIAS, plain)
    }

    /**
     * 落盘形态 → 内存形态（明文）：空→空；旧明文（无 `enc:v1:` 前缀）
     * 原样返回（v20 前的存量，调用方负责加密回写）；密文解密失败
     * （密钥丢失/损坏）返回 ""——绝不把密文当 token 发出去。
     */
    fun decryptFromStorage(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!KeystoreCrypto.isEncrypted(stored)) return stored
        return KeystoreCrypto.decryptWithLegacyFallback(KeystoreCrypto.AI_ALIAS, stored).orEmpty()
    }

    /** 落盘值是否已加密（`enc:v1:` 前缀），与别名无关。 */
    fun isEncrypted(stored: String?): Boolean = KeystoreCrypto.isEncrypted(stored)

    /**
     * 该密文是否只在旧别名下可解（须由 [AiRepository] 加密回写到新别名）：
     * 已加密、新别名解不开、旧别名解得开。主机单测上 Keystore 不可用，
     * 两路都解不开，恒为 false（真值见仪器测试 SecretStoreMigrationTest）。
     */
    fun needsAliasMigration(stored: String): Boolean {
        if (!KeystoreCrypto.isEncrypted(stored)) return false
        if (KeystoreCrypto.decrypt(KeystoreCrypto.AI_ALIAS, stored) != null) return false
        return KeystoreCrypto.decrypt(KeystoreCrypto.LEGACY_ALIAS, stored) != null
    }
}
