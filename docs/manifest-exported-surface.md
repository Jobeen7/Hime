# Manifest 对外暴露面逐项对照表（EXT-P1-1）

基线：主线 c894ad4b（v0.0.1.5）。文件：`app/src/main/AndroidManifest.xml`，全文 988 行。
来源：外部核验 P1-5（exported=true 49 行）＋P2-3（Activity 迁移残留）同根；
错误清单第 4 条已纠正计数口径：activity-alias 按元素计 **43 个**（86 是开闭标签行数之和）。

## 计数口径（实测为准）

| 口径 | 数值 | 说明 |
|---|---|---|
| `android:exported="true"` 行数 | 49 | grep 与 XML 解析一致 |
| exported=true 元素 | 49 | 与行数一致，无一标签跨行拆分 |
| `<activity-alias` 元素 | 43 | 开标签 43 行＋闭标签 43 行＝86 行，别再按 86 计 |
| `<activity` 元素（不含 alias） | 34 | 762e1ceb 为 50，实删 17，新增仅 FilesActivity |
| `.ui.*Activity` 去重名 | 32 | 另有 CaptureActivity（zxing）＋SpeechPermissionActivity（.base.speech）各 1 |
| `<uses-permission` | 11 | 与外部核验一致 |
| 自定义权限 | 2 | EXTERNAL_ACTION、EXTERNAL_SPEECH，均为 signature |
| `<receiver` 元素 | 0 | 无 receiver，无对外广播面 |

## 结论先行

49 项逐项对照后：**全部真需对外暴露，无一需改 `exported=false` 或加权限。**
本次收口＝本对照表＋回归测试 `ManifestExportedSurfaceTest`（锁死 49 项暴露面、
两处签名权限、别名启用态、17 个已删 Activity 不再出现）。Manifest 本身零改动。

判定标准（Android 官方文档＋输入法清单惯例）：

- 桌面启动器是外部调用方：带 MAIN/LAUNCHER 的 activity-alias 必须 exported=true，
  否则启动器无法解析图标入口；`enabled=false` 的别名系统不可实例化，无暴露。
- 系统绑定的服务必须 exported=true 并以系统权限收口：输入法服务
  `BIND_INPUT_METHOD`、快捷设置 Tile `BIND_QUICK_SETTINGS_TILE`、
  DocumentsProvider `MANAGE_DOCUMENTS`（系统 DocumentsUI 持权中转，第三方
  应用不直访）。
- 同签名调用面：EXTERNAL_ACTION、EXTERNAL_SPEECH 均为 signature 保护，
  仅与 Hime 同签名的应用可调——ExternalSpeechService 沿用第四轮落地先例。
- 深链入口必须可被任意应用／浏览器调起：MainActivity 的 `hime://` 入口不加权限，
  风险由 `DeepLinkRouter` 白名单收口（仅 3 个 action、id 仅数字、38 个目录键，
  未命中直接丢弃；外部核验安全 7 已核）。

## 逐项对照（49 项）

### A. 深链入口（1 项）——保留

| # | 组件 | 类型 | intent-filter | 权限 | 结论 |
|---|---|---|---|---|---|
| A1 | `.ui.MainActivity`（:62–75，singleTop） | activity | VIEW＋DEFAULT＋BROWSABLE，`hime://com.jobeen.hime` | 无 | 保留。应用内唯一深链入口；无权限是深链可达的前提，入参由 DeepLinkRouter 白名单收口 |

### B. 桌面图标别名（43 项）——全部保留

全部 `targetActivity=".ui.MainActivity"`，intent-filter 均为 MAIN＋LAUNCHER，
icon/label 各取对应 logo 变体。LauncherAlias（:76–88）为历史保留别名，
默认禁用；42 个 IconAlias 为 logo pack v2（3 形态 月／风／翔 × 14 色），
注释“默认仅风青启用”。

| # | 组件 | enabled | 结论 |
|---|---|---|---|
| B1 | `.ui.LauncherAlias` | false | 保留。历史保留别名，禁用态不可实例化 |
| B2–B15 | `.ui.IconAlias_yue_*`（wbg_teal/blue/ruby/orange；tile_black/blue/cyan/lightblue/orange/red/violet/white/yellow/mint） | 全部 false | 保留。启动器图标入口必须 exported=true；禁用态无暴露 |
| B16–B29 | `.ui.IconAlias_feng_*`（同上 14 个后缀） | 仅 `feng_tile_cyan` true，其余 false | 保留。`feng_tile_cyan` 为默认变体 风·青（Lee 2026-12-01 定），是当前唯一桌面图标 |
| B30–B43 | `.ui.IconAlias_xiang_*`（同上 14 个后缀） | 全部 false | 保留。同 B2–B15 |

### C. 签名权限保护（2 项）——保留

