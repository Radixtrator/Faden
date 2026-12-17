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

// Texts cross as UTF-8 byte arrays, not jstrings: JNI's string functions use "modified UTF-8", which splits emoji
// into surrogate halves the engine can't read, and NewStringUTF can abort on the real UTF-8 the engine returns.
std::vector<std::string> toStd(JNIEnv* env, jobjectArray texts) {
  jsize n = env->GetArrayLength(texts);
  std::vector<std::string> out;
  out.reserve(n);
  for (jsize i = 0; i < n; ++i) {
    auto bytes = static_cast<jbyteArray>(env->GetObjectArrayElement(texts, i));
    jsize length = env->GetArrayLength(bytes);
    std::string text(static_cast<size_t>(length), '\0');
    env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte*>(text.data()));
    out.push_back(std::move(text));
    env->DeleteLocalRef(bytes);
  }
  return out;
}

jobjectArray toJava(JNIEnv* env, const std::vector<Response>& responses) {
  jclass bytesClass = env->FindClass("[B");
  jobjectArray out = env->NewObjectArray(static_cast<jsize>(responses.size()), bytesClass, nullptr);
  for (size_t i = 0; i < responses.size(); ++i) {
    const std::string& text = responses[i].target.text;
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(text.size()));
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte*>(text.data()));
    env->SetObjectArrayElement(out, static_cast<jsize>(i), bytes);
    env->DeleteLocalRef(bytes);
  }
  return out;
}

// html: the texts are HTML; the engine translates the text between tags and puts the tags back around it.
std::vector<ResponseOptions> responseOptions(size_t n, bool html) {
  ResponseOptions options;
  options.qualityScores = false;
  // The engine moves tags into the translation by its word alignments, so HTML needs them.
  options.alignment = html;
  options.HTML = html;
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
    JNIEnv* env, jclass, jlong model, jobjectArray texts, jboolean html) {
  try {
    auto sources = toStd(env, texts);
    auto options = responseOptions(sources.size(), html == JNI_TRUE);
    return toJava(env, service().translateMultiple(handle(model)->model, std::move(sources), options));
  } catch (const std::exception& e) {
    throwJava(env, e.what());
    return nullptr;
  }
}

JNIEXPORT jobjectArray JNICALL Java_io_github_radixtrator_resync_translate_TranslationEngine_nativePivot(
    JNIEnv* env, jclass, jlong first, jlong second, jobjectArray texts, jboolean html) {
  try {
    auto sources = toStd(env, texts);
    auto options = responseOptions(sources.size(), html == JNI_TRUE);
    return toJava(env, service().pivotMultiple(handle(first)->model, handle(second)->model, std::move(sources), options));
  } catch (const std::exception& e) {
    throwJava(env, e.what());
    return nullptr;
  }
}

}  // extern "C"
