/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Host adaptation: source read config through native peer; Hime host
 * serves the same surface from the schema registry fed by the IME
 * window (switches/alphabet), no native peer.
 */
package com.jobeen.hime.mieskin.hostcore

import com.jobeen.hime.mieskin.host.SkinHost

class RimeConfig private constructor(
    private val configId: String,
) : AutoCloseable {

    fun getInt(key: String): Int? = SkinHost.configInt(configId, key)

    fun getString(key: String): String? = SkinHost.configString(configId, key)

    fun <E : Any> getList(key: String, getAction: RimeConfig.(String) -> E?): List<E> {
        val count = SkinHost.configListSize(configId, key)
        val values = ArrayList<E>(count)
        for (i in 0 until count) {
            val value = getAction(this, "$key/@$i") ?: continue
            values.add(value)
        }
        return values
    }

    fun setBool(key: String, value: Boolean) = SkinHost.configSetBool(configId, key, value)

    override fun close() = Unit

    companion object {
        fun openConfig(configId: String): RimeConfig = RimeConfig(configId)
        fun openUserConfig(configId: String): RimeConfig = RimeConfig(configId)
        fun openSchema(schemaId: String): RimeConfig = RimeConfig(schemaId)
    }
}
