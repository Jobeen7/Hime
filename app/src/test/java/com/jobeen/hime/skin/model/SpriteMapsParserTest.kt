// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import com.jobeen.hime.base.util.JsonUtil
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R2：精灵图子图裁剪已死——`KeyView.spriteDrawableFor` 硬编码
 * `emptyMap()`，`lookupSpriteFrame` 恒返 null，`cropOrFull` 恒返整图。
 * 修法：皮肤 JSON 顶层 `sprites` 节点（sheet 资产逻辑 id → 子图名 →
 * 帧，见 SkinImageDescriptor 头注）由纯解析器读成表，进快照
 * `SkinSnapshot.spriteMaps`，KeyView 回调时取当前快照的表裁剪。
 * 本文件只测纯解析器（JVM 可测）；接线见 SpriteMapsWiringTest。
 */
class SpriteMapsParserTest {

    private val json = JsonUtil.lenient

    @Test fun validTwoFrameSheet_parsesBothFrames() {
        val maps = parseSpriteMaps(
            json.parseToJsonElement(
                """
                {"sheet1": {
                  "a": {"rect": {"x": 0, "y": 0, "width": 50, "height": 60}},
                  "b": {"rect": {"x": 50, "y": 0, "width": 30, "height": 40},
                        "insets": {"left": 2, "top": 3, "right": 4, "bottom": 5}}
                }}
                """.trimIndent(),
            ),
        )
        assertEquals(
            mapOf(
                "sheet1" to mapOf(
                    "a" to SpriteFrame(SpriteRect(0, 0, 50, 60)),
                    "b" to SpriteFrame(
                        SpriteRect(50, 0, 30, 40),
                        SpriteInsets(left = 2, top = 3, right = 4, bottom = 5),
                    ),
                ),
            ),
            maps,
        )
    }

    @Test fun malformedEntries_skippedNotRejected() {
        val maps = parseSpriteMaps(
            json.parseToJsonElement(
                """
                {"sheet1": {
                  "good": {"rect": {"x": 0, "y": 0, "width": 10, "height": 10}},
                  "noRect": {"insets": {"left": 1}},
                  "zeroSize": {"rect": {"x": 0, "y": 0, "width": 0, "height": 10}},
                  "negative": {"rect": {"x": -1, "y": 0, "width": 10, "height": 10}},
                  "stringRect": {"rect": "0,0,10,10"}
                },
                "notAnObject": [1, 2],
                "emptySheet": {}}
                """.trimIndent(),
            ),
        )
        assertEquals(
            mapOf(
                "sheet1" to mapOf(
                    "good" to SpriteFrame(SpriteRect(0, 0, 10, 10)),
                ),
            ),
            maps,
        )
    }

    @Test fun nullOrNonObject_returnsEmptyMap() {
        assertTrue(parseSpriteMaps(null).isEmpty())
        assertTrue(
            parseSpriteMaps(json.parseToJsonElement("""[1, 2]""")).isEmpty(),
        )
        assertTrue(
            parseSpriteMaps(json.parseToJsonElement(""""sheet"""")).isEmpty(),
        )
    }

    @Test fun missingInsets_defaultZero() {
        val maps = parseSpriteMaps(
            json.parseToJsonElement(
                """{"s": {"f": {"rect": {"x": 1, "y": 2, "width": 3, "height": 4}}}}""",
            ),
        )
        assertEquals(SpriteInsets.ZERO, maps["s"]?.get("f")?.insets)
    }

    @Test fun mergeSpriteMaps_styleWinsPerFrame() {
        val base = mapOf(
            "s1" to mapOf(
                "a" to SpriteFrame(SpriteRect(0, 0, 10, 10)),
                "b" to SpriteFrame(SpriteRect(10, 0, 10, 10)),
            ),
        )
        val over = mapOf(
            "s1" to mapOf("b" to SpriteFrame(SpriteRect(20, 0, 10, 10))),
            "s2" to mapOf("c" to SpriteFrame(SpriteRect(0, 0, 5, 5))),
        )
        assertEquals(
            mapOf(
                "s1" to mapOf(
                    "a" to SpriteFrame(SpriteRect(0, 0, 10, 10)),
                    "b" to SpriteFrame(SpriteRect(20, 0, 10, 10)),
                ),
                "s2" to mapOf("c" to SpriteFrame(SpriteRect(0, 0, 5, 5))),
            ),
            mergeSpriteMaps(base, over),
        )
        assertEquals(base, mergeSpriteMaps(base, emptyMap()))
        assertEquals(over, mergeSpriteMaps(emptyMap(), over))
    }
}
