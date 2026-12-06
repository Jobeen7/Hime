# 来源、版本与覆盖矩阵

## baseline

本 skill 的事实核对基线（2026-12-03）：

- Android 解析/运行时来源快照 HEAD `ea4483e8f000c750c376439187e4953277fb19d6`。
- 网页编辑器来源快照 HEAD `46c47d7d73b4b260f2d10e5accf48b3b16c1c445`。
- 手册来源快照 HEAD `054f158a065cc33439effc2b8ae0d1c9ba2191f7`。
- 本 skill 以 Android parser/runtime 为行为权威；网页实现用于描述导入、归一化、预览、保存及其差异。报告和示例只在上述版本上核对，未宣称线上网页、浏览器视觉、APK 或设备验收。

## Android source map

| 编号 | 事实 | 证据 |
| --- | --- | --- |
| <a id="p1"></a>P1 | JSON 字段解析、displayText、宏步骤/KeyRef、键型构造、颜色、composeOverride、行字段 | LayoutJsonUtils.kt:350-610、LayoutJsonUtils.kt:907-960、LayoutJsonUtils.kt:1289-1544 |
| <a id="p2"></a>P2 | 当前 profile、forced layer、schema 子布局、主布局和窗口高度覆盖的选择与运行时回退 | TextKeyboard.kt:538-584、TextKeyboard.kt:663-729、TextKeyboard.kt:998-1231、InputView.kt:3177-3190 |
| <a id="p3"></a>P3 | Docked/Split 仅两种形态，分体回退与辅助栏 owner | LayoutVariant.kt:8-44、LayoutVariantResolver.kt:38-127 |
| <a id="p4"></a>P4 | 14 键型默认行为与动作槽消费范围 | KeyDefPreset.kt:44-239、LayoutJsonUtils.kt:1289-1523 |
| <a id="p5"></a>P5 | 静态颜色、theme: token 和 Android Monet 资源名 | ColorLiteral.kt:15-35、LayoutKeyColorResolver.kt:11-67 |
| <a id="p6"></a>P6 | 行高、分体断点、合成覆盖运行时限制 | KeyDef.kt:23-57、LayoutJsonUtils.kt:1533-1544、BaseKeyboard.kt:2452-2477 |
| <a id="p7"></a>P7 | 宏执行、粘滞修饰与释放 | KeyAction.kt:17-60、BaseKeyboard.kt:3482-3684、StickyModifierController.kt:10-114、MacroInputController.kt:13-72 |
| <a id="p8"></a>P8 | layer target 解析和特殊窗口行为 | TextKeyboard.kt:663-729、KeyboardWindow.kt:515-613 |
| <a id="p9"></a>P9 | 键盘宏可用 App action ID | ButtonAction.kt:141-143、ButtonAction.kt:239-1100 |
| <a id="p10"></a>P10 | profile 文件名、config 路径、监听与选用 | UserConfigFiles.kt:48-104、ConfigProvider.kt:26-52、TextKeyboardLayoutProfileManagerActivity.kt:138-206 |
| <a id="p11"></a>P11 | 数字/编辑布局选择、编辑网格和 text_editor | NumericLayoutResolver.kt:33-184、TextEditingLayoutResolver.kt:24-41、TextEditingLayout.kt:42-139、ConfiguredTextEditingUi.kt:35-59、TextEditingWindow.kt:221-238 |
| <a id="p12"></a>P12 | ButtonsLayout 数据形状与工具栏/状态区动作执行 | ButtonsConfig.kt:15-149、KeyAction.kt:26-90、CustomActionExecutor.kt:22-215 |

## Web/editor source map

| 编号 | 事实 | 证据 |
| --- | --- | --- |
| <a id="e1"></a>E1 | 网页导入、草稿应用、归一化、分体/meta 与宏表单 | app.js:3440-3962、app.js:7183-7255、app.js:7879-8038、app.js:9213-9297、app.js:9552-9581 |
| <a id="e2"></a>E2 | 网页到手机 bridge、profile 保存、QR 和系统分享差异 | ImeWebEditorBridgeServer.kt:302-319、LayoutQrTransferCodec.kt:135-143、TextKeyboardLayoutEditorActivity.kt:4443-4524、ShareReceiveManager.kt:302-337 |
| <a id="e3"></a>E3 | 网页定向测试与 harness | layout-parity.test.cjs、editor-parity.test.cjs、layout-ime-feedback.test.cjs、layout-swipe-workspace.test.cjs、dom-app-harness.cjs |

## 覆盖矩阵

| 主题 | skill 落点 | 证据级别 |
| --- | --- | --- |
| 根结构/profile/命名 | [format.md](<format.md>)、[configuration.md](<configuration.md>) | 源码确认 |
| schema/layer/split/回退 | [format.md](<format.md#selection>)、[actions.md](<actions.md#layers>) | 源码确认 |
| 14 键型/默认宽度/字段 | [keys.md](<keys.md>) | 源码确认 |
| 宏/KeyRef/动作槽 | [actions.md](<actions.md>) | 源码确认；宏行为未设备实测 |
| 颜色/尺寸/合成态 | [keys.md](<keys.md>) | 源码确认；视觉未设备实测 |
| 网页导入/保存/激活 | [configuration.md](<configuration.md>) | 源码确认；真实浏览器未运行 |
| 编辑网格/特殊布局/ButtonsLayout | [special-layouts.md](<special-layouts.md>) | 源码确认；设备未运行 |
| 报错定位 | [troubleshooting.md](<troubleshooting.md>) | 源码日志模板 |
| 示例解析与结构校验 | [verification.md](<verification.md>)、[scripts/validate-examples.cjs](<../scripts/validate-examples.cjs>) | JSON + 网页 harness；Android parser/runtime 共 91 tests，见验证记录 |
