# Rime 方案完整参考

以下核心行为以 librime 的公开实现为准；源码路径均相对于 librime 仓库。独立前端与插件的默认值需另行核实。

## 文件命名与位置

自定义方案源文件通常放在**用户数据目录**；核心查找源文件时优先用户目录，再回退至共享数据目录。采用静态词库时，可以由源文件编译，也可以重用兼容的预编译产物：

| 文件 | 命名规则 | 说明 |
|------|----------|------|
| `<schema_id>.schema.yaml` | 方案 ID + `.schema.yaml` | 方案定义文件（必需） |
| `<dict_name>.dict.yaml` | 词库名 + `.dict.yaml` | 从源码编译静态词库时使用；`echo_translator` 等不需要 |

- 建议方案 ID 使用小写字母、数字、下划线；核心没有此字符集的正则校验。方案更新要求 `schema/schema_id` 可读且非空，并据此重新定位方案文件，没有直接比较传入文件的基本名与 ID。
- 保持 `schema/schema_id`、方案文件名及 `schema_list` 中的 ID 一致。保持 `translator/dictionary`、词库文件基本名与头部 `name` 一致；核心不直接校验三者相等，但前者决定要载入的资源，头部 `name` 也决定要收集的词条源文件。方案 ID 与词库名可以不同。
- 启用方案需在实际部署的 `default.yaml` 的 `schema_list` 中添加 `{schema: <schema_id>}`，通常通过 `default.custom.yaml` 的 `patch` 修改。
- 修改后需**重新部署**才能生效。

编译后配置和词库写入暂存目录，部署设置的默认值为 `<用户数据目录>/build`；部署资源优先从该目录载入，再回退至预编译数据目录（默认 `<共享数据目录>/build`）。前端可通过 traits 覆盖这两个位置。

主要产物为 `<schema_id>.schema.yaml`、`<dict_name>.table.bin`、`<dict_name>.reverse.bin`、`<prism_name>.prism.bin`。`translator/prism` 未设定时使用词库名；`packs` 另有各自的 `.table.bin`。这些是产物，持久修改应作用于源文件或 custom 补丁。

---

## schema.yaml 顶层结构

```yaml
schema:          # 方案元数据
  schema_id: ...
  name: ...
  # ...

switches:        # 可切换选项列表
  - ...

engine:          # 引擎组件配置
  processors:
    - ...
  segmentors:
    - ...
  translators:
    - ...
  filters:
    - ...

speller:         # 拼写器设定（音节型与码表型方案都可使用）
  ...

translator:      # 翻译器设定
  ...

punctuator:      # 标点符号映射
  ...

key_binder:      # 按键重绑定
  ...

recognizer:      # 输入模式识别（网址、反查等）
  ...

menu:            # 候选选单设定
  ...
```

---

## schema 元数据

```yaml
schema:
  schema_id: my_schema          # 方案资源 ID；建议使用小写字母、数字、下划线
  name: 我的方案                 # 显示名称（方案选单中显示）
  version: "0.1"                # 版本号（字符串）
  author:
    - 作者名 <email@example.com>
  description: |
    方案说明文字。
  dependencies:                 # 可选，依赖的其他方案（用于反查等）
    - luna_pinyin
```

---

## switches 开关

`switches` 定义可切换的状态选项。二态开关对应一个上下文选项；单选开关则对应一组选项名。开关只有在组件读取相应选项时才产生作用。

```yaml
switches:
  - name: ascii_mode            # 中英文切换，0=中文，1=英文
    reset: 0                    # 引擎初始化或套用方案时重设为 0；不是仅部署时执行
    states: [中文, 西文]

  - name: full_shape            # 全形/半形，0=半形，1=全形
    states: [半形, 全形]

  - name: simplification        # 繁简转换，配合 simplifier 使用
    states: [漢字, 汉字]

  - name: extended_charset      # 配合 charset_filter 或码表的 enable_charset_filter
    states: [通用, 增广]

  - name: ascii_punct           # 标点符号，0=中文标点，1=西文标点
    states: [。，, ．，]
```

