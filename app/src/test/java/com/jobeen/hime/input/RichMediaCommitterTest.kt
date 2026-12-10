// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.jobeen.hime.data.clipboard.sync.ClipAttachmentTransfer
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-13 富媒体剪贴板粘贴（RED 先行）：
 * 纯逻辑部分（MIME 匹配／具体化／字段门禁／暂存上限）全部 JVM 可测；
 * 真实连接 commitContent 与编辑器切换丢弃走 CI 设备验证（见报告未核实项）。
 * 虚拟连接 commitContent 恒 false 不动（见 ImeInputConnection.kt KDoc）。
 */
class RichMediaCommitterTest {

    private fun text(variation: Int): Int = InputType.TYPE_CLASS_TEXT or variation
    private fun number(variation: Int): Int = InputType.TYPE_CLASS_NUMBER or variation

    // ---- ClipMediaMime.matches ----

    @Test
    fun matchesExactMime() {
        assertTrue(ClipMediaMime.matches("image/png", "image/png"))
        assertFalse(ClipMediaMime.matches("image/png", "image/jpeg"))
    }

    @Test
    fun matchesWildcardDeclared() {
        assertTrue(ClipMediaMime.matches("image/*", "image/png"))
        assertFalse(ClipMediaMime.matches("image/*", "video/mp4"))
        assertTrue(ClipMediaMime.matches("*/*", "video/mp4"))
    }

    @Test
    fun matchesBidirectionalWildcard() {
        // 声明是具体值、剪贴只给了通配时也算匹配（续修口径：双向通配）。
        assertTrue(ClipMediaMime.matches("image/png", "image/*"))
        assertFalse(ClipMediaMime.matches("image/png", "video/*"))
    }

    @Test
    fun matchesNormalizesJpgAndCase() {
        assertTrue(ClipMediaMime.matches("image/jpeg", "image/jpg"))
        assertTrue(ClipMediaMime.matches("IMAGE/PNG", "image/png"))
        assertFalse(ClipMediaMime.matches("", "image/png"))
        assertFalse(ClipMediaMime.matches("image/png", ""))
    }

    @Test
    fun isRichMediaOnlyImageVideoAudio() {
        assertTrue(ClipMediaMime.isRichMedia("image/png"))
        assertTrue(ClipMediaMime.isRichMedia("video/mp4"))
        assertTrue(ClipMediaMime.isRichMedia("audio/mpeg"))
        assertFalse(ClipMediaMime.isRichMedia("text/plain"))
        assertFalse(ClipMediaMime.isRichMedia("application/pdf"))
        assertFalse(ClipMediaMime.isRichMedia(null))
    }

    // ---- resolveConcreteMime ----

    @Test
    fun resolveConcreteMimePrefersDeclaredConcrete() {
        assertEquals("image/png", ClipMediaMime.resolveConcreteMime("image/png", "image/jpeg"))
    }

    @Test
    fun resolveConcreteMimeFallsBackToResolverThenCategory() {
        assertEquals("image/jpeg", ClipMediaMime.resolveConcreteMime("image/*", "image/jpeg"))
        assertEquals("image/png", ClipMediaMime.resolveConcreteMime("image/*", null))
        assertEquals("video/mp4", ClipMediaMime.resolveConcreteMime("video/*", null))
        assertEquals("audio/mpeg", ClipMediaMime.resolveConcreteMime("audio/*", null))
        assertNull(ClipMediaMime.resolveConcreteMime(null, null))
        assertNull(ClipMediaMime.resolveConcreteMime(null, "text/plain"))
    }

    // ---- mimeForEntry ----

    @Test
    fun mimeForEntryInfersFromExtension() {
        assertEquals("image/jpeg", ClipMediaMime.mimeForEntry("IMAGE", "/x/photo.jpg"))
        assertEquals("image/png", ClipMediaMime.mimeForEntry("IMAGE", "/x/shot.PNG"))
        assertEquals("image/gif", ClipMediaMime.mimeForEntry("IMAGE", "/x/a.gif"))
        assertEquals("video/mp4", ClipMediaMime.mimeForEntry("FILE", "/x/clip.mp4"))
        assertEquals("application/pdf", ClipMediaMime.mimeForEntry("FILE", "/x/doc.pdf"))
        assertNull(ClipMediaMime.mimeForEntry("TEXT", "/x/note.txt"))
        assertNull(ClipMediaMime.mimeForEntry("IMAGE", ""))
        assertNull(ClipMediaMime.mimeForEntry("IMAGE", "content://other/app/photo"))
    }

    // ---- RichMediaGate ----

    private fun allowedGate(
        inputType: Int = text(InputType.TYPE_TEXT_VARIATION_NORMAL),
        imeOptions: Int = 0,
        bridgeActive: Boolean = false,
        entryKind: String = "IMAGE",
        declared: Array<String>? = arrayOf("image/*"),
        entryMime: String? = "image/png",
    ) = RichMediaGate.allowsRichCommit(inputType, imeOptions, bridgeActive, entryKind, declared, entryMime)

    @Test
    fun gateAllowsPlainTextFieldWithMatchingDeclaration() {
        assertTrue(allowedGate())
    }

    @Test
    fun gateRefusesBridgeMode() {
        assertFalse(allowedGate(bridgeActive = true))
    }

