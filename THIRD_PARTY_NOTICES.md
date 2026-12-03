# 第三方组件与许可证

Hime 基于开源组件构建。本文件是随应用分发的第三方组件索引：每个组件标注用途、版权归属与许可证；各许可证的全文见同仓库 `licenses/` 目录（见文末索引表）。

本文件以仓库根目录为**唯一维护源**：构建时由 Gradle 任务 `syncLicenses` 同步进 APK 的 `assets/licenses/`，应用内「关于 → 开源许可」读取的即是这一份。不要直接修改 `app/src/main/assets/` 或构建产物里的副本。

## 输入法引擎与原生库

| 组件 | 用途 | 版权 | 许可证 |
|---|---|---|---|
| librime（含 danjian 的修改版） | Rime 输入法引擎 | Copyright (c) 2014, RIME Developers | BSD 3-Clause |
| librime-lua | Lua 插件支持 | Copyright (c) 2021, librime-lua Developers | BSD 3-Clause |
| librime-octagram | 语法模型（语言模型）支持 | Copyright (c) 2014, RIME Developers | BSD 3-Clause |
| librime-predict | 预测插件 | librime-predict Developers | BSD 3-Clause |
| Lua 5.4 | 脚本运行时（随 librime-lua 引入） | Copyright (c) 1994-2024, Lua.org, PUC-Rio | MIT |
| OpenCC | 简繁转换 | OpenCC 作者 | Apache-2.0 |
| snappy | 压缩 | Copyright 2011, Google Inc. | BSD 3-Clause |
| glog | 日志 | Copyright (c) Google Inc. | BSD 3-Clause |
| yaml-cpp | YAML 解析 | Copyright (c) 2008-2015, Jesse Beder | MIT |
| leveldb | 词库存储 | Copyright (c) 2011, The LevelDB Authors | BSD 3-Clause |
| marisa-trie | 双数组字典 | Copyright (c) 2010-2025, Susumu Yata | BSD 2-Clause / LGPL-2.1-or-later 双许可（本项目按 BSD 2-Clause 条款使用） |
| Boost | C++ 基础库 | 各头文件作者 | Boost Software License 1.0 |

## 语音识别

| 组件 | 用途 | 版权 | 许可证 |
|---|---|---|---|
| sherpa-onnx（k2-fsa） | 离线语音识别运行时与模型 | k2-fsa / sherpa-onnx 作者 | Apache-2.0 |
| ONNX Runtime（Microsoft，随 sherpa-onnx AAR 分发） | 推理运行时 | Copyright (c) Microsoft Corporation | MIT |

注：仓库内的 sherpa-onnx AAR 还包含 Qualcomm QNN 运行时库，APK 打包时已全部剔除，不随应用分发。

### sherpa-onnx 库内嵌的组件（已自编关闭 TTS）

仓库内 AAR 中的三个 sherpa-onnx 原生库（`libsherpa-onnx-jni.so` / `libsherpa-onnx-c-api.so` / `libsherpa-onnx-cxx-api.so`）已由 Hime 从 sherpa-onnx 官方 v1.13.5 源码自行构建，替换上游开启语音合成（TTS）的预编译版本：使用官方 `build-android-arm64-v8a.sh`，参数 `SHERPA_ONNX_ENABLE_TTS=OFF`、`SHERPA_ONNX_ENABLE_C_API=ON`、`SHERPA_ONNX_ENABLE_QNN=OFF`，NDK 28.2.13676358；`libonnxruntime.so`（1.27.1）与 AAR 其余内容（classes.jar 等）保持上游原样、未改动。Hime 只使用其中的离线语音识别（ASR）路径，**不调用 TTS**。

自编库仍静态内含下列组件：

| 组件 | 说明 | 版权 | 许可证 |
|---|---|---|---|
| OpenFst | 有限状态转换器库（经 kaldifst 引入） | Copyright (c) Google Inc. | Apache-2.0 |
| kaldifst | Kaldi 风格 FST 封装 | kaldifst 作者（k2-fsa） | Apache-2.0 |
| kaldi-decoder | 解码器 | kaldi-decoder 作者（k2-fsa） | Apache-2.0 |
| simple-sentencepiece | 分词 | simple-sentencepiece 作者（k2-fsa） | Apache-2.0 |
| kaldi-native-fbank | 特征提取（待核：随附 .so 内未检出其源码路径字符串，上游 sherpa-onnx 的构建依赖包含此库） | kaldi-native-fbank 作者（k2-fsa） | Apache-2.0（待核实） |

