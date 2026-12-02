// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

/**
 * 扩展协议的版本与发现常量，以及双方在做任何事之前跑的版本协商。
 *
 * 协议只可追加（规则见扩展设置页的说明与 AIDL 注释）：新协议版本只能给
 * Binder 接口追加方法、给载荷 bundle 追加可选键。方法永不删除、改名、
 * 重排，既有键永不改含义。双方各自声明支持的版本范围，用最高的共同
 * 版本；无共同版本时扩展标为不兼容、不运行。
 */
public object AddonProtocol {
    /** 本实现所用的协议版本。 */
    public const val VERSION: Int = 1

    /** 本实现能说的最旧协议版本。 */
    public const val MIN_VERSION: Int = 1

    /** 本实现能说的最新协议版本。 */
    public const val MAX_VERSION: Int = 1

    /** 扩展服务在 manifest 里声明的 intent 动作；宿主凭它发现扩展。 */
    public const val SERVICE_ACTION: String = "com.jobeen.hime.addon.SERVICE"

    /** Hime 输入法的包名，扩展只应接受这一个宿主。 */
    public const val HOST_PACKAGE: String = "com.jobeen.hime"

    /** 输入法 debug 构建的包名；debug 扩展同样接受。 */
    public const val HOST_DEBUG_PACKAGE: String = "com.jobeen.hime.debug"

    /**
     * 双方都支持的最高版本；范围无交集时为 null。调用方必须把 null 当作
     * “不兼容”、什么都不运行。
     */
    public fun negotiatedVersion(
        hostMinVersion: Int,
        hostMaxVersion: Int,
        addonMinVersion: Int,
        addonMaxVersion: Int,
    ): Int? {
        if (hostMinVersion < 1 || addonMinVersion < 1) return null
        if (hostMinVersion > hostMaxVersion || addonMinVersion > addonMaxVersion) return null
        val lowest = maxOf(hostMinVersion, addonMinVersion)
        val highest = minOf(hostMaxVersion, addonMaxVersion)
        return if (lowest <= highest) highest else null
    }
}

/**
 * 一方能给另一方的能力。工具声明它需要的能力；宿主声明它能提供的能力，
 * 永不因工具声明了某能力就假定宿主能跑它。
 */
public enum class AddonCapability(
    public val wireName: String,
) {
    /** 交出文本、把结果写回。 */
    TEXT("text"),

    /** 展示语音会话、把识别文本上屏。 */
    AUDIO("audio"),

    /** 把扩展自己的面板嵌进键盘窗口。 */
    PANEL("panel"),
    ;

    public companion object {
        /** 解析一个 wire 名；本实现不认识的名字返回 null（向前兼容）。 */
        public fun fromWireName(name: String?): AddonCapability? = entries.firstOrNull { it.wireName == name }

        internal fun sortedWireNames(capabilities: Set<AddonCapability>): List<String> =
            capabilities
                .map {
                    it.wireName
                }.sorted()

        internal fun fromWireNames(names: List<String>): Set<AddonCapability> =
            names.mapNotNull { fromWireName(it) }.toSet()
    }
}
