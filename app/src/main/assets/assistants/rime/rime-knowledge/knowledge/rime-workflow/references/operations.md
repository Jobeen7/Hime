# Rime 操作参考

只在任务需要日志位置、故障排查命令或同步设置细节时加载本文件。

以下核心行为以 librime 的公开实现为准。源码路径相对于 librime 仓库；前端默认值须另行核实。

## 日志位置

本核心在启用日志构建时使用日志库。前端通过 traits 的应用名、最低日志级别与日志目录传给初始化入口。核心只在提供应用名时才在那里初始化日志；旧版日志初始化入口是另一个已废弃的入口。重复初始化日志不会重新配置已有日志器。

| 核心设置 | 本版本行为 |
|--------------|---------------------------|
| 日志目录为空 | 先试系统临时目录，再试当前工作目录，在第一个能打开全部级别文件的目录停下 |
| 日志目录非空 | 试该目录，按需创建；对显式指定的目录没有额外的目录回退 |
| 日志目录为空字符串或没有可用的文件接收器 | 非 Android 构建输出到标准错误；Android 用系统日志，可选标准错误镜像 |
| 最低日志级别 | 0：信息，1：警告，2：错误，3：致命 |

文件名为 `<应用名>.<年月日>.<进程号>.<信息|警告|错误|致命>.log`。名为 `<应用名>.信息`、`<应用名>.警告` 等的链接在链接创建成功时指向已打开的文件；Windows 在符号链接失败时尝试硬链接。信息文件也会收到更高级别的消息，受最低日志级别限制。初始化后的日志器用带括号级别名的完整格式，不保证以 `I`／`W`／`E` 开头。初始化之前的日志回退到简短的标准错误格式；禁用日志的构建没有核心日志输出。

各前端自行决定自己的日志位置，须查该前端实际的初始化参数或已安装的前端文档。本核心本身不能确定某个前端的默认日志位置。框架或前端日志也可能与 librime 日志分开。

## 常用搜索

```bash
# 错误与警告
grep -Ei '\[(warning|error|critical)\]|^[EWF][[:space:]]' "$RIME_LOG"

# 部署与构建消息
grep -Ei 'deploy|build|load' "$RIME_LOG"

# 某个方案或词典
grep -E 'luna_pinyin|schema_id' "$RIME_LOG"
```

先把 `RIME_LOG` 设为实际日志文件或级别链接；它是这些示例用的 shell 变量，不是核心环境设置。若前端替换了格式，相应调整级别过滤条件。

## 常见问题

| 现象 | 检查 |
|---------|-------|
| 配置改动没有效果 | 重新部署，再检查解析后的暂存或预编译 YAML；查显式根 `__patch` 是否取消了自动自定义补丁 |
| 方案不出现 | 有效部署的 `default.yaml` 的 `schema_list`、方案资源文件名或 ID、YAML 解析错误 |
| 候选为空 | 词典资源与来源或头部一致性、码表与 prism 输出、拼写代数、分段标签与日志；核心没有显式的词典名相等检查 |
| 用户 `build/` 里没有词典二进制文件 | 实际暂存目录、预编译数据目录回退、配置的 prism 名、是否重用了预编译资源 |
| 包里的词无法输入 | 显式编码必须用主词典的音节表；只有需要自动编码的词条才要求包及其导入里有可用的词或编码映射。按每个包查错误，不只看整体部署状态 |
| 开关状态记不住 | `reset` 在引擎初始化或套用方案时生效；持久化取决于 `switcher/save_options` 与保存的 `user.yaml` 值。选单操作可以保存它们；任意选项改动不会自动保存 |
| Lua 代码不运行 | 先确认 Lua 插件可用，再查它自己的加载规则与 YAML 引用；核心本身不定义 Lua 文件布局或重载行为 |

## 同步设置

核心直接从 `<用户数据目录>/installation.yaml` 读取同步设置；这不是编译配置或自定义补丁路径。

设置与范围：

