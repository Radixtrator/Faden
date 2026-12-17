package io.github.radixtrator.resync.translate

import android.os.Build
import android.util.Log
import java.io.Closeable
import java.io.File

/**
 * Offline translation with Mozilla's translation engine (the one in Firefox), built into libfadentranslate.so from
 * app/src/main/cpp. Nothing here touches the network: models are files on the device, one per language pair, mostly
 * to or from English ([pivot] chains two for other pairs).
 *
 * The engine isn't thread-safe, so every call goes through one lock. Calls block (loading a model takes a moment,
 * translating a comment much less), so make them off the main thread.
 */
internal object TranslationEngine {
    private const val TAG = "TranslationEngine"
    private val lock = Any()

    /**
     * Whether the engine can run here. It needs Android 9 (the engine uses libc functions older versions lack) and a
     * 64-bit device (arm64 phones, x86_64 emulators); 32-bit ones get a stub library that says no.
     */
    val available: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && runCatching { System.loadLibrary("fadentranslate") }
            .mapCatching { nativeIsSupported() }
            .onFailure { Log.w(TAG, "Translation engine unavailable", it) }
            .getOrDefault(false)
    }

    /**
     * Loads the model for one language pair from its files (as Mozilla publishes them, unzipped): the model, its
     * vocabulary (separate source and target ones for Chinese and Japanese) and its shortlist. Throws
     * [IllegalStateException] if the engine rejects them.
     */
    fun load(model: File, srcVocab: File, trgVocab: File, shortlist: File): Model {
        check(available) { "Translation engine unavailable" }
        val handle = synchronized(lock) { nativeLoadModel(config(model, srcVocab, trgVocab, shortlist)) }
        return Model(handle)
    }

    /**
     * Translates [texts] with [model], one result per text, in order. With [html] the texts are HTML: the engine
     * translates the text and keeps the tags (links, bold, quotes) around the right words.
     */
    fun translate(model: Model, texts: List<String>, html: Boolean = false): List<String> = synchronized(lock) {
        nativeTranslate(model.open(), texts.utf8(), html).fromUtf8()
    }

    /** Translates through a middle language: [first] from the source into it, [second] from it into the target. */
    fun pivot(first: Model, second: Model, texts: List<String>, html: Boolean = false): List<String> = synchronized(lock) {
        nativePivot(first.open(), second.open(), texts.utf8(), html).fromUtf8()
    }

    // UTF-8 bytes rather than Strings across JNI: see translate_jni.cpp.
    private fun List<String>.utf8(): Array<ByteArray> = Array(size) { this[it].toByteArray(Charsets.UTF_8) }
    private fun Array<ByteArray>.fromUtf8(): List<String> = map { String(it, Charsets.UTF_8) }

    /** A loaded model. Close it to free its memory (tens of MB). */
    class Model internal constructor(private var handle: Long) : Closeable {
        internal fun open(): Long = handle.also { check(it != 0L) { "Model is closed" } }

        override fun close() = synchronized(lock) {
            if (handle != 0L) nativeFreeModel(handle)
            handle = 0L
        }
    }

    /**
     * The engine's settings, as Firefox uses them: greedy decoding (beam size 1) and the 8-bit maths the published
     * models are made for. Threads are 0 because the engine is driven from the calling thread.
     */
    private fun config(model: File, srcVocab: File, trgVocab: File, shortlist: File) = """
        models:
          - ${model.absolutePath}
        vocabs:
          - ${srcVocab.absolutePath}
          - ${trgVocab.absolutePath}
        shortlist:
          - ${shortlist.absolutePath}
          - false
        beam-size: 1
        normalize: 1.0
        word-penalty: 0
        max-length-break: 128
        mini-batch-words: 1024
        workspace: 128
        max-length-factor: 2.0
        skip-cost: true
        cpu-threads: 0
        quiet: true
        quiet-translation: true
        gemm-precision: int8shiftAlphaAll
        alignment: soft
        ssplit-mode: paragraph
    """.trimIndent()

    @JvmStatic private external fun nativeIsSupported(): Boolean
    @JvmStatic private external fun nativeLoadModel(config: String): Long
    @JvmStatic private external fun nativeFreeModel(model: Long)
    @JvmStatic private external fun nativeTranslate(model: Long, texts: Array<ByteArray>, html: Boolean): Array<ByteArray>
    @JvmStatic private external fun nativePivot(first: Long, second: Long, texts: Array<ByteArray>, html: Boolean): Array<ByteArray>
}
