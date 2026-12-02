// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder

/**
 * 宿主在任何工作开始前告诉扩展的自身信息。能力是宿主的提供项，
 * 永不是扩展可以超出用户操作去依赖的承诺。
 */
public data class AddonHostInfo(
    public val protocolMinVersion: Int = AddonProtocol.MIN_VERSION,
    public val protocolMaxVersion: Int = AddonProtocol.MAX_VERSION,
    public val hostPackage: String = AddonProtocol.HOST_PACKAGE,
    public val hostVersionName: String = "",
    public val hostVersionCode: Long = 0L,
    public val sdkInt: Int = 0,
    public val capabilities: Set<AddonCapability> = AddonCapability.entries.toSet(),
) {
    public companion object {
        /** 运行中输入法构建的宿主信息，供宿主客户端使用。 */
        public fun forHost(context: Context): AddonHostInfo {
            val packageInfo =
                try {
                    context.packageManager.getPackageInfo(context.packageName, 0)
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            return AddonHostInfo(
                hostPackage = context.packageName,
                hostVersionName = packageInfo?.versionName ?: "",
                // longVersionCode 只要 API 28；28 以下用旧 versionCode。
                hostVersionCode =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        packageInfo?.longVersionCode ?: 0L
                    } else {
                        @Suppress("DEPRECATION")
                        packageInfo?.versionCode?.toLong() ?: 0L
                    },
                sdkInt = android.os.Build.VERSION.SDK_INT,
                capabilities = AddonCapability.entries.toSet(),
            )
        }
    }
}

/** 扩展提供的一个文本工具；id 在该扩展安装期内稳定。 */
public data class AddonToolDescriptor(
    public val id: String,
    public val title: String,
    public val requiredCapabilities: Set<AddonCapability> = setOf(AddonCapability.TEXT),
) {
    init {
        require(id.isNotBlank()) { "tool id must not be blank" }
        require(title.isNotBlank()) { "tool title must not be blank" }
    }
}

/**
 * 扩展对 [AddonHostInfo] 的应答。protocolVersion 小于 1 表示不兼容：
 * 宿主把它标为不兼容且不运行它。其余字段都是扩展的声明；宿主仍要
 * 核对自己能提供的能力。
 */
public data class AddonHandshake(
    public val protocolVersion: Int,
    public val addonId: String = "",
    public val addonName: String = "",
    public val addonVersionName: String = "",
    public val addonVersionCode: Long = 0L,
    public val capabilities: Set<AddonCapability> = emptySet(),
    public val tools: List<AddonToolDescriptor> = emptyList(),
    public val supportsPanel: Boolean = false,
    public val supportsVoice: Boolean = false,
    /** 扩展自己的设置页组件扁平名，声明了才有。 */
    public val settingsComponent: String? = null,
    /** 不兼容时给开发者看的原因；兼容时为 null。 */
    public val incompatibleReason: String? = null,
    public val supportedMinVersion: Int = AddonProtocol.MIN_VERSION,
    public val supportedMaxVersion: Int = AddonProtocol.MAX_VERSION,
) {
    init {
        require(protocolVersion >= 0) { "protocolVersion must not be negative" }
    }

    public val isCompatible: Boolean get() = protocolVersion >= 1

    public companion object {
        /** 协议范围与宿主无交集时扩展返回的握手。 */
        public fun incompatible(
            addonId: String,
            addonName: String,
            reason: String,
            supportedMinVersion: Int,
            supportedMaxVersion: Int,
        ): AddonHandshake =
            AddonHandshake(
                protocolVersion = 0,
                addonId = addonId,
                addonName = addonName,
                incompatibleReason = reason,
                supportedMinVersion = supportedMinVersion,
                supportedMaxVersion = supportedMaxVersion,
            )
    }
}

/** 键盘给面板留出的区域的一条边，单位像素。 */
public data class AddonInsets(
    public val leftPx: Int = 0,
    public val topPx: Int = 0,
    public val rightPx: Int = 0,
    public val bottomPx: Int = 0,
) {
    public companion object {
        public val ZERO: AddonInsets = AddonInsets()
    }
}

