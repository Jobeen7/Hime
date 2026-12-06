# Rime 拼写代数完整参考

以下行为对应 librime 核心的拼写投影机制；不要据此推定其他发行版本支持相同的运算符或配置。

拼写运算是 Rime 的字符串变换系统：按规则列表顺序处理拼写串。常见用途：

| 配置节点 | 用途 |
|----------|------|
| `speller/algebra` | 定义输入法接受的拼写集合（从音节表推导） |
| `translator/canonicalize` | `script_translator` 查音节时逐个前缀规范化输入；需与已编译 prism 的拼写一致 |
| `translator/preedit_format` | 输入框中显示的文字格式 |
| `translator/comment_format` | 候选注释的格式 |
| `chord_composer/algebra` | 和弦输入的按键到拼写的转换 |
| `chord_composer/output_format` | 和弦输入的输出格式 |
| `chord_composer/prompt_format` | 和弦输入的提示格式 |

---

## 拼写集合与单个字符串的区别

`speller/algebra` 在部署时对 `Script` 拼写集合做运算，才会按运算符决定保留原拼写、增加别名或删除条目。`preedit_format`、`comment_format`、和弦格式及 `canonicalize` 则对单个字符串依序运算；其中 `derive`、`fuzz`、`abbrev` 也只改写这一个字符串，不会同时输出原文与别名。单个字符串的类型或可信度标记不会作为格式化结果输出。

任何一条规则无法解析时，投影加载会清空本次加载的整份规则并返回失败；不能假定只是跳过那一条。

---

## 分隔符

每条规则的格式为 `运算符<分隔符>参数1<分隔符>参数2<分隔符>`，其中分隔符 `<分隔符>` 是**第一个不在小写 ASCII `a`–`z` 内的字符**，且用来切分整条规则。因此下列写法等价：

```yaml
- xform/^([nl])ue$/$1ve/
- xform|^([nl])ue$|$1ve|
- "xform ^([nl])ue$ $1ve "
```

分隔符不能出现在参数中，反斜线也不会为它提供转义；正则或替换字符串需要 `/` 时改用 `|` 等分隔符。末尾的分隔符通常可省略。YAML 里含 `\u`、`\1` 等反斜线时，用单引号或不加引号的字符串，避免被 YAML 双引号转义处理。

---

## 运算符

### `xlit`　逐字替换

把左侧字符集中的每个字符，按位置对应替换为右侧字符集中的字符。左右字符集长度必须相等，支持 UTF-8 字符（含汉字）。

```
xlit/<左侧字符集>/<右侧字符集>/
```

**示例：**

```yaml
# 仓颉：把字母替换为对应的仓颉字根名称
- xlit|abcdefghijklmnopqrstuvwxyz|日月金木水火土竹戈十大中一弓人心手口尸廿山女田難卜符|

# 注音：把按键映射为注音符号
- xlit|1qaz2wsxedcrfv5tgbyhnujm8ik,9ol.0p;/-6347 |ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦˊˇˋ˙ |
```

---

### `xform`　正则替换（不保留原拼写）

用正则表达式匹配并替换，若发生替换则**移除原拼写**，只保留替换结果。用于强制改写拼写。

```
xform/<正则模式>/<替换字符串>/
```

**示例：**

```yaml
# 把 nue/lue 统一为 nve/lve（改写，不保留 nue）
- xform/^([nl])ue$/$1ve/

# preedit_format：还原显示，把 v 改回 ü
- xform/([nl])v/$1ü/

# 去掉声调数字（1–5），只保留音节本体
- xform/[12345]$//

# 大写首字母（搭配 \u，见下文）
- xform/^([a-z])(.*)$/\u$1$2/
```

---

### `erase`　删除

删除完整匹配指定模式的拼写，使它从有效拼写集合中消失。

```
erase/<正则模式>/
```

**示例：**

```yaml
# 删除所有带声调数字的拼写（无调版本必须由其他规则先产生）
- erase/^.*\d$/

# 删除以 v 结尾的拼写（不需要此别名时）
- erase/^.*v$/
```

`erase/^$/` 不会清除空字符串：删除运算对空输入直接跳过；集合投影本身也不会加入运算产生的空拼写。

---

### `derive`　派生（保留原拼写）

用正则表达式产生**额外**的替代拼写，原拼写同时保留。用于容错、异体输入等。

```
derive/<正则模式>/<替换字符串>/
```

**示例：**

