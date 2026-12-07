// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import io.github.yinvoker.foxlet.ExternalModel
import io.github.yinvoker.foxlet.LanguagePair
import io.github.yinvoker.foxlet.LocalModel
import io.github.yinvoker.foxlet.ModelFiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * 哑模型（只供假客户端断言路由，不读文件）：`LocalModel` 是 sealed
 * 接口，测试模块不可自造实现，改用公开的 [ExternalModel]。
 * 放文件顶层：嵌套的假后端类调不到外层成员函数。
 */
private fun dummyLocalModel(source: String, target: String): LocalModel {
    val dummy = File("dummy-model.bin")
    val files = ModelFiles(dummy, dummy, dummy, dummy, source, emptyMap(), null)
    return ExternalModel(LanguagePair(source, target), files)
}

/** F12b：门控、注册表、路由、包管理状态机、Foxlet 引擎（假引擎替真引擎测流程）。 */
class FoxletOfflineTest {

    // ── 门控 ────────────────────────────────────────────────────

    @Test
    fun `gate allows android 9 arm64`() {
        assertTrue(FoxletGate.isSupported(28, arrayOf("arm64-v8a")))
        assertTrue(FoxletGate.isSupported(29, arrayOf("arm64-v8a", "x86_64")))
    }

    @Test
    fun `gate rejects old sdk or non arm64`() {
        assertFalse(FoxletGate.isSupported(27, arrayOf("arm64-v8a")))
        assertFalse(FoxletGate.isSupported(28, arrayOf("armeabi-v7a")))
        assertFalse(FoxletGate.isSupported(28, emptyArray()))
        assertFalse(FoxletGate.isSupported(26, arrayOf("armeabi-v7a", "arm64-v8a")))
    }

    // ── 注册表 ──────────────────────────────────────────────────

    private val sampleJson = """
        {
          "_comment": "test",
          "models": [
            {"from": "zh-Hans", "to": "en", "version": "2.1", "files": [
              {"type": "lex", "name": "lex.bin", "size": 100, "sha256": "${"a".repeat(64)}", "url": "https://firefox-settings-attachments.cdn.mozilla.net/x.bin"},
              {"type": "model", "name": "model.bin", "size": 200, "sha256": "${"b".repeat(64)}", "url": "https://firefox-settings-attachments.cdn.mozilla.net/y.bin"}
            ]},
            {"from": "en", "to": "fr", "version": "2.0", "files": [
              {"type": "model", "name": "model.bin", "size": 300, "sha256": "${"c".repeat(64)}", "url": "https://firefox-settings-attachments.cdn.mozilla.net/z.bin"}
            ]},
            {"from": "en", "to": "xx", "version": "2.0", "files": [
              {"type": "model", "name": "model.bin", "size": 300, "sha256": "${"c".repeat(64)}", "url": "https://evil.example.com/z.bin"}
            ]}
          ]
        }
    """.trimIndent()

    @Test
    fun `registry parses models and rejects off cdn host`() {
        val models = FoxletModelRegistry.parse(sampleJson)
        assertEquals(2, models.size)
        val direct = FoxletModelRegistry.find(models, "zh-Hans", "en")
        assertNotNull(direct)
        assertEquals(300L, direct!!.sizeBytes)
        assertEquals("2.1", direct.version)
        assertNull(FoxletModelRegistry.find(models, "en", "xx"))
    }

    @Test
    fun `registry route models direct and pivot`() {
        val models = FoxletModelRegistry.parse(sampleJson)
        val direct = FoxletModelRegistry.modelsForRoute(
            models,
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
        )
        assertEquals(1, direct?.size)
        val pivot = FoxletModelRegistry.modelsForRoute(
            models,
            listOf(
                OfflineTranslationCatalog.Pack("zh-Hans", "en"),
                OfflineTranslationCatalog.Pack("en", "fr"),
            ),
        )
        assertEquals(2, pivot?.size)
        assertNull(
            FoxletModelRegistry.modelsForRoute(
                models,
                listOf(OfflineTranslationCatalog.Pack("fr", "de")),
            ),
        )
    }

