# Rime Lua 完整参考

## 核对基准

本次只按本地源码核对，版本以实际安装的插件导出表为准：

- librime 核心与 Lua 插件是分开维护的；Lua 名称、参数、返回值与可写字段须以该插件的绑定为准；核心的 C++ 声明本身不能证明 Lua 已导出同名接口。例如本地核心的个别上下文方法并未出现在该插件的 Context 导出表里。这不是所有插件版本、前端发行版或完整标注文件的兼容性保证。

## 资源：librime.lua

[librime.lua](../assets/librime.lua) 是供 lua-language-server 使用的类型标注文件（`---@meta`），辅助补全与类型检查；它不是可执行的实现，也不保证涵盖所有接口或表达所有生命周期、可写性限制。

一般属性名称与方法签名可参照 librime.lua；下文另说明容易被标注掩盖的限制。遇到差异时，请核对实际安装版本的插件导出表与核心实现。

### 配置 lua-language-server

在项目根目录的 `.luarc.json` 中加入：

```json
{
  "workspace.library": ["/path/to/skills/rime-lua/assets"]
}
```

或在编辑器的 lua-language-server 设置中指定 `workspace.library`，指向 `assets/librime.lua` 所在目录。

---

## 组件在 schema.yaml 中的引用语法

详见 **rime-gears** 技能的 Lua 组件引用语法总览，摘要如下：

```yaml
engine:
  processors:
    - lua_processor@func_name          # rime.lua 中的全局函数
    - lua_processor@*module_name       # lua/module_name.lua 模块
    - lua_processor@*module_name@ns    # 指定命名空间（可建立多个实例）
    - lua_processor@*pkg.module*subtable*processor@ns
  translators:
    - lua_translator@*date_translator
  filters:
    - lua_filter@*my_filter
  segmentors:
    - lua_segmentor@*my_segmentor
```

引用分两层解析：核心的票据先拆出组件类别，插件再把其余部分解析为 Lua 标识与可选的 `@ns`。前导 `*` 表示 `require("module_name")`；后续 `*` 才是逐层表字段访问。例如 `*pkg.module*subtable*processor@ns` 取 `require("pkg.module").subtable.processor`，`env.name_space` 为 `ns`。没有前导 `*` 时，首段是 `rime.lua` 设定的全局值，也可再用 `*` 取子字段。

没有尾端 `@ns` 时，命名空间默认是整个 Lua 标识，例如 `func_name`、`*module_name` 或 `*pkg.module*subtable*processor`，不会自动变成 `processor` 或模块文件名。命名空间决定配置路径，和模块子表路径是两回事。

插件依序在用户与共享数据目录的 `lua/?.lua`、`lua/?/init.lua` 搜索，再沿用原有 `package.path`；`pkg.module` 可对应 `lua/pkg/module.lua` 或 `lua/pkg/module/init.lua`。`rime.lua` 则优先加载用户版本，仅在文件不存在时加载共享版本，不会把两者都加载。

---

## 组件函数规范

### 模块结构

模块可返回**函数**（仅 func）或**带生命周期的表**（含 init/fini/func）：

```lua
-- 方式一：直接返回函数（无初始化需求时）
local function translator(input, segment, env)
  -- ...
end
return translator
```

```lua
-- 方式二：返回表（需要 init/fini 时）
local M = {}

function M.init(env)
  -- 在 env 上保存跨调用的状态
  env.config = env.engine.schema.config
  env.my_option = env.config:get_string("my_ns/option") or "default"
end

function M.fini(env)
  -- 清理（断开通知器连接等）
  if env.conn then env.conn:disconnect() end
end

function M.func(...)
  -- 主逻辑
end

return M
```

