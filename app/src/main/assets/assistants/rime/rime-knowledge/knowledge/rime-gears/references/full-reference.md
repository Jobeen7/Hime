# Rime 引擎组件完整参考

本文内置组件行为以 librime 的公开实现为准；默认值指程序内置值，部署后的方案、`default` 或预设可以改写。本文不据此推定上游最低发行版本。Lua 引用语法另以本地 Lua 插件为准，不代表其他插件版本。

Rime 引擎的各类组件在 `schema.yaml` 中以列表方式配置：

```yaml
engine:
  processors:
    - ascii_composer
    - speller
    # ...
  segmentors:
    - ascii_segmentor
    - abc_segmentor
    # ...
  translators:
    - table_translator
    # ...
  filters:
    - simplifier
    # ...
```

---

## 组件名称、命名空间与候选流程

`component@namespace` 在第一个 `@` 处分开：前者是注册类别，后者是传给实例的配置命名空间，不是另一个类。是否使用它由组件决定；例如 `table_translator@foo` 读 `foo`，但 `speller` 固定读 `speller`，两种编辑器都读 `editor`。不能假定每个内置组件加上 `@foo` 后都改读 `foo`。

`tag` 是分段的分类，并非候选的 `type`，也不会因命名空间相同而自动产生。分段器在同一起点优先采用较长段；起讫相同才合并标签，较长段会取代较短段及其标签。结束本轮分段的调用返回 `false` 会结束本轮分段。

翻译器按配置顺序被查询，但输出不是逐个串接。选单先以合并翻译惰性合并，再按配置顺序套用适用于该分段的过滤器。默认比较规则比较候选的 `start`（较小优先）、`end`（同起点时较长优先）、`quality`（较高优先）；相邻流比较平手时先列出的流胜出。合并翻译的选举是依序比较相邻流、选出第一个不输下一流者，并非把全部候选做全局排序。`echo_translator`、`reverse_lookup_translator` 等还会改写比较规则；调高 `initial_quality` 不保证跨越这些规则或长度优先级。

核对依据：`src/rime/ticket.cc`、`src/rime/segmentation.cc`（`AddSegment`）、`src/rime/engine.cc`（`TranslateSegments`）、`src/rime/menu.cc`、`src/rime/translation.cc`（`MergedTranslation::Elect`）与 `src/rime/candidate.cc`（`Candidate::compare`）；基本合并例子见 `test/menu_test.cc`。

---

## 处理器（Processors）

处理器依序接收键盘事件：接受会消费事件，拒绝会结束常规处理器链，无操作则继续交给下一个。未被接受的事件仍会经过后处理器（如全形字符处理），最后才传给应用程序。

### `ascii_composer`

管理 ASCII 模式（西文模式）的切换。

**配置节点：** `ascii_composer`

| 选项 | 说明 |
|------|------|
| `good_old_caps_lock` | 默认 `false`；`true` 时允许 CapsLock 事件传给系统以保留大写锁定，但仍可能同步切换 `ascii_mode`，并非停用模式切换 |
| `switch_key` | 切换键与行为的映射；事件处理支持 `Caps_Lock`、`Shift_L/R`、`Control_L/R`、`Alt_L/R`、`Super_L/R`、`Eisu_toggle` |
| `inline_uppercase` | 默认 `false`；中文模式遇到大写字母，且已记录的原始按键串为空或以字母开头时，进入临时西文模式 |
| `inline_keypad` | 默认 `false`；组字中接受小键盘数字与小数点，必要时进入临时西文模式 |
| `bindings` | 键名到动作的映射，支持 `commit_raw_input`、`commit_raw_input_with_space`、`noop`；提交记录的原始按键串（空时用当前输入），后者另加空格，并复位至中文模式 |

`switch_key` 的值（切换行为）：

| 值 | 说明 |
|----|------|
| `inline_ascii` | 组字中切入临时西文，以本组件记录的原始按键串回显；结束组字后恢复中文。无组字时只切换模式 |
| `commit_text` | 确认当前候选后切换；是否立即上屏取决于自动上屏标志与组字位置 |
| `commit_code` | 提交记录的原始按键串（空时用当前输入）后切换 |
| `clear` | 清空输入串后切换 |
| `set_ascii_mode` | 切到西文模式，并清空尚未上屏的内容；若已在西文模式，则不做任何事 |
| `unset_ascii_mode` | 切到中文模式，并清空尚未上屏的内容；若已在中文模式，则不做任何事 |

**示例：**
```yaml
ascii_composer:
  good_old_caps_lock: true
  switch_key:
    Caps_Lock: clear
    Shift_L: inline_ascii
    Shift_R: commit_text
    Alt_L: set_ascii_mode
    Super_L: unset_ascii_mode
```

Shift、Control、Alt、Super 是单独短按后释放触发（500 毫秒内），不是 `Alt+x` 一类组合快捷键；前端与桌面环境须把按下、释放事件传给 Rime。`Caps_Lock` 不支持 `inline_ascii`、`set_ascii_mode`、`unset_ascii_mode`，这些值会退回 `clear`。方案提供 `switch_key` 时会取代默认的整张切换键表，不会逐键补入默认值。

上述布尔值逐项回退读取 `default`；`bindings` 也以方案整张映射优先，没有才用 `default`。组字中的西文模式下，无修饰空白键提交输入并补一个空格，Return／小键盘回车提交输入，两者都复位至中文；没有组字时的西文按键则直接放行。依据：`src/rime/gear/ascii_composer.cc`（`LoadConfig`、`ProcessKeyEvent`、`SwitchAsciiMode`）。

---

### `chord_composer`

和弦输入处理器，支持多键同时按下后作为一组输入（如注音键盘）。

**配置节点：** 经典实现为 `chord_composer`。本地工厂在方案存在 `streaming_chord` 节点时改建流式和弦处理器，读取 `streaming_chord` 配置；以下表格不适用于该分支（`src/rime/gear/chord_composer.cc`，`ChordComposerComponent::Create`）。