    @Test
    fun `registry bundled asset has 106 directions`() {
        val file = File("src/main/assets/translation/foxlet-models.json")
        assertTrue("翻译包目录资产缺失：${file.absolutePath}", file.isFile)
        val models = FoxletModelRegistry.parse(file.readText())
        assertEquals(106, models.size)
        assertNotNull(FoxletModelRegistry.find(models, "zh-Hans", "en"))
        assertNotNull(FoxletModelRegistry.find(models, "en", "zh-Hans"))
        assertNotNull(FoxletModelRegistry.find(models, "en", "zh-Hant"))
        assertTrue(models.all { it.files.isNotEmpty() && it.version.isNotEmpty() })
    }

    // 注：Foxlet 的 `Catalog` 是库内 internal，宿主不可直接用；内嵌目录的
    // 校验改由 Hime 的注册表资产快照承担（上为 `registry bundled asset`
    // 用例：106 方向逐项解析；施工时另核对过快照与 AAR 内嵌 TSV 逐项一致）。

    // ── 路由 ────────────────────────────────────────────────────

    @Test
    fun `route prefers direct then pivots via en`() {
        val installed = listOf(
            OfflineTranslationCatalog.Pack("zh-Hans", "en"),
            OfflineTranslationCatalog.Pack("en", "fr"),
        )
        assertEquals(
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
            OfflineTranslationCatalog.route(installed, "zh-Hans", "en"),
        )
        assertEquals(
            listOf(
                OfflineTranslationCatalog.Pack("zh-Hans", "en"),
                OfflineTranslationCatalog.Pack("en", "fr"),
            ),
            OfflineTranslationCatalog.route(installed, "zh-Hans", "fr"),
        )
        assertEquals(
            emptyList<OfflineTranslationCatalog.Pack>(),
            OfflineTranslationCatalog.route(installed, "fr", "de"),
        )
        assertEquals(
            emptyList<OfflineTranslationCatalog.Pack>(),
            OfflineTranslationCatalog.route(installed, "en", "en"),
        )
    }

    // ── 包管理状态机（假后端） ──────────────────────────────────

    private class FakePackBackend(
        var installedPacks: MutableList<InstalledPack> = mutableListOf(),
        var failDownloadWith: Throwable? = null,
        var verifyOk: Boolean = true,
    ) : TranslationPackBackend {
        val downloads = mutableListOf<FoxletModelRegistry.Model>()
        val deleted = mutableListOf<InstalledPack>()

        override suspend fun installed(): List<InstalledPack> = installedPacks.toList()

        override suspend fun download(
            model: FoxletModelRegistry.Model,
            onProgress: (downloaded: Long, total: Long) -> Unit,
        ): InstalledPack {
            downloads += model
            failDownloadWith?.let { throw it }
            onProgress(model.sizeBytes, model.sizeBytes)
            val pack = InstalledPack(model.from, model.to, model.version, model.sizeBytes)
            // 模拟“先落盘再校验”：校验失败时残包已删，不进已安装列表。
            installedPacks += pack
            if (!verifyOk) {
                installedPacks.remove(pack)
                deleted += pack
                throw PackCorruptException("${model.from} → ${model.to} 校验失败")
            }
            return pack
        }

        override suspend fun delete(pack: InstalledPack): Boolean {
            installedPacks.removeIf { it.source == pack.source && it.target == pack.target }
            deleted += pack
            return true
        }

        override suspend fun modelFor(source: String, target: String): LocalModel? {
            val found = installedPacks.firstOrNull { it.source == source && it.target == target }
                ?: return null
            return dummyLocalModel(found.source, found.target)
        }
    }

    private fun sampleRegistry() = FoxletModelRegistry.parse(sampleJson)

    @Test
    fun `pack manager downloads missing route packs`() = runBlocking {
        val backend = FakePackBackend()
        val manager = TranslationPackManager(backend, sampleRegistry())
        var lastProgress = 0L to 0L
        val result = manager.downloadRoute(
            listOf(
                OfflineTranslationCatalog.Pack("zh-Hans", "en"),
                OfflineTranslationCatalog.Pack("en", "fr"),
            ),
        ) { downloaded, total -> lastProgress = downloaded to total }
        assertTrue(result is PackDownloadResult.Success)
        assertEquals(2, backend.downloads.size)
        assertEquals(2, backend.installed().size)
        assertEquals(600L, lastProgress.first)
        assertEquals(600L, lastProgress.second)
    }