- 表的 `func` 必须是函数，`init(env)` 与 `fini(env)` 都可选；都以普通函数调用，不会传入表的 `self`，不要用冒号定义
- `env` 在加载函数或模块前建立，即使直接返回函数也可保存实例状态；`init` 的返回值不作为实例使用
- `fini` 在组件析构时调用，不是每次按键、查询或协程结束时调用；初始化失败（含 `init` 抛错或 `func` 无效）时不保证执行，须自行清理已取得的资源
- 状态请保存在 `env` 上，不要用模块级别的全局变量（多命名空间时各实例共用模块但各有自己的 `env`）
- `env.name_space` 是解析后的命名空间，默认值见上节；它不会自动把 YAML 内容复制到 `env`

---

### Processor

```lua
-- function(key_event: KeyEvent, env: Env) -> ProcessResult
function M.func(key_event, env)
  if key_event:repr() == "Return" and env.engine.context:is_composing() then
    env.engine.context:commit()
    return 1  -- 接受：消费此按键
  end
  return 2    -- 无操作：不处理，传给下一个 processor
  -- return 0 -- 拒绝：停止此 processor 链，之后仍可能执行后处理器
end
```

返回值语义：

| 值 | 常量 | 说明 |
|----|------|------|
| `0` | 拒绝 | 停止此 processor 链；本地核心仍会进入后处理器，若仍未接受才回报未处理 |
| `1` | 接受 | 接受并消费此键，后续 processor 不再收到 |
| `2` | 无操作 | 忽略，传给下一个 processor |

插件要求整数返回值；除 `0`、`1` 外的整数也映射为无操作。缺少有效函数或 Lua 调用出错时也是无操作。

---

### Translator

```lua
-- function(input: string, segment: Segment, env: Env)
-- 通过 yield() 产生候选，无需返回值
function M.func(input, segment, env)
  if input ~= "date" then return end

  local date = os.date("%Y-%m-%d")
  yield(Candidate("date", segment.start, segment._end, date, "今日日期"))
end
```

- `yield(cand)` 每次调用输出一个候选，可调用多次
- `segment.start` 和 `segment._end` 是从 0 起算的 UTF-8 字节范围 `[start, _end)`，不是字符序号（`_end` 因 `end` 是 Lua 关键字而加底线）
- `return cand` 不会输出候选；translator/filter 的协程只有 `yield(cand)` 会被取出
- 核心会查询所有启用的翻译器并合并非空结果；不是只有本翻译器没结果才询问下一个

---

### Filter

```lua
-- function(input: Translation, env: Env)
-- 完整签名：function(input: Translation, env: Env, candidates: CandidateList)
-- 通过 yield() 输出处理后的候选
function M.func(input, env)
  for cand in input:iter() do
    if should_keep(cand) then
      -- 可直接传递、修改后传递，或跳过
      yield(cand)
    end
  end
  -- 也可在迭代完后 yield 额外候选
end
```

- `input:iter()` 返回消耗式惰性迭代器，取出当前候选后会推进上游，可能预先触发下一个候选的生成
- 不 yield 某个候选即等于过滤掉它
- 第三个参数是选单持有的候选列表 userdata，不是 Lua 表；不用时可省略函数形参，也不要跨调用保存它
- 修改候选须遵守下节的动态类型可写性限制；不能假定 `cand.comment = ...` 对每种候选都有效
- 表可另提供 `tags_match(segment, env) -> boolean`；否则按 `<env.name_space>/tags` 配置匹配，未配置标签时适用所有分段

---

### Segmentor

```lua
-- function(segmentation: Segmentation, env: Env) -> boolean
function M.func(segmentation, env)
  -- true 尝试同一位置的下一个 segmentor；false 停止这一轮的 segmentor 链
  local start = segmentation:get_current_start_position()
  local input = segmentation.input
  local seg_input = input:sub(start + 1)  -- Lua 字符串从 1 开始，Rime 位置从 0 开始

  if #seg_input == 0 then return true end

  local seg = Segment(start, start + #seg_input)
  seg.tags = Set({"my_tag"})              -- 新分段设定自定义标签
  segmentation:add_segment(seg)
  return false                            -- 核心仍可前进至下一个位置继续分段
end
```

