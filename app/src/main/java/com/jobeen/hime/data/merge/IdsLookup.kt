// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 部件反查 IDS（纯函数，不依赖 Android，不入 Rime 热路径）。
 *
 * 输入约定：以大写 `I` 开头，后接部件序列；部件可以是汉字部件，也可以是
 * 拼音读音（混打），如 `I木木`、`I木口`、`Imu木`。
 * IDS 拆字语义：`⿰木木` = 林，`⿱木口` = 杏；方案卡验收例“`I木口`→林”
 * 为例误，总控已裁决纠正为 `I木木`→林（另 `I木口`→杏作对照）。
 *
 * 数据来源：另下载的 IDS 文本数据文件（见 [IdsDataManager] / [IdsSync]），
 * 不打进 APK；本对象只做解析与查询，不碰文件与网络。
 * 文本格式：上游 IDS 数据（`字<TAB>IDS式`，多变体以制表符/分号分隔，
 * 行内带 `(.,T)` / `{…}` / `[1:]` 等标注；无 IDS 式的行是笔画-only 条目）。
 * 注意：源实现（插件版）I 模式只接受 ASCII 拼音（如 `Ikouhao`），汉字部件
 * 输入是其 O 模式的用法；Hime 没有原生插件，本实现在 `I` 前缀下同时接受
 * 汉字部件与拼音混打（与方案卡一致），`I木木`→林、`I木口`→杏（⿰木木=林、
 * ⿱木口=杏，方案卡“`I木口`→林”为例误）。
 */
object IdsLookup {

    /** 反查触发前缀：大写 I（与拼音输入区分，避免 `i` 开头的正常输入被劫持）。 */
    const val TRIGGER = 'I'

    /** IDS 二元结构算子（左右/上下/包围等，均取 2 个子部件；含 ⿼⿽）。 */
    private val BINARY_OPS = setOf('⿰', '⿱', '⿴', '⿵', '⿶', '⿷', '⿸', '⿹', '⿺', '⿻', '⿼', '⿽')

    /** IDS 三元结构算子（取 3 个子部件）。 */
    private val TERNARY_OPS = setOf('⿲', '⿳')

    /** IDS 一元算子（⿾⿿：重复/镜像修饰，取 1 个子部件，叶部件不变）。 */
    private val UNARY_OPS = setOf('⿾', '⿿')

    /** 全部 IDS 结构算子。 */
    private val ALL_OPS = BINARY_OPS + TERNARY_OPS + UNARY_OPS

    /** 一条 IDS 数据：字 + 其 IDS 拆分式。 */
    data class IdsEntry(val char: String, val ids: String)

    // ---- IDS 结构校验与拆解 ----

    private class Parser(val s: String) {
        var i = 0

        /** 递归下降：返回本节点展开后的叶部件；结构非法返回 null。 */
        fun parseNode(): List<String>? {
            if (i >= s.length) return null
            val c = s[i]
            return when {
                c in UNARY_OPS -> {
                    i++
                    parseNode()
                }
                c in BINARY_OPS -> {
                    i++
                    val l = parseNode() ?: return null
                    val r = parseNode() ?: return null
                    l + r
                }
                c in TERNARY_OPS -> {
                    i++
                    val a = parseNode() ?: return null
                    val b = parseNode() ?: return null
                    val d = parseNode() ?: return null
                    a + b + d
                }
                c == '#' -> {
                    // 笔画组 #(...) 占一个子位：整组当不透明叶部件，
                    // 查询永不命中它（用户不按笔画组查字）。
                    i++
                    if (i < s.length && s[i] == '(') {
                        var depth = 0
                        while (i < s.length) {
                            if (s[i] == '(') depth++
                            if (s[i] == ')') {
                                depth--
                                if (depth == 0) {
                                    i++
                                    break
                                }
                            }
                            i++
                        }
                    }
                    listOf("#")
                }
                else -> {
                    i++
                    listOf(c.toString())
                }
            }
        }
    }

    /** IDS 式是否结构合法（算子元数平衡、无多余尾字符、至少一个叶部件）。 */
    fun validateIds(ids: String): Boolean {
        if (ids.isEmpty()) return false
        val p = Parser(ids)
        val leaves = p.parseNode() ?: return false
        return p.i == ids.length && leaves.isNotEmpty()
    }

