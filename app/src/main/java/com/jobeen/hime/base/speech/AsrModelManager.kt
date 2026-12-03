// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import android.content.Context
import com.jobeen.hime.data.App
import java.io.File

/**
 * F11 离线模型管理：按语言选模型 + 切换流 + 下载/卸载编排。
 *
 * 切换流（参照“按语言选模型 + 定稿校正 + 二次校正”）：
 * - 选模型：[selectionForLanguage] 先认分语言已选（须支持该语言、
 *   已就绪、可运行），否则按语言回退链选第一个就绪且可运行的模型，
 *   都没有返回 null（调用方回退到 legacy 单模型，不虚构可用）。
 * - 定稿：[resolvePipeline] 声明预览模型与定稿模型（流式主模型边说
 *   边出字 + 定稿模型二次校正）；[AsrPipeline.executable] 为 false
 *   时只作声明、不执行——定稿模型须可运行才执行。
 * - 切换生效：选后写偏好，服务下次绑定（:speech 进程重建）起按
 *   [activeModelDir] 加载新模型；不做热重载。
 *
 * 可运行：8 个编目模型均已接引擎分支（流式 transducer /
 * 流式 paraformer 走在线识别器；SenseVoice / 离线 Paraformer /
 * FireRed2-CTC / FunASR Nano / Qwen3-ASR 走离线识别器，见
 * OfflineAsrEngineFactory）。
 */
class AsrModelManager(private val store: AsrModelStore) {

    companion object {
        fun forApp(context: Context): AsrModelManager =
            AsrModelManager(AsrModelStore.forApp(context))

        /**
         * 按语言回退链：流式模型在前（边说边出字），再按默认推荐
         * 与体积排序；日/粤/韩只有 SenseVoice 支持。
         */
        fun fallbackChain(language: AsrLanguage): List<String> = when (language) {
            AsrLanguage.CHINESE -> listOf(
                "zipformer-bilingual", "zipformer-zh-14m", "sensevoice-small",
                "paraformer-zh-small", "paraformer-streaming-zh-en",
                "firered2-ctc-zh-en", "funasr-nano", "qwen3-asr-0-6b",
            )
            AsrLanguage.ENGLISH -> listOf(
                "zipformer-bilingual", "sensevoice-small",
                "paraformer-streaming-zh-en", "firered2-ctc-zh-en",
                "funasr-nano", "qwen3-asr-0-6b",
            )
            AsrLanguage.JAPANESE,
            AsrLanguage.CANTONESE,
            AsrLanguage.KOREAN -> listOf("sensevoice-small")
        }
    }

    /** 该模型今天能不能被引擎运行（8 个编目模型均已接分支）。 */
    fun isRunnable(id: String): Boolean =
        OfflineAsrModelCatalog.modelById(id) != null

    /** 当前活动编目模型：全局已选、已就绪、可运行；未选或 legacy 时 null（服务端引擎分支用）。 */
    fun activeModelEntry(): OfflineAsrModelEntry? {
        val selected = store.getSelectedModelId() ?: return null
        val entry = OfflineAsrModelCatalog.modelById(selected) ?: return null
        return entry.takeIf { store.isReady(selected) && isRunnable(selected) }
    }

    fun isReady(id: String): Boolean = store.isReady(id)

    /**
     * 该语言的定稿模型 id：定稿模型今天是 SenseVoice；它未就绪
     * 时返回 null（调用方不执行二次校正，不静默用主模型冒充）。
     */
    fun finalizerId(language: AsrLanguage): String? {
        if (language != AsrLanguage.CHINESE) return null
        return "sensevoice-small".takeIf { store.isReady(it) }
    }

    /** 按语言解析本次应使用的模型 id；无可用模型返回 null。 */
    fun selectionForLanguage(language: AsrLanguage): String? {
        val preferred = store.getSelectedModelId(language)
        if (preferred != null) {
            val entry = OfflineAsrModelCatalog.modelById(preferred)
            if (entry != null && language.id in entry.languages &&
                store.isReady(preferred) && isRunnable(preferred)
            ) {
                return preferred
            }
        }
        return fallbackChain(language).firstOrNull { store.isReady(it) && isRunnable(it) }
    }

