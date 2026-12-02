// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.security.MessageDigest

/** 一个声称为调用方的包的事实，由 [AddonCallers.facts] 采集。 */
public data class CallerPackageFacts(
    public val packageName: String,
    /** 当前签名证书的 SHA-256，小写 hex。 */
    public val signerSha256: List<String>,
    public val debuggable: Boolean,
)

/** 调用方校验所需的全部信息。纯数据形态，使规则可单测。 */
public data class CallerFacts(
    public val uid: Int,
    public val packages: List<CallerPackageFacts>,
    public val addonDebuggable: Boolean,
)

/** [AddonCallerPolicy.evaluate] 的结果。 */
public sealed interface CallerDecision {
    /** [verified] 为 false 表示 debug 专用的宽松规则放行了未验证的调用方。 */
    public data class Accepted(
        public val verified: Boolean,
    ) : CallerDecision

    public data class Rejected(
        public val reason: String,
    ) : CallerDecision
}

/**
 * 谁能绑定到扩展服务：Hime 输入法，且只有它。
 *
 * 常规路径同时要求接受的宿主包名与接受的签名证书摘要之一，
 * 别的 App 冒充输入法包名也过不去。第三方扩展在发布时填入 Hime
 * 公布的证书指纹；空默认拒绝所有调用方。Debug 扩展在自身可调试时
 * 可额外接受任意调用方：这让示例扩展与集成测试成为可能，永不编进
 * release 扩展。
 */
public class AddonCallerPolicy(
    public val acceptedHostPackages: Set<String> = DEFAULT_HOST_PACKAGES,
    public val acceptedHostSignerSha256: Set<String> = emptySet(),
    public val allowDebugCallers: Boolean = false,
) {
    private val signers: Set<String> = acceptedHostSignerSha256.map { it.lowercase() }.toSet()

    public fun evaluate(facts: CallerFacts): CallerDecision {
        if (allowDebugCallers && facts.addonDebuggable) {
            return CallerDecision.Accepted(verified = false)
        }
        val matched =
            facts.packages.any { packageFacts ->
                packageFacts.packageName in acceptedHostPackages &&
                    packageFacts.signerSha256.any { it.lowercase() in signers }
            }
        return if (matched) {
            CallerDecision.Accepted(verified = true)
        } else {
            CallerDecision.Rejected("caller is not the Hime keyboard")
        }
    }

    public companion object {
        /** Hime 输入法 release 与 debug 构建的包名。 */
        public val DEFAULT_HOST_PACKAGES: Set<String> =
            setOf(AddonProtocol.HOST_PACKAGE, AddonProtocol.HOST_DEBUG_PACKAGE)

        /** 在扩展填入 Hime 证书指纹前拒绝所有调用方。 */
        public val DEFAULT: AddonCallerPolicy = AddonCallerPolicy()
    }
}

/** 读签名事实并应用策略；扩展服务基类用它。 */
public object AddonCallers {
    public fun verify(
        context: Context,
        callingUid: Int,
        policy: AddonCallerPolicy,
    ): CallerDecision = policy.evaluate(facts(context, callingUid))

    public fun facts(
        context: Context,
        callingUid: Int,
    ): CallerFacts {
        val packageManager = context.packageManager
        val packages =
            (packageManager.getPackagesForUid(callingUid) ?: emptyArray()).map { packageName ->
                CallerPackageFacts(
                    packageName = packageName,
                    signerSha256 = signerDigests(packageManager, packageName),
                    debuggable = isDebuggable(packageManager, packageName),
                )
            }
        return CallerFacts(uid = callingUid, packages = packages, addonDebuggable = isAddonDebuggable(context))
    }

    /** 一份签名证书的 SHA-256 小写 hex。 */
    public fun sha256Hex(certificate: ByteArray): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(certificate)
            .joinToString("") { byte -> "%02x".format(byte) }

    @Suppress("DEPRECATION")
    private fun signerDigests(
        packageManager: PackageManager,
        packageName: String,
    ): List<String> =
        try {
            // signingInfo 只要 API 28；28 以下走旧 signatures 字段算同样摘要。
            val packageInfo =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                } else {
                    packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                }
            val signatures =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    packageInfo.signingInfo?.apkContentsSigners
                } else {
                    packageInfo.signatures
                }
            signatures?.map { sha256Hex(it.toByteArray()) } ?: emptyList()
        } catch (failure: PackageManager.NameNotFoundException) {
            emptyList()
        } catch (failure: RuntimeException) {
            Log.w(TAG, "cannot read signers of " + packageName, failure)
            emptyList()
        }

    @Suppress("DEPRECATION")
    private fun isDebuggable(
        packageManager: PackageManager,
        packageName: String,
    ): Boolean =
        try {
            val applicationInfo = packageManager.getApplicationInfo(packageName, 0)
            (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        } catch (failure: PackageManager.NameNotFoundException) {
            false
        }

    private fun isAddonDebuggable(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private const val TAG = "HimeAddon"
}