    /** IDS 式展开为叶部件（按序）；非法返回 null。 */
    fun decomposeIds(ids: String): List<String>? {
        if (ids.isEmpty()) return null
        val p = Parser(ids)
        val leaves = p.parseNode() ?: return null
        if (p.i != ids.length) return null
        return leaves
    }

    /** 是否 CJK 字符（含部首/笔画区与扩展 B–H 区；不含 IDS 算子本身）。 */
    fun isCjk(text: String): Boolean {
        if (text.isEmpty()) return false
        val cp = text.codePointAt(0)
        return cp in 0x3400..0x9FFF || cp in 0xF900..0xFAFF ||
            cp in 0x20000..0x323AF || cp in 0x2E80..0x2FDF ||
            cp in 0x31C0..0x31EF
    }

    /**
     * 去行内标注：`{…}` 变体标、`[…]` 重复标、`(…)` 注释。`#(...)` 笔画组
     * 除外（留给解析器当一个子位）。括号内含逗号/分号，必须在切词前去掉，
     * 否则会把标注切进 IDS 式（如 `⿱木口(.,H)` 被切成 `⿱木口(.`）。
     */
    fun stripAnnotations(line: String): String {
        var out = line.replace(Regex("\\{[^}]*}"), "")
        out = out.replace(Regex("\\[[^\\]]*]"), "")
        out = out.replace(Regex("(?<!#)\\([^)]*\\)"), "")
        return out
    }

    /**
     * 该行（去标注后）是否含 IDS 结构算子。无算子的行是笔画-only 条目
     * （如 `口 #(-丨𠃍-一z)(.)`），校验时跳过而非判坏。
     */
    fun lineHasIdsOperator(line: String): Boolean {
        val cleaned = stripAnnotations(line.trim())
        return cleaned.any { it in ALL_OPS }
    }

