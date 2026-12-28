package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import com.jobeen.hime.data.App
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.appearance.AppearanceStore
import com.jobeen.hime.skin.appearance.AppearanceStyleMapping
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.library.SkinColorMode as LibraryColorMode
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import com.jobeen.hime.skin.model.KeyboardHeightTiers
import com.jobeen.hime.skin.model.parseSkinHexColor
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.skin.runtime.SkinColorMode
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import com.jobeen.hime.skin.store.SkinSnapshotStore
import kotlinx.serialization.Serializable

object KeyboardColors {

    @Serializable
    enum class SurfaceStyle {
        Raised,
        Flat,
    }

    @Serializable
    data class ColorScheme(
        val keyBackground: Int,
        val keyPressed: Int,
        val keyBorderStroke: Int,
        val specialKeyBackground: Int,
        val specialKeyPressed: Int,
        val specialKeyBorderStroke: Int,
        val accentKeyBackground: Int,
        val accentKeyPressed: Int,
        val accentKeyBorderStroke: Int,
        val keyText: Int,
        val specialKeyText: Int,
        val accentKeyText: Int,
        val altText: Int,
        val background: Int,
        val surfaceStyle: SurfaceStyle = SurfaceStyle.Raised,
        val cornerRadius: Float = 5f,
        /** 按键边框宽（dp；皮肤无此字段时为 1）。 */
        val keyBorderWidthDp: Float = 1f,
        val keyHMargin: Float = 3f,
        val keyVMargin: Float = 4f,
        val panel: PanelColors,
        val pinner: PinnerColors,
        val toastBackground: Int = specialKeyBackground,
        val toastText: Int = keyText,
        /** 键盘背景图资产 id（null = 无背景图，纯色 background）。 */
        val backgroundImageAsset: String? = null,
        /** 背景图内容模式：fill / center / fit，默认 fill。 */
        val backgroundImageMode: String = "fill",
        /** Imported linear fill painted by the existing window background layer. */
        val backgroundGradient: SkinBackgroundGradient? = null,
        /** Theme image vertical alignment, when present. */
        val backgroundImageAlign: String? = null,
        /**
         * 背景图模糊半径（C1+C2，dp）：0 = 不模糊，钳制 0–25；
         * 缺失 = 0（旧包外观不变）。只在有背景图时生效
         * （无图时纯色底不模糊）。
         */
        val backgroundBlurRadiusDp: Float = 0f,
        /**
         * 背景图亮度乘子（C1+C2）：1 = 不变，钳制 0–2；
         * 缺失 = 1（旧包外观不变）。只在有背景图时生效
         * （无图时纯色底不调亮暗）。
         */
        val backgroundBrightness: Float = 1f,
        /** 玻璃拟态：半透明底 + 系统背景模糊（低版本回落半透明）。 */
        val glassEnabled: Boolean = false,
        /**
         * 主文字全局缩放（主题编辑器字号页；1 = 不缩放）。
         * 只由快照分支写入（快照字号 / 22sp 基线）；无快照时恒为 1，
         * 旧行为逐字节一致。
         */
        val keyTextScale: Float = 1f,
        /**
         * 候选主文字字号（sp，主题编辑器候选栏页滑杆 8–28，随主题走）：
         * null = 主题未指定，渲染回落 18dp 基线再乘用户候选缩放。
         */
        val candidateTextSizeSp: Float? = null,
        /**
         * 键阴影（主题编辑器阴影页；颜色 null 或大小 0 = 无阴影）。
         * 只由快照分支写入；无快照时恒关闭，旧渲染路径不变。
         */
        val keyShadowColor: Int? = null,
        val keyShadowDp: Float = 0f,
        val keyShadowDyDp: Float = 0f,
        /**
         * 按键副字/图标/空格独立配色（§3.2-7，包角色 `keyAltTextColor`
         * 等 8 项的方案槽位）：全部可空，null = 包/快照未指定，
         * 渲染一律读下方 `resolved*` 解析值，不直接读原始字段。
         * 旧包与旧快照无此 8 项时恒为 null，旧行为逐字节一致。
         */
        val keyAltText: Int? = null,
        val keyIcon: Int? = null,
        val altKeyIcon: Int? = null,
        val accentKeyIcon: Int? = null,
        val spaceKeyText: Int? = null,
        val spaceKeyIcon: Int? = null,
        val backspaceKeyText: Int? = null,
        val backspaceKeyIcon: Int? = null,
        /**
         * 回车两档底色（主题包可选角色 `enterKeyNeutralBackgroundColor` /
         * `enterKeyAccentBackgroundColor` 的方案槽位）：全部可空，
         * null = 包/快照未指定，渲染一律读下方 `resolved*` 解析值，
         * 不直接读原始字段。回落链保证两档永不透明：普通档回落
         * 重音键底色，蓝档回落重音键底色（包投影另给蓝档缺省蓝，
         * 见 ThemePack.toColorScheme）；旧包与旧快照无此两项时恒为
         * null，旧行为逐字节一致。
         */
        val enterKeyNeutralBackground: Int? = null,
        val enterKeyAccentBackground: Int? = null,
        /**
         * 回车两档前景（主题包可选角色 `enterKeyNeutralTextColor` /
         * `enterKeyAccentTextColor` 的方案槽位）：与两档底色成对。
         * null = 未指定，解析值回落同档图标色（普通档
         * [resolvedKeyIcon]、蓝档 [resolvedAccentKeyIcon]）——底色
         * 随档位变时前景必须同档决议，只换底不换前景会把蓝档前景
         * 压在普通档底上（暗红压深底对比度 1.15，看不见）。
         */
        val enterKeyNeutralText: Int? = null,
        val enterKeyAccentText: Int? = null,
        /**
         * 主题级键盘高度四档（M-R5/M-Y3，可选）：主题包 `keyboardHeight`
         * 的投影；null = 本主题不覆盖高度（回落布局四档 → App 设置）。
         * 只由包分支写入（见 ThemePack.toColorScheme）；旧包与旧快照
         * 无此项时恒为 null，旧行为逐字节一致。
         */
        val keyboardHeight: KeyboardHeightTiers? = null,
        /**
         * 皮肤指定几何（主题包 geometry 段的投影）：非空时按分层链
         * 「皮肤指定 > 用户全局 > 系统默认」压过用户圆角/键距设置；
         * null = 皮肤未指定，resolve 回落用户全局（旧行为不变）。
         * [cornerRadius]/[keyHMargin]/[keyVMargin] 本身仍是渲染读值，
         * resolve 在出口把覆盖值写回三者。
         */
        val cornerRadiusOverride: Float? = null,
        val keyHMarginOverride: Float? = null,
        val keyVMarginOverride: Float? = null,
    ) {
        /**
         * 回落解析值（来源仓同提交补丁同款回落链，字段名按 Hime
         * 口径映射）：`altKeyTextColor` 在 Hime 是 `specialKeyText`
         * （不是候选栏副文字 `altText`，后者来自 `candidateLabelColor`）。
         */
        val resolvedKeyAltText: Int get() = keyAltText ?: specialKeyText
        val resolvedKeyIcon: Int get() = keyIcon ?: keyText
        val resolvedAltKeyIcon: Int get() = altKeyIcon ?: specialKeyText
        val resolvedAccentKeyIcon: Int get() = accentKeyIcon ?: accentKeyText
        val resolvedSpaceKeyText: Int get() = spaceKeyText ?: keyText
        val resolvedSpaceKeyIcon: Int get() = spaceKeyIcon ?: resolvedKeyIcon
        val resolvedBackspaceKeyText: Int get() = backspaceKeyText ?: specialKeyText
        val resolvedBackspaceKeyIcon: Int get() = backspaceKeyIcon ?: resolvedAltKeyIcon
        val resolvedEnterKeyNeutralBackground: Int get() =
            enterKeyNeutralBackground ?: accentKeyBackground
        val resolvedEnterKeyAccentBackground: Int get() =
            enterKeyAccentBackground ?: accentKeyBackground
        val resolvedEnterKeyNeutralText: Int get() =
            enterKeyNeutralText ?: resolvedKeyIcon
        val resolvedEnterKeyAccentText: Int get() =
            enterKeyAccentText ?: resolvedAccentKeyIcon
        @Serializable
        data class PanelColors(
            val background: Int,
            val toolbarText: Int,
            val toolbarActived: Int,
            val toolbarIcon: Int,
            val candidateBackground: Int,
            val candidateText: Int,
            val candidateIndex: Int,
            val candidateDivider: Int,
            val toolbarPressed: Int,
            /** 选中候选文字色：未指定时与 candidateText 同值（旧行为不变）。 */
            val selectedCandidateText: Int = candidateText,
            /**
             * 候选注释色（审计 I 项）：null = 未指定（渲染回落
             * candidateIndex；旧画笔此前从未赋值、恒为黑色，
             * 此处接线后注释色首次跟随主题，见 Paints）。
             */
            val candidateComment: Int? = null,
            /**
             * 候选按压底色（审计 I 项）：null = 未指定（渲染回落
             * candidateBackground；此前按压无任何视觉反馈）。
             */
            val candidatePressed: Int? = null,
            /**
             * 首选候选色（审计 I 项）：第 1 个候选的底／文字／
             * 注释／序号色；null = 未指定（首选着色关闭）。
             * 不设对端默认值：三参考皮肤的首选绿各不相同
             * （#23C891 / #27dfa1 / #1fb382），无统一值可取。
             * 与 selectedCandidateText 不是同一概念：首选档由
             * 外观层（role "selected"）与编辑器
             * （HILITED_CANDIDATE_* 角色）供值，主题包不写它；
             * selectedCandidateText 是高亮候选文字色，由主题包
             * preferredCandidateTextColor 供值。网格首位未设
             * 首选色时回落 selectedCandidateText（M-R1，见
             * gridFirstRowTextColor）；横条首选档不回落。
             */
            val preferredBackground: Int? = null,
            val preferredText: Int? = null,
            val preferredComment: Int? = null,
            val preferredIndex: Int? = null,
            /**
             * 竖网格分隔线色（审计 I 项）：null = 未指定（回落
             * candidateDivider）。横条分隔线不走此字段。
             */
            val verticalSeparator: Int? = null,
            /**
             * 候选栏用点九贴图（§3.2-12）：true = 候选栏背景改画
             * 主题的点九贴图而非纯色 candidateBackground；false =
             * 现行纯色（默认）。贴图来源属 §3.2-6 主题表面工作，
             * 未落地前开关只进决议层、不改渲染。
             */
            val candidateBarUsesNinePatch: Boolean = false,
            /**
             * 悬浮候选窗用点九贴图（§3.2-12）：同上，针对悬浮
             * 候选窗外框；false = 现行纯色（默认）。
             */
            val floatingCandidatesUseNinePatch: Boolean = false,
            /** 候选表面图资产 id（null = 无表面图，开关不改纯色渲染）。 */
            val candidateSurfaceImageAsset: String? = null,
            /** 悬浮候选表面图资产 id（null = 无表面图）。 */
            val floatingSurfaceImageAsset: String? = null,
        )

        @Serializable
        data class PinnerColors(
            val background: Int,
            val textColor: Int,
            val secondaryTextColor: Int,
        ) {
            companion object {
                fun from(c: ColorScheme) = PinnerColors(
                    background = c.keyBackground,
                    // 主文字色取 keyText（普通按键文字色，与 keyBackground
                    // 同为一对、深浅配套），不用 accentKeyText——后者是
                    // 彩色重音键上的文字色（白色），浅色底上白字 on 白底
                    // 几乎不可见（2026-12-08 真机重影：组字行淡色重复）。
                    textColor = c.keyText,
                    secondaryTextColor = c.altText,
                )
            }
        }
    }

