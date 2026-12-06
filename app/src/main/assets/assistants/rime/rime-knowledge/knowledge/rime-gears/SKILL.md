---
name: rime-gears
description: Rime 引擎组件的参考路由。用于配置或调试 processors、segmentors、translators、filters、formatters、menu 选项、Lua 组件引用、tags、recognizer/matcher 行为、translator 选项、simplifier、反查过滤器或候选流水线顺序。只需要确切的组件选项或示例时加载 references/full-reference.md。
---

# Rime 引擎组件

## 本技能的用法

用本技能判断 Rime 引擎里哪个组件对某个行为负责。主回答聚焦流水线；任务需要确切的选项名、YAML 示例或组件特有的边界情形时才加载 [full-reference](references/full-reference.md)。

以下内置行为以 librime 的公开实现为准。默认值指代码默认值；部署后的方案与预设可以改写它们。本文不据此推定上游最低发行版本，也不保证其他插件构建的行为。

| 用户需求 | 组件范围 |
|-----------|----------|
| 按键被忽略、被消费、被重映射或意外上屏 | `processors` |
| 输入文本没有按预期切分或打标签 | `segmentors` |
| 候选为空、不完整、重复或排序不好 | `translators` 与 `filters` |
| 反查前缀或网址／符号模式失效 | `recognizer`、`matcher`、`affix_segmentor` 及相关 translators/filters |
| Lua 组件引用语法不清楚 | 此处的 Lua 组件语法，实现细节见 `rime-lua` |

## 引擎流水线

Rime 引擎组件在 `schema.yaml` 里配置：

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
    - script_translator
  filters:
    - simplifier
    - uniquifier
```

流水线概要：

1. `processors` 按顺序接收每个按键事件：接受会消费它，拒绝会结束这条常规处理器链，无操作则交给下一个处理器。未被处理的事件在传出之前仍会经过后处理。
2. 上下文更新（包括输入或光标变化）会触发分段与翻译。分段器提出带标签的段；相同范围合并标签，较长的段取代较短的段，返回 `false` 会结束本轮分段。
3. 每个启用的翻译器按段查询并决定是否响应。候选流按惰性方式合并，使用比较规则排序；翻译器列表顺序本身不决定候选顺序。
4. 适用的 `filters` 按配置顺序包裹合并后的流。格式化器在文字上屏时运行，与候选过滤分开。

## 调试检查表

在提议配置改动之前检查：

1. 组件是否在正确的 `engine` 列表里，顺序是否合理？
2. `component@namespace` 里，第一个 `@` 之前是注册的组件类，之后是命名空间，不是第二个类。这个组件真的读那个命名空间吗？若干内置组件用固定路径，例如 `speller` 或 `editor`。
3. 对带标签限制的 `simplifier` 或 `reverse_lookup_filter`，用显式命名空间（例如 `simplifier@conversion` 配 `conversion/tags`）；见参考中关于裸名标签查找的提醒。
4. 分段器产生的标签是不是翻译器或过滤器期望的标签？
5. 问题其实是拼写代数吗？是则用 `rime-spelling-algebra`。
6. 问题是 Lua 实现而不是组件接线吗？是则用 `rime-lua`。

## 重要边界情形

`recognizer` 可以在 `speller` 或编辑器之前接受可打印 ASCII 按键；它不匹配 Backspace、Delete、Return 或释放事件。它的输入追加不调用开始编辑的步骤，因此宽泛的模式可能间接影响后续 Backspace 的行为，绕过了标记先前选段的代码。对表情或英文提示等辅助标签，用单独的 `matcher@namespace` 配 `namespace/patterns`。一个 matcher 最多返回一个匹配模式；标签叠加还取决于相等的段范围与组件顺序。

## Lua 组件语法

本地可用的 Lua 插件实现为全部四类 Lua 组件类支持以下形式；它是独立插件，不是核心版本保证的一部分：

| 语法 | 含义 |
|--------|---------|
| `lua_xxx@func_name` | 调用 `rime.lua` 里的全局函数 `func_name` |
| `lua_xxx@*module_name` | 加载 `lua/module_name.lua`；返回组件函数，或含 `func` 与可选 `init`/`fini` 的表 |
| `lua_xxx@*module_name@ns` | 同一模块，命名空间为 `ns` |
| `lua_xxx@*dir/module` | 加载 `lua/dir/module.lua` |
| `lua_xxx@*mod*table*func@ns` | 使用模块返回表里的嵌套字段 |

函数签名、生命周期、`yield`、候选与 Rime Lua 对象见 `rime-lua`。

## 完整参考

需要以下内容时加载 [full-reference](references/full-reference.md)：

- 内置 processors、segmentors、translators、filters 或 formatters 的选项表；
- 某个组件的具体 YAML 示例；
- 导航绑定与默认继承、ASCII 切换键、词典排除或分段学习；
- OpenCC/simplifier 选项；
- translator 选项细节，例如 `dictionary`、`prism`、`packs`、`spelling_hints` 或 `initial_quality`；
- 关于 `matcher`、`recognizer`、`reverse_lookup_filter` 或 Lua 组件变体的完整说明。
