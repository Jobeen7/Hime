// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.base.speech.cloud.KeystoreCrypto
import com.jobeen.hime.base.speech.cloud.KeystoreStringCodec

/**
 * 剪贴板同步口令的落盘形态（P1-1）：[KeystoreStringCodec] 的薄委托，
 * 别名 `hime_clipsync`。
 *
 * `ClipSyncServerConfig.password` 存的是**落盘形态**——空串，或
 * [KeystoreCrypto]（全 App 唯一 Keystore 存储，AES-GCM）加密后的
 * `enc:v1:…` 密文。内存形态（明文）只在 [ClipSyncPrefs] 的读写边界与
 * 同步客户端的认证组装里出现，绝不进备份文件（偏好文件本身亦由备份
 * 规则排除，双保险）、日志与诊断导出。
 *
 * 旧明文存量读侧原样返回（调用方负责在下次保存时加密回写）；Keystore
 * 不可用时加密返回 null，调用方不得回退明文落盘（见 [KeystoreCrypto] 的 KDoc）。
 */
object ClipSyncPasswordCodec {

    /** 内存形态（明文）→ 落盘形态（见 [KeystoreStringCodec]）。 */
    fun encryptForStorage(plain: String): String? =
        KeystoreStringCodec.encryptForStorage(KeystoreCrypto.CLIPSYNC_ALIAS, plain)

    /** 落盘形态 → 内存形态（明文）（见 [KeystoreStringCodec]）。 */
    fun decryptFromStorage(stored: String): String =
        KeystoreStringCodec.decryptFromStorage(KeystoreCrypto.CLIPSYNC_ALIAS, stored)

    /** 落盘值是否已加密（`enc:v1:` 前缀），与别名无关。 */
    fun isEncrypted(stored: String?): Boolean = KeystoreStringCodec.isEncrypted(stored)

    /** 该密文是否只在旧别名下可解（须由调用方加密回写到新别名）。 */
    fun needsAliasMigration(stored: String): Boolean =
        KeystoreStringCodec.needsAliasMigration(KeystoreCrypto.CLIPSYNC_ALIAS, stored)
}
