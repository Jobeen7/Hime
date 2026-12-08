// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

import com.jobeen.hime.skin.model.SkinStyle
import java.io.File

/**
 * 内置风景背景资产（F10b / §3.2-3）：7 张真风景照片，随包发行于
 * `assets/skin/scenery/`。每张是来源导入包一整套风景主题的整幅底图
 *（1448×1086，`background.png`），替换此前 6 张 160×160 悬浮键盘
 * 线条图标——旧图拉满键盘背景基本看不出来，这就是“风景主题没生效”
 * 的根因（实测如实记录，不虚构）。
 *
 * 来源：上游开源项目导入包 `themes/scenic-seven`，提交 f9ac726；
 * 每套另有主题 YAML（3633 行）与逐键贴图、工具栏条：YAML 是 Hime
 * 无法解析的外来主题格式，不随包；逐键贴图属 §3.2-6，不在本项。
 * 文件名取来源包目录 slug（下划线化）；版权与校验见同目录 NOTICE.txt。
 *
 * 接线（不另建渲染引擎）：资产逻辑 id 为 `scenery/<file>.png`，
 * [SkinImageStore] 以 `skin/` 前缀解析为包内路径
 * `skin/scenery/<file>.png`；[applyToStyle] 把它写进
 * [SkinStyle.backgroundImage] 后，走 F10 已有链路
 * `KeyboardColors.applySnapshotColors` → `backgroundImageAsset` →
 * `KeyboardWindowView.applyWindowBackground` → [SkinImageStore] 异步
 * 解码铺底。内置主题侧另有 7 个同名预设（见 `KeyboardThemePresets`
 * 的风景背景主题，与 `native_scenic` 同款半透明键面，只换背景图）。
 *
 * 诚实报错：未知 id 一律返回 [ApplyResult.UnknownId]，不静默回落、
 * 不冒充已应用；[missingInSourceTree] 供单测核对 7 张图齐全。
 */
object SceneryBackgrounds {

    /** APK 包内资产目录（[SkinImageStore] 的 `skin/` 前缀解析目标）。 */
    const val ASSET_DIR = "skin/scenery"

    data class SceneryBackground(
        /** 稳定 id（主题预设 id 后缀与编辑器引用口径）。 */
        val id: String,
        /** ASCII 文件名（`skin/scenery/` 下）。 */
        val fileName: String,
        /** 显示名：源包主题名（主题名，非输入法名）。 */
        val displayName: String,
    ) {
        /** [SkinImageStore] 用的资产逻辑 id。 */
        val assetId: String get() = "scenery/$fileName"

        /** APK 包内完整资产路径。 */
        val assetPath: String get() = "$ASSET_DIR/$fileName"
    }

    /**
     * 7 张图全表（来源包目录 slug → ASCII 文件名，中文名为来源主题名）：
     * - `black-gold/background.png` → `black_gold.png`（墨金流纹）
     * - `ink-lotus/background.png` → `ink_lotus.png`（水墨荷烟）
     * - `moon-sea/background.png` → `moon_sea.png`（月海星澜）
     * - `cherry-creek/background.png` → `cherry_creek.png`（樱溪春影）
     * - `koi-pond/background.png` → `koi_pond.png`（碧池锦鲤）
     * - `spring-steed/background.png` → `spring_steed.png`（春野白驹）
     * - `crimson-wall/background.png` → `crimson_wall.png`（赤焰长城）
     */
    val ALL: List<SceneryBackground> = listOf(
        SceneryBackground("black_gold", "black_gold.png", "墨金流纹"),
        SceneryBackground("ink_lotus", "ink_lotus.png", "水墨荷烟"),
        SceneryBackground("moon_sea", "moon_sea.png", "月海星澜"),
        SceneryBackground("cherry_creek", "cherry_creek.png", "樱溪春影"),
        SceneryBackground("koi_pond", "koi_pond.png", "碧池锦鲤"),
        SceneryBackground("spring_steed", "spring_steed.png", "春野白驹"),
        SceneryBackground("crimson_wall", "crimson_wall.png", "赤焰长城"),
    )

    fun byId(id: String): SceneryBackground? = ALL.find { it.id == id }

    /** 全部 7 个资产逻辑 id。 */
    fun assetIds(): List<String> = ALL.map { it.assetId }

    /** 是否本项登记的风景背景资产 id（未登记的一律 false，不猜）。 */
    fun isSceneryAsset(assetId: String): Boolean = ALL.any { it.assetId == assetId }

    /** 把一张风景背景设为样式背景图的结果：成功或未知 id（诚实报错）。 */
    sealed interface ApplyResult {
        /** 已应用：[style] 的 `backgroundImage` 为该图资产 id。 */
        data class Applied(val style: SkinStyle) : ApplyResult

        /** 未知 id：未改任何样式，调用方须据此提示，不得静默回落。 */
        data class UnknownId(val id: String) : ApplyResult
    }

    /**
     * 把 [sceneryId] 对应风景背景设为 [style] 的背景图。
     * 未知 id 返回 [ApplyResult.UnknownId]，不抛异常、不回落默认值。
     */
    fun applyToStyle(style: SkinStyle, sceneryId: String): ApplyResult {
        val background = byId(sceneryId) ?: return ApplyResult.UnknownId(sceneryId)
        return ApplyResult.Applied(style.copy(backgroundImage = background.assetId))
    }

    /**
     * 源码树资产根（`app/src/main/assets`）下逐张核对存在且非空；
     * 返回缺失的 id（空 = 7 张齐全）。主机单测用，不触 Android 运行时。
     */
    fun missingInSourceTree(assetsRoot: File): List<String> =
        ALL.filter { entry ->
            val file = File(assetsRoot, entry.assetPath)
            !file.isFile || file.length() <= 0
        }.map { it.id }
}