关于 espeak-ng：上游预编译版本曾静态内含 espeak-ng（经 piper-phonemize 引入，GPL-3.0-or-later）与 piper-phonemize。自编关闭 TTS 后，两者均不再链接进上述原生库——已以字符串全量扫描核验（espeak-ng / piper / phonemize 相关字符串与符号为 0；JNI 导出符号与上游版本相比仅少 9 个 TTS 专用符号，Hime 从不调用），故 espeak-ng 不再随应用分发，此前的 GPL-3.0 对应源码提供义务随之消解。`licenses/GPL-3.0.txt` 保留备查。

## 离线翻译

| 组件 | 用途 | 版权 | 许可证 |
|---|---|---|---|
| Foxlet 0.5.0（`app/libs/foxlet-v0.5.0.aar`，Kotlin 层用 Kotlin 2.2.10 重编并打 preload 补丁；原生库与清单未改） | 离线翻译运行时 | Foxlet 作者 | MIT（本体；全文见应用内 `assets/licenses/Foxlet-LICENSE`，内含 Mozilla 翻译模型 MPL-2.0 等随附组件许可证） |
| Mozilla 翻译模型（Firefox Remote Settings 发布，经 Mozilla 官方 CDN 下载，不随包分发） | 离线翻译语言包 | Mozilla | MPL-2.0 |

## 安卓与 JVM 依赖（经 Maven Central / Google Maven 引入）

| 组件 | 用途 | 版权 | 许可证 |
|---|---|---|---|
| AndroidX（core-ktx、lifecycle、activity-compose、Compose UI/Material3、Room 等） | 安卓基础与界面 | Copyright (C) The Android Open Source Project | Apache-2.0 |
| Material Components for Android | 界面组件 | Copyright (C) The Android Open Source Project | Apache-2.0 |
| Kotlin 标准库 | 语言运行时 | Copyright 2010-2024 JetBrains s.r.o. 与 Kotlin 贡献者 | Apache-2.0 |
| kotlinx.coroutines | 协程 | Copyright 2016-2024 JetBrains s.r.o. | Apache-2.0 |
| kotlinx.serialization | 序列化 | Copyright 2017-2024 JetBrains s.r.o. | Apache-2.0 |
| OkHttp | HTTP 客户端 | Copyright (C) 2013 Square, Inc. | Apache-2.0 |
| Okio（随 OkHttp 引入） | IO 缓冲 | Copyright (C) 2013 Square, Inc. | Apache-2.0 |
| Apache Commons Compress | 压缩包处理 | Copyright (C) The Apache Software Foundation | Apache-2.0 |
| Timber | 日志 | Copyright (C) 2013 Jake Wharton | Apache-2.0 |
| Splitties | 安卓 DSL 工具集 | Copyright (C) 2015 Louis CAD | Apache-2.0 |
| Rhino（Mozilla，`org.mozilla:rhino:1.8.0`） | JS 引擎（语音插件的脚本运行时） | Mozilla | MPL-2.0 |

## 数据与方案

| 组件 | 用途 | 说明 |
|---|---|---|
| 万象拼音方案与词库（amzxyz/rime-wanxiang） | 内置输入方案与词库、方案更新 | CC BY 4.0（见下） |
| CC-CEDICT（MDBG） | 外语学习英文释义词库（`.bge` 二进制包，随包内置） | CC BY-SA 4.0（见下） |
| RIME-LMDG 语法模型（amzxyz） | 语法模型下载源 | 见其仓库说明 |
| predict.marisa 预测模型 | 内置候选预测模型数据（marisa-trie 格式） | 内置万象方案包随包分发物（resource.zip 内 `model/predict.marisa`），不在官方 lite zip 内，历次换方案包时原样保留；大小 37,366,176 字节与 sha256 登记见 tools/wanxiang-builtin/README.md，build-resource.sh 打包时校验一致后才进新包 |
| 九键词组自训模型的用户层文件格式（C01，CyIME 的 CylmNative 用户层语义） | 自训三元计数行 `a<TAB>b<TAB>w<TAB>count` | 仅格式与语义参考，未复制代码；实现为 Hime 原生 Kotlin，模型文件只存本机 |
| 诗词提示词包（10 个 `.bwx`，`app/src/main/assets/poetry/`） | 诗词提示：打诗名或一句调出整首 | 编译后数据（见下） |