`reset` 未设定时，初始化不改写该选项，并不保证跨进程记忆；新上下文中未设定的选项为 false。跨会话恢复由 `default.yaml` 的 `switcher/save_options` 和 `user.yaml` 的 `var/option/<名称>` 配合：核心的方案选单操作只会保存列入 `save_options` 的选项，建立引擎时恢复一次，之后方案的 `reset` 仍可覆盖它。通过按键绑定或接口设定选项不会因此自动写入该保存节点。

`extended_charset: false` 本身不会启用过滤；需有相应过滤器或 `translator/enable_charset_filter: true`。核心过滤的是扩展与兼容汉字区段，不是按词频判定生僻字。

### 单选开关（多选一）

```yaml
switches:
  - options: [trad_general, trad_tw, trad_hk]
    states: [通用繁体, 台湾正体, 香港繁体]
    reset: 0
```

单选开关的 `reset` 是从 0 起算的选项索引；上述例子只定义互斥状态，具体字形转换仍需配置读取各选项的组件。

---

## engine 引擎组件

引擎由四类组件构成，详细说明见 **rime-gears** 技能。

### 拼音类方案（script_translator）典型配置

```yaml
engine:
  processors:
    - ascii_composer     # 中英切换（Caps/Shift）
    - recognizer         # 识别特殊输入模式（网址、反查）
    - key_binder         # 按键重绑定
    - speller            # 接受字母加入输入串
    - punctuator         # 标点符号
    - selector           # 候选选择、翻页
    - navigator          # 光标移动
    - express_editor     # 空白上屏、回车提交原码
  segmentors:
    - ascii_segmentor    # 西文模式把余下输入标为 raw 段
    - matcher            # 配合 recognizer 的模式分段
    - abc_segmentor      # 标准输入段（打上 abc 标签）
    - punct_segmentor    # 标点分段
    - fallback_segmentor # 兜底（打上 raw 标签）
  translators:
    - punct_translator   # 标点翻译
    - script_translator  # 拼音翻译（音节拆分 + 整句）
  filters:
    - simplifier         # 繁简转换（默认读取 simplification 选项）
    - uniquifier         # 去重
```

### 形码类方案（table_translator）典型配置

```yaml
engine:
  processors:
    - ascii_composer
    - recognizer
    - key_binder
    - speller
    - punctuator
    - selector
    - navigator
    - express_editor
  segmentors:
    - ascii_segmentor
    - matcher
    - abc_segmentor
    - punct_segmentor
    - fallback_segmentor
  translators:
    - punct_translator
    - table_translator   # 码表翻译（查表式）
  filters:
    - simplifier
    - uniquifier
```

---

## speller 拼写器

用于拼音、注音及形码方案；形码可按需求设定 `alphabet`、`max_code_length` 与自动选字行为，并非所有形码都必须设定最大码长。

```yaml
speller:
  alphabet: zyxwvutsrqponmlkjihgfedcba   # 参与拼写的字符集
  delimiter: " '"                         # 音节分隔符（空格或撇号）
  algebra:                                # 拼写运算规则（见 rime-spelling-algebra）
    - erase/^xx$/
    - abbrev/^([a-z]).+$/$1/
    - derive/^([nl])ve$/$1ue/
  # 形码常用选项：
  # max_code_length: 4                   # 已满码且候选可自动选定时，下次输入首码字符先确认候选
  # auto_select: true                    # 唯一候选符合码长或模式等条件时自动选定
  # auto_select_pattern: ^[a-z]{4}$      # 与 auto_select 配合，取代唯一候选的码长判断
```

自动选定是否立即上屏还取决于编辑器的自动上屏等行为；`max_code_length` 与 `auto_select` 属于 `speller`，不属于 `translator`。

---

## translator 翻译器

### script_translator（拼音类）

```yaml
translator:
  dictionary: my_dict           # 选用 my_dict.table.bin 等资源；从源码编译时先读 my_dict.dict.yaml
  prism: my_schema              # 默认与 dictionary 同名；共用词库但拼写代数不同时需区分，常用 schema_id
  max_sentences: 1              # 自动组句的候选数上限（此版本限制为 1–100）
  enable_user_dict: true        # 启用用户词库（记录上屏习惯）
  spelling_hints: 5             # 显示原始编码提示的最大码节数（0=不显示）
  preedit_format:               # 输入框显示格式
    - xform/([nl])v/$1ü/
  comment_format:               # 候选注释格式
    - xform/([nl])v/$1ü/
  initial_quality: 1            # 候选优先级偏移
```