请返回真正的布尔值（Lua 的 `0` 也是真值）。`seg.tags` 读取时会转成集合副本；修改已有标签时，先取出、修改，再指派回 `seg.tags`，没有设置方法。

---

## env 对象

`env` 由 Lua 插件在组件初始化时建立，早于可选的 `init`，生命周期与组件实例一致：

| 字段 | 说明 |
|------|------|
| `env.engine` | `Engine` 对象，可访问 `schema`、`context` 等 |
| `env.name_space` | 此组件实例解析后的命名空间（有 `@ns` 时为 `ns`，默认值见引用语法） |

自定义字段可直接挂在 `env` 上（如 `env.cache = {}`），各实例互不干扰。

---

## Context：返回值与更新

- `ctx:commit()` 返回布尔值；未组字时为 `false`，否则先发出上屏通知再清空上下文并返回 `true`。若需取得本次上屏文字，应在上屏回调内读取，不能等 `commit()` 返回后才读。
- `ctx:get_selected_candidate()` 可能为 `nil`；选单、候选索引从 0 起算，`input`、`caret_pos` 及候选范围使用字节位置。
- 指派 `ctx.input` 会把光标移到输入尾端并发出更新通知；指派 `caret_pos` 也会通知更新。回调中再次修改上下文可能重入，应避免无条件自我触发。
- `clear_non_confirmed_composition()` 移除尾端状态低于已选状态的分段并返回是否改动，但不通知更新；`refresh_non_confirmed_composition()` 仅在确有清除时再发出更新。它们不是无条件重建整份组字。
- `delete_current_selection()` 的 `true` 只表示已发出删除通知，不保证词库中的条目实际删除。
- `composition`、`composition:back()` 等是引擎内部对象的借用接口；不要把分段引用跨越会重建组字的操作保存。`engine:apply_schema(Schema(id))` 会转移新方案的所有权，旧方案或上下文相关的借用值也不能当成永久快照。

Lua 导出使用包装时，不会自动保留 C++ 的默认参数；例如 `ctx:pop_input(1)`、`ctx:delete_input(1)` 应明确传入长度。

---

## 读取 Schema 配置

```lua
function M.init(env)
  local config = env.engine.schema.config
  -- 读取 schema.yaml 中的值
  local page_size = config:get_int("menu/page_size") or 5
  local my_str    = config:get_string("my_translator/option") or ""
  local flag      = config:get_bool("my_translator/enabled")  -- 可能为 nil

  -- 读取列表
  local rules = config:get_list("speller/algebra")
  if rules then
    local proj = Projection(rules)
    env.proj = proj
  end
end
```

`config` 路径使用 `/` 分隔，对应 YAML 的层级结构。

---

## Notifier 订阅

Notifier 用于监听引擎事件，需在 `fini` 中断开连接以避免悬空引用。

```lua
function M.init(env)
  local ctx = env.engine.context

  -- 订阅输入更新事件
  env.conn = ctx.update_notifier:connect(function(ctx)
    -- ctx.input 已更新
    handle_update(ctx, env)
  end)

  -- 订阅选项切换事件（选项更新通知回调多一个 name 参数）
  env.opt_conn = ctx.option_update_notifier:connect(function(ctx, name)
    if name == "ascii_mode" then
      env.is_ascii = ctx:get_option("ascii_mode")
    end
  end)
end

function M.fini(env)
  env.conn:disconnect()
  env.opt_conn:disconnect()
end
```

可用的通知器：

| 属性 | 触发时机 | 回调签名 |
|------|----------|----------|
| `commit_notifier` | 上屏清空组字前 | `fun(ctx)` |
| `select_notifier` | 选择或确认当前候选时 | `fun(ctx)` |
| `update_notifier` | 输入、光标或其他组字状态通知更新时 | `fun(ctx)` |
| `delete_notifier` | 请求删除候选时（不保证删除成功） | `fun(ctx)` |
| `option_update_notifier` | 调用 `set_option` 时（即使值相同） | `fun(ctx, name)` |
| `property_update_notifier` | 调用 `set_property` 时（即使值相同） | `fun(ctx, name)` |
| `unhandled_key_notifier` | 未处理按键时 | `fun(ctx, key)` |