| # | 组件 | 类型 | intent-filter | 权限 | 结论 |
|---|---|---|---|---|---|
| C1 | `.ui.ExternalActionActivity` | activity | `com.jobeen.hime.action.DEPLOY`／`SYNC`／`SET_CLIPBOARD`＋DEFAULT | `com.jobeen.hime.permission.EXTERNAL_ACTION`（signature，:31–33） | 保留。仅同签名应用可调；另有应用层收口：SET_CLIPBOARD 的 text 缺失或超 4096 字符拒绝（`ExternalActionActivity.kt:88-90`） |
| C2 | `.base.speech.external.ExternalSpeechService`（:931–934） | service | `com.jobeen.hime.action.EXTERNAL_SPEECH` | `com.jobeen.hime.permission.EXTERNAL_SPEECH`（signature，:35–37） | 保留。第四轮落地先例的同款签名保护；外部语音输入接口（D05） |

### D. 系统权限保护（3 项）——保留

| # | 组件 | 类型 | intent-filter | 权限 | 结论 |
|---|---|---|---|---|---|
| D1 | `.input.ImeInputMethodService` | service | `android.view.InputMethod` | `android.permission.BIND_INPUT_METHOD` | 保留。输入法本体，系统绑定；官方“Create an input method”同款声明 |
| D2 | `.data.clipboard.sync.QuickSyncTileService` | service | `android.service.quicksettings.action.QS_TILE` | `android.permission.BIND_QUICK_SETTINGS_TILE` | 保留。系统快捷设置 Tile 绑定 |
| D3 | `.ui.AppFilesDocumentsProvider` | provider | `android.content.action.DOCUMENTS_PROVIDER` | `android.permission.MANAGE_DOCUMENTS` | 保留。SAF DocumentsProvider 标准写法：exported=true 由系统持权中转，第三方应用经 DocumentsUI 访问，不直访 provider |

## 非暴露面（抽查，全部已是 false）

- 其余 32 个 `.ui.*Activity`（含 P2-3 新增的 `.ui.FilesActivity`，:841，
  exported=false）＋`com.journeyapps.barcodescanner.CaptureActivity`＋
  `.base.speech.SpeechPermissionActivity`：全部 exported=false，无 intent-filter，
  仅应用内调起。
- 内部服务全部 exported=false：SpeechRecognitionService、
  ScreenshotAccessibilityService（BIND_ACCESSIBILITY_SERVICE，系统显式绑定）、
  RimeMaintenanceService、PeriodicSyncJobService（BIND_JOB_SERVICE）、
  RemoteTransferService、ApkDownloadService；FileProvider（androidx.core）
  exported=false。
- 无 `<receiver`：无广播接收面。

## P2-3 迁移残留核对（762e1ceb → c894ad4b）

- `<activity` 元素 50→34：实删 17 个，新增仅 `.ui.FilesActivity`（:841，
  exported=false，确认不应导出）。
- 实删清单（类文件已删、代码／资源／文档零引用，唯一例外见下）：
  AddonSettingsActivity、ClipExtractRulesActivity、ClipboardSyncSettingsActivity、
  ContactsSettingsActivity、ExternalRimeDirActivity、IconThemeActivity、
  IdsReverseActivity、JsToolbarPluginsActivity、KeyboardThemeActivity、
  LanguageLearningActivity、MergedActivity、NeuralRerankSettingsActivity、
  PoetryActivity、SchemeUpdateActivity、SmartPredictionSettingsActivity、
  T9QuickSymbolsActivity、ThemeEditorActivity。
- 唯一残留引用：`ThemeEditorScreen.kt:81` 注释一句“原 ThemeEditorActivity 的
  状态构造移入本文件”——历史说明文字，非活引用，不改。
- 两版 exported=true 均为 49 项，且 6 个非别名导出组件完全相同；
  43 个 activity-alias 名称完全相同。迁移未扩大暴露面。

## 范围外观察（不动）

- `app/src/debug/AndroidManifest.xml`：`SampleAddonService` exported=true，
  仅 debug 构建合并。其类注释已明示 debug 放行意图（`allowDebugCallers=true`，
  发布扩展须填证书指纹并关掉放行），是故意的联调设计，release 不编译，
  不在本轮收口内。
- `app/src/offline/AndroidManifest.xml`：仅移除 INTERNET 权限，无组件声明。
- `app/src/androidTest/AndroidManifest.xml`：仅 AssistantTestHostActivity，
  exported=false。

## 回归测试

`app/src/test/java/com/jobeen/hime/ManifestExportedSurfaceTest.kt`（9 个 @Test）：
导出总数 49、导出集合与白名单逐项相等、43 个别名＋仅风青启用、两处自定义权限
为 signature、5 个权限保护组件带权、MainActivity 深链、内部 Activity 全 false、
17 个已删 Activity 不再出现、无导出 receiver。
变异验证：临时把 FilesActivity 改为 exported=true，测试变红；改回后变绿。
