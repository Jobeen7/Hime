// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.graphics.Color
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.base.util.AtomicFiles
import com.jobeen.hime.skin.store.SkinCatalog
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * 用户新建主题（C5 新增主题入口）：空白主题包的创建与回读。
 *
 * 落盘只走既有口径，不新建存储文件／格式：
 * - 包文件：与内置包同一 ThemePack JSON 格式（[ThemePackParser] 可读），
 *   存 `skins/<id>/theme-pack.json`，与导入皮肤的源文件同一目录布局；
 *   写盘走 [AtomicFiles.write]（[SkinImporter] 内部装源文件同一原子写 helper）。
 * - 登记：[SkinCatalog.upsert]，来源 [SOURCE]，不碰内置包登记；
 *   内置包登记（`seedBundled`）只动来源为 `bundled-theme-pack` 的条目，
 *   用户条目不受影响。
 *
 * 列表机制（勘查结论）：主题页清单的唯一数据源是
 * [ThemePackStore.families()]（内置包，进程内缓存）；用户导入皮肤
 * 在本页没有列表入口，只有已激活那一条的停用行（`MergeWiring.activeSkin()`）。
 * 因此新建主题要进清单，必须进 `families()`：[ThemePackStore.load] 在
 * 内置包之后追加 [loadAll] 的结果，[ThemePackStore.addUserPack] 在创建后
 * 把新包并进已缓存的报告——激活、切换、重启回读全部走既有包家族路径，
 * 不另立第二份列表。损坏的用户包文件只跳过、不抛异常（创建路径写前已
 * 校验可解析；损坏只可能来自外部篡改）。
 */
object UserThemePack {

    /** 用户新建主题在登记表里的来源值（与内置 `bundled-theme-pack` 区分）。 */
    const val SOURCE = "user-theme-pack"

    /** 包文件在 `skins/<id>/` 下的文件名（与导入源文件同目录、同写盘 helper）。 */
    const val PACK_FILE_NAME = "theme-pack.json"

    /** 用户新建包的稳定 id 前缀（`pack:` 是内置清单保留前缀，不复用）。 */
    const val ID_PREFIX = "user:"

    /** 新建主题的默认名（首个）；重名时依次加 ` 2`、` 3`…… */
    const val DEFAULT_NAME = "新建主题"

    fun packFile(root: File, skinId: String): File =
        File(SkinCatalog.skinDir(root, skinId), PACK_FILE_NAME)

    /** 包文件上限与解析器同口径，读前先判长。 */
    const val MAX_PACK_BYTES = 256L * 1024