`connect(callback, group?)` 的 `group`（整数）是信号库的调用排序分组，不是互斥锁，也不会取代同组的其他连接。一般可省略。保留 Connection 并明确 `disconnect()`；只把 Lua 变量设为 `nil` 不等于断连。回调的返回值被忽略，不能用 `return false` 阻止其他订阅者执行。

---

## Candidate 类型选择

| 类型 | 构造方式 | 适用场景 |
|------|----------|----------|
| `Candidate` | `Candidate(type, start, _end, text, comment)` | 通用简单候选 |
| `ShadowCandidate` | `ShadowCandidate(cand, type, text?, comment?, inherit_comment?)` | 保留来源候选，覆盖显示文字或注释 |
| `UniquifiedCandidate` | `UniquifiedCandidate(cand, type, text?, comment?)` | 聚合候选；须自行 `append`，构造子不会自行扫描或去重 |
| `Phrase` | `Phrase(memory, type, start, _end, entry)` | 带语言与词条信息；输出时用 `yield(phrase:toCandidate())` |

经 `Candidate` 接口赋值时：

| 字段 | 有效的动态类型 |
|------|----------------|
| `type`、`start` / `_start`、`_end`、`quality` | 所有候选 |
| `text` | 仅简单候选（即 `Candidate(...)` 产生的候选） |
| `comment`、`preedit` | 简单候选、词组及其子类整句 |

其余类型的这些 `text` / `comment` / `preedit` 赋值会被静默忽略；影子或聚合候选并非所有字段都只读。若要为包装候选改文字或注释，请再构造 ShadowCandidate。`type` 必填；省略或空的文字沿用原文，默认 `inherit_comment=true` 且注释为空时沿用原注释。要清空注释，使用 `ShadowCandidate(cand, cand.type, "", "", false)`。影子候选的 preedit 总是取自来源，没有独立的 preedit 设置方法。

`cand:get_dynamic_type()` 返回 `"Sentence"` / `"Phrase"` / `"Simple"` / `"Shadow"` / `"Uniquified"` / `"Other"`，可用来判断候选来源。

`cand:get_genuine()` 在最外层为聚合候选时取第一个来源，再递归去除影子包装；`get_genuines()` 对最外层聚合候选的所有来源执行去除影子包装。这不是任意顺序、任意层次的全包装展开；例如影子候选包住聚合候选时仍会得到内层聚合候选。

`to_phrase()` / `to_sentence()` 是动态转型，失败返回 `nil`，不会替你拆包；必要时先按包装结构取出来源。词组或整句的 Lua userdata 和 Candidate 不同，传给需要 Candidate 的接口时先 `toCandidate()`。词组借用 Memory 的语言，不能让它或其包装候选活得比所属 Memory 或词库资源更久。

---

## Component 动态建立组件

在 Lua 中可动态建立内置 C++ 组件实例：

```lua
function M.init(env)
  -- 在当前引擎下建立一个 script_translator 实例
  env.translator = Component.ScriptTranslator(
    env.engine, env.name_space, "script_translator"
  )
end

function M.func(input, segment, env)
  local translation = env.translator:query(input, segment)
  if not translation then return end
  for cand in translation:iter() do
    yield(cand)
  end
end
```

`Component.Processor` / `Component.Segmentor` / `Component.Translator` / `Component.Filter` 也可用于包装任意已注册的组件类别。

以上构造子支持 `(engine, namespace, klass)` 与 `(engine, schema, namespace, klass)`；通用工厂找不到类别时可返回 `nil`，使用前须检查。持有的 ScriptTranslator/TableTranslator 与 Memory 类似，`disconnect()` 只是清除词库或语言资源，并非断开核心 Memory 的内部通知连接；在 `fini` 释放持有的引用，也不要继续使用依赖该资源的候选。

