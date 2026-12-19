// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.graphics.Color
import com.jobeen.hime.base.feedback.KeySoundKind
import com.jobeen.hime.base.feedback.ThemeSoundActions
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.model.KeyboardHeightTiers
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.parseSkinHexColor
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.Locale

/**
 * 内置主题包（F09b）：随包发行的主题包文件（assets 内
 * `skin/bundled/themes/` 目录下的 JSON 文件，来源记“内置主题包”）。
 *
 * 文件格式：单变体色表 JSON（name / isDark / version / backgroundImage /
 * 21 个 ARGB 整数色角色 + 可选 waterRippleColor + 可选选中候选文字色
 * preferredCandidateTextColor + 可选 8 个独立配色角色
 * （§3.2-7：keyAltTextColor / keyIconColor / altKeyIconColor /
 * accentKeyIconColor / spaceKeyTextColor / spaceKeyIconColor /
 * backspaceKeyTextColor / backspaceKeyIconColor）+ 可选回车两档底色
 * （enterKeyNeutralBackgroundColor / enterKeyAccentBackgroundColor，
 * 单独解析的可选角色，与 waterRippleColor 同口径）+ 可选绑定
 * bindFont / bindFontSet / bindIconTheme / bindLayout / bindSound 与对端 bound* 五字段，见 [ThemeBinding]）+ 可选两个点九开关
 * candidateBarUsesNinePatch / floatingCandidatesUseNinePatch）+ 可选每皮按键音
 * keySounds（click / delete / modifier 三档，见 [ThemeKeySounds]）+ 可选背景图效果
 * backgroundBlurRadius（dp，0–25，缺失 = 0 不模糊）/
 * backgroundBrightness（乘子，0–2，缺失 = 1.0 不变，C1+C2））。未知键一律忽略，
 * 不因新字段报错；缺失必填项时解析失败并给出原因，绝不静默补默认值
 * 冒充可用（损坏包的诚实报错口径，见 [ThemePackParser]）。
 *
 * 映射到 Hime 的两条路（同一份色表，不另建模型）：
 * - 键盘配色：[toColorScheme] 投影为 [KeyboardColors.ColorScheme]，
 *   经 [KeyboardColors.themeFor] 的包分支生效（唯一渲染大脑零改动）；
 * - 快照外观半边：[toSkinStyle] 转 [SkinStyle]（全部角色原样保留，
 *   含 ColorScheme 无对应槽位的角色，供 F10 快照与 E11 编辑器消费）。
 */
data class ThemePack(
    /** 稳定 id（`pack:<slug>`；slug 由内置清单定，不由文件名现算）。 */
    val skinId: String,
    /** assets 内相对路径（`skin/bundled/themes/<file>`）。 */
    val assetPath: String,
    val name: String,
    val isDark: Boolean,
    val version: String,
    /** 角色名 -> ARGB 整数（含可选 waterRippleColor；顺序与文件一致）。 */
    val colors: Map<String, Int>,
    /** 背景图（内置包均为 null；非 null 时为包内资产逻辑 id）。 */
    val backgroundImage: String?,
    /**
     * 主题绑定（§3.2-9，可选；缺失＝无绑定）：切主题时应用绑定、
     * 换回时恢复用户全局选择（见 [ThemeBindingApplier]）。
     */
    val binding: ThemeBinding = ThemeBinding(),
    /**
     * 候选栏用点九贴图（§3.2-12，包 JSON 可选布尔字段；缺失/非布尔
     * = 关）。贴图本身属 §3.2-6 主题表面工作，此处只记开关。
     */
    val candidateBarUsesNinePatch: Boolean = false,
    /** 悬浮候选窗用点九贴图（§3.2-12，同上）。 */
    val floatingCandidatesUseNinePatch: Boolean = false,
    /**
     * 背景图模糊半径（C1+C2，包 JSON 可选数字，单位 dp；0 = 不模糊，
     * 钳制 0–25，缺失/非法 = 0，外观不变）。
     * 口径：外部模型同款字段为 `blurRadius`（0–25，0 = 不模糊），
     * Hime 取同一范围；内置包均无此键。
     */
    val backgroundBlurRadius: Float = 0f,
    /**
     * 背景图亮度乘子（C1+C2，包 JSON 可选数字；1.0 = 不变，
     * 钳制 0–2，缺失/非法 = 1.0，外观不变）。
     * 口径：外部模型同款字段为 `brightness`（0–100，默认 70 即
     * 加深 30%），Hime 改乘子语义（0.7 ≈ 外部 70）；内置包
     * 均无此键。
     */
    val backgroundBrightness: Float = 1f,
    /**
     * 每皮按键音（C 项，可选；缺失＝该包无自带音效，各档播放时
     * 回退标准音）：三档引用的包内相对路径，见 [ThemeKeySounds]。
     * 末位参数，带默认值——已有按名/按位构造均不受影响。
     */
    val keySounds: ThemeKeySounds = ThemeKeySounds(),
    /**
     * 主题级键盘高度四档（M-R5/M-Y3，可选；缺失＝不覆盖布局四档
     * 与 App 设置）：包 JSON 可选 `keyboardHeight` 对象，四档
     * 百分比与布局级同语义（手机竖／横、平板竖／横，域 20–200，
     * 以整屏高为基准）。
     */
    val keyboardHeight: KeyboardHeightTiers? = null,
    /**
     * 候选主文字字号（sp，可选；包 JSON `candidateTextSize`，钳制
     * 8–28 与主题编辑器滑杆同域；缺失 = 未指定，渲染回落 18 基线）。
     */
    val candidateTextSize: Float? = null,
    /**
     * 候选/悬浮表面图（可选；包 JSON `surfaceImages` 对象的
     * `candidate` / `floating` 两键，值为包内相对路径，校验与
     * backgroundImage 同口径，不安全路径整包失败；缺失 = 无表面图，
     * 点九开关不改纯色渲染）。
     */
    val candidateSurfaceImage: String? = null,
    val floatingSurfaceImage: String? = null,
    /**
     * 皮肤指定几何（包 JSON 可选 `geometry` 对象，dp）：键圆角／
     * 边框宽／横竖键距。null = 未指定（resolve 回落用户全局设置，
     * 旧包行为不变）；有值时按分层链压过用户全局。外部皮肤包
     * 转换层由逐键 geometry 样式（cornerRadius/borderSize/insets）
     * 归并写入。
     */
    val cornerRadiusDp: Float? = null,
    val keyBorderWidthDp: Float? = null,
    val keyHMarginDp: Float? = null,
    val keyVMarginDp: Float? = null,
    /** Optional linear ramps. Missing fields keep the original solid-colour behaviour. */
    val backgroundGradient: SkinBackgroundGradient? = null,
    val keyBackgroundGradient: SkinBackgroundGradient? = null,
    /** Per-kind keycap artwork: selector -> normal/pressed asset IDs. */
    val keySurfaces: Map<String, ThemePackKeySurface> = emptyMap(),
) {
    /** 角色色值取用：缺失返回 null（调用方按缺失处理，不补默认值）。 */
    fun color(role: String): Int? = colors[role]
}

