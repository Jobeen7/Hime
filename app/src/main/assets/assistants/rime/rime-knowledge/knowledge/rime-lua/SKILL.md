---
name: rime-lua
description: 写或调试 Rime Lua 组件的路由与检查表。用于 lua_processor、lua_segmentor、lua_translator、lua_filter、模块返回形态、init/fini/func 生命周期、env 状态、yield 语义、通知器清理、Candidate/ShadowCandidate、Component 包装、Memory、CommitHistory、Projection、LevelDb 与随附的 librime.lua 类型标注。需要签名与示例时加载 references/full-reference.md。
resources:
  - assets/librime.lua
---

# Rime Lua

## 本技能的用法

用本技能写 Rime Lua 实现或调试。把本文件当作决策检查表；需要函数签名、详细示例与对象用法时加载 [full-reference](references/full-reference.md)。只在需要确切 API 成员或类型细节时加载 [librime.lua](assets/librime.lua)。

Lua 接口属于另外维护的 Lua 插件，不是核心主线。参考记录的是本地核对过的核心与插件版本；核心 C++ 方法只有在插件导出时才能从 Lua 调用。标注文件是注释辅助，不是完整的接口保证。

| 用户需求 | 组件 |
|-----------|-----------|
| 拦截、消费或改写按键事件 | `lua_processor` |
| 加标签或自定义分段 | `lua_segmentor` |
| 按输入生成候选 | `lua_translator` |
| 修改、重排、注释或删除已有候选 | `lua_filter` |

## 组件形态

Lua 模块可以返回函数或带生命周期的表：

```lua
local M = {}

function M.init(env)
  env.config = env.engine.schema.config
end

function M.func(...)
  -- 组件逻辑
end

function M.fini(env)
  if env.conn then env.conn:disconnect() end
end

return M
```

规则：

1. 实例状态放在 `env` 上，不放在模块全局变量里。
2. 用 `env.name_space` 取每个实例的 YAML 命名空间。
3. 在 `fini` 里断开通知器连接并关闭自己拥有的数据库。释放自己持有的 Memory 或 Component 句柄；它们的 `disconnect()` 是资源清理，不是通知器断开（见 full-reference）。
4. 翻译器与过滤器组件用 `yield(cand)` 输出，不用返回值。
5. `init`／`fini` 是可选的普通函数，以 `env` 为参数调用，不带表的 `self`。不要依赖 `fini` 来清理失败的 `init`。

## 返回值与输出

| 组件 | 主函数 | 输出 |
|-----------|---------------|--------|
| `processor` | `func(key_event, env)` | `0` 拒绝，`1` 接受，`2` 无操作 |
| `segmentor` | `func(segmentation, env)` | `true` 尝试当前位置的下一个分段器；`false` 停止该内层链 |
| `translator` | `func(input, segment, env)` | 一次或多次 `yield(Candidate(...))` |
| `filter` | `func(input, env, candidates)` | 遍历上游并 `yield` 保留或改过的候选；不用的第三个参数可以省略 |

确切签名与示例见 [full-reference](references/full-reference.md)。

## schema 里的引用形式

Lua 组件引用在 `schema.yaml` 里配置：

```yaml
engine:
  translators:
    - lua_translator@func_name
    - lua_translator@*module_name
    - lua_translator@*module_name@namespace
    - lua_translator@*pkg.module*subtable*translator@namespace
```

开头的 `*` 调用 `require`；模块名里的点按 Lua 包路径走。后面的 `*` 分隔符选取嵌套表字段。尾部的 `@namespace` 与该遍历无关；没有它时，`env.name_space` 是整个 Lua 标识（例如 `*module_name`），不会自动变成 `translator`。

如果问题是组件接线而不是 Lua 代码，用 `rime-gears`。

## 调试检查表

改代码之前检查：

1. 查用户与共享数据目录：插件先加载用户 `rime.lua`，否则加载共享 `rime.lua`，并把两个目录的 `lua/?.lua` 与 `lua/?/init.lua` 都加到模块搜索路径前面。
2. YAML 引用与全局函数或模块路径完全一致。
3. 模块返回预期的函数或表。
4. 候选起止位置用 `segment.start` 与 `segment._end`。
5. 候选写入取决于动态类型：`text` 只有简单候选可写；`comment`／`preedit` 在简单候选与词组或整句上可写。用 `ShadowCandidate` 包装要改文字或注释的候选；其他设置方式各不相同（见 full-reference）。
6. 日志显示 Lua 文件是已加载还是报错。
7. 把修改后的标签集合赋回 `seg.tags`；`seg.tags` 是副本，没有设置方法。输入不变但必须保留时用 `proj:apply(input, true)`。
