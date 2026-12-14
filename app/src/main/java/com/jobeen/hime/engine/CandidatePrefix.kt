// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine

import com.jobeen.hime.data.SymbolShortcode
import com.jobeen.hime.data.manager.RareCharPolicy
import com.jobeen.hime.data.merge.ContactCandidates
import com.jobeen.hime.data.merge.ContactIndex
import com.jobeen.hime.data.merge.ContactItem
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.PoetryLookup
import com.jobeen.hime.data.merge.PoetryStore
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.engine.data.EngineMessage.Candidate
import com.jobeen.hime.engine.data.UserSegmentSymbol
import com.jobeen.hime.input.calculator.CalculatorExpression

/**
 * D8：候选前缀注入（自 RimeEngine 抽出，行为不变）——
 * 候选栏首部各路前缀候选的纯构造：计算器／诗词／联系人／
 * 生僻字补字帧／native 分页帧。门控与插入位置由调用方 [RimeEngine]
 * 在 restoreCandidates 里判定，本文件只做查询与成帧本身。
 */

/**
 * F15 计算器候选的纯函数本体（restoreCandidates 的可测部分）：
 * 全部音节原始输入拼接（缺时回落组字串）为四则表达式且可求值时返回两个候选：
 * 候选 1 text=结果、comment=表达式；候选 2 text=算式=结果、comment 为空；
 * type/index 见 [Candidate]；非算式、除零或超长返回空列表（普通组字零影响）。
 */
internal fun calculatorPrefixCandidates(rawInput: String, preedit: String): List<Candidate> {
    // P2-3：多音节算式的原始输入在分段处可带用户分词符 '（如 "12'+34"），
    // 算式本身不含该字符，求值前去掉（与 ContactIndex.digitsOf 跳过 ' 同口径）。
    val input = rawInput.ifBlank { preedit }.filterNot { it == UserSegmentSymbol }
    val result = CalculatorExpression.resolveCandidate(input) ?: return emptyList()
    val expression = input.trim()
    return listOf(
        Candidate(
            index = Candidate.CALCULATOR_INDEX_BASE,
            text = result,
            comment = expression,
            type = Candidate.TYPE_CALCULATOR,
        ),
        Candidate(
            index = Candidate.CALCULATOR_INDEX_BASE + 1,
            text = "$expression=$result",
            comment = "",
            type = Candidate.TYPE_CALCULATOR,
        ),
    )
}

/**
 * 点选计算器候选前、删已上屏算式用的算式文本：候选 1 取 comment（即算式）；
 * 候选 2 的 comment 为空（算式已在 text 的末个 `=` 之前），从 text 取；
 * 都取不到返回空串（调用方不删，只上屏候选文本）。取末个 `=` 是因算式
 * 本身可带末尾 `=` 或比较运算符（如 "3×5="、"3=3"），结果恒不含 `=`。
 */
internal fun calculatorExpressionToDelete(candidate: Candidate): String =
    candidate.comment.ifEmpty { candidate.text.substringBeforeLast('=', "") }

/**
 * F15 计算器直送提交后补线的纯函数本体（calculatorCandidateAfterCommit
 * 的可测部分）：已上屏算式 [resolved] 求值后返回两个候选：候选 1 text=结果、
 * comment=算式；候选 2 text=算式=结果、comment 为空；两个候选的
 * committedLength 都等于算式长度（点选任一候选都先删掉已上屏的算式，
 * 再上屏该候选的 text）。
 */
internal fun calculatorCommittedCandidates(
    resolved: CalculatorExpression.CommittedCalculator,
): List<Candidate> {
    return listOf(
        Candidate(
            index = Candidate.CALCULATOR_INDEX_BASE,
            text = resolved.result,
            comment = resolved.expression,
            type = Candidate.TYPE_CALCULATOR,
            committedLength = resolved.expression.length,
        ),
        Candidate(
            index = Candidate.CALCULATOR_INDEX_BASE + 1,
            text = "${resolved.expression}=${resolved.result}",
            comment = "",
            type = Candidate.TYPE_CALCULATOR,
            committedLength = resolved.expression.length,
        ),
    )
}

/**
 * 符号短码候选（§3.1-16，纯函数）：原始输入以 `/` 起首且其后为完整
 * 短码时返回单条候选，text=符号、comment=`/码`、type=
 * [Candidate.TYPE_SYMBOL_SHORTCODE]；序号自
 * [Candidate.SYMBOL_SHORTCODE_INDEX_BASE] 起排，与 Rime 序号永不相撞。
 * 未知短码／空码／码后带杂字符返回空表，普通组字零影响。
 */
internal fun symbolShortcodePrefixCandidates(rawInput: String, preedit: String): List<Candidate> {
    val input = rawInput.ifBlank { preedit }
    val hit = SymbolShortcode.resolveInput(input) ?: return emptyList()
    return listOf(
        Candidate(
            index = Candidate.SYMBOL_SHORTCODE_INDEX_BASE,
            text = hit.symbol,
            comment = "/${hit.code}",
            type = Candidate.TYPE_SYMBOL_SHORTCODE,
        )
    )
}

