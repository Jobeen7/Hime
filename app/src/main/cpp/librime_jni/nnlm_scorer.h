// SPDX-License-Identifier: GPL-3.0-or-later
//
// 字级神经网络语言模型：给整句候选打分（长句重排）。
//
// 支持两种模型文件，结构与权重完全一致，只有容器不同：
//   - WTNN（自训模型导出，权重为 f16）
//   - 外部长句模型（TFLite flatbuffer，权重为 f32）
//
// 结构：3 层 GPT-2，d=256，4 头，FF=1024，最长 512 位置，
// 词表按模型文件自带。机制参照开源长句重排实现
// （GPL-3.0-or-later，归属见 THIRD_PARTY_NOTICES.md）。
#ifndef HIME_NNLM_SCORER_H_
#define HIME_NNLM_SCORER_H_

#include <string>
#include <vector>

namespace hime {
namespace nnlm {

struct Model;

// 读取模型文件；失败返回 nullptr（原因可通过 LastError() 取得）。
Model* Load(const std::string& path);
void Free(Model* model);

// 上一次 Load 失败的原因，供日志使用。
const std::string& LastError();

int VocabSize(const Model* model);

// 批量打分：同一段上文 + 多条候选。序列按 [BOS] + 上文（最多
// 24 字）+ 候选喂入，只累加候选每个字的 logP；上文只作条件，
// 不参与计分。上文前缀只前向一次并跨批缓存（上文不变时复用），
// 随后每条候选各自续算。UTF-8 输入，不认识的字按 UNK 处理。
// texts 与 scores 一一对应；模型不可用 / 文本为空 / 序列超长
// 返回 false，调用方原样放行候选。
bool ScoreMany(const Model* model, const std::string& context,
               const std::vector<std::string>& texts,
               std::vector<float>* scores);

}  // namespace nnlm
}  // namespace hime

#endif  // HIME_NNLM_SCORER_H_
