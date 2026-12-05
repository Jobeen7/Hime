// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 工具栏图片缓存键（G4 P2-4）：文件改动即失效，未改动即命中。 */
class ToolbarImageCacheTest {

    @Test
    fun unchangedFileKeepsKey() {
        val file = File.createTempFile("toolbar-img", ".png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            deleteOnExit()
        }
        assertEquals(toolbarImageCacheKey(file), toolbarImageCacheKey(file))
    }

    @Test
    fun rewrittenFileChangesKey() {
        val file = File.createTempFile("toolbar-img", ".png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            deleteOnExit()
        }
        val before = toolbarImageCacheKey(file)
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        assertNotEquals(before, toolbarImageCacheKey(file))
    }

    @Test
    fun touchedFileChangesKey() {
        val file = File.createTempFile("toolbar-img", ".png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            deleteOnExit()
        }
        val before = toolbarImageCacheKey(file)
        file.setLastModified(file.lastModified() + 60_000L)
        assertNotEquals(before, toolbarImageCacheKey(file))
    }

    @Test
    fun differentPathsHaveDifferentKeys() {
        val a = File.createTempFile("toolbar-img-a", ".png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            deleteOnExit()
        }
        val b = File.createTempFile("toolbar-img-b", ".png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            deleteOnExit()
        }
        assertNotEquals(toolbarImageCacheKey(a), toolbarImageCacheKey(b))
    }

    @Test
    fun missingFileHasStableKey() {
        val file = File.createTempFile("toolbar-img", ".png").apply { delete() }
        assertEquals(toolbarImageCacheKey(file), toolbarImageCacheKey(file))
    }
}
