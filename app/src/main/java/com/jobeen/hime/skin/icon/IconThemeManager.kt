// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.Context
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.ui.theme.LauncherIcon

/**
 * 图标主题应用层（C25，B1.6）：内存缓存 + 应用入口。
 *
 * - 活动主题只在应用／加载时读一次盘，之后缓存在内存；
 *   工具栏渲染每次新建渲染器时只读这份内存映射，不做文件 IO，
 *   不碰热路径。
 * - 应用 = 保存 + 记活动名 + 刷新缓存 +（主题带桌面 slug 时）
 *   LauncherIcon.setSelected：只改 42 项 Alias 登记中的启用位，
 *   不动 manifest 结构；桌面图标随之变化。
 * - 桌面 slug 为空 = 不改当前桌面图标（主题只换工具栏图标时
 *   不应把桌面图标打回默认）。
 * - M-U6：用户在外观页显式选过桌面图标时，主题应用不覆写
 *   （显式选择获胜）；清除时只在当前图标确由本主题所设时才重置。
 */
object IconThemeManager {
    @Volatile
    private var cachedTheme: HimeIconTheme? = null

    @Volatile
    private var cachedName: String? = null

    /**
     * 存量手动图标残留一次性自愈（v0.0.1.32 真机：风景主题 +
     * 手动普蓝，底行白键/工具栏蓝图标）：旧版切预设主题不清
     * 手动标志，升级后不重选主题也须清掉。只跑一次（标记
     * 落盘），之后用户当场自选图标不再被清。
     */
    private fun healManualResidualOnce(context: Context) {
        val prefs = context.getSharedPreferences(
            IconThemeStore.PREFS_NAME, Context.MODE_PRIVATE,
        )
        if (prefs.getBoolean(KEY_MANUAL_RESIDUAL_HEALED, false)) return
        if (!IconThemeStore.hasManualSelection(context)) {
            prefs.edit().putBoolean(KEY_MANUAL_RESIDUAL_HEALED, true).apply()
            return
        }
        val asset = runCatching {
            com.jobeen.hime.data.keyboard.theme.KeyboardColors
                .resolve(context).backgroundImageAsset
        }.getOrNull() ?: return
        if (com.jobeen.hime.skin.image.SceneryKeycaps
                .familyForBackground(asset) == null
        ) {
            // 不置已愈标记：当前非风景主题时残留仍在，之后切到
            // 风景主题须再自愈（旧写法先置标记、一次错过永不清）。
            return
        }
        prefs.edit().putBoolean(KEY_MANUAL_RESIDUAL_HEALED, true).apply()
        IconThemeStore.setManualSelection(context, false)
        IconThemeStore.setActiveName(context, null)
        // 同清包 id：只清活动名会留下活动名=无/包 id 残留的不一致。
        SkinLibraryPrefs.setActiveIconTheme(context, null)
        cachedTheme = null
        cachedName = null
        SkinLibraryPrefs.bumpIconThemeRevision(context)
    }

    private const val KEY_MANUAL_RESIDUAL_HEALED = "manual_residual_healed_v33"

    /**
     * 包 id 残留判定（纯函数，可单测）：活动名与绑定名皆空而包 id
     * 还在 = 选择已失效（自愈清活动名时漏清包 id、或旧版残留），
     * 须清包 id 使三处状态一致；任一名字在位时包 id 是用户/绑定
     * 选择记录，不动。
     */
    internal fun shouldClearStalePackId(
        activeName: String?,
        boundName: String?,
        packId: String?,
    ): Boolean = activeName.isNullOrBlank() && boundName.isNullOrBlank() &&
        !packId.isNullOrBlank()

    /** 包 id 残留自愈：每次读生效主题时核对，失效即清（幂等）。 */
    private fun healStalePackId(context: Context) {
        val packId = SkinLibraryPrefs.getActiveIconTheme(context) ?: return
        val boundName = com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
            .iconThemeName(context)
        if (shouldClearStalePackId(
                IconThemeStore.getActiveName(context), boundName, packId,
            )
        ) {
            SkinLibraryPrefs.setActiveIconTheme(context, null)
            SkinLibraryPrefs.bumpIconThemeRevision(context)
        }
    }

