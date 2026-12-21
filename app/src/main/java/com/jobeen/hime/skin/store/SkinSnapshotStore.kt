// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.store

import android.content.Context
import com.jobeen.hime.data.App
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.data.keyboard.theme.MonetPalette
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.editor.KeyLayoutGeometry
import com.jobeen.hime.skin.editor.KeyPatchApplier
import com.jobeen.hime.skin.editor.SkinColorResolver
import com.jobeen.hime.skin.editor.SkinColorRoles
import com.jobeen.hime.skin.editor.SkinOverrides
import com.jobeen.hime.skin.perf.PerfMonitor
import java.io.File
import com.jobeen.hime.skin.editor.ThemeDraft
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.parseSkinHexColor
import com.jobeen.hime.skin.runtime.SkinColorMode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 快照存储（E11 侧的快照接缝，F10 计划 §2.1 的消费契约）：
 * 内存里持有一份当前生效主题的 [SkinSnapshot]（内置主题配色 +
 * 覆盖层），供三处共用——
 * - [KeyboardColors.resolve] 的快照分支（有覆盖层时取快照配色）；
 * - 编辑器草稿的基线（打开编辑器即读当前快照）；
 * - 真机单键补丁（BaseKeyboard 构造期经 [patchedKeyDefs] 打补丁）。
 *
 * 本存储只建「内置主题 + 覆盖层」的快照：F10 的快照工厂落地后，
 * 由工厂接管快照构建（导入的真实皮肤文件进快照），本存储的
 * buildSnapshot 改调工厂、不再自己拼——调用方（resolve/编辑器/
 * BaseKeyboard）只认 peek()/invalidate()，接口不改。
 * 内置主题的 skinId 即 themeId（skins/<themeId>/overrides/<themeId>.json）。
 *
 * 代次：进程内计数，invalidate 后 +1；缓存 key 混入覆盖层 mtime，
 * 改了立即重载。进程重启后代次从 1 起计（诊断与缓存用途，不作持久身份）。
 * m14：本 Store 的代次是进程内计数，与工厂快照的持久化代次
 * （skins.json Entry.generation）同名不同义——见 SkinSnapshot.generation
 * 头注；诊断时按来源区分，勿直接比大小。
 */
object SkinSnapshotStore {

    private val lock = Any()
    private var current: SkinSnapshot? = null
    private var currentPatches: Map<KeyLayoutGeometry.KeyPath, Map<String, String?>> = emptyMap()
    private var currentStamp: Long = -1L
    private val generations = HashMap<String, Int>()

    /** 只读 peek：热路径只读内存，不解析、不读盘。 */
    fun peek(): SkinSnapshot? = synchronized(lock) { current }

    /** 当前快照的单键补丁（按布局 id 取；无快照时为空）。 */
    fun patchesFor(layoutId: String): Map<KeyLayoutGeometry.KeyPath, Map<String, String?>> =
        synchronized(lock) {
            if (current == null) emptyMap()
            else currentPatches.filterKeys { it.layoutId == layoutId }
        }

    /**
     * 当前快照的全部单键补丁（编辑器打开时恢复已有补丁用；返回
     * 拷贝，调用方改它不影响内存）。无快照时为空。
     * BL-2：传 themeId 时只返回该主题的补丁——当前快照属于另一
     * 主题时返回空，不把旧主题补丁带进新主题草稿；不传时沿用
     * 旧口径（返回当前快照的全部补丁，存量调用方兼容）。
     */
    fun allPatches(
        themeId: String? = null,
    ): Map<KeyLayoutGeometry.KeyPath, LinkedHashMap<String, String?>> =
        synchronized(lock) {
            if (themeId != null && current?.skinId != themeId) {
                emptyMap()
            } else {
                currentPatches.mapValues { (_, fields) -> LinkedHashMap(fields) }
            }
        }

