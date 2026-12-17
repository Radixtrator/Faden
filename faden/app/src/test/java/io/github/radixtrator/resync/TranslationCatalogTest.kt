package io.github.radixtrator.resync

import io.github.radixtrator.resync.translate.LanguagePair
import io.github.radixtrator.resync.translate.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationCatalogTest {
    private fun model(from: String, to: String, status: String?, dir: String, split: Boolean = false): String {
        val vocab = if (split) {
            """"srcVocab": {"path": "$dir/srcvocab.spm.gz"}, "trgVocab": {"path": "$dir/trgvocab.spm.gz"}"""
        } else {
            """"vocab": {"path": "$dir/vocab.spm.gz"}"""
        }
        val releaseStatus = status?.let { "\"$it\"" } ?: "null"
        return """{"releaseStatus": $releaseStatus, "sourceLanguage": "$from", "targetLanguage": "$to", "files": {
            "lexicalShortlist": {"path": "$dir/lex.bin.gz"},
            "model": {"path": "$dir/model.bin.gz", "uncompressedSize": 1000, "uncompressedHash": "abc"}, $vocab}}"""
    }

    private val catalog = ModelCatalog.parse(
        """{"baseUrl": "https://example.test/base", "models": {
            "de-en": [${model("de", "en", null, "exp")}, ${model("de", "en", "Release", "rel")}],
            "en-de": [${model("en", "de", "Release", "ende")}],
            "ru-en": [${model("ru", "en", "Release Desktop", "desk")}, ${model("ru", "en", "Release Android", "android")}],
            "en-ja": [${model("en", "ja", "Release", "enja", split = true)}],
            "hbs-en": [${model("hbs", "en", "Release", "hbs")}],
            "nn-en": [${model("nn", "en", "Nightly", "nightly")}]
        }}""",
    )

    @Test
    fun picksReleasedModelsPreferringAndroid() {
        assertEquals("rel/model.bin.gz", catalog[LanguagePair("de", "en")]!!.model)
        assertEquals("android/model.bin.gz", catalog[LanguagePair("ru", "en")]!!.model)
        // Nightly-only pairs aren't offered.
        assertNull(catalog[LanguagePair("nn", "en")])
        assertEquals("https://example.test/base", catalog.baseUrl)
    }

    @Test
    fun splitAndSharedVocabularies() {
        val ja = catalog[LanguagePair("en", "ja")]!!
        assertEquals("enja/srcvocab.spm.gz", ja.srcVocab)
        assertEquals("enja/trgvocab.spm.gz", ja.trgVocab)
        val de = catalog[LanguagePair("en", "de")]!!
        assertEquals(de.srcVocab, de.trgVocab)
    }

    @Test
    fun routesGoThroughEnglish() {
        assertEquals(listOf("de-en"), catalog.route("de", "en")!!.map { it.pair.key })
        assertEquals(listOf("ru-en", "en-de"), catalog.route("ru", "de")!!.map { it.pair.key })
        assertEquals(emptyList<Any>(), catalog.route("de", "de"))
        assertNull(catalog.route("en", "fr"))
    }

    @Test
    fun sourcesAndTargets() {
        assertEquals(listOf("de", "hbs", "ru"), catalog.sources)
        assertEquals(listOf("de", "en", "ja"), catalog.targets)
        assertEquals("hbs", catalog.sourceFor("hr"))
        assertEquals("de", catalog.sourceFor("de"))
        assertEquals("en", catalog.sourceFor("en"))
        assertNull(catalog.sourceFor("nn"))
        assertNull(catalog.sourceFor("xx"))
    }
}