| 选项 | 说明 |
|------|------|
| `alphabet` | 参与和弦的按键序列字符串；顺序同时决定和弦序列化的键序，可用 `{键名}` 表示命名按键 |
| `algebra` | 拼写运算规则，把和弦按键组合转换为输入串 |
| `output_format` | 输出格式运算规则 |
| `prompt_format` | 输入提示格式运算规则 |
| `use_control` | 是否允许 Ctrl 参与和弦，默认 `false` |
| `use_alt` | 是否允许 Alt 参与和弦，默认 `false` |
| `use_shift` | 是否允许 Shift 参与和弦，默认 `false` |
| `use_super` | 是否允许 Super 参与和弦，默认 `false` |
| `use_caps` | 是否允许 CapsLock 参与和弦，默认 `false` |
| `finish_chord_on_first_key_release` | 第一个键释放时即完成和弦，默认 `false` |
| `bindings` | 键名到动作的映射，支持 `commit_raw_input`、`noop`；不是 `key_binder` 的规则列表 |

---

### `express_editor`

简易编辑器，设定自动上屏为真：候选确认并到达输入结尾时自动上屏。空白键确认当前候选（无可确认段时尝试提交），Return 提交保留已选段的原始输入；Backspace 优先撤回前次选择，否则删除光标前一字符并尝试重开前段，并非一律删字。未被前序处理器处理的可打印非空白 ASCII 字符默认先提交组字，再放行该字符。

两种编辑器都通过 `editor/bindings` 的「键名 → 动作」映射自定义，不读 `express_editor/bindings` 或 `fluid_editor/bindings`。`editor/char_handler` 可设 `direct_commit`、`add_to_input` 或 `noop`，覆盖未绑定可打印字符的处理。支持以下动作：

- `confirm`：确认当前候选；是否上屏由自动上屏标志及组字位置决定
- `toggle_selection`：先尝试重开前一段，否则确认当前候选
- `commit_comment`：提交候选的注释
- `commit_raw_input`：清除未选部分的翻译，保留已选段并提交其余原始输入码
- `commit_script_text`：提交组字的脚本或预编辑文字，不限定为拼音
- `commit_composition`：先确认当前段；无法确认或确认后没有候选选单时提交组字
- `revert`：撤回上一次编辑
- `back`：依序尝试重开前段、撤回前次选择、删除前一输入字符
- `back_syllable`：先尝试撤回前次选择，否则按词组切分点删除前一音节（无切分点时删一字符）并尝试重开前段
- `delete_candidate`：发送删词通知；可写且语言匹配的用户词典会标记删除，不保证任意候选都能删除
- `delete`：删除一个字符
- `cancel`：截去最后一段起点之后的输入，无可清除段时清空组字
- `noop`：移除该键在编辑器中的动作绑定

依据：`src/rime/gear/editor.cc` 与 `src/rime/engine.cc`（`OnSelect`）。

---

### `fluid_editor`（别名：`fluency_editor`）

流式编辑器，设定自动上屏为假。空白键同样确认候选，并不自行插入分隔符；到输入结尾时保留组字，下一次空白键可提交。Return 执行 `commit_composition`，尚有候选段时可只确认该段；Control+Return 执行 `commit_raw_input`。Backspace 执行 `back`。未绑定的可打印非空白 ASCII 字符默认加入输入串并调用开始编辑。

支持的动作与 `express_editor` 相同，可通过 `editor/bindings` 自定义。

---

### `key_binder`

按键重绑定处理器。可以在特定条件下，把某个按键重新映射为另一个按键或动作。

**配置节点：** `key_binder`

| 选项 | 说明 |
|------|------|
| `import_preset` | 导入预设按键配置（如 `default`），再在 `bindings` 中覆盖或补充 |
| `bindings` | 绑定规则列表 |

每条绑定规则：
```yaml
- { when: <条件>, accept: <输入键>, send: <目标键> }
# 或发送按键序列：
- { when: <条件>, accept: <输入键>, send_sequence: "<序列>" }
# 或切换开关（一般开关反转，radio 群组循环）：
- { when: <条件>, accept: <输入键>, toggle: <选项名> }
# 或强制设为 true：
- { when: <条件>, accept: <输入键>, set_option: <选项名> }
# 或设为 false（radio 群组中已选项会恢复群组默认）：
- { when: <条件>, accept: <输入键>, unset_option: <选项名> }
# 或切换方案（.next 表示下一个方案）：
- { when: <条件>, accept: <输入键>, select: <schema_id> }
```

`when` 条件：

| 值 | 说明 |
|----|------|
| `always` | 始终生效 |
| `composing` | 上下文正在组字（输入串或组字非空） |
| `has_menu` | 有候选且不在 `ascii_mode` |
| `paging` | 最后一段带 `paging` 标签；选择上下候选也会设置，不只翻页 |
| `predicting` | 最后一段带 `prediction` 标签；并非本组件自行产生预测 |

同一 `accept` 同时满足多项条件时，按 `predicting`、`paging`、`has_menu`、`composing`、`always` 优先；同条件后载入的规则优先。`import_preset` 在部署时先导入预设并附加方案绑定，因此不是所有条件下都以最后一条 YAML 规则为准。radio 群组可用 `set_option` 选定指定项。依据：`src/rime/gear/key_binder.cc`（`KeyBindings::Bind`、`PerformKeyBinding`）与 `src/rime/config/legacy_preset_config_plugin.cc`。

---

### `navigator`

光标移动处理器，处理在输入串中移动光标的按键（方向键、Home、End 等）。

**配置节点：** `navigator`。`bindings` 是「键名 → 动作」的映射，与 `key_binder/bindings` 的规则列表不同。

| 选项 | 说明 |
|------|------|
| `bindings` | 横排导航按键；未覆盖的键保留内置绑定 |
| `vertical/bindings` | 纵排为真时的直排导航按键 |
| `syllable_jump_position` | 按音节跳转的光标落点：默认 `after_delimiter` 保留切分边界（通常在尾随分隔符之后），`before_delimiter` 向前略过分隔符；分隔符取自 `speller/delimiter` |

| 动作 | 说明 |
|------|------|
| `rewind`、`forward` | 未选定部分有多个切分点且光标恰在切分顶点时按音节跳转，否则逐输入字符移动 |
| `left_by_char`、`right_by_char` | 逐输入字符移动，到边界可回转 |
| `left_by_syllable`、`right_by_syllable` | 按切分点跳转，可回转；切分点包含分段端点与候选的音节切分点，并考虑已选部分与尚未翻译的输入 |
| `left_by_char_no_loop`、`right_by_char_no_loop` | 逐字符移动且不回转 |
| `left_by_syllable_no_loop`、`right_by_syllable_no_loop` | 按切分点跳转且不回转；向左仍以已确认位置为下限 |
| `home` | 先到未选定部分起点，再到整个输入开头 |
| `end` | 到整个输入结尾 |
| `noop` | 移除该精确按键绑定；导航器仍可能按 Shift 回退规则处理，否则交给后续处理器 |

