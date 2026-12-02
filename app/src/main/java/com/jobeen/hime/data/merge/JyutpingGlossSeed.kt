// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * F04 粤语释义种子词表：常用粤语词 → 粤拼 · 英文释义。
 *
 * 这是 Hime 自有的种子数据（非常用粤语词的标准粤拼与英文释义），只为让
 * “释义可查”真实可用而内置，不冒充完整词典；完整词表待后续以下载包
 * 形式接入，届时本种子表被完整表取代。格式与 [GlossTable] 一致
 * （`词\t释义`，`~` 不可靠单字、`+` 预翻短语——本表暂未使用前缀）。
 */
object JyutpingGlossSeed {
    val TSV: String = """
        # 粤语释义种子词表（词	粤拼 · 英文）
        你好	nei5 hou2 · hello
        唔该	m4 goi1 · thank you; excuse me
        多谢	do1 ze6 · thank you
        唔该晒	m4 goi1 saai3 · thank you very much
        对唔住	deoi3 m4 zyu6 · sorry
        食饭	sik6 faan6 · eat a meal
        饮茶	jam2 caa4 · drink tea; yum cha
        早晨	zou2 san4 · good morning
        晚安	maan5 on1 · good night
        朋友	pang4 jau5 · friend
        屋企	uk1 kei2 · home
        返工	faan1 gung1 · go to work
        放工	fong3 gung1 · get off work
        返屋企	faan1 uk1 kei2 · go home
        靓仔	leng3 zai2 · handsome guy
        靓女	leng3 neoi2 · pretty girl
        听日	ting1 jat6 · tomorrow
        今日	gam1 jat6 · today
        寻日	cam4 jat6 · yesterday
        行街	haang4 gaai1 · go shopping; stroll
        睇戏	tai2 hei3 · watch a movie
        识	sik1 · know; recognize
        唔识	m4 sik1 · don't know
        边度	bin1 dou6 · where
        几多钱	gei2 do1 cin2 · how much does it cost
        系	hai6 · be; yes
        唔系	m4 hai6 · no; is not
        冇问题	mou5 man6 tai4 · no problem
        快啲	faai3 di1 · hurry up
        慢慢	maan6 maan6 · slowly
        好耐	hou2 noi6 · a long time
    """.trimIndent()

    /** 种子查表（解析一次后复用；解析失败时返回空表、不抛）。 */
    val table: GlossTable by lazy {
        runCatching { GlossTable.fromTsv(TSV) }.getOrElse { GlossTable.fromTsv("") }
    }

    fun lookup(term: String): Gloss? = table.lookup(term)
}
