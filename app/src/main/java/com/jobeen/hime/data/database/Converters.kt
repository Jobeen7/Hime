package com.jobeen.hime.data.database

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromIntList(value: List<Int>): String = value.joinToString(",")

    @TypeConverter
    fun toIntList(value: String): List<Int> =
        // 损坏数据（异常备份带入非数字段）不应让整表读取抛
        // NumberFormatException：无法解析的段直接丢弃，其余照常还原；
        // 数量封顶 512，异常长串不整表物化成无界列表。
        if (value.isEmpty()) {
            emptyList()
        } else {
            value.split(",", limit = MAX_INT_LIST + 1)
                .take(MAX_INT_LIST).mapNotNull { it.toIntOrNull() }
        }

    private companion object {
        const val MAX_INT_LIST = 512
    }
}
