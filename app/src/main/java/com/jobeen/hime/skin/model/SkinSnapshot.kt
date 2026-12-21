// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

import androidx.annotation.StringRes
import com.jobeen.hime.skin.layout.LayoutModel
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * 统一皮肤快照（F10）：三种来源格式直读后的唯一中间形态，只读值对象。
 *
 * - 解析期（导入/激活）一次性建成并缓存；键盘热路径只 `peek()`，不解析、
 *   不扫目录、不解码大图；
 * - 来源文件永远是真相：[sourceHash] 变化即缓存失效重建；
 * - 布局半边复用现有 [LayoutModel]；外观半边见 [SkinStyle]；
 * - 只喂唯一的键盘渲染大脑（`LayoutModel` → KeyDef → 通用布局键盘），
 *   不另建渲染引擎。
 */
data class SkinSnapshot(
    /** 导入后分配的稳定 id（`skins/<id>/` 目录名），同时是布局 id：`custom:<id>` 即路由名。 */
    val skinId: String,
    val name: String,
    val source: SkinSource,
    /** 源文件 sha256（十六进制小写）：缓存失效依据。 */
    val sourceHash: String,
    /**
     * 快照代次。m14：同名字段两种语义，诊断时勿混读——
     * (a) 工厂快照（SkinSnapshotFactory）：持久化代次，存于
     * skins.json（SkinCatalog.Entry.generation），深浅翻转 +1、
     * 进程重启后继续；
     * (b) 编辑器 Store 快照（SkinSnapshotStore）：进程内计数
     * （generations 表），重启归零，仅诊断与缓存用，不作持久身份。
     * 本字段只说“该快照是第几代”，不说代次从哪来。
     */
    val generation: Int,
    val layout: LayoutModel,
    val style: SkinStyle,
    /** Fonts embedded in an imported keyboard-skin archive (face name -> asset id). */
    val skinFontFaces: List<SkinFontFace> = emptyList(),
    /** 精灵图表（M-R2）：sheet 资产逻辑 id → 子图名 → 帧；由皮肤 JSON
     * 顶层 `sprites` 节点解析（见 parseSpriteMaps），空 = 本皮肤无
     * 精灵图子图（KeyView 裁剪时按整图计，旧口径不变）。 */
    val spriteMaps: Map<String, Map<String, SpriteFrame>> = emptyMap(),
    /** 解包/提取后的资产目录（`skins/<id>/assets`）。 */
    val assetDir: File,
)

/** Conditions preserved from external key skin branches (ASCII mode / return-key type). */
@Serializable
data class SkinFaceCondition(
    val option: String? = null,
    val optionValue: Boolean? = null,
    val returnKeyTypes: Set<String> = emptySet(),
    val skinStateKey: String? = null,
    val skinStateValues: Set<String> = emptySet(),
) {
    fun matches(state: com.jobeen.hime.skin.runtime.InputStateSnapshot): Boolean {
        if (option != null) {
            val actual = if (option.equals("ascii_mode", ignoreCase = true)) state.asciiMode
                else option in state.options
            if (actual != (optionValue ?: true)) return false
        }
        if (returnKeyTypes.isNotEmpty() && state.returnKeyType?.uppercase() !in returnKeyTypes) return false
        if (skinStateKey != null) {
            val actual = state.skinStates[skinStateKey]
            if (skinStateValues.isEmpty()) {
                if (actual == null) return false
            } else if (actual !in skinStateValues) return false
        }
        return option != null || returnKeyTypes.isNotEmpty() || skinStateKey != null
    }
}

/** 皮肤来源格式。 */
enum class SkinSource {
    /** 皮肤包（ZIP 容器 + INI 几何 + 切图）。 */
    BDS,
    /** YAML 主题文件（嵌套主题模型：颜色/配色方案/预置键盘）。 */
    YAML_THEME,
    /** 外观/布局 JSON（布局文档 + 外观文档，内容嗅探识别）。 */
    APPEARANCE_JSON,
    /** Hime 自有布局 JSON（`rows[].keys[]`）。 */
    LAYOUT_JSON,
    /** 外部皮肤包（ZIP + `config.yaml` + `light/`/`dark/` 布局 YAML，可带单层目录前缀）。 */
    CSKIN,
}

