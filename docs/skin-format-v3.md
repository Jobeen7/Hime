# 皮肤格式 v3 规格（skin.json）

> 本文档描述 1.1.20.1 及更早版本的皮肤格式，1.1.20.6 起运行时已移除。

本文档是皮肤 v3 格式的规格说明（已移除格式的归档说明，见首行注）。**权威来源是活代码**：导入见 `app/src/main/java/com/jobeen/hime/skin/store/SkinImporter.kt`，动作白名单见 `app/src/main/java/com/jobeen/hime/skin/model/SkinActions.kt`；凡与代码不一致处以代码为准。`SkinValidator.kt` 不存在——它随 v3 死壳删除（`BatchCSkinFidelityTest.kt` 头注），本文档此前引用的行号与拒绝串随之作废。

皮肤以 `.hime` 包导入的说法已过时：现行导入只认 `SkinImporter.sniffKind` 的四路——BDS、YAML 主题、外观 JSON（`formatVersion` 1..2，`AppearanceJsonReader.kt:406`）、自有布局 JSON；运行时 `SkinSnapshotFactory` 按登记的源文件重建快照，不读 v3 的 `skin.json`，也没有 `formatVersion == 3` 的门。

---

## 1. formatVersion：v3 的门已随校验器删除，现行门是 1..2

- v3 时代：`formatVersion != 3` 即拒绝——该校验随 `SkinValidator.kt` 删除而消失，相关版本常量与拒绝串在全仓无任何引用；`SkinTreeBuilder.kt`／`LegacySkinSaver.kt`（生成端）也不存在。
- 现行门（活代码）：`AppearanceJsonReader.kt:406`，外观／皮肤 JSON 只接受 `formatVersion` 1..2，其余返回 null（导入失败）；`CustomLayoutReader` 不读 `formatVersion`。
- 结论：不要再给 v3 包补 `formatVersion == 3` 的校验——没有代码路径会读它，补了也是死代码；v3 包今天走导入嗅探即被拒绝（无对应解析器）。

## 2. 顶层键（76 个）

以下 76 个键为 v3 文档记载的顶层键（表内反引号 77 处，`floatingFallbackPosition` 在废弃注里重现一次，故唯一键 76 个；复核口径见 `SkinFormatDocTest`）。现行解析器各读各的键，不存在统一的顶层键消费登记，也没有“未消费键透传”的登记机制：

| 分组 | 顶层键 |
|---|---|
| 身份与版本 | `formatVersion`、`minAppVersion`、`meta`、`layoutId`、`layoutIdLandscape` |
| 外观与样式 | `appearance`、`styles`、`stylesDark`、`derivation`、`derivationDark`、`derivationFormulas`、`geometry`、`fontFamily`、`fontFaces`、`fontRanges`、`roleFonts`、`textSizes`、`keyStyles`、`styleSets`、`keyShadow`、`keyAnimation`、`spaceAnimation`、`keyRipple`、`keyAnimations`、`hintSymbolsStyles`、`hintSymbolsGridStyles`、`hintSymbolNodes` |
| 键盘与候选 | `keyboards`、`keyMappings`、`notifications`、`conditionStyles`、`swipeThresholdDp`、`bubbleOverflowCheck`、`candidateRadiusDp`、`candidateIndexSizeDp`、`candidateCommentSizeDp`、`preeditHeight`、`preeditStyle`、`toolbar`、`toolbarHeight`、`toolbarStyle`、`toolbarLayout`、`toolbarButtonBackgroundStyle`、`menuAction`、`sprites`、`horizontalCandidates`、`horizontalCandidatesLayout`、`horizontalCandidatesStyle`、`horizontalCandidateStyle`、`verticalCandidates`、`verticalCandidatesLayout`、`verticalCandidatesStyle`、`verticalCandidateStyle`、`verticalBottomRow`、`candidateContextMenu`、`predictionCloseBg`、`predictionCloseRadiusDp`、`audio`、`keySound`、`suppressKeyboard`、`suppressToolbar` |
| 符号 | `symbolBar`、`subClassifiedSymbols`、`t9Symbols`、`t9HorizontalSymbols`、`numericSymbols`、`horizontalSymbols`、`horizontalSymbolsRtl`、`symbolBadge` |
| 浮动候选窗 | `floatingCandidatePosition`、`floatingFallbackPosition`、`floating_fallback_position`（已废弃，用 `floatingFallbackPosition`）、`floatingCandidateBackgroundColorDark`、`floatingCandidateBackgroundColorLight`、`floatingCandidateCornerRadius`、`floatingCandidatePagingButtonDisplayed` |