    /**
     * 配色方案 -> 空白主题包（纯函数）：把当前生效主题的配色原样抄成
     * ThemePack 的 21 个必填角色。
     *
     * 正向投影（[ThemePack.toColorScheme]）不是单射，三处按注释回填，
     * 再投影后与原方案在保留字段上逐项相等（见 [UserThemePackTest]）：
     * - `backgroundColor` / `keyboardColor`：正向取
     *   `composite(keyboardColor, backgroundColor)` 合成底色；反向两项
     *   都取合成后的 `scheme.background`（不透明色合成自反，内置默认
     *   主题全是不透明色；半透明源会损失一层透明度，创建后即为新基准）。
     * - `keyShadowColor` / `spaceBarColor` / `clipboardEntryColor` /
     *   `genericActiveForegroundColor`：正向投影不取这四项（渲染不读），
     *   反向取同义槽位（键阴影／特殊键底／按键底／按键字），值仅保留
     *   在包文件与快照色表里，不影响渲染。
     * - 描边三项正向恒透明，不进包；`waterRippleColor` 与 8 个独立配色
     *   角色有值时原样保留，无值时缺省（解析器不强制）。
     */
    fun blankPackFromScheme(
        scheme: KeyboardColors.ColorScheme,
        name: String,
        skinId: String,
        isDark: Boolean,
    ): ThemePack {
        val colors = LinkedHashMap<String, Int>()
        fun putRole(role: String, value: Int) {
            colors[role] = value
        }
        putRole("backgroundColor", scheme.background)
        putRole("barColor", scheme.panel.background)
        putRole("keyboardColor", scheme.background)
        putRole("keyBackgroundColor", scheme.keyBackground)
        putRole("keyTextColor", scheme.keyText)
        putRole("candidateTextColor", scheme.panel.candidateText)
        putRole("candidateLabelColor", scheme.panel.candidateIndex)
        putRole("candidateCommentColor", scheme.panel.candidateComment ?: scheme.panel.candidateIndex)
        putRole("altKeyBackgroundColor", scheme.specialKeyBackground)
        putRole("altKeyTextColor", scheme.specialKeyText)
        putRole("accentKeyBackgroundColor", scheme.accentKeyBackground)
        putRole("accentKeyTextColor", scheme.accentKeyText)
        putRole("keyPressHighlightColor", scheme.keyPressed)
        putRole("keyShadowColor", scheme.keyShadowColor ?: Color.TRANSPARENT)
        putRole("popupBackgroundColor", scheme.panel.candidateBackground)
        putRole("popupTextColor", scheme.toastText)
        putRole("spaceBarColor", scheme.specialKeyBackground)
        putRole("dividerColor", scheme.panel.candidateDivider)
        putRole("clipboardEntryColor", scheme.keyBackground)
        putRole("genericActiveBackgroundColor", scheme.panel.selectedCandidateText)
        putRole("genericActiveForegroundColor", scheme.keyText)
        // 8 个独立配色角色：有值原样保留，无值缺省。
        scheme.keyAltText?.let { colors["keyAltTextColor"] = it }
        scheme.keyIcon?.let { colors["keyIconColor"] = it }
        scheme.altKeyIcon?.let { colors["altKeyIconColor"] = it }
        scheme.accentKeyIcon?.let { colors["accentKeyIconColor"] = it }
        scheme.spaceKeyText?.let { colors["spaceKeyTextColor"] = it }
        scheme.spaceKeyIcon?.let { colors["spaceKeyIconColor"] = it }
        scheme.backspaceKeyText?.let { colors["backspaceKeyTextColor"] = it }
        scheme.backspaceKeyIcon?.let { colors["backspaceKeyIconColor"] = it }
        // 回车两档底色/前景：有值原样保留，无值缺省（解析回落）。
        scheme.enterKeyNeutralBackground?.let {
            colors["enterKeyNeutralBackgroundColor"] = it
        }
        scheme.enterKeyAccentBackground?.let {
            colors["enterKeyAccentBackgroundColor"] = it
        }
        scheme.enterKeyNeutralText?.let {
            colors["enterKeyNeutralTextColor"] = it
        }
        scheme.enterKeyAccentText?.let {
            colors["enterKeyAccentTextColor"] = it
        }
        // 工具栏／候选细色／键边框：有值原样保留（与投影同口径，
        // 透明描边不写、回落透明）。
        colors["toolbarIconColor"] = scheme.panel.toolbarIcon
        colors["toolbarTextColor"] = scheme.panel.toolbarText
        colors["candidateBackgroundColor"] = scheme.panel.candidateBackground
        scheme.panel.candidatePressed?.let {
            colors["candidatePressedColor"] = it
        }
        scheme.panel.preferredText?.let {
            colors["preferredCandidateTextColor"] = it
        }
        scheme.panel.preferredBackground?.let {
            colors["preferredCandidateBackgroundColor"] = it
        }
        scheme.panel.preferredComment?.let {
            colors["preferredCandidateCommentColor"] = it
        }
        scheme.panel.preferredIndex?.let {
            colors["preferredCandidateIndexColor"] = it
        }
        scheme.panel.verticalSeparator?.let {
            colors["candidateSeparatorColor"] = it
        }
        if (scheme.keyBorderStroke != Color.TRANSPARENT) {
            colors["keyBorderColor"] = scheme.keyBorderStroke
        }
        if (scheme.specialKeyBorderStroke != Color.TRANSPARENT) {
            colors["altKeyBorderColor"] = scheme.specialKeyBorderStroke
        }
        if (scheme.accentKeyBorderStroke != Color.TRANSPARENT) {
            colors["accentKeyBorderColor"] = scheme.accentKeyBorderStroke
        }
        return ThemePack(
            skinId = skinId,
            assetPath = "skins/$skinId/$PACK_FILE_NAME",
            name = name,
            isDark = isDark,
            version = "2.1",
            colors = colors,
            backgroundImage = scheme.backgroundImageAsset,
            // M-H2：新建主题继承源主题的模糊／亮度（不只配色）——
            // 源主题带背景图 blur/亮度时，新建包原值携带。
            candidateTextSize = scheme.candidateTextSizeSp,
            backgroundBlurRadius = scheme.backgroundBlurRadiusDp,
            backgroundBrightness = scheme.backgroundBrightness,
            backgroundGradient = scheme.backgroundGradient,
            cornerRadiusDp = scheme.cornerRadiusOverride,
            keyBorderWidthDp = scheme.cornerRadiusOverride?.let {
                scheme.keyBorderWidthDp
            },
            keyHMarginDp = scheme.keyHMarginOverride,
            keyVMarginDp = scheme.keyVMarginOverride,
        )
    }