    @Test
    fun `pack manager skips already installed packs`() = runBlocking {
        val backend = FakePackBackend(
            mutableListOf(InstalledPack("zh-Hans", "en", "2.1", 300)),
        )
        val manager = TranslationPackManager(backend, sampleRegistry())
        val result = manager.downloadRoute(
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
        )
        assertTrue(result is PackDownloadResult.Success)
        assertEquals(0, backend.downloads.size)
        assertEquals("zh-Hans", (result as PackDownloadResult.Success).pack.source)
    }

    @Test
    fun `pack manager corrupt pack is honest failure and removed`() = runBlocking {
        val backend = FakePackBackend(verifyOk = false)
        val manager = TranslationPackManager(backend, sampleRegistry())
        val result = manager.downloadRoute(
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
        )
        assertTrue(result is PackDownloadResult.Failed)
        assertEquals("pack_corrupt", (result as PackDownloadResult.Failed).code)
        assertTrue(backend.installed().isEmpty())
        assertEquals(1, backend.deleted.size)
    }

    @Test
    fun `pack manager damaged pack absent from installed list, route unavailable`() = runBlocking {
        // G5-P3-6：损坏包不在 installed() 列表内——此处在管理器接缝钉：
        // 假后端只列已校验包（zh-Hans→en）；注册表里有、已装列表里没有的
        // en→fr 方向无路由。真后端 FoxletPackBackend.installed() 的
        // VerificationMode.Check 接线本身无 JVM 接缝（ModelManager 为
        // final 类、构造需真 Foxlet 环境），只验目视。
        val backend = FakePackBackend(
            mutableListOf(InstalledPack("zh-Hans", "en", "2.1", 300)),
        )
        val manager = TranslationPackManager(backend, sampleRegistry())
        assertEquals(
            listOf(InstalledPack("zh-Hans", "en", "2.1", 300)),
            manager.installed(),
        )
        assertEquals(
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
            manager.routeFor("zh-Hans", "en"),
        )
        assertEquals(emptyList<OfflineTranslationCatalog.Pack>(), manager.routeFor("en", "fr"))
    }

    @Test
    fun `pack manager download error is honest failure`() = runBlocking {
        val backend = FakePackBackend(failDownloadWith = IOException("network down"))
        val manager = TranslationPackManager(backend, sampleRegistry())
        val result = manager.downloadRoute(
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
        )
        assertTrue(result is PackDownloadResult.Failed)
        assertEquals("pack_download_failed", (result as PackDownloadResult.Failed).code)
        assertTrue(backend.installed().isEmpty())
    }

    @Test
    fun `pack manager unknown direction is not found`() = runBlocking {
        val backend = FakePackBackend()
        val manager = TranslationPackManager(backend, sampleRegistry())
        val result = manager.downloadRoute(
            listOf(OfflineTranslationCatalog.Pack("fr", "de")),
        )
        assertTrue(result is PackDownloadResult.Failed)
        assertEquals("pack_not_found", (result as PackDownloadResult.Failed).code)
        assertTrue(backend.downloads.isEmpty())
    }

    @Test
    fun `pack manager delete removes installed pack`() = runBlocking {
        val pack = InstalledPack("zh-Hans", "en", "2.1", 300)
        val backend = FakePackBackend(mutableListOf(pack))
        val manager = TranslationPackManager(backend, sampleRegistry())
        assertTrue(manager.delete(pack))
        assertTrue(manager.installed().isEmpty())
    }

    @Test
    fun `pack manager route follows installed packs`() = runBlocking {
        val backend = FakePackBackend(
            mutableListOf(InstalledPack("zh-Hans", "en", "2.1", 300)),
        )
        val manager = TranslationPackManager(backend, sampleRegistry())
        assertEquals(
            listOf(OfflineTranslationCatalog.Pack("zh-Hans", "en")),
            manager.routeFor("zh-Hans", "en"),
        )
        assertEquals(emptyList<OfflineTranslationCatalog.Pack>(), manager.routeFor("zh-Hans", "fr"))
    }

    // ── Foxlet 引擎（假客户端替真引擎） ─────────────────────────