此版本的 `script_translator` 不读取 `enable_sentence`；缺少可靠完整词候选等条件下会自动组句。不要用 `enable_sentence: false` 声称可停用其组句，也不能用 `max_sentences: 0` 停用（会被限制为 1）。

### table_translator（形码类）

```yaml
speller:
  max_code_length: 4            # 拼写器的最大码长策略
  auto_select: true             # 拼写器的唯一候选自动选定策略

translator:
  dictionary: my_dict
  enable_sentence: false        # 形码通常不需整句
  enable_encoder: true          # 自动造词
  encode_commit_history: true   # 根据上屏历史造词
  max_phrase_length: 4          # 从上屏历史拼接造词时的字数上限
  enable_charset_filter: true   # extended_charset 为 false 时过滤指定扩展或兼容汉字区段
```

`enable_encoder` 仍需可用的用户词库、主词库反查索引中保存的 `encoder/rules` 及单字编码或构词码；只在方案中开启此选项不会产生编码规则。

### 多翻译器（命名空间）

当方案中有多个翻译器时，非默认翻译器使用自定义命名空间：

```yaml
engine:
  translators:
    - script_translator          # 使用 translator: 节点
    - script_translator@luna     # 使用 luna: 节点（副翻译器）

luna:
  tag: luna                      # 响应 luna 标签的输入段
  dictionary: luna_pinyin
  enable_user_dict: false         # 副翻译器是否学习可独立设定
```

命名空间只选择读取哪个配置节点，并不自动编译该节点的词库。部署编译入口读取主 `translator/dictionary`；副词库需要已有产物，或以 `schema/dependencies` 引入主翻译器使用该词库的方案。

---

## punctuator 标点符号

```yaml
punctuator:
  import_preset: default        # 导入预设标点（default.yaml 中定义）
  half_shape:                   # 覆盖或补充半形标点
    ",": "，"
    ".": "。"
    "?": "？"
    "!": "！"
    "'": {pair: ["'", "'"]}
    '"': {pair: ['“', '”']}
    "/": ["／", "÷"]            # 列表：循环切换
```

---

## key_binder 按键绑定

```yaml
key_binder:
  import_preset: default        # 导入预设绑定
  bindings:
    - {when: has_menu, accept: minus, send: Page_Up}    # - 翻上页
    - {when: has_menu, accept: equal, send: Page_Down}  # = 翻下页
    - {when: always, accept: "Control+period", toggle: ascii_punct}
    - {when: always, accept: "Control+Shift+4", toggle: simplification}
```

`when` 条件：`always`、`composing`（有输入串）、`has_menu`（有候选）、`paging`（已翻页）、`predicting`（显示预测候选）。`import_preset` 的本地 `bindings` 会追加在预设绑定之后；一般补丁直接替换 `key_binder/bindings` 则会替换整份列表。

---

## recognizer 识别器

与 `matcher` 分段器配合，识别特殊输入模式：

```yaml
recognizer:
  import_preset: default
  patterns:
    reverse_lookup: "^`[a-z]*'?$"    # 反查模式：以 ` 开头
    punct: "^/([0-9]0?|[A-Za-z]+)$"  # 符号模式
```

---

## 反查配置

反查可用另一套词库（如拼音）查字，并在候选注释显示目标词库的编码。以下片段需合并进既有方案的相应节点，保留其他必要组件：

```yaml
# 1. 此方案须已安装；部署其主翻译器的词库产物
schema:
  dependencies:
    - luna_pinyin

# 2. recognizer 中定义触发模式
recognizer:
  patterns:
    reverse_lookup: "^`[a-z]*'?$"

# 3. 保留 recognizer 处理器与 matcher 分段器
engine:
  processors:
    - recognizer
  segmentors:
    - matcher

# 4. 专用反查翻译器会附上目标词库的编码
  translators:
    - reverse_lookup_translator

# 5. 配置节点
reverse_lookup:
  tag: reverse_lookup
  prefix: "`"
  suffix: "'"
  tips: 〔反查〕
  dictionary: luna_pinyin         # 输入码所查的词库
  target: translator             # 注释查 translator/dictionary 的反查索引；填命名空间，不是词库名
  preedit_format:
    - xform/([nl])v/$1ü/
  comment_format:
    - xform/^/〔/
    - xform/$/〕/
