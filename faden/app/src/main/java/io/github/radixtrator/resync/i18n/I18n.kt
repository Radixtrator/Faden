package io.github.radixtrator.resync.i18n

import java.util.Locale

/**
 * Settings › General › "Language". [SYSTEM] follows the device (or Android 13+'s per-app language), falling back to
 * English for languages Faden has no translation for. Names are persisted, so entries keep theirs.
 *
 * [aiTranslated] languages were translated by AI from the English, unreviewed: their catalogs are text files in
 * resources/i18n (see [Catalog]), and Settings says so under the Language row. [tag] is the BCP 47 tag dates and
 * numbers are formatted in.
 */
enum class AppLanguage(val code: String?, val nativeName: String, val aiTranslated: Boolean = false, val tag: String? = code) {
    SYSTEM(null, "System"),
    ENGLISH("en", "English"),
    /** Plain German, AI-translated. Was the ich_iel German before that became [ICH_IEL]; the persisted name stays. */
    GERMAN("de", "Deutsch", aiTranslated = true),
    /** German in r/ich_iel's Zangendeutsch (Pfosten, Lases, Hochwähli): the [German] catalog. Never picked by SYSTEM. */
    ICH_IEL("de", "ich_iel", tag = "de"),
    SPANISH("es", "Español", aiTranslated = true),
    PORTUGUESE("pt", "Português (Brasil)", aiTranslated = true, tag = "pt-BR"),
    FRENCH("fr", "Français", aiTranslated = true),
    ITALIAN("it", "Italiano", aiTranslated = true),
    DUTCH("nl", "Nederlands", aiTranslated = true),
    POLISH("pl", "Polski", aiTranslated = true),
    SWEDISH("sv", "Svenska", aiTranslated = true),
    TURKISH("tr", "Türkçe", aiTranslated = true),
    RUSSIAN("ru", "Русский", aiTranslated = true),
    JAPANESE("ja", "日本語", aiTranslated = true),
}

/**
 * The app's text. Strings are written in English at the call site and looked up here: [t] for one string, [tn] for
 * one that changes with a count. English is the source, so a string with no translation simply stays English.
 *
 * Placeholders are `{0}`, `{1}`, …, so a translation can reorder them. The language is a process-wide setting:
 * [FadenApp] sets it at launch and the Language setting sets it then recreates the activity, so every screen reads
 * the new language as it's built again.
 */
object I18n {
    @Volatile
    var language: AppLanguage = AppLanguage.ENGLISH
        private set

    /** Picks the catalog for [choice]; [AppLanguage.SYSTEM] resolves to a translated language or English. */
    fun use(choice: AppLanguage, systemLocale: Locale = Locale.getDefault()) {
        language = when (choice) {
            AppLanguage.SYSTEM -> AppLanguage.entries.firstOrNull { it.code != null && it != AppLanguage.ICH_IEL && it.code == systemLocale.language }
                ?: AppLanguage.ENGLISH
            else -> choice
        }
    }

    /** The locale to format dates and numbers in, matching the text. */
    val locale: Locale
        get() = when (language) {
            AppLanguage.SYSTEM, AppLanguage.ENGLISH -> Locale.ENGLISH
            AppLanguage.GERMAN, AppLanguage.ICH_IEL -> Locale.GERMAN
            else -> Locale.forLanguageTag(language.tag!!)
        }

    internal fun lookup(english: String): String = when (language) {
        AppLanguage.SYSTEM, AppLanguage.ENGLISH -> english
        AppLanguage.ICH_IEL -> German.strings[english] ?: english
        else -> Catalog.of(language).strings[english] ?: english
    }

    /** The form of a plural for [count]: [one]/[other] in English and German, the catalog's forms elsewhere. */
    internal fun lookupPlural(count: Long, one: String, other: String): String = when (language) {
        AppLanguage.SYSTEM, AppLanguage.ENGLISH -> if (count == 1L) one else other
        AppLanguage.ICH_IEL -> (German.plurals[other] ?: (one to other)).let { if (count == 1L) it.first else it.second }
        else -> Catalog.of(language).plurals[other]?.let { forms -> forms[pluralForm(language, count).coerceAtMost(forms.size - 1)] }
            ?: if (count == 1L) one else other
    }
}

/**
 * Which of a catalog's plural forms [count] takes in [language], in CLDR's order (one, few, many / other). Japanese
 * has one form; French and Brazilian Portuguese use the singular for 0 too; Polish and Russian have three.
 */
internal fun pluralForm(language: AppLanguage, count: Long): Int {
    val n = if (count < 0) -count else count
    val mod10 = n % 10
    val mod100 = n % 100
    return when (language) {
        AppLanguage.JAPANESE -> 0
        AppLanguage.FRENCH, AppLanguage.PORTUGUESE -> if (n <= 1) 0 else 1
        AppLanguage.POLISH -> when {
            n == 1L -> 0
            mod10 in 2..4 && mod100 !in 12..14 -> 1
            else -> 2
        }
        AppLanguage.RUSSIAN -> when {
            mod10 == 1L && mod100 != 11L -> 0
            mod10 in 2..4 && mod100 !in 12..14 -> 1
            else -> 2
        }
        else -> if (n == 1L) 0 else 1
    }
}

/** [english] in the current language, with `{0}`, `{1}`, … replaced by [args]. */
fun t(english: String, vararg args: Any?): String = fill(I18n.lookup(english), args)

/**
 * [english] in the current language where the same English has more than one meaning, told apart by [context]:
 * `tc("noun", "Post")` is the Pfosten, while `t("Post")` is the button that posts. Translations are keyed
 * "context:English".
 */
fun tc(context: String, english: String, vararg args: Any?): String =
    fill(I18n.lookup("$context:$english").let { if (it == "$context:$english") english else it }, args)

/**
 * The [one] or [other] form for [count], in the current language, with `{0}`, `{1}`, … replaced by [args].
 * Translations are keyed by [other]; each language picks its own form for [count] (see [pluralForm]).
 */
fun tn(count: Long, one: String, other: String, vararg args: Any?): String = fill(I18n.lookupPlural(count, one, other), args)

fun tn(count: Int, one: String, other: String, vararg args: Any?): String = tn(count.toLong(), one, other, *args)

/** Replaces `{0}`, `{1}`, … with [args]; a placeholder with no matching argument, or any other brace, stays as written. */
internal fun fill(template: String, args: Array<out Any?>): String {
    if (args.isEmpty()) return template
    var out: StringBuilder? = null
    var copied = 0
    var i = template.indexOf('{')
    while (i >= 0) {
        var j = i + 1
        var index = 0
        while (j < template.length && template[j] in '0'..'9' && index < 100_000_000) {
            index = index * 10 + (template[j] - '0')
            j++
        }
        if (j > i + 1 && j < template.length && template[j] == '}' && index < args.size) {
            val sb = out ?: StringBuilder(template.length + 16).also { out = it }
            sb.append(template, copied, i).append(args[index].toString())
            copied = j + 1
            i = template.indexOf('{', copied)
        } else {
            i = template.indexOf('{', i + 1)
        }
    }
    return out?.append(template, copied, template.length)?.toString() ?: template
}