/**
 * 诗词提示候选（E03，纯函数）：对一批 Rime 候选文本查词包（诗名或一句
 * 调出整首），返回整首候选。text=整首正文、comment=包标题（展示用，
 * 如“唐诗1000首”）、type=[Candidate.TYPE_POETRY]；序号自
 * [Candidate.POETRY_INDEX_BASE] 起排，与 Rime 序号永不相撞。
 * 门控（[MergeFeatureGate.Feature.POETRY_PROMPTS]）与词包加载由调用方
 * [RimeEngine] 在 restoreCandidates 里判定，本函数只做查询本身。
 * 无命中／空输入返回空表。
 */
internal fun poetryPrefixCandidates(
    candidateTexts: List<String>,
    lookup: (String) -> List<PoetryStore.Hit>,
    maxResults: Int = 3,
    minTitleLen: Int = 2,
    minSegLen: Int = 4,
): List<Candidate> {
    if (candidateTexts.isEmpty()) return emptyList()
    val hits = PoetryLookup.query(candidateTexts, lookup, maxResults, minTitleLen, minSegLen)
    return hits.mapIndexed { position, hit ->
        Candidate(
            index = Candidate.POETRY_INDEX_BASE + position,
            text = hit.text,
            comment = hit.packTitle,
            type = Candidate.TYPE_POETRY,
        )
    }
}

/**
 * 联系人联想候选（C07，纯函数）：内存索引已给的人名／号码条目，去掉
 * 已在候选栏里的（引擎那条留着，不重复插），转成候选；序号自
 * [Candidate.CONTACT_INDEX_BASE] 起排，与 Rime 序号永不相撞。
 * 门控（[MergeFeatureGate.Feature.CONTACTS_SUGGEST]）、密码框与
 * 不做个性化学习的输入框由调用方 [RimeEngine] 在 restoreCandidates
 * 里判定，本函数只做条目到候选的转换；插入位置（首选后面）由调用方
 * 的 withContactsInsert 按 [ContactCandidates.insertAt] 执行。
 */
internal fun contactPrefixCandidates(
    code: String,
    rawInput: String,
    items: List<ContactItem>,
    existingTexts: List<String>,
): List<Candidate> {
    if (items.isEmpty()) return emptyList()
    if (ContactIndex.lettersOf(code) == null && ContactIndex.digitsOf(rawInput) == null &&
        ContactIndex.digitsOf(code) == null
    ) return emptyList()
    val kept = ContactCandidates.dedup(items, existingTexts)
    if (kept.isEmpty()) return emptyList()
    return kept.mapIndexed { position, item ->
        Candidate(
            index = Candidate.CONTACT_INDEX_BASE + position,
            text = item.text,
            comment = item.comment,
            type = Candidate.TYPE_CONTACT,
        )
    }
}

/**
 * 生僻字补字帧（纯函数，RimeEngine.supplementedCandidates 的可测本体）：
 * 未补时返回 null（调用方原样发出旧帧）；补字时新帧沿用入帧的页号／
 * 末页——旧实现在此处硬编码页号 0、末页 false，翻页后的补字帧会把
 * 面板打回首屏、末页判定也丢了（1.8）。
 */
internal fun supplementedCandidateFrame(
    list: List<EngineMessage.Candidate>,
    highlighted: Int,
    total: Int,
    spellings: List<String>,
    firstRawInput: String,
    page: Int,
    isLastPage: Boolean,
    isDeleted: (String) -> Boolean,
): EngineMessage.Candidates? {
    val outcome = RareCharPolicy.applySupplement(
        list,
        spellings,
        firstRawInput,
        enabled = true,
        isDeleted = isDeleted,
    )
    if (outcome.insertedAt < 0) return null
    return EngineMessage.Candidates(
        outcome.list,
        RareCharPolicy.remapHighlight(highlighted, outcome),
        page,
        total = RareCharPolicy.adjustedTotal(total, outcome),
        isLastPage = isLastPage,
    )
}

/**
 * B-P-1/P-2：native 分页帧定帧（纯函数，可单测）。
 *
 * - 末页：总数确切时 `(pageNo+1)×pageSize >= total`；总数未知
 *   （total==-1，bulk 取满）时本页条数未满 bulk 上限即末页。
 * - 下标：bulk 窗口自当前 native 页起，窗口内下标＋页内偏移
 *   （pageNo×pageSize）才是全局下标（选词按全局下标定位，见
 *   Selection）；第 0 页偏移为 0。
 * @return Triple(定帧后列表, 页号, 是否末页)
 */
internal fun frameNativeCandidatePage(
    candidates: List<Candidate>,
    total: Int,
    pageSize: Int,
    pageNo: Int,
    bulkLimit: Int,
): Triple<List<Candidate>, Int, Boolean> {
    val isLast = when {
        total >= 0 && pageSize > 0 -> (pageNo + 1) * pageSize >= total
        total < 0 -> candidates.size < bulkLimit
        else -> false
    }
    val offset = pageNo * pageSize
    val framed = if (offset > 0) {
        candidates.map { it.copy(index = it.index + offset) }
    } else {
        candidates
    }
    return Triple(framed, pageNo, isLast)
}
