// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context

/**
 * F01 候选字卡（纯函数模型 + 懒加载数据源）。
 * 按上游候选字卡的候选详细模型实现：读音（词组最长
 * 匹配，单字回落单字读音表）／部首／笔画／拆字／笔顺（笔画形码
 * 转笔画字形）／Unicode（码点 + 区块）／五笔编码（五笔 86 单字表）。
 * 表文件见 `app/src/main/assets/candidate-card/hime-notes.txt`；
 * 无数据的项在行里如实显示 [NO_DATA]，不编造。
 * 读音不走预编辑约束（面板层暂不传 preedit，见 loader 注释）。
 */
object CandidateCardLoader {

    const val NO_DATA = "—"

    /** 字卡字段（供覆盖层按资源取标签；值由 [FieldRow.value] 给出）。 */
    enum class Field { READING, RADICAL, STROKES, PARTS, STROKE_ORDER, UNICODE, WUBI }

    data class FieldRow(val field: Field, val value: String)

    /** 单字字形数据（characters.tsv 一行：部首、笔画、拆字、笔顺形码）。 */
    data class CharacterShape(
        val radical: String,
        val strokeCount: Int,
        val parts: List<String>,
        val strokeOrder: String,
    )

    data class CharDetail(
        val character: String,
        val reading: String?,
        val shape: CharacterShape?,
        val wubiCode: String?,
    ) {
        /** 单字七项行（缺失项为 [NO_DATA]）。 */
        fun rows(): List<FieldRow> {
            val codePoint = character.codePointAt(0)
            return listOf(
                FieldRow(Field.READING, reading ?: NO_DATA),
                FieldRow(Field.RADICAL, shape?.radical?.ifBlank { null } ?: NO_DATA),
                FieldRow(Field.STROKES, shape?.strokeCount?.takeIf { it > 0 }?.toString() ?: NO_DATA),
                FieldRow(Field.PARTS, shape?.parts?.takeIf { it.isNotEmpty() }?.joinToString(" ") ?: NO_DATA),
                FieldRow(Field.STROKE_ORDER, shape?.strokeOrder?.ifBlank { null } ?: NO_DATA),
                FieldRow(Field.UNICODE, unicodeDescription(codePoint)),
                FieldRow(Field.WUBI, wubiCode?.ifBlank { null } ?: NO_DATA),
            )
        }
    }

    data class CandidateCard(
        val text: String,
        val phraseReading: String?,
        val characters: List<CharDetail>,
        val wubiCode: String?,
    )

    /** 字卡数据源：四张表各一次查找；assets 实现懒加载，单测可注假表。 */
    interface DataSource {
        fun characterRow(character: String): String?
        fun phraseReading(phrase: String): String?
        fun charReading(character: String): String?
        fun wubiCode(character: String): String?
    }

    class AssetDataSource(context: Context) : DataSource {
        private val appContext = context.applicationContext
        private val characters by lazy { CandidateCardTable.fromAssets(appContext, "candidate-card/characters.tsv") }
        private val phrases by lazy { CandidateCardTable.fromAssets(appContext, "candidate-card/phrase-pinyin.tsv") }
        private val charPinyin by lazy { CandidateCardTable.fromAssets(appContext, "candidate-card/char-pinyin.tsv") }
        private val wubi by lazy { CandidateCardTable.fromAssets(appContext, "candidate-card/wubi.tsv") }

        override fun characterRow(character: String): String? = characters?.lookup(character)
        override fun phraseReading(phrase: String): String? = phrases?.lookup(phrase)
        override fun charReading(character: String): String? = charPinyin?.lookup(character)
        override fun wubiCode(character: String): String? = wubi?.lookup(character)
    }

    private const val MAX_PHRASE_LENGTH = 10

    /**
     * 组装一张字卡；文本无汉字（字母／数字／符号／表情）时返回 null，
     * 调用方不弹卡。词组读音按最长匹配取词组表读音，单字回落单字
     * 读音表首读；单字卡的读音行展示该字全部读音（多音字不只给首读）。
     */
    fun load(source: DataSource, text: String): CandidateCard? {
        if (text.isBlank() || text.length > MAX_PHRASE_LENGTH) return null
        val characters = text.codePoints().toArray().map { String(Character.toChars(it)) }
        if (characters.none { isHan(it.codePointAt(0)) }) return null
        val readings = resolveReadings(source, characters)
        val details = characters.mapIndexedNotNull { index, character ->
            if (!isHan(character.codePointAt(0))) return@mapIndexedNotNull null
            CharDetail(
                character = character,
                reading = readings[index] ?: firstReading(source, character),
                shape = loadShape(source, character),
                wubiCode = source.wubiCode(character),
            )
        }
        if (details.isEmpty()) return null
        // 单字卡：读音行展示全部读音（多音字不只给首读）。
        val singleReadings = if (characters.size == 1) allReadings(source, text) else null
        val joinedSingle = singleReadings?.takeIf { it.size > 1 }?.joinToString(" / ")
        val finalDetails = if (joinedSingle != null) {
            details.map { it.copy(reading = joinedSingle) }
        } else {
            details
        }
        val phraseReading = if (joinedSingle != null) {
            joinedSingle
        } else {
            characters.mapIndexedNotNull { index, character ->
                when {
                    character.isBlank() -> null
                    isHan(character.codePointAt(0)) -> readings[index] ?: firstReading(source, character) ?: NO_DATA
                    else -> character
                }
            }.joinToString(" ").ifBlank { null }
        }
        val wubiCode = details.mapNotNull { it.wubiCode }.takeIf { it.size == details.size }
            ?.joinToString(" ")
        return CandidateCard(text, phraseReading, finalDetails, wubiCode)
    }