默认左／右方向键对应 `rewind/forward`，Control+左／右按音节跳转；直排改用上／下方向键。`rewind/forward` 的音节分支可回转，逐字符分支不回转。只在组字中处理未被前序处理器消耗的按键。

精确按键未接受时，导航器与编辑器先尝试把 Shift 当 Control，再尝试忽略 Shift；已有 Control 或 Alt 时不作此回退。选择器不作此回退。因此仅对 `Shift+Left` 配 `noop`，仍可能命中 `Control+Left` 或 `Left`。移动前导航器会调用开始编辑。依据：`src/rime/gear/navigator.cc`、`src/rime/gear/key_binding_processor_impl.h`。

```yaml
# <schema_id>.custom.yaml
patch:
  navigator/syllable_jump_position: before_delimiter
  navigator/bindings:
    Left: left_by_char_no_loop
    Right: right_by_char_no_loop
    Control+Left: left_by_syllable_no_loop
    Control+Right: right_by_syllable_no_loop
```

例如 `ni'hao` 的音节边界，默认停在 `ni'|hao`，`before_delimiter` 停在 `ni|'hao`；此选项不改变逐字符动作。

#### 默认配置与方案覆盖

本地默认配置插件会在部署时自动引用可选的 `default:/menu`、`default:/navigator`、`default:/selector`，再递归合并方案配置，同名项目以方案为准（`src/rime/config/default_config_plugin.cc`）。全局设定写在 `default.custom.yaml`，方案例外写在 `<schema_id>.custom.yaml`：

```yaml
patch:
  navigator/bindings/Left: left_by_char_no_loop
  selector/bindings/Control+p: previous_candidate
```

空的 `bindings: {}` 不会清除继承或内置绑定；停用某键用 `noop`。修改后重新部署。

---

### `punctuator`

标点符号处理器，把单个按键映射到标点符号或文字。

**配置节点：** `punctuator`

| 选项 | 说明 |
|------|------|
| `import_preset` | 导入预设标点配置（如 `default`），再在本节点覆盖 |
| `half_shape` | 半形标点映射表 |
| `full_shape` | 全形标点映射表 |
| `symbols` | `punct_translator` 的额外映射表，当目前形状表没有该键时查询；处理器与分段器不靠它接收或标记输入，通常配合 recognizer/matcher 的 `punct` 模式输入多键符号码 |
| `use_space` | 组字中是否把空白键当标点处理，默认 `false`；没有组字时仍可查询空白键映射 |
| `digit_separators` | 数字分隔符字符集，默认 `.:`；紧接数字直通或原文类型的数字上屏记录时，保留该符号而不转成一般标点 |
| `digit_separator_action` | 仅 `commit` 表示立即提交；默认不立即提交，可再接数字或空格，或重按同一符号改回一般标点 |

映射值可以是：
- 字符串：确认唯一标点候选，是否立即上屏取决于自动上屏标志
- 列表：循环切换（每次输入同一键输出不同值）
- `{pair: [开, 闭]}`：交替输出开／闭括号
- `{commit: 文字}`：立即提交整个组字（包含该标点）

**示例：**
```yaml
punctuator:
  half_shape:
    ",": "，"
    ".": "。"
    "?": "？"
    "!": "！"
    "'": {pair: ["'", "'"]}
    '"': {pair: ['“', '”']}
```

依据：`src/rime/gear/punctuator.cc`／`.h`（`PunctConfig`、`ProcessKeyEvent`、`TranslateAutoCommitPunct`）。

---

### `recognizer`

识别器，尝试用「当前完整输入串 + 新字符」匹配正则；成功时追加输入并接受按键。它本身不设置标签；标签由另行配置的 `matcher` 在分段阶段产生。

**配置节点：** `recognizer`，或 `recognizer@foo` 对应的 `foo`

| 选项 | 说明 |
|------|------|
| `import_preset` | 部署时导入预设模式（如 `default`）；旧版插件只处理固定的 `recognizer/import_preset`，自定义命名空间不会自动套用这项语法 |
| `patterns` | 模式名称到正则表达式的映射，模式名称即标签名称 |
| `use_space` | 是否允许空白键参与识别，默认 `false` |

**示例：**
```yaml
recognizer:
  patterns:
    email: "^[a-z][-_.0-9a-z]*@.*$"
    url: "^(www[.]|https?:|ftp[.:|]|mailto:|file:).*$"
    reverse_lookup: "`[a-z]*'?$"