    /**
     * 无覆盖层的内置主题快照（编辑器打开无覆盖层主题、恢复出厂后
     * 的草稿基线）：与 [rebuild] 同口径拼两槽配色，不读盘、不置
     * current、不 bump 代次（代次只属于覆盖层重建）。
     */
    fun builtinSnapshot(context: Context, themeId: String): SkinSnapshot {
        val (theme, lightRoles, darkRoles) = builtinSlots(context, themeId)
        val style = SkinStyle(
            colors = lightRoles,
            darkColors = darkRoles,
            backgroundColor = SkinColorRoles.hexOf(theme.colors.background),
            typography = SkinStyle.Typography(keySize = 22.0),
            keycap = SkinStyle.Keycap(
                cornerRadius = theme.colors.cornerRadius.toDouble(),
                borderWidth = theme.colors.keyBorderWidthDp.toDouble(),
            ),
            spacing = SkinStyle.Spacing(
                visualInsetX = theme.colors.keyHMargin.toDouble(),
                visualInsetY = theme.colors.keyVMargin.toDouble(),
            ),
        )
        return SkinSnapshot(
            skinId = themeId,
            name = theme.name,
            source = SkinSource.LAYOUT_JSON,
            sourceHash = "builtin:$themeId",
            generation = synchronized(lock) { generations[themeId] ?: 0 },
            // 样式-only 快照无布局半边：空布局占位；布局永不从本存储取
            // （键盘布局走工厂快照/内置布局）。
            layout = LayoutModel(layoutId = themeId, name = theme.name, rows = emptyList()),
            style = style,
            // 样式-only 快照无自有资产目录：背景图只走工厂快照解码，
            // 此处永不读盘。
            assetDir = File(""),
        )
    }

    /**
     * 真机单键补丁入口：对一份 KeyDef 行结构打当前快照的补丁
     * （无补丁时原样返回同一对象，零开销）。
     */
    fun patchedKeyDefs(
        layoutId: String,
        keyLayout: List<List<KeyDef>>,
        colors: KeyboardColors.ColorScheme,
    ): List<List<KeyDef>> {
        val patches = patchesFor(layoutId)
        if (patches.isEmpty()) return keyLayout
        val resolver = SkinColorResolver(
            SkinColorRoles.schemeToRoleMap(colors),
        )
        return KeyPatchApplier.apply(
            layoutId, keyLayout, patches,
            KeyPatchApplier.defaultResolveColor(resolver),
        )
    }

    /**
     * 保证当前主题的快照已加载：手动与 AI 覆盖层任一存在即加载；
     * 两层都不存在时返回 null（调用方走旧路）；stamp 未变时返回内存快照；
     * 否则重建（代次 +1）。读盘与解析只在主题切换/覆盖层变化时发生一次。
     */
    fun ensureLoaded(context: Context, themeId: String): SkinSnapshot? {
        val libraryRoot = runCatching { App.skinLibraryDir }.getOrNull() ?: return null
        val manualActive = SkinOverrides.isActive(libraryRoot, themeId, themeId)
        val aiActive = com.jobeen.hime.skin.ai.AiThemeOverlay.isActive(libraryRoot, themeId, themeId)
        if (!manualActive && !aiActive) {
            synchronized(lock) {
                // BL-2：切主题时清内存快照——旧分支只在同主题时清，
                // 切到无覆盖层的新主题会残留旧主题快照与补丁，
                // 编辑器 init 经 allPatches() 即把旧补丁带进新主题草稿。
                // 同主题时行为不变（旧分支本就清）；current 为空时空操作。
                current = null
                currentPatches = emptyMap()
                currentStamp = -1L
            }
            return null
        }
        // 两层 stamp 合并：任一层变化都触发重建（§3.2-2 风险 6）。
        val stamp = 31L * SkinOverrides.stampOf(libraryRoot, themeId, themeId) +
            com.jobeen.hime.skin.ai.AiThemeOverlay.stampOf(libraryRoot, themeId, themeId)
        synchronized(lock) {
            if (current?.skinId == themeId && currentStamp == stamp) return current
        }
        return rebuild(context, themeId, libraryRoot, stamp)
    }

