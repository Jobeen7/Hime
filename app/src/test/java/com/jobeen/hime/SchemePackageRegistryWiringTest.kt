// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.manager.DeployAwaitResult
import com.jobeen.hime.data.manager.ImportOutcome
import com.jobeen.hime.data.manager.SchemeEnabled
import com.jobeen.hime.data.manager.SchemePackageImport
import com.jobeen.hime.data.manager.SchemePackageImport.PackageSource
import com.jobeen.hime.data.manager.SchemePackageImport.SchemePackageRecord
import com.jobeen.hime.data.manager.SchemePackageImport.SchemePackageRegistry
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 包登记接线（G5 P2-10 wiring）测试：编解码格式与事务传入/写回。
 * 调用方（方案页 runImport、粤语下载 runImport）本身是 Composable /
 * Android 框架代码、JVM 测不了；此处测它们共用的同一条链：
 * decode（偏好读）→ importPackageTransaction（registry + onRegistryUpdated）
 * → encode（偏好写），证明登记真的被传入且写回。
 */
class SchemePackageRegistryWiringTest {

    private fun schemaText(name: String, version: String): String =
        "schema:\n  name: $name\n  version: $version\n"

    private fun writeZip(zip: File, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(zip.outputStream()).use { out ->
            for ((name, bytes) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
    }

    @Test
    fun registryCodec_roundTrips() {
        val registry = SchemePackageRegistry(
            listOf(
                SchemePackageRecord(
                    packageName = "pkg-a",
                    version = "18.1.7",
                    schemeIds = listOf("x", "y"),
                    files = listOf("x.schema.yaml", "x.dict.yaml"),
                    source = PackageSource.URL,
                    dir = "dir-a",
                ),
                SchemePackageRecord(
                    packageName = "pkg-b",
                    version = null,
                    schemeIds = listOf("z"),
                    files = listOf("z.schema.yaml"),
                ),
            ),
        )
        val encoded = SchemePackageImport.encodeRegistry(registry)
        // #242 无头格式：一行一记录，无版本头行。
        assertEquals(
            "pkg-a\t18.1.7\tx,y\tx.schema.yaml,x.dict.yaml\turl\tdir-a\n" +
                "pkg-b\t\tz\tz.schema.yaml\tlocal\t",
            encoded,
        )
        assertEquals(registry, SchemePackageImport.decodeRegistry(encoded))
    }

    @Test
    fun registryCodec_emptyRegistry_roundTrips() {
        val encoded = SchemePackageImport.encodeRegistry(SchemePackageRegistry(emptyList()))
        assertEquals("", encoded)
        assertEquals(
            SchemePackageRegistry(emptyList()),
            SchemePackageImport.decodeRegistry(encoded),
        )
    }

    @Test
    fun registryCodec_rowsDecode() {
        // 四字段行（无来源、无目录）与五字段行照常解码。
        val decoded = SchemePackageImport.decodeRegistry(
            "old-pkg\t1.0\ta\ta.schema.yaml\n" +
                "pkg-b\t2.0\tb\tb.schema.yaml\turl",
        )
        assertEquals("old-pkg", decoded.packageForScheme("a"))
        assertEquals("", decoded.records[0].dir)
        assertEquals(PackageSource.LOCAL, decoded.records[0].source)
        assertEquals(PackageSource.URL, decoded.records[1].source)
        assertEquals("2.0", decoded.versionForFile("b.schema.yaml"))
    }

    @Test
    fun registryCodec_bareLineWithoutTabs_isDropped() {
        // 无 Tab 的裸行按行丢弃，不污染整表、好行照常解码。
        val decoded = SchemePackageImport.decodeRegistry(
            "registry-v2\npkg-a\t1.0\ta\ta.schema.yaml",
        )
        assertEquals(1, decoded.records.size)
        assertEquals("pkg-a", decoded.packageForScheme("a"))
        assertEquals(
            SchemePackageRegistry(emptyList()),
            SchemePackageImport.decodeRegistry("registry-v9"),
        )
    }

    @Test
    fun registryCodec_dirtyData_neverThrowsAndDropsBadLines() {
        assertEquals(
            SchemePackageRegistry(emptyList()),
            SchemePackageImport.decodeRegistry(null),
        )
        assertEquals(
            SchemePackageRegistry(emptyList()),
            SchemePackageImport.decodeRegistry("   \n"),
        )
        assertEquals(
            SchemePackageRegistry(emptyList()),
            SchemePackageImport.decodeRegistry("garbage-no-tabs\nshort\t1.0\n"),
        )
        // 好行保留、坏行丢弃，不抛、不半解。
        val decoded = SchemePackageImport.decodeRegistry(
            "malformed-line\npkg-a\t1.0\ta\ta.schema.yaml\n\t\t\t\n",
        )
        assertEquals(1, decoded.records.size)
        assertEquals("pkg-a", decoded.packageForScheme("a"))
    }

    /**
     * 接线核心证明：传入的登记真的进了版本门控——既有共享文件版本 1.0、
     * 新包 2.0 时覆盖落盘（空登记时未知保留现有，见
     * ImportTransactionTest.sharedUnknownVersion_keepsExisting 的对照）；
     * 成功后 onRegistryUpdated 回传含本次新记录的登记，编码再解码后
     * 与偏好写回同一口径（旧记录保留、新记录在列）。
     */
    @Test
    fun transaction_seededRegistry_gatesSharedFileAndReportsBack() {
        val root = Files.createTempDirectory("registry-wire-test").toFile()
        try {
            val roots = File(root, "dirs").apply { mkdirs() }
            val shared = File(root, "shared").apply { mkdirs() }
            val cache = File(root, "cache").apply { mkdirs() }
            val old = File(roots, "mydir").apply { mkdirs() }
            File(old, "a.schema.yaml").writeText(schemaText("A", "1.0"))
            File(old, "default.custom.yaml").writeText(
                SchemeEnabled.patchSchemaListYaml(null, listOf("a")),
            )
            File(old, "wanxiang_symbols.yaml").writeText("old symbols")
            val zip = File(root, "pkg.zip")
            writeZip(
                zip,
                listOf(
                    "c.schema.yaml" to schemaText("C", "2.0").toByteArray(),
                    "wanxiang_symbols.yaml" to "new symbols".toByteArray(),
                ),
            )
            val seeded = SchemePackageRegistry(
                listOf(
                    SchemePackageRecord(
                        packageName = "old-pkg",
                        version = "1.0",
                        schemeIds = listOf("a"),
                        files = listOf("wanxiang_symbols.yaml"),
                        source = PackageSource.LOCAL,
                        dir = "mydir",
                    ),
                ),
            )
            var reported: SchemePackageRegistry? = null
            val outcome = runBlocking {
                SchemePackageImport.importPackageTransaction(
                    zipFile = zip,
                    fallbackName = "mydir",
                    schemeDirsRoot = roots,
                    sharedDir = shared,
                    cacheDir = cache,
                    writeMirror = {},
                    setCurrentDir = {},
                    deploy = { DeployAwaitResult.COMPLETED },
                    selectSchema = {},
                    registry = seeded,
                    onRegistryUpdated = { reported = it },
                )
            }
            assertTrue(outcome is ImportOutcome.Success)
            // 传入的登记生效：2.0 > 既有 1.0，共享文件被新包覆盖。
            assertEquals("new symbols", File(old, "wanxiang_symbols.yaml").readText())
            // 成功后回传登记：旧记录保留，本次新记录在列。
            assertNotNull(reported)
            val updated = reported ?: error("onRegistryUpdated never fired")
            assertEquals(2, updated.records.size)
            val stored = SchemePackageImport.decodeRegistry(
                SchemePackageImport.encodeRegistry(updated),
            )
            val fresh = stored.records.firstOrNull { it.packageName == "mydir" }
            assertNotNull(fresh)
            val record = fresh ?: error("missing mydir record")
            assertEquals("2.0", record.version)
            assertEquals(listOf("c"), record.schemeIds)
            assertTrue("c.schema.yaml" in record.files)
            assertTrue("wanxiang_symbols.yaml" in record.files)
            assertEquals("mydir", record.dir)
            assertNull(stored.versionForFile("missing.yaml", "mydir"))
        } finally {
            root.deleteRecursively()
        }
    }
}