    /** 主题包 -> JSON 字节（与内置包文件同一字段集，[ThemePackParser] 可读）。 */
    fun encode(pack: ThemePack): ByteArray {
        val root: JsonObject = buildJsonObject {
            put("name", pack.name)
            put("isDark", pack.isDark)
            put("version", pack.version)
            if (pack.backgroundImage != null) put("backgroundImage", pack.backgroundImage)
            else put("backgroundImage", JsonNull)
            // M-H2：模糊／亮度随包落盘（与 ThemePackParser 的读字段同名），
            // 否则新建包继承的值在下次加载时丢回默认值。
            put("backgroundBlurRadius", pack.backgroundBlurRadius.toDouble())
            put("backgroundBrightness", pack.backgroundBrightness.toDouble())
            for ((field, gradient) in listOf(
                "backgroundGradient" to pack.backgroundGradient,
                "keyBackgroundGradient" to pack.keyBackgroundGradient,
            )) {
                gradient?.let {
                    put(field, buildJsonObject {
                        put("colors", kotlinx.serialization.json.JsonArray(it.colors.map { color ->
                            kotlinx.serialization.json.JsonPrimitive(color)
                        }))
                        put("direction", it.direction)
                    })
                }
            }
            for ((role, value) in pack.colors) {
                put(role, value)
            }
            // 整套皮肤包落盘须全字段往返：绑定五项／点九开关／每皮
            // 按键音／键盘高度四档此前只解析不写出，导入整套包后
            // 重启即丢绑定。字段名与 ThemePackParser 读口径一致；
            // 全空项不写，旧包字节形态不变。
            val binding = pack.binding
            binding.font?.let {
                put(
                    "bindFont",
                    com.jobeen.hime.data.keyboard.theme.FontChoice.store(it),
                )
            }
            binding.fontSet?.let { put("bindFontSet", it) }
            binding.iconThemeId?.let { put("bindIconTheme", it) }
            binding.layoutId?.let { put("bindLayout", it) }
            binding.sound?.takeIf { !it.isEmpty }?.let { sound ->
                put(
                    "bindSound",
                    buildJsonObject {
                        sound.enabled?.let { put("enabled", it) }
                        sound.volume?.let { put("volume", it) }
                        sound.customSoundPath?.let { put("customSoundPath", it) }
                    },
                )
                sound.setName?.let { put("boundSoundSet", it) }
            }
            if (pack.candidateBarUsesNinePatch) {
                put("candidateBarUsesNinePatch", true)
            }
            if (pack.floatingCandidatesUseNinePatch) {
                put("floatingCandidatesUseNinePatch", true)
            }
            if (pack.candidateSurfaceImage != null || pack.floatingSurfaceImage != null) {
                put("surfaceImages", buildJsonObject {
                    pack.candidateSurfaceImage?.let { put("candidate", it) }
                    pack.floatingSurfaceImage?.let { put("floating", it) }
                })
            }
            if (pack.keySurfaces.isNotEmpty()) {
                put("keySurfaceImages", buildJsonObject {
                    pack.keySurfaces.forEach { (selector, surface) ->
                        put(selector, buildJsonObject {
                            surface.normal?.let { put("normal", it) }
                            surface.pressed?.let { put("pressed", it) }
                        })
                    }
                })
            }
            if (!pack.keySounds.isEmpty) {
                put(
                    "keySounds",
                    buildJsonObject {
                        pack.keySounds.click?.let { put("click", it) }
                        pack.keySounds.delete?.let { put("delete", it) }
                        pack.keySounds.modifier?.let { put("modifier", it) }
                        if (pack.keySounds.actions.isNotEmpty()) {
                            put("actions", buildJsonObject {
                                pack.keySounds.actions.forEach { (action, ref) -> put(action, ref) }
                            })
                        }
                    },
                )
            }
            // 候选字号随包写出（此前只解析不写出，编辑保存后重启丢）。
            pack.candidateTextSize?.let { put("candidateTextSize", it.toDouble()) }
            // 皮肤指定几何随包写出（字段名与 ThemePackParser 读口径
            // 一致；全空不写，旧包字节形态不变）。
            if (pack.cornerRadiusDp != null || pack.keyBorderWidthDp != null ||
                pack.keyHMarginDp != null || pack.keyVMarginDp != null
            ) {
                put(
                    "geometry",
                    buildJsonObject {
                        pack.cornerRadiusDp?.let { put("cornerRadius", it.toDouble()) }
                        pack.keyBorderWidthDp?.let { put("borderWidth", it.toDouble()) }
                        pack.keyHMarginDp?.let { put("keyHMargin", it.toDouble()) }
                        pack.keyVMarginDp?.let { put("keyVMargin", it.toDouble()) }
                    },
                )
            }
            pack.keyboardHeight?.let { tiers ->
                put(
                    "keyboardHeight",
                    buildJsonObject {
                        tiers.portrait?.let { put("heightPercent", it) }
                        tiers.landscape?.let { put("heightPercentLandscape", it) }
                        tiers.tabletPortrait?.let { put("heightPercentTablet", it) }
                        tiers.tabletLandscape?.let {
                            put("heightPercentTabletLandscape", it)
                        }
                    },
                )
            }
        }
        return JsonUtil.lenientPretty.encodeToString(JsonObject.serializer(), root)
            .toByteArray(Charsets.UTF_8)
    }