    /**
     * 覆盖层变化后失效：下次 ensureLoaded 重建，代次 +1。
     * S17 成对失效：编辑器写路径（applyDraft/resetFactory）只调本函数，
     * 运行期快照（SkinSnapshotFactory 缓存）须随同一 id 失效，否则
     * 编辑器应用后真机键盘仍读旧快照，直到下次导入/停用/重启。
     * 工厂侧无该 id 缓存时是空操作；有则下次 peek 从源文件重建。
     */
    fun invalidate(themeId: String) {
        synchronized(lock) {
            if (current?.skinId == themeId) {
                current = null
                currentPatches = emptyMap()
                currentStamp = -1L
            }
            generations[themeId] = (generations[themeId] ?: 0) + 1
        }
        SkinSnapshotFactory.invalidate(themeId)
    }

    /** 编辑器「应用」：草稿写覆盖层 → 失效 → 下次取快照即新外观。 */
    fun applyDraft(context: Context, draft: ThemeDraft): Boolean {
        val libraryRoot = runCatching { App.skinLibraryDir }.getOrNull() ?: return false
        return applyDraft(libraryRoot, draft)
    }

    /**
     * M-U2/P-02：编辑器应用即一次皮肤应用事务，以
     * `measureStage(SKIN_APPLY)` 计时（门控关时零开销；失败／抛错
     * 同样记一次，见 `PerfMonitor.measureStage`）。
     * 可注入根的版本（主机单测用；Context 版只取根后委托）。
     */
    fun applyDraft(libraryRoot: File, draft: ThemeDraft): Boolean =
        PerfMonitor.measureStage(PerfMonitor.Event.SKIN_APPLY) {
            val ok = SkinOverrides.write(
                libraryRoot, draft.themeId, draft.themeId, draft.toPatchJson(),
            )
            if (ok) invalidate(draft.themeId)
            ok
        }

    /** 恢复出厂：删覆盖层 → 失效。 */
    fun resetFactory(context: Context, themeId: String): Boolean {
        val libraryRoot = runCatching { App.skinLibraryDir }.getOrNull() ?: return false
        val ok = SkinOverrides.clear(libraryRoot, themeId, themeId)
        if (ok) invalidate(themeId)
        return ok
    }

    /**
     * 快照配色 → 配色方案：以该主题的内置方案为底（非颜色字段与
     * 未覆盖的颜色槽沿用内置值），只把快照当前深浅槽的颜色写进去；
     * 圆角/键距/字号/阴影取快照值（分层链：皮肤内指定值 ＞ 用户
     * 全局设置；resolve() 在快照激活时不再用用户全局值覆盖）。
     */
    /**
     * @param isDarkOverride 仅主机单测用：显式指定深浅（生产调用方不传，
     * 走 SkinColorMode.isDark(context)；Context 在 JVM 单测里是桩）。
     */
    fun deriveScheme(
        context: Context,
        snapshot: SkinSnapshot,
        isDarkOverride: Boolean? = null,
    ): KeyboardColors.ColorScheme {
        val isDark = isDarkOverride ?: SkinColorMode.isDark(context)
        return deriveSchemeForDark(snapshot, isDark)
    }

