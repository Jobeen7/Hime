// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 合并功能登记表（纯函数）：把 66 项已登记清单收敛为可门控的
 * 功能大类，状态供设置页展示与后续移植里程碑使用。
 * 本表仅做登记，不加载任何重依赖，性能影响可忽略。
 * 状态语义：floating_keyboard READY 为输入法窗口内浮动真形态（键盘卡 +
 * 移动/缩放把手，开关真切换，比例存取）；F08 浮动候选窗（状态机 +
 * 手势执行 + 常用句学习）已可经 MergeWiring 取到，但真浮动候选视图
 * 未接（视图宿主待 F07 组装），保持 PREVIEW；external_rime_ipc PREVIEW：已配置端点时
 * 生产热路径经 KeyActionListener 真建连（#112，握手/鉴权 Socket + 回环单测），未配置端点时
 * 只走编解码回显（回显不是真 IPC，只保留为未配置时的回退与测试桩）；真机对真实外部引擎
 * 尚未验证，核验通过后翻 READY；script_extension PREVIEW 经 /script 窄拦截 + 白名单执行可达。
 *
 * A4 登记收口：READY 为 13 项真生产可达（scheme_presets、neighbor_correct、
 * clipboard_chunk、backup_unified、floating_keyboard、layout_yaml_import、
 * layout_ini_import、layout_converter、layout_editor、fuzzy_sound、theme_packs、icon_theme、syllable_strip）；布局三项（yaml/ini/converter）经
 * 设置页解析后应用到自定义布局存储再由键盘构建，模糊音经方案生效的
 * 补丁写入 <schema>.custom.yaml 并部署进引擎候选管线，均有生产调用；
 * 悬浮键盘为窗内浮动真形态（键盘卡 + 移动/缩放把手，开关真切换，比例存取）。
 * C25 图标主题 READY：编辑页应用经 LauncherIcon.setSelected 切桌面
 * 图标（42 项 Alias 登记只改启用位）、工具栏覆盖经
 * buildToolbarRenderer 的 centerIconOverrides 接线、QR 导入经
 * IconThemeQrImporter 解码校验后落盘，三者均有生产调用。
 * 主题包（theme_packs）为 14 套内置主题包经登记表进键盘配色解析，
 * 逐套切换生效（F09b）。
 * 可达带限含 F02=neighbor_correct (READY)、F04=multilang_engine (PREVIEW，
 * 粤语目录/下载/安装/切换/释义已接通，单测通过；真机逐项——下载安装、
 * 切粤语打候选、释义查询——尚未验证，核验通过后翻 READY)、F12=ai_assistant (PREVIEW，门控窄链真联网）、
 * F12b=foxlet_offline_translation (PREVIEW，包下载／切换／删除接通、
 * 离线可用、真机逐项未验证）、
 * F13=clipboard_sync (PREVIEW，同步传输三后端真实现＋设置页接线、
 * 未配置不联网；历史分页拉取＋图片/文件本体传输已接通（默认关闭）；
 * 历史分组／搜索／置顶／编辑与 Room 真源）、
 * F13c=clipboard_quick_sync (PREVIEW，磁贴本体 + 设置页接线已落地，
 * 同步传输经 ClipSyncCoordinator 接通，未配置不联网）、
 * F14=backup_unified (READY，BackupManager 真源 + 同一套 JSON 头部口令加密接通：
 * 清单四项新配置按载荷实际内容实采（剪贴板同步配置去口令、语音预设、
 * 统计配置、布局主题目录皮肤段），加密清单经 backupPackEncrypted／
 * backupUnpackEncrypted 走口令加密，全量出包／还原经 backupFullCreate／
 * backupFullRestore 接 BackupManager）。
 * F02 音节条（syllable_strip）READY：组字时药丸上方一行显示当前
 * 音节（真切分、只显示不可点选，引擎无音节选项动作）；内嵌输入
 * 模式下药丸本身不显示，音节条随之不显示（与药丸同限）。
 * 其余 PREVIEW 仅预览/回显、OFFLINE 零生产调用或仅演示；不得将预览/演示
 * 提升为 READY。早期“53 项”口径已删，以本表 67 项为准。C01 加 t9_self_train 后为 60 项；E07 加 neural_rerank 后为 64 项；E03 加 poetry_prompts 后为 65 项；E02 加 kb_screenshot 后为 66 项；C07 加 contacts_permission 后为 67 项。
 * t9_self_train（C01 九键词组自训）：PREVIEW——词组自训模型
 * （数字线词组计数 + 三元搭配 + 导出/导入/清除）+ 打字上屏学习
 * + 候选提升已接通生产分发路径（RimeEngine 组字码捕获/学习/
 * 重排）与候选设置页，单测通过；真机逐项（九键打词组、再打
 * 同串数字看提升、导出导入）尚未验证，核验通过后翻 READY。
 * F06 layout_editor
 * READY 口径：编辑器改键落盘（LayoutModel JSON）→ buildCustomKeyboard 经
 * LayoutKeyDefBuilder 建键盘 → 设为当前布局后下次进键盘生效，单测覆盖
 * 模型／编解码／YAML 往返／构建器。
 * 皮肤直读三项（skin_bds_direct / skin_yaml_direct / skin_json_direct）
 * 的 OFFLINE 语义：未逐项真机验收——不是零生产调用（F10 #121 已合入，
 * importSkin/activateSkin 已可经设置页走到生产路径，双 CI 与主线重验
 * 已绿）。逐项翻 READY 的条件：该种格式导入→快照有布局→激活→键盘
 * 渲染出键，四步在真机逐项通过；只跑通单测或只合入不翻。S12 结论：
 * 本表是功能验收门控，状态字段保留（删字段会动 67 项登记与设置页
 * 展示，不属皮肤运行时修法）；皮肤登记表本身（SkinCatalog）无状态
 * 字段，登记 = 列表、激活 = 单一 id。
 * skin_theme_editor（E11 主题可视化编辑器）：PREVIEW——编辑页
 * 真可用（改配色/单键 → 应用后真机键盘同步、补丁导出/导入），
 * 但像素级比对测试未在真机跑过，待阶段 3 验收后视情况升 READY。
 * appearance_editor（C26 外观编辑器 + 壁纸取色）：PREVIEW——预设/壁纸
 * 已接通生产配色路径（KeyboardColors.resolve + 偏好监听刷新），单测通过；
 * 真机键盘同步尚未验证，核验通过后翻 READY。
 * space_cursor_drag（C20 空格滑行移光标）：PREVIEW——空格键滑行按
 * 14dp 起步、24/12dp 自适应步进接通生产键盘（出厂空格 + 自创布局
 * 空格）与引擎移光标，单测通过；真机滑行手感尚未验证，核验通过后翻 READY。
 * layout_packs（F05b 预置键盘布局包）：PREVIEW——8 套内置包经登记表
 * 解析为 LayoutModel，主键盘构建链已接通（`custom:pack-*` 经
 * buildCustomKeyboard 建键盘）+ 布局页可切换 + 单测通过；逐套真机
 * 渲染尚未验证，核验通过后翻 READY。
 * ids_lookup（E08 部件反查 IDS）：PREVIEW——`I` 前缀反查（汉字部件/拼音
 * 混打，`I木木`→林、`I木口`→杏）+ IDS 文本数据另下载（读回校验 + 失败
 * 回滚）+ 候选栏前缀注入已接线，单测通过；真机键盘同步尚未验证，
 * 核验通过后翻 READY。
 * asr_failover（D04 主备引擎与本地兜底）：PREVIEW——主备切换纯策略 +
 * 兜底音频缓冲（切换不丢已录音频）+ 云端会话保留音频重放泵（2 倍速，
 * 先于新录音频）+ 离线端种子注入 + 窗口层主→备→本地串行切换已接通，
 * 单测通过；真机逐项（主失败切备、断网本地兜底、切换无丢音）尚未验证，
 * 核验通过后翻 READY。F11/D03 合入后链改取其后端与注册表（本项的
 * 引擎 id 已是配置层字符串，可直接对接，不另造映射）。
 * auto_punct（E06 自动标点）：PREVIEW——句末上屏触发、标点模型整段
 * 重写（模型未装／开关未开时静默不触发），单测通过；真机键盘同步
 * 尚未验证，核验通过后翻 READY。
 * self_update（D07 应用内自动更新检查）：PREVIEW——查 Hime 自身 GitHub
 * Release（VersionChecker，版本比较）+ 关于页应用内下载安装
 * （AppUpdateManager：大小双关卡 + 登记 SHA-256 校验）+ 前台下载服务
 * （ApkDownloadService：离页不取消、进度通知、完成点按安装）+ 键盘面板
 * 检查更新有新版时进关于页；单测通过，真机逐项（有新版提示下载安装、
 * 无新版报已是最新、下载失败诚实提示）尚未验证，核验通过后翻 READY。
 * update_mirror_hosts（C14 更新镜像与 Hosts 下载）：PREVIEW——
 * 用户自配镜像规则（保存前校验）改写方案更新出站地址、Hosts
 * 映射下载 + 自定义 DNS 已接通方案更新路径（检查 API／方案包／
 * 语法模型／Range 取指纹），大文件下载走断点续传（强 ETag +
 * 检查点 + SHA 强校验），设置页可切换镜像、管理 Hosts；单测
 * 通过，真机逐项（切镜像后走新镜像、断点续传、Hosts 失败诚实
 * 提示）尚未验证，核验通过后翻 READY。
 * hardware_keyboard（C05 硬件键盘设置）：PREVIEW——设置页 +
 * 选项持久化 + 输入法服务硬件按键接线（Ctrl+空格切语言、单独
 * Shift 轻按切中英、候选翻页三组键、工具快捷键、游戏直通）
 * 已接通生产路径，单测通过；光标跟随候选条放置与状态条模型
 * 为纯函数（经 MergeWiring 暴露），真浮动候选视图与真浮动状态条
 * 待悬浮宿主合入后挂接；真机逐项（接外接键盘后各设置生效、光标
 * 跟随候选条）尚未验证，核验通过后翻 READY。
 * contacts_permission（C07 联系人联想）：PREVIEW——独立开关（默认关）
 * + 授权说明 + 系统通讯录权限门控（没问过弹框、拒绝过讲用途、
 * 不再询问给系统设置入口）；开关开且已授权时打满人名拼音（或九键
 * 数字）后人名／号码插到首选后面，点选只上屏、不学习；联系人只读进
 * 内存（读音走自带字卡单字拼音表），关开关或收回权限即清表；密码框
 * 与不做个性化学习的输入框不给；联系人名字／号码不进剪贴板历史、
 * 不进自训学习。单测通过；真机逐项（开关联想、拒绝提示、收回权限
 * 清表）尚未验证，核验通过后翻 READY。
 */
object FeatureRegistry {

    enum class Category { LAYOUT, SCHEME, INPUT_STYLE, FLOATING, CLIPBOARD, BACKUP, AI_PLUGIN, ENGINE, APPEARANCE }

    enum class Status { READY, GATED, PLANNED, PREVIEW, OFFLINE }

    data class Entry(val id: String, val category: Category, val status: Status)

    val entries: List<Entry> = listOf(
        Entry("layout_yaml_import", Category.LAYOUT, Status.READY),
        Entry("layout_ini_import", Category.LAYOUT, Status.READY),
        Entry("layout_converter", Category.LAYOUT, Status.READY),
        Entry("layout_editor", Category.LAYOUT, Status.READY),
        Entry("skin_bds_direct", Category.LAYOUT, Status.OFFLINE),
        Entry("skin_yaml_direct", Category.LAYOUT, Status.OFFLINE),
        Entry("skin_json_direct", Category.LAYOUT, Status.OFFLINE),
        Entry("scheme_presets", Category.SCHEME, Status.READY),
        Entry("neighbor_correct", Category.INPUT_STYLE, Status.READY),
        Entry("fuzzy_sound", Category.INPUT_STYLE, Status.READY),
        // F02 音节条：组字时药丸上方显示当前音节（SyllableStrip 模型 +
        // PreeditPinnerView 行内显示，见 FeatureRegistry 头注的内嵌模式同限）。
        Entry("syllable_strip", Category.INPUT_STYLE, Status.READY),
        Entry("clipboard_chunk", Category.CLIPBOARD, Status.READY),
        Entry("floating_keyboard", Category.FLOATING, Status.READY),
        Entry("clipboard_sync", Category.CLIPBOARD, Status.PREVIEW),
        // F13b 剪贴板链接清洗：规则过滤器 + 随应用内置的 206 家提供商
        // 规则资产，入库前清洗追踪参数（不改已入库内容）；开关 + 规则
        // 更新 + 清洗前后预览已接通剪贴板设置页，单测通过；真机逐项
        // （复制带追踪参数的链接进历史、规则文件更新）尚未验证，
        // 核验通过后翻 READY。
        Entry("clipboard_clear_urls", Category.CLIPBOARD, Status.PREVIEW),
        // F13c 剪贴板同步快捷开关：磁贴本体 + 设置页“立即同步一次”
        // 接线 + 单测已落地；同步传输经 ClipSyncCoordinator 接通，
        // 未配置不联网。
        Entry("clipboard_quick_sync", Category.CLIPBOARD, Status.PREVIEW),
        // F13d 剪贴板建议超时：复制后提示条按设定秒数（默认 3 秒）
        // 显示，超时自动收起；设置页滑块可改（0 = 关闭，上限 300 秒）；
        // 单测通过，真机逐项尚未验证，核验通过后翻 READY。
        Entry("clipboard_suggestion_timeout", Category.CLIPBOARD, Status.PREVIEW),
        Entry("ai_assistant", Category.AI_PLUGIN, Status.PREVIEW),
        // F12b Foxlet 离线翻译 + 翻译包：包下载／切换／删除接通、离线可用、
        // 单测通过；真机逐项（下载／断网翻译／损坏包报错）尚未验证，
        // 核验通过后翻 READY。
        Entry("foxlet_offline_translation", Category.AI_PLUGIN, Status.PREVIEW),
        // D06 AI 编辑面板与 LLM 润色：润色提示词选择＋LLM 润色＋语音
        // 指令编辑＋历史缓存音频重跑（AiEditPolisher／AiEditUseCase／
        // AiEditRerunCoordinator，单测通过）；面板挂在 F12 助手 UI 下，
        // 本批只提供独立组件＋挂载契约（AiAssistantPanelHost），F12
        // 已合入、宿主（实现 AiAssistantPanelHost 并 register）待实现
        // （按 N04 排期）；未登记时识别后不弹面板，真机逐项验收待
        // 宿主实现后走，核验通过后翻 READY。
        Entry("ai_edit_panel", Category.AI_PLUGIN, Status.PREVIEW),
        // F04 多语种：粤语目录 + 下载（HTTPS 校验）/安装（根级包校验 +
        // 既有导入事务）/切换（仅已安装可切）+ 释义种子查表已接通设置页
        // 与键序路由（粤语激活时键序标记粤语引擎）；单测通过，真机逐项
        // （下载安装／切粤语打候选／释义查询）尚未验证，核验通过后翻 READY。
        Entry("multilang_engine", Category.ENGINE, Status.PREVIEW),
        Entry("external_rime_ipc", Category.ENGINE, Status.PREVIEW),
        // F21 外部目录：用户自选外部 Rime 工作目录（SAF 树选择 + 写入探针 +
        // 事务切换 + 部署锁 + 设置页入口），切换后方案根与皮肤库根同进退
        // （DataManager.schemeDirsRoot + skinLibraryRoot）；离线 flavor
        // （app/src/offline，移除 INTERNET）与外部 IPC 真建连（#112 已接）
        // 已在主线；单测通过，真机逐项（切换后词库/皮肤从新目录读取、
        // 离线包无联网能力）尚未验证，核验通过后翻 READY。
        Entry("external_rime_dir", Category.ENGINE, Status.PREVIEW),
        Entry("script_extension", Category.AI_PLUGIN, Status.PREVIEW),
        // F16 JS 工具栏插件：导入（真引擎识别）→ 目录登记 → 工具栏按钮 →
        // 点击执行（预览 + 撤销）；密钥按插件掩码存；白名单外域名拒并诚实提示；
        // 插件崩溃只产 Failed、不影响键盘；单测通过，真机逐项尚未验证，
        // 核验通过后翻 READY。
        Entry("js_toolbar_plugins", Category.AI_PLUGIN, Status.PREVIEW),
        Entry("backup_unified", Category.BACKUP, Status.READY),
        Entry("theme_packs", Category.INPUT_STYLE, Status.READY),
        Entry("icon_theme", Category.INPUT_STYLE, Status.READY),
        Entry("skin_theme_editor", Category.LAYOUT, Status.PREVIEW),
        // F08 浮动候选窗（状态机 + 手势执行 + 常用句学习，纯逻辑 + 接线，
        // 视图宿主待 F07 组装、真机未验，PREVIEW）：
        // 状态机（show/drag/dismiss）+ 手势执行（长按首/末、上滑选字、
        // 下滑降权）+ 常用句学习（7 天 3 次，默认关），单测通过；
        // 真机逐项（拖动跟手、长按上屏、学习复现）尚未验证，
        // 核验通过后翻 READY。
        Entry("floating_candidate", Category.FLOATING, Status.PREVIEW),
        // F05 自动键位生成：26 键/笔画板按方案画像生成、9/14/18 音节型
        // 才可折叠，生成结果为 LayoutModel、经 LayoutKeyDefBuilder 进
        // 通用布局键盘；单测通过，真机键盘同步尚未验证，核验通过后翻 READY。
        Entry("auto_layout", Category.LAYOUT, Status.PREVIEW),
        // C26 外观编辑器 + 壁纸取色：预设/壁纸已接通生产配色路径（KeyboardColors.resolve
        // + 偏好监听刷新），单测通过；真机键盘同步尚未验证，核验通过后翻 READY。
        Entry("appearance_editor", Category.APPEARANCE, Status.PREVIEW),
        // C20 空格滑行移光标：空格键滑行按 14dp 起步、24/12dp 自适应步进接通
        // 生产键盘（出厂空格 + 自创布局空格）与引擎移光标，单测通过；
        // 真机滑行手感尚未验证，核验通过后翻 READY。
        Entry("space_cursor_drag", Category.INPUT_STYLE, Status.PREVIEW),
        // C18 九宫格快捷符号：模型 + 轮换状态机 + 句号键接管 + 自定义
        // 设置页已接通生产分发路径（KeyActionListener 句号键分支），
        // 单测通过；真机点按轮换尚未验证，核验通过后翻 READY。
        Entry("t9_quick_symbols", Category.LAYOUT, Status.PREVIEW),
        // C01 九键词组自训：词组模型（数字线词组计数 + 三元搭配 +
        // 导出/导入/清除）+ 打字上屏学习 + 候选提升已接通生产
        // 分发路径（RimeEngine）与候选设置页，单测通过；真机逐项
        // （九键打词组、再打同串数字看提升、导出导入）尚未验证，
        // 核验通过后翻 READY。
        Entry("t9_self_train", Category.INPUT_STYLE, Status.PREVIEW),
        // C19 双拼提示：模型 + 方案 kind 门控 + 键盘副标刷新已接通
        // （切双拼方案即见、切全拼即隐），单测通过；真机键盘同步
        // 尚未验证，核验通过后翻 READY。
        Entry("shuangpin_hints", Category.INPUT_STYLE, Status.PREVIEW),
        // C21 附加布局：注音 41／仓颉 26／罗马字 26／假名 12 四套
        // LayoutModel 预设，经 custom:<id> 由通用布局键盘渲染，
        // 切换板第二行与布局编辑器附加布局组均可切入，单测通过；
        // 真机逐套渲染尚未验证，核验通过后翻 READY。
        Entry("extra_layouts", Category.LAYOUT, Status.PREVIEW),
        // F05b 预置键盘布局包：8 套内置包解析为 LayoutModel，主键盘构建链已接通
        // + 布局页可切换，单测通过；逐套真机渲染尚未验证，核验通过后翻 READY。
        Entry("layout_packs", Category.LAYOUT, Status.PREVIEW),
        // E01 上屏回退：退格右滑删最近一笔上屏，账本按实删量扣账；
        // 记账点为 MessageHandler 的 Commit 通道（候选上屏／剪贴板／
        // 常用语／符号同口径），密码框不记；单测通过，真机手感与
        // 编辑器实删计量尚未验证，核验通过后翻 READY。
        Entry("commit_rollback", Category.INPUT_STYLE, Status.PREVIEW),
        // F01 候选字卡与词库导入：长按候选弹字卡（读音／部首／笔画／拆字／
        // 笔顺／Unicode／五笔编码七项，离线表查值）＋ 词库导入页经磁盘
        // 原子写盘后按读音派生编码进 Rime live；单测通过，真机长按弹出
        // 与导入后打出新词尚未验证，核验通过后翻 READY。
        Entry("candidate_cards", Category.INPUT_STYLE, Status.PREVIEW),
        // C11 词库管理/查询：词库列表（内置/导入/用户词典）+ 查词 +
        // Rime 文件浏览已接通，单测通过；启用开关目前只是登记层开关，
        // 未接方案部署链（停用需重新部署才生效），真机键盘同步与
        // 大库性能尚未验证，核验通过后翻 READY。
        Entry("dict_manage", Category.SCHEME, Status.PREVIEW),
        // E08 部件反查 IDS：`I` 前缀反查（汉字部件/拼音混打）+ IDS 文本数据
        // 另下载（读回校验 + 失败回滚）+ 候选栏前缀注入已接线，单测通过；
        // 真机键盘同步尚未验证，核验通过后翻 READY。
        Entry("ids_lookup", Category.INPUT_STYLE, Status.PREVIEW),
        // E09 符号补全：成对符号全/半角两套 + 3 个独立开关（总／半角／
        // 全角），右半边跳过、密码框禁用已接通生产分发路径
        // （KeyActionListener.commitOrPair），单测通过；真机逐项
        // 尚未验证，核验通过后翻 READY。
        Entry("symbol_pairing", Category.INPUT_STYLE, Status.PREVIEW),
        // F11 语音清单扩充：离线模型编目（8 模型）+ 模型管理（下载／切换／
        // 卸载）+ 内存压力释放 + 语音纠错（词表＋二次校正把关）已接通，
        // 单测通过；真机逐项尚未验证，核验通过后翻 READY。
        Entry("voice_list", Category.ENGINE, Status.PREVIEW),
        // D03 ASR 供应商矩阵：21 项登记（云端 14 + 本地 7），6 个内置
        // 插件对应 5 项已接（豆包／阿里云／腾讯／通义千问／OpenAI／
        // SiliconFlow 走既有插件链路），其余 16 项设置页显示“未接入”、
        // 不可点选；单测通过；逐供应商真机识别尚未验证，核验通过后翻 READY。
        Entry("asr_vendors", Category.ENGINE, Status.PREVIEW),
        // D03 本地模型目录：7 项登记，下载源均未核对（Q34，GigaAm
        // 仅代码有载），无一可下载，不冒充可用；下载源逐项核对后
        // 逐项翻 PREVIEW。
        Entry("asr_local_models", Category.ENGINE, Status.OFFLINE),
        // D04 主备引擎与本地兜底：主失败按策略切备用（断网直跳本地）、
        // 保留音频随下一跳重放（云端重放泵／离线种子注入），窗口层
        // 主→备→本地串行切换已接通；单测通过，真机逐项尚未验证，
        // 核验通过后翻 READY。
        Entry("asr_failover", Category.ENGINE, Status.PREVIEW),
        // D05 外部语音输入接口：第三方应用经 AIDL 调 Hime 语音识别
        // （录音会话 + PCM 推流 + mock 联通测试），结果只回调用方
        // binder、不广播不落盘；开关默认关（设置页语音页可开）；
        // 单测通过，真机逐项（第三方应用调通一次识别）尚未验证，
        // 核验通过后翻 READY。
        Entry("external_voice_aidl", Category.ENGINE, Status.PREVIEW),
        // E06 自动标点：句末触发补标点（AutoPunctParser 纯判定 + 标点模型
        // 推理 + 整段替换，改写前回读校验、回退账本 consume/record 整句）；
        // 模型与语音共用同一份下载通道与模型根
        // （ModelDownloader.downloadPunctModel，model/punct/）；单测通过，
        // 真机键盘同步尚未验证，核验通过后翻 READY。
        Entry("auto_punct", Category.INPUT_STYLE, Status.PREVIEW),
        // C05 硬件键盘设置：设置页 + 选项持久化 + 输入法服务硬件
        // 按键接线（Ctrl+空格切语言、单独 Shift 轻按切中英、候选翻页
        // 三组键、工具快捷键、游戏直通）已接通生产路径，单测通过；
        // 光标跟随候选条放置与状态条模型为纯函数（MergeWiring 暴露），
        // 真浮动候选视图与真浮动状态条待悬浮宿主合入后挂接；真机逐项
        // （接外接键盘后各设置生效、光标跟随候选条）尚未验证，核验
        // 通过后翻 READY。
        Entry("hardware_keyboard", Category.INPUT_STYLE, Status.PREVIEW),
        // E04 外语学习：候选上方学习条（中文 + 英文释义，点行单独上屏），
        // 英语 CC-CEDICT（CC BY-SA 4.0，114,891 词）随包内置 .bge、
        // 首次从 assets 拷进私有目录；日语包下载源与许可证未核对（Q35），
        // 不加载、不提供下载入口、不出现；单测通过，真机逐项（释义显示、
        // 点行上屏、开关即时生效）尚未验证，核验通过后翻 READY。
        Entry("language_learning", Category.INPUT_STYLE, Status.PREVIEW),
        // F04a 粤语拼音：随包 Rime 方案（Hime 自研精简 schema + 上游
        // 韵书三表原样）经事务化安装落盘、卸载整包删除；查词模型
        // （JyutpingLookup）以真实词典验证 gwongdungwaa→廣東話等候选；
        // 安装/卸载与切方案（SchemeIdMap 已装命中）单测通过；真机
        // 部署后打出候选尚未验证，核验通过后翻 READY。
        Entry("jyutping_scheme", Category.SCHEME, Status.PREVIEW),
        // F16b JS 应用预设：哔哩哔哩翻译／LLM 助手／有道翻译 3 个预设按
        // js+meta 形态随包发行（BundledJsApps 清单制 + manifest 校验 +
        // 脚本语法校验 + 注册声明核对）；llm-assistant 只在此处计一次，
        // 与 F12 原生助手（ai_assistant）不重复；单测通过。真正执行等
        // F16 插件运行时提供宿主桥后才发生，真机逐项（安装／运行／上屏）
        // 尚未验证，核验通过后翻 READY。
        Entry("js_app_presets", Category.AI_PLUGIN, Status.PREVIEW),
        // D07 应用内自动更新检查：查 Hime 自身 GitHub Release + 关于页
        // 应用内下载安装 + 前台下载服务（离页不取消、进度通知、完成
        // 点按安装）+ 键盘面板检查更新有新版时进关于页；单测通过，
        // 真机逐项尚未验证，核验通过后翻 READY。
        Entry("self_update", Category.ENGINE, Status.PREVIEW),
        // C14 更新镜像与 Hosts 下载：用户自配镜像规则（保存前校验）
        // 改写方案更新出站地址、Hosts 映射下载 + 自定义 DNS 已接通
        // 方案更新路径，大文件下载走断点续传，设置页可切换镜像、
        // 管理 Hosts；单测通过，真机逐项尚未验证，核验通过后翻 READY。
        Entry("update_mirror_hosts", Category.SCHEME, Status.PREVIEW),
        // C09 扩展 AIDL API：第三方 App 提供文本工具/语音/专属面板的
        // AIDL 接口（协议 v1，四接口冻结顺序）+ 宿主发现/绑定/协商 +
        // 面板防泄漏门（密码框与无编辑器时关门、读/写有上限，候选词/
        // 按键/剪贴板/词典/宿主包名结构上不暴露）+ 示例扩展与设置页
        // （发现/开关/连接测试/试运行）；单测通过。真机逐项（跨 App
        // 绑定示例扩展、工具试运行、面板读写）尚未验证，核验通过后翻 READY。
        // 键盘内的调用入口（工具栏按钮、面板宿主接输入法服务）是后续项。
        Entry("addon_api", Category.AI_PLUGIN, Status.PREVIEW),
        // F07 分体键盘：逐行拆点（行中点默认，rowBreaks 可指定）+ 中央缺口
        // 行链内不可见占位格（缺口宽按间隙模型算），左右两半键均走同一条
        // 行链、可独立点按；默认 AUTOMATIC（>600dp 才分），手机竖屏不变；
        // 空格键渲染侧暂不剖半（整体落在左半，模型层已剖半），单测通过；
        // 真机逐项（宽屏分体、两半点按、空格可达）尚未验证，核验通过后翻 READY。
        Entry("split_keyboard", Category.FLOATING, Status.PREVIEW),
        // F07 单手模式：0/1/2 关/左/右循环，宽度 40%–100% 钳制、贴边留
        // 8dp；键盘窗非悬浮分支按 placement 收窄 + 偏移，默认关；单测通过；
        // 真机逐项（切左/切右、贴边、收窄后按键）尚未验证，核验通过后翻 READY。
        Entry("one_hand_mode", Category.FLOATING, Status.PREVIEW),
        // F07 横屏策略：超宽屏封顶 960dp 居中（默认关，偏好键控制），
        // 横屏键宽权重与横屏高度已有布局级口径；单测通过；真机逐项
        // （横屏封顶、居中、键宽）尚未验证，核验通过后翻 READY。
        Entry("landscape_keyboard", Category.FLOATING, Status.PREVIEW),
        // C22 跨端布局/外观 JSON 互通：wire 布局/外观文档全字段往返
        // 编解码（解码校验 + 编码从源树覆写、未知节点带回），与 F10
        // 直读同一套 schema；布局/外观桥接已接通（toLayoutModel /
        // layoutFromModel / appearanceFromStyle），单测通过；真机
        // 逐项（与对端文档互换）尚未验证，核验通过后翻 READY。
        Entry("cross_device_json", Category.LAYOUT, Status.PREVIEW),
        // C02 智能预测：预测开关（与候选页同一偏好键，引擎下一轮预测
        // 即用新值）+ 预测模型管理（状态／重新训练／清除）+ 用户学习
        // 数据管理（统计／导出／导入／保存／刷新）已接通设置页与
        // PredictionManager（重建经 Mutex 与部署串行）；ngram 行为层
        // 与语法模型沿用 Hime 已有实现。单测通过；真机逐项（开关即时
        // 生效、重训／清除／导入导出）尚未验证，核验通过后翻 READY。
        Entry("smart_prediction", Category.INPUT_STYLE, Status.PREVIEW),
        // C10 应用语言切换：简体中文（默认）+ 英文 values-en（设置面
        // 237 键已译）+ 跟随系统；入口在外观页应用外观组，33+ 框架
        // locale 自动重建生效、33 以下包裹 + 重建；输入法服务与全部
        // Activity 均包裹 locale；其余约 1500 键暂无翻译、回落中文，
        // 单测覆盖归一化与英文覆盖率；真机逐项（切英文设置页变英文、
        // 切回中文恢复）尚未验证，核验通过后翻 READY。
        Entry("app_language", Category.APPEARANCE, Status.PREVIEW),
        // C15 性能设置页：档位（自动／高／中／低／自定义）+ CPU 实测 +
        // 语音模型空闲释放 + 8 项开销开关（装饰／涟漪／音效／振动／联想／
        // 重排／统计／语音常驻）+ 估算开销说明，全部读写已有偏好键
        // （与各自设置页同一个值，改完立即生效）；开销数字全是估算，
        // 页上标明“未经本机实测，仅供参考”，高配实测分档线待真机复核；
        // 单测通过，真机逐项尚未验证，核验通过后翻 READY。
        Entry("perf_settings", Category.APPEARANCE, Status.PREVIEW),
        // E07 神经长句重排：用户自带模型导入（自训/外部两种格式按
        // 文件头分辨，模型不随包分发）+ 重排决策纯逻辑（汉字尺子/
        // 领先幅度/quality 加权）+ 候选管线第二遍接线，单测通过；
        // 打分运行环境尚未接入（SCORER_AVAILABLE 为 false），已导入
        // 的模型只保管、不参与打分，设置页如实显示“等待打分模块
        // 接入”；真机逐项（导入模型、重排生效）待打分模块落地后
        // 走，核验通过后翻 READY。
        Entry("neural_rerank", Category.ENGINE, Status.PREVIEW),
        // E03 诗词提示：打诗名或一句调出整首（9 内置词包经登记表进
        // 候选管线 + 可导入词包），点选整首上屏；单测通过；真机逐项
        // （打诗名出整首、点选上屏、导入词包）尚未验证，核验通过后翻 READY。
        Entry("poetry_prompts", Category.INPUT_STYLE, Status.PREVIEW),
        // E02 键盘内截图：工具栏按钮 + 设置页“立即截屏”走无障碍
        // takeScreenshot（API 30+，须用户在无障碍设置里手动开启本服务）；
        // 截后预览页可拖动框选裁剪、保存到相册（Pictures/Hime）或复制
        // 图片 Uri 到剪贴板；未授权／版本不支持／服务未连／受保护画面
        // 均诚实提示，不静默失败。常驻浮球未接：F07 悬浮窗只有键盘窗内
        // 形态（FloatingSurface 层叠／宽度口径），无系统悬浮窗宿主；
        // 识字未做：本机无文字识别引擎。单测通过，真机逐项尚未验证，
        // 核验通过后翻 READY。
        Entry("kb_screenshot", Category.FLOATING, Status.PREVIEW),
        // C07 联系人联想：独立开关（默认关）+ 授权说明 + 通讯录权限
        // 门控已接通设置页与候选管线（打满人名拼音或九键数字后插到
        // 首选后面，点选只上屏、不学习；只读内存，关开关或收回权限
        // 即清表；密码框与不做个性化学习的输入框不给），单测通过；
        // 真机逐项尚未验证，核验通过后翻 READY。
        Entry("contacts_permission", Category.INPUT_STYLE, Status.PREVIEW)
    )

    fun byCategory(category: Category): List<Entry> = entries.filter { it.category == category }

    fun readyIds(): List<String> = entries.filter { it.status == Status.READY }.map { it.id }
}
