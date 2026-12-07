// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.cloud

/**
 * 字符串落盘形态的唯一编解码（G2-N-P2-A：六处同形收敛于此）。
 *
 * 各调用方存的都是**落盘形态**：空串，或 [KeystoreCrypto]（全 App 唯一
 * Keystore 存储，AES-GCM）加密后的 `enc:v1:…` 密文。六处唯一的变量是
 * 命名空间别名，故以 alias 为参数；内存形态（明文）只在各调用方的
 * 读写边界出现，绝不进备份文件、日志与诊断导出。
 *
 * 旧单别名密文（别名 `hime_secret_store`，G2-D5 前的写法）读侧经
 * [KeystoreCrypto.decryptWithLegacyFallback] 回退可读，调用方首次
 * 访问时加密回写到新别名；本文件不写回。
 */
object KeystoreStringCodec {

    /**
     * 内存形态（明文）→ 落盘形态：空 stays 空；已是密文原样返回
     * （幂等，不二次加密）；Keystore 不可用时返回 null——调用方
     * 不得回退明文落盘（见 [KeystoreCrypto] 的 KDoc）。
     */
    fun encryptForStorage(alias: String, plain: String): String? {
        if (plain.isEmpty()) return ""
        if (KeystoreCrypto.isEncrypted(plain)) return plain
        return KeystoreCrypto.encrypt(alias, plain)
    }

    /**
     * 落盘形态 → 内存形态（明文）：空→空；旧明文（无 `enc:v1:` 前缀）
     * 原样返回（存量，调用方负责加密回写）；密文解密失败
     * （密钥丢失/损坏）返回 ""——绝不把密文当口令／token 发出去。
     */
    fun decryptFromStorage(alias: String, stored: String): String {
        if (stored.isEmpty()) return ""
        if (!KeystoreCrypto.isEncrypted(stored)) return stored
        return KeystoreCrypto.decryptWithLegacyFallback(alias, stored).orEmpty()
    }

    /** 落盘值是否已加密（`enc:v1:` 前缀），与别名无关。 */
    fun isEncrypted(stored: String?): Boolean = KeystoreCrypto.isEncrypted(stored)

    /**
     * 该密文是否只在旧别名下可解（须由调用方加密回写到新别名）：
     * 已加密、新别名解不开、旧别名解得开。主机单测上 Keystore 不可用，
     * 两路都解不开，恒为 false（真值见仪器测试 SecretStoreMigrationTest）。
     */
    fun needsAliasMigration(alias: String, stored: String): Boolean {
        if (!KeystoreCrypto.isEncrypted(stored)) return false
        if (KeystoreCrypto.decrypt(alias, stored) != null) return false
        return KeystoreCrypto.decrypt(KeystoreCrypto.LEGACY_ALIAS, stored) != null
    }
}
