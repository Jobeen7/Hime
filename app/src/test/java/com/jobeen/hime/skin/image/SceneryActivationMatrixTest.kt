// SPDX-License-Identifier: GPL-3.0-only

package com.jobeen.hime.skin.image

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.library.SkinColorMode
import org.junit.Assert.assertEquals
import org.junit.Test

/** 风景 7 套 × 颜色模式三档：激活写入后生效 id 恒为所选风景主题。 */
class SceneryActivationMatrixTest {

    @Test fun allSceneryThemes_effectiveInEveryColorMode() {
        val sceneryIds = SceneryBackgrounds.ALL.map { "scenery_${it.id}" }
        assertEquals(7, sceneryIds.size)
        for (sceneryId in sceneryIds) {
            for (mode in SkinColorMode.entries) {
                val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
                    mode, sceneryId, "light", "amoled",
                )
                for (systemDark in listOf(false, true)) {
                    assertEquals(
                        "$sceneryId in $mode systemDark=$systemDark",
                        sceneryId,
                        KeyboardColors.effectiveBuiltinThemeId(
                            mode,
                            activation.themeId,
                            activation.lightThemeId,
                            activation.darkThemeId,
                            systemDark,
                        ),
                    )
                }
            }
        }
    }
}
