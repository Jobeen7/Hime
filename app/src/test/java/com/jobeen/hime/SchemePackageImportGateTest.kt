// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.manager.DeployAwaitResult
import com.jobeen.hime.data.manager.ImportOutcome
import com.jobeen.hime.data.manager.SchemePackageImport
import com.jobeen.hime.data.manager.SchemePackageImport.SchemePackageRecord
import com.jobeen.hime.data.manager.SchemePackageImport.SchemePackageRegistry
import com.jobeen.hime.data.manager.determineDirName
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2-10：执行路径版本门控已死（旧行为：登记恒空 + force=true，
 * 旧版包静默降级共享文件）。本文件在事务级验证：默认导入走门控、
 * 传真实登记时新版覆盖旧版、成功后回传更新登记供调用方持久化。
 */
class SchemePackageImportGateTest {

    private fun zipWith(root: File, entries: Map<String, String>): File {
        val zip = File(root, "pkg.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            entries.forEach { (name, content) ->
                out.putNextEntry(ZipEntry(name))
                out.write(content.toByteArray(Charsets.UTF_8))
                out.closeEntry()
            }
        }
        return zip
    }

    private fun schemaYaml(version: String) =
        "schema:\n  name: A\n  version: $version\n"

    private data class Fixture(
        val root: File,
        val schemeDirsRoot: File,
        val sharedDir: File,
        val cacheDir: File,
        val targetDir: File,
    )

    private fun fixture(): Fixture {
        val root = Files.createTempDirectory("scheme-import-gate-test").toFile()
        val schemeDirsRoot = File(root, "dirs").apply { mkdirs() }
        val sharedDir = File(root, "shared").apply { mkdirs() }
        val cacheDir = File(root, "cache").apply { mkdirs() }
        val dirName = determineDirName(null, "test-pkg")
        val targetDir = File(schemeDirsRoot, dirName).apply { mkdirs() }
        return Fixture(root, schemeDirsRoot, sharedDir, cacheDir, targetDir)
    }

    private fun importPkg(
        f: Fixture,
        zip: File,
        registry: SchemePackageRegistry = SchemePackageRegistry(emptyList()),
        forceSharedOverwrite: Boolean = false,
        onRegistryUpdated: ((SchemePackageRegistry) -> Unit)? = null,
    ): ImportOutcome = runBlocking {
        SchemePackageImport.importPackageTransaction(
            zipFile = zip,
            fallbackName = "test-pkg",
            schemeDirsRoot = f.schemeDirsRoot,
            sharedDir = f.sharedDir,
            cacheDir = f.cacheDir,
            writeMirror = {},
            setCurrentDir = {},
            deploy = { DeployAwaitResult.COMPLETED },
            selectSchema = {},
            registry = registry,
            forceSharedOverwrite = forceSharedOverwrite,
            onRegistryUpdated = onRegistryUpdated,
        )
    }

    @Test
    fun transaction_defaultKeepsExistingSharedFileWhenVersionUnknown() {
        val f = fixture()
        try {
            File(f.targetDir, "wanxiang_algebra.yaml").writeText("OLD")
            val zip = zipWith(
                f.root,
                mapOf(
                    "a.schema.yaml" to schemaYaml("1.0"),
                    "wanxiang_algebra.yaml" to "NEW",
                ),
            )
            var updated: SchemePackageRegistry? = null
            val outcome = importPkg(f, zip, onRegistryUpdated = { updated = it })
            assertTrue(outcome is ImportOutcome.Success)
            // 门控生效：版本未知，保留现有，不被旧版/新版包静默覆盖。
            assertEquals(
                "OLD",
                File(f.targetDir, "wanxiang_algebra.yaml").readText(),
            )
            // 成功后回传登记：含本次记录，files 覆盖落盘文件。
            val record = updated!!.records.single()
            assertEquals("test-pkg", record.packageName)
            assertEquals("1.0", record.version)
            assertEquals(listOf("a"), record.schemeIds)
            assertTrue("a.schema.yaml" in record.files)
        } finally {
            f.root.deleteRecursively()
        }
    }

    @Test
    fun transaction_newerPackageOverwritesWithRealRegistry() {
        val f = fixture()
        try {
            File(f.targetDir, "wanxiang_algebra.yaml").writeText("OLD")
            val registry = SchemePackageRegistry(
                listOf(
                    SchemePackageRecord(
                        packageName = "old",
                        version = "1.0",
                        schemeIds = listOf("a"),
                        files = listOf("wanxiang_algebra.yaml"),
                        dir = determineDirName(null, "test-pkg"),
                    ),
                ),
            )
            val zip = zipWith(
                f.root,
                mapOf(
                    "a.schema.yaml" to schemaYaml("2.0"),
                    "wanxiang_algebra.yaml" to "NEW",
                ),
            )
            val outcome = importPkg(f, zip, registry = registry)
            assertTrue(outcome is ImportOutcome.Success)
            assertEquals(
                "NEW",
                File(f.targetDir, "wanxiang_algebra.yaml").readText(),
            )
        } finally {
            f.root.deleteRecursively()
        }
    }

    @Test
    fun transaction_olderPackageKeepsExistingWithRealRegistry() {
        val f = fixture()
        try {
            File(f.targetDir, "wanxiang_algebra.yaml").writeText("OLD")
            val registry = SchemePackageRegistry(
                listOf(
                    SchemePackageRecord(
                        packageName = "old",
                        version = "2.0",
                        schemeIds = listOf("a"),
                        files = listOf("wanxiang_algebra.yaml"),
                        dir = determineDirName(null, "test-pkg"),
                    ),
                ),
            )
            val zip = zipWith(
                f.root,
                mapOf(
                    "a.schema.yaml" to schemaYaml("1.0"),
                    "wanxiang_algebra.yaml" to "DOWNGRADE",
                ),
            )
            val outcome = importPkg(f, zip, registry = registry)
            assertTrue(outcome is ImportOutcome.Success)
            // 旧版包不得静默降级已装共享文件。
            assertEquals(
                "OLD",
                File(f.targetDir, "wanxiang_algebra.yaml").readText(),
            )
        } finally {
            f.root.deleteRecursively()
        }
    }
}