/** Normal and pressed raster assets selected by a semantic keyboard key role. */
data class ThemePackKeySurface(
    val normal: String? = null,
    val pressed: String? = null,
)
/**
 * 每皮按键音（C 项）：主题包自带的按键音效引用，三档——普通键
 * click / 删除键 delete / 修饰键 modifier（与引擎的三档音效
 * click / delete / modifier 对应；内置包目前三档全空，
 * 字段存在、未写）。值是包内相对路径（如 `sounds/click.wav`），
 * 解析时已校验为安全相对路径（禁绝对路径与 `..` 越界）与可解码
 * 扩展名（见 ThemeKeySoundsParser.SUPPORTED_SOUND_EXTENSIONS，
 * `.caf` 等不支持，整包失败）；
 * 未写的档 = 该档无每皮音，播放时回退标准音（应用级自定义
 * 音效/出厂音）。与应用级 `bindSound`（单文件自定义音效绑定）
 * 不同：这里是每档一音、随包走；两者并存时每皮音优先于
 * 应用级自定义音（播放接线见 InputFeedbacks.themeKeySoundEffect，
 * 其回退链与既有皮肤音一致）。
 */
data class ThemeKeySounds(
    val click: String? = null,
    val delete: String? = null,
    val modifier: String? = null,
    /** Specific keyboard action selector (e.g. `space` or `character:1`) → pack-relative audio. */
    val actions: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean get() = click == null && delete == null && modifier == null && actions.isEmpty()

    /** 取某档引用的包内相对路径；未写返回 null。 */
    fun refFor(kind: KeySoundKind): String? = when (kind) {
        KeySoundKind.Click -> click
        KeySoundKind.Delete -> delete
        KeySoundKind.Modifier -> modifier
    }

    /**
     * 档位 -> 资产 id（`"<skinId>/<包内相对路径>"`，包作用域，
     * 跨包不撞；两档引用同一文件时资产 id 相同，注册表只装一份样本）。
     */
    fun assetIds(skinId: String): Map<KeySoundKind, String> =
        KeySoundKind.entries.mapNotNull { kind ->
            refFor(kind)?.let { kind to "$skinId/$it" }
        }.toMap()

    /** Action selector → pack-scoped asset id. */
    fun actionAssetIds(skinId: String): Map<String, String> =
        actions.filter { (selector, ref) ->
            ThemeSoundActions.isValid(selector) &&
                ThemeKeySoundsParser.isSafeRelativeSoundRef(ref) &&
                ThemeKeySoundsParser.isSupportedSoundExtension(ref)
        }.mapValues { (_, ref) -> "$skinId/$ref" }

    fun referencedFiles(): Set<String> =
        (listOfNotNull(click, delete, modifier) + actions
            .filter { (selector, _) -> ThemeSoundActions.isValid(selector) }.values)
            .filter {
                ThemeKeySoundsParser.isSafeRelativeSoundRef(it) &&
                    ThemeKeySoundsParser.isSupportedSoundExtension(it)
            }.toSet()

    /**
     * 落盘映射（资产 id -> 包目录下的实际文件）：只含磁盘上真实
     * 存在的文件；缺失文件不进安装表，该档播放时回退出厂音。
     * 只做路径拼接与存在性检查，不读文件内容、不做解码；
     * 引用本身不安全时（直接构造绕过解析）同样跳过，不越界读盘。
     */
    fun installFiles(skinId: String, packDir: File): Map<String, File> =
        referencedFiles().mapNotNull { ref ->
            if (!ThemeKeySoundsParser.isSafeRelativeSoundRef(ref)) null
            else {
                val file = File(packDir, ref)
                if (file.isFile) "$skinId/$ref" to file else null
            }
        }.toMap()
}

/** `keySounds` 解析结果：成功带档位与逐动作引用，失败带稳定原因码与诊断细节。 */
sealed class ThemeKeySoundsResult {
    data class Ok(val sounds: ThemeKeySounds) : ThemeKeySoundsResult()
    data class Failed(val reason: String, val detail: String) : ThemeKeySoundsResult()
}

object ThemeKeySoundsParser {

    private val KIND_KEYS: List<Pair<KeySoundKind, String>> = listOf(
        KeySoundKind.Click to "click",
        KeySoundKind.Delete to "delete",
        KeySoundKind.Modifier to "modifier",
    )

