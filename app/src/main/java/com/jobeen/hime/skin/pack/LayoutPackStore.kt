// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.content.Context
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.layout.LayoutModel
import java.io.File
import java.io.IOException

/**
 * 内置预置键盘布局包加载器（F05b）。
 *
 * 清单制，不扫 assets 目录：12 套布局包的资产文件名与稳定 id、
 * 显示名在 [BUNDLED_LAYOUTS] 里显式列出（启动期与热路径一律不做
 * assets 全量扫描）。显示名取来源布局名（原文件名去前后缀），
 * 不由 ASCII 资产文件名现算；文件字节与来源一致。
 *
 * 加载时机：App 启动步 `loadLayoutPacks` 解析一次并常驻内存，
 * 热路径只读缓存。弹出定义（`popup_preset.json`）同批解析，
 * 供后续长按弹出接线参考，本批不进渲染链。
 * 损坏／缺失的内置包：跳过该套并记错 + 进 [LoadReport.failures]
 *（布局页如实展示），绝不静默回落到默认布局冒充该包可用。
 */
object LayoutPackStore {

    /** 资产文件 → 稳定 id → 显示名（12 套；映射是清单的一部分，不现算）。 */
    data class PackEntry(
        val assetFile: String,
        val layoutId: String,
        val displayName: String,
    )

    val BUNDLED_LAYOUTS: List<PackEntry> = listOf(
        PackEntry("layout_zhaohua.json", "pack-zhaohua", "朝花"),
        PackEntry("layout_num26_t9.json", "pack-num26-t9", "数字行26+万象九键"),
        PackEntry("layout_t9.json", "pack-t9", "九键布局"),
        PackEntry("layout_9_18_26keys.json", "pack-9-18-26keys", "9+18+26键"),
        PackEntry("layout_pulan.json", "pack-pulan", "普蓝"),
        PackEntry("layout_shuicai.json", "pack-shuicai", "水彩"),
        PackEntry("layout_26key.json", "pack-26key", "26键"),
        PackEntry("layout_wanxiang_t9.json", "pack-wanxiang-t9", "万象九键"),
        // 4 套恢复布局（#299 文件，登记项）：文件名沿用来源原样，id 用 pack- 口径；
        // 显示名取来源布局名，虎整句18键是 Rime 方案名（豁免，全名保留）。
        PackEntry("TextKeyboardLayout.七列键盘.json", "pack-qilie", "七列键盘"),
        PackEntry("TextKeyboardLayout.芝士.json", "pack-zhishi", "芝士"),
        PackEntry("TextKeyboardLayout.虎整句18键.json", "pack-huzhengju-18", "虎整句18键"),
        PackEntry("default.json", "pack-default", "default"),
    )

    const val LAYOUT_ASSET_DIR = "skin/bundled/layouts"
    const val POPUP_PRESET_ASSET = "skin/bundled/layouts/popup_preset.json"

    data class PackFailure(
        val layoutId: String,
        val assetPath: String,
        val reason: String,
    )

    data class LoadReport(
        val packs: List<LayoutPack>,
        val failures: List<PackFailure>,
        /** 弹出定义键数（0 = 弹出文件缺失或损坏，本批不拦布局包加载）。 */
        val popupKeys: Int,
    )

    @Volatile
    private var loadedReport: LoadReport? = null

    @Volatile
    private var loadedPopupPreset: Map<String, List<String>>? = null

    /** 已加载的布局包（未加载时为空；调用方用 [load] 或 [ensureLoaded] 取报告）。 */
    fun packs(): List<LayoutPack> = loadedReport?.packs.orEmpty()

    fun failures(): List<PackFailure> = loadedReport?.failures.orEmpty()

    fun packById(layoutId: String): LayoutPack? = packs().firstOrNull { it.layoutId == layoutId }

    fun model(layoutId: String): LayoutModel? = packById(layoutId)?.model

