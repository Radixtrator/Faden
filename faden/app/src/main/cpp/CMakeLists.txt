# Offline translation: Mozilla's translation engine (the one behind Firefox's built-in page translation, from
# github.com/mozilla/translations, folder inference/) built into libfadentranslate.so with a small JNI bridge.
#
# The engine's source isn't in this repo (about 100 MB with its dependencies). Gradle's fetchTranslationEngine task
# clones it at a pinned commit and passes its folder in as FADEN_ENGINE_DIR. See TRANSLATION-ENGINE.md.
cmake_minimum_required(VERSION 3.22)
project(fadentranslate C CXX)

# 32-bit devices get a stub that only says the engine isn't there: the engine isn't built for them, but an APK with
# native code installs only on CPUs it has a library for, and Faden itself should still install everywhere.
if(ANDROID_ABI STREQUAL "armeabi-v7a" OR ANDROID_ABI STREQUAL "x86")
  add_library(fadentranslate SHARED translate_stub.cpp)
  return()
endif()

if(NOT FADEN_ENGINE_DIR)
  message(FATAL_ERROR "FADEN_ENGINE_DIR isn't set; build through Gradle so fetchTranslationEngine runs first.")
endif()

# The engine is unusably slow unoptimised, so it's always built for speed, debug app builds included.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

# What the engine builds: CPU only, no Intel MKL, no docs, no tests or command-line tools, and PCRE2 (for its
# sentence splitter) built from source, since Android has none to link against.
set(COMPILE_CUDA OFF CACHE BOOL "" FORCE)
set(USE_MKL OFF CACHE BOOL "" FORCE)
set(USE_DOXYGEN OFF CACHE BOOL "" FORCE)
set(COMPILE_TESTS OFF CACHE BOOL "" FORCE)
set(COMPILE_UNIT_TESTS OFF CACHE BOOL "" FORCE)
set(GIT_SUBMODULE OFF CACHE BOOL "" FORCE)
set(SSPLIT_USE_INTERNAL_PCRE2 ON CACHE BOOL "" FORCE)

if(ANDROID_ABI STREQUAL "arm64-v8a")
  set(BUILD_ARCH "armv8-a" CACHE STRING "" FORCE)
  # Marian turns these on for ARM, but only in its own folder; the translator code around it needs them too (it
  # includes Marian's headers, which pick their ARM versions by them). Set here, they reach every folder below.
  add_compile_definitions(ARM FMA SSE)
  add_compile_options(-flax-vector-conversions)
elseif(ANDROID_ABI STREQUAL "x86_64")
  # A baseline any x86_64 Android device has; the matrix maths picks faster instructions at runtime.
  set(BUILD_ARCH "x86-64" CACHE STRING "" FORCE)
  # On x86 the engine expects Intel MKL for its float maths, which can't ship in an app; ruy, which it uses on ARM,
  # has x86 kernels too.
  set(USE_RUY ON CACHE BOOL "" FORCE)
  set(USE_RUY_SGEMM ON CACHE BOOL "" FORCE)
else()
  message(FATAL_ERROR "No translation engine build for ${ANDROID_ABI}")
endif()

add_subdirectory(${FADEN_ENGINE_DIR}/inference engine EXCLUDE_FROM_ALL)

add_library(fadentranslate SHARED translate_jni.cpp)
target_link_libraries(fadentranslate PRIVATE bergamot-translator-source android log)
