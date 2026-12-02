// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import com.jobeen.hime.aidl.SpeechConfig

/**
 * D05 外部语音输入接口的纯逻辑契约：状态、错误码、供应商解析。
 * 无 Android 依赖，可单测。 wire 顺序与 来源仓-F 对外接口同形（只取
 * 机制，不取名字），Hime 描述符与包名均为自家。
 */
object ExternalSpeechContract {

    /** 会话状态（经 ISpeechCallback.onState 回传）。 */
    object SessionState {
        const val IDLE = 0
        const val RECORDING = 1
        const val PROCESSING = 2
        const val ERROR = 3
    }

    /** onError 的 code（HTTP 风格，只作原因码，不带识别文本）。 */
    object ErrorCode {
        /** 功能未开启（设置页外部语音开关关闭）。 */
        const val FEATURE_DISABLED = 403

        /** Hime 未获录音权限。 */
        const val PERMISSION_DENIED = 401

        /** PCM 推流格式错误（须 16kHz 单声道 PCM16LE）。 */
        const val PCM_FORMAT = 400

        /** 引擎失败（启动／绑定／解码失败等）。 */
        const val ENGINE_FAILED = 500

        /** 不支持的供应商（云端 id 暂不支持，不静默换引擎）。 */
        const val UNSUPPORTED_VENDOR = 501

        /** 引擎启动超时（:speech 进程 12 秒未就绪）。 */
        const val TIMEOUT = 408
    }

    /** startSession / startPcmSession 的负数返回值。 */
    object StartError {
        /** 已有外部会话在录（不排队、不抢占）。 */
        const val BUSY = -2

        /** 功能未开启或引擎准备失败。 */
        const val DISABLED_OR_PREPARE = -3

        /** 无录音权限。 */
        const val NO_PERMISSION = -4

        /** 不支持的供应商。 */
        const val UNSUPPORTED_VENDOR = -5
    }

    /** 联通测试供应商 id：不录音、不碰引擎，直接回固定文本。 */
    const val MOCK_VENDOR_ID = "mock"

    /** 本机离线识别供应商 id（显式指定时用；为空同义）。 */
    const val LOCAL_VENDOR_ID = "local"

    /** 联通测试的中间结果（只作连通证明，不含任何输入内容）。 */
    const val MOCK_PARTIAL_TEXT = "联通测试中……"

    /** 联通测试的最终结果（固定文本，不含任何输入内容）。 */
    const val MOCK_FINAL_TEXT = "外部语音接口联通成功"

    /** 供应商解析结果。 */
    sealed interface VendorResolution {
        /** 联通测试：走 mock 引擎。 */
        data object Mock : VendorResolution

        /** 本机离线识别：走 :speech 进程引擎。 */
        data object Local : VendorResolution

        /** 不支持：云端 id 暂不支持，诚实拒绝。 */
        data class Unsupported(val vendorId: String) : VendorResolution
    }

    /**
     * 解析调用方指定的供应商：空／local → 本机离线；mock → 联通
     * 测试；其余一律不支持（云端供应商需插件与密钥，不在本接口
     * 暴露，不静默 fallback 到离线，避免调用方误以为走了云端）。
     */
    fun resolveVendor(config: SpeechConfig?): VendorResolution {
        val id = config?.vendorId?.trim().orEmpty()
        return when {
            id.isEmpty() || id.equals(LOCAL_VENDOR_ID, ignoreCase = true) -> VendorResolution.Local
            id.equals(MOCK_VENDOR_ID, ignoreCase = true) -> VendorResolution.Mock
            else -> VendorResolution.Unsupported(id)
        }
    }
}