```

匹配只处理无 Control／Alt／Super 的按下事件：字符范围 `0x21`–`0x7f`，以及 `use_space: true` 时的空格；不匹配 Backspace、Delete、Return 或释放事件。当它排在拼写器／编辑器前且接受字符时，后者不再收到该字符。

模式匹配对最近已选定位置之后的输入做正则搜索，要求匹配结尾等于输入结尾，起点等于目前分段终点或既有分段起点。按模式名称的字典顺序返回第一个有效匹配，并非把全部匹配打上标签，也非按 YAML 书写顺序。

宽泛的模式会间接影响后续退格：识别器只追加输入而不调用开始编辑，可能绕过拼写器、流式编辑器或导航器对先前选段添加编辑前标记的时机。这不是模式匹配了退格。只有附加标签的需求适合用下方独立的 matcher。

依据：`src/rime/gear/recognizer.cc`／`.h`、`src/rime/context.cc`（`BeginEditing`、`ReopenPreviousSelection`）。

---

### `selector`

候选选择器，处理数字选择键和候选翻页按键。

**配置节点：** `selector`（可通过 `bindings` 自定义按键）

`bindings` 同样是键名到动作的映射；默认配置继承与方案覆盖见上方 `navigator`。

按纵排与线性标志选用 `selector/bindings`、`selector/linear/bindings`、`selector/vertical/bindings` 或 `selector/vertical/linear/bindings`；各映射分别覆盖各自内置键表，并非逐层继承。默认横排文字、堆叠选单用上／下方向键选候选及 Page_Up/Page_Down 翻页；线性选单用左／右方向键选候选、上／下方向键翻页。`raw` 段、没有选单、Alt／Super 或释放事件不处理。

支持的动作：
- `previous_candidate`：选择上一个候选
- `next_candidate`：选择下一个候选
- `previous_page`：向前翻页
- `next_page`：向后翻页
- `home`：高亮首个候选；已在首个时交给后续处理器
- `end`：光标在输入结尾时回到首个候选，否则交由后续导航处理（并非跳至末页）
- `noop`：移除选择器对该键的动作绑定；之后仍可能进入选字键判断

依据：`src/rime/gear/selector.cc`（构造子、`ProcessKeyEvent`、`Home`、`End`）。

---

### `speller`

拼写处理器，接受字母按键并加入输入串，支持自动上屏、自动清空等功能。

**配置节点：** `speller`

| 选项 | 说明 |
|------|------|
| `alphabet` | 参与拼写的字符集，默认 `zyxwvutsrqponmlkjihgfedcba` |
| `initials` | 可作为音节首字的字符集，默认与 `alphabet` 相同 |
| `finals` | 音节末键字符集，默认空；前一字符属于此集合或不在 alphabet 时，下一字符须能作音节首字 |
| `delimiter` | 音节分隔符字符集，默认空，如 `" '"`；空格仍须启用 `use_space` 才由拼写器接受 |
| `max_code_length` | 默认 `0`；正值时，已有候选覆盖至输入结尾、码长达标且没有分隔符，下一个音节首字键可先确认它；不是无条件在达长瞬间上屏 |
| `auto_select` | 默认 `false`；启用时可确认唯一且覆盖完整输入、无分隔符的码表／用户码表或简单候选；是否上屏仍受自动上屏标志控制 |
| `auto_select_pattern` | 唯一候选自动确认的输入码正则，需 `auto_select: true`；在此分支优先于 `max_code_length` |
| `use_space` | 空白键是否加入输入串，默认 `false` |
| `auto_clear` | 默认不清空；`auto` 在加入字符后无候选时清空；`manual` 在下一个被拼写器接受的字符加入前无候选时清空（不限定音节首字）；`max_length` 同样在加入前检查，且旧输入长度须达 `max_code_length`（为 `0` 时不限制长度） |

仅处理无 Control／Alt／Super 的可打印 ASCII 按下事件；Shift+空格一律放行，字符也必须属于 alphabet 或 delimiter。`auto_select_pattern` 仅替代唯一候选自动确认时的码长条件，不停用另一路按码长自动确认。依据：`src/rime/gear/speller.cc`／`.h`。

---

### `shape_processor`

全形字符处理器；`full_shape` 为真时，把未处理的可打印 ASCII 按下事件转成全形并提交，不负责切换 `full_shape`。引擎会自动建立为后处理器，通常不必另列入 `engine/processors`。无额外配置选项（`src/rime/gear/shape.cc`、`ConcreteEngine::InitializeComponents`）。

---

### `lua_processor`

Lua 自定义处理器，由 Lua 插件提供。在 `engine/processors` 中以 `lua_processor@` 语法引用 Lua 函数或模块。

```yaml
engine:
  processors:
    - lua_processor@my_processor          # 引用 rime.lua 中的 my_processor 函数
    - lua_processor@*my_processor         # 引用 lua/my_processor.lua 模块
    - lua_processor@*my_processor@ns      # 同上，并指定命名空间为 ns
```

---

## 分段器（Segmentors）

分段器把输入串划分为若干分段，并为每个分段打上标签，供翻译器识别。

### `abc_segmentor`

标准分段器，从目前分段起点接受符合 `speller/alphabet`、`delimiter`、`initials`、`finals` 的连续部分并打上 `abc` 标签，不会替任意尚未分段的字符标记（见 `src/rime/gear/abc_segmentor.cc` 与 `test/segmentor_test.cc`）。

**配置节点：** `abc_segmentor`

| 选项 | 说明 |
|------|------|
| `extra_tags` | 在 `abc` 标签之外额外附加的标签列表 |

---

### `affix_segmentor`

前后缀分段器，拆开**已带指定标签**的前缀输入段；不会自行用前缀识别未标记的输入。通常先由 matcher 产生该标签，再分成 `<标签>_prefix`、保留原标签的码段，以及可选的 `<标签>_suffix`。实际拆出码段时，前后缀段标为 `phony` 以避免提交；仅输入前缀时则只改标签与提示，不加 `phony`。适用于反查、副翻译等场景（`src/rime/gear/affix_segmentor.cc`）。

**配置节点：** 用户自定义（通常与对应翻译器同名，如 `reverse_lookup`）

| 选项 | 说明 |
|------|------|
| `tag` | 要处理且由码段保留的标签名称（默认 `abc`）；须先由其他分段器产生 |
| `prefix` | 前缀字符串（如 `` ` ``） |
| `suffix` | 后缀字符串（如 `'`），可选 |
| `tips` | 输入提示文字（显示于前缀段） |
| `closing_tips` | 后缀段的提示文字，默认与 `tips` 相同 |
| `extra_tags` | 额外附加于码段的标签列表 |

**示例：**
```yaml
engine:
  segmentors:
    - matcher
    - affix_segmentor@reverse_lookup
    - abc_segmentor
    - fallback_segmentor
recognizer:
  patterns:
    reverse_lookup: "^`[a-z]*'?$"
reverse_lookup:
  tag: reverse_lookup
  prefix: "`"
  suffix: "'"
  tips: 〔反查〕
  closing_tips: 〔反查完毕〕
  extra_tags: [abc]
```

---

### `ascii_segmentor`

西文分段器，在 `ascii_mode` 下把目前分段起点至输入结尾标为 `raw` 并结束本轮分段；本身不提交文字（`src/rime/gear/ascii_segmentor.cc`）。

无额外配置选项。

---

### `matcher`

模式匹配分段器，与 recognizer 共用匹配实现，但不依赖 recognizer 处理器存在。裸 `matcher` 读 `recognizer/patterns`；`matcher@aux_tags` 读 `aux_tags/patterns`。`use_space` 是处理器的选项，不限制 matcher 对已进入输入串的空格作匹配。

每个实例每次最多产生一个匹配标签；若要同时附加不同辅助标签，须分别配置 matcher 实例（单纯固定附加也可用 `abc_segmentor/extra_tags`）。不同实例匹配到相同起讫才会叠加，较长段取代较短段；其他分段器提前结束本轮也会使后面的 matcher 没有机会执行。matcher 可以回退移除较后的分段以加入匹配段，不能视为只作无副作用的标签注记。

```yaml
engine:
  segmentors:
    - ascii_segmentor
    - matcher                    # 读 recognizer/patterns
    - matcher@aux_tags           # 仅在分段阶段使用，不新增处理器
    - abc_segmentor
    - punct_segmentor
    - fallback_segmentor