---

## Memory：词库查询与用户词库

```lua
function M.init(env)
  -- 使用当前方案的词库
  env.mem = Memory(env.engine, env.engine.schema)
  -- 注册同语言词组或整句的记忆回调，明确执行词库更新
  env.mem:memorize(function(commit_entry)
    for _, entry in ipairs(commit_entry:get()) do
      log.info("committed: " .. entry.text .. " " .. entry.custom_code)
    end
    return commit_entry:update(1)
  end)
end

function M.func(input, segment, env)
  -- 查询词库（predictive=false, limit=100）
  if env.mem:dict_lookup(input, false, 100) then
    for entry in env.mem:iter_dict() do
      local cand = Phrase(env.mem, "word", segment.start, segment._end,
                          entry):toCandidate()
      cand.quality = entry.weight
      yield(cand)
    end
  end
end

function M.fini(env)
  env.mem:disconnect()
  env.mem = nil
end
```

`Memory(engine, schema, namespace?)` 的命名空间默认为 `translator`，不是 `env.name_space`；只有把词库配置放在自定义命名空间时才传入该字符串。`dict_lookup` / `user_lookup` 返回是否找到条目，先查询才可用对应的 `iter_dict` / `iter_user`；新的查询会换掉 Memory 内保存的迭代器。`dict_lookup` 的 `limit=0` 表示不限制展开搜索。

`memorize(callback)` 只注册回调，没有返回值；回调则须返回布尔值。返回 `true` 不会自动写入词库，须明确调用 `commit_entry:update(...)` / `update_entry(...)` 或其他更新方法。核心仅对可写用户词典与同语言、可识别的词组或整句产生这类上屏条目；任意简单候选不会自动学习。上屏条目及 `get()` 返回的词条是回调期间借用的数据，不要保留到之后使用。

此插件的 `Memory:disconnect()` 只重置词典、用户词典与语言引用，没有断开核心的上屏、删除与未处理按键连接；真正断连在核心 `Memory` 析构时。在 `fini` 清除自有通知器与 Memory 引用，并确保依赖其语言的词组不再被使用；不能把 `disconnect()` 当作可继续使用 Memory 的取消订阅。

---

## CommitHistory

`env.engine.context.commit_history` 最多保留 **20 条**上屏记录，包含组字提交及未处理的可打印 ASCII 按键（直通类型），不是单纯的 20 次上屏。未带修饰键的 BackSpace/Return 会清空它；一次组字也可能拆成多条记录。

```lua
local history = env.engine.context.commit_history
local last = history:back()          -- 上屏记录 | nil
if last then
  log.info(last.text .. " / " .. last.type)
end

-- 遍历（由新到旧）
for _, record in history:iter() do
  log.info(record.text)
end
```

`iter()` 第一个值是内部迭代器 userdata，并非数字序号；遍历期间不要修改历史记录。`to_table()` 则返回由旧到新的记录副本数组，可用 `ipairs` 取得数字索引。

---

## Projection：拼写运算

```lua
function M.init(env)
  local rules = env.engine.schema.config:get_list("translator/preedit_format")
  env.proj = Projection()
  if rules then
    assert(env.proj:load(rules), "invalid preedit_format rules")
  end
end

function M.func(input, segment, env)
  local display = env.proj:apply(input, true)  -- 无变换时保留原字符串
  -- ...
end
```

也可用 `Projection(rules)`，其中 rules 为配置列表或字符串数组；但构造子不返回加载成败，需检查时应像上例使用 `load` 的布尔值。字符串数组也可直接加载：

```lua
local proj = Projection()
assert(proj:load({"xform/^a$/b/"}))
```

`apply(str, ret_org_str?)` 总是返回字符串。省略第二个参数时，底层套用返回失败（例如无规则命中、空规则或套用失败）会得到 `""`；传 `true` 才保留原输入。这不是单纯的找不到规则时自动返回原文，也不是用布尔值回报成败。

