---
name: rime-workflow
description: Rime 配置、方案、词典、部署、调试或同步任务的起点。提供核心引擎流程、目录模型、补丁规则、重新部署检查表，以及到各 Rime 专长技能的路由。只在需要日志位置、故障排查命令或同步设置细节时加载 references/operations.md。
---

# Rime 工作流

## 本技能的用法

把本技能当作第一个 Rime 技能。它应回答“这个问题在 Rime 里属于哪里”，再路由到更窄的技能。

| 任务 | 下一个技能 |
|------|------------|
| 创建或重组输入方案 | `rime-schema` |
| 检查处理器、分段器、翻译器、过滤器、标签或组件顺序 | `rime-gears` |
| 编辑 `speller/algebra`、`preedit_format` 或 `comment_format` | `rime-spelling-algebra` |
| 写或调试 `lua_processor`、`lua_segmentor`、`lua_translator` 或 `lua_filter` | `rime-lua` |
| 安装、更新或打包方案 | 宿主的方案安装流程（本知识库不含桌面端包管理器技能） |
| 配置宿主界面、应用选项、字体或颜色 | 宿主设置（不在本技能范围内） |

日志、平台路径、常见故障排查或同步设置见 [operations](references/operations.md)。

## 先检查

在提议修复之前，先确定：

1. 宿主平台与前端类型，不要假定某个前端的默认路径；
2. 相关文件在用户数据目录、共享数据目录，还是已部署的 `build/` 输出里；
3. 改动是否属于 `<名称>.custom.yaml`，而不是上游或默认文件；
4. 配置或词典改动是否已重新部署，Lua 或转换配置改动是否需要相关插件或前端重新加载资源；
5. 日志里是否有相关的 `ERROR` 或 `WARNING` 行。

## 引擎流程

Rime 按以下顺序处理输入：

1. `processors` 按顺序接收每个按键事件：接受会消费该键，拒绝会结束该处理器链，无操作则继续。
2. 上下文更新通知会重建组字；选项变化也可以刷新未确认的组字。
3. `segmentors` 把 `context.input` 切成段并附加标签。
4. `translators` 查询带标签的段并惰性产生候选。
5. 翻译按惰性合并方式比较候选质量来合并，但翻译可以改写比较规则。
6. `filters` 变换、注释、删除、重排或去重候选。

如果问题在某个具体组件，路由到 `rime-gears`。

## 数据目录

核心使用以下可配置的数据根目录：

| 目录 | 作用 |
|-----------|------|
| 共享数据目录 | 打包的资源；用户数据目录缺少来源时回退到这里 |
| 用户数据目录 | 用户方案、`default.yaml`、`*.custom.yaml`、词典、Lua 脚本、用户数据 |
| 暂存目录 | `__patch`／`__include` 展开后生成的 YAML 与编译后的词典；默认在 `<用户数据目录>/build` |
| 预编译数据目录 | 已部署资源在暂存目录缺失时的回退；默认在 `<共享数据目录>/build` |

前端通过 traits 传入 `shared_data_dir` 与 `user_data_dir`；也可以改写 `staging_dir` 与 `prebuilt_data_dir`。先查这些实际根目录，再假定平台相关的安装路径。对部署后的行为按解析后的输出调试，不只看源 YAML。典型产物是 `<schema_id>.schema.yaml`、`<词典名>.table.bin`、`<词典名>.reverse.bin` 与 `<prism 名>.prism.bin`；`translator/prism` 默认用词典名。包会增加自己的 `.table.bin` 文件。

构建 librime 本身的 CMake 构建目录与这些运行时数据根目录是分开的。启用数据构建时，预设 YAML 安装到构建安装目录下的数据目录；这不决定某个前端的运行时数据目录。

## 方案基础

一个自定义方案通常需要：

1. `<schema_id>.schema.yaml`
2. 从源码构建静态词典时需要 `<词典名>.dict.yaml`；不需要词典的翻译器不用它，兼容的预编译词典可以重用
3. 在有效 `default.yaml` 里加一条，通常通过 `default.custom.yaml` 打补丁：

```yaml
patch:
  schema_list:
    - {schema: luna_pinyin}
    - {schema: my_schema}
```

方案结构、翻译器选择、词典格式与完整示例用 `rime-schema`。

## 补丁规则

