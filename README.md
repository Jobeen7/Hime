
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
./install-deps.sh        # 拉取并锁定原生依赖
./gradlew assembleDebug  # 打 debug 包
```

## 开源许可

- 本仓库代码：GPL-3.0，见 [LICENSE](LICENSE)。
- 第三方组件（输入法引擎 librime 等）索引与许可证全文：见
  [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 与 `licenses/` 目录。

## 文档

- 皮肤格式：[docs/skin-format-v3.md](docs/skin-format-v3.md)
- 主题格式：[docs/theme-format.md](docs/theme-format.md)

