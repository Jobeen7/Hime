// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.content.Context
import com.jobeen.hime.base.feedback.KeySoundKind
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.data.App
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.store.SkinCatalog
import java.io.File
import java.io.IOException

/**
 * 内置主题包加载器（F09b）。
 *
 * 清单制，不扫 assets 目录：主题包与图标主题的资产文件名
 * 与稳定 id 在 [BUNDLED_THEMES] / [BUNDLED_ICON_THEMES] 里显式列出
 * （启动期与热路径一律不做 assets 全量扫描）。
 *
 * 加载时机：
 * - 主题包（每套 < 1 KB）：App 启动步 `loadThemePacks`
 *   解析一次并登记进 `skins.json`；之后常驻内存，热路径只读缓存。
 * - 图标主题（最大约 490 KB）：只在主题页首次打开时解析元数据
 *   并登记进 `icon_themes.json`（[loadIconThemes]，IO 线程调）；
 *   SVG 全文永不随加载进内存，取图时才按需解析（见 IconThemeRegistry）。
 * 损坏的内置包：跳过该套并记错 + 进 [LoadReport.failures]（主题页
 * 如实展示），绝不静默回落到默认主题冒充该包可用。
 */
object ThemePackStore {

    /** 资产文件 -> 稳定 id（文件名与 id 的映射是清单的一部分，不现算）。 */
    val BUNDLED_THEMES: List<Pair<String, String>> = listOf(
        "Caramel Dawn.json" to "pack:caramel-dawn",
        "Caramel Ember.json" to "pack:caramel-ember",
        "Rose Dawn.json" to "pack:rose-dawn",
        "Rose Ember.json" to "pack:rose-ember",
        "Chat Green Dark.json" to "pack:chat-green-dark",
        "minimal-dark.json" to "pack:minimal-dark",
        "minimal-light.json" to "pack:minimal-light",
        "slate-dark-dim.json" to "pack:slate-dark-dim",
        "industrial-orange-light.json" to "pack:industrial-orange-light",
        "light-gray.json" to "pack:light-gray",
        "sage-journey.json" to "pack:sage-journey",
        "chat-green-light.json" to "pack:chat-green-light",
        "senlinji-write.json" to "pack:senlinji-write",
        "changri-jiangjin.json" to "pack:changri-jiangjin",
        "pulan.json" to "pack:pulan",
        "shuicai.json" to "pack:shuicai",
        "baihu.json" to "pack:baihu",
        "ios.json" to "pack:ios",
        "ios-dark.json" to "pack:ios-dark",
        "isGboard.json" to "pack:isgboard",
    )

    /** 资产文件 -> 稳定 id（图标主题）。 */
    val BUNDLED_ICON_THEMES: List<Pair<String, String>> = listOf(
        "wuti.json" to "icon:wuti",
        "sise.json" to "icon:sise",
        "changri-jiangjin.json" to "icon:changri-jiangjin",
        "pulan.json" to "icon:pulan",
        "shuicai.json" to "icon:shuicai",
        "fengchuihe.json" to "icon:fengchuihe",
        "lingshipu.json" to "icon:lingshipu",
        "mitangcaihui.json" to "icon:mitangcaihui",
        "songniyiduoxiaohonghua.json" to "icon:songniyiduoxiaohonghua",
        "tangguomengwu.json" to "icon:tangguomengwu",
        "xiangsumengchong.json" to "icon:xiangsumengchong",
        "xiaobaihu.json" to "icon:xiaobaihu",
        "zhijianshenghua.json" to "icon:zhijianshenghua",
        "zuimoren.json" to "icon:zuimoren",
    )

    const val THEME_ASSET_DIR = "skin/bundled/themes"
    const val ICON_THEME_ASSET_DIR = "skin/bundled/icon_themes"

    data class PackFailure(
        val skinId: String,
        val assetPath: String,
        val reason: String,
        /** 展示名（用户包取登记名；内置包为空，展示时回落资产文件名）。 */
        val displayName: String? = null,
    )

    data class LoadReport(
        val packs: List<ThemePack>,
        val families: List<ThemePackFamily>,
        val failures: List<PackFailure>,
        val catalogUpserted: Int,
    )

    data class IconLoadReport(
        val iconThemes: List<IconThemePack>,
        val failures: List<PackFailure>,
        val catalogUpserted: Int,
    )

    @Volatile
    private var loadedReport: LoadReport? = null

    @Volatile
    private var loadedIcons: IconLoadReport? = null

    /** 已加载的主题包（未加载时为空；调用方用 [load] 或 [ensureLoaded] 取报告）。 */
    fun packs(): List<ThemePack> = loadedReport?.packs.orEmpty()