    /**
     * 配色来源（resolve() 的纯决策；S17 守门测试钉死）：
     * - FACTORY_SNAPSHOT：已激活的导入皮肤快照（SkinSnapshotFactory）；
     * - STORE_DRAFT：主题编辑器覆盖层草稿（SkinSnapshotStore）；
     * - BUILTIN：内置主题。
     */
    enum class ColorSource {
        FACTORY_SNAPSHOT,
        STORE_DRAFT,
        BUILTIN,
    }

    /**
     * resolve() 的分支决策（纯函数，可 JVM 单测）：
     * - 已激活皮肤快照优先于一切（头注口径）：真机 resolve() 里，
     *   编辑器草稿只在无已激活皮肤时生效（编辑器「应用」后的覆盖层
     *   仍须在真机生效）；草稿在编辑器预览内直接生效
     *   （ThemeEditorState.previewScheme），不受此函数约束；
     * - 无已激活快照时，主题一致的编辑器草稿优先于内置主题；
     * - 否则走内置主题。
     * 旧代码把草稿分支写在快照分支之前（草稿命中即短路），双激活
     * 时导入皮肤的配色被静默丢弃、布局与配色分家（S17，代码错、头注对）。
     */
    fun decideColorSource(
        draftSkinId: String?,
        themeId: String,
        factorySnapshotActive: Boolean,
    ): ColorSource = when {
        factorySnapshotActive -> ColorSource.FACTORY_SNAPSHOT
        draftSkinId != null && draftSkinId == themeId -> ColorSource.STORE_DRAFT
        else -> ColorSource.BUILTIN
    }