aux_tags:
  patterns:
    has_emoji: "^[a-z]+$"        # 示例：与 abc 段同长时叠加
```

依据：`src/rime/gear/matcher.cc`、`RecognizerPatterns::GetMatch` 与 `Segmentation::AddSegment`。仅把辅助模式放在 `aux_tags`，可避免主 recognizer 为这些模式接受按键。

---

### `punct_segmentor`

标点分段器，查询 `punctuator` 目前形状的映射表，为目前起点的一个字符打上 `punct`（数字分隔符情形为 `punct_number`）并结束本轮；不要求该键先经 punctuator 处理器。`symbols` 不由此分段器载入。

无额外配置选项。

---

### `fallback_segmentor`

后备分段器，把所有尚未分段的输入打上 `raw` 标签，通常放在分段器列表的最后。

无额外配置选项。

---

### `lua_segmentor`

Lua 自定义分段器，由 Lua 插件提供。

```yaml
engine:
  segmentors:
    - lua_segmentor@my_segmentor          # 引用 rime.lua 中的 my_segmentor 函数
    - lua_segmentor@*my_segmentor         # 引用 lua/my_segmentor.lua 模块
    - lua_segmentor@*my_segmentor@ns      # 同上，并指定命名空间为 ns
```

---

## 翻译器（Translators）

翻译器接收带标签的输入段，返回候选列表。

### `echo_translator`

回声翻译器，对任何非空输入产生 `raw` 类型、质量为 `-100` 的原码候选，不检查分段标签，也不读 `tag` 配置。它的比较实现在已有候选或还有其他未耗尽的流可比较时会自行耗尽，作为候选合并阶段的后备。无配置选项（`src/rime/gear/echo_translator.cc`）。

---

### `punct_translator`

标点翻译器，把 `punct` 标签的输入段翻译为标点候选，也接受 `punct_number` 并保留数字分隔符。标点及 symbols 映射在 `punctuator` 节点配置。

无额外配置选项。

---

### `table_translator`

码表翻译器，用于形码（仓颉、五笔等）等查表式输入法。读取预编译词典（`.table.bin`）和用户词典。

**配置节点：** `translator`（或自定义命名空间）

**码表／音节翻译器常用选项：** 分别由翻译器选项、词典组件、用户词典组件读取；共享读取选项不等于每种翻译器都使用所有选项。

| 选项 | 说明 |
|------|------|
| `tag`、`tags` | 分段含任一指定标签即响应。有可读的 `tag` 时先用该值，再附加 `tags` 列表；未设 `tag` 时由 `tags` 取代默认值；最终列表为空才回退 `abc` |
| `dictionary` | 词典名称（对应 `dict.yaml` 的 `name`） |
| `prism` | 拼写索引名称，默认与 `dictionary` 相同。多个方案共用同一词库但有各自拼写规则时，可指定不同的 prism |
| `user_dict` | 用户词典名称；未指定时从 `dictionary` 推导（去掉第一个点及其后缀）。停用请用 `enable_user_dict`，不要用 `user_dict: false` |
| `enable_user_dict` | 是否载入用户词典，默认 `true`；设为 `false` 同时停用其查询与学习 |
| `db_class` | 用户词典数据库类别，默认 `userdb`；本地另注册 `tabledb`、`stabledb`、`plain_userdb`，文件格式及可写性取决于实现 |
| `enable_completion` | 启用补全候选，默认 `true` |
| `strict_spelling` | 默认 `false`；音节图中若单个拼写覆盖整段输入，要求其类型为正常，排除该位置的模糊拼写或简拼；不等同停用补全，也不作用于码表的直接查码 |
| `contextual_suggestions` | 启用上下文权重排序，默认 `false`；有无注册语法模型会影响权重计算，并非启用即具备语言模型 |
| `initial_quality` | 一般查词候选的质量加成，默认 `0`；不保证压过较长候选或特殊比较规则，本地造句产生的整句也没有套用此加成 |
| `max_sentences` | `script_translator` 的最大整句候选数，默认 `1`，限制至 `1`–`100`（含 `0`、负值都修正为 `1`）。多句时可配合增大 `max_homophones`（如 `8`） |
| `sentence_cutoff_threshold` | 多整句候选的相邻权重相对差距截断阈值，默认 `0.1`；较小时更早停止，且阈值随候选数收紧 |
| `delimiter` | 分隔符字符集，先读本命名空间，再读 `speller/delimiter`；结果为空时用一个空格 |
| `preedit_format` | 输入框中显示的文字格式（拼写运算列表） |
| `comment_format` | 候选注释的格式（拼写运算列表） |
| `disable_user_dict_for_patterns` | 对完整输入码做正则匹配，符合时停用该次一般查词的用户词典；不禁止学习，本地码表造句分支另有例外，见下文 |
| `dictionary_exclude` | 排除系统词典词条的文字列表，逐项精确比对，并非正则；作用范围见下文 |
| `packs` | 附加词库包名称列表（字符串列表），在主词典之外载入对应 `.table.bin`；主码表与 prism 必须可载入，包在执行时可缺省，但部署缺少包原始文件和预编译文件仍会记录错误 |

`max_sentences`、`sentence_cutoff_threshold` 只用于 `script_translator`，不适用于 `table_translator`。至少两个音节且没有可靠的完整匹配词时才造句，候选数可能少于上限。

依据：`src/rime/gear/translator_commons.cc`／`.h`、`src/rime/gear/table_translator.cc`（`Query`、`TableTranslation::Peek`）、`src/rime/gear/script_translator.cc`（`Evaluate`、`PrepareCandidate`）、`src/rime/algo/syllabifier.cc` 与 `src/rime/gear/poet.cc`；多句的取舍及平手测试例子见 `test/poet_test.cc`。

#### 词条黑名单

```yaml
# <schema_id>.custom.yaml
patch:
  translator/dictionary_exclude:
    - "不想要的词"
    - "另一个词"