    @Test
    fun gateRefusesPasswordNumericEmailUriFields() {
        assertFalse(allowedGate(inputType = text(InputType.TYPE_TEXT_VARIATION_PASSWORD)))
        assertFalse(allowedGate(inputType = text(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)))
        assertFalse(allowedGate(inputType = number(InputType.TYPE_NUMBER_VARIATION_NORMAL)))
        assertFalse(allowedGate(inputType = text(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)))
        assertFalse(allowedGate(inputType = text(InputType.TYPE_TEXT_VARIATION_URI)))
        assertFalse(
            allowedGate(
                inputType = text(InputType.TYPE_TEXT_VARIATION_NORMAL),
                imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
            ),
        )
    }

    @Test
    fun gateRefusesUndeclaredOrMismatchedMime() {
        // 编辑器未声明 contentMimeTypes 时不走 commitContent（只走既有回落）。
        assertFalse(allowedGate(declared = null))
        assertFalse(allowedGate(declared = emptyArray()))
        assertFalse(allowedGate(declared = arrayOf("video/*")))
        assertFalse(allowedGate(entryMime = "text/plain"))
        assertFalse(allowedGate(entryMime = null))
        assertFalse(allowedGate(entryKind = "TEXT", entryMime = "image/png"))
    }

    @Test
    fun gateAllowsFileEntryWithMatchingDeclaration() {
        assertTrue(
            allowedGate(entryKind = "FILE", declared = arrayOf("application/pdf"), entryMime = "application/pdf"),
        )
    }

    @Test
    fun gateRefusesNonContentScheme() {
        assertFalse(RichMediaGate.isContentScheme("file:///x/a.png"))
        assertFalse(RichMediaGate.isContentScheme("/x/a.png"))
        assertFalse(RichMediaGate.isContentScheme(""))
        assertTrue(RichMediaGate.isContentScheme("content://com.example/p/1"))
    }

    // ---- RichMediaStaging（纯文件 IO，JVM 可测） ----

    @Test
    fun stagingRejectsOversizeAndLeavesNoFile() {
        val dir = kotlin.io.path.createTempDirectory(prefix = "rich-paste-test").toFile()
        try {
            val big = ByteArrayInputStream(ByteArray((RichMediaStaging.MAX_MEDIA_BYTES + 1).toInt()))
            assertNull(RichMediaStaging.stage(big, "image/png", dir))
            assertEquals(0, RichMediaStaging.stagingDir(dir).listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stagingRejectsEmptyStreamAndLeavesNoFile() {
        val dir = kotlin.io.path.createTempDirectory(prefix = "rich-paste-test").toFile()
        try {
            assertNull(RichMediaStaging.stage(ByteArrayInputStream(ByteArray(0)), "image/png", dir))
            assertEquals(0, RichMediaStaging.stagingDir(dir).listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stagingKeepsOnlyThreeRecentFiles() {
        val dir = kotlin.io.path.createTempDirectory(prefix = "rich-paste-test").toFile()
        try {
            repeat(5) {
                val staged = RichMediaStaging.stage(
                    ByteArrayInputStream("x".toByteArray()), "image/png", dir,
                )
                assertTrue(staged != null && staged!!.isFile)
                Thread.sleep(2)
            }
            assertEquals(RichMediaStaging.KEEP_RECENT_FILES, RichMediaStaging.stagingDir(dir).listFiles()?.size ?: 0)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun stagingKeepsExtensionForMime() {
        val dir = kotlin.io.path.createTempDirectory(prefix = "rich-paste-test").toFile()
        try {
            val staged = RichMediaStaging.stage(
                ByteArrayInputStream("x".toByteArray()), "image/jpeg", dir,
            )
            assertTrue(staged != null && staged!!.name.endsWith(".jpg"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- SF-13：暂存源文件只认剪贴板附件目录（canonical 路径校验） ----

    @Test
    fun stageSourceInsideAttachmentDirIsAllowed() {
        val cache = kotlin.io.path.createTempDirectory(prefix = "rich-src-test").toFile()
        try {
            val dir = ClipAttachmentTransfer.attachmentDir(cache).apply { mkdirs() }
            val file = File(dir, "abc123.png").apply { writeText("x") }
            assertTrue(ClipAttachmentTransfer.isInsideAttachmentDir(cache, file))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun stageSourceOutsideAttachmentDirIsRejected() {
        val cache = kotlin.io.path.createTempDirectory(prefix = "rich-src-test").toFile()
        try {
            val db = File(cache, "databases").apply { mkdirs() }
            val file = File(db, "secret.db").apply { writeText("x") }
            assertFalse(ClipAttachmentTransfer.isInsideAttachmentDir(cache, file))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun stageSourceTraversalResolvesBeforeCheck() {
        // `..` 经 canonical 化后判定：绕出去的拒收，绕回来仍在目录内的放行。
        val cache = kotlin.io.path.createTempDirectory(prefix = "rich-src-test").toFile()
        try {
            val dir = ClipAttachmentTransfer.attachmentDir(cache).apply { mkdirs() }
            val escaped = File(dir, "../secret.db")
            assertFalse(ClipAttachmentTransfer.isInsideAttachmentDir(cache, escaped))
            val backInside = File(File(cache, "other").apply { mkdirs() }, "../shared/clipboard_sync/a.png")
            assertTrue(ClipAttachmentTransfer.isInsideAttachmentDir(cache, backInside))
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun stageSourceSiblingPrefixDirIsRejected() {
        // 同名前缀目录（clipboard_sync_evil）不是附件目录：分隔符卡边界。
        val cache = kotlin.io.path.createTempDirectory(prefix = "rich-src-test").toFile()
        try {
            val evil = File(cache, "shared/clipboard_sync_evil").apply { mkdirs() }
            val file = File(evil, "a.png").apply { writeText("x") }
            assertFalse(ClipAttachmentTransfer.isInsideAttachmentDir(cache, file))
        } finally {
            cache.deleteRecursively()
        }
    }
}
