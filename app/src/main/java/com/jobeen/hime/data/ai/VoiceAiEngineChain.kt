// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import android.content.Context
import com.jobeen.hime.base.speech.VoiceAiCaller
import com.jobeen.hime.base.speech.VoiceAiMode
import com.jobeen.hime.base.speech.VoiceAiModeSource
import com.jobeen.hime.data.merge.AiRealClient
import com.jobeen.hime.data.merge.MergeWiring
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * 语音发 AI 的 F12 接线（E10）：模式取 F12 的 11 模式注册表
 * [AssistantModes]，调用走 F12 的引擎选择器
 * [AssistantEngineSelector]——与助手面板同一套引擎、同一偏好
 * （BYOK 云端优先、窄链旧端点兜底、本地恒不可用）。
 *
 * 三档在主线上的实际表现（F12 已合入 #141）：
 * - 仅已进 AI 模式（默认）：恒只上屏。F12 没有「已进模式」的
 *   全局状态——模式只在助手面板内按次选（AssistantPanelState），
 *   没有打码驻留的 armed 态可读；[currentMode] 因此恒为 null。
 *   未来若 F12b 或后续单子补了驻留模式，把实现赋给
 *   [com.jobeen.hime.base.speech.VoiceToAi.modeSourceOverride] 即可。
 * - 始终发：发给 F12 默认模式（码 `ai;`，默认问答）。
 * - 从不发：只上屏。
 *
 * 默认模式不做引擎可用性门控（可用性检查是 suspend，模式源是
 * 同步接口）：无可用引擎时调用器立即失败（「AI 未配置」），
 * 不联网；失败走 [com.jobeen.hime.base.speech.VoiceToAi] 的
 * 失败补屏口径（默认补原文）。
 *
 * 超时：设置里的「超时秒数」以 [withTimeout] 包住引擎调用，
 * BYOK 流式调用可及时取消；窄链旧端点另把该值传给 UrlClient
 * 作连接／读取超时，两层同 bound。
 */
object VoiceAiEngineChain {

    /** F12 默认模式（码 `ai;`）映射到语音模式。 */
    fun defaultMode(): VoiceAiMode {
        val mode = AssistantModes.byId(AssistantModes.DEFAULT_MODE_ID)
            ?: error("F12 default mode missing")
        return VoiceAiMode(mode.code, mode.displayName, mode.systemPrompt)
    }

    /** F12 模式源：当前恒 null（无驻留模式），默认恒为 F12 默认模式。 */
    fun modes(): VoiceAiModeSource = F12VoiceAiModes

    object F12VoiceAiModes : VoiceAiModeSource {
        override fun currentMode(): VoiceAiMode? = null

        override fun defaultMode(): VoiceAiMode? = VoiceAiEngineChain.defaultMode()
    }

    /** 按上下文造调用器（每次调用现选引擎，不缓存旧端点／旧偏好）。 */
    fun caller(context: Context): VoiceAiCaller =
        VoiceAiEngineCaller(selectEngine = { timeoutMs -> selectEngine(context, timeoutMs) })

    /**
     * 与助手面板同款的引擎选择（AssistantPanelController 同款构造）：
     * BYOK 云端（AiRepository 默认服务商／模型）＋本地（模型目录扫描，
     * 恒不可用）＋窄链旧端点（MergeWiring 端点，超时按本次调用取值）。
     */
    suspend fun selectEngine(context: Context, timeoutMs: Int): AssistantEngine? {
        val repository = runCatching { AiRepository.get(context) }.getOrNull()
            ?: return null
        val byok = ByokCloudEngine(repository)
        val local = LocalLlmEngine(AssistantPrefs.getLocalModelDir(context))
        val legacy = LegacyEndpointEngine(
            MergeWiring.assistantEndpoint(context),
            AiRealClient.UrlClient(timeoutMs),
        )
        val preference = runCatching { AssistantPrefs.getEnginePreference(context) }
            .getOrDefault(EnginePreference.CLOUD)
        return AssistantEngineSelector.select(preference, byok, local, legacy)
    }

    /**
     * F12 引擎调用器：先选引擎（无可用引擎即「AI 未配置」，不联网），
     * 再以超时包住 [AssistantEngine.complete]。失败一律转
     * [Result.failure]，消息只含稳定错误码与引擎自带短消息，
     * 不含响应体。
     */
    class VoiceAiEngineCaller(
        private val selectEngine: suspend (timeoutMs: Int) -> AssistantEngine?,
    ) : VoiceAiCaller {
        override suspend fun chat(
            systemPrompt: String,
            userText: String,
            timeoutMs: Int,
        ): Result<String> {
            val engine = selectEngine(timeoutMs)
                ?: return Result.failure(IllegalStateException("AI 未配置"))
            val result = try {
                withTimeout(timeoutMs.toLong()) {
                    engine.complete(systemPrompt, userText)
                }
            } catch (e: TimeoutCancellationException) {
                return Result.failure(IllegalStateException("AI 请求超时"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(e)
            }
            return when (result) {
                is EngineResult.Ok -> Result.success(result.text)
                is EngineResult.Fail -> Result.failure(
                    IllegalStateException(failMessage(result)),
                )
            }
        }

        private fun failMessage(fail: EngineResult.Fail): String {
            val detail = fail.message.trim()
            return if (detail.isEmpty()) "AI 请求失败（${fail.code}）"
            else "AI 请求失败（${fail.code}）：$detail"
        }
    }
}
