package io.github.radixtrator.resync.translate

import android.content.Context
import android.icu.util.ULocale
import android.os.Build
import android.text.Html
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextLanguage
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.radixtrator.resync.data.Comment
import io.github.radixtrator.resync.data.Post
import io.github.radixtrator.resync.data.SettingsStore
import io.github.radixtrator.resync.data.plainText
import io.github.radixtrator.resync.i18n.AppLanguage
import io.github.radixtrator.resync.i18n.t
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Something to translate: a comment, or a post's text and title. [key] is its fullname; [html] is Reddit's HTML of
 * its text (blank for none), [text] the plain text language detection reads.
 */
data class TranslateTarget(val key: String, val html: String, val text: String, val title: String? = null) {
    companion object {
        fun of(comment: Comment) = TranslateTarget(
            key = comment.fullname,
            html = comment.bodyHtml.ifBlank { comment.body.takeIf { it.isNotBlank() }?.let { "<p>" + Html.escapeHtml(it) + "</p>" }.orEmpty() },
            text = plainText(comment.bodyHtml, comment.body),
        )

        fun of(post: Post): TranslateTarget {
            val body = plainText(post.selfTextHtml.orEmpty(), post.selfText)
            return TranslateTarget(
                key = post.fullname,
                html = post.selfTextHtml?.takeIf { it.isNotBlank() }
                    ?: post.selfText.takeIf { it.isNotBlank() }?.let { "<p>" + Html.escapeHtml(it) + "</p>" }.orEmpty(),
                // The title as well, so a short post still gives detection something to go on.
                text = listOf(post.title, body).filter { it.isNotBlank() }.joinToString("\n\n"),
                title = post.title,
            )
        }
    }
}

/** Where a translation is up to. */
sealed interface Translation {
    /** Downloading models ([progress] 0 to 1) or, with [progress] null, translating. */
    data class Working(val progress: Float? = null) : Translation

    /**
     * Translated from [from]: the text into [html] (blank when there was none) and, for a post, its title into
     * [title]. [showing] is false while the original is shown instead.
     */
    data class Done(val html: String, val from: String, val showing: Boolean = true, val title: String? = null) : Translation
}

/** A question the comment screen asks before translating. */
sealed interface TranslatePrompt {
    val target: TranslateTarget

    /** The models for [from] → [to] aren't downloaded yet: [missing] would be fetched, about [bytes] in all. */
    data class Download(override val target: TranslateTarget, val from: String, val to: String, val missing: List<ModelEntry>, val bytes: Long) : TranslatePrompt

    /** The comment's language couldn't be told: pick it from [options]. */
    data class PickSource(override val target: TranslateTarget, val options: List<String>) : TranslatePrompt
}

/**
 * Translates comments and posts on the device with [TranslationEngine]. Mozilla's models are downloaded once per language
 * pair, when first needed and only after asking; after that translating works offline and sends nothing anywhere.
 *
 * Comments are translated as HTML, so links, quotes and formatting survive. Results are kept for the session,
 * by comment, in [states].
 */
