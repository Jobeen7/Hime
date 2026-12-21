// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.content.Context
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.T14Keyboard
import com.jobeen.hime.input.keyboard.impl.T15Keyboard
import com.jobeen.hime.input.keyboard.impl.T17Keyboard
import com.jobeen.hime.input.keyboard.impl.T18Keyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.compat.AppearanceJsonReader
import com.jobeen.hime.skin.library.BuiltinPreviewLayout
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.store.SkinSnapshotStore
import kotlinx.serialization.json.JsonObject

/**
 * 编辑器键盘：六个可预览的内置键盘（与真机同一份 buildLayout）。
 * layoutId 取各键盘的运行时名，与真机 BaseKeyboard 的补丁寻址
 * 同一口径——预览里点的键与真机里被改的键是同一 (布局，行，列)。
 */
object EditorKeyboards {
    /**
     * (布局名, 行结构)：回车变体默认 Accent（m-23：与真机皮肤生效时
     * 一致——EnterKeyVariant.resolve 在快照生效时取 Accent，编辑器
     * 预览的正是皮肤生效态；旧口径传 Normal 把回车画成普通键，
     * accent 槽色在预览里永远看不到）。调用方有真机变体时显式传
     * returnVariant（如内置默认主题的 Normal）。
     */
    fun defs(
        layout: BuiltinPreviewLayout,
        returnVariant: KeyDef.Appearance.Variant = KeyDef.Appearance.Variant.Accent,
    ): Pair<String, List<List<KeyDef>>> =
        when (layout) {
            BuiltinPreviewLayout.T9 -> T9Keyboard.NAME to T9Keyboard.buildLayout(
                returnVariant,
            )
            BuiltinPreviewLayout.QWERTY -> QwertyKeyboard.NAME to QwertyKeyboard.buildLayout(
                returnVariant,
            )
            BuiltinPreviewLayout.T15 -> T15Keyboard.NAME to T15Keyboard.buildLayout(
                returnVariant,
            )
            BuiltinPreviewLayout.T14 -> T14Keyboard.NAME to T14Keyboard.buildLayout(
                returnVariant,
            )
            BuiltinPreviewLayout.T17 -> T17Keyboard.NAME to T17Keyboard.buildLayout(
                returnVariant,
            )
            BuiltinPreviewLayout.T18 -> T18Keyboard.NAME to T18Keyboard.buildLayout(
                returnVariant,
            )
            BuiltinPreviewLayout.NUMBER -> NumberKeyboard.NAME to NumberKeyboard.buildLayout(
                returnVariant,
            )
        }

    val ALL: List<BuiltinPreviewLayout> = listOf(
        BuiltinPreviewLayout.QWERTY,
        BuiltinPreviewLayout.T9,
        BuiltinPreviewLayout.T14,
        BuiltinPreviewLayout.T15,
        BuiltinPreviewLayout.T17,
        BuiltinPreviewLayout.T18,
        BuiltinPreviewLayout.NUMBER,
    )
}

/** 六个 tab（固定顺序）：配色 / 键盘 / 字号 / 候选栏 / 阴影 / 按键。 */
object EditorTabs {
    const val COLORS = 0
    const val KEYBOARD = 1
    const val FONT_SIZE = 2
    const val CANDIDATE = 3
    const val SHADOW = 4
    const val KEY = 5
    const val COUNT = 6
}

/** 预览模式：等比（装得下铺满、装不下整体缩）/ 1:1（裁剪）。 */
enum class PreviewMode { FIT, CROP }

/**
 * 主题编辑器状态机（除 apply/import/export 外全是纯逻辑，可 JVM 单测）：
 * 持草稿 + 撤销栈 + 选中键 + 页签 + 预览模式/高度。
 *
 * 纪律：每次改动前先 [pushUndo]（栈上限 50，超了丢最旧的）；
 * 一次只改一件事，改完预览立即重绘（调用方在改动后 invalidate）。
 * 应用/导入/导出走 [SkinSnapshotStore]/[SkinOverrides]（需 Context，
 * 在 UI 层调用，不进纯逻辑单测）。
 */
