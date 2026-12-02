// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.data.manager.SchemeDownload

/**
 * F04 多语种下载/安装/切换状态机（纯函数，不依赖 Android、不联网）：
 * 目录状态 → 下载规划 → 包校验 → 事务化安装 → 切换目标。
 *
 * 接入边界：只有粤语（[MultilangSchemes.JYUTPING_ID]）有下载/安装/切换
 * 路径；其余目录项一律 [SchemeStatus.NOT_CONNECTED]，调用方必须诚实
 * 提示“未接入”，不得进入下载/安装/切换。下载本身（取字节流）与落盘
 * 部署由调用方承载（见 MultilangDownloadRunner 走既有方案包导入管线）；
 * 本文件只判定每一步是否可走、可走时带什么参数，失败一律带稳定结果、
 * 不抛异常、不留半截状态。
 */
object MultilangInstall {

    /** 目录项的接入/安装状态（调用方按已装集合现算，不缓存）。 */
    enum class SchemeStatus {
        /** 未接引擎（目录只展示，点后提示“未接入”）。 */
        NOT_CONNECTED,
        /** 已接引擎、尚未安装。 */
        NOT_INSTALLED,
        /** 已接引擎、已安装。 */
        INSTALLED,
    }

    /** 目录项状态：未知 id 按未接处理；已装集合里方案 id 或 schema_id 任一命中即已安装。 */
    fun statusOf(schemeId: String, installed: Set<String>): SchemeStatus {
        val scheme = MultilangSchemes.find(schemeId) ?: return SchemeStatus.NOT_CONNECTED
        if (!MultilangSchemes.isConnected(scheme.id)) return SchemeStatus.NOT_CONNECTED
        return if (installed.contains(scheme.id) || installed.contains(scheme.schemaId)) {
            SchemeStatus.INSTALLED
        } else {
            SchemeStatus.NOT_INSTALLED
        }
    }

    /** 下载规划结果：可走带清洗后的 URL；未接/地址非法各有稳定原因。 */
    sealed interface DownloadPlan {
        data class Ready(val schemeId: String, val url: String) : DownloadPlan
        data class NotConnected(val schemeId: String) : DownloadPlan
        data class InvalidUrl(val reason: SchemeDownload.UrlInvalidReason) : DownloadPlan
    }

    /**
     * 下载规划：只给已接引擎的方案；地址校验复用方案下载的 HTTPS 口径
     * （仅限 HTTPS，空/非法/无 host 一律拒绝），不做白名单、不预设 URL。
     */
    fun planDownload(schemeId: String, url: String): DownloadPlan {
        val scheme = MultilangSchemes.find(schemeId) ?: return DownloadPlan.NotConnected(schemeId)
        if (!MultilangSchemes.isConnected(scheme.id)) return DownloadPlan.NotConnected(scheme.id)
        return when (val v = SchemeDownload.validateDownloadUrl(url)) {
            is SchemeDownload.UrlValidation.Valid -> DownloadPlan.Ready(scheme.id, v.url)
            is SchemeDownload.UrlValidation.Invalid -> DownloadPlan.InvalidUrl(v.reason)
        }
    }

    /**
     * 暂存包校验（纯函数，条目名表即判据）：根级须含 `<schemaId>.schema.yaml`
     * 才算该方案的包——与 importPackageTransaction 只认根级方案文件的口径
     * 一致；嵌套目录里的同名文件不算。未接引擎的方案一律 false。
     */
    fun packageHasScheme(entryNames: List<String>, schemeId: String): Boolean {
        val scheme = MultilangSchemes.find(schemeId) ?: return false
        if (!MultilangSchemes.isConnected(scheme.id)) return false
        val want = scheme.schemaId + ".schema.yaml"
        return entryNames.any { it.trim() == want }
    }

    /** 安装结果：成功带新集合；未接/校验失败一律不改原集合。 */
    sealed interface InstallOutcome {
        data class Installed(val installed: Set<String>) : InstallOutcome
        data object NotConnected : InstallOutcome
        data object VerifyFailed : InstallOutcome
    }

    /**
     * 事务化安装：未接不装；包未校验不装；校验通过才经
     * [MultilangSchemes.transactionalInstall] 新增（已装则原集合返回）。
     */
    fun install(installed: Set<String>, schemeId: String, packageVerified: Boolean): InstallOutcome {
        val scheme = MultilangSchemes.find(schemeId) ?: return InstallOutcome.NotConnected
        if (!MultilangSchemes.isConnected(scheme.id)) return InstallOutcome.NotConnected
        if (!packageVerified) return InstallOutcome.VerifyFailed
        val next = MultilangSchemes.transactionalInstall(installed, scheme.id, verifyOk = true)
            ?: return InstallOutcome.VerifyFailed
        return InstallOutcome.Installed(next)
    }

    /**
     * 切换目标：仅当已接引擎且已安装时返回方案 id；其余一律 null——
     * 调用方见到 null 必须保持当前方案、不盲切、不假装已切。
     */
    fun switchTarget(installed: Set<String>, schemeId: String): String? {
        val scheme = MultilangSchemes.find(schemeId) ?: return null
        if (!MultilangSchemes.isConnected(scheme.id)) return null
        if (!installed.contains(scheme.id) && !installed.contains(scheme.schemaId)) return null
        return scheme.id
    }
}