各键的值类型与取值范围以活代码的各解析器为准（本文档不逐字段复述；非法值一般记 issue 并回落，不拒包——白名单动作名除外，见 §3）。

- `meta`：对象，含 `id`（皮肤唯一标识，校验器不强制）、`name`、`author`、`version`（缺省 `"1.0"`）。
- `layoutId`／`layoutIdLandscape`：字符串。`layoutId` 取值见 §3.1 的 `switch_layout` 条目（出厂六布局名或 `custom:<id>`）；校验器此处只验字符串形态，引用解析与回退在快照工厂层。

## 3. 动作白名单（79 个）

布局键的动作（`keyMappings` 与布局定义中的动作名）必须精确命中白名单：`fromFormatName` 精确匹配返 null 时该动作被剔除（调用方记 issue，不整布局拒绝；见 `LayoutActionJson.kt:96`、`LayoutYamlCodec.kt:418`）。白名单即 `SkinActions.kt` 的 `WhitelistAction` 枚举，共 **79 个**（`SkinKeyModel.kt` 不存在，枚举已迁至 `SkinActions.kt`；复核口径见 `SkinFormatDocTest`）。

### 3.1 基础动作（39 个）

`commit_direct`（须带值）、`literal_newline`、`enter`、`delete`、`delete_forward`、`space`、`cursor_left`、`cursor_right`、`rotate_schema`、`open_schema_picker`、`switch_schema`（须带值：方案 ID 优先或方案名）、`switch_system_ime`、`open_system_ime_picker`、`hide_keyboard`、`caps`、`switch_layout`（须带值）、`resume`、`clear`、`undo`、`redo`、`voice_input`、`voice_to_ai`、`toggle_ascii_mode`、`tab`、`escape`、`home`、`end`、`command`、`control`、`option`、`settings`、`system_settings`、`none`、`dismiss_keyboard`、`open_url`（须带值）、`return_primary_keyboard`、`return_last_keyboard`、`shift`、`symbol`（须带值）。

- `switch_layout` 的合法目标：出厂六布局 `Qwerty`、`T9`、`T15`、`Number`、`Symbol`、`Emoji`，或自创布局 `custom:<layoutId>`。
- `symbolic_lock_toggle`／`emoji_lock_toggle` **不在白名单内**（板锁功能已于 v1.1.16.22 删除，动作随之移除）；但为兼容旧皮肤，`fromFormatName` 把这两个名字作别名映射到 `NONE`（无操作，不拒包；WO45 P2-3）。

### 3.2 `#` 快捷指令（34 个）

`#简繁切换`、`#RimeSwitcher`、`#次选上屏`、`#三选上屏`、`#方案切换`、`#行首`、`#行尾`、`#换行`、`#Enter`、`#重输`、`#cut`、`#copy`、`#selectText`、`#paste`、`#showPasteboardView`、`#subCollectionPageUp`、`#subCollectionPageDown`、`#deleteText`、`#undo`、`#redo`、`#verticalCandidatesPageUp`、`#verticalCandidatesPageDown`、`#showPhraseView`、`#candidatesBarStateToggle`、`#rimePreviousPage`、`#rimeNextPage`、`#rimeDeploy`、`#rimeSync`、`#toggleEmbeddedInputMode`、`#clearSystemPasteboard`、`#toggleSymbolBar`、`#keyboardMenu`、`#toggleCommandView`、`#keyboardPerformance`。

### 3.3 序列／脚本动作（6 个，须带值）

`character`、`send_keys`、`send_key_event`、`rime_option`、`delay`、`snippet`。

## 4. 布局键：spanCol / spanColEnd

布局键（`LayoutModel.kt`）可用 `spanCol`／`spanColEnd` 做精确列位（跨行键不再只能贴两端）：

- `spanCol`：该键左侧的行内键数（0 = 行首）。
- `spanColEnd`：预留列区间的右端，**仅冲突判定用**；几何定位只用 `spanCol` + 自身宽度。
- 缺省：沿用行内顺序（不行文时按行内键数递推）。
- 校验：整数，且 `0 ≤ spanCol < spanColEnd`；越界记 issue。

## 5. insets（四边内边距）

`insets` 为对象 `{left, top, right, bottom}`，每边为数字（dp，0..64）：

- 节点缺失的边按 0 计（只列非零边即可）。
- 非数字的边记 issue 并按 0 计。
- 以 `AreaStyles.kt` 的解析为准。

## 6. 符号系列（t9Symbols 等）