/**
 * 面板可知道的关于输入与所给空间的全部信息。[hostWindowToken] 是扩展
 * 创建 SurfaceControlViewHost 所用的键盘窗口，只在面板打开时出现，
 * 后续更新里永不出现。
 */
public data class AddonPanelContext(
    public val hostWindowToken: IBinder? = null,
    public val displayId: Int = 0,
    public val widthPx: Int = 0,
    public val heightPx: Int = 0,
    public val densityDpi: Int = 0,
    public val fontScale: Float = 1f,
    public val insets: AddonInsets = AddonInsets.ZERO,
    public val inputType: Int = 0,
    public val imeOptions: Int = 0,
    public val darkMode: Boolean = false,
    /** 键盘主色，供面板配色对齐。ARGB。 */
    public val keyboardColor: Int = 0,
)

/** 面板要求读哪段文本。 */
public enum class AddonTextScope(
    public val wireName: String,
) {
    SELECTION("selection"),
    BEFORE_CURSOR("beforeCursor"),
    ;

    public companion object {
        public fun fromWireName(name: String?): AddonTextScope? = entries.firstOrNull { it.wireName == name }
    }
}

/** 面板读不到文本的原因。 */
public enum class AddonReadBlockReason(
    public val wireName: String,
) {
    SECURE_ENTRY("secureEntry"),
    NO_EDITOR("noEditor"),
    NO_TEXT("noText"),
    INVALID_QUERY("invalidQuery"),
    ;

    public companion object {
        public fun fromWireName(name: String?): AddonReadBlockReason? = entries.firstOrNull { it.wireName == name }
    }
}

/** 一次面板读请求；[maxUnits] 是宿主对返回文本的上限。 */
public data class AddonTextQuery(
    public val mode: AddonTextScope,
    public val maxUnits: Int = 2000,
) {
    init {
        require(maxUnits > 0) { "maxUnits must be positive: " + maxUnits }
    }
}

/** 面板读到的文本，或有类型的“无文本”原因。 */
public data class AddonTextResult(
    public val text: String? = null,
    public val scope: AddonTextScope? = null,
    public val isTruncated: Boolean = false,
    public val blockReason: AddonReadBlockReason? = null,
)

/** 宿主在碰文档之前拒绝一次面板编辑的原因。 */
public enum class AddonWriteBlockReason(
    public val wireName: String,
) {
    SECURE_ENTRY("secureEntry"),
    NO_EDITOR("noEditor"),
    DOCUMENT_CHANGED("documentChanged"),
    INVALID_REQUEST("invalidRequest"),
    NOT_APPLIED("notApplied"),
    ;

    public companion object {
        public fun fromWireName(name: String?): AddonWriteBlockReason? = entries.firstOrNull { it.wireName == name }
    }
}

/** 一次面板编辑：先删光标前 [deleteBefore] 个单位，再插入 [text]。 */
public data class AddonTextWrite(
    public val text: String,
    public val deleteBefore: Int = 0,
) {
    init {
        require(deleteBefore >= 0) { "deleteBefore must not be negative: " + deleteBefore }
    }
}

/** 宿主对一次面板编辑的应答。 */
public data class AddonWriteResult(
    public val applied: Boolean,
    public val blockReason: AddonWriteBlockReason? = null,
) {
    public companion object {
        public val APPLIED: AddonWriteResult = AddonWriteResult(applied = true)
    }
}

/** 工具运行或语音流程失败的原因。消息是扩展自己写给用户的文本。 */
public enum class AddonFailureCode(
    public val wireName: String,
) {
    NOT_SUPPORTED("notSupported"),
    INVALID_REQUEST("invalidRequest"),
    CANCELLED("cancelled"),
    TIMED_OUT("timedOut"),
    TOOL_ERROR("toolError"),
    UNAVAILABLE("unavailable"),
    INTERNAL_ERROR("internalError"),
    ;

    public companion object {
        public fun fromWireName(name: String?): AddonFailureCode? = entries.firstOrNull { it.wireName == name }
    }
}

public data class AddonFailure(
    public val code: AddonFailureCode,
    public val message: String? = null,
)

