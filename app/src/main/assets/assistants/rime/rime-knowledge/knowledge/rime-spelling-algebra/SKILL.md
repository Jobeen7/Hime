---
name: rime-spelling-algebra
description: Rime 拼写代数与显示格式的路由与检查表。用于 xlit、xform、erase、derive、fuzz、abbrev、reorder/dedup、derive 的第四参数、Boost.Regex 替换语法、speller/algebra、script_translator 的 canonicalize、translator/preedit_format、translator/comment_format，以及 chord_composer 的 algebra/output/prompt 格式。需要运算符细节与示例时加载 references/full-reference.md。
---

# Rime 拼写代数

## 本技能的用法

当 Rime 任务涉及拼写变换或显示格式时使用本技能。需要确切的运算符语义、Boost.Regex 替换序列与示例时加载 [full-reference](references/full-reference.md)。

先判断规则改的是输入行为还是只改显示：

| 配置节点 | 作用 |
|-------------|--------|
| `speller/algebra` | 改变可接受的拼写，编译后的拼写集合随之变化 |
| `translator/canonicalize` | 在 script_translator 查音节时对输入前缀做规范化；必须与已编译的 prism 保持一致 |
| `translator/preedit_format` | 只改变组字显示 |
| `translator/comment_format` | 只改变候选注释 |
| `chord_composer/algebra` | 把和弦按键映射为拼写 |
| `chord_composer/output_format` | 格式化和弦输出 |
| `chord_composer/prompt_format` | 格式化和弦提示文字 |

## 运算符选择

| 需求 | 运算符 |
|------|----------|
| 按字符逐个转写 | `xlit` |
| 正则改写并丢弃原拼写 | `xform` |
| 删除匹配的拼写 | `erase` |
| 增加别名并保留原拼写 | `derive` |
| 增加带模糊标记的拼写，并附加可信度惩罚 | `fuzz` |
| 增加缩写拼写 | `abbrev` |
| 按指定字符顺序重排每段连续字符，可选去重 | `reorder` / `reorder/.../dedup` |

规则按顺序执行。在 `speller/algebra` 里改动后需要重新部署。

只有编译期的拼写集合投影能为 `derive`/`fuzz`/`abbrev` 保留原拼写。显示格式与 `canonicalize` 每次只处理一个字符串，不能产出别名。`fuzz` 本身不禁止独立输入；script_translator 的 `strict_spelling: true` 只在单个音节占满整个输入时才拒绝非标准拼写。

## 语法提醒

每条规则里，第一个不在小写 ASCII `a`–`z` 范围内的字符就是分隔符，它切分整条规则。这个字符即使加反斜线转义也不能再出现在参数里；需要时换一个分隔符：

```yaml
- xform/^([nl])ue$/$1ve/
- xform|^([nl])ue$|$1ve|
- "xform ^([nl])ue$ $1ve "
```

替换字符串使用 Boost.Regex 语法，包括 `$1`、`$2`、`\u`、`\l`、`\U`、`\L` 与 `\E`。不常见的替换行为先查 [full-reference](references/full-reference.md) 再依赖。

## 调试检查表

1. 先确认规则属于 `speller/algebra`、`preedit_format` 还是 `comment_format`。
2. 检查规则顺序；前面的改写会影响后面的规则。
3. 新旧拼写都要能用时用 `derive`。
4. 旧拼写必须停用时用 `xform`。
5. 依赖模糊或缩写拼写不被独立输入之前，先查 `strict_spelling`；它默认是 false，而且不关闭补全。
6. 用 `reorder` 时，键序与可选的 `dedup` 要在编译期拼写与运行期 `canonicalize` 两边保持一致；不在指定顺序里的字符会分隔各组。
