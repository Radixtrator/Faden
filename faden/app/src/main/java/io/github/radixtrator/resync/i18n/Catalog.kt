package io.github.radixtrator.resync.i18n

import java.util.concurrent.ConcurrentHashMap

/**
 * An AI-translated language's text, read once from resources/i18n/<code>.txt. The file is plain text so a fix is a
 * one-line edit and no single map gets near the JVM's method size limit:
 *
 * ```
 * # a comment, between entries
 * > English source
 * Translation
 *
 * >> {0} comments
 * {0} comment form for one
 * {0} comment form for few / other …
 * ```
 *
 * `> ` starts a string, whose translation is the next line. `>> ` starts a plural, keyed like German's by the English
 * plural; its forms follow, one a line, until a blank line, in [pluralForm]'s order. `\n` in a line is a newline and
 * `\\` a backslash. A missing file or entry falls back to English.
 */
internal class Catalog(val strings: Map<String, String>, val plurals: Map<String, List<String>>) {
    companion object {
        private val loaded = ConcurrentHashMap<AppLanguage, Catalog>()

        fun of(language: AppLanguage): Catalog = loaded.getOrPut(language) {
            val text = Catalog::class.java.getResourceAsStream("/i18n/${language.code}.txt")
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
            if (text == null) Catalog(emptyMap(), emptyMap()) else parse(text)
        }

        fun parse(text: String): Catalog {
            val strings = HashMap<String, String>(2048)
            val plurals = HashMap<String, List<String>>(64)
            val lines = text.lines()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                when {
                    line.startsWith(">> ") -> {
                        val key = unescape(line.substring(3))
                        val forms = ArrayList<String>(3)
                        i++
                        while (i < lines.size && lines[i].isNotBlank()) forms += unescape(lines[i++])
                        if (forms.isNotEmpty()) plurals[key] = forms
                    }
                    line.startsWith("> ") -> {
                        val key = unescape(line.substring(2))
                        lines.getOrNull(i + 1)?.takeIf { it.isNotEmpty() }?.let { strings[key] = unescape(it) }
                        i += 2
                    }
                    else -> i++
                }
            }
            return Catalog(strings, plurals)
        }

        private fun unescape(s: String): String {
            if ('\\' !in s) return s
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length && (s[i + 1] == 'n' || s[i + 1] == '\\')) {
                    out.append(if (s[i + 1] == 'n') '\n' else '\\')
                    i += 2
                } else {
                    out.append(c)
                    i++
                }
            }
            return out.toString()
        }
    }
}
