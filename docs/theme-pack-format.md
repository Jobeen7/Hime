# Hime 自家主题包格式（F09b 定稿）

> 决策（Lee，2026-11-30 18:18）：现阶段保持现状，不做全格式统一——
> 各家输入格式原生直读（F10），Hime 自家主题包格式由 F09b 定。
> “用 Hime 格式做其他输入法皮肤”是未来外推阶段，不在本轮 56 项范围内。
>
> 本文件即该格式的定义。旧主题系统（`themes.json` + 二维码分享）
> 见 `docs/theme-format.md`，与本格式无关、互不替代。

## 1. 主题包文件（单变体色表 JSON）

- 位置：随包发行于 `assets/skin/bundled/themes/*.json`（14 套）；用户
  导入的包走 F10 导入流程落盘 `skin_library/skins/<id>/`（F10 负责）。
- 上限 256 KB；未知键一律忽略，不因新字段报错。
- 必填字段（缺任一即解析失败，原因码见 §5）：

| 字段 | 类型 | 含义 |
|------|------|------|
| `name` | string，非空 | 包显示名（如 `Chat Green Light` / `普蓝`） |
| `isDark` | boolean | 本包是深色变体（true）还是浅色变体（false） |
| `version` | string/number | 包格式版本（现行 14 套均为 `"2.1"`） |
| `backgroundImage` | string/null | 背景图资产逻辑 id（现行 14 套均为 null，即纯色背景） |
| 21 个色角色 | ARGB 整数 | 见 §2 |

- 可选字段：`waterRippleColor`（ARGB 整数；有则保留，无则不报错）。
- 可选字段（C1+C2，背景图效果）：`backgroundBlurRadius`（数字，dp；
  0 = 不模糊，钳制 0–25；缺失/非法 = 0）与 `backgroundBrightness`
  （数字，乘子；1.0 = 不变，钳制 0–2；缺失/非法 = 1.0）。只在有
  背景图时生效；16 套内置包均无此二键（外观不变）。

## 2. 色角色（21 个必填）

`backgroundColor` / `barColor` / `keyboardColor` / `keyBackgroundColor` /
`keyTextColor` / `candidateTextColor` / `candidateLabelColor` /
`candidateCommentColor` / `altKeyBackgroundColor` / `altKeyTextColor` /
`accentKeyBackgroundColor` / `accentKeyTextColor` / `keyPressHighlightColor` /
`keyShadowColor` / `popupBackgroundColor` / `popupTextColor` / `spaceBarColor` /
`dividerColor` / `clipboardEntryColor` / `genericActiveBackgroundColor` /
`genericActiveForegroundColor`。

映射到 Hime 的两条路（同一份色表，不另建模型，见
`skin/pack/ThemePack.kt`）：

- **键盘配色**（`ThemePack.toColorScheme()`）：键盘底 =
  `keyboardColor` src-over 合成 `backgroundColor`；候选栏/工具栏底 =
  `barColor`；候选底/字 = `popupBackgroundColor`/`popupTextColor`；
  描边三项取透明（Hime 内置口径：2026-11-05 起内置描边全部去掉）；
  背景图效果两项（C1+C2）原样进方案（缺失 = 不模糊、亮度 1.0）；
  无对应槽位的角色（`keyShadowColor` / `spaceBarColor` /
  `clipboardEntryColor` / `waterRippleColor`）不在此投影内。
- **快照外观半边**（`ThemePack.toSkinStyle()`）：全部角色原样保留为
  `#RRGGBB`，供 F10 快照与 E11 编辑器消费。

## 3. 身份与家族

- 包 id：`pack:<slug>`（slug 由内置清单定，如 `pack:chat-green-light`、
  `pack:pulan`；不由文件名现算）。
- 家族：同名浅/深两变体归一组，家族 id 为归一化基名（小写 → 按非
  字母数字切词 → 只去掉末尾的深浅标记词 `light`/`dark`/`dawn`/`ember`/`dim` →
  其余词以 `-` 连接；词首/词中的同形词是基名的一部分，如 `Light Gray` ->
  `light-gray`）。现行 14 套归为 11 个家族，其中 3 个有深浅两
  变体（`caramel` / `chat-green` / `minimal`），8 个为单变体。
- 激活单位是家族（偏好 `skin_library/active_pack_family`）：深浅由
  颜色模式决定，双变体家族跟随切换，单变体家族保持原样——**不伪造
  不存在的变体**。

## 4. 登记表

- 主题包登记：`skin_library/skins.json`（`SkinCatalog`，原子写），
  条目 = `skinId` / `name` / `source="bundled-theme-pack"` /
  `sourceHash`（源文件 sha256）/ `assetPath` / `isDark` /
  `iconThemeId?`（同名图标主题，如 `icon:changri-jiangjin`）。
  激活态不在登记表内，唯一来源是偏好里的生效家族（不双源）。
- 图标主题登记：`skin_library/icon_themes.json`（`IconThemeRegistry`），
  条目 = `iconThemeId` / `name` / `author` / `version` / `iconCount` /
  `sourceHash` / `assetPath` / `source="bundled-icon-theme"`。
  图标主题文件格式：`{name, author, version, thumbnail_svg,
  icons: {key: svg}}`（key 分四族 `keys.` / `toolbar.` / `system.` /
  `text_editor.`），上限 2 MB；值是 SVG 原文、Store 原样返回不做规范化——
  实测有两处例外，渲染消费方（C25）须处理：无题的
  `toolbar.one_handed_keyboard` 是 Android `<vector>` 而非 SVG；水彩有
  4 个值带 `svg:` 前缀。遇非 SVG 值时跳过该键、保留默认图标。
  登记只存元数据与键名，SVG 全文只在激活某套时按需解析一次并缓存。
- 字体图标：`assets/skin/bundled/fonts/bundled-icon-font.otf`（COLR 彩色字形，
  25 个码位：空格 / 不换行空格 / £ / 22 个汉字），按
  “主键字体 → 图标字体 → 系统回退”按序补缺（`skin/font/BundledIconFont.kt`）。

## 5. 失败口径（诚实报错，不静默回落）

- 解析失败原因码：`too_large` / `not_json` / `missing_name` /
  `missing_is_dark` / `missing_colors` / `invalid_color` /
  `invalid_background_image` / `asset_missing`（图标主题另有
  `missing_version` / `missing_icons` / `empty_icons`）。
- 损坏的包不进列表、不进登记，失败套数在主题页如实展示并记诊断日志；
  已生效的家族不可解析时记错并回落内置（选择时已校验可解析，该分支
  正常不可达，只防资产损坏的极端情形）。
- 登记表损坏读作空表并记错重建，不拖垮输入进程。

## 6. 非范围

- 本格式只定义 Hime 自家主题包（内置 14 套 + 未来用户导入包）。
  用 Hime 格式做其他输入法皮肤（外推）不在本轮范围内，不做。
- 图标主题编辑 / QR 导入是 C25；主题可视化编辑器是 E11；多格式直读
  是 F10——三者消费本格式，不在本文件内定义。
