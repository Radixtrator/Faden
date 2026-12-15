import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.baselineprofile)
}

// Where :app:fetchTranslationEngine puts the translation engine's source (see the task below).
val translationEngineDir: Provider<Directory> = rootProject.layout.projectDirectory.dir(".deps/translation-engine")

android {
    namespace = "io.github.radixtrator.resync"
    // Compose's alpha BOM needs 37.1+.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        // The app was called Resync; changing the ID would make it a separate app that existing installs can't update to.
        applicationId = "io.github.radixtrator.resync"
        minSdk = 26
        targetSdk = 37
        // Release builds take these from the tag (see .github/workflows/release.yml): -PversionCode=… -PversionName=…
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("versionName").orNull ?: "0.1.0"

        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DFADEN_ENGINE_DIR=${translationEngineDir.get().asFile.absolutePath}",
                    // The engine uses libc functions Android has from 9 on; TranslationEngine checks before loading it.
                    "-DANDROID_PLATFORM=android-28",
                    "-DANDROID_STL=c++_static",
                )
                // 64-bit gets the engine; 32-bit only a stub, so the app still installs there (see CMakeLists.txt).
                abiFilters += listOf("arm64-v8a", "x86_64", "armeabi-v7a", "x86")
            }
        }
    }

    // Offline translation (app/src/main/cpp): Mozilla's engine with a JNI bridge. Pinned so every machine and CI
    // builds the same thing; r28+ also aligns the library for 16 KB-page devices.
    ndkVersion = "29.0.14206865"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    // The release key comes from the environment (CI secrets), so it never lives in the repo. Without it, release
    // builds stay unsigned. Every published release must use the same key, or Obtainium/Android can't update in place.
    val releaseKeystore = System.getenv("RESYNC_KEYSTORE")?.let(::file)?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("RESYNC_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RESYNC_KEY_ALIAS")
                keyPassword = System.getenv("RESYNC_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
            // The bundled demo feed (Setup's "browse demo data") is for checking the UI, not for users.
            buildConfigField("boolean", "DEMO", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            buildConfigField("boolean", "DEMO", "true")
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// The baseline profile is recorded on release-like builds (:baselineprofile drives the demo feed), so those builds get
// the demo data and Setup's demo button too.
androidComponents {
    onVariants { variant ->
        if (variant.buildType in setOf("nonMinifiedRelease", "benchmarkRelease")) {
            variant.buildConfigFields?.put("DEMO", com.android.build.api.variant.BuildConfigField("boolean", "true", null))
            variant.sources.assets?.addStaticSourceDirectory("src/debug/assets")
        }
    }
}

/**
 * Clones Mozilla's translation engine (github.com/mozilla/translations, folder inference/) and the submodules it
 * builds with, at a pinned commit, then applies Faden's patches. Only inference/ is checked out. The clone lives
 * outside build/, so a clean doesn't fetch it again; changing [commit] does.
 */
abstract class FetchTranslationEngine @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Input abstract val repository: Property<String>
    @get:Input abstract val commit: Property<String>
    @get:Input abstract val submodules: ListProperty<String>
    @get:Internal abstract val directory: DirectoryProperty

    /** Holds the commit last fetched; the task is up to date while it matches. */
    @get:OutputFile val marker: Provider<RegularFile> get() = directory.file(".faden-engine-commit")

    @TaskAction
    fun fetch() {
        val dir = directory.get().asFile
        val markerFile = marker.get().asFile
        val wanted = commit.get()
        if (markerFile.isFile && markerFile.readText().trim() == wanted) return
        dir.deleteRecursively()
        dir.mkdirs()
        fun git(vararg args: String, at: File = dir) = exec.exec { workingDir = at; commandLine("git", *args) }
        git("init", "-q")
        git("remote", "add", "origin", repository.get())
        git("sparse-checkout", "set", "inference")
        git("fetch", "-q", "--depth", "1", "origin", wanted)
        git("-c", "advice.detachedHead=false", "checkout", "-q", "--detach", "FETCH_HEAD")
        git("submodule", "update", "-q", "--init", "--depth", "1", *submodules.get().toTypedArray())
        // ruy's CPU feature detection is a submodule of its own.
        git("submodule", "update", "-q", "--init", "--depth", "1", "third_party/cpuinfo",
            at = dir.resolve("inference/marian-fork/src/3rd_party/ruy"))
        patch(dir)
        markerFile.writeText(wanted)
    }

    /** Faden's changes to the engine's source; each is listed in TRANSLATION-ENGINE.md. */
    private fun patch(dir: File) {
        // SentencePiece: newer clang (NDK r29) rejects this out-of-range enum value as a constant expression. A
        // plain const behaves the same.
        replaceOnce(
            dir.resolve("inference/marian-fork/src/3rd_party/sentencepiece/src/trainer_interface.cc"),
            "constexpr unicode_script::ScriptType kAnyType",
            "const unicode_script::ScriptType kAnyType",
        )
        // faiss: on x86 it uses SSE types without including their header, which glibc's C++ library happens to pull
        // in and Android's doesn't. Include it on every x86 build, not only Apple's.
        replaceOnce(
            dir.resolve("inference/marian-fork/src/3rd_party/faiss/VectorTransform.h"),
            "#if defined(__APPLE__) && !defined(__arm64__)\n#include <x86intrin.h>",
            "#if defined(__x86_64__) || defined(__i386__)\n#include <x86intrin.h>",
        )
    }

    private fun replaceOnce(file: File, old: String, new: String) {
        val text = file.readText()
        check(text.split(old).size == 2) { "Patch for ${file.name} no longer applies: update FetchTranslationEngine" }
        file.writeText(text.replace(old, new))
    }
}

val fetchTranslationEngine = tasks.register<FetchTranslationEngine>("fetchTranslationEngine") {
    repository = "https://github.com/mozilla/translations"
    // To update: pick a newer commit, check the submodule list below against its .gitmodules, and rebuild.
    commit = "69c16b73f5e907466799d79e14b8df2241479c41"
    submodules = listOf(
        "inference/3rd_party/ssplit-cpp",
        "inference/marian-fork/src/3rd_party/sentencepiece",
        "inference/marian-fork/src/3rd_party/ruy",
        "inference/marian-fork/src/3rd_party/simd_utils",
        "inference/marian-fork/src/3rd_party/intgemm",
    )
    directory = translationEngineDir
}

// Every CMake step (configure and build, each variant and ABI) needs the engine's source first.
tasks.configureEach {
    if (name.contains("CMake") || name.startsWith("externalNativeBuild")) dependsOn(fetchTranslationEngine)
}

baselineProfile {
    // Regenerated on request (./gradlew :app:generateBaselineProfile), not on every release build.
    automaticGenerationDuringBuild = false
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.coil.gif)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.androidx.browser)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.kotlin.test.junit)
}