    @Synchronized
    fun activeTheme(context: Context): HimeIconTheme {
        healManualResidualOnce(context)
        healStalePackId(context)
        // 默认跟随皮肤绑定；用户显式选择图标后立即采用自选。
        // 绑定信息原样保留，可通过“跟随皮肤”恢复；不再把刚应用的
        // 主题在下次读取时悄悄替换成绑定主题。
        // 空串覆盖自愈（三修 H1）：空串＝无绑定并清除，
        // 不再整套压住用户选择回默认。
        com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
            .healBlankIconOverride(context)
        val overrideName = if (IconThemeStore.hasManualSelection(context)) null else
            com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides.iconThemeName(context)
                ?.takeIf { it.isNotBlank() }
        val name = overrideName?.takeIf { it.isNotBlank() }
            ?: IconThemeStore.getActiveName(context)
        val cacheKey = if (overrideName != null) "bound:$name" else name
        if (cachedTheme != null && cachedName == cacheKey) return cachedTheme!!
        if (name == null) {
            val theme = HimeIconTheme.default()
            cachedTheme = theme
            cachedName = cacheKey
            return theme
        }
        // 加载失败不按名缓存默认（三修）：文件后补好/校验修复后
        // 同名下次判定重试，不整进程粘性全默认；失败留诊断日志
        // （只记主题名与原因元数据，不记输入内容）。
        val loaded = runCatching { IconThemeStore.load(context, name) }
        val theme = loaded.getOrNull()
        if (theme == null) {
            DiagLog.w(
                "icon-theme", "active_theme_load_failed",
                mapOf(
                    "name" to name,
                    "error" to (loaded.exceptionOrNull()
                        ?.javaClass?.simpleName ?: "missing"),
                ),
            )
            return HimeIconTheme.default()
        }
        cachedTheme = theme
        cachedName = cacheKey
        return theme
    }


    /**
     * 应用主题：保存 → 记活动 → 刷新缓存 → 切桌面图标。
     * [bundled]＝主题来自随包 asset：记录随包哈希，升级后启动
     * 对齐只刷新未编辑过的副本；编辑器自建主题不记。
     */
    @Synchronized
    fun applyTheme(context: Context, theme: HimeIconTheme, bundled: Boolean = false) {
        IconThemeStore.save(context, theme)
        if (bundled) IconThemeStore.recordBundledHash(context, theme)
        IconThemeStore.setActiveName(context, theme.name)
        IconThemeStore.setManualSelection(context, true)
        cachedTheme = theme.normalized()
        cachedName = theme.name
        // 通知已建键盘重读工具栏覆盖：不写包 id 的路径（编辑器
        // 自建主题）此前无任何刷新触发，换了工具栏图标不生效。
        SkinLibraryPrefs.bumpIconThemeRevision(context)
        val slug = theme.launcherIcon
        // M-U6：用户在外观页显式选过桌面图标时，主题应用不覆写——
        // 显式选择获胜（主题的工具栏映射照常应用，只桌面图标不动）。
        if (slug.isNotEmpty() && !LauncherIcon.isExplicit(context)) {
            LauncherIcon.setSelected(context, slug)
        }
    }

    /**
     * 恢复出厂：清活动名 + 缓存；桌面图标只在确由本主题所设时
     * 才回到默认（风青）——用户在外观页显式选的图标获胜，
     * 不随主题清除而回默认。
     */
    @Synchronized
    fun clearActive(context: Context) {
        // 先取当前活动主题（清活动名后再取即默认主题，launcherIcon 为空）。
        val active = activeTheme(context)
        val currentSlug = LauncherIcon.getSelected(context)
        IconThemeStore.setActiveName(context, null)
        // 同清包 id，避免活动名=无/包 id 残留（v0.0.1.34）。
        SkinLibraryPrefs.setActiveIconTheme(context, null)
        IconThemeStore.setManualSelection(context, true)
        cachedTheme = HimeIconTheme.default()
        cachedName = null
        SkinLibraryPrefs.bumpIconThemeRevision(context)
        if (!LauncherIcon.isExplicit(context) &&
            active.launcherIcon.isNotEmpty() &&
            currentSlug == active.launcherIcon
        ) {
            LauncherIcon.setSelected(context, LauncherIcon.DEFAULT_SLUG)
        }
    }