    /**
     * 窗口背景图有效资产（单一事实源）：用户自选图优先于主题自带图，
     * 空白主题资产按无图。窗口挂图、工具栏/侧栏是否共享窗口背景、
     * 刷新门控三处共用本函数，不再各算一份——专用皮肤格式的
     * 背景声明也只落到这一个决议口。
     */
    fun effectiveWindowBackgroundAsset(
        userOverrideAsset: String?,
        themeAsset: String?,
    ): String? = userOverrideAsset ?: themeAsset?.takeIf { it.isNotBlank() }

    /** 是否有窗口背景图（工具栏/侧栏据此共享背景、不自绘不透明底）。 */
    fun hasWindowBackgroundImage(
        scheme: ColorScheme,
        userOverrideAsset: String?,
    ): Boolean =
        effectiveWindowBackgroundAsset(userOverrideAsset, scheme.backgroundImageAsset) != null

    /**
     * [darkOverride] 非空时只按该深浅解析（预览卡片太阳/月亮
     * 本地状态），不读不写全局颜色模式、不通知快照代次翻转。
     */
    fun resolve(context: Context, darkOverride: Boolean? = null): ColorScheme {
        val isDark = darkOverride ?: SkinColorMode.isDark(context)
        // 已激活皮肤快照分支（F10，SkinSnapshotFactory）：已激活皮肤时，
        // 快照配色优先于内置主题；优先级由下方 decideColorSource 定。
        // B3：激活层已互斥（导入皮肤与主题包二选一，见 MergeWiring.activateSkin /
        // deactivateSkin），快照分支仅作防线——双激活若因旧数据或旁路残留仍出现，
        // 快照配色仍优先，不静默丢皮肤。
        // 深浅翻转时工厂代次 +1（noteDarkMode），先通知再取快照，重建后的快照即新代次。
        runCatching { SkinSnapshotFactory.configure(App.skinLibraryDir) }
        if (darkOverride == null) SkinSnapshotFactory.noteDarkMode(isDark)
        val snapshot = SkinSnapshotFactory.peekActive()
        val theme = themeFor(context, darkOverride)
        // 莫奈色是动态主题：Android 12+ 跟随系统 Material You 取色，
        // 低版本或取色失败时 MonetPalette 内部回落静态色板。
        // m3：真实 Context 下莫奈深浅走 SkinColorMode.isDark（与快照路径
        // 同口径），不直接读 configuration.uiMode。
        val c = if (theme.id == MonetPalette.ID) {
            MonetPalette.build(context, dark = isDark)
        } else {
            theme.colors
        }
        val userRadius = KeyboardManager.Keyboard.KeyRadius.getDp(context).toFloat()
        val userHMargin = KeyboardManager.Keyboard.Gap.getHorizontalDp(context).toFloat()
        val userVMargin = KeyboardManager.Keyboard.Gap.getVerticalDp(context).toFloat()
        // 覆盖层分支（主题编辑器，SkinSnapshotStore 草稿）：内存草稿命中
        // 且主题一致时以草稿配色为底（编辑器所见即所得）。此分支不是
        // “快照分支”——已激活皮肤快照（上段）与编辑器覆盖层（本段）是
        // 两条不同来源：快照是已激活的导入皮肤，覆盖层是编辑器在当前
        // 主题上改的未发布草稿；两者口径分开写（S17 头注统一）。
        //
        // 分层链（2026-10-29 定）：皮肤内指定值 ＞ 用户全局设置 ＞
        // 系统默认。快照激活时圆角/键距/字号/阴影一律取快照值，
        // 不再用用户全局值覆盖——否则编辑器里改圆角真机永远不变。
        // 无快照时用户全局值照旧生效。
        val draft = SkinSnapshotStore.peek()
        // 优先级（S17 守门测试钉死，见 decideColorSource）：
        // 已激活皮肤快照（Factory）> 编辑器草稿（Store）> 内置主题。
        val resolved: ColorScheme = when (
            decideColorSource(draft?.skinId, theme.id, snapshot != null)
        ) {
            ColorSource.FACTORY_SNAPSHOT -> {
                val active = checkNotNull(snapshot) { "FACTORY_SNAPSHOT requires an active snapshot" }
                val styled = applySnapshotColors(c, active, isDark)
                // 分层链：皮肤内指定值（圆角）＞ 用户全局设置 ＞ 内置默认。
                val radius = active.style.keycap.cornerRadius?.toFloat() ?: userRadius
                styled.copy(
                    cornerRadius = radius,
                    keyHMargin = userHMargin,
                    keyVMargin = userVMargin,
                )
            }
            ColorSource.STORE_DRAFT -> {
                val active = checkNotNull(draft) { "STORE_DRAFT requires a matching draft" }
                SkinSnapshotStore.deriveScheme(context, active)
            }
            ColorSource.BUILTIN -> c.copy(
                // 分层链：主题包 geometry 指定值 > 用户全局设置。
                cornerRadius = c.cornerRadiusOverride ?: userRadius,
                keyHMargin = c.keyHMarginOverride ?: userHMargin,
                keyVMargin = c.keyVMarginOverride ?: userVMargin,
            )
        }
        // C26 外观编辑器：已激活的外观（预设 / 壁纸配色）覆盖在已解析方案之上。
        // 未激活或读取失败时返回解析结果（不改旧逻辑）；外观样式指定值按分层
        // 优先级高于用户全局设置，故映射在用户值之后应用；与 F10 快照共存时
        // 外观层在最后——激活外观是用户在外观编辑器里的显式选择。
        //
        // m19 层叠语义（已文档化，未互斥）：外观层叠在一切之上——内置主题、
        // 主题包、导入皮肤、风景、莫奈均不清理 appearance_active_id，
        // 激活风景/包后外观配色仍在，键色是外观色而非风景卡所示主题色
        // （皮肤页风景卡按 effectiveThemeId 显示已选中，实际键色是外观色）。
        // 这是当前既定语义，不是 bug；UI 侧是否改为互斥，待 Lee 新设置页
        // 落地后复核（设置页改版是他的活，本批只钉文档，不改行为）。
        val style = runCatching { AppearanceStore.resolveActiveStyle(context) }.getOrNull()
        val withAppearance = if (style != null) {
            AppearanceStyleMapping.applyToScheme(resolved, style, isDark)
        } else {
            resolved
        }
        // 背景工作室模糊/亮度（用户显式设定）胜过主题/皮肤值；
        // 未设定不覆盖。同一决议口，不另建一套。
        val studio = runCatching {
            com.jobeen.hime.skin.image.BackgroundStudioStore.read(context)
        }.getOrNull()
        return if (studio?.blurRadiusDp != null || studio?.brightness != null) {
            withAppearance.copy(
                backgroundBlurRadiusDp = studio.blurRadiusDp
                    ?: withAppearance.backgroundBlurRadiusDp,
                backgroundBrightness = studio.brightness
                    ?: withAppearance.backgroundBrightness,
            )
        } else {
            withAppearance
        }
    }

