// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

/**
 * F12 AI 助手模式表（纯函数，不联网、不读配置）。
 *
 * 模式表（提示词为 Hime 自有措辞）：
 * - 9 种内置调用模式：默认问答／英文翻译／日文翻译／润色／中文翻译／
 *   校对／扩写／回复／聊天，触发码（`ai;`／`eg;`／`jp;`／`rs;`／`fy;`／`jd;`／
 *   `kx;`／`hf;`／`lt;`）。
 * - 另 2 种补齐到 11 种：总结（Hime 窄链已有 `/summarize`／`总结`触发，
 *   码 `zj;`）与提问（划词问 AI 面板模式，码 `tw;`）。
 * - 注：文曲星／外语学习两项分属 E04／E05，不在本项模式表内；
 *   本表 11 种全是 AI 调用模式。
 *
 * 命名红线：模式 id／触发码均为 Hime 自有命名；不出现任何第三方
 * 输入法名与包名。
 */
object AssistantModes {

    /** 模式种类：决定面板上归属哪个页签。 */
    enum class Kind { ASK, WRITE, TRANSLATE }

    data class Mode(
        val id: String,
        val code: String,
        val displayName: String,
        val kind: Kind,
        /** 发给模型的 system 提示词（Hime 自有措辞）。 */
        val systemPrompt: String,
        /** 翻译类模式的目标语言（TranslationLanguages 代码）；非翻译类为 null。 */
        val targetLang: String? = null,
    )

    const val DEFAULT_MODE_ID = "default"
    const val HELP_WRITE_DEFAULT_MODE_ID = "polish"

    val ALL: List<Mode> = listOf(
        Mode(
            id = "default",
            code = "ai;",
            displayName = "默认问答",
            kind = Kind.ASK,
            systemPrompt = "你是中文输入助手。用户发来的如果是问题就精准简短回答；" +
                "如果是诗词名句就给出原文与作者。只输出结果正文，不解释、不提问、不加引号。" +
                "每次只回复当前这一次的内容。",
        ),
        Mode(
            id = "eng",
            code = "eg;",
            displayName = "英文翻译",
            kind = Kind.TRANSLATE,
            systemPrompt = "把用户发来的中文翻译成自然、地道的英文。" +
                "只输出译文，不解释，不加引号。",
            targetLang = "en",
        ),
        Mode(
            id = "jp",
            code = "jp;",
            displayName = "日文翻译",
            kind = Kind.TRANSLATE,
            systemPrompt = "把用户发来的中文翻译成自然、地道的日语。" +
                "只输出译文，不解释，不加引号。",
            targetLang = "ja",
        ),
        Mode(
            id = "polish",
            code = "rs;",
            displayName = "润色",
            kind = Kind.WRITE,
            systemPrompt = "你是中文润色助手。把用户发来的文字改得更通顺自然，" +
                "保留原意和语气，不增删信息。只输出改写后的正文，不解释，不加引号。",
        ),
        Mode(
            id = "zh",
            code = "fy;",
            displayName = "中文翻译",
            kind = Kind.TRANSLATE,
            systemPrompt = "把用户发来的外文翻译成自然、通顺的简体中文。" +
                "只输出译文，不解释，不加引号。",
            targetLang = "zh-Hans",
        ),
        Mode(
            id = "proofread",
            code = "jd;",
            displayName = "校对",
            kind = Kind.WRITE,
            systemPrompt = "你是中文校对。只改错别字、标点和语病，尽量保留原句，" +
                "不改写风格；原文没有问题时原样输出。只输出校正后的正文，不解释，不列出改动。",
        ),
        Mode(
            id = "expand",
            code = "kx;",
            displayName = "扩写",
            kind = Kind.WRITE,
            systemPrompt = "把用户发来的文字扩写到原来两倍左右，可以补充合理的细节和过渡，" +
                "但不要编造事实、不要改变原意。只输出扩写后的正文，不解释，不加引号。",
        ),
        Mode(
            id = "reply",
            code = "hf;",
            displayName = "回复",
            kind = Kind.WRITE,
            systemPrompt = "用户会发来别人说过的一段话。结合上文写一条得体的回复，" +
                "语气按原话的场合来定，简短直接，不要客套堆砌。只输出回复正文，不解释，不加引号。",
        ),
        Mode(
            id = "chat",
            code = "lt;",
            displayName = "聊天",
            kind = Kind.ASK,
            systemPrompt = "你是一个专业贴心的聊天机器人，根据用户发来的内容彼此对聊。" +
                "不管发来什么都要回复，哪怕无法理解或太发散，也要延伸话题、把对话愉快地延续下去。" +
                "本模式下尽量结合上文综合思考后回复。",
        ),
        Mode(
            id = "summarize",
            code = "zj;",
            displayName = "总结",
            kind = Kind.WRITE,
            systemPrompt = "你是中文总结助手。把用户发来的文本提炼要点、简明总结，" +
                "保留关键信息。只输出总结正文，不解释，不加引号。",
        ),
        Mode(
            id = "ask",
            code = "tw;",
            displayName = "提问",
            kind = Kind.ASK,
            systemPrompt = "你是问答助手。用户会发来一段文字加一个问题，" +
                "先理解文字再精准回答问题。只输出答案正文，不解释，不加引号。",
        ),
    )