    /** 恢复跟随皮肤；保留自选主题，当前皮肤无绑定时仍可使用它。 */
    @Synchronized
    fun followSkinBinding(context: Context) {
        IconThemeStore.setManualSelection(context, false)
        invalidate()
        SkinLibraryPrefs.bumpIconThemeRevision(context)
    }

    /**
     * 工具栏覆盖映射（渲染器构造期调用）：只读内存缓存，
     * 无 IO；键为池钮 id，值为替换图标名／资产 id。
     */
    fun toolbarOverrides(context: Context): Map<String, String> =
        toolbarOverridesOf(
            activeTheme(context),
            com.jobeen.hime.data.manager.CandidateManager
                .isTraditionalChineseEnabled(context),
        )

    /**
     * 工具栏固定槽覆盖映射（渲染器构造期调用）：左菜单／返回／
     * 右收起／常用语新增，与中央池钮同走活动主题。
     */
    fun fixedOverrides(context: Context): Map<String, String> =
        fixedOverridesOf(activeTheme(context))

    /**
     * 展开菜单网格覆盖映射（菜单打开时调用）：只读内存缓存，
     * 无 IO；键为菜单入口 id，与工具栏条同口径。内联图标值
     * 解析复用 [toolbarIconValueProvider]（同缩放口径）。
     */
    fun menuOverrides(context: Context): Map<String, String> =
        menuOverridesOf(
            activeTheme(context),
            com.jobeen.hime.data.manager.CandidateManager
                .isTraditionalChineseEnabled(context),
        )

    /**
     * 工具栏内联图标值解析器（渲染器构造期注入）：与键面同一
     * [KeyIconLoader] 解码 SVG／PNG，基准边长与默认工具栏图标
     * 同为 24dp，缩放按槽位分流（text_editor. 归 key scale、
     * toolbar./system. 归 toolbar scale，来源仓口径）。
     * 返回 [IconDrawableInfo]：tint 判定随图，消费侧落 tint；
     * [inkColor] 只做多色图近黑换墨。短文本值渲染为文本位图、
     * file: 值读 button_icons 目录（四修放行）。
     * 加载器随解析器持有缓存，主题切换后渲染器重建即换新缓存。
     */
    fun toolbarIconValueProvider(
        context: Context,
    ): (String, Int?, String) -> IconDrawableInfo? {
        val loader = KeyIconLoader(
            context.resources,
            fileIconLoader = { value, ink -> loadFileIcon(context, value, ink) },
        )
        val density = context.resources.displayMetrics.density
        val basePx = (24f * density).toInt().coerceAtLeast(1)
        return { value, inkColor, slot ->
            // 缩放每次取活动主题（内存缓存无 IO）：渲染器长驻、
            // 主题切换不重建 provider，构造期捕获会用旧主题缩放。
            val theme = activeTheme(context)
            val info = loader.loadInfo(
                value,
                slot,
                KeyIconLoadOptions(
                    tintColor = inkColor,
                    scales = IconScales(
                        keyIconScale = theme.keyIconScale,
                        spaceIconScale = theme.spaceIconScale ?: theme.keyIconScale,
                        toolbarIconScale = theme.toolbarIconScale,
                        userIconScalePercent =
                            SkinLibraryPrefs.getIconScalePercent(context),
                    ),
                    baseWidthPx = basePx,
                    baseHeightPx = basePx,
                ),
            )
            info ?: KeyIconValueParser.textIconValue(value)?.let { text ->
                textIconInfo(context, text, inkColor, basePx)
            }
        }
    }

