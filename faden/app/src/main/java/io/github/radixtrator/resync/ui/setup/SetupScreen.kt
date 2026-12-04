@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.radixtrator.resync.ui.setup

import io.github.radixtrator.resync.ui.common.Symbols
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.radixtrator.resync.AppContainer
import io.github.radixtrator.resync.BuildConfig
import io.github.radixtrator.resync.data.ApiConfig
import io.github.radixtrator.resync.i18n.t

/** Boost for Reddit's walkthrough for getting RedReader's client ID. */
private const val API_SETUP_GUIDE = "https://github.com/rubenmayayo/boost-for-reddit/blob/main/REDDIT_API_SETUP.md"

@Composable
fun SetupScreen(
    container: AppContainer,
    canGoBack: Boolean,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val existing = remember { container.configStore.load() }
    var clientId by rememberSaveable { mutableStateOf(existing?.clientId.orEmpty()) }
    var redirectUri by rememberSaveable { mutableStateOf(existing?.redirectUri ?: ApiConfig.DEFAULT_REDIRECT_URI) }
    var userAgent by rememberSaveable { mutableStateOf(existing?.userAgent ?: ApiConfig.DEFAULT_USER_AGENT) }
    val parsedId = ApiConfig.parseClientId(clientId)
    val uriHandler = LocalUriHandler.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("Reddit API")) },
                navigationIcon = {
                    if (canGoBack) IconButton(onClick = onBack) { Icon(Symbols.ArrowBack, t("Back")) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(t("Connect to Reddit"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                t("On October 31, 2026, Reddit cut off every API app that isn't registered on its official Developer Platform. Apps people made for themselves no longer work, and you can't create a new one. Faden uses a client ID you supply. It's stored only on this device."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t("Where to get one"), fontWeight = FontWeight.SemiBold)
                    Text(t("RedReader's client ID is still supported by Reddit, so you can use it."))
                    Text(t("1. Follow Boost for Reddit's API setup guide (link below)."))
                    Text(t("2. Log in to RedReader once. Reddit emails you \"App ID: …\"."))
                    Text(t("3. Paste that whole line below. Keep the default redirect URI and user agent."))
                    TextButton(onClick = { uriHandler.openUri(API_SETUP_GUIDE) }) { Text(t("Open the API setup guide")) }
                }
            }
            OutlinedTextField(
                value = clientId,
                onValueChange = { clientId = it },
                label = { Text(t("Client ID")) },
                singleLine = true,
                isError = clientId.isNotBlank() && parsedId == null,
                supportingText = {
                    when {
                        clientId.isNotBlank() && parsedId == null -> Text(t("That doesn't look like a client ID"))
                        parsedId != null && parsedId != clientId.trim() -> Text(t("Will use: {0}", parsedId))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = redirectUri,
                onValueChange = { redirectUri = it },
                label = { Text(t("Redirect URI")) },
                singleLine = true,
                supportingText = { Text(t("Must match the app the client ID belongs to exactly")) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = userAgent,
                onValueChange = { userAgent = it },
                label = { Text(t("User agent")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = parsedId != null && redirectUri.isNotBlank() && userAgent.isNotBlank(),
                onClick = {
                    container.saveConfig(ApiConfig(parsedId!!, redirectUri.trim(), userAgent.trim()))
                    onDone()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(t("Save")) }
            if (BuildConfig.DEMO) {
                TextButton(
                    onClick = {
                        container.enableDemo()
                        onDone()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(t("Debug: browse bundled demo data instead")) }
            }
        }
    }
}
