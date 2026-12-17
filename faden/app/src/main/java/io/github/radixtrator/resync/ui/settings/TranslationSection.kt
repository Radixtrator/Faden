@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.radixtrator.resync.ui.settings

import android.text.format.Formatter
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.radixtrator.resync.AppContainer
import io.github.radixtrator.resync.data.Settings
import io.github.radixtrator.resync.i18n.t
import io.github.radixtrator.resync.translate.InstalledModel
import io.github.radixtrator.resync.translate.TranslationModels
import io.github.radixtrator.resync.ui.common.Symbols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Comment options › Translation: the language comments are translated into, and the language files downloaded so
 * far, each deletable. Hidden on devices the engine can't run on.
 */
@Composable
internal fun TranslationRows(container: AppContainer, settings: Settings) {
    val translator = container.translator
    if (!translator.available) return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var targets by remember { mutableStateOf<List<String>?>(null) }
    var installed by remember { mutableStateOf<List<InstalledModel>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { targets = runCatching { translator.models.catalog().targets }.getOrNull() }
    LaunchedEffect(refresh) { installed = withContext(Dispatchers.IO) { translator.models.installed().sortedBy { it.pair.key } } }

    Section(t("Translation"))
    val current = settings.translateInto
    // Until the catalog loads (or offline, without one), the choice offers what's set already.
    val options = listOf("") + (targets ?: listOfNotNull(current.ifBlank { null })).sortedBy { TranslationModels.languageName(it) }
    Choice(t("Translate into"), options, current, { if (it.isBlank()) t("App language") else TranslationModels.languageName(it) }) { v ->
        container.settings.update { it.copy(translateInto = v) }
    }
    if (installed.isEmpty()) {
        ListItem(onClick = {}, supportingContent = { Text(t("Downloaded the first time you translate a comment in a language")) }) {
            Text(t("No languages downloaded"))
        }
    }
    installed.forEach { model ->
        val name = "${TranslationModels.languageName(model.pair.from)} → ${TranslationModels.languageName(model.pair.to)}"
        ListItem(
            onClick = {},
            supportingContent = { Text(Formatter.formatShortFileSize(context, model.bytes)) },
            trailingContent = {
                IconButton(onClick = {
                    scope.launch {
                        translator.delete(model.pair)
                        refresh++
                    }
                }) { Icon(Symbols.Delete, contentDescription = t("Delete {0}", name)) }
            },
        ) { Text(name) }
    }
}