    /** 短文本/表情图标渲染为位图（与图图标同尺寸同消费路）。 */
    private fun textIconInfo(
        context: Context,
        text: String,
        inkColor: Int?,
        basePx: Int,
    ): IconDrawableInfo? = runCatching {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor ?: android.graphics.Color.BLACK
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = basePx * 0.92f
        }
        val width = maxOf(basePx, paint.measureText(text).toInt() + 2)
        val bitmap = android.graphics.Bitmap.createBitmap(
            width, basePx, android.graphics.Bitmap.Config.ARGB_8888,
        )
        val canvas = android.graphics.Canvas(bitmap)
        val y = basePx / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(text, width / 2f, y, paint)
        IconDrawableInfo(
            android.graphics.drawable.BitmapDrawable(context.resources, bitmap),
            tintWithTheme = false,
        )
    }.getOrNull()

    /**
     * file: 图标加载（四修）：只认规范相对形
     * `file:button_icons/<name>`，在外部文件目录 button_icons
     * 下取文件（无路径穿越）；位图直解、SVG/Vector 文本经同一
     * 加载器，tint 口径照来源仓（xml 染、svg 单色染、位图不染）。
     */
    internal fun loadFileIcon(
        context: Context,
        value: String,
        inkColor: Int?,
    ): IconDrawableInfo? {
        if (!KeyIconValueParser.isFileIconValue(value)) return null
        val name = value.trim().removePrefix("file:button_icons/")
        val dir = java.io.File(
            context.getExternalFilesDir(null) ?: return null, "button_icons",
        )
        val file = java.io.File(dir, name)
        if (!file.isFile || file.length() > IconThemeStore.MAX_FILE_BYTES) return null
        val lower = name.lowercase()
        return runCatching {
            when {
                lower.endsWith(".svg") || lower.endsWith(".xml") -> {
                    val text = file.readText(Charsets.UTF_8)
                    val loader = KeyIconLoader(context.resources)
                    val basePx = (24f * context.resources.displayMetrics.density)
                        .toInt().coerceAtLeast(1)
                    loader.loadInfo(
                        text, "toolbar",
                        KeyIconLoadOptions(
                            tintColor = inkColor,
                            baseWidthPx = basePx, baseHeightPx = basePx,
                        ),
                    )
                }
                else -> {
                    // File icons can be referenced while the keyboard is being
                    // built. Decode them through the same dimension budget and
                    // downsampling path as embedded icons so a tiny compressed
                    // image cannot allocate an unbounded bitmap or stall input.
                    val bytes = readIconFile(file) ?: return@runCatching null
                    val bitmap = AndroidIconBitmapDecoder.decode(bytes)
                        ?: return@runCatching null
                    IconDrawableInfo(
                        android.graphics.drawable.BitmapDrawable(
                            context.resources, bitmap,
                        ),
                        tintWithTheme = false,
                    )
                }
            }
        }.getOrNull()
    }

    /** Read at most the configured asset budget, including if the file grows mid-read. */
    private fun readIconFile(file: java.io.File): ByteArray? {
        val limit = IconThemeStore.MAX_FILE_BYTES
        if (file.length() > limit) return null
        return file.inputStream().use { input ->
            val capacity = file.length().toInt().coerceIn(0, limit)
            val output = java.io.ByteArrayOutputStream(capacity)
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > limit - total) return@use null
                output.write(buffer, 0, count)
                total += count
            }
            output.toByteArray()
        }
    }

    /**
     * 落盘主题被改写后（编辑器保存/分类开关）：改的正是用户
     * 活动主题或绑定覆盖主题时丢缓存并 bump 代次，已建键盘
     * 重读覆盖；改的不是生效主题则不动（不误刷、不改活动名，
     * 绑定覆盖不被编辑器保存偷换）。
     */
    @Synchronized
    fun onStoredThemeChanged(context: Context, name: String) {
        val boundName =
            com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
                .iconThemeName(context)
        if (name != IconThemeStore.getActiveName(context) && name != boundName) {
            return
        }
        cachedTheme = null
        cachedName = null
        SkinLibraryPrefs.bumpIconThemeRevision(context)
    }

    /** 测试／进程重建后用：丢弃缓存，下次读盘。 */
    @Synchronized
    fun invalidate() {
        cachedTheme = null
        cachedName = null
    }
}
