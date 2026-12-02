// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.aidl

import android.os.Parcel
import android.os.Parcelable

/**
 * 外部语音会话配置（AIDL Parcelable，见 SpeechConfig.aidl）。
 * 字段与 来源仓-F 对外接口同形（只取机制，不取名字）：新增字段保持
 * 可空并给合理默认。vendorId 为空按本机离线识别；"mock" 为联通
 * 测试（不录音、不碰引擎，直接回固定文本）；其它云端 id 暂不
 * 支持（startSession 时 onError 501 诚实拒绝，不静默换引擎）。
 */
data class SpeechConfig(
    val vendorId: String? = null,
    val streamingPreferred: Boolean = true,
    val punctuationEnabled: Boolean? = null,
    val autoStopOnSilence: Boolean? = null,
    /** 调用方自定义标记，只用于排障，不回传、不入库。 */
    val sessionTag: String? = null,
) : Parcelable {
    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeString(vendorId)
        dest.writeInt(if (streamingPreferred) 1 else 0)
        writeNullableBoolean(dest, punctuationEnabled)
        writeNullableBoolean(dest, autoStopOnSilence)
        dest.writeString(sessionTag)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<SpeechConfig> {
        override fun createFromParcel(p: Parcel): SpeechConfig {
            val vendor = p.readString()
            val streaming = p.readInt() != 0
            val punct = readNullableBoolean(p)
            val autoSil = readNullableBoolean(p)
            val tag = p.readString()
            return SpeechConfig(vendor, streaming, punct, autoSil, tag)
        }

        override fun newArray(size: Int): Array<SpeechConfig?> = arrayOfNulls(size)

        private fun writeNullableBoolean(dest: Parcel, v: Boolean?) {
            when (v) {
                null -> dest.writeInt(-1)
                true -> dest.writeInt(1)
                false -> dest.writeInt(0)
            }
        }

        private fun readNullableBoolean(p: Parcel): Boolean? = when (val v = p.readInt()) {
            -1 -> null
            0 -> false
            else -> true
        }
    }
}
