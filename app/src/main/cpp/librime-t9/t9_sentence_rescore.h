// SPDX-License-Identifier: Apache-2.0
//
// 整句重排：上文（光标前已上屏文字）参与句分数（§3.2-16）。
//
// 纯函数模块，不依赖 librime 会话对象与 JNI（与 t9_session.h 同口
// 径），可在主机上单测。算法即来源提交的句引擎重排补丁（+44/−4）
// 的上文解析与分数融合部分：
//   - 上文以 "\x1e" + 已上屏文本编码，空串 = 未知（密码框／读不到／
//     上一轮未打完）；输入框空着时编码为 "\x1e"，按句首算。
//   - 从尾部往前最多取 16 个汉字，遇第一个非汉字即停（句界）；
//     截出的历史经词组模型切词，末两词作首词历史。
//   - 分数融合：score = plain + w * (score_with_context - plain)。
//
// 本模块只含上文解析、分数融合与上文存取；真正的词组模型绑定与
// 翻译器调用点（重排栈）尚未移植——见模块头注释的未决口径：
// T9RescoreNgram 是模型侧的抽象缝，翻译器侧调用点须随重排栈
// 移植一并落地，此前本模块的解析／融合结果无消费方（Kotlin 接
// 线只负责把上文送进原生层存取）。

#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace hime::t9 {

// 词组模型侧的最小抽象（重排栈移植时由真实模型适配）：
// Decompose 把一段文本切为模型词 id 序列；Bos 为句首 id；kUnseen
// 为模型未见词 id。约定：非空输入至少产出一个 id（未知词用
// kUnseen）；本模块另有空结果守卫，见 ParseLeftContext。
struct T9RescoreNgram {
    static constexpr int32_t kUnseen = -1;

    virtual ~T9RescoreNgram() = default;

    virtual int32_t Bos() const = 0;
    virtual void Decompose(const std::string& text,
                           std::vector<int32_t>* parts) const = 0;
};

// 解析出的上文历史：known=false 时分数不变；known=true 时
// prev2/prev1 为首词的两个历史模型词（Bos = 句首）。
struct LeftContext {
    bool known = false;
    int32_t prev2 = T9RescoreNgram::kUnseen;
    int32_t prev1 = T9RescoreNgram::kUnseen;
};

// 上文解析（来源算法逐行对应）：context_weight <= 0、
// left_context 为空或首字节不是 '\x1e'、ngram 为空时 known=false。
// 16 字窗口、汉字判定、切词、Bos/kUnseen 规则见实现。
LeftContext ParseLeftContext(const std::string& left_context,
                             double context_weight,
                             const T9RescoreNgram* ngram);

// 分数融合：!context_known 或 initials_only 时返回 plain；否则
// 返回 plain + context_weight * (with_context - plain)。
double BlendSentenceScore(double plain, double with_context,
                          double context_weight, bool initials_only,
                          bool context_known);

// 上文存取（已编码形："\x1e"+文本；空串 = 未知）。JNI 桥写入，
// 重排栈移植后由翻译器调用点读取；与引擎会话无关，故用进程内
// 持有＋互斥保护。换方案时调用方须以空串清掉残留。
void SetLeftContext(const std::string& encoded_left_context);
std::string GetLeftContext();

}  // namespace hime::t9