    /**
     * 快照配色叠加（纯函数）：按深浅取快照颜色槽，逐角色覆盖内置方案；
     * m21 同步注：三处手写映射之一，另两处见 SkinColorRoles.roleMapToScheme
     * 与 AppearanceStyleMapping.applyToScheme——改任一处时同步核对另外两处。
     * 快照未给的角色保持内置值（不猜颜色）。背景图资产 id 与背景色同理。
     * 角色名口径见 [SkinStyle.COLOR_ROLES]（外观 JSON）；YAML/皮肤包的颜色
     * 多为编号或图片引用，未落到角色名时不参与覆盖。
     */
    fun applySnapshotColors(
        base: ColorScheme,
        snapshot: SkinSnapshot,
        isDark: Boolean,
    ): ColorScheme {
        val style = snapshot.style
        val colors = if (isDark && style.darkColors.isNotEmpty()) style.darkColors else style.colors
        fun color(vararg roles: String): Int? =
            roles.firstNotNullOfOrNull { role -> colors[role]?.let { parseSkinHexColor(it) } }
        val backgroundImage = style.backgroundImageFor(isDark)
        // M-R7：裸文件名补成皮肤内资产 id（与旧快照背景旁路的
        // scoped 重试同口径），主背景管线才能直接解码；已含 `/`
        // 的 id 原样不动。
        val backgroundImageAsset = backgroundImage?.let { raw ->
            if ('/' in raw) raw else "${snapshot.skinId}/assets/$raw"
        }
        val backgroundGradient = style.backgroundGradientFor(isDark)
        val panel = base.panel.copy(
            background = color("panel") ?: base.panel.background,
            toolbarText = color("text") ?: base.panel.toolbarText,
            toolbarActived = color("accent") ?: base.panel.toolbarActived,
            toolbarIcon = color("secondaryText") ?: base.panel.toolbarIcon,
            candidateBackground = color("panel") ?: base.panel.candidateBackground,
            candidateText = color("text") ?: base.panel.candidateText,
            candidateIndex = color("secondaryText") ?: base.panel.candidateIndex,
            candidateDivider = color("border") ?: base.panel.candidateDivider,
            toolbarPressed = color("pressed") ?: base.panel.toolbarPressed,
            // 选中候选文字色：快照色表有该角色时覆盖，否则保持包/内置值。
            selectedCandidateText = color("preferredCandidateTextColor")
                ?: base.panel.selectedCandidateText,
            // 点九开关与表面图：样式指定值优先，未指定保持基线（包值）。
            candidateBarUsesNinePatch = style.candidateBarUsesNinePatch
                ?: base.panel.candidateBarUsesNinePatch,
            floatingCandidatesUseNinePatch = style.floatingCandidatesUseNinePatch
                ?: base.panel.floatingCandidatesUseNinePatch,
            candidateSurfaceImageAsset = style.candidateSurfaceImage
                ?: base.panel.candidateSurfaceImageAsset,
            floatingSurfaceImageAsset = style.floatingSurfaceImage
                ?: base.panel.floatingSurfaceImageAsset,
        )
        val result = base.copy(
            keyBackground = color("key") ?: base.keyBackground,
            keyPressed = color("pressed") ?: base.keyPressed,
            keyBorderStroke = color("border") ?: base.keyBorderStroke,
            specialKeyBackground = color("control") ?: base.specialKeyBackground,
            specialKeyPressed = color("pressed") ?: base.specialKeyPressed,
            specialKeyBorderStroke = color("border") ?: base.specialKeyBorderStroke,
            accentKeyBackground = color("accent") ?: base.accentKeyBackground,
            accentKeyPressed = color("pressed") ?: base.accentKeyPressed,
            accentKeyBorderStroke = color("border") ?: base.accentKeyBorderStroke,
            keyText = color("text") ?: base.keyText,
            specialKeyText = color("secondaryText") ?: base.specialKeyText,
            accentKeyText = color("accentText") ?: base.accentKeyText,
            altText = color("secondaryText") ?: base.altText,
            // §3.2-7：快照色表里包角色名（`keyAltTextColor` 等 8 项，
            // 由包转快照原样带入）写回方案字段；未给的角色保持基线值。
            keyAltText = color("keyAltTextColor") ?: base.keyAltText,
            keyIcon = color("keyIconColor") ?: base.keyIcon,
            altKeyIcon = color("altKeyIconColor") ?: base.altKeyIcon,
            accentKeyIcon = color("accentKeyIconColor") ?: base.accentKeyIcon,
            spaceKeyText = color("spaceKeyTextColor") ?: base.spaceKeyText,
            spaceKeyIcon = color("spaceKeyIconColor") ?: base.spaceKeyIcon,
            backspaceKeyText = color("backspaceKeyTextColor") ?: base.backspaceKeyText,
            backspaceKeyIcon = color("backspaceKeyIconColor") ?: base.backspaceKeyIcon,
            // 回车两档：快照色表里包角色名（由包转快照原样带入）写回
            // 方案字段；未给的角色保持基线值（含包投影的缺省蓝）。
            enterKeyNeutralBackground = color("enterKeyNeutralBackgroundColor")
                ?: base.enterKeyNeutralBackground,
            enterKeyAccentBackground = color("enterKeyAccentBackgroundColor")
                ?: base.enterKeyAccentBackground,
            enterKeyNeutralText = color("enterKeyNeutralTextColor")
                ?: base.enterKeyNeutralText,
            enterKeyAccentText = color("enterKeyAccentTextColor")
                ?: base.enterKeyAccentText,
            background = style.backgroundColorFor(isDark)?.let { parseSkinHexColor(it) }
                ?: color("panel")
                ?: base.background,
            // M-U7：模糊／亮度——样式指定值优先，未指定回落基线
            //（包主题的基线值由 ThemePack.toColorScheme 投影）。
            backgroundBlurRadiusDp = style.backgroundBlurRadius?.toFloat()?.coerceIn(0f, 25f)
                ?: base.backgroundBlurRadiusDp,
            backgroundBrightness = style.backgroundBrightness?.toFloat()?.coerceIn(0f, 2f)
                ?: base.backgroundBrightness,
            candidateTextSizeSp = style.typography.candidateSize?.toFloat()?.coerceIn(8f, 30f)
                ?: base.candidateTextSizeSp,
            panel = panel,
            backgroundImageAsset = backgroundImageAsset ?: base.backgroundImageAsset.takeUnless { style.hasBackgroundFor(isDark) },
            backgroundGradient = backgroundGradient ?: base.backgroundGradient.takeUnless { style.hasBackgroundFor(isDark) },
            backgroundImageAlign = style.backgroundImageAlignFor(isDark) ?: base.backgroundImageAlign.takeUnless { style.hasBackgroundFor(isDark) },
        )
        return result.copy(pinner = ColorScheme.PinnerColors.from(result))
    }

