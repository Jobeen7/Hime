
# Hime

Hime 是一款简洁、高效的智能拼音输入法，支持多种输入方案，致力于提供流畅舒适的输入体验。

开源、免费、无广告、无统计、无埋点。

## 功能

- 拼音输入，支持多种输入方案
- 离线语音输入与云端语音插件
- 剪贴板历史与常用语
- 备份与 WebDAV 同步
- 主题与皮肤，扫码导入主题与配置

## 隐私

输入法能看到你输入的一切，因此隐私边界单独写明，逐条对应代码实现：见 [PRIVACY.md](PRIVACY.md)。

要点：无账号体系；输入数据（用户词库、选词偏好、剪贴板历史、常用语）只保存在本机，
仅在你主动使用备份或 WebDAV 同步时才离开设备；联网只发生在你明确触发的操作（AI 指令、更新检查、
模型下载、你配置的同步），其余情况不上传。

## 构建

```sh
./install-deps.sh        # 拉取并锁定原生依赖（进 app/src/main/cpp/deps）
bash tools/wanxiang-builtin/build-resource.sh  # 打内置方案包 app/src/main/assets/resource.zip
./gradlew clean assembleFullDebug  # 打 full 风味 debug 包（offline 风味用 assembleOfflineDebug）
```

先跑 `./gradlew clean` 再构建，避免增量残留；发版前用 `tools/verify_release.sh <apk> <versionName> <versionCode>` 验包（见下「签名」一节）。

`app/src/main/assets/resource.zip` 不入版本库（.gitignore 排除）：干净检出时
该文件不存在，构建本身仍能通过，但内置方案版本回落为哨兵 `v0.0.0-unknown`，
且装包后输入引擎因无方案资源无法启动。先跑 `build-resource.sh` 打出正确的包
再构建；成品 sha256 以 `tools/wanxiang-builtin/README.md`「当前成品登记」与
`tools/verify_release.sh` 的 `EXPECTED_RESOURCE_SHA256` 为准，CI 在构建前
重打并校验该值。换内置方案包后必须同步升 versionCode，否则 App 启动时认不出
新包（见 `tools/wanxiang-builtin/README.md`「换包纪律」）。

## 签名

release 构建必须配正式签名，否则在请求 release 产物任务时直接拦截，
不回落 debug 签名。在 `gradle.properties` 或命令行 `-P` 配
`HIME_STORE_FILE`、`HIME_STORE_PASSWORD`、`HIME_KEY_ALIAS`、
`HIME_KEY_PASSWORD`，指向正式 keystore。发版前用
`tools/verify_release.sh <apk> <versionName> <versionCode>` 验包：
核对版本名/版本号、签名指纹、resource.zip 哈希、sherpa 三库字节与 dex 名单。

## 支持设备

- Android 7.0（API 24）及以上，targetSdk 36。
- 仅 arm64-v8a 一个架构。
- 离线翻译只在 Android 9（API 28）及以上、64 位 ARM 设备上启用，
  其余设备上该功能不初始化。

## 已知限制

- 当前为预览版，正式版尚未发布。最新版本见 [Releases](https://github.com/Jobeen7/Hime/releases)。
- x86_64 设备与 x86_64 模拟器镜像无法安装运行本 App（仅 arm64-v8a）。
- 干净检出未跑 `build-resource.sh` 时，装包后输入引擎不可用（见构建一节）。

## 开源许可

- 本仓库代码：GPL-3.0，见 [LICENSE](LICENSE)。
- 第三方组件（输入法引擎 librime 等）索引与许可证全文：见
  [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与 `licenses/` 目录。

## 文档

- 皮肤格式：[docs/skin-format-v3.md](docs/skin-format-v3.md)
- 主题格式：[docs/theme-format.md](docs/theme-format.md)