```yaml
# 允许 nue 与 nve 互通（两者都能输入）
- derive/^([nl])ve$/$1ue/

# 允许 gui 与 guei 互通
- derive/ui$/uei/

# 允许省略 zh/ch/sh 的 h（模糊音容错）
- derive/^zh/z/
- derive/^ch/c/
- derive/^sh/s/

# 允许 ing 与 in 混淆
- derive/ing$/in/
```

#### 第四参数

按分隔后字段计算（含运算符），`derive` 支持可选的第四栏：`fuzz`、`abbrev` 分别选用对应的派生类型，`correction` 则选用纠错派生：

```yaml
- derive/^([a-z]).+$/$1/correction   # 设 is_correction，并非 abbrev 类型
- derive/^([a-z]).+$/$1/abbrev       # 等同 abbrev/
- derive/^([nl])ve$/$1ue/fuzz        # 等同 fuzz/
```

`correction` 附加 `log(0.01)` 惩罚，并保留原有拼写类型；不会自动标为缩写类型，也不依赖 `enable_correction` 才把这个标记写入 prism。未知的第四栏回退为普通 `derive`。

---

### `fuzz`　模糊派生

与 `derive` 相同（在拼写集合中保留原拼写），但派生拼写被标记为模糊拼写，并附加 `log(0.5) ≈ -0.693` 的可信度惩罚。它并非只能出现在多音节词的中间位置：`script_translator` 的 `strict_spelling` 默认是 `false`，此时模糊拼写也可独立匹配；设为 `true` 时，只排除「单个非标准拼写占满整个输入」的情形，不排除多音节词首或词尾的模糊拼写，也不等于关闭补全。

```
fuzz/<正则模式>/<替换字符串>/
```

**示例：**

```yaml
# 模糊音：z/zh 不分；独立输入的限制另由 strict_spelling 决定
- fuzz/^zh/z/
- fuzz/^ch/c/
- fuzz/^sh/s/

# n/l 不分（模糊）
- fuzz/^n/l/
- fuzz/^l/n/
```

---

### `abbrev`　缩写派生

与 `derive` 相同（在拼写集合中保留原拼写），但产生的派生拼写被标记为缩写，附加 `log(0.5) ≈ -0.693` 的可信度惩罚。音节图有更优拼写路径时可以剔除缩写边；模糊拼写不会同样因正常拼写而被剔除。缩写也受上述 `strict_spelling` 的整段单音节限制，适合声母简拼。

```
abbrev/<正则模式>/<替换字符串>/
```

**示例：**

```yaml
# 声母简拼：只保留首字母
- abbrev/^([a-z]).+$/$1/

# zh/ch/sh 双字母简拼
- abbrev/^([zcs]h).+$/$1/

# 零声母的整音节缩写
- abbrev/^([aeiouv]).+$/$1/
```

---

### `reorder`　按指定键序重排

按给定的 UTF-8 字符顺序，重排每一段完全由这些字符组成的连续片段；不在键序中的字符保持原位，并分隔各片段。默认保留重复字符，第三栏为 `dedup` 时在每个片段内去重。

```yaml
- reorder/zyx/          # xzyaxzy → zyxazyx
- reorder/zyx/dedup/    # xzxyaxzy → zyxazyx
```

这个运算符可以同时用于部署期拼写集合和执行期 `script_translator` 的 `canonicalize`。例如主词库码节含 `xzy`，以下把编译后拼写与执行期查询都规范化为 `zyx`：

```yaml
speller:
  algebra:
    - reorder/zyx/
translator:
  canonicalize:
    - reorder/zyx/
```

`canonicalize` 不是 preedit 格式，也不直接改写 `context.input` 或重新编译 prism。这个版本在一般音节匹配路径逐个输入前缀套用它并精确查询，检查的原始前缀长度最多为 prism 的最长键长（字节）；使用 `dedup` 等会缩短字符串的规则时，不保证超过此上限的原始输入仍可匹配。补全路径仍以原始剩余输入做扩展搜索，不要假定补全也套用相同规范化。

---

## 各运算符行为对照

下表描述拼写集合投影；「正常」指规则不新增特殊标记，既有模糊、缩写或纠错属性仍会随来源组合，可信度惩罚也会累加。

| 运算符 | 保留原拼写 | 新增派生 | 拼写类型标记 | 可信度惩罚 |
|--------|-----------|---------|------------|-----------|
| `xlit` | 否（改写） | 是 | 正常 | 无 |
| `xform` | 否（改写） | 是 | 正常 | 无 |
| `reorder` | 否（改写） | 是 | 正常 | 无 |
| `erase` | 否（删除） | 否 | — | — |
| `derive` | 是 | 是 | 正常 | 无 |
| `fuzz` | 是 | 是 | 模糊拼写 | `log(0.5)` |
| `abbrev` | 是 | 是 | 缩写 | `log(0.5)` |
| `derive/.../correction` | 是 | 是 | 保留类型，另设纠错标记 | `log(0.01)` |