    /**
     * 解析可选 `keySounds` 对象：缺失/null = 三档全空；空白字符串值
     * = 该档未写；对象内未知键忽略；非对象 / 非字符串值 / 不安全
     * 路径 = 整包失败（与 backgroundImage / bindSound 同口径，
     * 不静默丢弃写错的引用）。
     */
    fun parse(raw: JsonElement?): ThemeKeySoundsResult {
        if (raw == null || raw is JsonNull) return ThemeKeySoundsResult.Ok(ThemeKeySounds())
        val obj = raw as? JsonObject
            ?: return ThemeKeySoundsResult.Failed(
                "invalid_key_sounds", "keySounds is not an object",
            )
        val refs = mutableMapOf<KeySoundKind, String>()
        val actionRefs = LinkedHashMap<String, String>()
        for ((kind, key) in KIND_KEYS) {
            when (val v = obj[key]) {
                null, is JsonNull -> Unit
                is JsonPrimitive -> {
                    if (!v.isString) {
                        return ThemeKeySoundsResult.Failed(
                            "invalid_key_sounds", "keySounds.$key is not a string",
                        )
                    }
                    val text = v.content.trim()
                    if (text.isEmpty()) Unit
                    else if (!isSafeRelativeSoundRef(text)) {
                        return ThemeKeySoundsResult.Failed(
                            "invalid_key_sounds",
                            "keySounds.$key is not a safe relative path",
                        )
                    } else if (!isSupportedSoundExtension(text)) {
                        // M-Y1（m8）：SoundPool 解不了 `.caf` 等扩展名；
                        // 解析期即以稳定原因码整包失败（进 LoadReport.failures
                        // 与主题页失败展示，用户可见），不静默回退出厂音。
                        return ThemeKeySoundsResult.Failed(
                            "unsupported_sound_format",
                            "keySounds.$key uses an unsupported audio format: $text",
                        )
                    } else refs[kind] = text
                }
                else -> return ThemeKeySoundsResult.Failed(
                    "invalid_key_sounds", "keySounds.$key is not a string",
                )
            }
        }
        when (val actions = obj["actions"]) {
            null, is JsonNull -> Unit
            is JsonObject -> {
                if (actions.size > ThemeSoundActions.MAX_ACTIONS) {
                    return ThemeKeySoundsResult.Failed(
                        "invalid_key_sounds", "keySounds.actions exceeds the supported limit",
                    )
                }
                for ((selector, value) in actions) {
                    if (!ThemeSoundActions.isValid(selector)) {
                        return ThemeKeySoundsResult.Failed(
                            "invalid_key_sounds", "keySounds.actions contains an unsupported selector",
                        )
                    }
                    val primitive = value as? JsonPrimitive
                        ?: return ThemeKeySoundsResult.Failed(
                            "invalid_key_sounds", "keySounds.actions value is not a string",
                        )
                    if (!primitive.isString) {
                        return ThemeKeySoundsResult.Failed(
                            "invalid_key_sounds", "keySounds.actions value is not a string",
                        )
                    }
                    val text = primitive.content.trim()
                    if (text.isEmpty()) continue
                    if (!isSafeRelativeSoundRef(text)) {
                        return ThemeKeySoundsResult.Failed(
                            "invalid_key_sounds", "keySounds.actions reference is not a safe relative path",
                        )
                    }
                    if (!isSupportedSoundExtension(text)) {
                        return ThemeKeySoundsResult.Failed(
                            "unsupported_sound_format",
                            "keySounds.actions uses an unsupported audio format: $text",
                        )
                    }
                    actionRefs[selector] = text
                }
            }
            else -> return ThemeKeySoundsResult.Failed(
                "invalid_key_sounds", "keySounds.actions is not an object",
            )
        }
        return ThemeKeySoundsResult.Ok(
            ThemeKeySounds(
                click = refs[KeySoundKind.Click],
                delete = refs[KeySoundKind.Delete],
                modifier = refs[KeySoundKind.Modifier],
                actions = actionRefs,
            ),
        )
    }

    /**
     * 安全相对路径：不以 `/` 开头、不含 `..` 路径段（禁越界出包目录）。
     * 空串不由这里判定（解析层先把空白值按未写处理）。
     */
    fun isSafeRelativeSoundRef(ref: String): Boolean {
        // Sound references are normalized, forward-slash relative paths.
        // Callers can construct ThemeKeySounds directly, so this also guards
        // archive export from backslashes, drive prefixes and dot segments.
        if (ref.isBlank() || ref.startsWith("/") || ref.startsWith("\\") ||
            ref.contains('\\') || ref.contains(':')
        ) return false
        val parts = ref.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return false
        if (parts.any { part -> part.any { c -> c.code < 32 || c.code == 127 } }) return false
        return true
    }

    /**
     * M-Y1（m8）：SoundPool 可解码的音频扩展名（Android 平台解码器
     * 口径；`.caf` 等不在此列）。无扩展名同样不支持（无法验证可解码）。
     */
    fun isSupportedSoundExtension(ref: String): Boolean {
        val ext = ref.substringAfterLast('.', "").lowercase()
        return ext in SUPPORTED_SOUND_EXTENSIONS
    }

    private val SUPPORTED_SOUND_EXTENSIONS = setOf("wav", "mp3", "ogg", "flac", "m4a", "aac")
}

/** 主题包解析结果：成功带包，失败带稳定原因码与诊断细节（细节只记日志，不进 UI）。 */
sealed class ThemePackResult {
    /**
     * FMT-m4：未知键汇总（记 issue，不拒收）。空表 = 文件只含已知键；
     * 调用方与测试由此断言未知键口径。
     */
    data class Ok(val pack: ThemePack, val unknownKeys: List<String> = emptyList()) :
        ThemePackResult()
    data class Failed(val reason: String, val detail: String) : ThemePackResult()
}

object ThemePackParser {

    /** 主题包文件上限 256 KB（与外观 JSON 的无图预算同口径；内置包均 < 1 KB）。 */
    const val MAX_THEME_BYTES = 256 * 1024
    const val MAX_KEY_SURFACE_SELECTORS = 64
    private val KEY_SURFACE_SELECTORS = setOf("key", "letter", "function", "action", "space", "enter", "backspace")

    private fun isSafeKeySurfaceSelector(value: String): Boolean = value in KEY_SURFACE_SELECTORS ||
        value.matches(Regex("id:key_[a-z0-9_]{1,80}"))

    private fun surfaceAsset(raw: JsonElement?): String? {
        val value = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        return value.takeIf { SkinBundleArchive.isSafeSurfaceAssetId(it) }
    }

    /** 背景图模糊半径上限（dp，C1+C2；与外部模型 blurRadius 0–25 同范围）。 */
    const val MAX_BACKGROUND_BLUR_RADIUS_DP = 25f

    /** 背景图亮度乘子范围（C1+C2；1.0 = 不变）。 */
    const val MIN_BACKGROUND_BRIGHTNESS = 0f
    const val MAX_BACKGROUND_BRIGHTNESS = 2f

    /** 必填色角色：缺任一即解析失败（缺失清单进 detail，不补默认值）。 */
    val REQUIRED_COLOR_ROLES: List<String> = listOf(
        "backgroundColor",
        "barColor",
        "keyboardColor",
        "keyBackgroundColor",
        "keyTextColor",
        "candidateTextColor",
        "candidateLabelColor",
        "candidateCommentColor",
        "altKeyBackgroundColor",
        "altKeyTextColor",
        "accentKeyBackgroundColor",
        "accentKeyTextColor",
        "keyPressHighlightColor",
        "keyShadowColor",
        "popupBackgroundColor",
        "popupTextColor",
        "spaceBarColor",
        "dividerColor",
        "clipboardEntryColor",
        "genericActiveBackgroundColor",
        "genericActiveForegroundColor",
    )

