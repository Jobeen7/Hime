// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

import com.jobeen.hime.skin.model.SkinStyle
import java.io.File

/**
 * 内置风景背景资产（F10b）：6 张 PNG，随包发行于 `assets/skin/scenery/`。
 *
 * 实测说明（Q02 闭环后如实记录，不虚构）：源包里只有 6 张 PNG，
 * 全是同一枚悬浮键盘线条图标（源文件名 `tb_float.png`，5 张 160×160、
 * 1 张通用图 144×144），仅配色不同——不是风景照片。本项按既定口径
 * 把这 6 张图作键盘背景资产使用；文件名已由源包中文名改为 ASCII
 *（Gradle 9.3.1 增量哈希会把中文资产名 mojibake 化致打包失败）。
 *
 * 接线（不另建渲染引擎）：资产逻辑 id 为 `scenery/<file>.png`，
 * [SkinImageStore] 以 `skin/` 前缀解析为包内路径
 * `skin/scenery/<file>.png`；[applyToStyle] 把它写进
 * [SkinStyle.backgroundImage] 后，走 F10 已有链路
 * `KeyboardColors.applySnapshotColors` → `backgroundImageAsset` →
 * `KeyboardWindowView.applyWindowBackground` → [SkinImageStore] 异步
 * 解码铺底。内置主题侧另有 6 个同名预设（见 `KeyboardThemePresets`
 * 的风景背景主题，与 `native_scenic` 同款半透明键面，只换背景图）。
 *
 * 诚实报错：未知 id 一律返回 [ApplyResult.UnknownId]，不静默回落、
 * 不冒充已应用；[missingInSourceTree] 供单测核对 6 张图齐全。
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
     * 6 张图全表（原始名 → ASCII 名）：
     * - `内置材质/精雕一辑/云汐·软屿/tb_float.png` → `yunxi_ruanyu.png`
     * - `内置材质/精雕一辑/墨绒·格调/tb_float.png` → `morong_gediao.png`
     * - `内置材质/精雕一辑/深空·钛影/tb_float.png` → `shenkong_taiying.png`
     * - `内置材质/精雕一辑/竹月·青釉/tb_float.png` → `zhuyue_qingyou.png`
     * - `内置材质/精雕一辑/霁银·柔光/tb_float.png` → `jiyin_rouguang.png`
     * - `generic/mie2_tb_float.png` → `float_generic.png`
     */
    val ALL: List<SceneryBackground> = listOf(
        SceneryBackground("yunxi_ruanyu", "yunxi_ruanyu.png", "云汐·软屿"),
        SceneryBackground("morong_gediao", "morong_gediao.png", "墨绒·格调"),
        SceneryBackground("shenkong_taiying", "shenkong_taiying.png", "深空·钛影"),
        SceneryBackground("zhuyue_qingyou", "zhuyue_qingyou.png", "竹月·青釉"),
        SceneryBackground("jiyin_rouguang", "jiyin_rouguang.png", "霁银·柔光"),
        SceneryBackground("float_generic", "float_generic.png", "通用"),
    )

    fun byId(id: String): SceneryBackground? = ALL.find { it.id == id }

    /** 全部 6 个资产逻辑 id。 */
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
     * 返回缺失的 id（空 = 6 张齐全）。主机单测用，不触 Android 运行时。
     */
    fun missingInSourceTree(assetsRoot: File): List<String> =
        ALL.filter { entry ->
            val file = File(assetsRoot, entry.assetPath)
            !file.isFile || file.length() <= 0
        }.map { it.id }
}