---

## 替换字符串中的 Boost.Regex 特殊序列

`xform`、`derive`、`fuzz`、`abbrev` 的替换字符串使用 Boost.Regex Perl 格式，支持以下特殊序列：

### 反向引用

| 序列 | 说明 |
|------|------|
| `$1`、`$2`…（或 `\1`、`\2`…） | 第 n 个捕获组的匹配内容 |
| `$&` | 整个匹配的字符串 |
| `` $` `` | 匹配之前的字符串（前缀） |
| `$'` | 匹配之后的字符串（后缀） |

### 大小写转换（`\u`、`\l`、`\U`、`\L`、`\E`）

| 序列 | 说明 |
|------|------|
| `\u` | 把**紧接其后的一个字符**转为大写 |
| `\l` | 把**紧接其后的一个字符**转为小写 |
| `\U` | 把其后所有字符转为大写，直到遇到 `\E` 或字符串结尾 |
| `\L` | 把其后所有字符转为小写，直到遇到 `\E` 或字符串结尾 |
| `\E` | 结束 `\U` 或 `\L` 的大小写转换范围 |

**示例：**

```yaml
# \u：首字母大写（用于 preedit_format 显示）
- xform/^([a-z])(.*)$/\u$1$2/
# "pinyin" → "Pinyin"

# \U：全部大写
- xform/^(.*)$/\U$1/
# "abc" → "ABC"

# \L：全部小写
- xform/^(.*)$/\L$1/
# "ABC" → "abc"

# \U...\E：只大写部分字符串
- xform/^([a-z]+)(_[a-z]+)$/\U$1\E$2/
# "foo_bar" → "FOO_bar"

# \u 结合捕获组：声母大写、韵母保持
- xform/^([a-z])([a-z]*)$/\u$1$2/
# "zhong" → "Zhong"
```

---

## 完整示例

### 朙月拼音（luna_pinyin）典型配置

```yaml
speller:
  algebra:
    - erase/^xx$/                     # 删除无效音节
    - abbrev/^([a-z]).+$/$1/          # 声母简拼
    - abbrev/^([zcs]h).+$/$1/         # zh/ch/sh 双字母简拼
    - derive/^([nl])ve$/$1ue/         # nve ↔ nue
    - derive/^([nl])ue$/$1ve/
    - derive/ui$/uei/                 # gui ↔ guei
    - derive/iu$/iou/                 # liu ↔ liou
    - derive/([aeiou])ng$/$1gn/       # 韵尾容错
    - derive/^(.)uai$/$1uia/          # 韵母调换容错
    - derive/^zh/j/                   # zh ↔ j 容错（非标准）

translator:
  preedit_format:
    - xform/([nl])v/$1ü/              # v → ü 显示
    - xform/([nl])ue/$1üe/
    - xform/([jqxy])v/$1u/
```

### 仓颉字根 preedit_format

```yaml
preedit_format:
  - xlit|abcdefghijklmnopqrstuvwxyz|日月金木水火土竹戈十大中一弓人心手口尸廿山女田難卜符|
```

## 核心源码核对点

| 核对项目 | 源码文件／函数 |
|----------|---------------|
| 运算符注册、分隔与规则语义 | `src/rime/algo/calculus.cc`：`Calculus::Parse`、`Derivation::Parse`、`Fuzzing::Apply`、`Abbreviation::Apply`、`Correction::Apply`、`Reorder::Apply`；`src/rime/dict/prism.cc`：`Prism::Build` |
| 集合与单个字符串投影、加载失败 | `src/rime/algo/algebra.cc`：`Projection::Load`、`Projection::Apply`、`Script::Merge`；`src/rime/algo/spelling.cc`：`Compose`、`Update` |
| 规范化、模糊／缩写与补全 | `src/rime/gear/script_translator.cc`：`ScriptTranslator::ScriptTranslator`、`ScriptSyllabifier`；`src/rime/gear/translator_commons.cc`：`TranslatorOptions`；`src/rime/algo/syllabifier.cc`：`BuildSyllableGraph` |
| 基本与重排测试 | `test/calculus_test.cc`：`RimeCalculusTest`；`test/algebra_test.cc`：`RimeAlgebraTest` |
