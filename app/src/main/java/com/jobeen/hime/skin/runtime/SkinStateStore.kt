// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

/** Skin-owned state set by setSkinState actions, read by conditional faces. */
object SkinStateStore {
    private val values = linkedMapOf<String, String>()

    @Synchronized fun snapshot(): Map<String, String> = values.toMap()

    /** value "key=value" sets; bare "key" toggles between "true" and absent. */
    @Synchronized fun apply(raw: String) {
        val key = raw.substringBefore('=').trim().take(64)
        if (key.isBlank()) return
        if ('=' in raw) {
            val value = raw.substringAfter('=').trim().take(64)
            if (value.isEmpty()) values.remove(key) else values[key] = value
        } else if (values.remove(key) == null) {
            values[key] = "true"
        }
        if (values.size > 64) values.remove(values.keys.first())
    }

    @Synchronized fun clear() = values.clear()
}