1. 每个安装的 `installation_id` 保持唯一稳定。缺失或为空时核心生成一个 UUID；不必换成描述性平台名，两个设备用同一平台名会在备份目录里冲突。
2. `sync_dir` 设为一个由外部文件同步服务共享的目录的具体路径。缺失时核心默认用 `<用户数据目录>/sync`。它不展开 shell 变量或 `~`，也不把文件上传到云服务商。
3. `backup_config_files` 默认 true。设为 false 会跳过配置文件备份任务；用户词典同步仍运行。备份只复制顶层 `.yaml` 与 `.txt` 文件，跳过带自定义标记的已生成或已定制 YAML（`.custom.yaml` 除外），不递归子目录，也不备份全部 Lua、转换配置或二进制数据。
4. 通过前端支持的命令或同步用户数据接口触发同步，须在部署器组件可用之后调用。实现会清空全部会话，把安装更新、配置文件备份与用户词典同步排队，再开始维护。启用线程时，它的返回值报告工作已开始，不是任务完成；检查部署通知（开始、成功、失败）与日志，必要时等待维护线程结束。禁用线程的构建同步执行任务并返回合并结果。

配置备份写入 `<同步目录>/<安装 ID>/`；核心不会自动把这些 YAML 备份合并回另一台安装。用户词典同步枚举本地已有的用户词典。对每个名称，同步合并各安装子目录里匹配的 `<词典名>.userdb.txt` 快照并写出新的本地快照。只在远端快照里有的词典不会自动枚举为新的本地词典。

典型同步目录形态：

```text
RimeSync/
├── installation1/
│   ├── *.yaml                 # 可选的顶层配置备份
│   ├── *.txt                  # 可选的顶层文本备份
│   └── <dict_name>.userdb.txt  # 用户词典快照
└── installation2/
    └── <dict_name>.userdb.txt
```

## 核心源码核对点

| 主题 | 源码／函数 |
|-------|-------------------|
| 运行时根目录与安装目标 | `src/rime/setup.cc`：`SetupDeployer`；`src/rime/service.cc`：`CreateResourceResolver`、`CreateDeployedResourceResolver`；`CMakeLists.txt`：数据构建安装规则 |
| 自动补丁范围 | `src/rime/config/auto_patch_config_plugin.cc`：`AutoPatchConfigPlugin::ReviewCompileOutput` |
| 包含、补丁、替换、追加与合并 | `src/rime/config/config_compiler.cc`：`ParseInclude`、`ParsePatch`、`IncludeReference::Resolve`、`PatchLiteral::Resolve`、`EditNode`、`AppendToList`；`src/rime/config/config_data.cc`：`TraverseCopyOnWrite`、`ResolveListIndex`；`test/config_compiler_test.cc`：`RimeConfigMergeTest` |
| 引擎更新与候选排序 | `src/rime/engine.cc`：`ConcreteEngine::ProcessKey`、`OnContextUpdate`、`OnOptionUpdate`；`src/rime/translation.cc`：`Translation::Compare`、`MergedTranslation::Elect` |
| 旧版预设行为 | `src/rime/config/legacy_preset_config_plugin.cc`：`LegacyPresetConfigPlugin::ReviewLinkOutput` |
| 日志接口与文件选择 | `src/rime_api_impl.cc`：`RimeSetup`；`src/rime/setup.cc`：`SetupLogging`；`src/rime/logging.cc`：`CandidateDirectories`、`BuildLogger`、`CreateFileSink`、`RefreshSymlink`、`InitializeLogging` |
| 同步设置与配置备份 | `src/rime/lever/deployment_tasks.cc`：`InstallationUpdate::Run`、`BackupConfigFiles::Run`；`src/rime/deployer.cc`：`Deployer`、`user_data_sync_dir` |
| 同步执行与词典快照 | `src/rime_api_impl.cc`：`RimeSyncUserData`；`src/rime/deployer.cc`：`StartMaintenance`、`Run`；`src/rime/lever/user_dict_manager.cc`：`SynchronizeAll`、`Synchronize`、`Backup`；`src/rime/dict/user_db.cc`：`UserDb::snapshot_extension` |