    /** 单字全部读音（char-pinyin.tsv 一行即 “ / ” 连接的全部读音）。 */
    fun allReadings(source: DataSource, character: String): List<String> =
        source.charReading(character)?.split(" / ")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    private fun firstReading(source: DataSource, character: String): String? =
        allReadings(source, character).firstOrNull()

    /** 词组读音解析：整词先查词组表，再按最长匹配逐段查，余下单字回落首读。 */
    private fun resolveReadings(source: DataSource, characters: List<String>): List<String?> {
        val result = arrayOfNulls<String>(characters.size)
        var start = 0
        while (start < characters.size) {
            if (!isHan(characters[start].codePointAt(0))) {
                start++
                continue
            }
            var runEnd = start + 1
            while (runEnd < characters.size && isHan(characters[runEnd].codePointAt(0))) runEnd++
            while (start < runEnd) {
                var end = minOf(start + MAX_PHRASE_LENGTH, runEnd)
                var readings: List<String>? = null
                while (end > start + 1) {
                    val phrase = characters.subList(start, end).joinToString("")
                    val match = source.phraseReading(phrase)
                    if (match != null) {
                        readings = match.split(' ')
                        break
                    }
                    end--
                }
                if (readings == null) {
                    result[start] = firstReading(source, characters[start])
                    start++
                } else {
                    readings.forEachIndexed { index, reading -> result[start + index] = reading }
                    start = end
                }
            }
        }
        return result.asList()
    }

    private fun loadShape(source: DataSource, character: String): CharacterShape? {
        val fields = source.characterRow(character)?.split('\t') ?: return null
        if (fields.size != 4) return null
        return CharacterShape(
            radical = fields[0],
            strokeCount = fields[1].toIntOrNull() ?: 0,
            parts = fields[2].split(' ').filter(String::isNotBlank),
            strokeOrder = fields[3].split(' ').mapNotNull(::strokeShape).joinToString(""),
        )
    }

    fun isHan(codePoint: Int): Boolean =
        Character.isIdeographic(codePoint) || cjkExtension(codePoint) != null

    /** Unicode 17 扩展区（与上游候选字卡同口径；系统自带表可能更旧）。 */
    fun cjkExtension(codePoint: Int): String? = when (codePoint) {
        in 0x3400..0x4DBF -> "A"
        in 0x20000..0x2A6DF -> "B"
        in 0x2A700..0x2B73F -> "C"
        in 0x2B740..0x2B81F -> "D"
        in 0x2B820..0x2CEAF -> "E"
        in 0x2CEB0..0x2EBEF -> "F"
        in 0x30000..0x3134F -> "G"
        in 0x31350..0x323AF -> "H"
        in 0x2EBF0..0x2EE5F -> "I"
        in 0x323B0..0x3347F -> "J"
        else -> null
    }

    fun unicodeDescription(codePoint: Int): String {
        val extension = cjkExtension(codePoint)
        val block = when {
            extension != null -> "中日韩统一表意文字扩展${extension}区"
            codePoint in 0x4E00..0x9FFF -> "中日韩统一表意文字"
            codePoint in 0xF900..0xFAFF -> "中日韩兼容表意文字"
            codePoint in 0x2F800..0x2FA1F -> "中日韩兼容表意文字补充"
            else -> Character.UnicodeBlock.of(codePoint)?.toString()?.replace('_', ' ') ?: "未知区块"
        }
        val point = "U+" + codePoint.toString(16).uppercase().padStart(4, '0')
        return "$point · $block"
    }

    private fun strokeShape(code: String): Char? = when (code) {
        "H" -> '一'
        "T" -> '㇀'
        "S" -> '丨'
        "SG" -> '亅'
        "P" -> '丿'
        "D" -> '丶'
        "N" -> '㇏'
        "HZ" -> '㇕'
        "HP" -> '㇇'
        "HG" -> '㇖'
        "HZG" -> '㇆'
        "HZT" -> '㇊'
        "HZW" -> '㇍'
        "HZZ" -> '㇅'
        "HXG" -> '⺄'
        "HZWG" -> '㇈'
        "HPWG" -> '㇌'
        "HZZP" -> '㇋'
        "HZZZG" -> '㇡'
        "HZZZ" -> '㇎'
        "SZ" -> '㇗'
        "SW" -> '㇄'
        "ST" -> '㇙'
        "SZP" -> 'ㄣ'
        "SZZ" -> '㇞'
        "SWG" -> '乚'
        "SZWG" -> '㇉'
        "PZ" -> '㇜'
        "PD" -> '㇛'
        "WG" -> '㇁'
        "XG" -> '㇂'
        "BXG" -> '㇃'
        else -> null
    }
}
