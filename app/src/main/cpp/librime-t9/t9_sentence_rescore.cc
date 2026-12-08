// SPDX-License-Identifier: Apache-2.0
//
// 整句重排上文解析与分数融合（§3.2-16）。算法与来源提交的
// T9RescoreSentences 上文块逐行对应（16 字窗口、汉字判定、
// Bos/kUnseen 规则、融合公式）；两处偏离来源、均为防御性守卫，
// 见下文注释。

#include "t9_sentence_rescore.h"

#include <mutex>

namespace hime::t9 {
namespace {

// 汉字判定（与来源一致）：U+3400–U+4DBF、U+4E00–U+9FFF、U+3007。
bool IsHan(uint32_t c) {
    return (c >= 0x3400 && c <= 0x4DBF) || (c >= 0x4E00 && c <= 0x9FFF) ||
           c == 0x3007;
}

// 从字节下标 pos（字符末尾之后）向前解一个 UTF-8 码点，pos 回退
// 到该字符起始；非法序列按 U+FFFD 计（非汉字，调用方按句界停）。
uint32_t PrevCodePoint(const std::string& s, size_t* pos) {
    size_t end = *pos;
    if (end == 0) return 0xFFFD;
    size_t i = end - 1;
    unsigned char lead = static_cast<unsigned char>(s[i]);
    if (lead < 0x80) {
        *pos = i;
        return lead;
    }
    // 连续字节 10xxxxxx 至多 3 个；回退到起始字节再解码。
    size_t start = i;
    while (start > 0 && (static_cast<unsigned char>(s[start]) & 0xC0) == 0x80 &&
           end - start <= 3) {
        --start;
    }
    // 起始字节必须是多字节引导字节，否则按非法处理。
    unsigned char b0 = static_cast<unsigned char>(s[start]);
    size_t len = 0;
    uint32_t cp = 0;
    if ((b0 & 0xE0) == 0xC0) {
        len = 2;
        cp = b0 & 0x1F;
    } else if ((b0 & 0xF0) == 0xE0) {
        len = 3;
        cp = b0 & 0x0F;
    } else if ((b0 & 0xF8) == 0xF0) {
        len = 4;
        cp = b0 & 0x07;
    } else {
        *pos = end - 1;
        return 0xFFFD;
    }
    if (start + len != end) {
        *pos = end - 1;
        return 0xFFFD;
    }
    for (size_t j = 1; j < len; ++j) {
        unsigned char cb = static_cast<unsigned char>(s[start + j]);
        if ((cb & 0xC0) != 0x80) {
            *pos = end - 1;
            return 0xFFFD;
        }
        cp = (cp << 6) | (cb & 0x3F);
    }
    *pos = start;
    return cp;
}

std::mutex g_left_context_mutex;
std::string g_left_context;

}  // namespace

LeftContext ParseLeftContext(const std::string& left_context,
                             double context_weight,
                             const T9RescoreNgram* ngram) {
    LeftContext out;
    // 偏离 1（防御）：来源假定 ngram 非空；空指针时按未知处理，
    // 不解引用。
    if (context_weight <= 0 || left_context.empty() ||
        left_context[0] != '\x1e' || ngram == nullptr) {
        return out;
    }
    const std::string history = left_context.substr(1);
    size_t run = history.size();
    size_t chars = 0;
    bool bounded = false;
    while (chars < 16 && run != 0) {
        size_t at = run;
        const uint32_t c = PrevCodePoint(history, &at);
        if (!IsHan(c)) {
            bounded = true;
            break;
        }
        run = at;
        ++chars;
    }
    if (chars == 0) {
        // 光标前紧邻非汉字（标点或输入框为空）：按句首算。
        out.prev1 = ngram->Bos();
    } else {
        std::vector<int32_t> parts;
        ngram->Decompose(history.substr(run), &parts);
        // 偏离 2（防御）：来源直接取 parts.back()；空结果时按句首
        // 算，不越界读。
        if (parts.empty()) {
            out.prev1 = ngram->Bos();
        } else {
            out.prev1 = parts.back();
            out.prev2 = parts.size() >= 2
                            ? parts[parts.size() - 2]
                            : (bounded ? ngram->Bos()
                                       : T9RescoreNgram::kUnseen);
            if (out.prev1 == T9RescoreNgram::kUnseen) {
                out.prev2 = T9RescoreNgram::kUnseen;
            }
        }
    }
    out.known = true;
    return out;
}

double BlendSentenceScore(double plain, double with_context,
                          double context_weight, bool initials_only,
                          bool context_known) {
    if (!context_known || initials_only) return plain;
    return plain + context_weight * (with_context - plain);
}

void SetLeftContext(const std::string& encoded_left_context) {
    std::lock_guard<std::mutex> lock(g_left_context_mutex);
    g_left_context = encoded_left_context;
}

std::string GetLeftContext() {
    std::lock_guard<std::mutex> lock(g_left_context_mutex);
    return g_left_context;
}

}  // namespace hime::t9
