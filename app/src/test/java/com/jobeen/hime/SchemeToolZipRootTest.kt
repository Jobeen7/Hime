// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeZipRoot
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** zip/目录根检查：方案根判定、最多 3 层搜索、canonical 路径守卫。 */
class SchemeToolZipRootTest {

    private fun pkg(dir: File) {
        File(dir, "default.yaml").writeText("schema_list:\n  - schema: a\n")
        File(dir, "a.schema.yaml").writeText("schema:\n  schema_id: a\n")
    }

    @Test
    fun isSchemeRoot_needsDefaultYamlAndSchema() {
        val root = Files.createTempDirectory("ziproot").toFile()
        try {
            val ok = File(root, "ok").apply { mkdirs() }
            pkg(ok)
            assertTrue(SchemeZipRoot.isSchemeRoot(ok))
            val noDefault = File(root, "nodefault").apply { mkdirs() }
            File(noDefault, "a.schema.yaml").writeText("schema:\n  schema_id: a\n")
            assertEquals(false, SchemeZipRoot.isSchemeRoot(noDefault))
            val noSchema = File(root, "noschema").apply { mkdirs() }
            File(noSchema, "default.yaml").writeText("schema_list: []\n")
            assertEquals(false, SchemeZipRoot.isSchemeRoot(noSchema))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun findSchemeRoot_searchesUpToThreeLevelsShallowestWins() {
        val root = Files.createTempDirectory("ziproot-find").toFile()
        try {
            val deep = File(root, "l1/l2/l3").apply { mkdirs() }
            pkg(deep)
            val shallow = File(root, "l1/l2").apply { mkdirs() }
            // 最浅命中优先：l1/l2 本身不是根（无 default.yaml），l1/l2/l3 是根。
            assertEquals(deep.canonicalFile, SchemeZipRoot.findSchemeRoot(root))
            pkg(shallow)
            assertEquals(shallow.canonicalFile, SchemeZipRoot.findSchemeRoot(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun findSchemeRoot_deeperThanThreeNotFound() {
        val root = Files.createTempDirectory("ziproot-deep").toFile()
        try {
            val deep = File(root, "l1/l2/l3/l4").apply { mkdirs() }
            pkg(deep)
            assertNull(SchemeZipRoot.findSchemeRoot(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun safeTarget_acceptsInsideRejectsTraversal() {
        val root = Files.createTempDirectory("ziproot-safe").toFile()
        try {
            assertEquals(
                File(root, "a/b.yaml").canonicalFile,
                SchemeZipRoot.safeTarget(root, "a/b.yaml"),
            )
            assertNull(SchemeZipRoot.safeTarget(root, "../escape.yaml"))
            assertNull(SchemeZipRoot.safeTarget(root, "a/../../escape.yaml"))
            assertNull(SchemeZipRoot.safeTarget(root, "/etc/passwd"))
        } finally {
            root.deleteRecursively()
        }
    }
}
