// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.util

import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** 限长读 zip 条目：超限返回 null 并立即停，不无界排空。全仓唯一实现。 */
fun ZipInputStream.readCapped(limit: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        if (total > limit) return null
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
