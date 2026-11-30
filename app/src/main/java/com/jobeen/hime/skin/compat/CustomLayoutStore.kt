// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import android.content.Context
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.alphabetKey
import com.jobeen.hime.input.keyboard.key.commitKey
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File
import kotlinx.serialization.json.JsonObject

/**
 * 自定义布局存储：布局 JSON 落盘 `filesDir/hime-layouts/<id>.json`
 * （原子写、单文件上限 1MB、id 白名单），背景图落盘 `<id>.bg`。
 * 读取缺失/非法返回 null，绝不抛异常拖垮输入进程。
 * 键盘构建经 [keyDefs] 把 CompatLayout 转成出厂同一条 KeyDef 路径，
 * 手势引擎零改动。
 */
object CustomLayoutStore {

    private const val DIR = "hime-layouts"
    private const val MAX_FILE_BYTES = 1024L * 1024L
    private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")

    fun isValidId(id: String): Boolean = ID_PATTERN.matches(id)

    private fun dir(context: Context): File = File(context.filesDir, DIR)

    private fun fileFor(context: Context, id: String): File? =
        if (isValidId(id)) File(dir(context), "$id.json") else null

    private fun bgFileFor(context: Context, id: String): File? =
        if (isValidId(id)) File(dir(context), "$id.bg") else null

    fun save(context: Context, layout: CompatLayout): Boolean {
        val file = fileFor(context, layout.layoutId) ?: return false
        return runCatching {
            AtomicFiles.write(file, CustomLayoutJson.toJson(layout))
            true
        }.getOrDefault(false)
    }

    fun load(context: Context, id: String): CompatLayout? {
        val file = fileFor(context, id) ?: return null
        return runCatching {
            if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
            CustomLayoutJson.fromJson(file.readText(Charsets.UTF_8), id)
        }.getOrNull()
    }

    /**
     * F06 可视化布局编辑器的存取：[LayoutModel] 经 [LayoutModelJson]
     * 落盘（同一目录、同一 1MB 上限、同一原子写）。旧文件（只有
     * label/text/width）同样可读（读入时归一宽度、tap 回落为输入
     * 标签文字，问题记在返回的 issues 里）；保存一律写新形状。
     */
    fun saveModel(context: Context, model: LayoutModel, baseTree: JsonObject? = null): Boolean {
        val file = fileFor(context, model.layoutId) ?: return false
        return runCatching {
            AtomicFiles.write(file, LayoutModelJson.encode(model, baseTree))
            true
        }.getOrDefault(false)
    }

    fun loadModel(context: Context, id: String): LayoutModelJson.DecodedLayout? {
        val file = fileFor(context, id) ?: return null
        return runCatching {
            if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
            LayoutModelJson.decode(file.readText(Charsets.UTF_8), id)
        }.getOrNull()
    }

    fun delete(context: Context, id: String): Boolean {
        val file = fileFor(context, id) ?: return false
        return runCatching {
            val ok = !file.exists() || file.delete()
            bgFileFor(context, id)?.delete()
            ok
        }.getOrDefault(false)
    }

    fun listIds(context: Context): List<String> {
        return runCatching {
            dir(context).listFiles { f -> f.extension == "json" }
                ?.map { it.nameWithoutExtension }
                ?.filter { isValidId(it) }
                ?.sorted()
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    /** 背景字节落盘（装配时已取首个图片条目）。 */
    fun saveBackground(context: Context, id: String, bytes: ByteArray): Boolean {
        val file = bgFileFor(context, id) ?: return false
        if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) return false
        return runCatching {
            AtomicFiles.write(file, bytes)
            true
        }.getOrDefault(false)
    }

    fun loadBackground(context: Context, id: String): ByteArray? {
        val file = bgFileFor(context, id) ?: return null
        return runCatching {
            if (!file.isFile || file.length() > MAX_FILE_BYTES) return null
            file.readBytes()
        }.getOrNull()
    }

    /**
     * CompatLayout → 运行时 KeyDef 行：单字母上屏文本走字母键
     * （进组字），其余走提交键（直接上屏）；行宽按权重归一到行和 1.0。
     */
    fun keyDefs(layout: CompatLayout): List<List<KeyDef>> {
        return layout.rows.map { row ->
            val sum = row.sumOf { it.widthWeight.coerceAtLeast(0.1) }
                .takeIf { it > 0 } ?: 1.0
            row.map { key ->
                val text = key.text.ifBlank { key.label }
                val width = (key.widthWeight.coerceAtLeast(0.1) / sum).toFloat()
                    .coerceIn(0.05f, 0.95f)
                if (text.length == 1 && text[0] in 'a'..'z') {
                    alphabetKey(text, "")
                } else {
                    commitKey(text, percentWidth = width)
                }
            }
        }.filter { it.isNotEmpty() }
    }
}