符号类顶层键由各专用解析器解析，数据项形态见 `app/src/main/java/com/jobeen/hime/skin/symbol/`：

- `t9Symbols`：对象，含 `dataSource`（符号项列表）；九宫格按 9 格分页，每页按 3 列成行（末行空位补空）。
- `t9HorizontalSymbols`、`numericSymbols`、`horizontalSymbols`：横排／数字符号列表（各自由专用解析器解析）。
- `horizontalSymbolsRtl`：布尔，横排符号是否从右向左。
- `subClassifiedSymbols`：子分类符号（父分类＋子分类两级）。
- `symbolBar`：符号栏规格（栏内键定义）。
- `symbolBadge`：符号角标对象。

符号项的三种形态（`SymbolItems.kt`）：

- `Plain`：纯文本项，点按上屏该文本。
- `LabelValue`：`{label, value}`，点按上屏 `value`。
- `LabelActionStyle`：`{label, action, styleName?}`，点按分发 `action` 而非提交文本；`styleName` 可选，缺省为空（空 = 取条目所在格的默认文字样式）。

## 7. keyRipple（按压涟漪）

顶层键 `keyRipple` 为对象 `{"color": "#B4B4E6FF", "durationMs": 650}`（`KeyRipple.kt`）：

- `color`：ARGB 十六进制，缺省 `#B4B4E6FF`（即 `argb(180,180,230,255)`）。
- `durationMs`：单程时长毫秒，范围 100..2000，缺省 650。
- 非法字段逐项回落缺省值并记 issue，**不拒包**。
- 涟漪是否显示由用户全局开关决定（`KeyboardManager.RippleEffect`，缺省关）；皮肤只提供参数，不替用户开。

## 8. 符号项动作（分发规则）

`LabelActionStyle` 的 `action` 按 `SymbolItemActionResolver.resolve` 分发（`SymbolItems.kt`），共 36 个具名动作，要点如下（完整映射以该文件为准）：

| action | 效果 |
|---|---|
| `resume`、`return` | 恢复／返回 |
| `#cut`、`#copy`、`#paste`、`#clearSystemPasteboard` | 剪贴板剪切／复制／粘贴／清空 |
| `#selectText`、`#deleteText` | 全选／删文本 |
| `#undo`、`#redo` | 宿主撤销／重做 |
| `#showPasteboardView`、`#showPhraseView`、`#keyboardMenu`、`#keyboardPerformance`、`#toggleSymbolBar`、`#toggleCommandView`、`#toggleScriptView`、`#toggleEmbeddedInputMode` | 打开剪贴板／常用语／键盘菜单／性能面板／符号栏／命令视图／脚本视图／切换内嵌输入 |
| `#简繁切换`、`#中英切换` | 繁简切换／中英切换 |
| `#次选上屏`、`#三选上屏` | 上屏第 2／第 3 候选 |
| `#方案切换`、`#RimeSwitcher` | 轮换方案／打开输入法选择器 |
| `#行首`、`#行尾` | 光标到行首／行尾 |
| `#换行` | 上屏换行符 |
| `#Enter` | 回车动作 |
| `#重输` | 清空重输 |
| `#candidatesBarStateToggle` | 候选栏状态切换 |
| `#rimePreviousPage`、`#verticalCandidatesPageUp` | 上一页 |
| `#rimeNextPage`、`#verticalCandidatesPageDown` | 下一页 |
| `#subCollectionPageUp`、`#subCollectionPageDown` | 子分类上一页／下一页 |
| 未知 `#` 开头指令 | 安全默认：无操作（不提交 label 文本） |
| 非 `#` 开头的其他 action | 上屏 `label` 文本 |

`Plain` 项点按上屏其文本；`LabelValue` 项点按上屏其 `value`。

## 9. 校验与拒绝（总则，v3 时代的口径，已随校验器删除而失效）

- v3 时代：大多数非法字段记 issue、回落缺省值、**不拒包**；仅两类拒包／拒布局（无回落）：`formatVersion != 3` 整包拒绝、布局动作名不在白名单整布局拒绝。
- 现行口径（活代码）：外观 JSON 的 `formatVersion` 门在 `AppearanceJsonReader.kt:406`（只接受 1..2）；布局动作白名单在 `SkinActions.kt` 的 `WhitelistAction.fromFormatName`，未知动作返回 null（调用方决定剔除还是拒布局，见 `LayoutActionJson.kt:96`、`LayoutYamlCodec.kt:418`）。
- 其余未尽事宜以活代码为准；本文档是已移除格式的归档说明，不再随校验器行为更新。
