// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

import java.io.InputStream

/**
 * 计数输入流：记录实际被读走的字节数（不含读到 EOF 的 -1）。
 *
 * 第六遍 w6-g2b C14 收敛：原先三份同形私有类——生产侧
 * TarBz2ExtractorUtil（进度上报）与两份测试（有界读“超限即停”
 * 的证明）——合一为此。bytesRead 用 Long（生产侧进度是 Long；
 * 两份测试的断言只做 `<` 比较，Int/Long 均可）。
 */
internal class CountingInputStream(private val delegate: InputStream) : InputStream() {
    var bytesRead = 0L
        private set

    override fun read(): Int {
        return delegate.read().also { if (it >= 0) bytesRead++ }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        return delegate.read(b, off, len).also { if (it > 0) bytesRead += it }
    }

    override fun close() = delegate.close()
}
