# Offline translation engine

Faden translates on the device with Mozilla's translation engine, the one behind Firefox's built-in page
translation. Nothing is sent anywhere: the engine and the language models run locally.

- Engine: [mozilla/translations](https://github.com/mozilla/translations), folder `inference/` (a fork of
  [bergamot-translator](https://github.com/browsermt/bergamot-translator) with Marian inside).
- Built into `libfadentranslate.so` from `CMakeLists.txt` here, with a small JNI bridge (`translate_jni.cpp`).
- Kotlin side: `io.github.radixtrator.resync.translate.TranslationEngine`.

## How the source gets here

The engine and its dependencies are about 100 MB, so they aren't in this repo. Gradle's `:app:fetchTranslationEngine`
task (in `app/build.gradle.kts`) clones them at a pinned commit into `faden/.deps/translation-engine/` (git-ignored),
checking out only `inference/` and the submodules it builds with. Every CMake step depends on it, so a normal build
fetches it once; it is fetched again only when the pinned commit changes. Builds need `git` on the PATH.

Android Studio runs CMake when it syncs. On a fresh checkout, run `./gradlew :app:fetchTranslationEngine` once
before syncing, or sync will stop at "FADEN_ENGINE_DIR isn't set".

## Faden's changes

To the engine's source, applied by the fetch task (it fails loudly if one stops applying):

1. `sentencepiece/src/trainer_interface.cc`: `constexpr` to `const` for one enum value, which NDK r29's clang rejects
   as a constant expression. Same behaviour.
2. `faiss/VectorTransform.h`: include `<x86intrin.h>` on every x86 build, not only Apple's. On desktop Linux,
   glibc's C++ library pulls it in by accident; Android's doesn't.

In `CMakeLists.txt` here, without touching the engine:

- ARM: the `ARM FMA SSE` definitions and `-flax-vector-conversions` for every folder. Marian sets them only in its
  own folder, and the translator code around it fails to compile without them.
- x86_64: ruy for float matrix maths. The engine otherwise expects Intel MKL there and aborts without it.
- Always optimised (Release), debug app builds included: unoptimised, it's too slow to use.

## Devices

- 64-bit (arm64-v8a phones, x86_64 emulators and Chromebooks): the engine.
- 32-bit (armeabi-v7a, x86): a stub library (`translate_stub.cpp`) that reports the engine as unsupported. Without a
  library for those CPUs, Android would refuse to install Faden on them at all.
- Android 9 or newer: the engine uses `glob` and `iconv`, which Android's libc has from API 28. The library is
  built for API 28, and `TranslationEngine.available` checks the version before loading it.

## Models

Not bundled. Mozilla publishes one model per language pair (mostly to or from English), each three files:
`model.*.intgemm.alphas.bin`, `vocab.*.spm` and `lex.50.50.*.s2t.bin` (gzipped as published, about 15 to 40 MB
together). `TranslationEngine.load` takes the unzipped files. Downloading and managing them is still to come.

## Checked so far

Outside Gradle, a static command-line build of the engine (same compiler, flags and patches) translated English to
Russian with Mozilla's published en-ru model:

- arm64-v8a, run under qemu: correct translation.
- x86_64, run natively: correct translation, about 0.3 s including loading the model.

`./gradlew :app:assembleDebug` builds it into the APK: about 10 MB per 64-bit library (uncompressed, 16 KB-page
aligned), a 3 KB stub for each 32-bit one. The first native build takes about 10 minutes on 4 cores.

Not yet run on a real phone, and the JNI bridge hasn't been exercised by a test.

## Updating the engine

1. Pick a newer commit of mozilla/translations and set it as `commit` in `fetchTranslationEngine`.
2. Compare its `.gitmodules` with the task's `submodules` list.
3. Build. If a patch no longer applies, the task says which; drop it if it was fixed upstream, otherwise update it.

## Licenses

The engine is MPL-2.0; Marian is MIT. Its bundled dependencies include SentencePiece and ruy (Apache-2.0), cpuinfo
and PCRE2 (BSD), and others under MIT, BSD and zlib licenses. The notices these require in binary distributions
must ship with the app before a release includes the engine.
