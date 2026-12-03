/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.jobeen.hime.data.merge

/** 要放进候选栏的一个联系人条目：名字或号码（号码的注释是名字）。 */
data class ContactItem(val text: String, val comment: String, val isName: Boolean)

/**
 * 联系人候选怎么放进候选栏（C07，纯函数，便于单测）。
 *
 * - 名字已经在候选里（引擎也给了同样的字）：不重复插一条，引擎那条留着
 *   （点选它走引擎选词；联系人专用的“只上屏、不学习”只对本文件新插的
 *   联系人条目生效，见 RimeEngine 的 TYPE_CONTACT 分流）。
 * - 不在：插在首选后面（候选栏空时放第一个）；号码紧跟名字。
 *   首选的位置不变，平时打字的手感不变。
 */
internal object ContactCandidates {

    /** 查到的人 → 条目：名字（开着「人名」时）+ 最多两个号码（开着「手机号」时）。 */
    fun items(entries: List<ContactIndex.Entry>, names: Boolean, phones: Boolean): List<ContactItem> {
        val out = ArrayList<ContactItem>()
        for (entry in entries) {
            if (names) out += ContactItem(entry.name, "", isName = true)
            if (phones) entry.phones.take(ContactIndex.MAX_PHONES).forEach { out += ContactItem(it, entry.name, isName = false) }
        }
        return out
    }

    /** 去掉已在候选栏里的条目（按 text 去重，引擎那条留着，不重复插）。 */
    fun dedup(items: List<ContactItem>, existingTexts: List<String>): List<ContactItem> {
        if (items.isEmpty() || existingTexts.isEmpty()) return items
        val existing = existingTexts.toHashSet()
        return items.filter { it.text !in existing }
    }

    /** 联系人条目的插入位置：候选栏空时放第一个，否则放首选后面（下标 1）。 */
    fun insertAt(existingSize: Int): Int = if (existingSize == 0) 0 else 1
}