class ThemeEditorState(
    snapshot: SkinSnapshot,
    initialLayout: BuiltinPreviewLayout = BuiltinPreviewLayout.QWERTY,
    /**
     * 初始编辑深浅：调用方按当前生效深浅传（颜色模式决议结果）。
     * 写死浅色时深色用户改的是浅色槽，真机看不到变化（不生效主因）。
     */
    initialSchemeId: String = ThemeDraft.LIGHT,
) {
    var draft: ThemeDraft = ThemeDraft(
        themeId = snapshot.skinId,
        themeName = snapshot.name,
        baseStyle = snapshot.style,
        schemeId = if (initialSchemeId == ThemeDraft.DARK) {
            ThemeDraft.DARK
        } else {
            ThemeDraft.LIGHT
        },
        layoutId = EditorKeyboards.defs(initialLayout).first,
    )
        private set

    /** 基线快照（应用/恢复出厂后更新；复位以它为准）。 */
    var baselineSnapshot: SkinSnapshot = snapshot
        private set

    var selectedKey: KeyLayoutGeometry.KeyPath? = null
        private set

    var tab: Int = EditorTabs.COLORS
        private set

    var previewMode: PreviewMode = PreviewMode.FIT
        private set

    var previewLayout: BuiltinPreviewLayout = initialLayout
        private set

    /** 预览框高（dp；默认 260，可拖 96–420，双击复位）。 */
    var previewHeightDp: Int = DEFAULT_PREVIEW_HEIGHT_DP
        private set

    private val undoStack = ArrayDeque<JsonObject>()

    init {
        // 恢复已有单键补丁：快照只带整套样式，单键补丁存在 store 的
        // 内存表里（ensureLoaded 时解析）；不恢复的话草稿的补丁表
        // 为空，下次应用会整文件覆写、把已有单键补丁丢掉。
        // BL-2：按本快照主题过滤，不把另一主题的补丁带进草稿。
        draft.patches.putAll(SkinSnapshotStore.allPatches(snapshot.skinId))
        draft.markPatchesAsBaseline()
    }

    val isDirty: Boolean get() = draft.isDirty()
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size

    /** 当前预览的键盘行结构（出厂 buildLayout + 草稿单键补丁 +
     * 草稿 keyStyles 逐键贴图装配，与真机自创布局键盘同一
     * [KeyFaceImageResolver]；无样式引用时原样返回，零开销）。 */
    fun previewKeyDefs(colors: KeyboardColors.ColorScheme): List<List<KeyDef>> {
        val (layoutId, base) = EditorKeyboards.defs(previewLayout)
        val patches = draft.patches.filterKeys { it.layoutId == layoutId }
        val patched = if (patches.isEmpty()) {
            base
        } else {
            val resolver = SkinColorResolver(SkinColorRoles.schemeToRoleMap(colors))
            KeyPatchApplier.apply(
                layoutId, base, patches,
                KeyPatchApplier.defaultResolveColor(resolver),
            )
        }
        // 真机 dt48：编辑预览白键、实际风景键帽红键——预览漏了
        // 真机 BaseKeyboard 的风景键帽层。同一 SceneryKeycaps
        // 叠加（用户逐键贴图优先，applyToRows 内已守卫）。
        val keycapped = com.jobeen.hime.skin.image.SceneryKeycaps.applyToRows(patched, colors.backgroundImageAsset)
        return KeyFaceImageResolver.applyToRows(keycapped, draft.style.keyStyles)
    }

    /** 当前预览的配色方案（草稿样式 → 方案；供预览与几何共用）。
     * M-U1：按真机顺序算——草稿角色先叠，已激活的外观层最后再叠
     * （`KeyboardColors.resolve` 同款：外观层最后赢）。不叠外观层时
     * 预览显示草稿赢、真机是外观赢，所见非所得。
     * `appearanceStyle` 由调用方（有 Context 的 UI 层）从
     * `AppearanceStore.resolveActiveStyle` 取；null = 无外观激活。 */
    fun previewScheme(
        base: KeyboardColors.ColorScheme,
        appearanceStyle: SkinStyle? = null,
    ): KeyboardColors.ColorScheme {
        val roles = if (draft.schemeId == ThemeDraft.DARK) {
            draft.style.darkColors
        } else {
            draft.style.colors
        }
        val roleScheme = SkinColorRoles.roleMapToScheme(base, roles)
        val drafted = roleScheme.copy(
            cornerRadius = draft.style.keycap.cornerRadius?.toFloat() ?: 5f,
            keyBorderWidthDp = draft.style.keycap.borderWidth?.toFloat() ?: 1f,
            keyHMargin = draft.style.spacing.visualInsetX?.toFloat() ?: 3f,
            keyVMargin = draft.style.spacing.visualInsetY?.toFloat() ?: 4f,
            keyTextScale = ((draft.style.typography.keySize?.toFloat() ?: 22f) / 22f).coerceIn(0.5f, 2f),
            // 阴影色只在阴影尺寸 > 0 时进方案：尺寸为 0 时不带色，
            // 否则零尺寸阴影会让决议层数据与无阴影方案对不上
            // （预览/真机比对误报），且 KeyFace 会多带一个无用色值。
            keyShadowColor = if ((draft.style.keycap.shadowDp?.toFloat() ?: 0f) > 0f) {
                SkinColorRoles.parseHex(roles[SkinColorRoles.SHADOW])
            } else {
                null
            },
            keyShadowDp = draft.style.keycap.shadowDp?.toFloat() ?: 0f,
            keyShadowDyDp = draft.style.keycap.shadowDyDp?.toFloat() ?: 0f,
            // 草稿背景图/模糊/亮度进预览方案：与真机
            // KeyboardColors.applySnapshotColors 同投影（深色取
            // darkBackgroundImage 回落浅色、裸文件名补皮肤内资产
            // id、模糊钳制 0–25、亮度钳制 0–2、未指定回落基线）。
            // 不投影时编辑背景后预览仍画旧图/无图，所见非所得。
            backgroundImageAsset = draftBackgroundAsset() ?: base.backgroundImageAsset,
            backgroundBlurRadiusDp = draft.style.backgroundBlurRadius?.toFloat()
                ?.coerceIn(0f, 25f) ?: base.backgroundBlurRadiusDp,
            backgroundBrightness = draft.style.backgroundBrightness?.toFloat()
                ?.coerceIn(0f, 2f) ?: base.backgroundBrightness,
            // 候选字号与点九开关/表面图进预览方案（与真机投影同口径）：
            // 草稿指定值优先，未指定回落基线。
            candidateTextSizeSp = draft.style.typography.candidateSize?.toFloat()
                ?.coerceIn(8f, 28f) ?: base.candidateTextSizeSp,
            panel = roleScheme.panel.copy(
                candidateBarUsesNinePatch = draft.style.candidateBarUsesNinePatch
                    ?: roleScheme.panel.candidateBarUsesNinePatch,
                floatingCandidatesUseNinePatch = draft.style.floatingCandidatesUseNinePatch
                    ?: roleScheme.panel.floatingCandidatesUseNinePatch,
                candidateSurfaceImageAsset = draft.style.candidateSurfaceImage
                    ?: roleScheme.panel.candidateSurfaceImageAsset,
                floatingSurfaceImageAsset = draft.style.floatingSurfaceImage
                    ?: roleScheme.panel.floatingSurfaceImageAsset,
            ),
        )
        val style = appearanceStyle ?: return drafted
        return com.jobeen.hime.skin.appearance.AppearanceStyleMapping.applyToScheme(
            drafted,
            style,
            draft.schemeId == ThemeDraft.DARK,
        )
    }

    /** 草稿背景资产 id（真机 applySnapshotColors 同口径）；未指定返回 null。 */
    private fun draftBackgroundAsset(): String? {
        val raw = if (draft.schemeId == ThemeDraft.DARK) {
            draft.style.darkBackgroundImage ?: draft.style.backgroundImage
        } else {
            draft.style.backgroundImage
        } ?: return null
        return if ('/' in raw) raw else "${draft.themeId}/assets/$raw"
    }

    /** 草稿渲染上下文（预览取色用；代次随草稿走）。 */
    fun draftContext(): DraftSkinRenderContext {
        val snapshot = baselineSnapshot.copy(
            style = draft.style,
            generation = baselineSnapshot.generation + draft.revision.toInt(),
        )
        return DraftSkinRenderContext(snapshot, draft.schemeId, draft.revision)
    }

    // ---- 改动（每次先 pushUndo） ----

    fun setColor(roleKey: String, hex: String) {
        pushUndo()
        draft.setColor(roleKey, hex)
    }

    fun resetColor(roleKey: String) {
        pushUndo()
        draft.resetColor(roleKey)
    }

    fun updateStyle(transform: (com.jobeen.hime.skin.model.SkinStyle) -> com.jobeen.hime.skin.model.SkinStyle) {
        pushUndo()
        draft.updateStyle(transform)
    }

    fun setKeyField(path: KeyLayoutGeometry.KeyPath, field: String, value: String?) {
        pushUndo()
        draft.setKeyField(path, field, value)
    }

    fun clearKeyField(path: KeyLayoutGeometry.KeyPath, field: String) {
        pushUndo()
        draft.clearKeyField(path, field)
    }

    fun removeKeyField(path: KeyLayoutGeometry.KeyPath, field: String) {
        pushUndo()
        draft.removeKeyField(path, field)
    }

    fun clearKey(path: KeyLayoutGeometry.KeyPath) {
        pushUndo()
        draft.clearKey(path)
    }

    /** 恢复出厂：草稿回到基线（含基线补丁）（不删盘上覆盖层，点「应用」才写盘）。 */
    fun resetToBaseline() {
        pushUndo()
        draft.resetToBase()
        selectedKey = null
    }

    /** 滑杆拖动开始时调用：把拖动前状态压入撤销栈（拖动中不再压栈）。 */
    fun beginChange() {
        pushUndo()
    }

    /** 滑杆拖动中的直接改动（不压栈；开始时已由 [beginChange] 压过）。 */
    fun updateStyleDirect(transform: (com.jobeen.hime.skin.model.SkinStyle) -> com.jobeen.hime.skin.model.SkinStyle) {
        draft.updateStyle(transform)
    }

    fun undo() {
        val state = undoStack.removeLastOrNull() ?: return
        draft.restoreState(state)
    }

    // ---- 选择与页签 ----

    fun selectKey(path: KeyLayoutGeometry.KeyPath?) {
        selectedKey = path
        if (path != null) tab = EditorTabs.KEY
    }

    fun switchTab(index: Int) {
        tab = index.coerceIn(0, EditorTabs.COUNT - 1)
    }

    fun switchPreviewLayout(layout: BuiltinPreviewLayout) {
        previewLayout = layout
        draft.layoutId = EditorKeyboards.defs(layout).first
        selectedKey = null
    }

    fun switchScheme(schemeId: String) {
        draft.schemeId = schemeId
    }

    fun switchPreviewMode(mode: PreviewMode) {
        previewMode = mode
    }

    fun setPreviewHeight(dp: Int) {
        previewHeightDp = dp.coerceIn(MIN_PREVIEW_HEIGHT_DP, MAX_PREVIEW_HEIGHT_DP)
    }

    fun resetPreviewHeight() {
        previewHeightDp = DEFAULT_PREVIEW_HEIGHT_DP
    }

    // ---- 应用 / 导入 / 导出（需 Context，走存储层） ----

    /** 应用：草稿写覆盖层 → 快照失效 → 基线更新为新快照。 */
    fun apply(context: Context): Boolean {
        if (!SkinSnapshotStore.applyDraft(context, draft)) return false
        // 应用即生效：外观层叠在主题之上最后赢，不清掉的话刚应用的
        // 改动被外观色盖住、真机看不到。显式点「应用」以编辑结果为准，
        // 清外观激活（预设可随时在外观页重选，不丢数据）。
        if (com.jobeen.hime.skin.appearance.AppearanceStore.getActiveId(context) != null) {
            com.jobeen.hime.skin.appearance.AppearanceStore.setActiveId(context, null)
        }
        // 重载失败的回落：沿用草稿当前样式作新基线（文件已写成功，
        // 只丢了重载这一步；下次打开编辑器仍从文件读到完整状态）。
        val snapshot = SkinSnapshotStore.ensureLoaded(context, draft.themeId)
            ?: baselineSnapshot.copy(
                style = draft.style,
                generation = baselineSnapshot.generation + 1,
            )
        refreshFromSnapshot(snapshot)
        undoStack.clear()
        return true
    }

    /** 恢复出厂：删覆盖层 → 快照失效 → 草稿回到出厂基线。 */
    fun resetFactory(context: Context): Boolean {
        if (!SkinSnapshotStore.resetFactory(context, draft.themeId)) return false
        // 删完覆盖层后 ensureLoaded 恒为 null（无覆盖层可加载），
        // 必须用内置快照作基线——沿用旧基线会把已删的覆盖层样式
        // 继续显示在编辑器里。
        val snapshot = SkinSnapshotStore.ensureLoaded(context, draft.themeId)
            ?: SkinSnapshotStore.builtinSnapshot(context, draft.themeId)
        refreshFromSnapshot(snapshot)
        undoStack.clear()
        selectedKey = null
        return true
    }

    /** 导出补丁：只打包草稿的改动（覆盖层 JSON），不导出完整主题。 */
    fun exportPatch(appVersion: String): String =
        SkinOverrides.buildPatchExport(
            themeId = draft.themeId,
            themeName = draft.themeName,
            appVersion = appVersion,
            patch = draft.toPatchJson(),
        )

    /** 导入补丁文本：校验 → 合并进草稿 → 立即应用。失败返回原因串。 */
    fun importPatch(context: Context, text: String): String? {
        return when (val result = SkinOverrides.validatePatchImport(text, draft.themeId)) {
            is SkinOverrides.PatchImport.Rejected -> result.reason
            is SkinOverrides.PatchImport.Ok -> {
                pushUndo()
                draft.applyPatchJson(result.patch)
                if (!apply(context)) "write_failed" else null
            }
        }
    }

    /**
     * 导入外观 JSON（S25）：整份外观/裸皮肤文档解码 → 工作样式整体换成
     * 解码样式（浅/深两槽 + 字号/键帽/间距/背景），单键补丁清空（旧补丁
     * 是对旧基线的逐键覆写，留着会错挂到新样式上；撤销可恢复）。
     * 只进草稿、不立即应用——用户在预览里看过、点「应用」才写盘，
     * 与编辑器“编辑只改草稿”纪律一致。
     * 主题 id/名不变：导入是“把这份外观套到当前主题上”，不是新建主题；
     * 文档自带的布局（如有）不应用——布局归皮肤导入管，不归编辑器。
     * 颜色先经 [SkinColorRoles.wireRolesToEditorRoles] 把 wire 角色翻
     * 成编辑器角色再进草稿——解码样式是 wire 口径（key/text/…），
     * 直接进草稿预览与覆盖层都读不到（两者只认编辑器键）；翻完预览
     * 与真机取到同一份颜色。版本与未知键容忍走 [AppearanceJsonReader]
     * （版本 1..2、未知键丢弃并记 issue，文件照常解码）。失败返回原因串。
     */
    fun importAppearance(text: String): String? {
        val decoded = AppearanceJsonReader.decode(text) ?: return "invalid_appearance"
        val style = decoded.style ?: return "no_style"
        pushUndo()
        val translated = style.copy(
            colors = SkinColorRoles.wireRolesToEditorRoles(style.colors, style.backgroundColor),
            darkColors = SkinColorRoles.wireRolesToEditorRoles(
                style.darkColors, style.backgroundColor,
            ),
        )
        draft.updateStyle { translated }
        draft.clearAllPatches()
        selectedKey = null
        return null
    }

    /** 用新快照重建草稿（应用/恢复出厂/切主题后调用）。 */
    fun refreshFromSnapshot(snapshot: SkinSnapshot) {
        baselineSnapshot = snapshot
        val keepLayout = previewLayout
        val keepScheme = draft.schemeId
        draft = ThemeDraft(
            themeId = snapshot.skinId,
            themeName = snapshot.name,
            baseStyle = snapshot.style,
            schemeId = keepScheme,
            layoutId = EditorKeyboards.defs(keepLayout).first,
        )
        // 与 init 同理：恢复 store 里该主题已有的单键补丁
        // （BL-2：按本快照主题过滤，不带另一主题的补丁）。
        draft.patches.putAll(SkinSnapshotStore.allPatches(snapshot.skinId))
        draft.markPatchesAsBaseline()
        selectedKey = null
    }

    private fun pushUndo() {
        undoStack.addLast(draft.snapshotState())
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
    }

    companion object {
        const val DEFAULT_PREVIEW_HEIGHT_DP = 260 // 候选栏36+4行x54+底距8，真机行高口径
        const val MIN_PREVIEW_HEIGHT_DP = 96
        const val MAX_PREVIEW_HEIGHT_DP = 420
        const val MAX_UNDO = 50
    }
}
