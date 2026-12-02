# 粤语拼音方案包（F04a）来源说明

包文件：`jyutping.zip`（随应用内置，约 3.1 MB），安装时经 Hime 事务化
方案导入（`SchemePackageImport.importPackageTransaction`）落盘到方案
目录，卸载时整包删除。

## 包内文件

| 文件 | 来源 | 改动 |
|---|---|---|
| `jyutping.schema.yaml` | Hime 自研（F04a） | 方案结构与拼写代数参照上游方案，删掉对 luna_pinyin / stroke / cangjie5 三个外置方案的依赖，只留粤语拼音本表 |
| `jyutping.dict.yaml` | 上游 rime-jyutping，原样 | 未改一字 |
| `jyutping.phrase.dict.yaml` | 上游 rime-jyutping，原样 | 未改一字 |
| `jyutping.lettered.dict.yaml` | 上游 rime-jyutping，原样 | 未改一字 |
| `LICENSE.jyutping` | 上游 rime-jyutping | LGPL-3.0 全文，原样 |

上游：https://github.com/rime/rime-jyutping（取回时间 2026-12-02，
schema v0.15，dict 2020.08.8；字音数据来源见各词典文件头注释，
含 UNIHAN、LSHK 字音表、粵音小鏡等）。

## 与 boomker 参照的关系

任务卡指定参照为 boomker 顶层 `plugin/jyutping/`。实测该目录只有
插件壳（`plugin.xml` 声明 fcitx5-jyutping 域 + 空的 C++ 构建），无
任何韵书数据（libime-jyutping 子模块未检出、无数据文件）。因此韵书
数据与方案结构实际取自 Rime 粤语拼音方案的上游（rime-jyutping），
这是 Rime 生态的原生形态，与 Hime 全原生内置红线一致；未移植任何
插件壳代码。boomker 插件壳本身不含可移植的数据与逻辑。
