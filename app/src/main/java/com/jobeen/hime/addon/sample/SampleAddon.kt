// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon.sample

import com.jobeen.hime.addon.AddonCapability
import com.jobeen.hime.addon.AddonHandshake
import com.jobeen.hime.addon.AddonHost
import com.jobeen.hime.addon.AddonProtocol
import com.jobeen.hime.addon.AddonToolDescriptor
import com.jobeen.hime.addon.HimeAddon
import com.jobeen.hime.addon.HimeAddonSession

/**
 * 示例扩展：两个文本工具、一段模拟语音流程、一个面板。
 * 真实扩展把这三处换成自己的功能；值得抄的是整体形态（接口 + 会话，
 * 没有 Binder 代码、没有调用方校验），不是这两个玩具工具。
 *
 * 名称与工具标题由调用方传入（服务侧传资源串，单测传字面量），
 * 本类自己不碰 Context、不碰资源。
 *
 * 注意：本类是随包的参考实现，只在 debug 构建里声明对应的服务组件
 * （见 app/src/debug/AndroidManifest.xml）；release 包里没有可绑的
 * 服务组件，它只是第三方扩展照抄的模板。
 */
public class SampleAddon(
    private val addonName: String,
    private val uppercaseTitle: String = "转大写",
    private val bookTitleTitle: String = "加书名号",
    private val voicePartial: String = "示例语音",
    private val voiceFinal: String = "示例语音识别结果",
    private val postDelayed: (delayMillis: Long, block: () -> Unit) -> Unit = SampleAddonSession::mainPostDelayed,
    private val postNow: (() -> Unit) -> Unit = SampleAddonSession::mainPost,
    /** 面板才需要（创建 SurfaceControlViewHost）；工具/语音不需要，可空。 */
    private val context: android.content.Context? = null,
) : HimeAddon {
    override val addonId: String = "com.jobeen.hime.addon.sample"

    override val addonName: String = addonName

    override val supportedProtocolVersions: IntRange = AddonProtocol.MIN_VERSION..AddonProtocol.MAX_VERSION

    private val tools: List<AddonToolDescriptor> =
        listOf(
            AddonToolDescriptor(TOOL_UPPERCASE, uppercaseTitle),
            AddonToolDescriptor(TOOL_BOOK_TITLE, bookTitleTitle),
        )

    override fun handshake(host: AddonHost): AddonHandshake =
        AddonHandshake(
            protocolVersion = host.protocolVersion,
            addonId = addonId,
            addonName = addonName,
            addonVersionName = "1.0",
            addonVersionCode = 1L,
            capabilities = setOf(AddonCapability.TEXT, AddonCapability.AUDIO, AddonCapability.PANEL),
            tools = tools,
            supportsPanel = true,
            supportsVoice = true,
            settingsComponent = null,
        )

    override fun openSession(host: AddonHost): HimeAddonSession =
        SampleAddonSession(
            context = context,
            host = host,
            tools = tools,
            voicePartial = voicePartial,
            voiceFinal = voiceFinal,
            postDelayed = postDelayed,
            postNow = postNow,
        )

    override fun onDisconnect(): Unit = Unit

    public companion object {
        public const val TOOL_UPPERCASE: String = "uppercase"
        public const val TOOL_BOOK_TITLE: String = "bookTitle"
    }
}
