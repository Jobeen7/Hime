// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.util

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** 限长读流：超限返回 null 并立即停，不无界排空。全仓唯一实现
 * （zip 条目与普通流共用，Q1 收敛）。 */
fun InputStream.readCappedOrNull(limit: Long): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0L
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        if (total > limit) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** 限长读 zip 条目：超限返回 null。 */
fun ZipInputStream.readCapped(limit: Int): ByteArray? =
    readCappedOrNull(limit.toLong())
