package io.github.radixtrator.resync

import io.github.radixtrator.resync.i18n.AppLanguage
import io.github.radixtrator.resync.i18n.I18n
import io.github.radixtrator.resync.i18n.t
import io.github.radixtrator.resync.i18n.tn
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class I18nTest {
    @After
    fun reset() = I18n.use(AppLanguage.ENGLISH)

    @Test
    fun englishIsTheSource() {
        I18n.use(AppLanguage.ENGLISH)
        assertEquals("Language", t("Language"))
        assertEquals("Post", io.github.radixtrator.resync.i18n.tc("noun", "Post"))
        assertEquals("u/bob and 3", t("u/{0} and {1}", "bob", 3))
        assertEquals("1 comment", tn(1, "{0} comment", "{0} comments", 1))
        assertEquals("2 comments", tn(2, "{0} comment", "{0} comments", 2))
    }

    @Test
    fun ichIelLooksUpAndFallsBack() {
        I18n.use(AppLanguage.ICH_IEL)
        assertEquals("Sprache", t("Language"))
        assertEquals("Pfosten", io.github.radixtrator.resync.i18n.tc("noun", "Post"))
        assertEquals("Not translated anywhere", t("Not translated anywhere"))
        assertEquals("x {5}", t("x {5}", "only one"))
    }

    @Test
    fun systemPicksATranslatedLanguageOrEnglish() {
        I18n.use(AppLanguage.SYSTEM, Locale.GERMANY)
        assertEquals(AppLanguage.GERMAN, I18n.language)
        I18n.use(AppLanguage.SYSTEM, Locale.KOREA)
        assertEquals(AppLanguage.ENGLISH, I18n.language)
        I18n.use(AppLanguage.SYSTEM, Locale.forLanguageTag("pt-BR"))
        assertEquals(AppLanguage.PORTUGUESE, I18n.language)
    }

    @Test
    fun catalogParsesStringsPluralsAndEscapes() {
        val catalog = io.github.radixtrator.resync.i18n.Catalog.parse(
            "# comment\n> Language\nIdioma\n\n> A\\nB\nC\\nD \\\\ E\n\n>> {0} comments\n{0} komentarz\n{0} komentarze\n{0} komentarzy\n"
        )
        assertEquals("Idioma", catalog.strings["Language"])
        assertEquals("C\nD \\ E", catalog.strings["A\nB"])
        assertEquals(listOf("{0} komentarz", "{0} komentarze", "{0} komentarzy"), catalog.plurals["{0} comments"])
    }

    @Test
    fun pluralFormsFollowEachLanguage() {
        val pl = listOf(1L, 2L, 5L, 12L, 22L, 25L).map { io.github.radixtrator.resync.i18n.pluralForm(AppLanguage.POLISH, it) }
        assertEquals(listOf(0, 1, 2, 2, 1, 2), pl)
        val ru = listOf(1L, 3L, 11L, 21L, 0L).map { io.github.radixtrator.resync.i18n.pluralForm(AppLanguage.RUSSIAN, it) }
        assertEquals(listOf(0, 1, 2, 0, 2), ru)
        assertEquals(0, io.github.radixtrator.resync.i18n.pluralForm(AppLanguage.FRENCH, 0))
        assertEquals(1, io.github.radixtrator.resync.i18n.pluralForm(AppLanguage.SPANISH, 0))
        assertEquals(0, io.github.radixtrator.resync.i18n.pluralForm(AppLanguage.JAPANESE, 7))
    }

    @Test
    fun everyAiCatalogShipsAndTranslatesTheNotice() {
        AppLanguage.entries.filter { it.aiTranslated }.forEach { language ->
            I18n.use(language)
            val notice = "AI-translated"
            org.junit.Assert.assertNotEquals(language.name, notice, t(notice))
        }
    }
}