    /**
     * 内置主题深浅的唯一决定因素（2026-11-03：只留颜色模式三项）。
     * 卡片只选主题家族（默认双槽／莫奈色／导入固定主题），深浅一律由
     * 颜色模式决定，默认与自定义皮肤同口径（自定义皮肤见快照分支的
     * SkinColorMode.isDark，与此同源）：
     * - LIGHT/DARK：强制取对应浅色／深色槽位（莫奈色与导入固定主题
     *   在此亦被强制到槽位，现行行为保留）；
     * - SYSTEM：主题 id 在浅／深槽位对内时按系统深浅取槽位（选了
     *   跟随就强制跟随，旧的顶栏关跟随固定住默认对的遗留状态不再
     *   生效）；主题 id 在槽位对之外时返回固定主题本身（莫奈色调
     *   色板自身按系统深浅分支；单色板导入主题无深浅变体，保持原样）。
     * 纯函数，可 JVM 单测；旧的跟随开关（KeyboardManager follow_system）
     * 不再被本函数读取，仅作遗留存储。
     */
    fun effectiveBuiltinThemeId(
        mode: LibraryColorMode,
        themeId: String,
        lightThemeId: String,
        darkThemeId: String,
        isSystemDark: Boolean,
    ): String = when (mode) {
        LibraryColorMode.LIGHT -> lightThemeId
        LibraryColorMode.DARK -> darkThemeId
        LibraryColorMode.SYSTEM -> when (themeId) {
            lightThemeId, darkThemeId ->
                if (isSystemDark) darkThemeId else lightThemeId
            else -> themeId
        }
    }

