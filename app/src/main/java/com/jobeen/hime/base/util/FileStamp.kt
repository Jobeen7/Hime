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

    /** 截图文件名时间戳格式：`yyyyMMdd_HHmmss`（下划线分隔，KbScreenshot 沿用旧文件名）。 */
    const val UNDERSCORE_STAMP_PATTERN = "yyyyMMdd_HHmmss"

    /** 导出文件名分钟戳格式：`yyyyMMdd-HHmm`（备份/T9 导出/规则导出共用）。 */
    const val EXPORT_PATTERN = "yyyyMMdd-HHmm"

    /** 界面展示用日期时间格式：`yyyy-MM-dd HH:mm`（各屏时间文案共用）。 */
    const val DISPLAY_PATTERN = "yyyy-MM-dd HH:mm"

    /** 界面/脚本用秒级日期时间格式：`yyyy-MM-dd HH:mm:ss`。 */
    const val DISPLAY_SECONDS_PATTERN = "yyyy-MM-dd HH:mm:ss"

    /** 日戳，如 `20261205`。 */
    fun dayStamp(timeMs: Long): String =
        SimpleDateFormat(DAY_PATTERN, Locale.US).format(Date(timeMs))

    /** 时间戳，如 `20261205-153045`。 */
    fun stamp(timeMs: Long): String =
        SimpleDateFormat(STAMP_PATTERN, Locale.US).format(Date(timeMs))

    /** 下划线时间戳，如 `20261205_153045`（截图文件名沿用）。 */
    fun stampUnderscore(timeMs: Long): String =
        SimpleDateFormat(UNDERSCORE_STAMP_PATTERN, Locale.US).format(Date(timeMs))

    /** 导出分钟戳，如 `20261205-1530`。 */
    fun exportStamp(timeMs: Long): String =
        SimpleDateFormat(EXPORT_PATTERN, Locale.US).format(Date(timeMs))

    /** 展示用日期时间，如 `2026-12-05 15:30`（默认系统区域）。 */
    fun formatDisplay(timeMs: Long, locale: Locale = Locale.getDefault()): String =
        SimpleDateFormat(DISPLAY_PATTERN, locale).format(Date(timeMs))

    /** 秒级展示用日期时间，如 `2026-12-05 15:30:45`（默认系统区域）。 */
    fun formatDisplaySeconds(timeMs: Long, locale: Locale = Locale.getDefault()): String =
        SimpleDateFormat(DISPLAY_SECONDS_PATTERN, locale).format(Date(timeMs))
}
