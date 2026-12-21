// SPDX-License-Identifier: GPL-3.0-or-later
//
// 长句重排打分器的 JNI 桥：模型按路径+大小+修改时间缓存一份，
// 导入/下载换文件后下一次打分自动重载；全部打分串行化（候选管线
// 本就是单批顺序执行），避免模型替换与在途打分交错。任何失败
// 返回 null，Kotlin 侧原样放行候选，绝不抛异常进候选管线。

#include <jni.h>

#include <mutex>
#include <string>
#include <sys/stat.h>
#include <vector>

#include "nnlm_scorer.h"

namespace {

std::mutex g_mu;
hime::nnlm::Model* g_model = nullptr;
std::string g_model_key;

std::string FileKey(const std::string& path) {
  struct stat st {};
  if (stat(path.c_str(), &st) != 0) return "";
  return path + "|" + std::to_string(static_cast<long long>(st.st_size)) +
         "|" + std::to_string(static_cast<long long>(st.st_mtime));
}

// 调用方须持有 g_mu。文件变了就释放旧模型重载；载入失败清缓存，
// 下次打分再试（导入半截文件时不把坏状态钉死）。
hime::nnlm::Model* ModelFor(const std::string& path) {
  const std::string key = FileKey(path);
  if (key.empty()) return nullptr;
  if (g_model != nullptr && key == g_model_key) return g_model;
  if (g_model != nullptr) {
    hime::nnlm::Free(g_model);
    g_model = nullptr;
    g_model_key.clear();
  }
  g_model = hime::nnlm::Load(path);
  if (g_model != nullptr) g_model_key = key;
  return g_model;
}

std::string JString(JNIEnv* env, jstring value) {
  if (value == nullptr) return "";
  const char* chars = env->GetStringUTFChars(value, nullptr);
  if (chars == nullptr) return "";
  std::string out(chars);
  env->ReleaseStringUTFChars(value, chars);
  return out;
}

}  // namespace

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_jobeen_hime_input_neural_NeuralRerankNative_scoreNative(
    JNIEnv* env, jobject /*thiz*/, jstring model_path,
    jobjectArray texts, jstring context) {
  if (model_path == nullptr || texts == nullptr) return nullptr;
  const std::string path = JString(env, model_path);
  const std::string ctx = JString(env, context);
  const jsize n = env->GetArrayLength(texts);
  if (n <= 0) return nullptr;
  std::vector<std::string> batch;
  batch.reserve(static_cast<size_t>(n));
  for (jsize i = 0; i < n; ++i) {
    auto item = static_cast<jstring>(env->GetObjectArrayElement(texts, i));
    batch.push_back(JString(env, item));
    if (item != nullptr) env->DeleteLocalRef(item);
  }

  std::vector<float> scores;
  {
    std::lock_guard<std::mutex> lock(g_mu);
    hime::nnlm::Model* model = ModelFor(path);
    if (model == nullptr) return nullptr;
    if (!hime::nnlm::ScoreMany(model, ctx, batch, &scores)) return nullptr;
  }
  if (scores.size() != batch.size()) return nullptr;
  jfloatArray out = env->NewFloatArray(static_cast<jsize>(scores.size()));
  if (out == nullptr) return nullptr;
  env->SetFloatArrayRegion(out, 0, static_cast<jsize>(scores.size()),
                           scores.data());
  return out;
}
