package io.github.radixtrator.resync.translate

import io.github.radixtrator.resync.data.Http
import io.github.radixtrator.resync.data.long
import io.github.radixtrator.resync.data.obj
import io.github.radixtrator.resync.data.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

/** One direction Mozilla publishes a model for, such as de → en. Codes are Mozilla's: mostly ISO 639-1, plus zh_hant and hbs. */
data class LanguagePair(val from: String, val to: String) {
    val key get() = "$from-$to"
}

/** A published model: where its files are (gzipped, relative to the catalog's base URL) and how big it is. */
data class ModelEntry(
    val pair: LanguagePair,
    val model: String,
    val srcVocab: String,
    val trgVocab: String,
    val shortlist: String,
    /** The unzipped model file's size and SHA-256, to check the download. */
    val modelSize: Long,
    val modelHash: String?,
) {
    /** Roughly what the download costs: the model is most of it; vocabularies and shortlist add about a tenth. */
    val approxBytes get() = modelSize + modelSize / 10
}

/** Mozilla's list of published models, as Firefox's translation team publishes it for their own tools. */
data class ModelCatalog(val baseUrl: String, val models: Map<String, ModelEntry>) {
    operator fun get(pair: LanguagePair) = models[pair.key]

    /** Languages with a model into English: what a comment can be translated from. */
    val sources: List<String> get() = models.values.filter { it.pair.to == ENGLISH }.map { it.pair.from }.sorted()

    /** Languages with a model out of English, plus English: what a comment can be translated into. */
    val targets: List<String> get() = (models.values.filter { it.pair.from == ENGLISH }.map { it.pair.to } + ENGLISH).distinct().sorted()

    /** A detected language as one with a model into English: Croatian, Serbian and Bosnian share one, as do the Norwegians. */
    fun sourceFor(code: String): String? {
        val sources = sources.toSet() + ENGLISH
        return when {
            code in sources -> code
            code in setOf("hr", "sr", "bs") && "hbs" in sources -> "hbs"
            code in setOf("nn", "no") && "nb" in sources -> "nb"
            else -> null
        }
    }

    /**
     * The models that take [from] to [to]: one when either is English, otherwise two through English, as Firefox
     * does. Null when Mozilla has no model for a leg.
     */
    fun route(from: String, to: String): List<ModelEntry>? {
        if (from == to) return emptyList()
        val legs = if (from == ENGLISH || to == ENGLISH) listOf(LanguagePair(from, to)) else listOf(LanguagePair(from, ENGLISH), LanguagePair(ENGLISH, to))
        return legs.map { this[it] ?: return null }
    }

    companion object {
        const val ENGLISH = "en"

        /**
         * Reads Mozilla's models.json. A pair can list several models; this takes the one released for Android,
         * else the one released everywhere, and skips pairs with neither (experiments and Nightly-only models).
         */
        fun parse(text: String): ModelCatalog {
            val root = Json.parseToJsonElement(text) as JsonObject
            val base = root.string("baseUrl") ?: DEFAULT_BASE
            val models = root.obj("models").orEmpty().mapNotNull { (key, value) ->
                val candidates = (value as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
                val pick = candidates.firstOrNull { it.string("releaseStatus") == "Release Android" }
                    ?: candidates.firstOrNull { it.string("releaseStatus") == "Release" }
                    ?: return@mapNotNull null
                entry(pick)?.let { key to it }
            }.toMap()
            return ModelCatalog(base, models)
        }

        private fun entry(o: JsonObject): ModelEntry? {
            val from = o.string("sourceLanguage") ?: return null
            val to = o.string("targetLanguage") ?: return null
            val files = o.obj("files") ?: return null
            val model = files.obj("model") ?: return null
            fun path(name: String) = files.obj(name)?.string("path")
            val vocab = path("vocab")
            return ModelEntry(
                pair = LanguagePair(from, to),
                model = model.string("path") ?: return null,
                srcVocab = path("srcVocab") ?: vocab ?: return null,
                trgVocab = path("trgVocab") ?: vocab ?: return null,
                shortlist = path("lexicalShortlist") ?: return null,
                modelSize = model.long("uncompressedSize") ?: 0,
                modelHash = model.string("uncompressedHash"),
            )
        }

        private const val DEFAULT_BASE = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data"
    }
}

/** A downloaded model's files on the device. */
data class InstalledModel(val pair: LanguagePair, val dir: File) {
    val model get() = File(dir, MODEL)
    val srcVocab get() = File(dir, SRC_VOCAB)
    val trgVocab get() = File(dir, TRG_VOCAB)
    val shortlist get() = File(dir, SHORTLIST)
    val bytes get() = dir.listFiles()?.sumOf { it.length() } ?: 0L

    internal companion object {
        const val MODEL = "model.bin"
        const val SRC_VOCAB = "srcvocab.spm"
        const val TRG_VOCAB = "trgvocab.spm"
        const val SHORTLIST = "lex.bin"
    }
}

/**
 * The models on the device and Mozilla's catalog of the rest. Everything lives in the app's files under
 * translation/: the catalog (fetched at most once a week) and one folder per downloaded pair, written to a temporary
 * folder and renamed into place once complete and checked, so a half-finished download never looks installed.
 */
class TranslationModels(filesDir: File) {
    private val root = File(filesDir, "translation")
    private val modelsDir = File(root, "models")
    private val catalogFile = File(root, "catalog.json")
    private val catalogLock = Mutex()
    private var catalog: ModelCatalog? = null
    private val client by lazy { Http.base.newBuilder().readTimeout(60, TimeUnit.SECONDS).build() }