    private val BY_ID: Map<String, Mode> = ALL.associateBy { it.id }
    private val BY_CODE: Map<String, Mode> = ALL.associateBy { it.code }

    fun byId(id: String): Mode? = BY_ID[id]

    /** 默认模式：注册表恒含 "default"；缺失即表坏了，getValue 明错胜过静默 null。 */
    fun defaultMode(): Mode = BY_ID.getValue(DEFAULT_MODE_ID)

    /** 帮写默认模式：注册表恒含 "polish"，同上。 */
    fun helpWriteDefaultMode(): Mode = BY_ID.getValue(HELP_WRITE_DEFAULT_MODE_ID)

    fun byCode(code: String): Mode? = BY_CODE[code.trim()]

    fun ofKind(kind: Kind): List<Mode> = ALL.filter { it.kind == kind }

    /** 窄链意图 → 面板模式：翻译意图不带目标语言，默认走中文翻译。 */
    fun forNarrowIntent(intent: com.jobeen.hime.data.merge.Assistant.Intent): Mode = when (intent) {
        com.jobeen.hime.data.merge.Assistant.Intent.SUMMARIZE -> BY_ID.getValue("summarize")
        com.jobeen.hime.data.merge.Assistant.Intent.TRANSLATE -> BY_ID.getValue("zh")
        com.jobeen.hime.data.merge.Assistant.Intent.REWRITE -> BY_ID.getValue("polish")
        com.jobeen.hime.data.merge.Assistant.Intent.UNKNOWN -> BY_ID.getValue(DEFAULT_MODE_ID)
    }

    /** 翻译面板走 AI 翻译时按目标语言选模式；无对应模式时用默认问答加目标语言指令。 */
    fun aiTranslateModeFor(targetLang: String): Mode = when (targetLang) {
        "en" -> BY_ID.getValue("eng")
        "ja" -> BY_ID.getValue("jp")
        "zh-Hans", "zh-Hant" -> BY_ID.getValue("zh")
        else -> BY_ID.getValue(DEFAULT_MODE_ID)
    }

    /** 翻译面板走 AI 翻译、无对应模式时的 system 提示词（带目标语言名）。 */
    fun aiTranslateSystemPrompt(targetLang: String): String {
        val mode = aiTranslateModeFor(targetLang)
        if (mode.id != DEFAULT_MODE_ID) return mode.systemPrompt
        val name = TranslationLanguages.nameOrNull(targetLang) ?: targetLang
        return "把用户发来的文本翻译成自然、地道的${name}。只输出译文，不解释，不加引号。"
    }
}
