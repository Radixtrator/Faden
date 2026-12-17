// libfadentranslate.so for 32-bit devices, which the translation engine isn't built for: it only says so.
#include <jni.h>

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_radixtrator_resync_translate_TranslationEngine_nativeIsSupported(JNIEnv*, jclass) {
  return JNI_FALSE;
}
