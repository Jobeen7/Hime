package com.jobeen.hime.engine.data

/**
 * 九键左栏一个可点拼音：[pinYin] 是点选时向引擎送的主读音拼写
 * （t9SetPinyin 只收主读音）；[label] 是栏内显示文本，默认就是
 * [pinYin]，双读音合并项才带别名（如 shu/su，见 §3.1-18）。
 */
data class CandidatePinYin(
    val pinYin: String,
    val raw: String,
    val position: Int,
    val label: String = pinYin,
) {}