/** 扩展做自己的语音输入时宿主展示的状态。 */
public enum class AddonVoiceState(
    public val wireName: String,
) {
    IDLE("idle"),
    LISTENING("listening"),
    PROCESSING("processing"),
    FINISHED("finished"),
    FAILED("failed"),
    ;

    public companion object {
        public fun fromWireName(name: String?): AddonVoiceState? = entries.firstOrNull { it.wireName == name }
    }
}

// --- Wire 编解码：类型化模型与键名相遇的唯一地点。 ---

internal fun AddonHostInfo.toWire(): AddonWireMap =
    mapOf(
        AddonKeys.HOST_MIN_PROTOCOL to protocolMinVersion,
        AddonKeys.HOST_MAX_PROTOCOL to protocolMaxVersion,
        AddonKeys.HOST_PACKAGE to hostPackage,
        AddonKeys.HOST_VERSION_NAME to hostVersionName,
        AddonKeys.HOST_VERSION_CODE to hostVersionCode,
        AddonKeys.HOST_SDK_INT to sdkInt,
        AddonKeys.HOST_CAPABILITIES to AddonCapability.sortedWireNames(capabilities),
    )

internal fun addonHostInfoFromWire(map: AddonWireMap): AddonHostInfo =
    AddonHostInfo(
        protocolMinVersion = AddonWire.int(map, AddonKeys.HOST_MIN_PROTOCOL, AddonProtocol.MIN_VERSION),
        protocolMaxVersion = AddonWire.int(map, AddonKeys.HOST_MAX_PROTOCOL, AddonProtocol.MAX_VERSION),
        hostPackage = AddonWire.stringOrEmpty(map, AddonKeys.HOST_PACKAGE),
        hostVersionName = AddonWire.stringOrEmpty(map, AddonKeys.HOST_VERSION_NAME),
        hostVersionCode = AddonWire.long(map, AddonKeys.HOST_VERSION_CODE),
        sdkInt = AddonWire.int(map, AddonKeys.HOST_SDK_INT),
        capabilities = AddonCapability.fromWireNames(AddonWire.stringList(map, AddonKeys.HOST_CAPABILITIES)),
    )

internal fun AddonToolDescriptor.toWire(): AddonWireMap =
    mapOf(
        AddonKeys.TOOL_ID to id,
        AddonKeys.TOOL_TITLE to title,
        AddonKeys.TOOL_CAPABILITIES to AddonCapability.sortedWireNames(requiredCapabilities),
    )

internal fun addonToolDescriptorFromWire(map: AddonWireMap): AddonToolDescriptor =
    AddonToolDescriptor(
        id = AddonWire.stringOrEmpty(map, AddonKeys.TOOL_ID),
        title = AddonWire.stringOrEmpty(map, AddonKeys.TOOL_TITLE),
        requiredCapabilities = AddonCapability.fromWireNames(AddonWire.stringList(map, AddonKeys.TOOL_CAPABILITIES)),
    )

internal fun AddonHandshake.toWire(): AddonWireMap {
    val wire = LinkedHashMap<String, Any?>()
    wire[AddonKeys.HANDSHAKE_PROTOCOL] = protocolVersion
    wire[AddonKeys.HANDSHAKE_ADDON_ID] = addonId
    wire[AddonKeys.HANDSHAKE_ADDON_NAME] = addonName
    wire[AddonKeys.HANDSHAKE_ADDON_VERSION_NAME] = addonVersionName
    wire[AddonKeys.HANDSHAKE_ADDON_VERSION_CODE] = addonVersionCode
    wire[AddonKeys.HANDSHAKE_CAPABILITIES] = AddonCapability.sortedWireNames(capabilities)
    wire[AddonKeys.HANDSHAKE_TOOLS] = tools.map { it.toWire() }
    wire[AddonKeys.HANDSHAKE_PANEL] = supportsPanel
    wire[AddonKeys.HANDSHAKE_VOICE] = supportsVoice
    settingsComponent?.let { wire[AddonKeys.HANDSHAKE_SETTINGS] = it }
    incompatibleReason?.let { wire[AddonKeys.HANDSHAKE_INCOMPATIBLE] = it }
    wire[AddonKeys.HANDSHAKE_SUPPORTED_MIN] = supportedMinVersion
    wire[AddonKeys.HANDSHAKE_SUPPORTED_MAX] = supportedMaxVersion
    return wire
}

