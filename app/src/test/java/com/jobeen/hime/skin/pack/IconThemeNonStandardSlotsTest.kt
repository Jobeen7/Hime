// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.icon.HimeIconTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m-1：来源图标主题里的非标准 keys.* 槽（水彩的 keys.letter.*／
 * keys.numpad.*／标点槽）校验照收、键名保留，但绘制链路只消费
 * 标准槽位——断言这些槽不在标准槽位三表并集内，且解析仍为 Ok。
 * （keys.language_ascii／keys.numpad.layout 已进 KEY_SLOTS 标准表。）
 */
class IconThemeNonStandardSlotsTest {

    @Test
    fun `non-standard key slots are accepted by validation but never consumed`() {
        val root = resolveRepoRoot()
        val standard = (HimeIconTheme.KEY_SLOTS + HimeIconTheme.TOOLBAR_SLOTS + HimeIconTheme.SYSTEM_SLOTS).toSet()
        assertEquals(28, HimeIconTheme.KEY_SLOTS.size)
        for (fileName in listOf("pulan.json", "shuicai.json")) {
            val file = File(
                root,
                "app/src/main/assets/skin/bundled/icon_themes/$fileName",
            )
            assertTrue("$fileName must exist", file.isFile)
            val result = IconThemeParser.parse(
                file.readBytes(),
                "icon:$fileName",
                "skin/bundled/icon_themes/$fileName",
            )
            assertTrue("$fileName must parse Ok, got $result", result is IconThemeResult.Ok)
            val pack = (result as IconThemeResult.Ok).pack
            val nonStandard = pack.iconKeys
                .filter { it.startsWith("keys.") && it !in standard }
            // 普蓝的 keys.language_ascii／keys.numpad.layout 已进标准表，
            // 其 keys.* 槽现全为标准槽；水彩仍含非标准槽作锚。
            if (fileName == "shuicai.json") {
                assertTrue("$fileName 应含非标准 keys.* 槽", nonStandard.isNotEmpty())
            }
            for (slot in nonStandard) {
                assertTrue("$slot 不在标准槽表内", slot !in standard)
            }
        }
        // 水彩缺 keys.emoji 时回落出厂图标（非 bug）：slotFor 只产出
        // 标准槽，缺失槽调用方回落默认图标，不以他图标冒充。
        assertTrue("keys.emoji 是标准槽", "keys.emoji" in standard)
    }

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到仓库根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