    fun families(): List<ThemePackFamily> = loadedReport?.families.orEmpty()

    fun failures(): List<PackFailure> = loadedReport?.failures.orEmpty()

    fun iconThemes(): List<IconThemePack> = loadedIcons?.iconThemes.orEmpty()

    fun iconFailures(): List<PackFailure> = loadedIcons?.failures.orEmpty()

    fun isLoaded(): Boolean = loadedReport != null

    /** 图标主题是否已加载（m-02 加载态判据；SK-D12 曾以零调用删除，m-02 给它调用方后复活）。 */
    fun isIconLoaded(): Boolean = loadedIcons != null

    /**
     * M-I13：清包清单缓存（主题包＋图标主题）。磁盘文件被外部改写后
     * （如备份还原写盘）须调本函数，下次 `load`／`loadIconThemes`
     * 重新从磁盘读；不调时 `packs()`／`iconThemes()` 继续返回旧报告。
     */
    @Synchronized
    fun invalidate() {
        loadedReport = null
        loadedIcons = null
    }

    /**
     * 加载主题包（进程内一次；重复调用返回缓存报告）。
     * 读 assets -> 解析 -> 登记 skins.json；任一环节对单套失败只影响该套。
     */
    @Synchronized
    fun load(context: Context): LoadReport {
        loadedReport?.let { return it }
        val packs = ArrayList<ThemePack>()
        val seeds = ArrayList<SkinCatalog.ThemePackSeed>()
        val failures = ArrayList<PackFailure>()
        for ((fileName, skinId) in BUNDLED_THEMES) {
            val assetPath = "$THEME_ASSET_DIR/$fileName"
            val bytes = readAssetBytes(context, assetPath)
            if (bytes == null) {
                failures.add(PackFailure(skinId, assetPath, "asset_missing"))
                DiagLog.e("theme-pack", "pack_asset_missing", mapOf("skinId" to skinId))
                continue
            }
            when (val parsed = ThemePackParser.parse(bytes, skinId, assetPath)) {
                is ThemePackResult.Ok -> {
                    packs.add(parsed.pack)
                    seeds.add(
                        SkinCatalog.ThemePackSeed(parsed.pack, DigestUtil.sha256Hex(bytes)),
                    )
                }
                is ThemePackResult.Failed -> {
                    failures.add(PackFailure(skinId, assetPath, parsed.reason))
                    DiagLog.e(
                        "theme-pack", "pack_parse_failed",
                        mapOf("skinId" to skinId, "reason" to parsed.reason),
                    )
                }
            }
        }
        // C5：用户新建主题包（登记表来源 `user-theme-pack` 的 ThemePack
        // JSON）与内置包进同一 families() 列表：主题页清单的唯一数据源
        // 是 families()，用户包不走这里就永远进不了清单；损坏的用户包
        // 由 UserThemePack.loadAll 跳过，不影响内置包加载与登记。
        // M-I3：损坏的用户包不静默消失——失败并进 LoadReport.failures
        //（与内置包同一展示行：计数 + 名称）并记 DiagLog。
        val (userPacks, userFailures) = UserThemePack.loadAllWithFailures(App.skinLibraryDir)
        packs.addAll(userPacks)
        for (failure in userFailures) {
            failures.add(failure)
            DiagLog.e(
                "theme-pack",
                if (failure.reason == "file_missing") "pack_asset_missing" else "pack_parse_failed",
                mapOf("skinId" to failure.skinId, "reason" to failure.reason),
            )
        }
        // m-17：加载前已暂存的新包（见 addUserPack）并进来——加载
        // 在途时创建的新包，磁盘回读可能已错过它（创建晚于读盘），
        // 只靠“下次 load()”要等到下次进程启动才可见。
        packs.addAll(mergePendingUserPacks(packs, pendingUserPacks))
        pendingUserPacks.clear()
        val catalog = runCatching {
            SkinCatalog.seedBundled(App.skinLibraryDir, seeds)
        }.getOrElse {
            DiagLog.w(
                "theme-pack", "catalog_seed_failed",
                mapOf("error" to it.javaClass.simpleName),
            )
            SkinCatalog.SeedResult(emptyList(), 0, 0, false)
        }
        val report = LoadReport(
            packs = packs,
            families = groupFamilies(packs),
            failures = failures,
            catalogUpserted = catalog.upserted,
        )
        loadedReport = report
        return report
    }

