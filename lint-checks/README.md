// SPDX-License-Identifier: Apache-2.0
# lint-checks — Hime 自定义 lint 规则

随 v0.0.1.7 出。Lee 2026-12-07 18:43 四项防遗漏之第 1 项：把历轮教训写成
规则。写法对照 googlesamples/android-custom-lint-rules（1,023★）与
nowinandroid 的 lint 模块（22,176★）：纯 JVM 模块，lint-api 只作
compileOnly；app 经 `lintChecks(project(":lint-checks"))` 接入；每条规则
带 LintDetectorTest（先红后绿）；lint 版本与 AGP 同步（AGP X.Y.Z →
lint (X+23).Y.Z；AGP 9.1.1 → 32.1.1）。

规则只报本仓代码，不扫第三方依赖与 licenses/ 全文。全部 severity ERROR，
即 lint 0 errors 门禁的一部分。

## 规则目录

| ID | 教训来源 | 报什么 | 不报什么 |
| --- | --- | --- | --- |
| HimeAdaptiveIconPainter | v0.0.1.4 皮肤页闪退（案例 11） | `painterResource(R.mipmap.*)`；`painterResource(R.drawable.*)` 且对应 XML 根元素为 `adaptive-icon` | PNG、vector；参数非字面量资源引用（fail-open） |
| HimeExportTimestamp | FileStamp 收敛（第六遍 C8、N7-P3-5） | `SimpleDateFormat` 构造且格式串是 FileStamp 口径（字面量或 `FileStamp.*_PATTERN` 常量） | FileStamp.kt 自身定义；ClipSyncWire.kt 多格式回落解析；WebDAV HTTP 日期、日志时间、统计月桶等非 FileStamp 口径格式 |
| HimeBareJson | JsonUtil 收敛（第六遍 C7、N7-P3-1） | `Json {}` 且 builder 配置与某个 JsonUtil 共享实例完全相同（见下） | 配置不同的独立实例（ClipSyncWire 传输口径、CrossDeviceJson/ShuangpinHints 2 空格缩进、IconThemeQrCodec isLenient、SkinOverridesTest encodeDefaults=false）；空 builder `Json {}` |
| HimeTestHelperDuplication | C14 回归（N7-P3-3） | TestSupport.kt 之外的 `runWithTempDir`／`runWithTempDirSuspend` 函数定义 | TestSupport.kt 自身 |
| HimeDirectBase64 | C10 残留（N7-P3-2） | `android.util.Base64` 直接调用（`encodeToString`／`decode`／`encode`） | Base64Codec.kt 自身；SecretStore.kt（Keystore 信封格式已钉死 NO_WRAP 双向） |

JsonUtil 共享配置对照：`{ignoreUnknownKeys}`→`lenient`、
`{ignoreUnknownKeys, encodeDefaults}`→`lenientEncodeDefaults`、
`{ignoreUnknownKeys, prettyPrint}`→`lenientPretty`、`{prettyPrint}`→`pretty`。

## 查过、判定不可规则化的教训（不硬做）

- 案例 12（发版发布调用多一个 `-` 参数卡 stdin 2 小时）：发布命令用法，
  不是源码模式；已写进 delivery-gate-template.md（用已验证的准确形式＋
  验包后 5 分钟内发布），lint 扫不到 shell 调用史。
- 案例 13（一轮 9 小时结构性慢）：流程／调度问题，已由提速新规矩与
  30 分钟停滞监视 cron 覆盖；不是源码模式。
- G3-P3-4 未使用 import 36 处：内置 lint UnusedImports 已覆盖（warning），
  无需新规则。
- G7-G6-P3-A/B/C（resource.zip 名扫描、后缀白名单、http 门大小写）：CI／
  脚本层检查（tools/scan-resource-names.py、workflow YAML），不属 Android
  lint 扫描范围；由 w7-g6build 修复。
- N7-P2-1 手写 JSON 转义三份同形、G4-P3-4 runCatching 吞取消、G5-P3-2
  无界 readBytes、G5-P3-3 extractZip 条目无上限、G3-P2-1～P2-5 硬编码文案、
  G7-P1-1 token 明文存 prefs、G7-P3-2／N7-P3-4 死代码：均需语义／流分析或
  跨文件判定，UAST 字面规则做不到精确（误报多于检出）；由各修复工人修实例，
  不立模糊规则。
- G5-P3-1 删回归测试、G5-P3-4 测试注释与实现不符、G5-P3-5 注释编号写错：
  流程／注释问题，lint 扫不到。

## 已知简化（shortcut）

- HimeTestHelperDuplication 只认 `runWithTempDir`／`runWithTempDirSuspend`
  两个名字；第二个共享 helper 重复时须把名字加进规则。ceiling：名字硬编码。
  upgrade：出现第二个重复 helper 时推广为“与 TestSupport 同名即报”。
- HimeAdaptiveIconPainter 对非字面量参数放过（变量、函数返回值无法静态
  判定资源类型）。ceiling：只认字面量 `R.*` 引用。upgrade：出现变量透传
  导致闪退时再补数据流判定。
- HimeBareJson 只认 builder 内直接赋值的属性集合；`Json {}` 空 builder
  与 builder 变量传入不报。ceiling：只认字面量 builder。upgrade：出现
  新的共享配置时把属性集合加进对照表。
