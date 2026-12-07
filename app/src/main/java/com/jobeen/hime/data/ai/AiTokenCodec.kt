// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.base.speech.cloud.KeystoreCrypto
import com.jobeen.hime.base.speech.cloud.KeystoreStringCodec

/**
 * AI 服务商 token 的落盘形态（2.4）：[KeystoreStringCodec] 的薄委托，
 * 别名 `hime_ai`。
 *
 * `AIProvider.apiToken` 存的是**落盘形态**：空串，或
 * [KeystoreCrypto]（全 App 唯一 Keystore 存储，AES-GCM）加密后的
 * `enc:v1:…` 密文。内存形态（明文）只在 [AiRepository] 的读写边界与
 * [AiChatClient] 的请求构造里出现，绝不进备份文件（导出侧仍由
 * [AiBackupCodec] 清空）、日志与诊断导出。
 *
 * 旧单别名密文（别名 `hime_secret_store`，G2-D5 前的写法）读侧经
 * 回退可读，[AiRepository] 首次访问时加密回写到新别名；本文件不写回。
 */
object AiTokenCodec {

    /** 内存形态（明文）→ 落盘形态（见 [KeystoreStringCodec]）。 */
    fun encryptForStorage(plain: String): String? =
        KeystoreStringCodec.encryptForStorage(KeystoreCrypto.AI_ALIAS, plain)

    /** 落盘形态 → 内存形态（明文）（见 [KeystoreStringCodec]）。 */
    fun decryptFromStorage(stored: String): String =
        KeystoreStringCodec.decryptFromStorage(KeystoreCrypto.AI_ALIAS, stored)

    /** 落盘值是否已加密（`enc:v1:` 前缀），与别名无关。 */
    fun isEncrypted(stored: String?): Boolean = KeystoreStringCodec.isEncrypted(stored)

    /** 该密文是否只在旧别名下可解（须由 [AiRepository] 加密回写到新别名）。 */
    fun needsAliasMigration(stored: String): Boolean =
        KeystoreStringCodec.needsAliasMigration(KeystoreCrypto.AI_ALIAS, stored)
}
