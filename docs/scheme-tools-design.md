# 方案工具设计文档（§3.2-4，Hime 版）

> 依据：机制笔记 `~/workspace/goals/hime/hidden_files/mechanism-3204-scheme-tools-2026-12-09.md`
> （来源实现：2017 行单 Fragment + 挑取器/目录选择器 + 10 布局 + 23 数据层文件 + 17 测试文件）。
> 本文档是 Hime 落地的设计记录，不是来源设计文档的翻译。

## 1. 落点

- 新包 `com.jobeen.hime.data.scheme`（纯逻辑层）+ 新屏
  `com.jobeen.hime.ui.screen.SchemeToolScreen`（Compose，拆为屏 + 对话框两个文件）。
- 入口接线暂缓：只做逻辑层 + 新页面本体，不改现有设置页/编辑器页，
  不改 `SchemeUpdateScreen`，等 Lee 新设置页时另派。
- FeatureRegistry 登记 `scheme_tools`（SCHEME，PREVIEW）。

## 2. 功能（先做）

| 功能 | Hime 实现 |
|---|---|
| Git 全新/增量拉取 | `SchemeHostClient`（OkHttp，GitHub tree/raw API）+ `SchemeSnapshot`/`SchemeSyncPlanner`/`SchemeDiff` |
| 先对比再挑文件 | `SchemeSelection`（树、默认勾选、A/B 放置、重名改名/跳过）；增量默认只勾新增/修改，全新默认全勾 |
| 暂存校验后原子提交 | `SchemeToolApplier`（下载到暂存盘 → size/sha 校验 → 原子改名；单文件失败收集） |
| 备份/恢复/历史 | `SchemeBackups`（`.backup-时间戳`）、`SchemeHistory`（`.hime-history.json`，30 条） |
| 同步清单 | `SchemeManifest`（`.hime-scheme.json`） |
| 本地状态检查 | `SchemeStatus`（对照清单：改过/缺失/清单外新增） |
| 检测修复（4 动作） | `SchemeChecker` + `SchemeRepair`（CREATE_DEFAULT / APPEND_TO_LIST / REMOVE_FROM_LIST / REMOVE_BOM） |
| 轻量词库自检 | `SchemeSelfCheck`（`translator.dictionary` 与 `import_tables`，只提示） |
| 预选 schema | `SchemeToolFinish`（default.yaml 的 schema_list → 清单 schemaList → 全部 schema；只在无 default.custom.yaml 时写） |
| 失败重试/下载取消 | 结果框“重试失败文件”；busy 遮罩取消并清理未下完文件；同一时间只有一个同步任务 |

## 3. 复用（不重复造）

- 包安装事务：不移植来源 applier；整包换位仍走 `SchemePackageImport.installTransaction`，
  本项的 `SchemeToolApplier` 只做向既有方案目录的逐文件同步（粒度不同，各管各）。
- zip 解压与根查找：复用 `SchemePackageImport.extractZip`（zip-slip 防护、`isProtectedEntry`、
  `stripTopWrapper`、`inheritProtected`）；只移植 `isSchemeRoot`/`findSchemeRoot`（≤3 层）与
  `safeTarget`（canonical 守卫）。
- YAML 键读取：不移植原生桥；`SchemeYamlKeys` 行级读取 + 复用
  `SchemePackageImport.parseSchemaYamlFields` / `parseSchemaListFromCustomYaml` /
  `SchemeDisk.parseDefaultYamlSchemaList` / `buildDefaultCustomYamlContent`。
- 目录管理：目标目录 = `SchemeDirs` 管理的方案目录；`SchemeDirs` 指针/迁移语义不动。
- 原子写：`AtomicFiles.write`（tmp+rename+fsync）。
- 镜像：复用 Hime 现有更新 infra（`UpdateMirror`/`WanxiangUpdateManager`），v1 未接线（见 §5）。

## 4. 与来源不同的口径（有意改动）

1. **UI 以实际提交为准，不按设计文档 §9.10**：来源文档写的是 Preference 动态屏，
   实际提交是 Fragment+XML；Hime 用 Compose 拆分（屏 + 对话框 + 状态），不照搬 2017 行单文件。
