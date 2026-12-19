package com.jobeen.hime.secfix

import android.text.InputType
import com.jobeen.hime.engine.isToggleableRuntimeOption
import com.jobeen.hime.engine.manager.isSafeGrammarLanguage
import com.jobeen.hime.engine.rime.data.ExternalRimeDirStore
import com.jobeen.hime.engine.rime.data.userdict.UserDictManager
import com.jobeen.hime.engine.rime.data.userdict.UserDictMergeSafety
import com.jobeen.hime.engine.rime.data.userdict.WebDavSync
import com.jobeen.hime.engine.rime.data.userdict.forEachBoundedLine
import com.jobeen.hime.input.AutoPunct
import com.jobeen.hime.input.isSensitiveInputType
import com.jobeen.hime.input.keyboard.impl.isEmojiLikeText
import com.jobeen.hime.input.shouldInvalidateOnRestart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DEngineInputTest {

    @Test fun schemeRel_protectedTopLevelsRejected() {
        assertFalse(WebDavSync.isValidSchemeRel("skin_library/a.yaml"))
        assertFalse(WebDavSync.isValidSchemeRel("build/a.yaml"))
        assertFalse(WebDavSync.isValidSchemeRel("x.userdb/CURRENT"))
        assertFalse(WebDavSync.isValidSchemeRel("dir/default.custom.yaml"))
        assertFalse(WebDavSync.isValidSchemeRel(".hidden/a.yaml"))
        assertTrue(WebDavSync.isValidSchemeRel("dir/wanxiang.schema.yaml"))
    }

    @Test fun propfind_unclosedResponsesRejected() {
        assertThrows(Exception::class.java) {
            WebDavSync.checkPropfindXml("<d:response>".repeat(100))
        }
        WebDavSync.checkPropfindXml("<d:response><d:href>/a</d:href></d:response>")
    }

    @Test fun sensitiveInputTypes() {
        assertTrue(isSensitiveInputType(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(isSensitiveInputType(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(isSensitiveInputType(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL))
    }

    @Test fun restartInvalidation() {
        assertTrue(shouldInvalidateOnRestart(restarting = true, hasPrevious = true))
        assertFalse(shouldInvalidateOnRestart(restarting = true, hasPrevious = false))
        assertFalse(shouldInvalidateOnRestart(restarting = false, hasPrevious = true))
    }

    @Test fun runtimeOption_internalRejected() {
        assertFalse(isToggleableRuntimeOption("__no_personalized_learning"))
        assertFalse(isToggleableRuntimeOption("_x"))
        assertTrue(isToggleableRuntimeOption("ascii_mode"))
    }

    @Test fun grammarLanguage_traversalRejected() {
        assertFalse(isSafeGrammarLanguage("../secret"))
        assertFalse(isSafeGrammarLanguage("/abs"))
        assertTrue(isSafeGrammarLanguage("wanxiang_zh"))
    }

    @Test fun externalRoot_revokedGrantNotUsed() {
        assertFalse(ExternalRimeDirStore.shouldUseExternalRoot(true, false, true))
        assertTrue(ExternalRimeDirStore.shouldUseExternalRoot(true, true, true))
        assertTrue(ExternalRimeDirStore.shouldUseExternalRoot(false, false, true))
        assertFalse(ExternalRimeDirStore.shouldUseExternalRoot(false, false, false))
    }

    @Test fun cacheFileName_sanitized() {
        assertEquals("a.txt", UserDictManager.safeCacheFileName("../../a.txt"))
        assertNull(UserDictManager.safeCacheFileName(".."))
        assertNull(UserDictManager.safeCacheFileName(""))
    }

    @Test fun boundedLine_rejectsOverlong() {
        val f = Files.createTempFile("d", ".txt").toFile()
        try {
            f.writeText("ok\n" + "x".repeat(100))
            assertThrows(Exception::class.java) {
                forEachBoundedLine(f, maxChars = 10) { }
            }
            val lines = mutableListOf<String>()
            f.writeText("a\nb\n")
            forEachBoundedLine(f) { lines += it }
            assertEquals(listOf("a", "b"), lines)
        } finally { f.delete() }
    }

    @Test fun snapshotFile_streamingConversion() {
        val dir = Files.createTempDirectory("d").toFile()
        try {
            val input = File(dir, "in.txt").apply {
                writeText("chen yao\t陈瑶\tc=3\nni hao\t你好\t2\n")
            }
            assertTrue(WebDavSync.isSnapshotFile(input))
            val output = File(dir, "out.txt")
            WebDavSync.convertUserDbSnapshotFile(input, output)
            assertEquals(
                "陈瑶\tchen yao\t3\n你好\tni hao\t2\n",
                output.readText().replace("\r\n", "\n"),
            )
        } finally { dir.deleteRecursively() }
    }

    @Test fun backupJson_depthLimited() {
        assertThrows(Exception::class.java) {
            UserDictMergeSafety.JsonParser("[".repeat(100)).parse()
        }
    }

    @Test fun autoPunct_onlyPunctuationChanges() {
        assertTrue(AutoPunct.isPunctuationOnlyChange("你好世界", "你好，世界。"))
        assertFalse(AutoPunct.isPunctuationOnlyChange("你好世界", "你好月亮。"))
    }

    @Test fun emojiLike_validation() {
        assertTrue(isEmojiLikeText("😀"))
        assertTrue(isEmojiLikeText("🇨🇳"))
        assertFalse(isEmojiLikeText("hello"))
        assertFalse(isEmojiLikeText("你好"))
        assertFalse(isEmojiLikeText("😀".repeat(20)))
    }
}
