/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** 布局助手单测共用夹具：小模型＋JSON 操作构造。 */
internal fun testKey(
    label: String,
    width: Double = 0.5,
    tap: SkinAction? = SkinAction.Text(label),
    stableId: String = LayoutEditorDraft.newStableId(),
    rowSpan: Int = 1,
): LayoutKeyModel = LayoutKeyModel(
    stableId = stableId,
    label = label,
    widthWeight = width,
    rowSpan = rowSpan,
    alignSpanEnd = false,
    tap = tap,
    swipeUp = null,
    swipeDown = null,
    longPress = null,
)

internal fun testModel(
    rows: List<List<LayoutKeyModel>>,
    layoutId: String = "test-layout",
    name: String = "Test",
    heightPercent: Double? = null,
): LayoutModel = LayoutModel(
    layoutId = layoutId,
    name = name,
    rows = rows,
    heightPercent = heightPercent,
)

/** 两行：a/b 各 0.5；c 独占 1.0。 */
internal fun twoRowModel(): LayoutModel = testModel(
    listOf(
        listOf(testKey("a"), testKey("b")),
        listOf(testKey("c", width = 1.0)),
    ),
)

internal fun opsJson(vararg texts: String): JsonArray =
    JsonArray(texts.map { Json.parseToJsonElement(it).jsonObject })

internal fun opJson(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
