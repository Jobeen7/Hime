// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeEntry
import com.jobeen.hime.data.scheme.SchemeManifestStore
import com.jobeen.hime.data.scheme.SchemeSource
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同步清单 .hime-scheme.json：读写往返、损坏/缺失/未知版本按未安装处理、原子写无残留。 */
class SchemeToolManifestTest {

    private fun manifest() = SchemeManifestStore.build(
        source = SchemeSource.GitRepo("github", "owner/repo", "main", ""),
        commit = "abc1234",
        files = listOf(SchemeEntry("a.yaml", 10, "sha-a"), SchemeEntry("b.yaml", 20, "sha-b")),
        shaKind = "GIT_BLOB_SHA1",
    )

    @Test
    fun writeRead_roundtrip() {
        val dir = Files.createTempDirectory("manifest-ok").toFile()
        try {
            assertTrue(SchemeManifestStore.write(dir, manifest()))
            val read = SchemeManifestStore.read(dir)
            assertEquals("abc1234", read?.lastCommit)
            assertEquals("git:github/owner/repo@main", read?.source)
            assertEquals(2, read?.files?.size)
            assertEquals("a.yaml", read?.files?.first()?.path)
            assertEquals("GIT_BLOB_SHA1", read?.shaKind)
            assertFalse(File(dir, ".hime-scheme.json.tmp").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun read_missingFile_null() {
        val dir = Files.createTempDirectory("manifest-missing").toFile()
        try {
            assertNull(SchemeManifestStore.read(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun read_corruptJson_null() {
        val dir = Files.createTempDirectory("manifest-corrupt").toFile()
        try {
            File(dir, SchemeManifestStore.FILE_NAME).writeText("{not json")
            assertNull(SchemeManifestStore.read(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun read_unknownVersion_null() {
        val dir = Files.createTempDirectory("manifest-version").toFile()
        try {
            File(dir, SchemeManifestStore.FILE_NAME).writeText(
                """{"version":99,"source":"github","shaKind":"GIT_BLOB_SHA1","lastCommit":null,"updatedAt":0,"files":[]}""",
            )
            assertNull(SchemeManifestStore.read(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun build_releaseSource_manifestSourceString() {
        val m = SchemeManifestStore.build(
            source = SchemeSource.ReleaseAsset("github", "o/r", "v1", "pkg.zip", "https://example.invalid/p.zip"),
            commit = null,
            files = emptyList(),
            shaKind = "SHA256",
        )
        assertEquals("release:o/r@v1", m.source)
        assertEquals("SHA256", m.shaKind)
    }
}
