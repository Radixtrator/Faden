@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package io.github.radixtrator.resync.ui.post

import android.text.format.Formatter
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.radixtrator.resync.i18n.t
import io.github.radixtrator.resync.translate.TranslatePrompt
import io.github.radixtrator.resync.translate.TranslationModels
import io.github.radixtrator.resync.translate.Translator

/** The questions [Translator] asks before translating a comment or post: download a language, or which language it's in. */
@Composable
fun TranslatePromptHost(translator: Translator) {
    when (val prompt = translator.prompt) {
        is TranslatePrompt.Download -> {
            val size = Formatter.formatShortFileSize(LocalContext.current, prompt.bytes)
            val languages = prompt.missing.joinToString(", ") {
                "${TranslationModels.languageName(it.pair.from)} → ${TranslationModels.languageName(it.pair.to)}"
            }
            AlertDialog(
                onDismissRequest = translator::dismissPrompt,
                title = { Text(t("Download {0}?", TranslationModels.languageName(if (prompt.from == "en") prompt.to else prompt.from))) },
                text = {
                    Text(
                        t(
                            "Translating needs Mozilla's language files: {0} ({1}). They download once; translating then works offline and nothing you read is sent anywhere.",
                            languages,
                            size,
                        ),
                    )
                },
                confirmButton = { TextButton(onClick = { translator.confirmDownload(prompt) }) { Text(t("Download")) } },
                dismissButton = { TextButton(onClick = translator::dismissPrompt) { Text(t("Cancel")) } },
            )
        }
        is TranslatePrompt.PickSource -> AlertDialog(
            onDismissRequest = translator::dismissPrompt,
            title = { Text(t("What language is this?")) },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(prompt.options) { code ->
                        ListItem(
                            onClick = { translator.pickSource(prompt, code) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                        ) { Text(TranslationModels.languageName(code)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = translator::dismissPrompt) { Text(t("Cancel")) } },
        )
        null -> Unit
    }
}