    /**
     * C5：新建主题落盘后把新包并进已缓存的报告（只改缓存，不写盘、
     * 不动内置包；重复调用方在创建成功后调一次）。
     * m-17：旧口径 loadedReport == null 时静默 return——新建主题
     * 发生在加载完成前（应用启动后立刻打开主题页点新增）时，新包
     * 暂不进列表，只能等下次 load() 从盘回读；现暂存进
     * pendingUserPacks，load() 收尾时并入（已在盘里的去重，不重复）。
     */
    @Synchronized
    fun addUserPack(pack: ThemePack) {
        val report = loadedReport
        if (report == null) {
            val merged = mergeUserPack(pendingUserPacks, pack)
            pendingUserPacks.clear()
            pendingUserPacks += merged
            return
        }
        val packs = mergeUserPack(report.packs, pack)
        loadedReport = report.copy(packs = packs, families = groupFamilies(packs))
    }

    /**
     * M-A7/M-I14：内存里去掉一用户包（磁盘侧由
     * [UserThemePack.delete] 负责；未加载或无此包时空操作）。
     */
    fun removeUserPack(skinId: String) {
        val report = loadedReport ?: return
        val packs = report.packs.filter { it.skinId != skinId }
        if (packs.size == report.packs.size) return
        loadedReport = report.copy(packs = packs, families = groupFamilies(packs))
    }

    /**
     * M-I3：从缓存报告里去掉一条包失败（损坏用户包被删后调用；
     * 未加载或无此失败时空操作）。
     */
    @Synchronized
    fun removePackFailure(skinId: String) {
        val report = loadedReport ?: return
        val failures = report.failures.filter { it.skinId != skinId }
        if (failures.size == report.failures.size) return
        loadedReport = report.copy(failures = failures)
    }

    /**
     * m-17：待并入新包合并（纯函数，JVM 可单测）——已在列表里的
     * id（加载时已从盘读到）不重复加，只补盘里没有的新包。
     */
    /** 同 id 用户包替换而非追加（同内容重复激活不累积重复项）。 */
    internal fun mergeUserPack(packs: List<ThemePack>, pack: ThemePack): List<ThemePack> =
        packs.filter { it.skinId != pack.skinId } + pack

    internal fun mergePendingUserPacks(
        packs: List<ThemePack>,
        pending: List<ThemePack>,
    ): List<ThemePack> {
        val ids = packs.map { it.skinId }.toSet()
        return pending.filter { it.skinId !in ids }
    }

    /** m-17：加载前暂存的新建主题包（addUserPack 在未加载时写入，load() 收尾时并入并清空）。 */
    private val pendingUserPacks = mutableListOf<ThemePack>()

    /**
     * 加载图标主题的元数据（主题页首次打开时在 IO 线程调；
     * 只解析元数据与键名，SVG 全文不进常驻内存）。
     */
    @Synchronized
    fun loadIconThemes(context: Context): IconLoadReport {
        loadedIcons?.let { return it }
        val packs = ArrayList<IconThemePack>()
        val seeds = ArrayList<IconThemeRegistry.IconThemeSeed>()
        val failures = ArrayList<PackFailure>()
        for ((fileName, iconThemeId) in BUNDLED_ICON_THEMES) {
            val assetPath = "$ICON_THEME_ASSET_DIR/$fileName"
            val bytes = readAssetBytes(context, assetPath)
            if (bytes == null) {
                failures.add(PackFailure(iconThemeId, assetPath, "asset_missing"))
                DiagLog.e("icon-theme", "pack_asset_missing", mapOf("id" to iconThemeId))
                continue
            }
            when (val parsed = IconThemeParser.parse(bytes, iconThemeId, assetPath)) {
                is IconThemeResult.Ok -> {
                    packs.add(parsed.pack)
                    seeds.add(
                        IconThemeRegistry.IconThemeSeed(parsed.pack, DigestUtil.sha256Hex(bytes)),
                    )
                }
                is IconThemeResult.Failed -> {
                    failures.add(PackFailure(iconThemeId, assetPath, parsed.reason))
                    DiagLog.e(
                        "icon-theme", "pack_parse_failed",
                        mapOf("id" to iconThemeId, "reason" to parsed.reason),
                    )
                }
            }
        }
        val catalog = runCatching {
            IconThemeRegistry.seedBundled(App.skinLibraryDir, seeds)
        }.getOrElse {
            DiagLog.w(
                "icon-theme", "catalog_seed_failed",
                mapOf("error" to it.javaClass.simpleName),
            )
            IconThemeRegistry.SeedResult(emptyList(), 0, 0, false)
        }
        val report = IconLoadReport(
            iconThemes = packs,
            failures = failures,
            catalogUpserted = catalog.upserted,
        )
        loadedIcons = report
        return report
    }

    /** 测试/重载用：清进程缓存（下次 load 重新读盘；不删登记表）。 */
    @Synchronized
    fun clearCacheForTest() {
        loadedReport = null
        loadedIcons = null
    }