    /**
     * 解析一行 IDS 数据。接受：
     * `林 ⿰木木`、`林\t⿰木木`、`U+6797 林 ⿰木木`、`木 木`（单字自拆），
     * 以及上游文本实况：多变体（取首个，如 `三 ⿱一二 ⿱二一`）、
     * 变体间 `;` 分隔（取首段）、行内标注（先去掉，见 [stripAnnotations]）。
     * `#` 开头为注释行、无 IDS 式的笔画-only 行返回 null；
     * 含算子但结构非法也返回 null（由调用方计入校验失败）。
     */
    fun parseIdsLine(line: String): IdsEntry? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return null
        val cleaned = stripAnnotations(trimmed)
        val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        var charToken: String? = null
        var idsToken: String? = null
        for (t in tokens) {
            if (t.startsWith("U+")) continue
            if (idsToken == null) {
                // 同一空白段内可有多个 `;` 分隔的变体（含 `#(...)` 笔画组变体）：
                // 取首个含结构算子的变体，如 `口` 行的 `⿴〢二`。
                val formula = t.split(";").firstOrNull { seg -> seg.any { it in ALL_OPS } }
                if (formula != null) {
                    idsToken = formula
                    continue
                }
            }
            if (charToken == null &&
                t.codePointCount(0, t.length) == 1 && isCjk(t)
            ) {
                charToken = t
            }
        }
        // 单字行（如 `木 木`）：末 token 是单字部件本身，可作 IDS 式。
        if (idsToken == null && tokens.size >= 2) {
            val last = tokens.last()
            if (last.codePointCount(0, last.length) == 1 && isCjk(last)) idsToken = last
        }
        if (charToken == null || idsToken == null) return null
        if (!validateIds(idsToken)) return null
        return IdsEntry(charToken, idsToken)
    }

    /**
     * 建索引：叶部件序列（按序、全展开）→ 字表。
     * 中间部件按本数据自身的 IDS 式递归展开（如森 ⿱木林 → 木木木），
     * 深度上限 4，防自指/互指循环。
     */
    fun buildIndex(entries: List<IdsEntry>): Map<List<String>, List<String>> {
        val byChar = entries.associate { it.char to it.ids }
        // (IDS 式, 剩余深度) 记忆化：真实数据约 10 万条，朴素递归会反复展开
        // 同一中间部件（如林、木），记忆化后建索引一次完成。
        val memo = HashMap<Pair<String, Int>, List<String>>()
        fun expand(ids: String, depth: Int): List<String> {
            val leaves = decomposeIds(ids) ?: return emptyList()
            if (depth <= 0) return leaves
            val key = ids to depth
            memo[key]?.let { return it }
            val out = mutableListOf<String>()
            for (leaf in leaves) {
                val sub = byChar[leaf]
                if (sub != null && sub != leaf) out += expand(sub, depth - 1) else out += leaf
            }
            memo[key] = out
            return out
        }
        val map = LinkedHashMap<List<String>, MutableList<String>>()
        for (e in entries) {
            val leaves = expand(e.ids, 4)
            if (leaves.isEmpty()) continue
            map.getOrPut(leaves) { mutableListOf() }.add(e.char)
        }
        return map
    }

    // ---- 拼音部件混打 ----

    /**
     * 常用部件读音表（去声调拼音 → 该读音的部件字）。
     * 来源：上游 `pinyin_readings.txt`（pypinyin 0.55.0 读音表，41924 条），
     * 取在真实 IDS 数据里作叶部件出现 ≥100 次的 329 个部件（17 个变体/笔画字
     * 无读音，略过），按读音反向展开为 219 个音节；草稿 60 项已并入并逐项
     * 校对，纠正 3 处：勹是 bao（草稿误作 gou）、一/丨无 heng/shu 读音
     * （见下别名）。键为去声调拼音（ü 写作 v，如女 nv）；值为该读音对应的部件字。
     * Latin 串按读音表键贪心最长切分。
     */
    val COMPONENT_READINGS: Map<String, Set<String>> = mapOf(
        "ai" to setOf("乂", "乃"),
        "an" to setOf("厂", "干", "广"),
        "ba" to setOf("丷", "八", "巴", "犮"),
        "bai" to setOf("白"),
        "ban" to setOf("卑"),
        "bao" to setOf("勹", "包"),
        "bei" to setOf("北", "卑", "貝", "贝"),
        "bi" to setOf("匕", "卑", "必", "比", "鼻"),
        "biao" to setOf("灬", "髟"),
        "bing" to setOf("冫", "并"),
        "bo" to setOf("卜", "白"),
        "bu" to setOf("不", "卜"),
        "cao" to setOf("䒑", "屮", "艹"),
        "cha" to setOf("土"),
        "chang" to setOf("厂", "镸"),
        "che" to setOf("屮", "車", "车"),
        "chen" to setOf("臣", "辰"),
        "chi" to setOf("彳", "赤", "齒"),
        "chong" to setOf("虫", "重"),
        "chou" to setOf("丑"),
        "chu" to setOf("出"),
        "chuan" to setOf("巛"),
        "chuo" to setOf("辶"),
        "ci" to setOf("此"),
        "cong" to setOf("从"),
        "cu" to setOf("且", "卒"),
        "cui" to setOf("卒", "隹"),
        "cun" to setOf("寸"),
        "da" to setOf("大"),
        "dai" to setOf("大", "歹"),
        "dan" to setOf("旦", "石"),
        "dao" to setOf("刀", "刂", "鳥"),
        "dian" to setOf("点"),
        "diao" to setOf("刀", "鳥", "鸟"),
        "die" to setOf("至"),
        "ding" to setOf("丁"),
        "dou" to setOf("斗", "豆"),
        "du" to setOf("土"),
        "duo" to setOf("多"),
        "e" to setOf("歹", "邑", "鬲"),
        "er" to setOf("二", "儿", "而", "耳"),
        "fang" to setOf("匚", "方"),
        "fei" to setOf("非"),
        "fen" to setOf("分"),
        "feng" to setOf("丰", "方", "風"),
        "fou" to setOf("不", "缶"),
        "fu" to setOf("不", "乀", "包", "夫", "弗", "彳", "甫", "阝"),
        "gan" to setOf("干", "甘"),
        "gao" to setOf("告", "高"),
        "ge" to setOf("可", "各", "合", "戈", "革", "鬲"),
        "gen" to setOf("艮"),
        "gong" to setOf("共", "工", "廾", "弓"),
        "gou" to setOf("句"),
        "gu" to setOf("古", "告", "角", "谷", "骨"),
        "gua" to setOf("瓜", "舌"),
        "guan" to setOf("卝", "果"),
        "guang" to setOf("光", "广"),
        "gui" to setOf("圭", "鬼"),
        "gun" to setOf("丨", "𠃌"),
        "guo" to setOf("囗", "果"),
        "han" to setOf("丆", "厂", "甘"),
        "hang" to setOf("行"),
        "he" to setOf("合", "禾"),
        "hei" to setOf("黑"),
        "hen" to setOf("艮"),
        "heng" to setOf("行"),
        "hong" to setOf("共"),
        "hu" to setOf("户", "羽", "虍", "虎"),
        "huang" to setOf("黄"),
        "hui" to setOf("回", "虫", "韋"),
        "huo" to setOf("或", "火", "灬"),
        "ji" to setOf("其", "几", "及", "吉", "己", "革"),
        "jia" to setOf("加", "甲"),
        "jian" to setOf("見"),
        "jiao" to setOf("角"),
        "jin" to setOf("今", "巾", "斤", "金", "钅"),
        "jing" to setOf("氏", "青"),
        "jiong" to setOf("冂"),
        "jiu" to setOf("九", "臼"),
        "ju" to setOf("且", "句", "告", "巨", "足", "車", "车", "𦥑"),
        "juan" to setOf("身"),
        "jue" to setOf("乙", "穴", "角"),
        "kai" to setOf("开"),
        "kan" to setOf("凵"),
        "kao" to setOf("丂"),
        "ke" to setOf("可"),
        "kou" to setOf("口"),
        "ku" to setOf("古"),
        "kuang" to setOf("卝"),
        "kun" to setOf("䖵"),
        "lai" to setOf("來"),
        "lao" to setOf("老"),
        "lei" to setOf("耒"),
        "li" to setOf("力", "立", "里", "鬲"),
        "lian" to setOf("令"),
        "lin" to setOf("林"),
        "ling" to setOf("令"),
        "liu" to setOf("六"),
        "long" to setOf("龍"),
        "lu" to setOf("六", "角", "谷", "鹵", "鹿"),
        "luo" to setOf("果"),
        "lv" to setOf("吕", "鹿"),
        "ma" to setOf("馬", "马", "麻"),
        "mai" to setOf("麥", "麦"),
        "mang" to setOf("龍"),
        "mao" to setOf("毛", "矛"),
        "men" to setOf("門", "门"),
        "meng" to setOf("黽"),
        "mi" to setOf("冖", "幺", "米", "糸"),
        "mian" to setOf("免", "宀", "面", "黽"),
        "min" to setOf("皿", "黽"),
        "ming" to setOf("皿"),
        "mo" to setOf("勿"),
        "mou" to setOf("厶"),
        "mu" to setOf("木", "目"),
        "na" to setOf("内"),
        "nai" to setOf("乃"),
        "ne" to setOf("疒"),
        "nei" to setOf("内"),
        "neng" to setOf("而"),
        "niao" to setOf("鳥", "鸟"),
        "niu" to setOf("牛"),
        "nv" to setOf("女"),
        "pan" to setOf("爿", "片"),
        "pang" to setOf("方"),
        "pao" to setOf("包"),
        "pi" to setOf("卑", "比", "皮"),
        "pian" to setOf("片"),
        "piao" to setOf("髟"),
        "pie" to setOf("丿"),
        "pin" to setOf("匕"),
        "pou" to setOf("𦥑"),
        "pu" to setOf("卜", "攴", "攵", "甫"),
        "qi" to setOf("其", "己", "支", "气", "示"),
        "qian" to setOf("凵", "千", "欠"),
        "qiang" to setOf("爿"),
        "qiao" to setOf("丂"),
        "qie" to setOf("且"),
        "qing" to setOf("青"),
        "qu" to setOf("去", "取", "句", "巨"),
        "quan" to setOf("犬", "犭"),
        "que" to setOf("鳥"),
        "qun" to setOf("夋"),
        "ren" to setOf("人", "亻", "儿"),
        "reng" to setOf("耳"),
        "ri" to setOf("日"),
        "rou" to setOf("肉"),
        "ru" to setOf("入", "女", "月", "肉"),
        "rui" to setOf("内"),
        "se" to setOf("色"),
        "shai" to setOf("色"),
        "shan" to setOf("山", "彡", "髟"),
        "shang" to setOf("上"),
        "shao" to setOf("召", "少"),
        "she" to setOf("舌"),
        "shen" to setOf("身"),
        "sheng" to setOf("生"),
        "shi" to setOf("十", "士", "尸", "是", "氏", "矢", "石", "示", "豕", "食", "飠", "饣"),
        "shou" to setOf("手", "扌"),
        "shu" to setOf("俞", "束", "殳", "鼠"),
        "shui" to setOf("水", "氵"),
        "shun" to setOf("巛"),
        "si" to setOf("丝", "厶", "台", "巳", "糸", "纟", "食"),
        "song" to setOf("吅"),
        "tai" to setOf("台", "大"),
        "tan" to setOf("炎"),
        "ti" to setOf("是"),
        "tian" to setOf("天", "田"),
        "tie" to setOf("占"),
        "tong" to setOf("同", "重"),
        "tou" to setOf("亠"),
        "tu" to setOf("余", "土"),
        "wa" to setOf("瓦"),
        "wan" to setOf("免"),
        "wang" to setOf("亡", "尢", "方", "王", "罒"),
        "wei" to setOf("囗", "尾", "有", "未", "立", "隹", "韋"),
        "wen" to setOf("免", "文"),
        "wu" to setOf("亡", "兀", "勿"),
        "xi" to setOf("夕", "覀"),
        "xia" to setOf("丅", "下"),
        "xian" to setOf("先", "彡", "見"),
        "xiang" to setOf("香"),
        "xiao" to setOf("小", "肖"),
        "xie" to setOf("血", "頁"),
        "xin" to setOf("心", "忄", "辛"),
        "xing" to setOf("行"),
        "xu" to setOf("余"),
        "xuan" to setOf("吅"),
        "xue" to setOf("穴", "血"),
        "ya" to setOf("牙"),
        "yan" to setOf("厂", "广", "炎", "言", "讠"),
        "yang" to setOf("央", "羊"),
        "yao" to setOf("幺", "由"),
        "ye" to setOf("也", "頁", "页"),
        "yi" to setOf("一", "丿", "乂", "乙", "也", "台", "夕", "尾", "巳", "弋", "衣", "衤", "邑", "食"),
        "yin" to setOf("乚", "言", "音", "𠃊"),
        "ying" to setOf("央"),
        "yong" to setOf("用"),
        "you" to setOf("又", "尢", "尤", "有", "由", "酉"),
        "yu" to setOf("丂", "余", "俞", "或", "玉", "王", "羽", "聿", "谷", "雨", "魚", "鱼"),
        "yuan" to setOf("元"),
        "yue" to setOf("月"),
        "yun" to setOf("云"),
        "zhai" to setOf("豸"),
        "zhan" to setOf("占"),
        "zhao" to setOf("兆", "召", "爪", "爫"),
        "zhe" to setOf("者"),
        "zhen" to setOf("真"),
        "zheng" to setOf("丁", "正"),
        "zhi" to setOf("夂", "支", "止", "氏", "示", "至", "豸"),
        "zhong" to setOf("中", "夂", "重"),
        "zhou" to setOf("舟"),
        "zhu" to setOf("丶", "主", "斗", "竹"),
        "zhua" to setOf("爪"),
        "zhui" to setOf("隹"),
        "zi" to setOf("子", "自"),
        "zong" to setOf("从"),
        "zou" to setOf("走"),
        "zu" to setOf("卒", "足"),
    )

    /**
     * 笔画名别名（非字音）：用户按笔画名想部件时用，如横=一、竖=丨、捺=乀、
     * 点=丶、钩=亅。丿的读音本就是 pie，已在主表，不必另补。
     * 注意：5 个音节在主表里另有真读音（heng→行、shu→俞/束/殳/鼠、
     * na→内、dian→点、gou→句），tokenizeQuery 里别名与读音并集合并，
     * 不是谁覆盖谁——Iheng 同时命中行与一。
     */
    val STROKE_NAME_ALIASES: Map<String, Set<String>> = mapOf(
        "heng" to setOf("一"),
        "shu" to setOf("丨"),
        "na" to setOf("乀"),
        "dian" to setOf("丶"),
        "gou" to setOf("亅"),
    )

    /** Latin 串按读音表键贪心最长切分；切不出返回 null。 */
    private fun segmentPinyin(run: String): List<String>? {
        val keys = (COMPONENT_READINGS.keys + STROKE_NAME_ALIASES.keys)
            .sortedByDescending { it.length }
        val out = mutableListOf<String>()
        var i = 0
        while (i < run.length) {
            val match = keys.firstOrNull { run.startsWith(it, i) } ?: return null
            out += match
            i += match.length
        }
        return out
    }

    /**
     * 查询尾（`I` 之后的部分）切为部件 token 序列；每 token 为候选部件字集合。
     * 汉字部件 = 字面 token；Latin 串 = 按读音表切分的拼音 token。
     * 含非法字符或拼音切不出时返回 null。
     */
    fun tokenizeQuery(tail: String): List<Set<String>>? {
        if (tail.isEmpty()) return null
        val out = mutableListOf<Set<String>>()
        var i = 0
        while (i < tail.length) {
            val cp = tail.codePointAt(i)
            val ch = String(Character.toChars(cp))
            when {
                isCjk(ch) -> {
                    out += setOf(ch)
                    i += ch.length
                }
                cp in 'a'.code..'z'.code || cp in 'A'.code..'Z'.code -> {
                    var j = i
                    while (j < tail.length) {
                        val c2 = tail.codePointAt(j)
                        if (c2 in 'a'.code..'z'.code || c2 in 'A'.code..'Z'.code) {
                            j += Character.charCount(c2)
                        } else break
                    }
                    val run = tail.substring(i, j).lowercase()
                    val segs = segmentPinyin(run) ?: return null
                    for (s in segs) {
                        // 别名与读音并集合并：5 个笔画名音节在主表里另有真读音
                        // （如 heng→行、shu→俞/束/殳/鼠），别名是补充不是覆盖；
                        // 若只取主表，Iheng 永远找不到一，别名就死了。
                        val fromReadings = COMPONENT_READINGS[s]
                        val fromAlias = STROKE_NAME_ALIASES[s]
                        val merged = when {
                            fromReadings != null && fromAlias != null -> fromReadings + fromAlias
                            fromReadings != null -> fromReadings
                            fromAlias != null -> fromAlias
                            else -> return null
                        }
                        out += merged
                    }
                    i = j
                }
                else -> return null
            }
        }
        return out
    }

    // ---- 查询 ----

    /** 是否反查查询：`I` 开头且至少带一个部件字符。 */
    fun isIdsQuery(code: String): Boolean = code.length >= 2 && code[0] == TRIGGER

    private fun cartesian(tokens: List<Set<String>>, cap: Int): List<List<String>> {
        var acc = listOf(emptyList<String>())
        for (set in tokens) {
            val next = mutableListOf<List<String>>()
            for (prefix in acc) {
                for (c in set) {
                    next += prefix + c
                    if (next.size >= cap) return next
                }
            }
            acc = next
        }
        return acc
    }

    private fun containsOrdered(leaves: List<String>, combo: List<String>): Boolean {
        var j = 0
        for (leaf in leaves) {
            if (j < combo.size && leaf == combo[j]) j++
        }
        return j == combo.size
    }

    /**
     * 反查：先精确匹配叶部件序列（按序全等）；无精确命中时退到按序包含
     * （部件可多不可少），至多 20 条。非反查输入、解析失败返回空表——
     * 绝不把错误当候选。
     */
    fun lookup(code: String, index: Map<List<String>, List<String>>): List<String> {
        if (!isIdsQuery(code)) return emptyList()
        val tokens = tokenizeQuery(code.substring(1)) ?: return emptyList()
        if (tokens.isEmpty() || tokens.size > 8) return emptyList()
        val combos = cartesian(tokens, 128)
        val exact = LinkedHashSet<String>()
        for (combo in combos) {
            index[combo]?.let { exact += it }
        }
        if (exact.isNotEmpty()) return exact.toList()
        val out = LinkedHashSet<String>()
        for (combo in combos) {
            for ((leaves, chars) in index) {
                if (containsOrdered(leaves, combo)) out += chars
                if (out.size >= 20) return out.toList()
            }
        }
        return out.toList()
    }
}