```

`table_translator`、`script_translator` 都支持；自定义实例如 `script_translator@foo` 改用 `foo/dictionary_exclude`。填入词典原文，精确比对发生在简繁转换之前，涵盖系统词典及 `packs` 的查词、补全和造句用词。

不影响用户词典、不禁止学习，也不过滤其他翻译器；未排除的短词仍可能组成相同文字。`disable_user_dict_for_patterns` 则按**输入码正则**停用用户词典查询，两者不可互代。

本地码表翻译器的造句分支直接使用已载入的用户词典与编码器，没有再次套用 `disable_user_dict_for_patterns`；因此此选项不保证停用码表造句分支的用户词典查询。要完全不建立用户词典，使用 `enable_user_dict: false`。

**`packs` 注意事项：** 本地词典编译以主词典的固定音节表编译各包，执行时也共用主 prism；包不能新增主词典未知的音节，预编译包的音节编号也须兼容。每个包使用独立的词条收集器，**不继承主词典的单字→编码表**：已明写完整音节编码的词条不必重复提供单字；省略编码而要自动编码的词条，才需在该包的来源表中提供足够的单字编码或词干。这是编译期的编码依赖，不是执行时整句候选切分失败。

词典依据：`src/rime/dict/dictionary.cc`（`Lookup`、`LookupWords`、`Load`）、`src/rime/dict/dict_compiler.cc`（`Compile`）、`src/rime/dict/entry_collector.cc`（`CreateEntryImpl`、`TranslateWord`）与 `src/rime/dict/user_dictionary.cc`（`UserDictionaryComponent::Create`）。黑名单及包查询测试例子见 `test/dictionary_test.cc`，省略编码后自动编码的测试例子见 `test/entry_collector_test.cc`。

**`table_translator` 特有选项：**

| 选项 | 说明 |
|------|------|
| `enable_charset_filter` | 默认 `false`；启用且 `extended_charset` 为假时套用内置字集过滤 |
| `enable_sentence` | 默认 `true`；直接查词没有有效候选时尝试造句 |
| `sentence_over_completion` | 默认 `false`；直接查词以补全开头时，尝试把整句放在补全前。此分支不要求 `enable_sentence: true` |
| `enable_encoder` | 启用自动造词编码，默认 `false` |
| `encode_commit_history` | 根据上屏历史自动造词，默认 `true`（需 `enable_encoder`） |
| `max_phrase_length` | 根据上屏历史串接造词的最大 Unicode 字符数，默认 `5`；不是所有学习词条的长度上限 |
| `max_homographs` | 造句词图中每组相同起讫位置保留的词条数上限，默认 `1`；不限制一般候选总数 |

---

### `script_translator`（别名：`r10n_translator`）

音节翻译器，用于拼音、粤拼等拼读式输入法。支持音节拆分、整句翻译。

**配置节点：** `translator`（或自定义命名空间）

使用上方共享选项，并额外支持：

| 选项 | 说明 |
|------|------|
| `spelling_hints` | 以候选编码长度计算的拼写提示音节数上限，默认 `0`；原注释为空时才尝试产生，不限定拼音或文字字数 |
| `always_show_comments` | 默认 `false`；为真时，拼写提示即使与预编辑相同也显示。仍受 `spelling_hints` 与原注释是否为空限制，与候选数量无关 |
| `max_homophones` | 造句词图中，每组相同起讫位置保留的候选词数上限，默认 `1`；不限于单音节字。多整句候选可配合调大（如 `8`） |
| `enable_correction` | 默认 `false`；启用已注册的纠错器。此版本默认工厂返回近似搜索纠错器；纠错词典的编译与加载程序均在停用分支中，不会因启用而生成额外纠错文件 |
| `enable_word_completion` | 启用词语补全（输入不完整时补全词语），默认同 `enable_completion` |
| `max_word_length` | 整条学入用户词典的最大音节数，默认 `0`（不限制）；不是输入码字符数或可输入词长上限 |
| `core_word_length` | 跨相邻分段组合学习的滑动窗口音节上限，默认 `0`（沿用整段串接）；正值且 `max_word_length` 为正时，实际取两者较小值 |
| `canonicalize` | 音节匹配时对输入子串套用的投影规则列表；可处理并击码键序，与编译 prism 的 `speller/algebra` 分别生效 |

依据：`src/rime/gear/script_translator.cc`（构造子、`ScriptTranslation::Peek`、`GetOriginalSpelling`）、`src/rime/dict/corrector.cc`（`CorrectorComponent::Create`）及 `src/rime/dict/dict_compiler.cc`（`BuildPrism`）；规范化测试例子见 `test/syllabifier_test.cc`。

#### 自动学习与长句分段

上屏时学习，需要可写的用户词典。相邻分段在已确认分段或其他语言分段处结算，不跨越这些边界组合。

- `core_word_length: 0`：串接整组分段；正值则用滑动窗口学习相邻完整分段的组合。例如同组「今天／天气／好」、窗口 `4`，可学「今天天气」「天气好」及各分段，不学五音节整串。
- 窗口不拆开单个候选。单个分段超过窗口，仍按 `max_word_length` 判断是否保存。
- 超过 `max_word_length` 不整条保存；若含多个组成词且至少一个为多音节词，仍更新组成词的使用信息。

```yaml
# <schema_id>.custom.yaml：启用最多四音节的相邻分段组合学习
patch:
  translator/enable_user_dict: true
  translator/max_word_length: 8
  translator/core_word_length: 4
```

这两项只用于 `script_translator`；码表造词使用 `table_translator/max_phrase_length` 等选项。

依据：`src/rime/gear/script_translator.cc`（`ProcessSegmentOnCommit`、`ConcatenatePhrases`、`SaveCommitEntry`、`UpdateElements`）与 `src/rime/gear/memory.cc`（`OnCommit`）。

---

### `history_translator`

历史翻译器，把最近上屏的词语作为候选输出（重复上一次输入）。

**配置节点：** `history`（或自定义命名空间）

| 选项 | 说明 |
|------|------|
| `tag` | 响应的标签，默认 `abc` |
| `input` | 触发历史候选的特定输入串（如 `z`），必须设定，否则不输出候选 |
| `size` | 最多输出的历史候选数，默认 `1`；非正值不限制数量，遍历现有历史记录 |
| `initial_quality` | 候选的初始质量分，默认 `1000` |

**示例：**
```yaml
history:
  input: z
  size: 3
  initial_quality: 1000