/** A font file owned by this skin; it never modifies the user's global font preferences. */
@Serializable
data class SkinFontFace(
    /** Stable family alias used by imported labels; matching is case-insensitive. */
    val name: String,
    /** Relative path under the owning keyboard skin asset directory. */
    val assetId: String,
    val weight: Int? = null,
    /** Empty retains legacy unrestricted coverage; nonempty restricts the whole rendered label. */
    val ranges: List<SkinFontRange> = emptyList(),
)

/**
 * 直读器 issue 构造：复用既有 [SkinIssue]，code 串作机器可读码（测试/界面按
 * code 判定），kind 按既有枚举语义映射；整包拒收类用 [SkinIssue.Kind.REJECTED]。
 */
internal fun skinReadIssue(
    code: String,
    detail: String,
    path: String = "",
    args: List<Any> = emptyList(),
    @StringRes template: Int? = null,
): SkinIssue {
    // FMT-m25：kind 分类补全——映射/页面丢失类进 RETAINED_INACTIVE，
    // 字段回落类进 FIELD_FALLBACK，资源缺失类进 RESOURCE_FALLBACK；
    // 仍无分类的才落 INFO（新 code 须在此登记，不得静默落 INFO）。
    val kind = when (code) {
        "invalid_archive", "no_chinese_page", "no_usable_variant", "too_few_keys",
        "yaml_parse_failed", "json_decode_failed", "unknown_format", "empty_file",
        "file_too_large", "background_type_unknown",
        "staging_failed", "import_failed" -> SkinIssue.Kind.REJECTED
        "action_unsupported", "unknown_action", "unknown_page_target",
        "action_missing_value", "ascii_value_ignored", "merged_codes_skipped",
        "candidate_bar_missing", "image_background_unresolved",
        "unknown_keys_dropped",
        "style_stored_pending_layout",
        "auxiliary_area_retained", "height_percent_not_in_wire",
        "patch_of_not_in_wire", "action_no_wire_equivalent",
        "page_switch_unsupported", "unmapped_function_key", "unmapped_click",
        "long_press_delay_ignored", "wire_input_empty_schema",
        "unsupported_merge_key", "layout_field_not_in_wire" -> SkinIssue.Kind.RETAINED_INACTIVE
        "bad_image_name", "bad_image", "bad_image_ref", "bad_sprite_rect",
        "missing_resource", "image_too_large", "too_many_images",
        "asset_write_failed" -> SkinIssue.Kind.RESOURCE_FALLBACK
        "bad_panel_size", "invalid_color_value", "unresolved_color_alias",
        "unsupported_sections_skipped", "background_image_guessed",
        "back_style_truncated", "layout_decode_issue",
        "info_missing" -> SkinIssue.Kind.FIELD_FALLBACK
        "sensitive_actions_present", "cskin_convert_issue" -> SkinIssue.Kind.INFO
        else -> SkinIssue.Kind.INFO
    }
    return SkinIssue(path = path, kind = kind, detail = detail, code = code, args = args, template = template)
}

/** Parsed colour ramp for an imported linear keyboard-background gradient. */
@Serializable
data class SkinBackgroundGradient(
    val colors: List<String>,
    val direction: String = "vertical",
)

