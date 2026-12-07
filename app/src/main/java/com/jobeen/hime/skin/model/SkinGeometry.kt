package com.jobeen.hime.skin.model

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * 皮肤几何与类型注册（自 SkinModel.kt 迁出的活声明；
 * 配色／键盘类型等活代码在用）。
 */

/** 校验问题（逐项进导入报告，无静默项；详设 §3.1）。 */
data class SkinIssue(
    val path: String,
    val kind: Kind,
    val detail: String,
    /**
     * 机器可读码（如 `no_chinese_page`）：直读器/导入器按码判定与展示；
     * 空 = 未分类（定稿前的旧口径只填 path/kind/detail）。
     */
    val code: String = "",
    /**
     * 模板参数（G3-P2-2）：展示方按 [code] 取 strings.xml 格式串解析时
     * 用；[detail] 仍是旧口径直存文案（未抽资源的站位与备份记录用）。
     */
    val args: List<Any> = emptyList(),
    /**
     * 展示模板（第七遍 G3-P2-3）：strings.xml 串 id；带模板时展示方
     * 以模板＋[args] 解析，[detail] 为空（与 YamlIssue 同款口径）。
     */
    @StringRes val template: Int? = null,
) {
    /** 非组合期解析（有模板时以模板为准，否则回落直存文案）。 */
    fun text(resources: Resources): String =
        template?.let { resources.getString(it, *args.toTypedArray()) } ?: detail

    /** 组合期解析（与 [text] 同值；组合内用此函数，不经 Context 读资源）。 */
    @Composable
    fun text(): String =
        template?.let { stringResource(it, *args.toTypedArray()) } ?: detail

    enum class Kind {
        /** 已知字段取值损坏，已按优先级链回填下一级（定稿九.2）。 */
        FIELD_FALLBACK,

        /** 已知但当前批次未支持的段落：保留原文、不应用（定稿三.2）。 */
        RETAINED_INACTIVE,

        /** 资源引用无效（缺失/类型错），该引用已回退（定稿七.3/九.4）。 */
        RESOURCE_FALLBACK,

        /** 其他需明示事项（不改变生效结果）。 */
        INFO,

        /** 整包/整项拒收：无可用回落（直读器整包拒收、导入失败）。 */
        REJECTED,
    }
}

/**
 * 内置键盘类型名（skin.json `keyboards` 表的保留键；其余任意非空
 * 键均为自定义类型，与方案正交——类型切换不改方案，方案切换
 * 不改类型）。手机竖/横屏两方向共用此表，不分设备形态。
 */
object KeyboardTypes {
    const val ALPHABETIC = "alphabetic"
    const val PINYIN = "pinyin"
    const val EMOJIS = "emojis"
    const val IMAGES = "images"
    const val NUMERIC = "numeric"
    const val NUMBER_PAD = "numberPad"
    const val SYMBOLIC = "symbolic"

    /** 7 个内置类型。 */
    val BUILTIN: Set<String> = setOf(
        ALPHABETIC, PINYIN, EMOJIS, IMAGES, NUMERIC, NUMBER_PAD, SYMBOLIC,
    )

    /** 主键盘类型：中英切换只在这两者之间往返。 */
    val MAIN: Set<String> = setOf(PINYIN, ALPHABETIC)

    /**
     * 临时类型：只活在当前一次附着内，永不写持久化，收起或
     * 切走即复位（不跨收起、不进 last 往返链）。目前仅此一名；
     * 其它 temp_ 前缀名不具此语义（按普通自定义类型处理）。
     */
    const val TEMP_PINYIN = "temp_pinyin"

    /** 工具类型（keyboards 表条目，非键盘类）：布局切换板 / 返回路径板 / 悬浮面板。 */
    const val LAYOUT_SWITCH = "layoutSwitch"
    const val RETURN_PATH = "returnPath"
    const val FLOAT_PANEL = "floatPanel"

    /** 工具类型集（表条目口径；绑定布局时走通用布局键盘，无绑定时走内置工具板）。 */
    val TOOL: Set<String> = setOf(LAYOUT_SWITCH, RETURN_PATH, FLOAT_PANEL)

    fun isTemp(type: String?): Boolean = type == TEMP_PINYIN
}