internal fun addonHandshakeFromWire(map: AddonWireMap): AddonHandshake =
    AddonHandshake(
        protocolVersion = AddonWire.int(map, AddonKeys.HANDSHAKE_PROTOCOL),
        addonId = AddonWire.stringOrEmpty(map, AddonKeys.HANDSHAKE_ADDON_ID),
        addonName = AddonWire.stringOrEmpty(map, AddonKeys.HANDSHAKE_ADDON_NAME),
        addonVersionName = AddonWire.stringOrEmpty(map, AddonKeys.HANDSHAKE_ADDON_VERSION_NAME),
        addonVersionCode = AddonWire.long(map, AddonKeys.HANDSHAKE_ADDON_VERSION_CODE),
        capabilities = AddonCapability.fromWireNames(AddonWire.stringList(map, AddonKeys.HANDSHAKE_CAPABILITIES)),
        tools = AddonWire.maps(map, AddonKeys.HANDSHAKE_TOOLS).map { addonToolDescriptorFromWire(it) },
        supportsPanel = AddonWire.boolean(map, AddonKeys.HANDSHAKE_PANEL),
        supportsVoice = AddonWire.boolean(map, AddonKeys.HANDSHAKE_VOICE),
        settingsComponent = AddonWire.string(map, AddonKeys.HANDSHAKE_SETTINGS),
        incompatibleReason = AddonWire.string(map, AddonKeys.HANDSHAKE_INCOMPATIBLE),
        supportedMinVersion = AddonWire.int(map, AddonKeys.HANDSHAKE_SUPPORTED_MIN, AddonProtocol.MIN_VERSION),
        supportedMaxVersion = AddonWire.int(map, AddonKeys.HANDSHAKE_SUPPORTED_MAX, AddonProtocol.MAX_VERSION),
    )

internal fun AddonPanelContext.toWire(): AddonWireMap {
    val wire = LinkedHashMap<String, Any?>()
    hostWindowToken?.let { wire[AddonKeys.PANEL_TOKEN] = it }
    wire[AddonKeys.PANEL_DISPLAY] = displayId
    wire[AddonKeys.PANEL_WIDTH] = widthPx
    wire[AddonKeys.PANEL_HEIGHT] = heightPx
    wire[AddonKeys.PANEL_DENSITY_DPI] = densityDpi
    wire[AddonKeys.PANEL_FONT_SCALE] = fontScale
    wire[AddonKeys.PANEL_INSET_LEFT] = insets.leftPx
    wire[AddonKeys.PANEL_INSET_TOP] = insets.topPx
    wire[AddonKeys.PANEL_INSET_RIGHT] = insets.rightPx
    wire[AddonKeys.PANEL_INSET_BOTTOM] = insets.bottomPx
    wire[AddonKeys.PANEL_INPUT_TYPE] = inputType
    wire[AddonKeys.PANEL_IME_OPTIONS] = imeOptions
    wire[AddonKeys.PANEL_DARK] = darkMode
    wire[AddonKeys.PANEL_KEYBOARD_COLOR] = keyboardColor
    return wire
}

internal fun addonPanelContextFromWire(map: AddonWireMap): AddonPanelContext =
    AddonPanelContext(
        hostWindowToken = AddonWire.binder(map, AddonKeys.PANEL_TOKEN),
        displayId = AddonWire.int(map, AddonKeys.PANEL_DISPLAY),
        widthPx = AddonWire.int(map, AddonKeys.PANEL_WIDTH),
        heightPx = AddonWire.int(map, AddonKeys.PANEL_HEIGHT),
        densityDpi = AddonWire.int(map, AddonKeys.PANEL_DENSITY_DPI),
        fontScale = AddonWire.float(map, AddonKeys.PANEL_FONT_SCALE, 1f),
        insets =
            AddonInsets(
                leftPx = AddonWire.int(map, AddonKeys.PANEL_INSET_LEFT),
                topPx = AddonWire.int(map, AddonKeys.PANEL_INSET_TOP),
                rightPx = AddonWire.int(map, AddonKeys.PANEL_INSET_RIGHT),
                bottomPx = AddonWire.int(map, AddonKeys.PANEL_INSET_BOTTOM),
            ),
        inputType = AddonWire.int(map, AddonKeys.PANEL_INPUT_TYPE),
        imeOptions = AddonWire.int(map, AddonKeys.PANEL_IME_OPTIONS),
        darkMode = AddonWire.boolean(map, AddonKeys.PANEL_DARK),
        keyboardColor = AddonWire.int(map, AddonKeys.PANEL_KEYBOARD_COLOR),
    )