诗词提示词包：内容为古典诗词文本（唐诗／宋词／楚辞／明诗／清诗／名句／对联／俗语／增广贤文）及毛泽东诗词；`.bwx` 包格式与读取机制源自 BambooIME（https://github.com/renwei0416-maker/BambooIME，GPL-3.0-or-later，与 Hime 同许可），Hime 侧以自有命名重写读取器（`PoetryPack`）、词包管理（`PoetryStore`）与查询（`PoetryLookup`），词包编译器见 `tools/poetry_pack.py`；许可证全文见 `licenses/GPL-3.0.txt`。

万象拼音方案与词库由 amzxyz 维护（https://github.com/amzxyz/rime-wanxiang），以 Creative Commons Attribution 4.0 International（CC BY 4.0）许可发布，许可证全文见 https://creativecommons.org/licenses/by/4.0/ 。Hime 内置的方案文件包含本地修改（方案清单启用、布局字段注入、功能选项段与 T9 拼写规则调整，明细见 tools/wanxiang-builtin/README.md）。

## 智能预测

智能预测设置与模型管理的交互形态参照 CyIME 的 `SmartPredictionSettingsScreen` / `SmartPredictionSettingsViewModel`（GPL-3.0，见 `licenses/GPL-3.0.txt`）：功能开关、模型管理（状态／重新训练／清除）与用户学习数据管理（统计／导出／导入／保存／刷新）三组操作的划分与流程。Hime 侧实现为原生重写（`SmartPredictionSettingsScreen` / `SmartPredictionSettingsViewModel` / `PredictionManager` 重建接口与 `UserCollocationStore` 管理接口），未复制参照实现的原文代码；预测行为层（ngram 预测与语法模型）沿用 Hime 已有实现。参照实现的联想行为（空格上屏联想／连续联想）与无痕组在 Hime 无对应行为层，本次未移植。
CC-CEDICT 由 MDBG 发布（https://cc-cedict.org/），以 Creative Commons Attribution-ShareAlike 4.0 International（CC BY-SA 4.0）许可发布，许可证全文见 https://creativecommons.org/licenses/by-sa/4.0/legalcode 。Hime 内置的 `app/src/main/assets/glossary/glossary-en-cedict-1.0.bge`（114,891 词 / 187,420 义项，sha256 `18f06995c92ae0b52cc43535935d6a4526d5758825831fbecf65aab541d00e4e`）是 CC-CEDICT 的改编版本（字段重排、去除交叉引用、按 `.bge` 二进制格式打包），依 CC BY-SA 4.0 同样以 CC BY-SA 4.0 提供；署名见随包 `app/src/main/assets/glossary/LICENSE-CC-CEDICT.txt`。本 App 的 GPL-3.0 代码许可不覆盖本数据文件。日语词库未随包分发：其数据为 LLM 批量生成，上游词典来源与许可证均未注明（Q35），核对出可合规分发的许可证之前不引入。

## 长句重排

| 组件 | 用途 | 说明 |
|---|---|---|
| 长句重排机制（BambooIME，renwei0416-maker/BambooIME，v3.9.7） | 神经长句重排的机制参照：模型包导入/分辨/偏好、上下文桥、重排决策规则 | GPL-3.0-or-later（与 Hime 同许可） |

机制参照对象：`core/NnlmContext.kt`、`infer/NnlmModelPack.kt`、`assets/lua/bamboo_nnlm.lua`、`jni/librime-plugins/bamboo-nnlm/`。Hime 的 Kotlin 实现（`input/neural/`：模型包、重排决策纯逻辑、上下文桥）为参照机制新写，未逐行复制对方源码；原生打分模块（GPT-2 前向 + lua 桥）本分支未移植，打分运行环境尚未接入。模型文件本身不在参照范围内：自训模型与外部长句模型文件（`nlrgpt2_nnlm.bin`，专有文件）均须由用户自备、从文件导入，Hime 不随包分发、不提供下载、不进仓库。