    /**
     * 下一个可用的新建名与 id（按登记表现状去重；重名只可能来自多次新建，
     * 不扫磁盘文件）。
     */
    fun nextNameAndId(root: File): Pair<String, String> {
        var index = 1
        while (true) {
            val name = if (index == 1) DEFAULT_NAME else "$DEFAULT_NAME $index"
            val skinId = if (index == 1) "${ID_PREFIX}new-theme"
            else "${ID_PREFIX}new-theme-$index"
            if (SkinCatalog.get(root, skinId) == null) return name to skinId
            index++
        }
    }

    /**
     * 新建空白主题并落盘：包文件原子写 + 登记表 upsert；任一步失败返回 null，
     * 不留半成品登记（先写文件再登记，登记失败时删包文件）。
     * 落盘漏斗见 [savePack]；调用方在 IO 线程调。
     */
    fun create(root: File, scheme: KeyboardColors.ColorScheme, isDark: Boolean): ThemePack? {
        val (name, skinId) = nextNameAndId(root)
        val pack = blankPackFromScheme(scheme, name, skinId, isDark)
        return if (savePack(root, pack)) pack else null
    }

    /**
     * M-A7 收敛：落盘一主题包的唯一漏斗（新建 C5）——
     * 包文件原子写 + 登记表 upsert（来源 [SOURCE]）；任一步失败返回
     * false，不留半成品登记（登记失败时删包文件）。调用方在 IO 线程调。
     */
    fun savePack(root: File, pack: ThemePack): Boolean {
        val bytes = encode(pack)
        val file = packFile(root, pack.skinId)
        // 同 id 重存时先留旧包字节：登记失败恢复旧包，不连旧好包一起删。
        val previousBytes = runCatching {
            if (file.isFile && file.length() <= MAX_PACK_BYTES) file.readBytes() else null
        }.getOrNull()
        val written = runCatching {
            AtomicFiles.write(file, bytes)
            true
        }.getOrDefault(false)
        if (!written) return false
        val entry = SkinCatalog.Entry(
            id = pack.skinId,
            name = pack.name,
            source = SOURCE,
            hash = DigestUtil.sha256Hex(bytes),
            styleSource = PACK_FILE_NAME,
        )
        if (!SkinCatalog.upsert(root, entry)) {
            runCatching {
                if (previousBytes != null) {
                    AtomicFiles.write(file, previousBytes)
                } else {
                    file.delete()
                }
            }
            return false
        }
        return true
    }

