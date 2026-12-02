# F08 浮动候选窗与交互手势规格

> 先写规格再实现（施工卡要求）。本规格是 F08 手势与浮动窗的唯一口径；
> 实现（`FloatingCandidateWindow` / `CandidateGestureExecutor` /
> `SentenceLearner`）与单测均以本文件为准，冲突时以本文件为准。

## 1. 浮动候选窗（地基：boomker `input/popup/`）

boomker 的弹窗是唯一弹窗模块，其结构直接对应 Hime 的浮动候选窗：

| boomker `input/popup/` | Hime F08 对应 | 说明 |
|---|---|---|
| `PopupComponent`（show/dismiss、视图复用池 `freeEntryUi`、100ms 隐藏阈值 `hideThreshold`） | `FloatingCandidateWindow`（show/drag/dismiss、单窗复用、100ms 隐藏阈值） | Hime 只有一扇浮动候选窗，不做多窗池；状态机为纯逻辑，Android 视图宿主在 F07 悬浮窗组装时挂接 |
| `PopupAction`（Preview/ShowKeyboard/ShowMenu/ChangeFocus/Trigger/Dismiss 密封动作） | `FloatingCandidateWindow.Action`（Show/Drag/Dismiss 密封动作） | 动作先于视图存在，视图只执行动作 |
| `PopupKeyboardUi` / `PopupContainerUi`（锚点定位、钳制进屏） | `FloatingCandidatePolicy.floatingFrame`（光标上方优先、放不下改下方、钳制进屏） | 几何已落地，本项只补状态机与拖动 |
| `SlideActionMenu`（长按开菜单、手指滑动选动作、抬手触发） | 长按首/末字（§2） | 滑动选中、抬手触发的交互模型照搬 |

窗口行为：

- 显示：跟随光标锚定（`floatingFrame`），默认光标上方，上方放不下改下方，
  始终钳制进屏（左右留 8px 边距），不遮挡光标所在行。
- 拖动：只在窗体手柄区起拖；位移 > 8px 即进入拖动（取消本次点击）；
  拖动中每步钳制进屏；松手即停，无惯性滑动。
- 收起：上屏提交、点窗外、切输入框后 100ms 内收起（与 boomker
  `hideThreshold = 100L` 同口径）。
- 门控：`FLOATING`，默认关；关时窗口不存在，不产生任何手势与学习。

## 2. 候选手势（自研：无任何一家有完整手势实现证据）

触发区为浮动候选窗内的候选条；手柄区只拖动，不触发手势。
判定只用位移与时长（`FloatingCandidatePolicy.gestureOf`），执行只用
判定结果（`CandidateGestureExecutor`），判定与执行分离。

| 手势 | 判定口径 | 执行结果 |
|---|---|---|
| 上滑选字 | dy ≤ −48px 且 \|dy\| > \|dx\| | 上屏当前焦点候选；无焦点时上屏首候选 |
| 下滑降权 | dy ≥ 48px 且 \|dy\| > \|dx\| | 当前焦点/首候选降权一次（计数 +1，排序后移一位，不删除） |
| 长按上屏首字 | 按住 ≥ 500ms 且 < 800ms，位移 ≤ 10px | 上屏首候选 |
| 长按上屏末字 | 按住 ≥ 800ms，位移 ≤ 10px | 上屏末候选 |

补充口径：

- 长按必须无明显位移：位移 > 10px 的长时滑动按滑动手势判（上滑/下滑），
  不得误判为长按。`gestureOf` 的长按分支只在 \|dx\| ≤ 10 且 \|dy\| ≤ 10 时成立。
- 候选为空时任何手势均为 NONE，不上屏、不降权。
- 防误触：同 revision 列表 120ms 内重复提交吞掉
 （`FloatingCandidatePolicy.isStaleRevision`，沿用既有口径）。
- 与 F01 字卡的冲突解决：浮动候选窗激活时，长按走 F08 上屏，字卡不弹；
  窗口收起/停靠态长按仍走 F01 字卡。同一手势不能有两个结果，
  浮动窗是显式模式，模式内 F08 优先。`CandidateGestureExecutor.longPressCommits`
  是该规则的纯函数表达。
- 降权是排序调整，不是删除：降权后的候选仍在列表内，只按降权计数后移；
  同组内保持原相对顺序（稳定排序）。降权计数持久化（偏好键
  `merge_candidate_demoted`，见 §4），上限 512 项、单项 99 次。

## 3. 常用句学习（模式：trime-mie `AiTextRunner`）

说明：`AiTextRunner` 在 trime-mie 是 debug benchmark runner，不是学习存储
本体；本地无该源码可供逐行对照，学习存储按本节口径自研，
“7 天 3 次”口径以施工卡为准。

- 默认关闭（偏好 `merge_sentence_learning`，默认 false）；开启后才记录。
- 记录对象：整句上屏文本（一次提交的完整句子）；密码框一律不记录。
- 建议门槛：同一整句在滚动 7 天窗口内记满 3 次，才进入建议；
  建议按窗口内次数降序排列，进候选区首位提示，点选上屏。
- 持久化：偏好键 `merge_sentence_learned`，编码 `句子=时间戳.时间戳,…`
  （`SentenceLearnStore`，转义 `,`/`=`/`\`）；每句最多存 10 个时间戳，
  最多 512 句；超 7 天的时间戳在记录与读取时剪掉。
- 绝不记录输入过程、候选内容、剪贴板、词典与凭证；只记已上屏的整句
  与时间戳。

## 4. 偏好键

| 键 | 默认 | 用途 |
|---|---|---|
| `merge_sentence_learning` | `false` | 常用句学习总开关 |
| `merge_sentence_learned` | `""` | 已学整句编码（`SentenceLearnStore`） |
| `merge_candidate_demoted` | `""` | 候选降权计数编码（`CandidateWeightStore`） |

## 5. 验收（单测口径；真机待全部 56 项完工后一次验）

- 浮动窗：show 后帧在屏内；drag 后帧跟随手指且仍在屏内；dismiss 后
  `isShown == false`；关门控时接线返回空帧/无动作。
- 手势：上滑/下滑/长按首/长按末四种逐个映射到正确执行结果；
  长时滑动不误判为长按；空候选全为 NONE；浮动窗激活时长按不弹字卡。
- 学习：关闭/密码框不记录；7 天内 3 次复现后建议出现；第 3 次之前
  不建议；超 7 天的旧记录不计入；2 次 + 1 次过期记录不建议。