```

从最新记录往前输出，略过直接穿透的直通记录（`src/rime/gear/history_translator.cc`，`Query`）。

---

### `reverse_lookup_translator`

反查翻译器，把带有反查标签的输入段，以另一套方案的字音来查询汉字。

**配置节点：** 裸组件名默认读 `reverse_lookup`，`reverse_lookup_translator@foo` 读 `foo`；不会自动回退到 `translator` 配置

| 选项 | 说明 |
|------|------|
| `tag` | 响应的单个标签，默认 `reverse_lookup` |
| `dictionary`、`prism`、`packs` | 输入另一套编码以查字所使用的词典；prism 默认同 dictionary |
| `target` | 产生反查注释所用的**配置命名空间**，默认 `translator`，读取该节点的 `dictionary` 所对应反查索引；不是直接填词典名 |
| `prefix`、`suffix`、`tips` | 查词前移除匹配的前后缀，含前缀时设置分段提示；也可改用 affix_segmentor 先拆段 |
| `enable_completion` | 默认 `false`；为真时直接查码补全，否则用音节图查多音节词（该音节图仍允许音节补全） |
| `delimiter`、`strict_spelling` | 音节图分支使用的分隔符及严格拼写；分隔符同共享选项回退规则 |
| `comment_format` | 对目标词典产生的反查注释套用格式；无反查结果时保留查词词条的原注释 |
| `preedit_format` | 对保留前后缀的输入显示文字套用格式 |

不读 `overwrite_comment`，不使用用户词典，也未把 `dictionary_exclude` 传入查词。候选类型固定为反查类型，未套用一般 `initial_quality` 加成。它的自定义比较规则在对方为整句，或自身查词品质标志为真且对方为补全时优先；其他非空对手通常先出。依据：`src/rime/gear/reverse_lookup_translator.cc`（`Initialize`、`Query`、`ReverseLookupTranslation`）；分隔符回归测试例子见 `test/reverse_lookup_delimiter_test.cc`。

---

### `schema_list_translator`

方案列表翻译器，在方案切换界面中输出可切换的方案候选。通常在切换器中使用。

无专属同名配置节点；只在切换器引擎中输出。使用方案列表及 `switcher/fix_schema_list_order`（默认 `false`）；当前方案先列出，其余默认按存取时间排序（`src/rime/gear/schema_list_translator.cc`）。

---

### `switch_translator`

开关翻译器，输出当前可切换的选项（如繁／简、全形／半形等）作为候选，允许用户通过选择候选来切换选项。通常与切换器搭配使用。

无专属同名配置节点；只在切换器引擎中输出，读取当前方案的 `switches`，折叠选项标签另受 `switcher/option_list_prefix`、`option_list_suffix`、`option_list_separator`、`abbreviate_options` 等影响（`src/rime/gear/switch_translator.cc`）。

---

### `lua_translator`

Lua 自定义翻译器，由 Lua 插件提供。常用于输出动态内容（日期、时间、计算结果等）。

```yaml
engine:
  translators:
    - lua_translator@my_translator        # 引用 rime.lua 中的 my_translator 函数
    - lua_translator@*date_translator     # 引用 lua/date_translator.lua 模块
    - lua_translator@*date_translator@dt  # 同上，并指定命名空间为 dt
    - lua_translator@*date/translator     # 引用 lua/date/translator.lua（子目录）
    - lua_translator@*mod*subtable@ns     # 引用模块内 Lua 表中的子元素