    /**
     * 可选色角色（§3.2-7：按键副字/图标/空格独立配色）：有且为整数时保留，
     * 缺失不报错（色表完整性不依赖它）；非法值忽略，不失败
     * （与 waterRippleColor 同口径）。
     */
    val OPTIONAL_COLOR_ROLES: List<String> = listOf(
        "keyAltTextColor",
        "keyIconColor",
        "altKeyIconColor",
        "accentKeyIconColor",
        "spaceKeyTextColor",
        "spaceKeyIconColor",
        "backspaceKeyTextColor",
        "backspaceKeyIconColor",
    )

    /**
     * 回车两档底色（单独的可选角色，不进 [OPTIONAL_COLOR_ROLES]：
     * 该表只含 §3.2-7 的 8 个按键副字/图标角色）：有且为整数时保留，
     * 缺失不报错；非法值忽略，不失败（与 waterRippleColor 同口径）。
     */
    val ENTER_KEY_BACKGROUND_ROLES: List<String> = listOf(
        "enterKeyNeutralBackgroundColor",
        "enterKeyAccentBackgroundColor",
    )

    /**
     * 回车两档前景（与两档底色成对的可选角色）：有底色角色就必须
     * 有前景角色——普通档底可被包写成任意色，只靠图标色推导不
     * 保证配套。缺失不报错、非法值忽略，解析回落同档图标色。
     */
    val ENTER_KEY_TEXT_ROLES: List<String> = listOf(
        "enterKeyNeutralTextColor",
        "enterKeyAccentTextColor",
    )

    /**
     * 工具栏／候选细色／键边框可选角色（单独解析，不进
     * [OPTIONAL_COLOR_ROLES]）：ColorScheme.PanelColors 与描边三项
     * 早有槽位，包此前无供值口，外部皮肤的工具栏图标色、首选候选
     * 底、键边框色只能归并丢失。缺失不报错、非法值忽略，投影
     * 回落既有角色（旧包行为不变）。
     */
    val EXTRA_COLOR_ROLES: List<String> = listOf(
        "toolbarIconColor",
        "toolbarTextColor",
        "candidateBackgroundColor",
        "candidatePressedColor",
        "preferredCandidateBackgroundColor",
        "preferredCandidateCommentColor",
        "preferredCandidateIndexColor",
        "candidateSeparatorColor",
        "keyBorderColor",
        "altKeyBorderColor",
        "accentKeyBorderColor",
    )

    /**
     * FMT-m4：解析器认识的全部顶层键。未知键不拒收，但记一条汇总 issue
     *（见 [parseObject]）；拼写错误的角色名（如 keyTextColour）不再
     * 静默丢弃。新增解析字段时须同步补进本表，否则守门测试
     * `unknownKeysAreReportedNotDropped` 会把新键误报为未知键。
     */
    val KNOWN_KEYS: Set<String> = buildSet {
        addAll(listOf("name", "isDark", "version", "backgroundImage"))
        addAll(REQUIRED_COLOR_ROLES)
        add("waterRippleColor")
        add("preferredCandidateTextColor")
        addAll(OPTIONAL_COLOR_ROLES)
        addAll(ENTER_KEY_BACKGROUND_ROLES)
        addAll(ENTER_KEY_TEXT_ROLES)
        addAll(EXTRA_COLOR_ROLES)
        addAll(
                listOf(
                    "bindFont", "bindFontSet", "bindIconTheme", "bindLayout", "bindSound",
                    "boundFont", "boundFontSet", "boundIconTheme",
                    "boundKeyboardLayout", "boundSoundSet",
                ),
            )
        addAll(
            listOf("candidateBarUsesNinePatch", "floatingCandidatesUseNinePatch"),
        )
        addAll(listOf("backgroundBlurRadius", "backgroundBrightness"))
        add("keySounds")
        add("keyboardHeight")
        add("candidateTextSize")
        add("geometry")
        add("surfaceImages")
        addAll(listOf("backgroundGradient", "keyBackgroundGradient"))
        add("keySurfaceImages")
    }

    /**
     * FMT-m1 / F-18：version 只读不验的旧口径作废。缺失（""）按旧包
     * 接受；"1" 按旧版接受（ThemeBindingTest 的既有夹具即用 "1"，
     * 1.x 是已发行的旧格式；解析不按版本分叉，旧版照单是安全的）；
     * 非空值只接受 2.x（现行格式）；未来版（3.0 / 9.9 等）拒收
     * （未来版一律拒绝），不静默照单全收。
     */
    fun isSupportedVersion(version: String): Boolean =
        version.isEmpty() || version == "1" || version.startsWith("2.")

    private val json = JsonUtil.lenient

    /**
     * 解析一份主题包字节（纯函数，可 JVM 单测；不读 assets、不碰磁盘）。
     * 失败口径：超限 / 非 JSON / 非对象 / 缺 name / 缺 isDark / 缺色角色 /
     * 色值非整数 / backgroundImage 非字符串 / version 非 2.x /
     * backgroundImage 非安全相对路径——一律 Failed，不抛异常。
     */
    fun parse(bytes: ByteArray, skinId: String, assetPath: String): ThemePackResult {
        if (bytes.size > MAX_THEME_BYTES) {
            return ThemePackResult.Failed("too_large", "size=${bytes.size}")
        }
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrElse {
            return ThemePackResult.Failed("not_utf8", it.javaClass.simpleName)
        }
        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse {
                return ThemePackResult.Failed("not_json", it.javaClass.simpleName)
            }
        return parseObject(root, skinId, assetPath)
    }

