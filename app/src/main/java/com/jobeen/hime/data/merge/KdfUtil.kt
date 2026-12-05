// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 唯一的 PBKDF2 派生入口（G2-D4：三处 deriveKey 下限口径不一）。
 *
 * 统一口径——钳制，不拒否：iterations 钳进 [minIterations, maxIterations] 再派生。
 * 选钳制是因为现有测试已把钳制定死两处：备份下限测试（iterations=1 与下限同钥）
 * 与剪贴板同步测试（rounds=1 与下限同钥）；拒否与这两处测试冲突。
 * 拒否仍在各调用方的公开边界保留，未被放宽：[BackupGcm] 的
 * encryptWithPassword/parseHeader 事先用 validIterations 校验，越界直接返回 null；
 * 备份还原侧事先校验文件头迭代区间，越界直接抛错。也就是说，钳制只作为
 * 派生函数内的最后一道防线，公开入口的越界输入照旧被拒绝。
 *
 * 下限：默认 10_000（备份已落地的 MIN，保留）；剪贴板同步传自己的
 * 下限 100_000。上限统一 2_000_000：备份旧实现只抬下限不限上限，
 * 统一后超大迭代数也被钳住，不再有拖死派生的输入。
 */
object KdfUtil {
    const val MIN_ITERATIONS = 10_000
    const val MAX_ITERATIONS = 2_000_000
    const val KEY_BITS = 256
    const val KDF_SHA256 = "PBKDF2WithHmacSHA256"

    fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        iterations: Int,
        kdf: String = KDF_SHA256,
        minIterations: Int = MIN_ITERATIONS,
        maxIterations: Int = MAX_ITERATIONS,
    ): SecretKeySpec? {
        if (salt.isEmpty()) return null
        return try {
            val safe = iterations.coerceIn(minIterations, maxIterations)
            val spec = PBEKeySpec(password, salt, safe, KEY_BITS)
            val key = SecretKeyFactory.getInstance(kdf).generateSecret(spec).encoded
            spec.clearPassword()
            SecretKeySpec(key, "AES")
        } catch (e: Exception) {
            null
        }
    }
}