---

## 全局工具

| 对象／函数 | 说明 |
|-----------|------|
| `yield(cand)` | 在 translator/filter 中输出一个候选 |
| `log.info(msg)` | 写入信息日志 |
| `log.warning(msg)` | 写入警告日志 |
| `log.error(msg)` | 写入错误日志 |
| `rime_api` | 取得版本、目录、正则工具等（见 librime.lua） |

---

## 常见示例

### 动态日期翻译器

```lua
local function translator(input, segment, env)
  local map = {
    date = os.date("%Y-%m-%d"),
    time = os.date("%H:%M"),
    week = ({"日","一","二","三","四","五","六"})[tonumber(os.date("%w")) + 1],
  }
  local result = map[input]
  if result then
    yield(Candidate(input, segment.start, segment._end, result, ""))
  end
end

return translator
```

### 修改候选注释的 Filter

```lua
local function filter(input, env)
  for cand in input:iter() do
    if cand.comment == "" then
      -- 包装候选的 comment 设置方法可能无效，建立新的显示包装
      yield(ShadowCandidate(cand, cand.type, cand.text, "[" .. cand.preedit .. "]"))
    else
      yield(cand)
    end
  end
end

return filter
```

### 读取开关状态的 Processor

```lua
local M = {}

function M.init(env)
  local ctx = env.engine.context
  env.ascii = ctx:get_option("ascii_mode")
  env.conn = ctx.option_update_notifier:connect(function(ctx, name)
    if name == "ascii_mode" then
      env.ascii = ctx:get_option("ascii_mode")
    end
  end)
end

function M.fini(env)
  env.conn:disconnect()
end

function M.func(key_event, env)
  if env.ascii then return 2 end  -- 英文模式下不处理
  -- 其他逻辑...
  return 2
end

return M
```

### 使用 LevelDb 持久化自定义数据

```lua
function M.init(env)
  local db = LevelDb("my_plugin_data")
  if db and db:open() then env.db = db end
end

function M.fini(env)
  if env.db then env.db:close() end
end

function M.func(input, segment, env)
  if not env.db then return end
  local value = env.db:fetch("key:" .. input)
  if value then
    yield(Candidate("db", segment.start, segment._end, value, ""))
  end
end
```

---

## 本地源码证据

以下路径相对于此次核对的 librime 工作目录；插件路径属于上述独立版本，不能只用核心主线证明：

| 范围 | 主要证据 |
|------|----------|
| 引用、命名空间、嵌套模块、生命周期 | 核心 `src/rime/ticket.cc`；插件 `src/lua_gears.h` 的 `LuaComponent::Create`、`src/lua_gears.cc` 的 `raw_init`、`src/modules.cc` 的 `lua_init` |
| 返回值、过滤器参数、yield、tags_match | 插件 `src/lua_gears.cc`、`src/lua_gears.h`、`src/lib/lua_templates.h` 的协程恢复；核心 `src/rime/engine.cc` |
| Candidate 可写性与转型、词组转换 | 插件 `src/types.cc` 的候选、词组、整句注册；核心 `src/rime/candidate.{h,cc}`、`src/rime/gear/translator_commons.h` |
| 标签集合副本 | 插件 `src/types.cc` 的分段注册、`src/lib/lua_templates.h` 的集合类型、`src/lib/lua.cc` 的集合注册 |
| Context、通知器、上屏历史 | 插件 `src/types.cc` 的对应注册与原始连接；核心 `src/rime/context.{h,cc}`、`src/rime/commit_history.{h,cc}`；本地信号库的信号模板 |
| Memory/Component 资源与记忆回调 | 插件 `src/types.cc` 的 Memory、CommitEntry 注册、`src/types_ext.cc`、`src/{script,table}_translator.cc`；核心 `src/rime/gear/memory.{h,cc}`、`src/rime/language.h` |
| Projection | 插件 `src/types.cc` 的 Projection 注册；核心 `src/rime/algo/algebra.cc` |