2. **R2 已修**：来源增量无差异时静默返回；Hime 版给“已是最新”提示。
3. **R3 说明**：Release 源无 sha，只按大小比对；大小相同内容不同会被判未变化。
   v1 只做 Git 拉取（Release 安装后做），文案不承诺 Release 的内容校验。
4. **R5 文案**：全新拉取确认文案写清“只写勾选文件，其余不动；远端已删默认保留”。
5. **R6 预估**：写入前预估 `写入量 + 备份体积`，不足明确提示需要多少 MB。
6. **落盘文件名改名**：`.bamboo-scheme.json` / `.bamboo-history.json` / `.bamboo-sources.json`
   → `.hime-scheme.json` / `.hime-history.json` / `.hime-sources.json`（§5-5 按建议改）。
7. **来源 `SchemeImport.kt` 改名**：Hime 已有同名文件（zip 多目录导入），来源的
   “外部目录复制进方案目录”落为 `SchemeDirImport`，不得覆盖现有文件。
8. **同步后不自动部署**：只写清单/历史/自检/预选，用户去方案包管理确认并切换。
   修复写入后不直接调部署（部署归输入法服务/引擎指纹流），结果文案写“重启输入法后生效”。
9. **预选写盘收敛**：只在目标目录尚无 default.custom.yaml 时写；已有用户定制文件原样保留。

## 5. 未决点（须 Lee 定，不由工人自决；逐条回应）

1. **内置清单内容**：`assets/scheme-catalog.json` 里 6 条的 `repo` 目前是 `placeholder/...`
   占位符（机制笔记只给了条目 id，未给真实 owner/repo，不编造）。提供哪几个方案、走哪些仓库、
   默认分支与 `exclude`/`synthesizeDefault`/`schemaList`（五笔的 5 项 id 亦未给）待 Lee 定；
   定之前拉取会报 HTTP 404，数据层与界面不受影响。
2. **远程清单刷新**：v1 砍掉，只读 assets；刷新地址未定。
3. **Token 策略**：v1 只支持公开仓库（token 默认空串，不存 token、不设入口）；
   私有仓库/限流时是否加 token 设置待定。
4. **Gitee**：后做；Hime 更新 infra 现为 GitHub 方向。
5. **落盘文件名**：已按建议改 `.hime-*`（见 §4-6），无功能影响。
6. **同步后是否自动部署**：沿用来源口径，不自动部署（见 §4-8）。
7. **Release 多变体组合**：未做，落盘目录结构未定；Release 安装本身亦在后做清单里。

## 6. 后做（不在本批）

Release 包安装、自定义仓库（探测 + 持久化）、Gitee、镜像开关接线、远端已删文件删除
（默认保留；`SchemeToolApplier.deleteRelative` 已备好安全删除原语）、进页面自动检查更新、
远程清单刷新、多变体组合安装。

## 7. 风险（来源笔记 R1–R9 的 Hime 回应）

- R1 单文件过大：Compose 屏 + 对话框拆分，屏约 600 行，对话框约 400 行。
- R2 静默无差异：已修，给“已是最新”提示（测试覆盖：规划器空写集 + 界面分支）。
- R3 Release 无内容校验：v1 不做 Release；做时改用 sha256 快照或文案说明。
- R4 Gitee size 缺失：Gitee 未做；做时保留 size -1 跳过大小比对分支（`parseTree` 已支持）。
- R5 全量重写误解：确认文案已写清（见 §4-4）。
- R6 大包备份成本：写入前预估（`SchemeToolApplier.commit` 的空间检查）。
- R7 行级改写：`patchSchemaList` 保留换行符与缩进；含注释/非常规缩进的 default.yaml 有单测。
- R8 文档与实现不一致：以提交为准，不按来源文档 §9.10 写 Preference 屏。
- R9 并发：单 Job 串行 + 取消清理未下完文件（busy 遮罩取消按钮）。

## 8. 测试

18 个测试文件，110 用例（JUnit4，JVM 不联网，临时目录），覆盖摘要/快照/过滤/规划/
差异/挑取/清单/历史/备份/状态/YAML 键/自检/检测/修复/清单解析/目录导入/zip 根/写入器/
网络解析/收尾。测试本地未跑（本机内存不足，验证走 CI staging），待 CI 验证。
Compose 冒烟与真机逐项（拉取全流程、修复后重部署、取消清理）未验证，列入未核实。