    private class FakeFoxletClient(
        var directResult: String = "Hello world",
        var pivotResult: String = "Bonjour le monde",
        var failWith: Throwable? = null,
    ) : FoxletClient {
        var lastDirect: LocalModel? = null
        var lastPivot: Pair<LocalModel, LocalModel>? = null
        val preloaded = mutableListOf<LocalModel>()

        override suspend fun translate(text: String, first: LocalModel, second: LocalModel?): String {
            failWith?.let { throw it }
            return if (second == null) {
                lastDirect = first
                directResult
            } else {
                lastPivot = first to second
                pivotResult
            }
        }

        override suspend fun preload(model: LocalModel) {
            preloaded += model
        }
    }

    private fun engineWith(vararg packs: InstalledPack): Pair<FoxletOfflineEngine, FakeFoxletClient> {
        val backend = FakePackBackend(packs.toMutableList())
        val client = FakeFoxletClient()
        return FoxletOfflineEngine(backend, client) to client
    }

    @Test
    fun `engine translates direct with installed pack`() = runBlocking {
        val (engine, client) = engineWith(InstalledPack("zh-Hans", "en", "2.1", 300))
        val result = engine.translate("你好世界", "zh-Hans", "en")
        assertEquals(TranslationResult.Ok("Hello world"), result)
        assertEquals("zh-Hans", client.lastDirect?.pair?.source)
        assertEquals("en", client.lastDirect?.pair?.target)
        assertNull(client.lastPivot)
    }

    @Test
    fun `engine pivots via en with two packs`() = runBlocking {
        val (engine, client) = engineWith(
            InstalledPack("zh-Hans", "en", "2.1", 300),
            InstalledPack("en", "fr", "2.0", 300),
        )
        val result = engine.translate("你好世界", "zh-Hans", "fr")
        assertEquals(TranslationResult.Ok("Bonjour le monde"), result)
        assertEquals("zh-Hans", client.lastPivot?.first?.pair?.source)
        assertEquals("en", client.lastPivot?.first?.pair?.target)
        assertEquals("en", client.lastPivot?.second?.pair?.source)
        assertEquals("fr", client.lastPivot?.second?.pair?.target)
    }

    @Test
    fun `engine falls back to phrasebook without packs but never fakes pack translation`() =
        runBlocking {
            val (engine, _) = engineWith()
            assertEquals(
                TranslationResult.Ok("Hello"),
                engine.translate("你好", "zh-Hans", "en"),
            )
            val missing = engine.translate("这是一句手册里没有的长句子", "zh-Hans", "en")
            assertEquals("offline_pack_missing", (missing as TranslationResult.Fail).code)
        }

    @Test
    fun `engine reports failure honestly when client throws`() = runBlocking {
        val backend = FakePackBackend(
            mutableListOf(InstalledPack("zh-Hans", "en", "2.1", 300)),
        )
        val client = FakeFoxletClient(failWith = IllegalStateException("engine down"))
        val engine = FoxletOfflineEngine(backend, client)
        val result = engine.translate("你好世界", "zh-Hans", "en")
        assertEquals("offline_translate_failed", (result as TranslationResult.Fail).code)
    }

    @Test
    fun `engine warmup preloads route packs`() = runBlocking {
        val (engine, client) = engineWith(InstalledPack("zh-Hans", "en", "2.1", 300))
        engine.warmUp("zh-Hans", "en")
        assertEquals(1, client.preloaded.size)
        assertEquals("zh-Hans", client.preloaded[0].pair.source)
    }

    // ── 入口引擎切换 ────────────────────────────────────────────

    @Test
    fun `offline translator swaps engine and resets to phrasebook`() = runBlocking {
        val fake = object : OfflineTranslationEngine {
            override suspend fun translate(
                text: String,
                source: String,
                target: String,
            ): TranslationResult = TranslationResult.Ok("X")
        }
        try {
            OfflineTranslator.useEngine(fake)
            assertEquals(TranslationResult.Ok("X"), OfflineTranslator.translate("你好", "zh-Hans", "en"))
        } finally {
            OfflineTranslator.resetEngine()
        }
        assertEquals(TranslationResult.Ok("Hello"), OfflineTranslator.translate("你好", "zh-Hans", "en"))
    }
}