    /**
     * deriveScheme 的纯函数核：深浅已决议，不触 Context。
     * CI 红 round 3：JVM 单测里 Context 是桩，匿名子类须实现全部
     * 抽象成员——测试改调本函数，不再传 Context。
     */
    internal fun deriveSchemeForDark(
        snapshot: SkinSnapshot,
        isDark: Boolean,
    ): KeyboardColors.ColorScheme {
        val base = KeyboardTheme.byId(snapshot.skinId).colors
        // m2：深色取表加 isNotEmpty 护栏，与 applySnapshotColors 同口径——
        // 空深色槽回落浅色槽，不再取空表。
        val roles = if (isDark && snapshot.style.darkColors.isNotEmpty()) {
            snapshot.style.darkColors
        } else {
            snapshot.style.colors
        }
        // m1：背景图与背景色同理进方案——深色取 darkBackgroundImage，
        // 无则回落 backgroundImage，再无则保基线值（与 applySnapshotColors
        // 同口径；此前草稿分支丢 backgroundImage，补丁导入的背景图渲染时丢）。
        val backgroundImage = snapshot.style.backgroundImageFor(isDark)
        val backgroundAlign = snapshot.style.backgroundImageAlignFor(isDark)
        val backgroundGradient = snapshot.style.backgroundGradientFor(isDark)
        val drafted = SkinColorRoles.roleMapToScheme(base, roles)
        return drafted.copy(
            backgroundImageAsset = backgroundImage ?: base.backgroundImageAsset.takeUnless { snapshot.style.hasBackgroundFor(isDark) },
            backgroundImageAlign = backgroundAlign ?: base.backgroundImageAlign.takeUnless { snapshot.style.hasBackgroundFor(isDark) },
            backgroundGradient = backgroundGradient ?: base.backgroundGradient.takeUnless { snapshot.style.hasBackgroundFor(isDark) },
            background = snapshot.style.backgroundColorFor(isDark)
                ?.let(::parseSkinHexColor)
                ?: drafted.background,
            cornerRadius = snapshot.style.keycap.cornerRadius?.toFloat() ?: 5f,
            keyBorderWidthDp = snapshot.style.keycap.borderWidth?.toFloat() ?: 1f,
            keyHMargin = snapshot.style.spacing.visualInsetX?.toFloat() ?: 3f,
            keyVMargin = snapshot.style.spacing.visualInsetY?.toFloat() ?: 4f,
            keyTextScale = ((snapshot.style.typography.keySize?.toFloat() ?: 22f) / 22f).coerceIn(0.5f, 2f),
            // 阴影色只在阴影尺寸 > 0 时进方案（与预览的 previewScheme
            // 同口径）：尺寸为 0 时不带色，否则决议层数据与无阴影
            // 方案对不上（预览/真机比对误报）。
            keyShadowColor = if ((snapshot.style.keycap.shadowDp?.toFloat() ?: 0f) > 0f) {
                SkinColorRoles.parseHex(roles[SkinColorRoles.SHADOW])
                    ?: base.keyShadowColor
            } else {
                null
            },
            keyShadowDp = snapshot.style.keycap.shadowDp?.toFloat() ?: 0f,
            keyShadowDyDp = snapshot.style.keycap.shadowDyDp?.toFloat() ?: 0f,
            // M-U7：模糊／亮度——快照样式指定值优先，未指定回落基线
            //（与 applySnapshotColors 同口径；编辑器应用走本分支）。
            backgroundBlurRadiusDp = snapshot.style.backgroundBlurRadius?.toFloat()?.coerceIn(0f, 25f)
                ?: base.backgroundBlurRadiusDp,
            backgroundBrightness = snapshot.style.backgroundBrightness?.toFloat()?.coerceIn(0f, 2f)
                ?: base.backgroundBrightness,
            candidateTextSizeSp = snapshot.style.typography.candidateSize?.toFloat()
                ?.coerceIn(8f, 28f) ?: base.candidateTextSizeSp,
            panel = drafted.panel.copy(
                candidateBarUsesNinePatch = snapshot.style.candidateBarUsesNinePatch
                    ?: drafted.panel.candidateBarUsesNinePatch,
                floatingCandidatesUseNinePatch = snapshot.style.floatingCandidatesUseNinePatch
                    ?: drafted.panel.floatingCandidatesUseNinePatch,
                candidateSurfaceImageAsset = snapshot.style.candidateSurfaceImage
                    ?: drafted.panel.candidateSurfaceImageAsset,
                floatingSurfaceImageAsset = snapshot.style.floatingSurfaceImage
                    ?: drafted.panel.floatingSurfaceImageAsset,
            ),
        )
    }