    /**
     * 按名取包内分键盘模型（如 `pack-9-18-26keys` 的 `wanxiang_14key`，
     * 其 `__meta__.aux_bar` 随模型带出）：现读现解，不进常驻缓存——
     * 键盘构建按名缓存，切换时才调一次；包未列／资产缺失／无此键盘返回 null。
     */
    fun modelForKeyboard(context: Context, layoutId: String, keyboardName: String): LayoutModel? {
        val entry = BUNDLED_LAYOUTS.firstOrNull { it.layoutId == layoutId } ?: return null
        val assetPath = "$LAYOUT_ASSET_DIR/${entry.assetFile}"
        val bytes = readAssetBytes(context, assetPath) ?: return null
        val parsed = LayoutPackReader.parse(
            bytes, layoutId, entry.displayName, assetPath, keyboardName = keyboardName,
        )
        return (parsed as? LayoutPackResult.Ok)?.pack?.model
    }

    fun popupPreset(): Map<String, List<String>> = loadedPopupPreset.orEmpty()

    fun isLoaded(): Boolean = loadedReport != null

    /** 源码树资产根下缺失的清单项（单测用；与风景资产同口径）。 */
    fun missingInSourceTree(assetsRoot: File): List<String> {
        val root = File(assetsRoot, LAYOUT_ASSET_DIR)
        val missing = BUNDLED_LAYOUTS.filter { !File(root, it.assetFile).isFile }
            .map { it.layoutId }
        return if (!File(root, POPUP_PRESET_ASSET.substringAfterLast('/')).isFile) {
            missing + "popup_preset"
        } else {
            missing
        }
    }

    /**
     * 加载 12 套布局包 + 弹出定义（进程内一次；重复调用返回缓存报告）。
     * 读 assets -> 解析；任一环节对单套失败只影响该套。
     */
    @Synchronized
    fun load(context: Context): LoadReport {
        loadedReport?.let { return it }
        val packs = ArrayList<LayoutPack>()
        val failures = ArrayList<PackFailure>()
        for ((fileName, layoutId, displayName) in BUNDLED_LAYOUTS) {
            val assetPath = "$LAYOUT_ASSET_DIR/$fileName"
            val bytes = readAssetBytes(context, assetPath)
            if (bytes == null) {
                failures.add(PackFailure(layoutId, assetPath, "asset_missing"))
                DiagLog.e("layout-pack", "pack_asset_missing", mapOf("layoutId" to layoutId))
                continue
            }
            when (val parsed = LayoutPackReader.parse(bytes, layoutId, displayName, assetPath)) {
                is LayoutPackResult.Ok -> packs.add(parsed.pack)
                is LayoutPackResult.Fail -> {
                    failures.add(PackFailure(layoutId, assetPath, parsed.reason))
                    DiagLog.e(
                        "layout-pack", "pack_parse_failed",
                        mapOf("layoutId" to layoutId, "reason" to parsed.reason),
                    )
                }
            }
        }
        val popupBytes = readAssetBytes(context, POPUP_PRESET_ASSET)
        val popup = popupBytes?.let { LayoutPackReader.parsePopupPreset(it) }
        if (popup == null) {
            failures.add(PackFailure("popup_preset", POPUP_PRESET_ASSET, "popup_missing_or_bad"))
            DiagLog.e("layout-pack", "popup_preset_missing", mapOf("path" to POPUP_PRESET_ASSET))
        }
        loadedPopupPreset = popup.orEmpty()
        val report = LoadReport(
            packs = packs,
            failures = failures,
            popupKeys = popup?.size ?: 0,
        )
        loadedReport = report
        return report
    }

    /** 未加载时加载并返回报告（键盘构建路径调用；启动后恒命中缓存）。 */
    fun ensureLoaded(context: Context): LoadReport =
        loadedReport ?: load(context)

    /** 测试／重载用：清进程缓存（下次 load 重新读盘）。 */
    @Synchronized
    fun clearCacheForTest() {
        loadedReport = null
        loadedPopupPreset = null
    }

    // ---- 内部 ----

    /** 有界读 assets（上限 1 MB + 1，超限返回 null 并记错）。 */
    private fun readAssetBytes(context: Context, assetPath: String): ByteArray? {
        return runCatching {
            context.assets.open(assetPath).use { input ->
                val cap = LayoutPackReader.MAX_BYTES + 1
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
                    "layout-pack", "asset_read_failed",
                    mapOf("path" to assetPath, "error" to it.javaClass.simpleName),
                )
            }
            null
        }
    }
}
