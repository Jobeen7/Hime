# 巨型文件拆分计划（P3-23）

> 结论先行：这是拆分计划，不是重构开工令。10 个超 2000 行文件目前无行为缺陷，
> 拆分不拦正式版。只按 D8 已验证的路子拆：先抽纯逻辑、行为不变、每抽一处配
> 单测；凡是涉及状态机、生命周期、跨模块共享可变状态的，一律不动，等正式版后
> 再排期。不要按行数硬切、不要为拆而拆。

## 现状（基线 f414bef，`wc -l` 实测）

> 行数为 f414bef 基线时实测（RimeEngine.kt 4300、KeyboardWindowView.kt 3074），后续以 `wc -l` 为准。

| 文件 | 行数 | 形态 | 本轮后 |
| --- | --- | --- | --- |
| `engine/RimeEngine.kt` | 4300 | 单类，100 个成员函数（引擎核心，`grep -cE "^    (override \|private \|internal \|public \|suspend )*fun "` 实测） | 不动 |
| `input/keyboard/window/KeyboardWindowView.kt` | 3074 | 单 View（布局/触摸/背景/面板） | 不动 |
| `data/Symbol.kt` | 2418 | 纯数据表（符号表 + 表情表） | 已拆：表情表 → `data/EmojiData.kt`，本文件 635 行，API 不变 |
| `data/backup/BackupManager.kt` | 2359 | 单例（备份/还原/加密） | 不动 |
| `ui/screen/SchemaSettingsScreen.kt` | 2303 | 单 `@Composable` + 私有子组件 | 不动 |
| `ui/screen/ToolbarScreen.kt` | 2251 | 单 `@Composable` + 15 个私有子组件 | 不动 |
| `input/panel/KawaiiPanel.kt` | 2107 | 单面板类 | 不动 |
| `input/keyboard/key/KeyView.kt` | 2052 | 5 个按键 View 类同文件 | 不动 |
| `base/speech/SherpaSpeechClient.kt` | 2052 | 单例（语音客户端） | 不动 |
| `engine/rime/data/userdict/WebDavSync.kt` | 2008 | 单例（WebDAV 词典同步） | 不动 |

## 已验证的拆法（D8，三处纯逻辑抽取，行为不变）

- `engine/CandidatePrefix.kt`（194 行）← `RimeEngine`
- `data/merge/FloatingCandidateWiring.kt`（93 行）← `MergeWiring`
- `input/keyboard/window/KeyboardWindowPure.kt`（48 行）← `KeyboardWindowView`

三处都在主线在位、有单测覆盖。本计划只复用这一拆法。

## 顺序与拆到哪

1. **纯数据表先拆（已做 1 项）**：`Symbol.kt` 表情表 → `EmojiData.kt`，
   内容逐字不变（除整体缩进与持有者名），`Symbol.Emoji` 入口不动，
   由 `KeyIdReconciliationTest`（7/9 组数断言）、`SymbolSwipeTest`、
   `EmojiContinuousScrollTest` 覆盖。符号表本身不再拆（单表 627 行可接受）。
2. **设置页再拆（下一批）**：`SchemaSettingsScreen`、`ToolbarScreen` 按
   “页内已有私有子组件”拆到同包 sibling 文件（如 `Toolbar*Dialog`、
   `Schema*Content` 各自成文件），只搬组件、不动状态提升与回调签名。
   风险低：Compose 子组件本就是纯函数，搬家不改行为。
3. **单例对象抽纯函数（再下一批）**：`BackupManager`、`WebDavSync`、
   `SherpaSpeechClient` 先抽无状态的纯函数（路径/校验/格式/分片计算），
   再看；涉及 IO 顺序、重试、加密状态的函数不动。
4. **视图层后拆**：`KeyboardWindowView`、`KeyView`、`KawaiiPanel` 的
   触摸、布局、绘制互相咬合，先只抽与 View 生命周期无关的纯计算
   （尺寸/坐标/颜色换算）；`onMeasure/onLayout/dispatchTouchEvent`
   所在的主干不动。
5. **引擎核心最后拆**：`RimeEngine`（4300 行，100 个成员函数）只抽
   D8 式的纯逻辑（候选前缀/计算类），`sendJob`、部署、生命周期、
   `BehaviorHost` 动作循环一律不动——打字卡住故障（P0 诊断）正出在
   该循环，动它先有真机回归方案再说。

## 红线

- 一次只拆一处，拆完跑相关单测再拆下一处；不许“顺手”多拆。
- 拆分不改公开 API、不改行为、不改字符串与资源 id；改了 API 的拆分不算拆分，算重构，要另立项。
- 凡是抽取后需要改调用方签名的，停下，先报方案再动手。
- 本计划不设完成期限；正式版前只做第 1 步已完成的拆分，其余按需排期。
