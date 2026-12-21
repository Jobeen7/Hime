// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import java.io.StringReader
import java.util.Collections
import java.util.IdentityHashMap
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.nodes.MappingNode
import org.yaml.snakeyaml.nodes.Node
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.SequenceNode
import org.yaml.snakeyaml.nodes.Tag

/**
 * Standard YAML syntax for compiled external skin pages and sprite tables.
 * Only inert maps, sequences and scalar values enter the existing skin model.
 * Composing nodes (rather than constructing Java objects) also preserves numeric
 * spellings such as hexadecimal colors and numeric-looking key labels.
 */
internal object ExternalSkinYaml {
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_DEPTH = 32
    private const val MAX_EXPANDED_NODES = 100_000
    private val scalarTags = setOf(Tag.STR, Tag.NULL, Tag.INT, Tag.FLOAT, Tag.BOOL, Tag.TIMESTAMP)

    fun parseTree(text: String): LayoutImport.YamlNode? {
        if (text.isBlank() || text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
        return runCatching {
            val options = LoaderOptions().apply {
                isAllowDuplicateKeys = false
                allowRecursiveKeys = false
                maxAliasesForCollections = 1000
                nestingDepthLimit = MAX_DEPTH
                codePointLimit = MAX_BYTES
                tagInspector = org.yaml.snakeyaml.inspector.TagInspector { false }
            }
            val root = Yaml(SafeConstructor(options)).compose(StringReader(text)) ?: return null
            Decoder().convert(root, 0)
        }.getOrNull()
    }

    private class Decoder {
        private var expanded = 0
        private val active = Collections.newSetFromMap(IdentityHashMap<Node, Boolean>())

        fun convert(node: Node, depth: Int): LayoutImport.YamlNode {
            require(depth <= MAX_DEPTH && ++expanded <= MAX_EXPANDED_NODES) { "YAML size limit" }
            require(active.add(node)) { "Recursive YAML alias" }
            try {
                return when (node) {
                    is ScalarNode -> {
                        require(node.tag in scalarTags) { "Unsupported YAML scalar tag" }
                        LayoutImport.Scalar(if (node.tag == Tag.NULL) "" else node.value)
                    }
                    is SequenceNode -> {
                        require(node.tag == Tag.SEQ) { "Unsupported YAML sequence tag" }
                        LayoutImport.ListNode(node.value.map { convert(it, depth + 1) })
                    }
                    is MappingNode -> mapping(node, depth)
                    else -> error("Unsupported YAML node")
                }
            } finally {
                active.remove(node)
            }
        }

        private fun mapping(node: MappingNode, depth: Int): LayoutImport.MapNode {
            require(node.tag == Tag.MAP) { "Unsupported YAML mapping tag" }
            val inherited = linkedMapOf<String, LayoutImport.YamlNode>()
            val explicit = linkedMapOf<String, LayoutImport.YamlNode>()
            var merged = false
            for (tuple in node.value) {
                val key = tuple.keyNode as? ScalarNode ?: error("Non-scalar YAML key")
                if (key.tag == Tag.MERGE) {
                    require(!merged) { "Duplicate YAML merge key" }
                    merged = true
                    // Earlier maps in a merge sequence take precedence. Explicit
                    // fields always win, regardless of where << appears in the file.
                    val maps = when (val value = tuple.valueNode) {
                        is MappingNode -> listOf(value)
                        is SequenceNode -> value.value.map {
                            it as? MappingNode ?: error("Invalid YAML merge source")
                        }
                        else -> error("Invalid YAML merge source")
                    }
                    for (source in maps) {
                        val decoded = convert(source, depth + 1) as LayoutImport.MapNode
                        decoded.entries.forEach { (name, value) -> inherited.putIfAbsent(name, value) }
                    }
                } else {
                    require(key.tag in scalarTags && !explicit.containsKey(key.value)) { "Invalid or duplicate YAML key" }
                    explicit[key.value] = convert(tuple.valueNode, depth + 1)
                }
            }
            inherited.putAll(explicit)
            return LayoutImport.MapNode(inherited.toList())
        }
    }
}
