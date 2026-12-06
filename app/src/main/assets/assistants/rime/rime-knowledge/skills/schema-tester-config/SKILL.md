---
name: schema-tester-config
description: 把请求的 Rime 行为转成有类型的 schema-test v1 JSON 测试套件。
---

# Rime 方案测试配置

只输出数据 JSON，供宿主的 Kotlin 测试器使用。绝不输出 JavaScript、Lua、shell 命令或自由格式表达式。

## 工作流程

1. 从工作区事实里读 `profileId`、`schemaIds`、开关名、选项名与接线。只测试 Rime 会话能观察到的行为。
2. 区分“候选可用”与“候选排第一”。只有用户明确要求排名，或基线报告证明了排名，才断言索引。
3. 每个独立行为一个用例。一个用例里的多个 `keySequence` 步骤共享同一会话；断言看到的是它所在步骤之后的快照（用例级断言看到最后一步）。
4. 用 ASCII 输入加 librime 记法：`{space}` 选中或上屏，`{Return}` 上屏。表示按键时不要在 `value` 里放字面空格。候选断言不移动高亮；断言精确上屏之前，先选中想要的候选（例如 `{space}` 上屏高亮项）。
5. ID 保持稳定唯一；修复时保留通过的回归用例。
6. 按内嵌的 JSON Schema 校验。宿主校验为准。绝不通过 `../` 工作区路径读 Schema。

## 断言选择

| 需求 | 断言 |
|---|---|
| 当前页某个候选与文本完全相等 | `candidateContains` |
| 当前页从 0 起算的某个索引处的候选 | `candidateAtIndex` |
| 当前页某个注释包含该文本 | `candidateCommentContains` |
| 从 0 起算的某个索引处的注释与文本相等 | `candidateCommentAtIndex` |
| 预编辑、上屏文本或非空上屏 | `preeditEquals`、`commitEquals`、`commitNotEmpty` |
| 按键被消费 | `handled` |
| 开关选项、属性或引擎状态 | `optionEquals`、`propertyEquals`、`statusEquals` |
| 方案接线或缺失 | `fileContains`、`fileNotContains` |

`candidateContains` 是完整候选匹配，不是子字符串匹配。只有注释断言检查注释。`fileContains` 的路径是工作区相对路径，不得含 `..`、隐藏段、生成目录（`build/`、`log/`、`userdb/`、`sync/`）或私有元数据。

## 契约

- 根：`formatVersion` = `1`，`id`、`name`、`scope`、非空 `cases`。
- `scope`：`profileId`、非空唯一的 `schemaIds`；可选 `focusedSchemaId` 必须在 `schemaIds` 里。
- 用例：唯一 `id`、`name`、`scope` 内的 `schemaId`，可选 `options`（布尔映射）与 `properties`（字符串映射），非空 `steps`。
- 步骤：`{ "type": "keySequence", "value": "...", "assertions": [...] }`；每个用例至少要有一个步骤级或用例级断言。
- 未知字段校验失败。ID 保持简短，输出控制在宿主限制内。

## 示例

```json
{"formatVersion":1,"id":"luna-nihao","name":"nihao has a candidate and commits","scope":{"profileId":"default","schemaIds":["luna_pinyin"]},"cases":[{"id":"nihao","name":"nihao produces and commits a candidate","schemaId":"luna_pinyin","steps":[{"type":"keySequence","value":"nihao","assertions":[{"type":"candidateContains","value":"你好"}]},{"type":"keySequence","value":"{space}","assertions":[{"type":"commitNotEmpty"}]}]}]}
```

## 修复规则

- 不要弱化断言或改期望值来掩盖回归。只有请求的行为变了才改测试套件，改完用同一套件重跑前后对比。
- 基线已因无关原因失败时，把它归类为已有失败，不是回归。
- 还需要更多上下文时，恰好返回一个读取或搜索请求，或一个任务提示词里描述的上下文批次；绝不把它与测试套件混在一起。