```

---

## 过滤器（Filters）

过滤器接收翻译器的输出，对候选进行筛选、重排或加工。

### `simplifier`

字形转换过滤器，使用 OpenCC 把候选文字转换字形（如繁→简、简→繁、地区用字等）。

**配置节点：** `simplifier`（或自定义命名空间）

| 选项 | 说明 |
|------|------|
| `opencc_config` | OpenCC 配置文件名，默认 `t2s.json`；相对路径先找用户 `opencc/`，再找共享 `opencc/`，最后交给 OpenCC 解析；不支持旧 `.ini` 配置 |
| `option_name` | 控制此过滤器开关的选项名称，默认 `simplification` |
| `tips` | 默认 `none`；`char` 仅在原文为一个 Unicode 字符时产生提示，`all` 全部产生。通常提示原字；`show_in_comment` 为真时改提示转换结果。兼容旧名 `tip` |
| `show_in_comment` | 默认 `false`；为真时保留主文字，转换结果须由 `tips: char/all` 才显示于注释 |
| `inherit_comment` | 默认 `true`；新提示为空时才沿用原注释，并非把新旧注释串接；已有提示时由新提示取代 |
| `comment_format` | 注释格式的拼写运算列表 |
| `excluded_types` | 不转换的当前候选 `type` 列表，默认空（不会自动排除 `punct`）；不是分段标签 |
| `random` | 从多个转换结果中随机选择，默认 `false` |
| `tags` | 分段含任一指定标签时才套用此过滤器；空列表或未配置时匹配所有分段。裸名称的读取位置有下述例外 |

**命名空间注意：** 标签匹配先读原始票据命名空间下的 `tags`，之后简繁转换器才把默认 `filter` 改成 `simplifier`。因此裸 `simplifier` 的其他选项读 `simplifier/*`，标签却读 `filter/tags`；只写 `simplifier/tags` 不会限制它。需要限制标签时，明确用 `simplifier@conversion` 并把所有选项放在 `conversion`（或 `simplifier@simplifier` 配 `simplifier/tags`）。下方反查过滤器有同样情形。

开关选项须为真才转换，单是列入 `engine/filters` 不代表已启用。非随机模式先尝试整词转换，可展开多个结果；未命中再按整段文字转换，失败则保留原候选。展开结果与原文相同时保留原候选，改字时建立简繁转换类型的影子候选。

依据：`src/rime/gear/simplifier.cc`／`.h`（构造子、`SimplifierComponent::Create`、`PushBack`、`Convert`）、`src/rime/gear/filter_commons.cc`（`TagMatching`）及 `src/rime/candidate.h`（`ShadowCandidate::comment`）；整词、多结果、链式转换及失败回退见 `test/simplifier_test.cc`。

常用的 OpenCC 配置文件：

| 文件 | 转换方向 |
|------|------|
| `t2s.json` | 繁体→简体 |
| `s2t.json` | 简体→繁体 |
| `t2tw.json` | 繁体→台湾正体 |
| `t2hk.json` | 繁体→香港繁体 |
| `s2tw.json` | 简体→台湾正体 |
| `s2hk.json` | 简体→香港繁体 |

**示例：**
```yaml
simplifier:
  opencc_config: t2s.json
  option_name: simplification
  tips: char
```

---

### `uniquifier`

去重过滤器，按输出文字合并重复候选，保留第一个的位置及显示文字／注释，把重复来源收进合并候选，质量取来源的最大值。并非直接丢弃后续来源；通常放在变字、重排等过滤器之后（`src/rime/gear/uniquifier.cc`、`src/rime/candidate.h`）。

无配置选项。

---

### `charset_filter`（别名：`cjk_minifier`）

内置基本字集过滤器，`extended_charset` 为假时移除包含 CJK 扩展区 A–J、兼容汉字及其补充区字符的候选；并非 U+4E00–U+9FFF 白名单，ASCII、假名及其他未排除字符仍可通过。

不支持以自定义命名空间指定字集；例如 `charset_filter@foo` 会记录不支持并放行，不能当作一般独立配置实例。裸名称的标签匹配可读 `filter/tags`。

`cjk_minifier` 注册为此基本实现；`charset_filter` 只有尚未注册时才由组件模块提供，可能被其他插件的进阶实现替代，届时需另核对该插件。依据：`src/rime/gear/charset_filter.cc`（`is_extended_cjk`、`Apply`）及 `src/rime/gear/gears_module.cc`。

---

### `reverse_lookup_filter`

反查注释过滤器，对可解包为词组的候选，使用其原词条文字查反查索引并更新原词组的注释；不是任意简单候选都会生效，影子候选自有注释也可能遮住更新结果。

**配置节点：** `reverse_lookup`（或自定义命名空间）

| 选项 | 说明 |
|------|------|
| `dictionary` | 用于反查的词典名称 |
| `overwrite_comment` | 以反查结果覆盖原注释，默认 `false` |
| `append_comment` | 默认 `false`；为真且未启用覆盖时，以一个空格把反查结果接在原注释后。两者都为假时保留已有注释，只填空注释；并无默认前置行为 |
| `comment_format` | 注释格式的拼写运算列表 |
| `tags` | 按分段标签限制适用范围，空列表匹配所有；裸组件读 `filter/tags`，不是 `reverse_lookup/tags`，与 simplifier 的命名空间注意事项相同 |

需要专属标签时使用 `reverse_lookup_filter@reverse_lookup` 或其他明确命名空间；`overwrite_comment` 同时为真时优先于 `append_comment`。依据：`src/rime/gear/reverse_lookup_filter.cc`（`Process`）与 `src/rime/gear/filter_commons.cc`。

---

### `single_char_filter`

单字优先过滤器，只重排输入流**开头连续可解包为码表或用户码表词组**的候选，稳定地把单字放到词语前；遇到第一个其他类型便停止重排，其后顺序不改。不是扫描整个选单（`src/rime/gear/single_char_filter.cc`，`SingleCharFirstTranslation::Rearrange`）。

无配置选项。

---

### `lua_filter`

Lua 自定义过滤器，由 Lua 插件提供。

```yaml
engine:
  filters:
    - lua_filter@my_filter                # 引用 rime.lua 中的 my_filter 函数
    - lua_filter@*my_filter               # 引用 lua/my_filter.lua 模块
    - lua_filter@*my_filter@ns            # 同上，并指定命名空间为 ns
```

---

## 选单（Menu）

选单选项配置于方案顶层的 `menu` 节点，影响候选页面的行为。

| 选项 | 说明 |
|------|------|
| `page_size` | 每页候选数，默认 `5`；小于 `1` 时回退为 `5`，不是限制为 `1` |
| `alternative_select_keys` | 自定义选字键（按 ASCII 字符位置对应页内索引）；不强制长度等于 page_size，过短时部分候选没有这类键，过长时超出页大小的索引不能选字 |
| `page_down_cycle` | 翻到最后一页后再按翻页是否循环回第一页，默认 `false` |

未设替代键时，数字 `1`–`9`、`0` 依序选第 1–10 项（小键盘亦可）；设有替代键时，一般无 Control 的可打印键改按该字符串查找，不再自动兼用数字键。以上按键须先到达选择器。依据：`src/rime/schema.cc`（`FetchUsefulConfigItems`）与 `src/rime/gear/selector.cc`（`ProcessKeyEvent`、`SelectCandidateAt`）。

---

## 格式化器（Formatters）

### `shape_formatter`

字形格式化器，`full_shape` 为真时把提交文字中的 ASCII 空格及可打印 ASCII 转为全形；为假时原样保留，不会把全形反转成半形。引擎自动建立并在提交时套用，无须 `engine/formatters` 配置（`src/rime/gear/shape.cc`、`ConcreteEngine::InitializeComponents`）。

无须用户配置。

---

## Lua 组件引用语法总览

由 Lua 插件提供，适用于所有四类 Lua 组件（`lua_processor`、`lua_segmentor`、`lua_translator`、`lua_filter`）。

### 引用方式

| 语法 | 说明 |
|------|------|
| `lua_xxx@func_name` | 引用 `rime.lua` 中定义的全局函数 `func_name` |
| `lua_xxx@*module_name` | 通过 `require` 加载 `lua/module_name.lua` 或 `lua/module_name/init.lua`，返回组件函数或含 `func` 的组件表 |
| `lua_xxx@*module_name@ns` | 同上，并以 `ns` 作为命名空间（可建立多个实例） |
| `lua_xxx@*dir/module` | 引用子目录下的模块 `lua/dir/module.lua` |
| `lua_xxx@*mod*table*func@ns` | 引用模块返回的 Lua 表中的子元素 `table.func` |

Lua 插件会再解析核心传入的命名空间，因此此处第二个 `@ns` 是插件语法；没有明确 `@ns` 时，`env.name_space` 保留第一个 `@` 后的整段引用字符串（含 `*` 及子字段）。组件表可提供 `init`、`fini`，过滤器另可提供 `tags_match`；仅 `return { translator = ..., filter = ... }` 必须再用 `*module*translator` 等选取字段。搜索路径先用户、再共享数据目录，然后沿用 Lua 原有包路径。

核对依据为本地独立 Lua 插件的 `plugins/lua/src/lua_gears.h`（`LuaComponent::Create`）、`lua_gears.cc`（`raw_init`）及 `modules.cc`（`lua_init`）；其他 Lua 插件版本、用户模块内容及取代内置组件的外部插件不在此核心核对保证内。

### 模块文件结构

```
用户数据目录/
├── rime.lua            # 全局函数定义（旧式写法）
└── lua/
    ├── date_translator.lua   # 模块写法，须 return 组件
    └── mylib/
        └── helper.lua
```

模块写法示例（`lua/date_translator.lua`）：

```lua
local function translator(input, seg)
  -- 实现内容
end
return translator
```

若模块导出多个组件，可返回表：

```lua
return { translator = ..., filter = ... }
```

在 YAML 中以 `*module*translator` 引用表中的 `translator` 字段。
