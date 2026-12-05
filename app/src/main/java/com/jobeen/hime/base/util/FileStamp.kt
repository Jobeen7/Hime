// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件名时间戳（各处原来手写 `"yyyyMMdd-HHmmss"` / `"yyyyMMdd"`，
 * 格式串一改多处漏改；口径只此一处）。
 *
 * 每次调用新建 [SimpleDateFormat]（它不是线程安全的，不共用实例）。
 */
object FileStamp {

    /** 文件名日戳格式：`yyyyMMdd`。 */
    const val DAY_PATTERN = "yyyyMMdd"

    /** 文件名时间戳格式：`yyyyMMdd-HHmmss`。 */
    const val STAMP_PATTERN = "yyyyMMdd-HHmmss"

    /** 日戳，如 `20261205`。 */
    fun dayStamp(timeMs: Long): String =
        SimpleDateFormat(DAY_PATTERN, Locale.US).format(Date(timeMs))

    /** 时间戳，如 `20261205-153045`。 */
    fun stamp(timeMs: Long): String =
        SimpleDateFormat(STAMP_PATTERN, Locale.US).format(Date(timeMs))
}