    fun themeFor(context: Context, darkOverride: Boolean? = null): KeyboardTheme {
        // F09b 内置主题包分支（F10 快照分支的同款位置：有生效包时包优先）：
        // 生效包家族按当前深浅取对应变体（单变体家族取唯一一侧）；
        // 家族不可解析（包损坏/登记缺失）时记错并回落内置——包在选择时
        // 已校验可解析，此分支正常不可达，回落只防资产损坏的极端情形。
        val isDark = darkOverride ?: SkinColorMode.isDark(context)
        val activeFamily = SkinLibraryPrefs.getActivePackFamily(context)
        if (activeFamily != null) {
            val packTheme = ThemePackStore.themeForFamily(context, activeFamily, isDark)
            if (packTheme != null) return packTheme
            DiagLog.e(
                "theme-pack", "active_pack_unresolvable",
                mapOf("familyId" to activeFamily),
            )
        }
        // v3 快照分支在 resolve() 中优先于本函数；无快照时走下方
        // 内置主题口径（builtinThemeFor，颜色模式唯一决定逻辑）。
        return builtinThemeFor(context, darkOverride)
    }

    /**
     * 内置主题决议（来源仓 themeFor 原样移植）：只认颜色模式
     * 浅/深槽位，不读主题包家族。深浅判定传 SkinColorMode.isDark
     * （UiModeManager 显式值优先）：SYSTEM 模式下它等于已解决的
     * 系统夜间态，LIGHT/DARK 模式下该参数本就不用，不存在模式
     * double-apply。
     */
    fun builtinThemeFor(
        context: Context,
        darkOverride: Boolean? = null,
    ): KeyboardTheme {
        val themeId = effectiveBuiltinThemeId(
            when (darkOverride) {
                true -> LibraryColorMode.DARK
                false -> LibraryColorMode.LIGHT
                null -> SkinLibraryPrefs.getColorMode(context)
            },
            KeyboardManager.Keyboard.getThemeId(context),
            KeyboardManager.Keyboard.getLightThemeId(context),
            KeyboardManager.Keyboard.getDarkThemeId(context),
            darkOverride ?: SkinColorMode.isDark(context),
        )
        return KeyboardTheme.byId(themeId)
    }

