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
     * Loads the model for one language pair from its three files (as Mozilla publishes them, unzipped): the model,
     * its vocabulary and its shortlist. Throws [IllegalStateException] if the engine rejects them.
     */
    fun load(model: File, vocab: File, shortlist: File): Model {
        check(available) { "Translation engine unavailable" }
        val handle = synchronized(lock) { nativeLoadModel(config(model, vocab, shortlist)) }
        return Model(handle)
    }

    /** Translates [texts] with [model], one result per text, in order. */
    fun translate(model: Model, texts: List<String>): List<String> = synchronized(lock) {
        nativeTranslate(model.open(), texts.toTypedArray()).toList()
    }

    /** Translates through a middle language: [first] from the source into it, [second] from it into the target. */
    fun pivot(first: Model, second: Model, texts: List<String>): List<String> = synchronized(lock) {
        nativePivot(first.open(), second.open(), texts.toTypedArray()).toList()
    }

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
    private fun config(model: File, vocab: File, shortlist: File) = """
        models:
          - ${model.absolutePath}
        vocabs:
          - ${vocab.absolutePath}
          - ${vocab.absolutePath}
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
    @JvmStatic private external fun nativeTranslate(model: Long, texts: Array<String>): Array<String>
    @JvmStatic private external fun nativePivot(first: Long, second: Long, texts: Array<String>): Array<String>
}