    /**
     * M-A7/M-I14 删除漏斗：只删来源为 [SOURCE] 的用户新建主题包
     * （内置包不可经此路删）；删包文件 + 登记条目。文件已缺失时
     * 仍清登记。内存侧由调用方调 [ThemePackStore.removeUserPack]。
     */
    fun delete(root: File, skinId: String): Boolean {
        val entry = SkinCatalog.get(root, skinId) ?: return false
        if (entry.source != SOURCE) return false
        runCatching { packFile(root, skinId).delete() }
        return SkinCatalog.remove(root, skinId)
    }

    /**
     * 回读全部用户新建主题包（登记表来源 [SOURCE] 的条目逐个解析包文件；
     * 文件缺失／损坏只跳过该套，不抛异常、不阻塞其余套）。
     */
    fun loadAll(root: File): List<ThemePack> = loadAllWithFailures(root).first

    /**
     * M-I3：与 [loadAll] 同口径，但把失败也带出来——损坏的用户包不得
     * 静默消失：失败项含 skinId、原因与登记名，供
     * [ThemePackStore.load] 并进 `LoadReport.failures`（与内置包同一
     * 展示行：计数 + 名称）与 `DiagLog`。
     */
    fun loadAllWithFailures(root: File): Pair<List<ThemePack>, List<ThemePackStore.PackFailure>> {
        val packs = ArrayList<ThemePack>()
        val failures = ArrayList<ThemePackStore.PackFailure>()
        for (entry in SkinCatalog.load(root).entries) {
            if (entry.source != SOURCE) continue
            val file = packFile(root, entry.id)
            if (!file.exists()) {
                failures.add(
                    ThemePackStore.PackFailure(
                        skinId = entry.id,
                        assetPath = "skins/${entry.id}/$PACK_FILE_NAME",
                        reason = "file_missing",
                        displayName = entry.name,
                    ),
                )
                continue
            }
            if (file.length() > MAX_PACK_BYTES) {
                failures.add(
                    ThemePackStore.PackFailure(
                        skinId = entry.id,
                        assetPath = "skins/${entry.id}/$PACK_FILE_NAME",
                        reason = "file_too_large",
                        displayName = entry.name,
                    ),
                )
                continue
            }
            val bytes = runCatching { file.readBytes() }.getOrNull()
                ?: run {
                    failures.add(
                        ThemePackStore.PackFailure(
                            skinId = entry.id,
                            assetPath = "skins/${entry.id}/$PACK_FILE_NAME",
                            reason = "file_unreadable",
                            displayName = entry.name,
                        ),
                    )
                    continue
                }
            when (val parsed = ThemePackParser.parse(bytes, entry.id, "skins/${entry.id}/$PACK_FILE_NAME")) {
                is ThemePackResult.Ok -> packs.add(parsed.pack)
                is ThemePackResult.Failed -> failures.add(
                    ThemePackStore.PackFailure(
                        skinId = entry.id,
                        assetPath = "skins/${entry.id}/$PACK_FILE_NAME",
                        reason = parsed.reason,
                        displayName = entry.name,
                    ),
                )
            }
        }
        return packs to failures
    }
}