优先用用户补丁，而不是直接改共享或默认文件。

部署配置编译器支持 `__include` 与 `__patch`；只按原始 YAML 加载不会展开它们。对没有显式根 `__patch` 的方案，自动打补丁等价于：

```yaml
__patch: <schema_id>.custom:/patch?
```

这也适用于其他已编译配置资源及其依赖：`default.yaml` 用 `default.custom.yaml`，`<schema_id>.schema.yaml` 用 `<schema_id>.custom.yaml`。以 `.custom` 结尾的资源除外。显式根 `__patch` 会取消这个自动补丁，因此需要时自己把自定义补丁引用写进去。`?` 表示该引用可选。

用户覆盖通常放在 `<schema_id>.custom.yaml`：

```yaml
patch:
  translator/enable_user_dict: false
  menu/page_size: 9
```

指令语法：

- `__include: other:/node` 包含一个被引用节点；`__include: local/node` 指当前资源。外部资源的 `.yaml` 后缀可选。
- `__patch: other:/patch` 套用一个被引用的补丁映射。字面映射也可以：`__patch: {menu/page_size: 9}`。
- `__patch: [first:/patch, second:/patch, {menu/page_size: 9}]` 按列表顺序套用补丁。`__include` 本身只接受单个标量引用，不接受这样的列表。
- 在一个节点处，子依赖先解析，再包含，再打补丁。不要依赖同一个补丁映射内重叠键的顺序；需要有序操作时用分开的列表项。

引用路径从被引用资源的根开始。斜杠分隔的编辑路径在补丁映射内遍历；`__include` 旁边合并的普通映射键是字面键，只有可识别的后缀运算符例外。要改嵌套的被包含设置，用嵌套映射或 `__patch`。

替换、合并与追加规则：

| 上下文／形式 | 行为 |
|----------------|----------|
| 补丁映射内的普通 `key/path: value` | 替换被寻址的节点，包括整个映射或列表；替换可以改变叶子类型 |
| `__include` 旁边的字面键 | 把映射递归合并进被包含的树；普通标量或列表值替换对应节点 |
| `key/=: value` | 在包含或树合并时强制替换 |
| `key/+: [元素]` | 追加列表元素，不去重 |
| `key/+: {条目}` | 递归合并映射条目 |
| `key/+: 文本` | 串接标量字符串表示 |
| `key/0+: [元素]`、`key/2+: [元素]` | 在已有列表的从 0 起算位置插入元素；位置等于列表长度时追加，超出长度且输入非空时失败 |
| `list/@0: value`、`list/@last: value` | 替换列表元素 |
| `list/@next: value`、`list/@before 0: value`、`list/@after last: value` | 用列表路径追加或插入一个元素 |
| 普通补丁 `key: null` | 清除被寻址的节点；输出的映射会省略 null 条目 |

追加要求类型兼容（标量对标量、列表对列表）；映射合并要求可遍历的映射结构。缺失的目标可以创建，列表追加可以把空节点变成列表。追加或合并时的 null 值让已有目标保持不变。`__append` 与 `__merge` 是补丁映射或树合并内的当前节点操作；与 `__include` 和 `__patch` 不同，它们不是独立的编译器指令。要追加绑定，例如在 `patch:` 内用 `key_binder/bindings/+: [{when: has_menu, accept: minus, send: Page_Up}]`。

旧版 `import_preset` 是另一条独立规则：编译器导入指定名称的 `key_binder`、`punctuator` 或 `recognizer` 节。本地 `key_binder/bindings` 会追加到预设绑定之后；这不是补丁里替换列表的通用规则。

## 重新部署检查表

改动后重新部署并检查：

1. YAML 能解析，没有缩进或引用错误。
2. 方案出现在启用的方案列表里。
3. 方案 ID 解析到预期的方案文件；词典资源、源文件基本名与头部 `name` 一致。核心不强制命名正则，也不显式校验这些相等关系。
4. 词典编译在实际暂存或预编译根目录里产生或重用了预期的 `.table.bin`、`.reverse.bin` 与 `.prism.bin` 资源。
5. 自定义补丁出现在解析后的 `<schema_id>.schema.yaml` 与 `default.yaml` 输出里。不要把生成的输出当作持久修复来改。
6. 相关日志里没有新增的 `ERROR` 或 `WARNING` 行。