```

`matcher` 产生 `reverse_lookup` 标签，专用翻译器自行处理 `prefix`／`suffix`；不要求再加入 `affix_segmentor` 或 `reverse_lookup_filter`。`comment_format` 在这里格式化的是目标编码，不是输入词库的拼音。

另一种用法是 `affix_segmentor@lookup`（置于 `matcher` 之后）配合 `script_translator@lookup` 或 `table_translator@lookup`：前后缀分段器分离前后缀，普通翻译器处理中间的码段，再用独立节点的 `reverse_lookup_filter@lookup_codes` 补注释。例如主词库为 `my_table` 时：

```yaml
lookup_codes:
  tags: [lookup]
  dictionary: my_table           # 要显示编码的词库，不是输入用的反查词库
  overwrite_comment: true
```

此过滤器处理具备词组的候选；专用 `reverse_lookup_translator` 产生的是简单候选，不应把这个过滤器当成专用翻译器的必要搭配。

---

## menu 选单

```yaml
menu:
  page_size: 5                         # 每页候选数；未设定或小于 1 时回退为 5
  alternative_select_keys: asdfg      # 选字键按字符位置对应页内索引；建议覆盖每页候选
```

核心不校验选字键字符串长度必须等于 `page_size`；键数不足会缺少相应页内索引的直接选字键。

---

## dict.yaml 格式

### 元数据

```yaml
---
name: my_dict                          # 词库名称，与 translator/dictionary 一致
version: "2024.01.01"
sort: by_weight                        # 排序：original（保持原序）或 by_weight（按权重）
use_preset_vocabulary: true            # 明确启用预设词汇资料；省略时默认 false
# vocabulary: essay                   # 可另指定资料名；设定此字段也会启用预设词汇资料
# columns:                            # 自定义列顺序，默认如下：
#   - text                            #   词条文字
#   - code                            #   编码
#   - weight                          #   权重
# import_tables:                      # 导入其他词库
#   - other_dict
...
```

头部必须含 `name` 与 `version`。默认只有 `text`、`code`、`weight` 三列；若使用构词码，需明确设定 `columns: [text, code, weight, stem]`。`use_preset_vocabulary` 启用且未指定 `vocabulary` 时使用 `essay`，需已安装来源 `essay.txt`。编译器不按文字繁简限制该资料。

`import_tables` 把本词库（由头部 `name` 定位）及直接列出的 `<名称>.dict.yaml` 词条一起收集到主码表，不会递归展开被汇入文件自己的 `import_tables`。因此不要把头部 `name` 与文件名不符仅解释成校验失败。

### 词条格式

词条以 **Tab 分隔**（注意不是空格）：

```
字	zi	1000
词语	ci yu	100
瓩	qian wa
# 这是注释
```

- 拼音类：多音节词各音节间用**空格**分隔（`ci yu`）
- 形码类：编码视作整体，不用空格
- 权重可省略
- 精确的 `# no comment` 行出现后，本文件后续以 `#` 开头的行不再视为注释（不是 `# nocomment`）

### 形码词库的 encoder

```yaml
encoder:
  exclude_patterns:
    - ^x.*$                   # 以 x 开头的单字编码不参与自动造词
  rules:
    - length_equal: 2         # 二字词：取每字前两码
      formula: "AaAbBaBb"
    - length_equal: 3         # 三字词：取前两字首码 + 末字前两码
      formula: "AaBaCaCb"
    - length_in_range: [4, 10] # 四至十字词：取前三字首码 + 末字首码
      formula: "AaBaCaZa"
```

`formula` 每两个字母是一组坐标：大写 `A`–`T` 从首字起算（`A` 是第一字），`U`–`Z` 从尾字倒数（`Z` 是末字，`Y` 是倒数第二字）；小写 `a`–`t` 从编码开头起算，`u`–`z` 倒数（`z` 是末码）。重复 `Aa` 会重复取首字首码，不会自动前进到下一码。越界坐标可被略过，不保证每次都产生公式所列的码数。

