package com.jobeen.hime.engine

/**
 * §3.2-16 整句重排：字母键首键的上文读取门控与上文编码（纯函数）。
 *
 * 上文 = 光标前已上屏的文字，只在开始新一轮组词的那一键读取；
 * 打到一半不读、不换。null = 未知（密码框／读不到／上一轮未打
 * 完），原生侧收到空串即分数不变；空输入框编为 "\u001E"，原生
 * 侧按句首算。编码点只此一处：Kotlin 侧编好再经 JNI 存入原生层。
 */

/** 上文窗口：光标前 16 字（与原生 ParseLeftContext 的窗口一致）。 */
const val LEFT_CONTEXT_CHARS = 16

/** 英文方案 id：该方案下字母键不读上文（另见 ascii_mode 门）。 */
const val ENGLISH_SCHEMA_ID = "wanxiang_english"

/** 上文编码：null 编为空串（未知），否则 "\u001E" + 文本。 */
fun encodeLeftContext(leftContext: String?): String =
    if (leftContext == null) "" else "\u001E$leftContext"

/**
 * 是否中文方案：只排除已知英文方案 id。未知 id（取不到当前方案
 * 时为空串）不按英文处理——读到的上文只在带 t9/context_weight
 * 的方案里被消费，英文方案没有该配置，误读无害。
 */
fun isChineseSchema(schemaId: String): Boolean = schemaId != ENGLISH_SCHEMA_ID

/** 字母键首键的上文决策：是否读、是否写、还是不动已存的上文。 */
enum class LeftContextDecision {
    /** 组字非空（打到一半）：不动已存的上文。 */
    SKIP,

    /** 新一轮组词但不读上文（密码框／ASCII 模式／非中文方案）：存入未知。 */
    SET_NULL,

    /** 新一轮组词：读一次光标前文（读不到时存入未知）。 */
    READ,
}

/**
 * 字母键首键的上文决策（纯函数；[beforeCursorText] 的读取在调用
 * 方做，见 RimeEngine.sendLetterKeyJob）。
 */
fun decideLeftContext(
    hasComposition: Boolean,
    isChineseSchema: Boolean,
    isAsciiMode: Boolean,
    isPasswordField: Boolean,
): LeftContextDecision = when {
    hasComposition -> LeftContextDecision.SKIP
    isPasswordField || isAsciiMode || !isChineseSchema -> LeftContextDecision.SET_NULL
    else -> LeftContextDecision.READ
}