internal fun AddonTextQuery.toWire(): AddonWireMap =
    mapOf(
        AddonKeys.QUERY_MODE to mode.wireName,
        AddonKeys.QUERY_MAX_UNITS to maxUnits,
    )

internal fun addonTextQueryFromWire(map: AddonWireMap): AddonTextQuery? {
    val mode = AddonTextScope.fromWireName(AddonWire.string(map, AddonKeys.QUERY_MODE)) ?: return null
    return AddonTextQuery(mode = mode, maxUnits = AddonWire.int(map, AddonKeys.QUERY_MAX_UNITS, 2000).coerceAtLeast(1))
}

internal fun AddonTextResult.toWire(): AddonWireMap {
    val wire = LinkedHashMap<String, Any?>()
    text?.let { wire[AddonKeys.TEXT_VALUE] = it }
    scope?.let { wire[AddonKeys.TEXT_SCOPE] = it.wireName }
    wire[AddonKeys.TEXT_TRUNCATED] = isTruncated
    blockReason?.let { wire[AddonKeys.TEXT_BLOCK_REASON] = it.wireName }
    return wire
}

internal fun addonTextResultFromWire(map: AddonWireMap): AddonTextResult =
    AddonTextResult(
        text = AddonWire.string(map, AddonKeys.TEXT_VALUE),
        scope = AddonTextScope.fromWireName(AddonWire.string(map, AddonKeys.TEXT_SCOPE)),
        isTruncated = AddonWire.boolean(map, AddonKeys.TEXT_TRUNCATED),
        blockReason = AddonReadBlockReason.fromWireName(AddonWire.string(map, AddonKeys.TEXT_BLOCK_REASON)),
    )

internal fun AddonTextWrite.toWire(): AddonWireMap =
    mapOf(
        AddonKeys.WRITE_TEXT to text,
        AddonKeys.WRITE_DELETE_BEFORE to deleteBefore,
    )

internal fun addonTextWriteFromWire(map: AddonWireMap): AddonTextWrite? {
    val deleteBefore = AddonWire.int(map, AddonKeys.WRITE_DELETE_BEFORE)
    if (deleteBefore < 0) return null
    return AddonTextWrite(
        text = AddonWire.stringOrEmpty(map, AddonKeys.WRITE_TEXT),
        deleteBefore = deleteBefore,
    )
}

internal fun AddonWriteResult.toWire(): AddonWireMap {
    val wire = LinkedHashMap<String, Any?>()
    wire[AddonKeys.WRITE_APPLIED] = applied
    blockReason?.let { wire[AddonKeys.WRITE_BLOCK_REASON] = it.wireName }
    return wire
}

internal fun addonWriteResultFromWire(map: AddonWireMap): AddonWriteResult =
    AddonWriteResult(
        applied = AddonWire.boolean(map, AddonKeys.WRITE_APPLIED),
        blockReason = AddonWriteBlockReason.fromWireName(AddonWire.string(map, AddonKeys.WRITE_BLOCK_REASON)),
    )

internal fun AddonFailure.toWire(): AddonWireMap {
    val wire = LinkedHashMap<String, Any?>()
    wire[AddonKeys.FAILURE_CODE] = code.wireName
    message?.let { wire[AddonKeys.FAILURE_MESSAGE] = it }
    return wire
}

internal fun addonFailureFromWire(map: AddonWireMap): AddonFailure =
    AddonFailure(
        code =
            AddonFailureCode.fromWireName(AddonWire.string(map, AddonKeys.FAILURE_CODE))
                ?: AddonFailureCode.INTERNAL_ERROR,
        message = AddonWire.string(map, AddonKeys.FAILURE_MESSAGE),
    )