    // ---- 激活与解析（键盘配色路径） ----

    /**
     * 生效包家族的键盘主题（按深浅取家族内对应变体；单变体家族取唯一一侧）。
     * 家族不存在 / 包损坏时返回 null（调用方回落内置并记错，不静默冒充）。
     */
    fun themeForFamily(context: Context, familyId: String, isDark: Boolean): KeyboardTheme? {
        val report = if (isLoaded()) loadedReport!! else load(context)
        val family = report.families.firstOrNull { it.familyId == familyId } ?: return null
        return family.packFor(isDark).toKeyboardTheme()
    }

    /**
     * M-Y1：家族主题按键音安装表（供切主题／启动时安装）：按深浅取家族内
     * 对应变体 → keySounds.installFiles。包目录只认用户包
     * （assetPath = `skins/<skinId>/theme-pack.json`，目录即皮肤库下
     * 同名目录）；内置包声音在 assets 内、无磁盘文件，安装表为空。
     * 返回 null = 无音可装（调用方卸载旧音，不留 stale 注册表）。
     */
    data class KeySoundInstall(
        val tiers: Map<KeySoundKind, String>,
        val actions: Map<String, String>,
        val files: Map<String, File>,
    )

    fun keySoundInstallForFamily(
        context: Context,
        familyId: String,
        isDark: Boolean,
    ): KeySoundInstall? {
        val report = if (isLoaded()) loadedReport!! else load(context)
        val family = report.families.firstOrNull { it.familyId == familyId } ?: return null
        val pack = family.packFor(isDark)
        if (pack.keySounds.isEmpty) return null
        if (!pack.assetPath.startsWith("skins/")) return null
        if (!com.jobeen.hime.skin.store.SkinCatalog.isSafeSkinId(pack.skinId)) return null
        val packDir = com.jobeen.hime.skin.store.SkinCatalog.skinDir(
            App.skinLibraryDir, pack.skinId,
        )
        val files = pack.keySounds.installFiles(pack.skinId, packDir)
        if (files.isEmpty()) return null
        return KeySoundInstall(
            pack.keySounds.assetIds(pack.skinId),
            pack.keySounds.actionAssetIds(pack.skinId),
            files,
        )
    }

    /**
     * 家族绑定（供切主题时应用，见 [ThemeBindingApplier]）：未加载
     * 时先 load 再判（三修，与 [themeForFamily] 同口径）——旧口径
     * 未加载返回 null 被当「无绑定」清覆盖，配色照常而绑定图标
     * 全默认且不自愈。加载本身失败抛错，调用方据此保留已有覆盖，
     * 不把「没加载」误判成「无绑定」；家族不存在返回 null。
     */
    fun bindingForFamily(
        context: Context,
        familyId: String,
        isDark: Boolean = false,
    ): ThemeBinding? {
        val report = if (isLoaded()) loadedReport!! else load(context)
        return report.families.firstOrNull { it.familyId == familyId }?.binding(isDark)
    }

    /**
     * 按图标主题 id 取包（供绑定应用）：未加载时先加载再取——
     * 从未打开过图标主题页就切带绑定家族时，旧口径直接回落
     * null，覆盖名记成 slug、按名加载落盘文件找不到，工具栏
     * 全内置图且不自愈。绑定切换本就做 asset 全文读盘，首次
     * 元数据加载同路完成；不存在仍返回 null。
     */
    fun iconPackFor(context: Context, iconThemeId: String): IconThemePack? {
        val report = loadedIcons ?: loadIconThemes(context)
        // 对端 boundIconTheme 是主题名而非 icon:<slug> id：id 未中时
        // 按包名／slug 再认一次，导入对端用户主题绑定不丢。
        return report.iconThemes.firstOrNull { it.iconThemeId == iconThemeId }
            ?: report.iconThemes.firstOrNull {
                it.name == iconThemeId ||
                    it.iconThemeId.removePrefix("icon:") == iconThemeId
            }
    }

    // ---- 内部 ----

    /**
     * 有界读 assets（上限 2 MB，图标主题预算；超限返回 null 并记错，
     * 不把整文件读进内存后才发现超限）。
     */
    private fun readAssetBytes(context: Context, assetPath: String): ByteArray? {
        return runCatching {
            context.assets.open(assetPath).use { input ->
                val cap = IconThemeParser.MAX_ICON_THEME_BYTES + 1
                val buf = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > cap) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        }.getOrElse {
            if (it is IOException) {
                DiagLog.w(
                    "theme-pack", "asset_read_failed",
                    mapOf("path" to assetPath, "error" to it.javaClass.simpleName),
                )
            }
            null
        }
    }
}
