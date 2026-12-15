// The JNI side of TranslationEngine.kt: loads translation models and translates with Mozilla's engine.
//
// Not thread-safe: the engine's BlockingService isn't, so TranslationEngine calls in here from one thread at a time.

#include <jni.h>

#include <memory>
#include <string>
#include <vector>

#include "translator/parser.h"
#include "translator/response.h"
#include "translator/response_options.h"
#include "translator/service.h"
#include "translator/translation_model.h"

using marian::bergamot::BlockingService;
using marian::bergamot::Response;
using marian::bergamot::ResponseOptions;
using marian::bergamot::TranslationModel;

namespace {

BlockingService& service() {
  static BlockingService instance{BlockingService::Config{}};
  return instance;
}

// A model handle on the Kotlin side is a pointer to one of these.
struct ModelHandle {
  std::shared_ptr<TranslationModel> model;
};

ModelHandle* handle(jlong h) { return reinterpret_cast<ModelHandle*>(h); }

void throwJava(JNIEnv* env, const char* message) {
  jclass cls = env->FindClass("java/lang/IllegalStateException");
  if (cls != nullptr) env->ThrowNew(cls, message);
}

std::string toStd(JNIEnv* env, jstring s) {
  const char* chars = env->GetStringUTFChars(s, nullptr);
  std::string out(chars);
  env->ReleaseStringUTFChars(s, chars);
  return out;
}

std::vector<std::string> toStd(JNIEnv* env, jobjectArray texts) {
  jsize n = env->GetArrayLength(texts);
  std::vector<std::string> out;
  out.reserve(n);
  for (jsize i = 0; i < n; ++i) {
    auto s = static_cast<jstring>(env->GetObjectArrayElement(texts, i));
    out.push_back(toStd(env, s));
    env->DeleteLocalRef(s);
  }
  return out;
}

jobjectArray toJava(JNIEnv* env, const std::vector<Response>& responses) {
  jclass stringClass = env->FindClass("java/lang/String");
  jobjectArray out = env->NewObjectArray(static_cast<jsize>(responses.size()), stringClass, nullptr);
  for (size_t i = 0; i < responses.size(); ++i) {
    jstring s = env->NewStringUTF(responses[i].target.text.c_str());
    env->SetObjectArrayElement(out, static_cast<jsize>(i), s);
    env->DeleteLocalRef(s);
  }
  return out;
}

std::vector<ResponseOptions> plainOptions(size_t n) {
  ResponseOptions options;
  options.qualityScores = false;
  options.alignment = false;
  options.HTML = false;
  return std::vector<ResponseOptions>(n, options);
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL Java_io_github_radixtrator_resync_translate_TranslationEngine_nativeIsSupported(JNIEnv*, jclass) {
  return JNI_TRUE;
}

JNIEXPORT jlong JNICALL Java_io_github_radixtrator_resync_translate_TranslationEngine_nativeLoadModel(
    JNIEnv* env, jclass, jstring config) {
  try {
    auto options = marian::bergamot::parseOptionsFromString(toStd(env, config), /*validate=*/false);
    auto* h = new ModelHandle{std::make_shared<TranslationModel>(options)};
    return reinterpret_cast<jlong>(h);
  } catch (const std::exception& e) {
    throwJava(env, e.what());
    return 0;
  }
}

JNIEXPORT void JNICALL Java_io_github_radixtrator_resync_translate_TranslationEngine_nativeFreeModel(
    JNIEnv*, jclass, jlong model) {
  delete handle(model);
}

JNIEXPORT jobjectArray JNICALL Java_io_github_radixtrator_resync_translate_TranslationEngine_nativeTranslate(
    JNIEnv* env, jclass, jlong model, jobjectArray texts) {
  try {
    auto sources = toStd(env, texts);
    auto options = plainOptions(sources.size());
    return toJava(env, service().translateMultiple(handle(model)->model, std::move(sources), options));
  } catch (const std::exception& e) {
    throwJava(env, e.what());
    return nullptr;
  }
}

JNIEXPORT jobjectArray JNICALL Java_io_github_radixtrator_resync_translate_TranslationEngine_nativePivot(
    JNIEnv* env, jclass, jlong first, jlong second, jobjectArray texts) {
  try {
    auto sources = toStd(env, texts);
    auto options = plainOptions(sources.size());
    return toJava(env, service().pivotMultiple(handle(first)->model, handle(second)->model, std::move(sources), options));
  } catch (const std::exception& e) {
    throwJava(env, e.what());
    return nullptr;
  }
}

}  // extern "C"
