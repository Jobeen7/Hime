// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.util

import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守门测试（D 批 B-C8）：zip-slip 判定共用 isPathInsideDir 后，
 * resolveDestFile 与 WanxiangUpdateManager.extractDicts 共用同一
 * 条带分隔符比较——同前缀兄弟目录（<dest>2/...）与 ../ 穿越必拦，
 * 子路径与目录本身必放行。
 */
class ZipSlipGuardTest {

    @Test
    fun isPathInsideDir_allowsChildAndSelf() {
        runWithTempDir { root ->
            val dest = File(root, "dest").apply { mkdirs() }
            val canonical = dest.canonicalPath
            assertTrue(ResourceExtractorUtil.isPathInsideDir(canonical, File(dest, "a/b.txt").canonicalFile))
            assertTrue(ResourceExtractorUtil.isPathInsideDir(canonical, dest.canonicalFile))
        }
    }

    @Test
    fun isPathInsideDir_rejectsSiblingPrefixAndTraversal() {
        runWithTempDir { root ->
            val dest = File(root, "dest").apply { mkdirs() }
            val canonical = dest.canonicalPath
            // 同前缀兄弟目录：纯前缀比较会被绕过，带分隔符比较必须拦。
            assertFalse(ResourceExtractorUtil.isPathInsideDir(canonical, File(root, "dest2/evil.txt")))
            assertFalse(ResourceExtractorUtil.isPathInsideDir(canonical, File(dest, "../evil.txt").canonicalFile))
            assertFalse(ResourceExtractorUtil.isPathInsideDir(canonical, File(root, "evil.txt")))
        }
    }

    @Test
    fun resolveDestFile_rejectsTraversal_returnsFileInside() {
        runWithTempDir { root ->
            val dest = File(root, "dest").apply { mkdirs() }
            val canonical = dest.canonicalPath
            assertNull(ResourceExtractorUtil.resolveDestFile(dest, canonical, "../evil.txt"))
            assertNull(ResourceExtractorUtil.resolveDestFile(dest, canonical, "sub/../../evil.txt"))
            assertEquals(
                File(dest, "sub/ok.txt").canonicalFile,
                ResourceExtractorUtil.resolveDestFile(dest, canonical, "sub/ok.txt"),
            )
        }
    }
}
