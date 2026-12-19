// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.feedback.ThemeSoundActions
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.pack.ThemeKeySoundsParser

/** Converts generated .cskin sound declarations without decoding or playing audio. */
internal object ExternalSkinSoundConverter {
    data class Result(
        val refs: Map<String, String>,
        val actions: Map<String, String>,
        val files: Map<String, ByteArray>,
    )

    fun convert(
        keySound: LayoutImport.YamlNode?,
        readFile: (String) -> ByteArray?,
        issue: (String) -> Unit,
    ): Result {
        val config = keySound.map() ?: return Result(emptyMap(), emptyMap(), emptyMap())
        val refs = LinkedHashMap<String, String>()
        val actions = LinkedHashMap<String, String>()
        val files = LinkedHashMap<String, ByteArray>()
        val sourceRefs = LinkedHashMap<String, String>()
        fun importFile(file: String, stem: String): String? {
            sourceRefs[file]?.let { return it }
            if (!ThemeKeySoundsParser.isSafeRelativeSoundRef(file) ||
                !ThemeKeySoundsParser.isSupportedSoundExtension(file)
            ) {
                issue("按键音路径或格式不支持，丢弃：$file")
                return null
            }
            val data = readFile("sound/$file") ?: readFile("sounds/$file") ?: readFile(file)
            if (data == null || data.isEmpty()) {
                issue("按键音文件缺失或为空，丢弃：$file")
                return null
            }
            val ref = "sounds/$stem.${file.substringAfterLast('.').lowercase()}"
            files[ref] = data
            sourceRefs[file] = ref
            return ref
        }
        for ((source, tier) in listOf("input" to "click", "delete" to "delete", "system" to "modifier")) {
            val file = config[source].scalar()?.takeIf { it.isNotBlank() } ?: continue
            importFile(file, tier)?.let { refs[tier] = it }
        }
        val declarations = (config["actions"] as? LayoutImport.ListNode)?.items.orEmpty()
        for ((index, node) in declarations.withIndex()) {
            if (index >= ThemeSoundActions.MAX_ACTIONS) {
                issue("逐动作按键音超出上限 ${ThemeSoundActions.MAX_ACTIONS}，剩余声明未导入")
                break
            }
            val declaration = node.map() ?: continue
            val file = declaration["url"].scalar()?.takeIf { it.isNotBlank() } ?: continue
            val selector = selector(declaration["action"])
            if (selector == null) {
                issue("逐动作按键音动作不支持，丢弃第 ${index + 1} 项")
                continue
            }
            importFile(file, "action-$index")?.let { ref ->
                // Resolve duplicate selectors deterministically in declaration order.
                if (selector !in actions) actions[selector] = ref
            }
        }
        // A duplicate selector can introduce an unused file; do not emit orphan entries.
        val used = (refs.values + actions.values).toSet()
        return Result(refs, actions, files.filterKeys { it in used })
    }

    private fun selector(action: LayoutImport.YamlNode?): String? {
        action.scalar()?.let { return ThemeSoundActions.fromPeerName(it) }
        val fields = action.map() ?: return null
        fields["character"].scalar()?.let { return ThemeSoundActions.character(it) }
        fields["symbol"].scalar()?.let { return ThemeSoundActions.character(it) }
        fields["keyboardType"].scalar()?.let { return ThemeSoundActions.keyboardType(it) }
        (fields["shortcut"].scalar() ?: fields["shortcutCommand"].scalar())?.let {
            return ThemeSoundActions.fromPeerName(it)
        }
        return null
    }

    private fun LayoutImport.YamlNode?.map(): Map<String, LayoutImport.YamlNode>? =
        (this as? LayoutImport.MapNode)?.entries?.toMap()

    private fun LayoutImport.YamlNode?.scalar(): String? = (this as? LayoutImport.Scalar)?.text
}
