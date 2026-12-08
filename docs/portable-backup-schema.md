# 便携备份格式（schema 1）

§3.2-15 新增的便携 JSON 备份口径。与现有加密 zip 备份（`.jbk`，见
`BackupManager.kt`）**并存，不替换**：zip 口径仍是加密完整备份；
便携口径是明文 JSON、轻量、可直接阅读与跨工具携带，代价是不加密、
个人数据默认不进包。

实现：`app/src/main/java/com/jobeen/hime/data/backup/PortableBackup.kt`
（投影＋编解码）；数据源头复用 `BackupManager.collectPayload` 同一
采集路径，不另造一套。

---

## 1. 信封

顶层是一个 JSON 对象：

| 字段 | 类型 | 必填 | 含义 |
|------|------|------|------|
| `format` | string | 是 | 固定 `"hime-portable-backup"`（与 zip 口径的 `"hime-backup"` 区分） |
| `schemaVersion` | int | 是 | 固定 `1`；只认 1，未来版拒绝 |
| `exportedAt` | int | 否 | 导出时刻（epoch ms）；解析时不强制要求 |
| `personalDataIncluded` | bool | 是 | 是否含个人数据段；须与 `sections` 实际内容一致 |
| `sections` | object | 是 | 各段数据，键见 §2，值与 zip 载荷同形状 |

```json
{
  "format": "hime-portable-backup",
  "schemaVersion": 1,
  "exportedAt": 1733680000000,
  "personalDataIncluded": false,
  "sections": {
    "prefs": { "...": "..." },
    "themes": { "...": "..." }
  }
}
```

## 2. 段与个人数据边界

段键与 `BackupManager.collectPayload` 的载荷键一致：

| 段 | 默认进包 | 说明 |
|----|---------|------|
| `prefs` | 是 | SharedPreferences 整表导出（口令键已按 zip 口径剔除） |
| `ai_providers` | 是 | AI 服务商配置；`apiToken` 一律不写键（与 zip 口径同） |
| `ai_provider_models` | 是 | AI 模型配置 |
| `ai_system_prompts` | 是 | 系统提示词，按“助手配置”算（见下） |
| `ai_instructions` | 是 | AI 指令配置 |
| `input_stats_json` | 是 | 输入统计，仅计数与时长，无输入内容 |
| `themes` | 是 | 主题／皮肤库文件（相对路径＋校验和＋base64） |
| `clipboard` | 否，需 opt-in | 剪贴板行（含文本内容） |
| `clipboard_groups` | 否，需 opt-in | 剪贴板自定义分组 |
| `phrases` | 否，需 opt-in | 自定义短语 |
| `candidatePrefers` | 否，需 opt-in | 候选偏好（学得的排序） |
| `candidateSortings` | 否，需 opt-in | 候选排序 |
| `ai_user_prompts` | 否，需 opt-in | 用户自写提示词模板 |
| `ai_conversations` | 否，需 opt-in | AI 对话 |
| `ai_messages` | 否，需 opt-in | AI 对话消息 |
| `userdb` | 否，需 opt-in | 用户词库 `.userdb.txt` 快照 |

边界说明：个人数据 = 用户键入／聊天／学得的内容。`ai_system_prompts`
按助手配置算，默认进包——系统提示词以内置为主、是可复用的助手
配置；用户自写提示词模板（`ai_user_prompts`）是个人内容，默认不进。
该边界如需改，只改 `PortableBackup.PERSONAL_SECTIONS`。

zip 口径的 `manifest`（包内清单）**不进便携信封**：其计数按全量
载荷算，投影剔除个人段后会失真；便携文档不另造计数清单。

## 3. 上限

- 文件整体上限 **32 MiB**（`PortableBackup.MAX_BYTES`）。超限即拒绝
  出包／拒绝解析，不静默截断；正好等于上限通过。
- zip 口径的 8 MiB 明文上限（`MAX_PLAIN_BYTES`）不受影响，两口径
  各走各的上限。

## 4. 解析规则（`PortableBackup.decode`）

按序校验，任一不符即抛 `PortableBackupException`，不做宽容解析：

1. 尺寸 ≤ 32 MiB。
2. 是合法 JSON 对象。
3. `format` == `"hime-portable-backup"`。
4. `schemaVersion` 为整数且 == 1（未来版拒绝：新版可能写了旧版
   读不懂的字段，强行读会静默丢数据）。
5. `personalDataIncluded` 为布尔值；`sections` 为对象。
6. 一致性：`personalDataIncluded` 为 false 时，`sections` 里出现
   任一 §2 个人段即拒。

## 5. 未做（后续项）

- 界面入口：导出／导入的 UI 接线不在本项（不碰设置页／编辑器页）。
- 还原落盘：`decode` 只做校验与解析；把 `sections` 写回 prefs／
  Room／主题目录的 apply 逻辑是后续项，不动现有 `restoreBackup`。
- 加密：便携包是明文；要加密走 zip 口径。
