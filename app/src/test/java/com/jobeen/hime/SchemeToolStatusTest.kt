// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeEntry
import com.jobeen.hime.data.scheme.SchemeManifestStore
import com.jobeen.hime.data.scheme.SchemeSource
import com.jobeen.hime.data.scheme.SchemeStatus
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 本地状态检查：对照清单识别改过/缺失/清单外新增；无清单按未同步处理。 */
class SchemeToolStatusTest {

    private fun manifestWith(vararg files: SchemeEntry) = SchemeManifestStore.build(
        source = SchemeSource.GitRepo("github", "o/r", "main", ""),
        commit = "c1",
        files = files.toList(),
        shaKind = "GIT_BLOB_SHA1",
    )

    @Test
    fun detect_modifiedMissingUntracked() {
        val dir = Files.createTempDirectory("status-pkg").toFile()
        try {
            File(dir, "same.yaml").writeText("same")
            File(dir, "chg.yaml").writeText("changed")
            File(dir, "extra.yaml").writeText("extra")
            val manifest = manifestWith(
                SchemeEntry("same.yaml", 4, com.jobeen.hime.data.scheme.SchemeDigest.gitBlobSha1("same".toByteArray())),
                SchemeEntry("chg.yaml", 4, com.jobeen.hime.data.scheme.SchemeDigest.gitBlobSha1("orig".toByteArray())),
                SchemeEntry("gone.yaml", 4, "sha-gone"),
            )
            val status = SchemeStatus.detect(dir, manifest)
            assertEquals(3, status.checked)
            assertEquals(listOf("chg.yaml"), status.modified)
            assertEquals(listOf("gone.yaml"), status.missing)
            assertEquals(listOf("extra.yaml"), status.untracked)
            assertTrue(status.hasChanges)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun detect_allMatch_noChanges() {
        val dir = Files.createTempDirectory("status-clean").toFile()
        try {
            File(dir, "a.yaml").writeText("a")
            val manifest = manifestWith(
                SchemeEntry("a.yaml", 1, com.jobeen.hime.data.scheme.SchemeDigest.gitBlobSha1("a".toByteArray())),
            )
            val status = SchemeStatus.detect(dir, manifest)
            assertFalse(status.hasChanges)
            assertTrue(status.modified.isEmpty())
            assertTrue(status.missing.isEmpty())
            assertTrue(status.untracked.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun detect_nullManifest_notSynced() {
        val dir = Files.createTempDirectory("status-nomanifest").toFile()
        try {
            File(dir, "a.yaml").writeText("a")
            val status = SchemeStatus.detect(dir, null)
            assertEquals(0, status.checked)
            assertFalse(status.hasChanges)
            assertTrue(status.summary().contains("未同步"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
