// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.base.speech.cloud.KeystoreCrypto

/**
 * 剪贴板同步口令的落盘形态（P1-1）。
 *
 * 与 [com.jobeen.hime.data.ai.AiTokenCodec] 同口径：`ClipSyncServerConfig.password`
 * 存的是**落盘形态**——空串，或 [KeystoreCrypto]（全 App 唯一 Keystore 存储，
 * AES-GCM）加密后的 `enc:v1:…` 密文，命名空间别名 `hime_clipsync`。内存形态
 * （明文）只在 [ClipSyncPrefs] 的读写边界与同步客户端的认证组装里出现，
 * 绝不进备份文件（偏好文件本身亦由备份规则排除，双保险）、日志与诊断导出。
 *
 * 旧明文存量读侧原样返回（调用方负责在下次保存时加密回写）；Keystore
 * 不可用时加密返回 null，调用方不得回退明文落盘（见 [KeystoreCrypto] 的 KDoc）。
 */
object ClipSyncPasswordCodec {

    /**
     * 内存形态（明文）→ 落盘形态：空 stays 空；已是密文原样返回
     * （幂等，不二次加密）；Keystore 不可用时返回 null——调用方
     * 不得回退明文落盘。
     */
    fun encryptForStorage(plain: String): String? {
        if (plain.isEmpty()) return ""
        if (KeystoreCrypto.isEncrypted(plain)) return plain
        return KeystoreCrypto.encrypt(KeystoreCrypto.CLIPSYNC_ALIAS, plain)
    }

    /**
     * 落盘形态 → 内存形态（明文）：空→空；旧明文（无 `enc:v1:` 前缀）
     * 原样返回（存量，调用方负责加密回写）；密文解密失败
     * （密钥丢失/损坏）返回 ""——绝不把密文当口令发出去。
     */
    fun decryptFromStorage(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!KeystoreCrypto.isEncrypted(stored)) return stored
        return KeystoreCrypto.decryptWithLegacyFallback(KeystoreCrypto.CLIPSYNC_ALIAS, stored).orEmpty()
    }

    /** 落盘值是否已加密（`enc:v1:` 前缀），与别名无关。 */
    fun isEncrypted(stored: String?): Boolean = KeystoreCrypto.isEncrypted(stored)

    /**
     * 该密文是否只在旧别名下可解（须由调用方加密回写到新别名）：
     * 已加密、新别名解不开、旧别名解得开。主机单测上 Keystore 不可用，
     * 两路都解不开，恒为 false（真值见仪器测试 SecretStoreMigrationTest）。
     */
    fun needsAliasMigration(stored: String): Boolean {
        if (!KeystoreCrypto.isEncrypted(stored)) return false
        if (KeystoreCrypto.decrypt(KeystoreCrypto.CLIPSYNC_ALIAS, stored) != null) return false
        return KeystoreCrypto.decrypt(KeystoreCrypto.LEGACY_ALIAS, stored) != null
    }
}
