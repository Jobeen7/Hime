// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon.sample

import android.content.Context
import com.jobeen.hime.R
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
 * 注意：本类是随包的参考实现，只在 debug 构建里声明对应的服务组件
 * （见 app/src/debug/AndroidManifest.xml）；release 包里没有可绑的
 * 服务组件，它只是第三方扩展照抄的模板。
 */
public class SampleAddon(
    private val context: Context,
) : HimeAddon {
    override val addonId: String = "com.jobeen.hime.addon.sample"

    override val addonName: String = context.getString(R.string.addon_sample_name)

    override val supportedProtocolVersions: IntRange = AddonProtocol.MIN_VERSION..AddonProtocol.MAX_VERSION

    private val tools: List<AddonToolDescriptor> =
        listOf(
            AddonToolDescriptor(TOOL_UPPERCASE, context.getString(R.string.addon_tool_uppercase)),
            AddonToolDescriptor(TOOL_BOOK_TITLE, context.getString(R.string.addon_tool_book_title)),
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

    override fun openSession(host: AddonHost): HimeAddonSession = SampleAddonSession(context, host, tools)

    override fun onDisconnect(): Unit = Unit

    public companion object {
        public const val TOOL_UPPERCASE: String = "uppercase"
        public const val TOOL_BOOK_TITLE: String = "bookTitle"
    }
}