    /** 对象级解析（供 parse 与测试共用；字段逐项校验，缺失逐项记名）。 */
    fun parseObject(root: JsonObject, skinId: String, assetPath: String): ThemePackResult {
        val name = (root["name"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: return ThemePackResult.Failed("missing_name", "name absent or blank")
        // FMT-m2：isDark 只接受布尔节点。旧口径经 content 取值，
        // 字符串 "true" 也被接受为 true；booleanOrNull 只认布尔节点
        // ——但 kotlinx 的 booleanOrNull 对字符串 "true"/"false"
        // 也返回 true（content 严格解析），故须先排掉字符串节点，
        // 否则字符串 isDark 仍能通过（CI round 4 实证）。
        val isDarkNode = root["isDark"] as? JsonPrimitive
        val isDark = if (isDarkNode?.isString == true) {
            null
        } else {
            isDarkNode?.booleanOrNull
        } ?: return ThemePackResult.Failed("missing_is_dark", "isDark absent or not boolean")
        val version = (root["version"] as? JsonPrimitive)?.content ?: ""
        // FMT-m1 / F-18：未知版本拒收（见 isSupportedVersion）。
        if (!isSupportedVersion(version)) {
            return ThemePackResult.Failed("unsupported_version", "version=$version")
        }
        val backgroundImage = when (val v = root["backgroundImage"]) {
            null, is JsonNull -> null
            is JsonPrimitive -> v.content.takeIf { it.isNotBlank() }
            else -> return ThemePackResult.Failed(
                "invalid_background_image", "backgroundImage is not a string",
            )
        }
        // FMT-m3：backgroundImage 与 keySounds 同口径——禁 `/` 开头与 `..`
        // 段（isSafeRelativeSoundRef），不安全路径即整包失败，不静默收下。
        if (backgroundImage != null &&
            !ThemeKeySoundsParser.isSafeRelativeSoundRef(backgroundImage)
        ) {
            return ThemePackResult.Failed(
                "invalid_background_image",
                "backgroundImage is not a safe relative path",
            )
        }
        val colors = LinkedHashMap<String, Int>()
        val missing = ArrayList<String>()
        val invalid = ArrayList<String>()
        for (role in REQUIRED_COLOR_ROLES) {
            val raw = root[role] as? JsonPrimitive
            val value = raw?.intOrNull
            when {
                raw == null -> missing.add(role)
                value == null -> invalid.add(role)
                else -> colors[role] = value
            }
        }
        if (missing.isNotEmpty()) {
            return ThemePackResult.Failed(
                "missing_colors", "missing=${missing.joinToString(",")}",
            )
        }
        if (invalid.isNotEmpty()) {
            return ThemePackResult.Failed(
                "invalid_color", "invalid=${invalid.joinToString(",")}",
            )
        }
        // 可选角色：有且为整数时保留（色表完整性不依赖它，缺失不报错）。
        (root["waterRippleColor"] as? JsonPrimitive)?.intOrNull?.let {
            colors["waterRippleColor"] = it
        }
        // 选中候选文字色（可选角色）：有且为整数时保留，缺失不报错、
        // 非法值忽略（与 waterRippleColor 同口径）；缺失时投影回落
        // 通用激活背景色（见 toColorScheme），旧包行为不变。
        (root["preferredCandidateTextColor"] as? JsonPrimitive)?.intOrNull?.let {
            colors["preferredCandidateTextColor"] = it
        }
        for (role in OPTIONAL_COLOR_ROLES) {
            (root[role] as? JsonPrimitive)?.intOrNull?.let { colors[role] = it }
        }
        // 回车两档底色：单独解析（不进 OPTIONAL_COLOR_ROLES），
        // 有且为整数时保留，缺失不报错、非法值忽略。
        for (role in ENTER_KEY_BACKGROUND_ROLES) {
            (root[role] as? JsonPrimitive)?.intOrNull?.let { colors[role] = it }
        }
        // 回车两档前景：与底色同口径单独解析。
        for (role in ENTER_KEY_TEXT_ROLES) {
            (root[role] as? JsonPrimitive)?.intOrNull?.let { colors[role] = it }
        }
        // 工具栏／候选细色／键边框：同口径单独解析。
        for (role in EXTRA_COLOR_ROLES) {
            (root[role] as? JsonPrimitive)?.intOrNull?.let { colors[role] = it }
        }
        // 可选绑定：类型错误即整包失败（见 ThemeBindingParser，不静默丢弃）。
        val binding = when (val parsed = ThemeBindingParser.parse(root)) {
            is ThemeBindingResult.Ok -> parsed.binding
            is ThemeBindingResult.Failed -> return ThemePackResult.Failed(
                parsed.reason, parsed.detail,
            )
        }
        // §3.2-12 两个点九开关：可选布尔字段；缺失/非布尔 = 关，
        // 不因开关值畸形让整包解析失败（未知/畸形键忽略口径）。
        val candidateBarUsesNinePatch =
            (root["candidateBarUsesNinePatch"] as? JsonPrimitive)?.booleanOrNull ?: false
        val floatingCandidatesUseNinePatch =
            (root["floatingCandidatesUseNinePatch"] as? JsonPrimitive)?.booleanOrNull ?: false
        // C1+C2 背景模糊半径 + 背景亮度：可选数字字段；缺失/非数字 =
        // 现行值（不模糊、亮度 1.0），不因畸形值让整包解析失败
        // （与点九开关同口径）；越界钳制到 0–25 / 0–2。
        val backgroundBlurRadius =
            (root["backgroundBlurRadius"] as? JsonPrimitive)?.doubleOrNull
                ?.toFloat()?.coerceIn(0f, MAX_BACKGROUND_BLUR_RADIUS_DP) ?: 0f
        val backgroundBrightness =
            (root["backgroundBrightness"] as? JsonPrimitive)?.doubleOrNull
                ?.toFloat()?.coerceIn(MIN_BACKGROUND_BRIGHTNESS, MAX_BACKGROUND_BRIGHTNESS) ?: 1f
        val gradients = LinkedHashMap<String, SkinBackgroundGradient>()
        for (field in listOf("backgroundGradient", "keyBackgroundGradient")) {
            val raw = root[field]
            if (raw == null || raw is JsonNull) continue
            val obj = raw as? JsonObject
                ?: return ThemePackResult.Failed("invalid_gradient", "$field is not an object")
            val stops = obj["colors"] as? JsonArray
                ?: return ThemePackResult.Failed("invalid_gradient", "$field.colors is not an array")
            val colors = stops.mapNotNull { (it as? JsonPrimitive)?.takeIf { it.isString }?.content }
            val direction = (obj["direction"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: if (obj["direction"] == null) "vertical" else ""
            if (colors.size != stops.size || colors.size !in 2..4 ||
                colors.any { parseSkinHexColor(it) == null } ||
                direction !in setOf("horizontal", "vertical", "diagonal")
            ) return ThemePackResult.Failed("invalid_gradient", "$field has invalid colours or direction")
            gradients[field] = SkinBackgroundGradient(colors, direction)
        }
        val keySurfaces = LinkedHashMap<String, ThemePackKeySurface>()
        val keySurfacesNode = root["keySurfaceImages"]
        if (keySurfacesNode != null && keySurfacesNode !is JsonNull) {
            val objectNode = keySurfacesNode as? JsonObject
                ?: return ThemePackResult.Failed("invalid_key_surfaces", "keySurfaceImages is not an object")
            if (objectNode.size > MAX_KEY_SURFACE_SELECTORS) {
                return ThemePackResult.Failed("invalid_key_surfaces", "too many key surface selectors")
            }
            for ((rawSelector, rawSurface) in objectNode) {
                val selector = rawSelector.lowercase(Locale.ROOT)
                if (!isSafeKeySurfaceSelector(selector)) {
                    return ThemePackResult.Failed("invalid_key_surfaces", "invalid selector")
                }
                val surface = rawSurface as? JsonObject
                    ?: return ThemePackResult.Failed("invalid_key_surfaces", "key surface is not an object")
                val normal = surfaceAsset(surface["normal"])
                    ?: if (surface["normal"] == null || surface["normal"] is JsonNull) null
                    else return ThemePackResult.Failed("invalid_key_surfaces", "invalid normal asset")
                val pressed = surfaceAsset(surface["pressed"])
                    ?: if (surface["pressed"] == null || surface["pressed"] is JsonNull) null
                    else return ThemePackResult.Failed("invalid_key_surfaces", "invalid pressed asset")
                if (normal == null && pressed == null) {
                    return ThemePackResult.Failed("invalid_key_surfaces", "empty key surface")
                }
                if ((surface.keys - setOf("normal", "pressed")).isNotEmpty()) {
                    return ThemePackResult.Failed("invalid_key_surfaces", "unknown key surface fields")
                }
                keySurfaces[selector] = ThemePackKeySurface(normal, pressed)
            }
        }
        // C 项每皮按键音：可选对象；类型错误/越界路径即整包失败
        //（见 ThemeKeySoundsParser，不静默丢弃写错的引用）。
        val keySounds = when (val parsed = ThemeKeySoundsParser.parse(root["keySounds"])) {
            is ThemeKeySoundsResult.Ok -> parsed.sounds
            is ThemeKeySoundsResult.Failed -> return ThemePackResult.Failed(
                parsed.reason, parsed.detail,
            )
        }
        // FMT-m4：未知键记一条汇总 issue（不拒收）。拼写错误的角色名
        // 在此被捕获；诊断只记键名（元数据），不记键值。
        val unknownKeys = (root.keys - KNOWN_KEYS).sorted()
        if (unknownKeys.isNotEmpty()) {
            DiagLog.w(
                "theme-pack", "theme_pack_unknown_keys",
                mapOf("skinId" to skinId, "keys" to unknownKeys.joinToString(",")),
            )
        }
        // M-R5/M-Y3 主题级键盘高度：可选对象；缺失／非对象／全档
        // 越界 = 不覆盖（不拒整包，与点九开关同口径）。
        val keyboardHeight = KeyboardHeightTiers.parse(root["keyboardHeight"])
        // 候选字号：可选数字，钳制 8–28（编辑器滑杆同域）；畸形 = 未指定。
        val candidateTextSize = (root["candidateTextSize"] as? JsonPrimitive)?.doubleOrNull
            ?.takeIf { it.isFinite() }?.toFloat()?.coerceIn(8f, 28f)
        // 表面图：可选对象 candidate/floating 两键；路径不安全整包失败
        //（与 backgroundImage 同口径，不静默收下越界引用）。
        val surfaceImages = root["surfaceImages"] as? JsonObject
        fun surfaceImage(key: String): String? =
            (surfaceImages?.get(key) as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        val candidateSurfaceImage = surfaceImage("candidate")
        val floatingSurfaceImage = surfaceImage("floating")
        for (path in listOfNotNull(candidateSurfaceImage, floatingSurfaceImage)) {
            if (!ThemeKeySoundsParser.isSafeRelativeSoundRef(path)) {
                return ThemePackResult.Failed(
                    "invalid_surface_image", "surfaceImages path is not a safe relative path",
                )
            }
        }
        // 皮肤指定几何：可选对象，四项各取可选数字并钳制到渲染
        // 安全域；畸形/越界项忽略（不拒整包，与点九开关同口径）。
        val geometry = root["geometry"] as? JsonObject
        fun geo(key: String, max: Float): Float? =
            (geometry?.get(key) as? JsonPrimitive)
                ?.takeIf { !it.isString }?.doubleOrNull
                ?.takeIf { it.isFinite() }?.toFloat()?.coerceIn(0f, max)
        return ThemePackResult.Ok(
            ThemePack(
                skinId = skinId,
                assetPath = assetPath,
                name = name,
                isDark = isDark,
                version = version,
                colors = colors,
                backgroundImage = backgroundImage,
                binding = binding,
                candidateBarUsesNinePatch = candidateBarUsesNinePatch,
                floatingCandidatesUseNinePatch = floatingCandidatesUseNinePatch,
                backgroundBlurRadius = backgroundBlurRadius,
                backgroundBrightness = backgroundBrightness,
                keySounds = keySounds,
                keyboardHeight = keyboardHeight,
                candidateTextSize = candidateTextSize,
                candidateSurfaceImage = candidateSurfaceImage,
                floatingSurfaceImage = floatingSurfaceImage,
                cornerRadiusDp = geo("cornerRadius", 40f),
                keyBorderWidthDp = geo("borderWidth", 8f),
                keyHMarginDp = geo("keyHMargin", 20f),
                keyVMarginDp = geo("keyVMargin", 20f),
                backgroundGradient = gradients["backgroundGradient"],
                keyBackgroundGradient = gradients["keyBackgroundGradient"],
                keySurfaces = keySurfaces,
            ),
            unknownKeys = unknownKeys,
        )
    }
}

/** ARGB 整数 -> #RRGGBB（快照色表用，alpha 另由合成/字段承载，不进串）。 */
fun Int.toRgbHex(): String = "#%06X".format(this and 0xFFFFFF)

/**
 * src-over 合成（与参考实现的 keyboardColor 叠 backgroundColor 同款整数
 * 数学：前景 alpha 按 0-255 计，分量按前景覆盖背景加权；纯函数，可单测）。
 */
fun compositeColors(foreground: Int, background: Int): Int {
    val fgA = (foreground ushr 24) and 0xFF
    val bgA = (background ushr 24) and 0xFF
    val a = 0xFF - (0xFF - fgA) * (0xFF - bgA) / 0xFF
    if (a == 0) return 0
    fun comp(fgC: Int, bgC: Int): Int =
        (fgC * fgA + bgC * bgA * (0xFF - fgA) / 0xFF) / a
    return (a shl 24) or
        (comp((foreground shr 16) and 0xFF, (background shr 16) and 0xFF) shl 16) or
        (comp((foreground shr 8) and 0xFF, (background shr 8) and 0xFF) shl 8) or
        comp(foreground and 0xFF, background and 0xFF)
}

/**
 * 包色表 -> 键盘配色（投影，纯函数）：
 * - 键盘底 = keyboardColor 叠加 backgroundColor（参考实现同款语义：
 *   键区底为半透明色，须与窗底合成后才是不透明底色）；
 * - 候选栏/工具栏底 = barColor；候选底/字 = popupBackgroundColor/popupTextColor；
 * - 描边三项取透明（Hime 内置口径：2026-11-05 起内置描边全部去掉）；
 * - 独立配色 8 项（§3.2-7）原样进方案可空字段（未指定为 null，
 *   渲染读 `resolved*` 回落值）；
 * - 回车两档底色：普通档原样进方案可空字段（未指定为 null，渲染
 *   回落重音键底色）；蓝档未指定时取缺省蓝（浅 #007AFF /
 *   深 #0A84FF），两档互补、漏档永不透明。
 * - 背景图效果两项（C1+C2）原样进方案（缺失 = 不模糊、亮度 1.0，
 *   旧包外观不变）；
 * - 无对应槽位的角色（keyShadowColor / spaceBarColor / clipboardEntryColor /
 *   waterRippleColor）不在此投影内，它们完整保留在 [toSkinStyle] 的色表里。
 */
fun ThemePack.toColorScheme(): KeyboardColors.ColorScheme {
    val c = colors
    fun role(name: String): Int = c[name] ?: 0
    val scheme = KeyboardColors.ColorScheme(
        keyBackground = role("keyBackgroundColor"),
        keyPressed = role("keyPressHighlightColor"),
        // 边框色：包指定才画（外部皮肤金边等），未指定保持透明
        // （内置口径不变）；描边开关仍在渲染侧门控。
        keyBorderStroke = c["keyBorderColor"] ?: Color.TRANSPARENT,
        specialKeyBackground = role("altKeyBackgroundColor"),
        specialKeyPressed = role("keyPressHighlightColor"),
        specialKeyBorderStroke = c["altKeyBorderColor"]
            ?: c["keyBorderColor"] ?: Color.TRANSPARENT,
        accentKeyBackground = role("accentKeyBackgroundColor"),
        accentKeyPressed = role("keyPressHighlightColor"),
        accentKeyBorderStroke = c["accentKeyBorderColor"]
            ?: c["keyBorderColor"] ?: Color.TRANSPARENT,
        enterKeyNeutralBackground = c["enterKeyNeutralBackgroundColor"],
        enterKeyAccentBackground = c["enterKeyAccentBackgroundColor"]
            ?: if (isDark) 0xFF0A84FF.toInt() else 0xFF007AFF.toInt(),
        enterKeyNeutralText = c["enterKeyNeutralTextColor"],
        enterKeyAccentText = c["enterKeyAccentTextColor"],
        keyText = role("keyTextColor"),
        specialKeyText = role("altKeyTextColor"),
        accentKeyText = role("accentKeyTextColor"),
        altText = role("candidateLabelColor"),
        keyAltText = c["keyAltTextColor"],
        keyIcon = c["keyIconColor"],
        altKeyIcon = c["altKeyIconColor"],
        accentKeyIcon = c["accentKeyIconColor"],
        spaceKeyText = c["spaceKeyTextColor"],
        spaceKeyIcon = c["spaceKeyIconColor"],
        backspaceKeyText = c["backspaceKeyTextColor"],
        backspaceKeyIcon = c["backspaceKeyIconColor"],
        background = compositeColors(role("keyboardColor"), role("backgroundColor")),
        backgroundImageAsset = backgroundImage,
        backgroundBlurRadiusDp = backgroundBlurRadius,
        backgroundBrightness = backgroundBrightness,
        backgroundGradient = backgroundGradient,
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = role("barColor"),
            toolbarText = c["toolbarTextColor"] ?: role("keyTextColor"),
            toolbarActived = role("genericActiveBackgroundColor"),
            toolbarIcon = c["toolbarIconColor"] ?: role("altKeyTextColor"),
            candidateBackground = c["candidateBackgroundColor"]
                ?: role("popupBackgroundColor"),
            candidateText = role("candidateTextColor"),
            candidateIndex = role("candidateLabelColor"),
            candidateDivider = c["candidateSeparatorColor"]
                ?: role("dividerColor"),
            toolbarPressed = role("keyPressHighlightColor"),
            selectedCandidateText = c["preferredCandidateTextColor"]
                ?: role("genericActiveBackgroundColor"),
            candidateComment = role("candidateCommentColor"),
            candidatePressed = c["candidatePressedColor"],
            preferredBackground = c["preferredCandidateBackgroundColor"],
            preferredText = c["preferredCandidateTextColor"],
            preferredComment = c["preferredCandidateCommentColor"],
            preferredIndex = c["preferredCandidateIndexColor"],
            verticalSeparator = c["candidateSeparatorColor"],
            candidateBarUsesNinePatch = candidateBarUsesNinePatch,
            floatingCandidatesUseNinePatch = floatingCandidatesUseNinePatch,
            candidateSurfaceImageAsset = candidateSurfaceImage,
            floatingSurfaceImageAsset = floatingSurfaceImage,
        ),
        candidateTextSizeSp = candidateTextSize,
        keyboardHeight = keyboardHeight,
        cornerRadius = cornerRadiusDp ?: 5f,
        keyBorderWidthDp = keyBorderWidthDp ?: 1f,
        keyHMargin = keyHMarginDp ?: 3f,
        keyVMargin = keyVMarginDp ?: 4f,
        cornerRadiusOverride = cornerRadiusDp,
        keyHMarginOverride = keyHMarginDp,
        keyVMarginOverride = keyVMarginDp,
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = role("keyBackgroundColor"),
            textColor = role("accentKeyTextColor"),
            secondaryTextColor = role("candidateLabelColor"),
        ),
        toastBackground = role("popupBackgroundColor"),
        toastText = role("popupTextColor"),
    )
    return scheme
}

/** 包 -> KeyboardTheme（主题页卡片与键盘解析共用同一投影，不另算一套）。 */
fun ThemePack.toKeyboardTheme(): KeyboardTheme =
    KeyboardTheme(id = skinId, name = name, colors = toColorScheme())

/** 包 -> 快照外观半边（全部角色原样保留为 #RRGGBB；深色槽由家族补）。 */
fun ThemePack.toSkinStyle(): SkinStyle = SkinStyle(
    colors = colors.mapValues { (_, v) -> v.toRgbHex() },
    darkColors = emptyMap(),
    backgroundImage = backgroundImage,
    backgroundColor = colors["backgroundColor"]?.toRgbHex(),
    backgroundGradient = backgroundGradient,
    candidateBarUsesNinePatch = candidateBarUsesNinePatch,
    floatingCandidatesUseNinePatch = floatingCandidatesUseNinePatch,
    candidateSurfaceImage = candidateSurfaceImage,
    floatingSurfaceImage = floatingSurfaceImage,
    typography = SkinStyle.Typography(candidateSize = candidateTextSize?.toDouble()),
    keycap = SkinStyle.Keycap(
        cornerRadius = cornerRadiusDp?.toDouble(),
        borderWidth = keyBorderWidthDp?.toDouble(),
    ),
    spacing = SkinStyle.Spacing(
        visualInsetX = keyHMarginDp?.toDouble(),
        visualInsetY = keyVMarginDp?.toDouble(),
    ),
    keyStyles = emptyMap(),
)

/** 主题包家族：同名浅/深两变体归一组（深浅切换的单位；单变体包只有一侧）。 */
data class ThemePackFamily(
    /** 家族 id：归一化基名（见 [familyIdFor]）。 */
    val familyId: String,
    val displayName: String,
    val light: ThemePack?,
    val dark: ThemePack?,
) {
    /** 家族有深浅两变体（逐套可切深浅的判定口径）。 */
    val hasBothVariants: Boolean get() = light != null && dark != null

    /** 按深浅取变体：无对应变体时诚实取另一侧（单变体包不伪造变体）。 */
    fun packFor(isDark: Boolean): ThemePack =
        if (isDark) dark ?: light!! else light ?: dark!!
}

/** 变体标记词：深浅标记（[familyIdFor] 与 [familyBaseDisplayName] 共用）。 */
private val VARIANT_MARKER_WORDS = setOf("light", "dark", "dawn", "ember", "dim")

/**
 * 去掉末尾连续的变体标记词；词首/词中的同形词是基名的一部分，不动
 *（如 `Light Gray` 的 `Light`、 `Dark Chocolate` 的 `Dark`）。
 * 末尾全是标记词时原样返回，不产空基名。
 */
private fun stripTrailingVariantMarkers(words: List<String>): List<String> {
    var end = words.size
    while (end > 0 && words[end - 1].lowercase() in VARIANT_MARKER_WORDS) end--
    val stripped = words.subList(0, end)
    return if (stripped.isEmpty()) words else stripped
}

/**
 * 家族基名归一化（纯函数）：小写 → 按非字母数字切词 → 只去掉末尾
 * 的深浅标记词（light / dark / dawn / ember / dim）→ 其余词以 `-` 连接。
 * 例：`Caramel Dawn`/`Caramel Ember` -> `caramel`；
 * `slate-dark-dim` -> `slate`；`Light Gray` -> `light-gray`；
 * `森林集·write` -> `森林集-write`。
 */
fun familyIdFor(name: String): String {
    val words = name.lowercase()
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() }
    return stripTrailingVariantMarkers(words).joinToString("-")
}

/**
 * 双变体家族的卡片名：去末尾变体标记词后的基名。旧口径直接取浅色变体
 * 全名（如 "Chat Green Light"），深色模式下卡片明明激活深色变体却
 * 标着浅色变体名；单变体家族不走这里，仍用唯一那套的原名。
 */
fun familyBaseDisplayName(name: String): String {
    val words = name.split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() }
    return stripTrailingVariantMarkers(words).joinToString(" ").ifEmpty { name }
}

/** 包按家族分组（纯函数；同家族内浅/深各至多一套，多余者取首个并记日志由调用方处理）。 */
fun groupFamilies(packs: List<ThemePack>): List<ThemePackFamily> {
    val byFamily = LinkedHashMap<String, MutableList<ThemePack>>()
    for (pack in packs) {
        byFamily.getOrPut(familyIdFor(pack.name)) { ArrayList() }.add(pack)
    }
    return byFamily.entries.map { (familyId, members) ->
        // m8：同家族浅/深各取首个，多余变体不再静默丢弃——记诊断日志
        //（今天 C5 自动命名无重名；将来开放改名后同名不同包会并组，
        // 家族 id 由名归一化，见 familyIdFor——该碰撞风险另记于此，
        // 不在本批改归一化口径）。
        val lights = members.filter { !it.isDark }
        val darks = members.filter { it.isDark }
        if (lights.size > 1 || darks.size > 1) {
            DiagLog.w(
                "theme-pack", "family_extra_variants_dropped",
                mapOf(
                    "familyId" to familyId,
                    "light" to lights.size.toString(),
                    "dark" to darks.size.toString(),
                    "dropped" to (lights.drop(1) + darks.drop(1)).joinToString(",") { it.skinId },
                ),
            )
        }
        val light = lights.firstOrNull()
        val dark = darks.firstOrNull()
        ThemePackFamily(
            familyId = familyId,
            // 双变体家族用基名作卡片名（见 familyBaseDisplayName），
            // 单变体家族用唯一那套的原名。
            displayName = if (light != null && dark != null) familyBaseDisplayName(light.name)
            else light?.name ?: dark?.name ?: familyId,
            light = light,
            dark = dark,
        )
    }
}