    /**
     * 数字键盘面配色（来源仓 resolve 原样移植，2026-12-14 真机
     * 截图：数字面皮肤与主题全部错误）：数字面只认内置主题
     * （颜色模式槽位）+ 莫奈动态色板 + 用户圆角/键距，不叠
     * [resolve] 的皮肤快照、编辑器草稿、主题包家族与外观层——
     * 任一层残留都会把数字面整面盖成与所选主题无关的配色。
     * 其余键盘面仍走 [resolve] 全层口径，不受本函数影响。
     */
    fun resolveBuiltin(context: Context): ColorScheme {
        val theme = builtinThemeFor(context)
        // 莫奈色是动态主题：Android 12+ 跟随系统 Material You 取色，
        // 低版本或取色失败时 MonetPalette 内部回落静态色板。深浅走
        // SkinColorMode.isDark（与快照路径同口径），不自判 uiMode。
        val monetScheme = if (theme.id == MonetPalette.ID) {
            MonetPalette.build(context, dark = SkinColorMode.isDark(context))
        } else {
            null
        }
        return builtinScheme(
            theme = theme,
            monetScheme = monetScheme,
            userRadius = KeyboardManager.Keyboard.KeyRadius.getDp(context).toFloat(),
            userHMargin = KeyboardManager.Keyboard.Gap.getHorizontalDp(context).toFloat(),
            userVMargin = KeyboardManager.Keyboard.Gap.getVerticalDp(context).toFloat(),
        )
    }

    /**
     * [resolveBuiltin] 的纯决议（可 JVM 单测）：莫奈主题取动态
     * 色板，其余取主题自带配色；圆角/键距一律用户全局值。
     */
    fun builtinScheme(
        theme: KeyboardTheme,
        monetScheme: ColorScheme?,
        userRadius: Float,
        userHMargin: Float,
        userVMargin: Float,
    ): ColorScheme {
        val c = if (theme.id == MonetPalette.ID) {
            monetScheme ?: theme.colors
        } else {
            theme.colors
        }
        return c.copy(
            cornerRadius = userRadius,
            keyHMargin = userHMargin,
            keyVMargin = userVMargin,
        )
    }
}