例：单字码为 `abc def` 时，`AaAbBaBb` 产生 `abde`；`abc def ghi` 套用 `AaBaCaCb` 产生 `adgh`；`abc def ghi jkl mno` 套用 `AaBaCaZa` 产生 `adgm`。这些公式放在 `.dict.yaml` 的头部；运行时编码器加载从主词库反查索引读取保存的规则。

### packs 与编码来源

方案的 `translator/packs: [extra]` 载入独立 `extra.table.bin`，与词库头部的 `import_tables` 不同。编译包时，词典编译器建立新的词条收集器，只承接主词库的固定音节表，不承接主词库的文字到编码映射或词干。

- 包词条已有完整编码时，不必为此重复放入单字表；但每个空格分隔的码节都必须已在主词库音节表中，否则会以丢弃词条的日志丢弃
- 词条省略编码、需要自动编码时，所需文字的编码或构词码必须在该包自身及其直接 `import_tables` 中可用；主词库的单字表不会自动成为这份映射
- 包不另建自己的 prism 或反查索引；运行时共用主词库的 prism。检查包的逐项编译日志，不能只凭整体部署返回成功判定每个包都成功

---

## 完整示例

下列 `import_preset: default` 示例依赖已安装的 `default.yaml` 具有相应节点；核心不保证独立前端一定附带这些资料。

### 最简方案（echo 翻译器）

验证引擎基本流程，回显拼写器接受的字母输入：

```yaml
schema:
  schema_id: minimal
  name: 最简方案
  version: "0.1"

engine:
  processors:
    - speller
    - selector
    - express_editor
  segmentors:
    - fallback_segmentor
  translators:
    - echo_translator
```

### 拼音方案（script_translator）

```yaml
schema:
  schema_id: my_pinyin
  name: 我的拼音
  version: "0.1"
  author:
    - 作者名

switches:
  - name: ascii_mode
    reset: 0
    states: [中文, 西文]
  - name: full_shape
    states: [半形, 全形]
  - name: simplification
    states: [漢字, 汉字]

engine:
  processors:
    - ascii_composer
    - recognizer
    - key_binder
    - speller
    - punctuator
    - selector
    - navigator
    - express_editor
  segmentors:
    - ascii_segmentor
    - matcher
    - abc_segmentor
    - punct_segmentor
    - fallback_segmentor
  translators:
    - punct_translator
    - script_translator
  filters:
    - simplifier
    - uniquifier

speller:
  alphabet: zyxwvutsrqponmlkjihgfedcba
  delimiter: " '"
  algebra:
    - erase/^xx$/
    - abbrev/^([a-z]).+$/$1/
    - abbrev/^([zcs]h).+$/$1/
    - derive/^([nl])ve$/$1ue/
    - derive/ui$/uei/
    - derive/iu$/iou/

translator:
  dictionary: my_pinyin
  max_sentences: 1
  enable_user_dict: true
  preedit_format:
    - xform/([nl])v/$1ü/
    - xform/([jqxy])v/$1u/

simplifier:
  option_name: simplification

punctuator:
  import_preset: default

key_binder:
  import_preset: default

recognizer:
  import_preset: default

menu:
  page_size: 5
```

对应词库 `my_pinyin.dict.yaml`：

```yaml
---
name: my_pinyin
version: "2024.01.01"
use_preset_vocabulary: true
...
你	ni
我	wo
他	ta
中文	zhong wen
```

### 形码方案（table_translator）

```yaml
schema:
  schema_id: my_table
  name: 我的形码
  version: "0.1"

switches:
  - name: ascii_mode
    reset: 0
    states: [中文, 西文]
  - name: full_shape
    states: [半形, 全形]

engine:
  processors:
    - ascii_composer
    - key_binder
    - speller
    - punctuator
    - selector
    - navigator
    - express_editor
  segmentors:
    - ascii_segmentor
    - abc_segmentor
    - punct_segmentor
    - fallback_segmentor
  translators:
    - punct_translator
    - table_translator
  filters:
    - uniquifier

speller:
  alphabet: zyxwvutsrqponmlkjihgfedcba
  max_code_length: 4
  auto_select: true

translator:
  dictionary: my_table
  enable_sentence: false
  enable_encoder: true
  encode_commit_history: true
  max_phrase_length: 4

punctuator:
  import_preset: default

key_binder:
  import_preset: default

menu:
  page_size: 5
```

