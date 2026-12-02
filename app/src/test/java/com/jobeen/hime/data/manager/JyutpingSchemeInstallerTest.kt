// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.manager

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipOutputStream

/** F04a：粤语方案包校验 → 事务化安装 → 卸载（真包走随包资产）。 */
class JyutpingSchemeInstallerTest {

    private fun assetZip(): File {
        val candidates = listOf(
            File("src/main/assets/schemes/jyutping.zip"),
            File("app/src/main/assets/schemes/jyutping.zip"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("jyutping.zip asset missing: ${candidates.map { it.path }}")
    }

    private fun writeZip(zipFile: File, entries: Map<String, String>) {
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            for ((name, text) in entries) {
                zos.putNextEntry(java.util.zip.ZipEntry(name))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
    }

    private fun jyutpingSchema(schemaId: String = "jyutping"): String =
        "schema:\n  schema_id: $schemaId\n  name: test\n"

    @Test fun schemaIdOf() {
        assertEquals("jyutping", JyutpingSchemeInstaller.schemaIdOf(jyutpingSchema()))
        assertEquals("other", JyutpingSchemeInstaller.schemaIdOf(jyutpingSchema("other")))
        assertNull(JyutpingSchemeInstaller.schemaIdOf("name: x\n"))
        assertNull(JyutpingSchemeInstaller.schemaIdOf(""))
    }

    @Test fun verifyPackage_realAsset_ok() {
        val check = JyutpingSchemeInstaller.verifyPackage(assetZip())
        assertTrue("unexpected: $check", check is JyutpingSchemeInstaller.PackageCheck.Ok)
        val ok = check as JyutpingSchemeInstaller.PackageCheck.Ok
        assertEquals(5, ok.fileCount)
        assertEquals(9_523_520L, ok.totalBytes)
    }

    @Test fun verifyPackage_failures() {
        val dir = Files.createTempDirectory("jyutping-verify-").toFile()
        try {
            val notZip = File(dir, "bad.zip").apply { writeText("not a zip") }
            assertEquals(
                JyutpingSchemeInstaller.PackageFailure.NOT_ZIP,
                (JyutpingSchemeInstaller.verifyPackage(notZip) as JyutpingSchemeInstaller.PackageCheck.Failed).reason,
            )
            val missingDict = File(dir, "nodict.zip")
            writeZip(missingDict, mapOf("jyutping.schema.yaml" to jyutpingSchema()))
            assertEquals(
                JyutpingSchemeInstaller.PackageFailure.MISSING_DICT,
                (JyutpingSchemeInstaller.verifyPackage(missingDict) as JyutpingSchemeInstaller.PackageCheck.Failed).reason,
            )
            val wrongId = File(dir, "wrongid.zip")
            writeZip(
                wrongId,
                mapOf(
                    "jyutping.schema.yaml" to jyutpingSchema("other"),
                    "jyutping.dict.yaml" to "x",
                    "jyutping.phrase.dict.yaml" to "x",
                    "jyutping.lettered.dict.yaml" to "x",
                ),
            )
            assertEquals(
                JyutpingSchemeInstaller.PackageFailure.WRONG_SCHEMA_ID,
                (JyutpingSchemeInstaller.verifyPackage(wrongId) as JyutpingSchemeInstaller.PackageCheck.Failed).reason,
            )
            val noSchema = File(dir, "noschema.zip")
            writeZip(noSchema, mapOf("jyutping.dict.yaml" to "x"))
            assertEquals(
                JyutpingSchemeInstaller.PackageFailure.NO_SCHEMA,
                (JyutpingSchemeInstaller.verifyPackage(noSchema) as JyutpingSchemeInstaller.PackageCheck.Failed).reason,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun install_realAsset_thenUninstall() = runBlocking {
        val root = Files.createTempDirectory("jyutping-install-").toFile()
        try {
            val schemeDirsRoot = File(root, "schemes").apply { mkdirs() }
            val sharedDir = File(root, "shared").apply { mkdirs() }
            val cacheDir = File(root, "cache").apply { mkdirs() }
            var mirrored: List<String>? = null
            var currentDir: String? = null
            var selected: String? = null
            val outcome = JyutpingSchemeInstaller.install(
                zipFile = assetZip(),
                schemeDirsRoot = schemeDirsRoot,
                sharedDir = sharedDir,
                cacheDir = cacheDir,
                writeMirror = { mirrored = it },
                setCurrentDir = { currentDir = it },
                deploy = { DeployAwaitResult.COMPLETED },
                selectSchema = { selected = it },
            )
            assertTrue("unexpected: $outcome", outcome is ImportOutcome.Success)
            val success = outcome as ImportOutcome.Success
            assertEquals(listOf("jyutping"), success.newSchemaIds)
            assertEquals("jyutping", selected)
            assertEquals("jyutping", currentDir)
            assertTrue(mirrored?.contains("jyutping") == true)
            // 落盘文件齐全，且 T9 字段注入已把布局元数据写进方案文件
            val targetDir = File(schemeDirsRoot, "jyutping")
            assertTrue(File(targetDir, "jyutping.schema.yaml").isFile)
            assertTrue(File(targetDir, "jyutping.dict.yaml").isFile)
            assertTrue(File(targetDir, "jyutping.phrase.dict.yaml").isFile)
            assertTrue(File(targetDir, "jyutping.lettered.dict.yaml").isFile)
            val schemaText = File(targetDir, "jyutping.schema.yaml").readText()
            assertTrue(schemaText.contains("layout: \"Qwerty\""))
            assertTrue(schemaText.contains("candidateKind: \"PinYin\""))

            // 卸载：目录删除、已装集合去掉 id；再卸一次幂等
            val installed = setOf("wanxiang_lite", "jyutping")
            val after = JyutpingSchemeInstaller.uninstall(schemeDirsRoot, installed)
            assertEquals(setOf("wanxiang_lite"), after)
            assertFalse(File(schemeDirsRoot, "jyutping").exists())
            assertEquals(
                setOf("wanxiang_lite"),
                JyutpingSchemeInstaller.uninstall(schemeDirsRoot, setOf("wanxiang_lite", "jyutping")),
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun install_badPackage_doesNotTouchDisk() = runBlocking {
        val root = Files.createTempDirectory("jyutping-install-bad-").toFile()
        try {
            val schemeDirsRoot = File(root, "schemes").apply { mkdirs() }
            val bad = File(root, "bad.zip").apply { writeText("not a zip") }
            val outcome = JyutpingSchemeInstaller.install(
                zipFile = bad,
                schemeDirsRoot = schemeDirsRoot,
                sharedDir = File(root, "shared").apply { mkdirs() },
                cacheDir = File(root, "cache").apply { mkdirs() },
                writeMirror = { error("must not write mirror") },
                setCurrentDir = { error("must not switch dir") },
                deploy = { error("must not deploy") },
                selectSchema = { error("must not select schema") },
            )
            assertTrue(outcome is ImportOutcome.Failed)
            assertEquals(ImportFailure.NOT_ZIP, (outcome as ImportOutcome.Failed).failure)
            assertTrue(schemeDirsRoot.listFiles().isNullOrEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