/** 外观半边：颜色、深浅变体、字体、圆角、间距、候选栏、资产、具名键面样式。 */
@Serializable
data class SkinStyle(
    /** 角色名 -> `#RRGGBB`（浅色槽）。外观 JSON 的角色名见 [COLOR_ROLES]。 */
    val colors: Map<String, String> = emptyMap(),
    /** 深色槽；空 = 无深色变体（深色时回落浅色槽）。 */
    val darkColors: Map<String, String> = emptyMap(),
    /** 背景图资产逻辑 id（经图片存储解析）；null = 无背景图。 */
    val backgroundImage: String? = null,
    /** 深色背景图资产逻辑 id；null = 跟随浅色背景。 */
    val darkBackgroundImage: String? = null,
    /** Vertical alignment of 外观 v2 background images (`top`, `center`, `bottom`). */
    val backgroundImageAlign: String? = null,
    val darkBackgroundImageAlign: String? = null,
    /** 背景纯色 `#RRGGBB`；null = 无指定（走主题默认背景）。 */
    val backgroundColor: String? = null,
    /** Dark-variant solid background; null follows [backgroundColor]. */
    val darkBackgroundColor: String? = null,
    /** Full linear gradient background, retained as ordered stops and direction. */
    val backgroundGradient: SkinBackgroundGradient? = null,
    /** Dark-variant gradient; null follows [backgroundGradient]. */
    val darkBackgroundGradient: SkinBackgroundGradient? = null,
    /** Source variants own their complete background; null means no image/gradient in that mode. */
    val explicitBackgroundVariants: Boolean = false,
    /**
     * M-U7：背景模糊半径（dp，0–25；null = 未指定、走回退链）与
     * 背景亮度乘子（0–2；null = 未指定、走回退链）。包 JSON 定的是
     * 默认值，编辑器覆盖层写的是改动值，两者不冲突。
     */
    val backgroundBlurRadius: Double? = null,
    val backgroundBrightness: Double? = null,
    /**
     * 点九表面图开关（主题编辑器候选栏页；null = 未指定、走包/基线值）：
     * true = 候选药丸/悬浮候选底画表面图并按点九切片，false = 表面图
     * 整图拉伸（无表面图时两开关都不改纯色渲染）。表面图资产 id 见
     * [candidateSurfaceImage] / [floatingSurfaceImage]。
     */
    val candidateBarUsesNinePatch: Boolean? = null,
    val floatingCandidatesUseNinePatch: Boolean? = null,
    /** 候选表面图资产逻辑 id（包内相对路径或皮肤资产 id）；null = 无表面图。 */
    val candidateSurfaceImage: String? = null,
    /** 悬浮候选表面图资产逻辑 id；null = 无表面图。 */
    val floatingSurfaceImage: String? = null,
    val typography: Typography = Typography(),
    /** External page's candidate and preedit configuration. */
    val externalPanel: ExternalPanelStyle? = null,
    val keycap: Keycap = Keycap(),
    val spacing: Spacing = Spacing(),
    /** 具名键面样式（键样式名 -> 面色等角色取值）；空 = 本皮肤无单键样式。 */
    val keyStyles: Map<String, KeyFaceStyle> = emptyMap(),
    /**
     * SK-N2 按键动效（主题级，皮肤 JSON 顶层 `keyAnimation` /
     * `spaceAnimation` / `animations` 表解析结果；装配见
     * [com.jobeen.hime.skin.editor.KeyAnimationApplier]）：
     * - [keyAnimation]：全部键的默认按压缩放规格（null = 未声明）；
     * - [spaceAnimation]：仅空格键，出现即整体取代通用规格（含
     *   enabled=false 的显式关闭）；
     * - [animations]：动效表（名 → 定义），键样式的 `animations`
     *   名单经此表解析为逐键定义列表。
     * @Transient：模型类型非 @Serializable，由直读器手工填充，
     * 不参与 SkinStyle 的 kotlinx 编解码。
     */
    @Transient
    val keyAnimation: KeyAnimationSpec? = null,
    @Transient
    val spaceAnimation: KeyAnimationSpec? = null,
    @Transient
    val animations: Map<String, KeyAnimationDef> = emptyMap(),
    /** Keyboard-level decoration layers (keyboardStyle decorations), drawn over the card. */
    val decorations: List<CskinSkinLayer> = emptyList(),
) {
    @Serializable
    data class Typography(
        val keySize: Double? = null,
        val secondarySize: Double? = null,
        val candidateSize: Double? = null,
        val family: String? = null,
        val weight: String? = null,
    )

    @Serializable
    data class Keycap(
        val cornerRadius: Double? = null,
        val borderWidth: Double? = null,
        val shadow: String? = null,
        /** 阴影尺寸（dp；E11 编辑器用，null = 未指定/关闭）。 */
        val shadowDp: Double? = null,
        /** 阴影纵向偏移（dp；E11 编辑器用，null = 未指定/0）。 */
        val shadowDyDp: Double? = null,
    )

    @Serializable
    data class Spacing(
        val visualInsetX: Double? = null,
        val visualInsetY: Double? = null,
    )

    /**
     * 单键样式的一组角色取值（角色名 -> 颜色/数值字符串，按原值保留）。
     *
     * 逐键点九贴图（§3.2-6）：四槽实为“常态／按压 + 左连／右连选型”，
     * 不是四个独立态；选型优先级 按压 > 左连 > 右连 > 常态（见
     * [KeyFaceStyle.imageFor]，首个非空胜出；左右皆连时左连胜出）。
     * 禁用态只有整体透明度 0.3 一种表现（KeyView.setEnabled），无贴图／
     * 颜色分支；选中态是候选的概念，键面没有“选中”态，无贴图／颜色
     * 分支。补禁用／选中贴图槽位是格式扩展，不在本修复批。
     * 颜色面（[values]）与贴图面互不取代：有贴图时贴图盖在颜色键面之上，
     * 无贴图/解码失败时颜色键面即回退（KeyView 面层口径）。
     */
    @Serializable
    data class KeyFaceStyle(
        val values: Map<String, String> = emptyMap(),
        /** 常态点九贴图。 */
        val normalImage: SkinImageRef? = null,
        /** 按压态点九贴图；null = 按压回落连通/常态选型。 */
        val pressedImage: SkinImageRef? = null,
        /** 左连点九贴图：本键与左邻键贴图相接时用（左缘无缝）。 */
        val leftConnectedImage: SkinImageRef? = null,
        /** 右连点九贴图：本键与右邻键贴图相接时用（右缘无缝）。 */
        val rightConnectedImage: SkinImageRef? = null,
        /** Ordered geometry and image layers from imported keyboard skins. */
        val layers: List<CskinSkinLayer> = emptyList(),
        /**
         * SK-N2：本键样式的动效名（经皮肤级 `animations` 表解析为
         * 定义列表；查无名丢弃）。BDS/外观直读目前不填（来源格式无
         * 动效声明），由后续直读器或编辑器填。
         */
        val animations: List<String> = emptyList(),
        /** Image fit is part of the face, including when the same image is reused. */
        val normalImageContentMode: ImageContentMode? = null,
        /** null follows the normal face mode. */
        val pressedImageContentMode: ImageContentMode? = null,
        /** Full conditional visual face overrides, ordered as declared by the source. */
        val conditionalVariants: List<KeyFaceVariant> = emptyList(),
    ) {
        /** 四态任一贴图已配（连通判定用：邻键有图才有缝可接）。 */
        fun hasAnyImage(): Boolean =
            normalImage != null || pressedImage != null ||
                leftConnectedImage != null || rightConnectedImage != null

        /**
         * 按态选图（已定口径）：按压 > 左连 > 右连 > 常态，首个非空胜出；
         * 左右皆连时左连胜出（中段键无专属变体，不另设）。
         * 全空返回 null（调用方回落颜色键面）。
         */
        fun imageFor(
            pressed: Boolean,
            leftConnected: Boolean,
            rightConnected: Boolean,
        ): SkinImageRef? {
            if (pressed) pressedImage?.let { return it }
            if (leftConnected) leftConnectedImage?.let { return it }
            if (rightConnected) rightConnectedImage?.let { return it }
            return normalImage
        }

        fun imageContentModeFor(pressed: Boolean): ImageContentMode? =
            if (pressed && pressedImage != null) pressedImageContentMode ?: normalImageContentMode
            else normalImageContentMode
    }

    @Serializable
    data class KeyFaceVariant(
        val condition: SkinFaceCondition,
        val values: Map<String, String> = emptyMap(),
        val normalImage: SkinImageRef? = null,
        val pressedImage: SkinImageRef? = null,
        val layers: List<CskinSkinLayer> = emptyList(),
        val normalImageContentMode: ImageContentMode? = null,
        val pressedImageContentMode: ImageContentMode? = null,
        val overridesBackground: Boolean = false,
        val overridesForeground: Boolean = false,
    )

    /**
     * 取对应深浅的颜色表（缺失角色调用方用基线值回落，不在此抛错）。
     * M-F5：深色槽为空 = 无深色变体，回落浅色槽（与字段文档一致）。
     */
    fun colorsFor(dark: Boolean): Map<String, String> =
        if (dark && darkColors.isNotEmpty()) darkColors else colors

    private fun hasDarkBackground(): Boolean =
        darkBackgroundColor != null || darkBackgroundImage != null || darkBackgroundGradient != null

    /** A declared background replaces every background kind inherited from the base scheme. */
    fun hasBackgroundFor(dark: Boolean): Boolean = explicitBackgroundVariants ||
        dark && hasDarkBackground() || backgroundColor != null || backgroundImage != null || backgroundGradient != null

    fun backgroundColorFor(dark: Boolean): String? =
        if (dark) darkBackgroundColor ?: backgroundColor.takeUnless { explicitBackgroundVariants || hasDarkBackground() } else backgroundColor

    fun backgroundImageFor(dark: Boolean): String? =
        if (dark) darkBackgroundImage ?: backgroundImage.takeUnless { explicitBackgroundVariants || hasDarkBackground() } else backgroundImage

    fun backgroundGradientFor(dark: Boolean): SkinBackgroundGradient? =
        if (dark) darkBackgroundGradient ?: backgroundGradient.takeUnless { explicitBackgroundVariants || hasDarkBackground() } else backgroundGradient

    fun backgroundImageAlignFor(dark: Boolean): String? =
        if (dark) darkBackgroundImageAlign ?: backgroundImageAlign.takeUnless { explicitBackgroundVariants || hasDarkBackground() } else backgroundImageAlign

    /**
     * 角色级合并：[patch] 非空的角色/字段覆盖 [base]，空 = 不覆盖。
     * 覆盖层文件是“补丁”时用 JSON 级深合并（见 AppearanceJsonMerge）；
     * 本函数用于两个完整样式的合成。
     */
    fun mergedOver(base: SkinStyle): SkinStyle = SkinStyle(
        colors = base.colors + colors,
        darkColors = base.darkColors + darkColors,
        backgroundImage = backgroundImage ?: base.backgroundImage.takeUnless { explicitBackgroundVariants },
        darkBackgroundImage = darkBackgroundImage ?: base.darkBackgroundImage.takeUnless { explicitBackgroundVariants },
        backgroundImageAlign = backgroundImageAlign ?: base.backgroundImageAlign.takeUnless { explicitBackgroundVariants },
        darkBackgroundImageAlign = darkBackgroundImageAlign ?: base.darkBackgroundImageAlign.takeUnless { explicitBackgroundVariants },
        backgroundColor = backgroundColor ?: base.backgroundColor.takeUnless { explicitBackgroundVariants },
        darkBackgroundColor = darkBackgroundColor ?: base.darkBackgroundColor.takeUnless { explicitBackgroundVariants },
        backgroundGradient = backgroundGradient ?: base.backgroundGradient.takeUnless { explicitBackgroundVariants },
        darkBackgroundGradient = darkBackgroundGradient ?: base.darkBackgroundGradient.takeUnless { explicitBackgroundVariants },
        explicitBackgroundVariants = explicitBackgroundVariants || base.explicitBackgroundVariants,
        backgroundBlurRadius = backgroundBlurRadius ?: base.backgroundBlurRadius,
        backgroundBrightness = backgroundBrightness ?: base.backgroundBrightness,
        candidateBarUsesNinePatch = candidateBarUsesNinePatch ?: base.candidateBarUsesNinePatch,
        floatingCandidatesUseNinePatch = floatingCandidatesUseNinePatch
            ?: base.floatingCandidatesUseNinePatch,
        candidateSurfaceImage = candidateSurfaceImage ?: base.candidateSurfaceImage,
        floatingSurfaceImage = floatingSurfaceImage ?: base.floatingSurfaceImage,
        typography = Typography(
            keySize = typography.keySize ?: base.typography.keySize,
            secondarySize = typography.secondarySize ?: base.typography.secondarySize,
            candidateSize = typography.candidateSize ?: base.typography.candidateSize,
            family = typography.family ?: base.typography.family,
            weight = typography.weight ?: base.typography.weight,
        ),
        externalPanel = externalPanel ?: base.externalPanel,
        keycap = Keycap(
            cornerRadius = keycap.cornerRadius ?: base.keycap.cornerRadius,
            borderWidth = keycap.borderWidth ?: base.keycap.borderWidth,
            shadow = keycap.shadow ?: base.keycap.shadow,
            shadowDp = keycap.shadowDp ?: base.keycap.shadowDp,
            shadowDyDp = keycap.shadowDyDp ?: base.keycap.shadowDyDp,
        ),
        spacing = Spacing(
            visualInsetX = spacing.visualInsetX ?: base.spacing.visualInsetX,
            visualInsetY = spacing.visualInsetY ?: base.spacing.visualInsetY,
        ),
        keyStyles = base.keyStyles + keyStyles,
        // SK-N2：动效规格后到者胜出（补丁层覆盖基线）；动效表按名合并。
        keyAnimation = keyAnimation ?: base.keyAnimation,
        spaceAnimation = spaceAnimation ?: base.spaceAnimation,
        animations = base.animations + animations,
        decorations = decorations.ifEmpty { base.decorations },
    )

    /** 校验：返回全部问题（空 = 合法）。非法色值只记问题，不静默丢弃；null 字段 = 未指定，不校验。 */
    fun validate(): List<String> {
        val issues = mutableListOf<String>()
        externalPanel?.let { panel -> issues += panel.validate().map { "externalPanel.$it" } }
        for ((mode, table) in listOf("light" to colors, "dark" to darkColors)) {
            for ((role, value) in table) {
                if (role !in COLOR_ROLES) issues += "variants.$mode.colors.$role: 未知角色"
                if (!isValidHex(value)) issues += "variants.$mode.colors.$role: 非法色值 $value"
            }
        }
        // FMT-m24：backgroundColor 是自由字符串，须过 isValidHex
        //（AppearanceJsonReader 的 solid 背景色原样入库，未在此校验）。
        if (backgroundColor != null && !isValidHex(backgroundColor)) {
            issues += "backgroundColor: 非法色值 $backgroundColor"
        }
        if (darkBackgroundColor != null && !isValidHex(darkBackgroundColor)) {
            issues += "darkBackgroundColor: 非法色值 $darkBackgroundColor"
        }
        for ((field, value) in listOf(
            "backgroundImageAlign" to backgroundImageAlign,
            "darkBackgroundImageAlign" to darkBackgroundImageAlign,
        )) {
            if (value != null && value !in setOf("top", "center", "bottom")) issues += "$field: 非法对齐"
        }
        for ((field, gradient) in listOf(
            "backgroundGradient" to backgroundGradient,
            "darkBackgroundGradient" to darkBackgroundGradient,
        )) {
            if (gradient != null && (
                    gradient.colors.size !in 2..4 ||
                        gradient.direction !in setOf("vertical", "horizontal", "diagonal") ||
                        gradient.colors.any { !isValidHex(it) }
                    )) issues += "$field: 非法渐变"
        }
        fun range(name: String, value: Double?, range: ClosedFloatingPointRange<Double>) {
            if (value != null && value !in range) issues += "$name 越界"
        }
        range("typography.keySize", typography.keySize, 16.0..28.0)
        range("typography.secondarySize", typography.secondarySize, 10.0..16.0)
        range("typography.candidateSize", typography.candidateSize, 8.0..30.0)
        range("keycap.cornerRadius", keycap.cornerRadius, 0.0..16.0)
        range("keycap.borderWidth", keycap.borderWidth, 0.0..2.0)
        range("keycap.shadowDp", keycap.shadowDp, 0.0..8.0)
        range("keycap.shadowDyDp", keycap.shadowDyDp, 0.0..4.0)
        if (keycap.shadow != null && keycap.shadow != "none" && keycap.shadow != "subtle") {
            issues += "keycap.shadow 非法"
        }
        range("spacing.visualInsetX", spacing.visualInsetX, 0.0..6.0)
        range("spacing.visualInsetY", spacing.visualInsetY, 0.0..6.0)
        if (typography.weight != null && typography.weight !in setOf("regular", "medium", "semibold")) {
            issues += "typography.weight: 非法"
        }
        // 逐键贴图引用：空 file/image 只记问题（选型时按 null 计，不拒整包）。
        for ((name, faceStyle) in keyStyles) {
            fun checkRef(field: String, ref: SkinImageRef?) {
                if (ref != null && (ref.file.isBlank() || ref.image.isBlank())) {
                    issues += "keyStyles.$name.$field: 贴图引用为空"
                }
            }
            checkRef("normalImage", faceStyle.normalImage)
            checkRef("pressedImage", faceStyle.pressedImage)
            checkRef("leftConnectedImage", faceStyle.leftConnectedImage)
            checkRef("rightConnectedImage", faceStyle.rightConnectedImage)
            if (faceStyle.layers.size > 32) issues += "keyStyles.$name.layers: 图层过多"
            faceStyle.layers.forEachIndexed { index, layer ->
                if (layer.phase !in setOf("background", "foreground", "overlay")) {
                    issues += "keyStyles.$name.layers[$index].phase: 非法"
                }
                if (layer.type !in setOf("image", "geometry", "text")) {
                    issues += "keyStyles.$name.layers[$index].type: 非法"
                }
                checkRef("layers[$index].normalImage", layer.normalImage)
                checkRef("layers[$index].highlightImage", layer.highlightImage)
            }
            if (faceStyle.conditionalVariants.size > 32) issues += "keyStyles.$name.conditionalVariants: 状态分支过多"
            faceStyle.conditionalVariants.forEachIndexed { variantIndex, variant ->
                checkRef("conditionalVariants[$variantIndex].normalImage", variant.normalImage)
                checkRef("conditionalVariants[$variantIndex].pressedImage", variant.pressedImage)
                if (variant.layers.size > 32) issues += "keyStyles.$name.conditionalVariants[$variantIndex].layers: 图层过多"
                variant.layers.forEachIndexed { layerIndex, layer ->
                    if (layer.phase !in setOf("background", "foreground", "overlay") ||
                        layer.type !in setOf("image", "geometry", "text")) {
                        issues += "keyStyles.$name.conditionalVariants[$variantIndex].layers[$layerIndex]: 非法图层"
                    }
                    checkRef("conditionalVariants[$variantIndex].layers[$layerIndex].normalImage", layer.normalImage)
                    checkRef("conditionalVariants[$variantIndex].layers[$layerIndex].highlightImage", layer.highlightImage)
                }
            }
        }
        return issues
    }

    companion object {
        /**
         * 外观 JSON 的颜色角色全集（与外观文档的角色表一致）：
         * panel/key/control/accent/text/secondaryText/accentText/pressed/selected/border
         * ＋ specialKeyText/candidateText（E1 m6：audit 新增的两对
         * specialKeyText/control 与 candidateText/panel 所需，预设与
         * styleFromSchemes 均已出这两个角色，须进全集否则 validate
         * 判“未知角色”）。
         */
        val COLOR_ROLES: List<String> = listOf(
            "panel", "key", "control", "accent", "text",
            "secondaryText", "accentText", "pressed", "selected", "border",
            "specialKeyText", "candidateText",
        )

        /** #RRGGBB 或 #AARRGGBB（严格 # 前缀；0x 形式不在此口径，用 [parseSkinHexColor]）。 */
        fun isValidHex(value: String): Boolean {
            if (!value.startsWith("#")) return false
            val body = value.substring(1)
            if (body.length != 6 && body.length != 8) return false
            return body.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }

        /** 解析 #RRGGBB/#AARRGGBB 为 ARGB Int；非法返回 null（调用方保留基线值）。 */
        fun parseHex(value: String): Int? {
            if (!isValidHex(value)) return null
            val body = value.substring(1)
            val argb = if (body.length == 6) "FF$body" else body
            return argb.toLongOrNull(16)?.toInt()
        }

        /** 空样式：作壁纸取色的合并基线（壁纸样式本身是完整样式，合并后即自身）。 */
        val EMPTY: SkinStyle = SkinStyle()
    }
}

/**
 * 皮肤颜色值解析：接受 `#RRGGBB`、`#AARRGGBB`、`0xAARRGGBB`、`0xRRGGBB`；
 * 返回 ARGB Int；非法返回 null（调用方回落，不抛）。
 */
fun parseSkinHexColor(raw: String?): Int? {
    val v = raw?.trim() ?: return null
    if (v.isEmpty()) return null
    val hex = when {
        v.startsWith("#") -> v.substring(1)
        v.startsWith("0x", ignoreCase = true) -> v.substring(2)
        else -> return null
    }
    if (hex.length != 6 && hex.length != 8) return null
    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    val argb = if (hex.length == 6) "FF$hex" else hex
    return runCatching { argb.toLong(16).toInt() }.getOrNull()
}

/** ARGB Int → `#RRGGBB`（alpha 为 FF 时）或 `#AARRGGBB`。 */
fun formatSkinHexColor(argb: Int): String =
    if ((argb ushr 24) == 0xFF) "#%06X".format(argb and 0xFFFFFF)
    else "#%08X".format(argb)