    private fun rebuild(
        context: Context,
        themeId: String,
        libraryRoot: File,
        stamp: Long,
    ): SkinSnapshot? {
        // 分层叠加（§3.2-2）：手动层 → AI 层，AI 赢；手动文件存在但
        // 损坏时仍返回 null（旧行为）；AI 层损坏只丢 AI 层，不拒主题。
        val manualActive = SkinOverrides.isActive(libraryRoot, themeId, themeId)
        val manual = SkinOverrides.read(libraryRoot, themeId, themeId)
        if (manualActive && manual == null) return null
        val base = manual ?: JsonObject(emptyMap())
        val overrides = com.jobeen.hime.skin.ai.AiThemeOverlay.read(libraryRoot, themeId, themeId)
            ?.let { SkinOverrides.merge(base, it) } ?: base
        val (theme, lightRoles, darkRoles) = builtinSlots(context, themeId)
        fun stringMap(element: kotlinx.serialization.json.JsonElement?): Map<String, String> {
            val obj = element as? JsonObject ?: return emptyMap()
            return obj.entries.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.let { k to it }
            }.toMap()
        }
        val colors = lightRoles + stringMap(overrides["colors"])
        val darkColors = darkRoles + stringMap(overrides["darkColors"])
        val style = SkinStyle(
            colors = colors,
            darkColors = darkColors,
            backgroundColor = (overrides["backgroundColor"] as? JsonPrimitive)
                ?.takeIf { it.isString }?.content,
            backgroundImage = (overrides["backgroundImage"] as? JsonPrimitive)
                ?.takeIf { it.isString }?.content,
            // M-U7：模糊 0–25、亮度 0–2；缺键 = 未指定（投影时回落基线）。
            backgroundBlurRadius = (overrides["backgroundBlurRadius"] as? JsonPrimitive)
                ?.content?.toFloatOrNull()?.coerceIn(0f, 25f)?.toDouble(),
            backgroundBrightness = (overrides["backgroundBrightness"] as? JsonPrimitive)
                ?.content?.toFloatOrNull()?.coerceIn(0f, 2f)?.toDouble(),
            candidateBarUsesNinePatch = (overrides["candidateBarUsesNinePatch"] as? JsonPrimitive)
                ?.content?.toBooleanStrictOrNull(),
            floatingCandidatesUseNinePatch =
                (overrides["floatingCandidatesUseNinePatch"] as? JsonPrimitive)
                    ?.content?.toBooleanStrictOrNull(),
            typography = SkinStyle.Typography(
                keySize = (overrides["keySizeSp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.toDouble() ?: 22.0,
                candidateSize = (overrides["candidateSizeSp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.coerceIn(8f, 28f)?.toDouble(),
            ),
            keycap = SkinStyle.Keycap(
                cornerRadius = (overrides["cornerRadiusDp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.toDouble() ?: theme.colors.cornerRadius.toDouble(),
                borderWidth = (overrides["keyBorderWidthDp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.toDouble() ?: theme.colors.keyBorderWidthDp.toDouble(),
                shadowDp = (overrides["shadowDp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.coerceIn(0f, 8f)?.toDouble() ?: 0.0,
                shadowDyDp = (overrides["shadowDyDp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.coerceIn(0f, 4f)?.toDouble() ?: 0.0,
            ),
            spacing = SkinStyle.Spacing(
                visualInsetX = (overrides["keyHMarginDp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.toDouble() ?: theme.colors.keyHMargin.toDouble(),
                visualInsetY = (overrides["keyVMarginDp"] as? JsonPrimitive)
                    ?.content?.toFloatOrNull()?.toDouble() ?: theme.colors.keyVMargin.toDouble(),
            ),
        )
        val patches = parseKeyPatches(overrides["keyPatches"] as? JsonObject)
        val generation = synchronized(lock) {
            val next = (generations[themeId] ?: 0) + 1
            generations[themeId] = next
            next
        }
        val snapshot = SkinSnapshot(
            skinId = themeId,
            name = theme.name,
            source = SkinSource.LAYOUT_JSON,
            sourceHash = "builtin:$themeId:$stamp",
            generation = generation,
            layout = LayoutModel(layoutId = themeId, name = theme.name, rows = emptyList()),
            style = style,
            assetDir = File(""),
        )
        synchronized(lock) {
            current = snapshot
            currentPatches = patches
            currentStamp = stamp
        }
        return snapshot
    }

    /**
     * 内置主题两槽配色（浅槽/深槽角色表 + 主题本体）：
     * 当前主题在浅/深槽位对内时，浅槽取浅色主题、深槽取深色主题；
     * 槽位对之外时（单色板导入主题）两槽都取当前主题（无深浅变体，
     * 保持原样）。[rebuild] 与 [builtinSnapshot] 共用。
     * M-A5 例外：莫奈预设 colors = LightFallback（静态浅色），两槽
     * 取同一主题会让深槽等于浅色回落——莫奈深槽改取 DarkFallback
     * 角色表（动态壁纸取色仍由 MonetPalette.build 在 resolve 路供值，
     * 快照层只修静态回落板）。
     */
    private fun builtinSlots(
        context: Context,
        themeId: String,
    ): Triple<KeyboardTheme, Map<String, String>, Map<String, String>> {
        val theme = KeyboardTheme.byId(themeId)
        val lightId = runCatching { KeyboardManager.Keyboard.getLightThemeId(context) }
            .getOrNull() ?: KeyboardTheme.LIGHT_DEFAULT_ID
        val darkId = runCatching { KeyboardManager.Keyboard.getDarkThemeId(context) }
            .getOrNull() ?: KeyboardTheme.DARK_DEFAULT_ID
        val inPair = themeId == lightId || themeId == darkId
        val lightTheme = if (inPair) KeyboardTheme.byId(lightId) else theme
        val darkTheme = if (inPair) KeyboardTheme.byId(darkId) else theme
        val (_, lightSlot, darkSlot) = builtinSlotThemes(
            theme, lightTheme, darkTheme, MonetPalette.DarkFallback,
        )
        return Triple(
            theme,
            SkinColorRoles.schemeToRoleMap(lightSlot.colors),
            SkinColorRoles.schemeToRoleMap(darkSlot.colors),
        )
    }

    /**
     * M-A5 两槽主题决策（纯函数，JVM 可测）：莫奈深槽取
     * [monetDarkFallback]（DarkFallback），其余主题原样透传。
     * DarkFallback 以参数注入：主机单测直接读 MonetPalette 会触发
     * android.graphics.Color 初始化，跑不了。
     */
    internal fun builtinSlotThemes(
        theme: KeyboardTheme,
        lightTheme: KeyboardTheme,
        darkTheme: KeyboardTheme,
        monetDarkFallback: KeyboardColors.ColorScheme,
    ): Triple<KeyboardTheme, KeyboardTheme, KeyboardTheme> {
        if (theme.id == MonetPalette.ID) {
            return Triple(
                theme,
                theme,
                KeyboardTheme(theme.id, theme.name, monetDarkFallback),
            )
        }
        return Triple(theme, lightTheme, darkTheme)
    }

    /** 覆盖层里的 keyPatches → 草稿补丁表（非法定位/字段跳过）。 */
    fun parseKeyPatches(keyPatches: JsonObject?): Map<KeyLayoutGeometry.KeyPath, Map<String, String?>> {
        if (keyPatches == null) return emptyMap()
        val out = linkedMapOf<KeyLayoutGeometry.KeyPath, LinkedHashMap<String, String?>>()
        for ((layoutId, byKey) in keyPatches) {
            val byKeyObj = byKey as? JsonObject ?: continue
            for ((rc, fields) in byKeyObj) {
                val parts = rc.split(":")
                if (parts.size != 2) continue
                val r = parts[0].toIntOrNull() ?: continue
                val c = parts[1].toIntOrNull() ?: continue
                val fieldsObj = fields as? JsonObject ?: continue
                val path = KeyLayoutGeometry.KeyPath(layoutId, r, c)
                val m = out.getOrPut(path) { LinkedHashMap() }
                for ((field, value) in fieldsObj) {
                    if (com.jobeen.hime.skin.model.KeyStyleRole.byJsonName(field) == null) continue
                    m[field] = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                }
                if (m.isEmpty()) out.remove(path)
            }
        }
        return out
    }

    /** 供单测/诊断：当前快照的 (skinId, generation)。 */
    fun currentIdentity(): Pair<String, Int>? = synchronized(lock) {
        current?.let { it.skinId to it.generation }
    }

    /** 供单测：清掉内存快照（不删盘上覆盖层）。 */
    fun clearMemoryForTest() {
        synchronized(lock) {
            current = null
            currentPatches = emptyMap()
            currentStamp = -1L
        }
    }

    /** 供单测：直接置入一份快照（不读盘）。 */
    fun setForTest(snapshot: SkinSnapshot, patches: Map<KeyLayoutGeometry.KeyPath, Map<String, String?>> = emptyMap()) {
        synchronized(lock) {
            current = snapshot
            currentPatches = patches
            currentStamp = 0L
        }
    }
}