class Translator(
    private val context: Context,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
) {
    val models = TranslationModels(context.filesDir)

    /** By comment or post fullname. */
    val states = mutableStateMapOf<String, Translation>()

    /** Shown by [TranslatePromptHost] on the comment screen. */
    var prompt by mutableStateOf<TranslatePrompt?>(null)
        private set

    /** Whether translating can work on this device at all; when false, offer nothing. */
    val available: Boolean get() = TranslationEngine.available

    private val jobs = mutableMapOf<String, Job>()
    private val loadLock = Mutex()
    private val loaded = LinkedHashMap<LanguagePair, TranslationEngine.Model>()

    /** The menu's item for [target]: translate, or flip between the translation and the original. */
    fun toggle(target: TranslateTarget) {
        when (val state = states[target.key]) {
            is Translation.Done -> states[target.key] = state.copy(showing = !state.showing)
            is Translation.Working -> Unit
            null -> start(target)
        }
    }

    fun toggle(comment: Comment) = toggle(TranslateTarget.of(comment))

    fun dismissPrompt() {
        prompt = null
    }

    /** The comment's language, picked by hand after detection failed. */
    fun pickSource(prompt: TranslatePrompt.PickSource, from: String) {
        this.prompt = null
        start(prompt.target, from)
    }

    /** Download the models [prompt] asked about, then translate. */
    fun confirmDownload(prompt: TranslatePrompt.Download) {
        this.prompt = null
        val key = prompt.target.key
        launch(key) {
            val catalog = models.catalog()
            states[key] = Translation.Working(0f)
            val total = prompt.missing.sumOf { it.approxBytes }.coerceAtLeast(1)
            var before = 0L
            var shown = -1
            for (entry in prompt.missing) {
                models.download(catalog, entry) { fraction ->
                    val percent = (((before + entry.approxBytes * fraction) / total) * 100).toInt()
                    // Once a percent: progress comes per network read, far more often than worth redrawing.
                    if (percent != shown) {
                        shown = percent
                        states[key] = Translation.Working(percent / 100f)
                    }
                }
                before += entry.approxBytes
            }
            translate(prompt.target, prompt.from, prompt.to)
        }
    }

    fun cancel(key: String) {
        jobs.remove(key)?.cancel()
        states.remove(key)
    }

    private fun start(target: TranslateTarget, knownSource: String? = null) {
        val key = target.key
        launch(key) {
            states[key] = Translation.Working()
            val catalog = models.catalog()
            val sources = catalog.sources.toSet() + ModelCatalog.ENGLISH
            val from = knownSource ?: detect(target.text)?.let(catalog::sourceFor)
            if (from == null) {
                states.remove(key)
                prompt = TranslatePrompt.PickSource(target, sources.sortedBy { TranslationModels.languageName(it) })
                return@launch
            }
            val to = targetLanguage(catalog)
            if (from == to) {
                states.remove(key)
                toast(t("Already in {0}", TranslationModels.languageName(to)))
                return@launch
            }
            val route = catalog.route(from, to)
            if (route == null) {
                states.remove(key)
                toast(t("Can't translate {0} into {1} yet", TranslationModels.languageName(from), TranslationModels.languageName(to)))
                return@launch
            }
            val missing = route.filter { models.installed(it.pair) == null }
            if (missing.isNotEmpty()) {
                states.remove(key)
                prompt = TranslatePrompt.Download(target, from, to, missing, missing.sumOf { it.approxBytes })
                return@launch
            }
            translate(target, from, to)
        }
    }

    private suspend fun translate(target: TranslateTarget, from: String, to: String) {
        val key = target.key
        states[key] = Translation.Working()
        val route = models.catalog().route(from, to) ?: error("No route")
        val (html, title) = withContext(Dispatchers.Default) {
            loadLock.withLock {
                val legs = route.map { model(it.pair) }
                fun run(texts: List<String>, html: Boolean) = when (legs.size) {
                    1 -> TranslationEngine.translate(legs[0], texts, html)
                    else -> TranslationEngine.pivot(legs[0], legs[1], texts, html)
                }
                val body = target.html.takeIf { it.isNotBlank() }?.let { run(listOf(it), html = true).first() }.orEmpty()
                body to target.title?.let { run(listOf(it), html = false).first() }
            }
        }
        states[key] = Translation.Done(html, from, title = title)
    }

    /** A loaded model, kept for the next comment; the oldest is freed past [LOADED_MAX] (each is tens of MB). */
    private fun model(pair: LanguagePair): TranslationEngine.Model {
        loaded.remove(pair)?.let { loaded[pair] = it; return it }
        val files = models.installed(pair) ?: error("Model missing: ${pair.key}")
        val model = TranslationEngine.load(files.model, files.srcVocab, files.trgVocab, files.shortlist)
        loaded[pair] = model
        while (loaded.size > LOADED_MAX) {
            val oldest = loaded.keys.first()
            loaded.remove(oldest)?.close()
        }
        return model
    }

    /** Frees a model before its files are deleted. */
    suspend fun delete(pair: LanguagePair) {
        loadLock.withLock { loaded.remove(pair)?.close() }
        withContext(Dispatchers.IO) { models.delete(pair) }
    }

    private fun launch(key: String, block: suspend CoroutineScope.() -> Unit) {
        jobs[key]?.cancel()
        jobs[key] = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                states.remove(key)
                toast(t("Couldn't translate: {0}", e.message ?: e.javaClass.simpleName))
            } finally {
                jobs.remove(key)
            }
        }
    }

    /**
     * The comment's language from Android's own on-device language detector (Android 10 and newer). Null when it
     * can't tell, isn't sure, or isn't there.
     */
    private suspend fun detect(text: String): String? = withContext(Dispatchers.Default) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || text.isBlank()) return@withContext null
        runCatching {
            val classifier = context.getSystemService(TextClassificationManager::class.java)?.textClassifier ?: return@runCatching null
            val result = classifier.detectLanguage(TextLanguage.Request.Builder(text.take(DETECT_CHARS)).build())
            if (result.localeHypothesisCount == 0) return@runCatching null
            val best = result.getLocale(0)
            if (result.getConfidenceScore(best) < MIN_CONFIDENCE) null else code(best)
        }.getOrNull()
    }

    /** The language comments are translated into: the setting, else the app's language, else the phone's. */
    private fun targetLanguage(catalog: ModelCatalog): String {
        val chosen = settings.settings.value.translateInto
        val code = chosen.ifBlank {
            settings.settings.value.language.code?.takeIf { settings.settings.value.language != AppLanguage.SYSTEM }
                ?: code(ULocale.forLocale(Locale.getDefault()))
        }
        return code.takeIf { it in catalog.targets } ?: ModelCatalog.ENGLISH
    }

    private fun toast(message: String) {
        scope.launch(Dispatchers.Main) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        private const val LOADED_MAX = 3
        private const val DETECT_CHARS = 2000
        private const val MIN_CONFIDENCE = 0.5f

        /** A locale as Mozilla names its language: old Java codes renamed, Traditional Chinese told apart. */
        internal fun code(locale: ULocale): String {
            val language = when (val l = locale.language.lowercase()) {
                "iw" -> "he"
                "in" -> "id"
                "fil" -> "tl"
                else -> l
            }
            if (language != "zh") return language
            val traditional = locale.script.equals("Hant", true) || locale.country.uppercase() in setOf("TW", "HK", "MO")
            return if (traditional) "zh_hant" else "zh"
        }
    }
}
