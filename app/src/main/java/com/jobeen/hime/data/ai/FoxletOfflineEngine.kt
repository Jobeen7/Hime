// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import android.content.Context
import com.jobeen.hime.data.App
import io.github.yinvoker.foxlet.Foxlet
import io.github.yinvoker.foxlet.LocalModel
import io.github.yinvoker.foxlet.ModelSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Foxlet 翻译客户端口（可注入假实现做单测；生产走真 Foxlet 引擎）。
 * `translate` 的 `second` 为空时直达、非空时经英文中转两段；
 * `preload` 只加载模型、不翻译占位文本（AAR 已打的 preload 补丁）。
 */
interface FoxletClient {
    suspend fun translate(text: String, first: LocalModel, second: LocalModel?): String
    suspend fun preload(model: LocalModel)
}

/**
 * 进程内唯一的 Foxlet 实例（翻译客户端与包管理共用）：惰性创建，首次
 * 翻译／预热／包操作时才 `Foxlet.create`（此时才碰原生库）；创建前复核
 * [FoxletGate]，不支持的运行时绝不初始化。
 */
object FoxletInstance {
    private val mutex = Mutex()
    private var foxlet: Foxlet? = null

    suspend fun get(context: Context, modelsDir: java.io.File): Foxlet {
        foxlet?.let { return it }
        return mutex.withLock {
            foxlet ?: run {
                check(FoxletGate.supported()) { "此设备不支持离线翻译" }
                Foxlet.create(context.applicationContext) {
                    models {
                        directory = modelsDir
                        source = ModelSource.Mozilla
                    }
                }.also { foxlet = it }
            }
        }
    }
}

/**
 * 真 Foxlet 客户端：经 [FoxletInstance] 取进程内唯一实例；构造时不碰
 * 原生库，首次翻译／预热时才创建 Foxlet 实例。模型目录为
 * `model/translation/`（与包管理同一根）。
 */
class RealFoxletClient(
    context: Context,
    private val modelsDir: java.io.File = App.translationPackDir,
) : FoxletClient {
    private val appContext = context.applicationContext

    private suspend fun client(): Foxlet = FoxletInstance.get(appContext, modelsDir)

    override suspend fun translate(text: String, first: LocalModel, second: LocalModel?): String {
        val translator = client().translator
        return if (second == null) translator.translate(text, first)
        else translator.translatePivot(text, first, second)
    }

    override suspend fun preload(model: LocalModel) {
        client().translator.preload(model)
    }
}

/**
 * F12b Foxlet 离线翻译引擎（[OfflineTranslationEngine] 的 Foxlet 实现）：
 * 路由走 [OfflineTranslationCatalog]（直达优先、否则经英文中转），
 * 路由上的包齐了才调 Foxlet 翻译；包不齐时短语手册仍是 F12 的有限兜底
 * （只答手册内的常用短语，不冒充包翻译），手册外诚实报 `offline_pack_missing`；
 * Foxlet 翻译失败报 `offline_translate_failed`，不编造译文。全程不联网。
 */
class FoxletOfflineEngine(
    private val packStore: TranslationPackBackend,
    private val client: FoxletClient,
    private val phrasebook: OfflineTranslationEngine = PhrasebookOfflineEngine,
) : OfflineTranslationEngine {

    override suspend fun translate(
        text: String,
        source: String,
        target: String,
    ): TranslationResult {
        if (text.isBlank()) return TranslationResult.Fail("invalid_input", "没有可翻译的文字")
        if (source == "auto") return TranslationResult.Fail("invalid_input", "离线翻译请指定原文语言")
        if (source == target) return TranslationResult.Ok(text)
        if (text.length > TranslationProtocol.MAX_INPUT) {
            return TranslationResult.Fail("invalid_input", "最多翻译 ${TranslationProtocol.MAX_INPUT} 字")
        }
        val installed = runCatching { packStore.installed() }.getOrElse {
            return TranslationResult.Fail("offline_unavailable", "离线翻译包列表读取失败，请重试")
        }
        val route = OfflineTranslationCatalog.route(
            installed.map { OfflineTranslationCatalog.Pack(it.source, it.target) },
            source,
            target,
        )
        if (route.isEmpty()) {
            // 包不齐：短语手册兜底（有限常用短语），手册外报缺包。
            return phrasebook.translate(text, source, target)
        }
        val models = ArrayList<LocalModel>()
        for (pack in route) {
            val model = packStore.modelFor(pack.source, pack.target)
                ?: return TranslationResult.Fail(
                    "offline_pack_missing",
                    "离线翻译包未安装（${pack.source} → ${pack.target}），请先在离线翻译语言包里下载",
                )
            models += model
        }
        return try {
            val out = if (models.size == 1) client.translate(text, models[0], null)
            else client.translate(text, models[0], models[1])
            TranslationResult.Ok(out)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TranslationResult.Fail("offline_translate_failed", "离线翻译失败：${e.message.orEmpty()}")
        }
    }

    /**
     * 预热当前方向的包（下载完成后调用；失败静默——翻译时按需加载，
     * 预热只是让首次翻译更快，不影响可用性）。
     */
    suspend fun warmUp(source: String, target: String) {
        runCatching {
            val installed = packStore.installed()
            val route = OfflineTranslationCatalog.route(
                installed.map { OfflineTranslationCatalog.Pack(it.source, it.target) },
                source,
                target,
            )
            for (pack in route) {
                packStore.modelFor(pack.source, pack.target)?.let { client.preload(it) }
            }
        }
    }
}
