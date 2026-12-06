---
name: rime-schema
description: 创建、编辑或诊断 Rime 输入方案的路由与检查表。覆盖 schema.yaml/dict.yaml 的关系、方案元数据、开关、引擎组件选择、speller/translator 选择、反查、选单与验证步骤。需要详细 YAML 示例、选项表与完整音节／码表方案时加载 references/full-reference.md。
---

# Rime 方案

## 本技能的用法

当用户新建或修改 Rime 输入方案时使用本技能。把 `SKILL.md` 当作方案规划检查表；只需要确切的 YAML 示例或选项细节时加载 [full-reference](references/full-reference.md)。

| 方案类型 | 主翻译器 | 词典编码形态 |
|-------------|----------|-----------------------|
| 拼音、粤拼、注音等音节型方案 | `script_translator` | 音节之间用空格分隔，例如 `zhong wen` |
| 仓颉、五笔、笔画等码表型方案 | `table_translator` | 编码视为整体，通常不用空格 |
| 最小冒烟测试或回声方案 | `echo_translator` | 不需要词典 |

## 必需文件

把自定义方案源文件放在 Rime 用户数据目录。核心查找源文件时先查该目录，再回退到共享数据目录；已安装的包可能提供共享源文件或预编译词典。

| 文件 | 用途 |
|------|---------|
| `<schema_id>.schema.yaml` | 方案定义：引擎、拼写器、翻译器、过滤器 |
| `<dict_name>.dict.yaml` | `translator/dictionary` 的来源，从源码编译静态词典时使用 |

命名与加载检查：

1. 保持 `schema/schema_id` 与 `<schema_id>.schema.yaml` 及配置的方案 ID 一致。核心按 ID 解析文件；它不强制小写命名正则，也不显式比较源文件基本名与元数据。
2. 保持 `translator/dictionary`、`<dict_name>.dict.yaml` 与其头部 `name` 一致。这是加载约定，不是显式相等检查：翻译器按资源选择，而头部 `name` 也选择词条来源。方案 ID 与词典 ID 不必相等。
3. 通过有效 `default.yaml` 里的 `schema_list` 启用方案，通常用 `default.custom.yaml`。
4. 改动后重新部署。

## 方案构建顺序

1. 选 `schema_id`、显示名、版本与依赖。
2. 选开关，例如 `ascii_mode`、`full_shape`、`simplification` 与 `ascii_punct`。
3. 选引擎模板：
   - 音节型：`script_translator` 加 `speller/algebra`；
   - 码表型：`table_translator` 加 `speller/max_code_length` 与可选的词典头部 `encoder`；
   - 测试：`echo_translator`。
4. 配置 `speller`。
5. 配置翻译器命名空间与词典。
6. 添加 `punctuator`、`key_binder`、`recognizer`、`menu` 与过滤器。
7. 用部署日志与暂存目录里的部署文件验证，并考虑回退到预编译数据目录。

## 典型引擎模板

音节型方案通常从以下配置起步：

```yaml
engine:
  processors: [ascii_composer, recognizer, key_binder, speller, punctuator, selector, navigator, express_editor]
  segmentors: [ascii_segmentor, matcher, abc_segmentor, punct_segmentor, fallback_segmentor]
  translators: [punct_translator, script_translator]
  filters: [simplifier, uniquifier]
```

码表型方案通常从以下配置起步：

```yaml
engine:
  processors: [ascii_composer, key_binder, speller, punctuator, selector, navigator, express_editor]
  segmentors: [ascii_segmentor, abc_segmentor, punct_segmentor, fallback_segmentor]
  translators: [punct_translator, table_translator]
  filters: [uniquifier]
```

需要确切的多行示例时加载 [full-reference](references/full-reference.md)。

## 跨技能路由

| 需求 | 用 |
|------|-----|
| 确切的组件行为或选项 | `rime-gears` |
| `speller/algebra`、`preedit_format`、`comment_format` 规则 | `rime-spelling-algebra` |
| Lua 处理器、分段器、翻译器或过滤器 | `rime-lua` |
| 安装方案包 | 宿主的方案安装流程（本知识库不含桌面端包管理器技能） |
| 宿主外观或应用行为 | 宿主设置（不在本方案技能范围内） |

## 验证检查表

在认定方案修复完成之前检查：

1. YAML 缩进用空格，不用 Tab。
2. 方案 ID 与其方案资源名一致；词典引用与其来源或头部名一致。不要要求方案 ID 与词典 ID 相同。
3. 引擎组件顺序符合预期。
4. 分段器产生的标签与翻译器或过滤器的 `tag`／`tags` 匹配。
5. 有效部署的 `default.yaml` 在 `schema_list` 里包含该方案。
6. Rime 已重新部署，日志里没有相关的 `ERROR` 或 `WARNING` 行。

## 完整参考

需要以下内容时加载 [full-reference](references/full-reference.md)：

- 完整的顶层 `schema.yaml` 结构；
- 完整的元数据、开关、拼写器、翻译器、标点、按键绑定、识别器、反查或选单示例；
- `dict.yaml` 头部信息、列定义、词条格式、导入表或编码器规则；
- 完整的音节型与码表型方案示例；
- 常见错误表。