    /** Mozilla's catalog: from memory, the saved copy if under a week old, else the network, else any saved copy. */
    suspend fun catalog(): ModelCatalog = catalogLock.withLock {
        catalog?.let { return it }
        withContext(Dispatchers.IO) {
            val saved = catalogFile.takeIf { it.isFile }
            val fresh = saved != null && System.currentTimeMillis() - saved.lastModified() < CATALOG_MAX_AGE_MS
            val text = if (fresh) saved.readText() else runCatching { fetchCatalog() }.getOrElse { e -> saved?.readText() ?: throw e }
            ModelCatalog.parse(text).also { catalog = it }
        }
    }

    private fun fetchCatalog(): String {
        val request = Request.Builder().url(CATALOG_URL).build()
        val text = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Catalog: HTTP ${response.code}")
            response.body.string()
        }
        ModelCatalog.parse(text) // Only keep a copy that reads.
        root.mkdirs()
        val tmp = File(root, "catalog.json.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(catalogFile)) throw IOException("Couldn't save the catalog")
        return text
    }

    fun installed(): List<InstalledModel> = modelsDir.listFiles()
        ?.filter { it.isDirectory && !it.name.endsWith(TMP) }
        ?.mapNotNull { dir -> pairOf(dir.name)?.let { InstalledModel(it, dir) } }
        ?.filter { it.model.isFile && it.srcVocab.isFile && it.trgVocab.isFile && it.shortlist.isFile }
        .orEmpty()

    fun installed(pair: LanguagePair): InstalledModel? = installed().firstOrNull { it.pair == pair }

    fun delete(pair: LanguagePair) {
        File(modelsDir, pair.key).deleteRecursively()
    }

    /**
     * Downloads [entry] and unzips it into place, reporting progress from 0 to 1. Cancelling the coroutine stops it
     * and leaves nothing behind.
     */
    suspend fun download(catalog: ModelCatalog, entry: ModelEntry, onProgress: (Float) -> Unit): InstalledModel = withContext(Dispatchers.IO) {
        val target = File(modelsDir, entry.pair.key)
        val tmp = File(modelsDir, entry.pair.key + TMP)
        tmp.deleteRecursively()
        tmp.mkdirs()
        try {
            // Weights by size: the model is about nine tenths of the download.
            val parts = buildList {
                add(Triple(entry.model, InstalledModel.MODEL, 0.85f))
                add(Triple(entry.shortlist, InstalledModel.SHORTLIST, 0.05f))
                if (entry.srcVocab == entry.trgVocab) {
                    add(Triple(entry.srcVocab, InstalledModel.SRC_VOCAB, 0.10f))
                } else {
                    add(Triple(entry.srcVocab, InstalledModel.SRC_VOCAB, 0.05f))
                    add(Triple(entry.trgVocab, InstalledModel.TRG_VOCAB, 0.05f))
                }
            }
            var done = 0f
            for ((path, name, weight) in parts) {
                val hash = if (name == InstalledModel.MODEL) entry.modelHash else null
                fetch("${catalog.baseUrl}/$path", File(tmp, name), hash) { onProgress(done + weight * it) }
                done += weight
            }
            if (entry.srcVocab == entry.trgVocab) File(tmp, InstalledModel.SRC_VOCAB).copyTo(File(tmp, InstalledModel.TRG_VOCAB))
            target.deleteRecursively()
            if (!tmp.renameTo(target)) throw IOException("Couldn't save the model")
            onProgress(1f)
            InstalledModel(entry.pair, target)
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Fetches one gzipped file, unzipping as it arrives and, given [sha256], checking the result. */
    private suspend fun fetch(url: String, into: File, sha256: String?, onProgress: (Float) -> Unit) {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Model download: HTTP ${response.code}")
            val body = response.body
            val total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            val counted = object : java.io.FilterInputStream(body.byteStream()) {
                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { n ->
                    if (n > 0) {
                        read += n
                        if (total > 0) onProgress((read.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
            GZIPInputStream(counted, BUFFER).use { input ->
                into.outputStream().buffered(BUFFER).use { out ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            if (sha256 != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(sha256, ignoreCase = true)) throw IOException("Model download was damaged")
            }
        }
    }

    private fun pairOf(name: String): LanguagePair? {
        val parts = name.split('-')
        return if (parts.size == 2 && parts.all { it.isNotEmpty() }) LanguagePair(parts[0], parts[1]) else null
    }

    companion object {
        const val CATALOG_URL = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/db/models.json"
        private const val CATALOG_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val TMP = ".partial"
        private const val BUFFER = 64 * 1024

        /** A language's name in [locale], for Mozilla's codes (zh_hant, hbs) as well as ISO ones. */
        fun languageName(code: String, locale: Locale = Locale.getDefault()): String = when (code) {
            "zh" -> Locale.forLanguageTag("zh-Hans").getDisplayName(locale)
            "zh_hant" -> Locale.forLanguageTag("zh-Hant").getDisplayName(locale)
            "hbs" -> listOf("hr", "sr", "bs").joinToString(" / ") { Locale.forLanguageTag(it).getDisplayLanguage(locale) }
            else -> Locale.forLanguageTag(code).getDisplayLanguage(locale).ifBlank { code }
        }.replaceFirstChar { it.titlecase(locale) }
    }
}
