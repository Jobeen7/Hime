// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel.component

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 剪贴板缩略图解码判定与降采样（G4 P2-5）：只解本地小文件，倍数封顶 96px。 */
class ClipboardThumbTest {

    @Test
    fun blankAndContentUriRejected() {
        assertNull(thumbSourceFile(""))
        assertNull(thumbSourceFile("   "))
        assertNull(thumbSourceFile("content://com.example.provider/1"))
    }

    @Test
    fun missingFileRejected() {
        val file = File.createTempFile("thumb", ".png").apply { delete() }
        assertNull(thumbSourceFile(file.absolutePath))
    }

    @Test
    fun smallLocalFileAccepted() {
        val file = File.createTempFile("thumb", ".png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            deleteOnExit()
        }
        assertEquals(file.absolutePath, thumbSourceFile(file.absolutePath)?.absolutePath)
    }

    @Test
    fun oversizedFileRejected() {
        val file = File.createTempFile("thumb", ".png").apply { deleteOnExit() }
        RandomAccessFile(file, "rw").use { it.setLength(8L * 1024 * 1024 + 1) }
        assertNull(thumbSourceFile(file.absolutePath))
    }

    @Test
    fun exactly8MiBFileAccepted() {
        val file = File.createTempFile("thumb", ".png").apply { deleteOnExit() }
        RandomAccessFile(file, "rw").use { it.setLength(8L * 1024 * 1024) }
        assertNotNull(thumbSourceFile(file.absolutePath))
    }

    @Test
    fun sampleSizeCapsLongestSideAt96() {
        assertEquals(1, thumbSampleSize(96))
        assertEquals(1, thumbSampleSize(1))
        assertEquals(1, thumbSampleSize(0))
        assertEquals(2, thumbSampleSize(97))
        assertEquals(2, thumbSampleSize(192))
        // 整除边界：193/2=96 恰达标故停在 2，不翻到 4。
        assertEquals(2, thumbSampleSize(193))
        assertEquals(4, thumbSampleSize(384))
        // 整除取整：385/4=96 已达标故停在 4，389/4=97 仍超限才翻到 8。
        assertEquals(4, thumbSampleSize(385))
        assertEquals(8, thumbSampleSize(389))
    }
}
