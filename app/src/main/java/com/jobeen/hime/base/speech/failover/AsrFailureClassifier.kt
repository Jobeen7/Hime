// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.failover

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * 失败切换动作（纯决策输出，不含任何执行）：
 * - [ImmediateFailover]：本引擎已终结，立即按策略切下一跳；
 * - [WaitForTimeout]：失败原因含糊（一次 socket 超时可能是瞬时
 *   抖动、引擎仍可能回终稿），先不等切换，等响应看门狗的截止
 *   时刻再定——截止到了仍无终稿才切，避免抖动一次就换引擎。
 */
enum class AsrFailureAction {
    ImmediateFailover,
    WaitForTimeout,
}

/**
 * 主引擎失败分类器（纯函数，无 Android 依赖，可单测）。
 *
 * 两路输入，同一张表：
 * - 原因码（[AsrFailureKind]）：都是已定性的终结态——TIMEOUT
 *   表示看门狗已经等到了截止时刻、没什么可再等的；NETWORK 表示
 *   云端全不可达；ENGINE_ERROR／BUDGET 表示本引擎已终结——一律
 *   立即切换。
 * - 原始异常：只有 [SocketTimeoutException] 是含糊的（瞬时抖动
 *   还是引擎已死分不清），等截止；[UnknownHostException]／
 *   [ConnectException]／[SSLException] 都是连接层死因，立即切换；
 *   其余异常同样立即切换（不把未知失败误判成“再等等”）。
 *
 * 生产接线：原因码一路是活线——响应看门狗触发时按
 * [AsrFailureKind.TIMEOUT] 分类后切下一跳；异常一路是进气口，
 * 宿主的失败回调目前不带原因（只报失败不报异常），故暂无生产
 * 调用方，由单测覆盖、供带原因的调用方直接用。
 */
object AsrFailureClassifier {

    fun classify(kind: AsrFailureKind): AsrFailureAction = when (kind) {
        AsrFailureKind.TIMEOUT,
        AsrFailureKind.NETWORK,
        AsrFailureKind.ENGINE_ERROR,
        AsrFailureKind.BUDGET -> AsrFailureAction.ImmediateFailover
    }

    fun classify(error: Throwable): AsrFailureAction = when (error) {
        is SocketTimeoutException -> AsrFailureAction.WaitForTimeout
        is UnknownHostException,
        is ConnectException,
        is SSLException -> AsrFailureAction.ImmediateFailover
        else -> AsrFailureAction.ImmediateFailover
    }
}