---

## 常见错误

| 现象 | 原因 |
|------|------|
| 部署后方案不在列表中 | 检查实际部署的 `default.yaml` 的 `schema_list`、方案文件及解析日志 |
| 候选为空 | 检查词库资源名、源文件与头部、部署产物、拼写规则及分段标签；并非只有名称不符一种原因 |
| 用户 `build/` 中无 `.table.bin` | 先确认实际暂存或预编译目录及是否重用预编译产物，再检查部署日志 |
| YAML 解析错误 | 缩进用了 Tab、冒号后缺少空格、字符串未加引号 |
| 自定义 Lua 不生效 | 先确认已载入相应插件，再按插件检查文件位置、加载方式及 YAML 引用；核心不定义 Lua 的具体规则 |
| 包中词语无法输入 | 区分已有编码的码节是否属于主词库音节表，与省码词条是否缺少包本地编码来源；查逐项编译日志 |

## 核心源码核对点

| 核对项目 | 源码文件／函数 |
|----------|---------------|
| 方案命名与词库来源 | `src/rime/lever/deployment_tasks.cc`：`SchemaUpdate::Run`、`WorkspaceUpdate::Run`；`src/rime/dict/dict_compiler.cc`：`DictCompiler::Compile`、`get_dict_files_from_settings` |
| 产物目录、词库与 prism 命名 | `src/rime/setup.cc`：`SetupDeployer`；`src/rime/service.cc`：`CreateResourceResolver`、`CreateDeployedResourceResolver`；`src/rime/dict/dictionary.cc`：`DictionaryComponent::Create` |
| 开关重设与记忆 | `src/rime/engine.cc`：`ConcreteEngine::InitializeOptions`、`ApplySchema`；`src/rime/switcher.cc`：`RestoreSavedOptions`、`LoadSettings`；`src/rime/gear/switch_translator.cc`：`Switch::Apply`、`RadioGroup::SelectOption` |
| 选项归属与组句 | `src/rime/gear/speller.cc`：`Speller::Speller`、`AutoSelectAtMaxCodeLength`、`AutoSelectUniqueCandidate`；`src/rime/gear/table_translator.cc`：`TableTranslator::TableTranslator`、`Memorize`；`src/rime/gear/script_translator.cc`：`ScriptTranslation::Evaluate`；`src/rime/gear/translator_commons.cc`：`TranslatorOptions::TranslatorOptions` |
| 字符集、选字键与预设导入 | `src/rime/gear/charset_filter.cc`：`is_extended_cjk`；`src/rime/schema.cc`：`Schema::FetchUsefulConfigItems`；`src/rime/gear/selector.cc`：`Selector::ProcessKeyEvent`；`src/rime/config/legacy_preset_config_plugin.cc`：`ReviewLinkOutput` |
| raw 分段与上屏策略 | `src/rime/gear/ascii_segmentor.cc`：`AsciiSegmentor::Proceed`；`src/rime/gear/editor.cc`：`Editor::Editor`、`ExpressEditor::ExpressEditor`；`src/rime/context.cc`：`Context::get_option` |
| 反查与副词库编译 | `src/rime/gear/reverse_lookup_translator.cc`：`Initialize`、`Query`、`ReverseLookupTranslation::Peek`；`src/rime/gear/reverse_lookup_filter.cc`：`Process`；`src/rime/gear/affix_segmentor.cc`：`Proceed`；`src/rime/lever/compile_unit.cc`：`CreateDictionaryCompileUnit` |
| 头部、列定义与注释 | `src/rime/dict/dict_settings.cc`：`LoadDictHeader`、`GetColumnIndex`、`use_preset_vocabulary`、`GetTables`；`src/rime/dict/entry_collector.cc`：`Collect` |
| encoder 与 packs | `src/rime/algo/encoder.cc`：`TableEncoder::ParseFormula`、`Encode`；`src/rime/gear/unity_table_encoder.cc`：`Load`；`src/rime/dict/dict_compiler.cc`：`Compile`、`BuildTable`；`src/rime/dict/entry_collector.cc`：`CreateEntryImpl`、`TranslateWord`；`test/encoder_test.cc`：`RimeEncoderTest.Encode` |