    /** 选模型（须支持该语言、已就绪、可运行；否则抛 IllegalArgumentException）。 */
    fun setModel(id: String, language: AsrLanguage) {
        val entry = OfflineAsrModelCatalog.modelById(id)
            ?: throw IllegalArgumentException("未知模型：$id")
        require(language.id in entry.languages) { "模型 $id 不支持${language.displayName}" }
        require(store.isReady(id)) { "模型 $id 尚未完整下载" }
        require(isRunnable(id)) { "模型 $id 的引擎分支尚未接入" }
        store.setSelectedModelId(language, id)
        store.setSelectedModelId(id)
    }

    /** 取消分语言/全局选择（回到 legacy 单模型）。 */
    fun clearSelection() {
        store.setSelectedModelId(null)
    }

    fun setRefinementEnabled(enabled: Boolean, language: AsrLanguage) {
        store.setRefinementEnabled(language, enabled)
    }

    fun isRefinementEnabled(language: AsrLanguage): Boolean =
        store.isRefinementEnabled(language)

    /**
     * 服务启动时应加载的模型目录：全局已选且就绪可运行的编目模型，
     * 否则 legacy 单模型目录（既有行为，不动）。
     */
    fun activeModelDir(): File {
        val selected = store.getSelectedModelId()
        if (selected != null && store.isReady(selected) && isRunnable(selected)) {
            return store.modelDirFor(selected)
        }
        return App.speechModelDir
    }

    /**
     * 识别管线声明：预览模型（流式主模型，边说边出字；null＝停顿后出字）
     * 与定稿模型（二次校正/整句定稿用）。[AsrPipeline.executable]
     * 为 false 时管线只作声明、不执行。
     */
    data class AsrPipeline(
        val previewModelId: String?,
        val finalizerModelId: String,
        val wholeSentence: Boolean,
        val executable: Boolean,
    )

    fun resolvePipeline(modeId: String, language: AsrLanguage, wholeSentenceOn: Boolean): AsrPipeline {
        val entry = OfflineAsrModelCatalog.modelById(modeId)
        val chinese = language == AsrLanguage.CHINESE
        val refinement = store.isRefinementEnabled(language)
        val finalizer = if (refinement) finalizerId(language) ?: modeId else modeId
        val wholeApplies = chinese && (refinement || modeId == "sensevoice-small")
        val streaming = entry?.streaming == true
        val executable = (entry != null && isRunnable(modeId) && store.isReady(modeId)) &&
            (finalizer == modeId || (finalizerId(language) != null && isRunnable(finalizer)))
        return AsrPipeline(
            previewModelId = modeId.takeIf { streaming },
            finalizerModelId = finalizer,
            wholeSentence = wholeSentenceOn && wholeApplies,
            executable = executable,
        )
    }

    sealed interface DownloadResult {
        data object Downloaded : DownloadResult
        data object Failed : DownloadResult

        /** 该架构的发布包文件布局未核对：不下载、不虚构安装。 */
        data object LayoutUnverified : DownloadResult

        /** 未知模型 id。 */
        data object UnknownModel : DownloadResult
    }

    /**
     * 下载编目模型到其模型目录（发布摘要取自官方发布登记值，
     * 无摘要时 fail-closed 不下载；见 [ModelDownloader.downloadCatalogAsset]）。
     * 已就绪时直接返回 Downloaded，不重复下载。
     */
    suspend fun download(
        id: String,
        onProgress: (ModelDownloader.Progress) -> Unit = {},
        onExtract: (Long, Long) -> Unit = { _, _ -> },
    ): DownloadResult {
        val entry = OfflineAsrModelCatalog.modelById(id) ?: return DownloadResult.UnknownModel
        if (!CatalogModelFiles.isLayoutVerified(entry.arch)) return DownloadResult.LayoutUnverified
        if (store.isReady(id)) return DownloadResult.Downloaded
        val ok = ModelDownloader.downloadCatalogAsset(
            entry = entry,
            destDir = store.modelDirFor(id),
            onProgress = onProgress,
            onExtract = onExtract,
        )
        // 重下成功：损坏标记清掉，该模型重新参与就绪判定。
        if (ok) store.clearCorrupted(id)
        return if (ok) DownloadResult.Downloaded else DownloadResult.Failed
    }

    fun uninstall(id: String): Boolean = store.uninstall(id)
}
