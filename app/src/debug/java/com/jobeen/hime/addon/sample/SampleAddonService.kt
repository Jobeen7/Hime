// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon.sample

import com.jobeen.hime.R
import com.jobeen.hime.addon.AddonCallerPolicy
import com.jobeen.hime.addon.HimeAddon
import com.jobeen.hime.addon.HimeAddonService

/**
 * 示例扩展的服务组件：Hime 绑定到这里。
 *
 * 只在 debug 构建里存在（本文件在 app/src/debug 下，release 不编译，
 * manifest 也只在 debug 里声明）。debug 构建接受未验证的调用方，
 * 真机联调与集成测试不用 Hime 的 release 签名就能绑上；发布用的扩展
 * 必须填入 Hime 公布的证书指纹、关掉 debug 放行——照抄本类时把
 * allowDebugCallers 改成 false 并填 acceptedHostSignerSha256。
 */
public class SampleAddonService : HimeAddonService() {
    override val callerPolicy: AddonCallerPolicy =
        AddonCallerPolicy(
            acceptedHostPackages = AddonCallerPolicy.DEFAULT_HOST_PACKAGES,
            acceptedHostSignerSha256 = emptySet(),
            allowDebugCallers = true,
        )

    override fun createAddon(): HimeAddon =
        SampleAddon(
            addonName = getString(R.string.addon_sample_name),
            uppercaseTitle = getString(R.string.addon_tool_uppercase),
            bookTitleTitle = getString(R.string.addon_tool_book_title),
            voicePartial = getString(R.string.addon_voice_partial),
            voiceFinal = getString(R.string.addon_voice_final),
            context = this,
        )
}