## 字体

| 组件 | 用途 | 许可证 |
|---|---|---|
| Xiaolai Mono 子集（随应用分发的文件名为 `fonts/hime-mono-regular.ttf`） | 键盘等宽字体显示 | SIL OFL 1.1 |

Xiaolai Mono：Copyright 2020-2024 LXGW (https://github.com/lxgw/kose-font)，Copyright 2014 Nozomi Seto (https://ja.osdn.net/projects/setofont/)。以 SIL Open Font License 1.1 发布，许可证全文见 `licenses/OFL-1.1.txt`（官方文本主页 https://openfontlicense.org ）。随应用分发的为该字体的子集：仅含 5 个码位（6 字形，含 .notdef），文件已改名 `hime-mono-regular.ttf`，不以原保留字体名分发；字体内部 nameID 未改动。

## 扩展接口

| 组件 | 用途 | 许可证 |
|---|---|---|
| 扩展 AIDL API（addon-api） | 第三方 App 提供文本工具/语音/专属面板的跨进程接口 | Apache-2.0 |

扩展 AIDL API 移植自松烟输入法（songyan）仓库的 `addon-api` / `addon-sample`（Apache-2.0）：四份 AIDL 接口的方法表与协议版本原样保留，包名、类名与宿主包名改为 Hime（`com.jobeen.hime.addon`），服务分发层抽为纯表实现以便单测；各源文件保留 SPDX Apache-2.0 头，许可证全文见 `licenses/Apache-2.0.txt`。

## 联系人联想

联系人联想的权限模型与查找表机制参照 CyIME 的 `ui/settings/ContactsPluginPermission.kt`（独立开关 + 打开时才申请通讯录权限 + 拒绝时提示）、`contacts/ContactSuggestions.kt`（只读内存、不学习、不备份、不同步、不联网，关开关或收回权限即清表）与 `contacts/ContactIndex.kt`（人名拼音键／首字母键／九键数字键、号码归一），以及 `plugins/contacts/manifest.yaml` 的授权说明（GPL-3.0，见 `licenses/GPL-3.0.txt`）。Hime 侧以自有命名重写（`data/merge/ContactIndex` / `ContactCandidates` / `ContactSuggestions` / `ContactsPrefs` / `ContactsPermissionGate`），读音源改为 Hime 自带的字卡单字拼音表（`assets/candidate-card/char-pinyin.tsv`），不做联系人插件本体（插件系统已剔除）；各源文件保留 SPDX GPL-3.0-or-later 头。

## 许可证全文索引

| 文件 | 许可证 |
|---|---|
| `licenses/Apache-2.0.txt` | Apache License 2.0 |
| `licenses/GPL-3.0.txt` | GNU General Public License 3.0 |
| `licenses/BSD-3-Clause.txt` | BSD 3-Clause |
| `licenses/BSD-2-Clause.txt` | BSD 2-Clause |
| `licenses/MIT.txt` | MIT License |
| `licenses/MPL-2.0.txt` | Mozilla Public License 2.0 |
| `licenses/BSL-1.0.txt` | Boost Software License 1.0 |
| `licenses/OFL-1.1.txt` | SIL Open Font License 1.1 |

CC BY 4.0 全文不在上述文件内，随万象方案一并分发，见 https://creativecommons.org/licenses/by/4.0/ 。CC BY-SA 4.0 全文亦不在上述文件内，随 CC-CEDICT 词库一并分发，见 https://creativecommons.org/licenses/by-sa/4.0/legalcode 。

## 本项目

Hime 自身代码（GPLv3）见根目录 LICENSE。

## Hime 派生说明（2026-11-27）

Hime 是以 Rime（中州韵）引擎为基础的 Android 输入法，由公开基线代码派生：

- 基线 commit：`4accdb178364a22312830680a99a38e394c31844`（v1.1.20.11），其 BSD 3-Clause 许可文本保留于 `licenses/BSD-3-Clause.txt`。
- 初始代码为上述基线，未合入其他输入法功能代码。
- Hime 本项目以 GNU GPLv3 重新发布，见根目录 `LICENSE`；基线及第三方组件版权归属见本文件各节，不删除原版权声明。
