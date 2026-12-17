@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.radixtrator.resync.ui.home

import io.github.radixtrator.resync.ui.common.Symbols
import io.github.radixtrator.resync.ui.common.Avatar
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.radixtrator.resync.AppContainer
import io.github.radixtrator.resync.data.ExploreSection
import io.github.radixtrator.resync.data.ExploreState
import io.github.radixtrator.resync.data.Multi
import io.github.radixtrator.resync.data.Recent
import io.github.radixtrator.resync.data.RedditException
import io.github.radixtrator.resync.data.SearchScope
import io.github.radixtrator.resync.data.Subreddit
import io.github.radixtrator.resync.data.multiName
import io.github.radixtrator.resync.ui.common.AppIcons
import io.github.radixtrator.resync.ui.common.Format
import io.github.radixtrator.resync.ui.common.SheetHandle
import io.github.radixtrator.resync.ui.feed.AboutAction
import io.github.radixtrator.resync.ui.feed.CommunityActionSheet
import io.github.radixtrator.resync.ui.feed.DeleteMultiDialog
import io.github.radixtrator.resync.ui.feed.ManageMultiSheet
import io.github.radixtrator.resync.ui.feed.MultiNameDialog
import io.github.radixtrator.resync.ui.feed.SubredditInfoSheet
import io.github.radixtrator.resync.ui.feed.rememberWatchToggle
import io.github.radixtrator.resync.ui.feed.runAboutAction
import io.github.radixtrator.resync.ui.navigation.LocalNavigator
import io.github.radixtrator.resync.ui.navigation.LocalSettings
import io.github.radixtrator.resync.ui.navigation.SearchRoute
import io.github.radixtrator.resync.ui.navigation.UserRoute
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.radixtrator.resync.i18n.t
import io.github.radixtrator.resync.i18n.I18n

/**
 * BROWSE opens on the feed lists (Explore tab); SEARCH focuses the field and shows recents (search button, FAB long-press).
 * Tapping the field in BROWSE switches to the recents too.
 */
enum class ExploreMode { BROWSE, SEARCH }

// Sync's measurements (sync-reference dumps 36–40): 42dp rows with 14sp names, 51dp section headers.
private val ROW_HEIGHT = 42.dp
private val HEADER_HEIGHT = 51.dp
private val FrontpageOrange = Color(0xFFFF4500)
private const val TAG = "FadenExplore"

/** Explore's (and the drawer's) Feeds section: the front page (""), Popular and All. */
internal val EXPLORE_FEEDS = listOf("", "popular", "all")

/**
 * Sync's Explore: a sheet to jump between feeds (sync-reference/SYNC_PARITY_LOG.md §3.11).
 * Empty query shows Favorites, Feeds, Subscriptions, Moderated and Top, or, while searching,
 * "Recently searched & visited"; typing filters subscriptions, suggests communities and offers
 * Open u/…, Open r/… and a full search. Each row's ⋮ favorites it, makes it the default, and so on.
 */
@Composable
fun ExploreSheet(
    container: AppContainer,
    mode: ExploreMode,
    onDismiss: () -> Unit,
    onOpenFeed: (String?) -> Unit,
    /** The community being viewed, for a "Search r/…" button beside "Search all". */
    subreddit: String? = null,
) {
    val nav = LocalNavigator.current
    val scope = rememberCoroutineScope()
    val explore by container.explore.state.collectAsStateWithLifecycle()
    val subscriptions by container.subscriptions.collectAsStateWithLifecycle()
    val moderated by container.moderated.collectAsStateWithLifecycle()
    val icons by container.subredditIcons.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var folded by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val folds = Folds(folded) { title -> folded = if (title in folded) folded - title else folded + title }
    var suggestions by remember { mutableStateOf<List<Subreddit>>(emptyList()) }
    var aboutFor by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    var fieldFocused by remember { mutableStateOf(false) }
    val searching = mode == ExploreMode.SEARCH || fieldFocused
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = mode == ExploreMode.SEARCH)
    val q = query.trim().removePrefix("/").removePrefix("r/")
    // Settings › General › Default search scope: what the keyboard's search key runs and which button is filled.
    val defaultScope = subreddit.takeIf { LocalSettings.current.searchScope == SearchScope.COMMUNITY }

    LaunchedEffect(Unit) { if (mode == ExploreMode.SEARCH) focus.requestFocus() }
    // Searching from the half-open sheet slides it to the top, so the keyboard doesn't hide the results.
    fun expandForSearch() {
        if (sheetState.currentValue != SheetValue.Expanded) scope.launch { sheetState.expand() }
    }
    LaunchedEffect(q.isNotEmpty()) { if (q.isNotEmpty()) expandForSearch() }
    LaunchedEffect(q) {
        suggestions = emptyList()
        if (q.length < 2) return@LaunchedEffect
        delay(300) // debounce typing
        runCatching { container.api.searchSubreddits(q, after = null) }
            .onSuccess { suggestions = it.items.take(10) }
            .onFailure { if (it !is CancellationException) Log.w(TAG, "Community suggestions for \"$q\" failed", it) }
    }

    fun close(action: () -> Unit) {
        onDismiss()
        action()
    }

    val rowMenu = RowMenu(
        state = explore,
        subscribed = subscriptions,
        onToggleFavorite = container.explore::toggleFavorite,
        onMoveFavorite = container.explore::moveFavorite,
        onSetDefault = container.explore::setDefault,
        onAbout = { aboutFor = it },
        onUnsubscribe = { name ->
            scope.launch {
                runCatching { container.api.setSubscribed(name, false) }
                container.refreshSubscriptions(force = true)
            }
        },
        onResetVisits = container.explore::resetVisits,
    )

    // Your multireddits; each opens as the "a+b+c" feed of its communities (an empty one opens Manage communities).
    // Empty when logged out or on error; bumping feedsVersion reloads them after an edit.
    val me by container.username.collectAsStateWithLifecycle()
    var customFeeds by remember { mutableStateOf(emptyList<Multi>()) }
    var feedsVersion by remember { mutableStateOf(0) }
    LaunchedEffect(feedsVersion, me) {
        customFeeds = runCatching { container.api.multis() }
            .onSuccess(container::rememberMultis)
            .onFailure { if (it is CancellationException) throw it }
            .getOrDefault(if (feedsVersion == 0) emptyList() else customFeeds)
            .distinctBy { it.path.lowercase() }
    }
    val context = LocalContext.current
    var creatingFeed by remember { mutableStateOf(false) }
    var renamingFeed by remember { mutableStateOf<Multi?>(null) }
    var deletingFeed by remember { mutableStateOf<Multi?>(null) }
    var managingFeed by remember { mutableStateOf<Multi?>(null) }
    fun feedEdit(failure: String, block: suspend () -> Unit, onDone: () -> Unit = {}) {
        scope.launch {
            runCatching { block() }
                .onFailure { if (it is CancellationException) throw it }
                .fold(
                    onSuccess = { onDone() },
                    onFailure = { e ->
                        val why = if ((e as? RedditException)?.code == 409) t("that name is taken") else e.message
                        Toast.makeText(context, "$failure: $why", Toast.LENGTH_SHORT).show()
                    },
                )
            feedsVersion++
        }
    }
    val multiMenu = MultiMenu(
        onManage = { managingFeed = it },
        onRename = { renamingFeed = it },
        onDelete = { deletingFeed = it },
    )

    fun LazyListScope.section(section: ExploreSection, names: List<String>, label: (String) -> String = Format::feedName) {
        if (section in explore.hidden || names.isEmpty()) return
        group(section.header, folds) {
            items(names, key = { "${section.name}:$it" }) { name ->
                FeedRow(name, label(name), icons[name.lowercase()], explore.isDefault(name), rowMenu, section) { onOpenFeed(name.ifEmpty { null }) }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = { SheetHandle() },
    ) {
        SearchField(
            value = query,
            onChange = { query = it },
            onSubmit = { if (q.isNotEmpty()) close { nav.push(SearchRoute(query = q, subreddit = defaultScope)) } },
            menu = { ExploreOptionsMenu(container, explore) },
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .focusRequester(focus)
                .onFocusChanged {
                    fieldFocused = it.hasFocus
                    if (it.hasFocus) expandForSearch()
                },
        )
        HorizontalDivider(Modifier.padding(top = 16.dp))
        // Always full height, so the sheet doesn't jump as results come and go while typing.
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            // The list keeps its place by the first visible item; anchoring on this one keeps a
            // section that appears at the top (a first favorite) in view instead of just above it.
            item(key = "top") { Spacer(Modifier.height(1.dp)) }
            when {
                q.isNotEmpty() -> searchResults(
                    q, subscriptions, suggestions, icons, rowMenu, folds, onOpenFeed,
                    subreddit = subreddit,
                    defaultScope = defaultScope,
                    onSearch = { inSub -> close { nav.push(SearchRoute(query = q, subreddit = inSub)) } },
                    onSearchCommunities = { close { nav.push(SearchRoute(query = q, communities = true)) } },
                    onOpenUser = { close { nav.push(UserRoute(q)) } },
                )
                searching && explore.recents.isNotEmpty() -> group(t("Recently searched & visited"), folds) {
                    items(explore.recents, key = { "recent:${it.subreddit}:${it.query}" }) { recent ->
                        val name = recent.subreddit.orEmpty()
                        if (recent.query == null) {
                            FeedRow(name, Format.feedName(name), icons[name.lowercase()], isDefault = false, rowMenu, null) {
                                onOpenFeed(name.ifEmpty { null })
                            }
                        } else {
                            QueryRow(recent, icons[name.lowercase()]) { close { nav.push(SearchRoute(recent.query, recent.subreddit)) } }
                        }
                    }
                }
                else -> {
                    section(ExploreSection.FAVORITES, explore.favorites)
                    section(ExploreSection.FEEDS, EXPLORE_FEEDS)
                    if (ExploreSection.CUSTOM_FEEDS !in explore.hidden && (customFeeds.isNotEmpty() || me != null)) {
                        group(ExploreSection.CUSTOM_FEEDS.header, folds) {
                            items(customFeeds, key = { "${ExploreSection.CUSTOM_FEEDS.name}:${it.path}" }) { multi ->
                                MultiRow(multi, multi.feedName.isNotEmpty() && explore.isDefault(multi.feedName), rowMenu, multiMenu) {
                                    if (multi.subreddits.isEmpty()) managingFeed = multi else onOpenFeed(multi.feedName)
                                }
                            }
                            if (me != null) item(key = "new-custom-feed") { ActionRow(t("New custom feed"), Symbols.Add) { creatingFeed = true } }
                        }
                    }
                    section(
                        ExploreSection.SUBSCRIPTIONS,
                        (if (explore.duplicateFavorites) subscriptions else subscriptions.filterNot(explore::isFavorite))
                            .filterNot { it.startsWith("u_", ignoreCase = true) },
                    )
                    // Followed users are "u_name" profile communities in your subscriptions.
                    section(ExploreSection.FOLLOWS, subscriptions.filter { it.startsWith("u_", ignoreCase = true) }) { "u/" + it.drop(2) }
                    section(ExploreSection.MODERATED, moderated)
                    val visited = explore.mostVisited()
                    section(ExploreSection.MOST_VISITED, visited.map { it.name }) { name ->
                        "${Format.feedName(name)} (${visited.first { it.name == name }.count})"
                    }
                }
            }
        }
    }

    if (creatingFeed) {
        MultiNameDialog(
            title = t("New custom feed"),
            initial = "",
            confirm = t("Create"),
            onConfirm = { name ->
                creatingFeed = false
                val user = me ?: return@MultiNameDialog
                feedEdit(t("Couldn't create {0}", name), { container.api.createMulti(user, name) }) {
                    // Straight into Manage communities, since an empty feed has nothing to show.
                    managingFeed = Multi(name, "user/$user/m/${multiName(name)}", emptyList())
                }
            },
            onDismiss = { creatingFeed = false },
        )
    }
    renamingFeed?.let { multi ->
        MultiNameDialog(
            title = t("Rename custom feed"),
            initial = multi.name,
            confirm = t("Rename"),
            onConfirm = { name ->
                renamingFeed = null
                feedEdit(t("Couldn't rename {0}", multi.name), { container.api.renameMulti(multi.path, name) })
            },
            onDismiss = { renamingFeed = null },
        )
    }
    deletingFeed?.let { multi ->
        DeleteMultiDialog(
            multi,
            onConfirm = {
                deletingFeed = null
                feedEdit(t("Couldn't delete {0}", multi.name), { container.api.deleteMulti(multi.path) }) {
                    Toast.makeText(context, t("Deleted {0}", multi.name), Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { deletingFeed = null },
        )
    }
    managingFeed?.let { multi ->
        ManageMultiSheet(container, multi, onChanged = { feedsVersion++ }, onDismiss = { managingFeed = null })
    }

    val watched by container.watch.watched.collectAsStateWithLifecycle()
    val toggleWatch = rememberWatchToggle(container) { message -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    var aboutSheet by remember { mutableStateOf<Pair<String, AboutAction>?>(null) }
    aboutFor?.let { name ->
        var about by remember(name) { mutableStateOf<Subreddit?>(null) }
        LaunchedEffect(name) { runCatching { container.api.subredditAbout(name) }.onSuccess { about = it } }
        SubredditInfoSheet(
            about = about,
            watching = name.lowercase() in watched,
            favorite = explore.isFavorite(name),
            onDismiss = { aboutFor = null },
            onToggleWatch = { toggleWatch(name) },
            onToggleFavorite = { container.explore.toggleFavorite(name) },
            onAction = { action ->
                aboutFor = null
                when (action) {
                    AboutAction.SHARE, AboutAction.MESSAGE_MODS -> close { nav.runAboutAction(action, name) }
                    else -> aboutSheet = name to action
                }
            },
            onToggleSubscribe = {
                val sub = about ?: return@SubredditInfoSheet
                about = sub.copy(isSubscribed = !sub.isSubscribed)
                scope.launch {
                    runCatching { container.api.setSubscribed(sub.name, !sub.isSubscribed) }.onFailure { about = sub }
                    container.refreshSubscriptions(force = true)
                }
            },
        )
    }
    aboutSheet?.let { (name, action) ->
        CommunityActionSheet(container, name, action, onDismiss = { aboutSheet = null }, onNavigate = { route -> close { nav.push(route) } })
    }
}

private fun LazyListScope.searchResults(
    q: String,
    subscriptions: List<String>,
    suggestions: List<Subreddit>,
    icons: Map<String, String>,
    rowMenu: RowMenu,
    folds: Folds,
    onOpenFeed: (String?) -> Unit,
    subreddit: String?,
    defaultScope: String?,
    onSearch: (String?) -> Unit,
    onSearchCommunities: () -> Unit,
    onOpenUser: () -> Unit,
) {
    item(key = "search-buttons") {
        Column {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // The default (what the search key does) comes first and filled; the other is a tonal button beside it.
                val all: @Composable RowScope.() -> Unit = {
                    SearchButton(t("Search all"), isDefault = defaultScope == null, Modifier.weight(1f)) { onSearch(null) }
                }
                val inSub: @Composable RowScope.() -> Unit = {
                    if (subreddit != null) SearchButton(t("Search r/{0}", subreddit), isDefault = defaultScope != null, Modifier.weight(1f)) { onSearch(subreddit) }
                }
                if (defaultScope != null) { inSub(); all() } else { all(); inSub() }
            }
            HorizontalDivider()
        }
    }
    val subscribed = subscriptions.filter { it.contains(q, ignoreCase = true) }
    if (subscribed.isNotEmpty()) {
        group(t("Subscribed"), folds) {
            items(subscribed, key = { "mine:$it" }) { name ->
                FeedRow(name, name, icons[name.lowercase()], isDefault = false, rowMenu, null, match = q) { onOpenFeed(name) }
            }
        }
    }
    if (suggestions.isNotEmpty()) {
        group(t("Suggested subreddit results"), folds, action = t("Search all subs") to onSearchCommunities) {
            items(suggestions, key = { "suggest:${it.name}" }) { sub ->
                FeedRow(sub.name, sub.name, sub.iconUrl, isDefault = false, rowMenu, null, match = q, trailing = t("{0} subs", subscriberCount(sub.subscribers))) {
                    onOpenFeed(sub.name)
                }
            }
        }
    }
    group(t("Actions"), folds) {
        item(key = "open-user") { ActionRow(t("Open u/{0}", q), Symbols.Person, onOpenUser) }
        item(key = "open-sub") { ActionRow(t("Open r/{0}", q), AppIcons.Compass) { onOpenFeed(q) } }
    }
}

/** Sync's subscriber counts: "9664", "152k", "33.58m". */
internal fun subscriberCount(n: Int): String = when {
    n < 10_000 -> n.toString()
    n < 1_000_000 -> "${n / 1_000}k"
    else -> String.format(I18n.locale, "%.2fm", n / 1_000_000.0)
}

/** Which headers are folded, by title; kept for as long as the sheet is open. */
private class Folds(val folded: Set<String>, val toggle: (String) -> Unit)

/** A header with Sync's fold arrow, then [content] while it's open. [action] is a link at the header's end. */
private fun LazyListScope.group(
    title: String,
    folds: Folds,
    action: Pair<String, () -> Unit>? = null,
    content: LazyListScope.() -> Unit,
) {
    val open = title !in folds.folded
    item(key = "header:$title") { SectionHeader(title, open, action) { folds.toggle(title) } }
    if (open) content()
}

@Composable
private fun SectionHeader(title: String, open: Boolean, action: Pair<String, () -> Unit>?, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(HEADER_HEIGHT).clickable(onClick = onToggle).padding(start = 16.dp, end = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        action?.let { (label, onClick) ->
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxHeight().clickable(onClick = onClick).wrapContentHeight().padding(horizontal = 8.dp),
            )
        }
        Icon(
            if (open) Symbols.KeyboardArrowUp else Symbols.KeyboardArrowDown,
            if (open) t("Collapse {0}", title) else t("Expand {0}", title),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 7.dp).size(18.dp),
        )
    }
}

/** What a row's ⋮ can do; built once per sheet. */
private class RowMenu(
    val state: ExploreState,
    val subscribed: List<String>,
    val onToggleFavorite: (String) -> Unit,
    val onMoveFavorite: (String, Int) -> Unit,
    val onSetDefault: (String) -> Unit,
    val onAbout: (String) -> Unit,
    val onUnsubscribe: (String) -> Unit,
    val onResetVisits: (String) -> Unit,
)

/** What a custom feed row's ⋮ adds to the usual feed options. */
private class MultiMenu(
    val onManage: (Multi) -> Unit,
    val onRename: (Multi) -> Unit,
    val onDelete: (Multi) -> Unit,
)

/**
 * A custom feed (multireddit) row in Explore. Its ⋮ has Favorite and Set as default for the "a+b" feed
 * (once it has communities), then Manage communities, Rename and Delete.
 */
@Composable
private fun MultiRow(multi: Multi, isDefault: Boolean, menu: RowMenu, multiMenu: MultiMenu, onClick: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val feed = multi.feedName
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT).clickable(onClick = onClick).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedIcon(multi.name, null)
        Spacer(Modifier.width(16.dp))
        Text(
            multi.name,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val note = when {
            isDefault -> t("Default")
            multi.subreddits.isEmpty() -> t("Empty")
            else -> null
        }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp)) }
        Box {
            RowMenuButton(t("Options for {0}", multi.name)) { menuOpen = true }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                val pick = { action: () -> Unit -> menuOpen = false; action() }
                if (feed.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(if (menu.state.isFavorite(feed)) t("Unfavorite") else t("Favorite")) },
                        onClick = { pick { menu.onToggleFavorite(feed) } },
                    )
                    if (!menu.state.isDefault(feed)) DropdownMenuItem(text = { Text(t("Set as default")) }, onClick = { pick { menu.onSetDefault(feed) } })
                }
                DropdownMenuItem(text = { Text(t("Manage communities")) }, onClick = { pick { multiMenu.onManage(multi) } })
                DropdownMenuItem(text = { Text(t("Rename")) }, onClick = { pick { multiMenu.onRename(multi) } })
                DropdownMenuItem(text = { Text(t("Delete")) }, onClick = { pick { multiMenu.onDelete(multi) } })
            }
        }
    }
}

/**
 * A feed or community row: icon, name, optional "Default" tag or count, and Sync's ⋮ menu.
 * [match] is bolded in the name, as in Sync's search results.
 */
@Composable
private fun FeedRow(
    name: String,
    label: String,
    iconUrl: String?,
    isDefault: Boolean,
    menu: RowMenu,
    section: ExploreSection?,
    match: String? = null,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val isCommunity = name.lowercase() !in setOf("", "popular", "all")
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT).clickable(onClick = onClick).padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedIcon(name, iconUrl)
        Spacer(Modifier.width(16.dp))
        Text(
            emphasize(label, match),
            style = MaterialTheme.typography.bodyMedium,
            // Sync's "Highlight default": the default feed reads in the accent color.
            color = if (isDefault) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val note = if (isDefault) t("Default") else trailing
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp)) }
        Box {
            RowMenuButton(t("Options for {0}", Format.feedName(name))) { menuOpen = true }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                val pick = { action: () -> Unit -> menuOpen = false; action() }
                DropdownMenuItem(
                    text = { Text(if (menu.state.isFavorite(name)) t("Unfavorite") else t("Favorite")) },
                    onClick = { pick { menu.onToggleFavorite(name) } },
                )
                if (section == ExploreSection.FAVORITES) {
                    DropdownMenuItem(text = { Text(t("Move up")) }, onClick = { pick { menu.onMoveFavorite(name, -1) } })
                    DropdownMenuItem(text = { Text(t("Move down")) }, onClick = { pick { menu.onMoveFavorite(name, 1) } })
                }
                if (!menu.state.isDefault(name)) DropdownMenuItem(text = { Text(t("Set as default")) }, onClick = { pick { menu.onSetDefault(name) } })
                if (isCommunity) DropdownMenuItem(text = { Text(t("About")) }, onClick = { pick { menu.onAbout(name) } })
                if (isCommunity && menu.subscribed.any { it.equals(name, ignoreCase = true) }) {
                    DropdownMenuItem(text = { Text(t("Unsubscribe")) }, onClick = { pick { menu.onUnsubscribe(name) } })
                }
                if (section == ExploreSection.MOST_VISITED) {
                    DropdownMenuItem(text = { Text(t("Reset viewed")) }, onClick = { pick { menu.onResetVisits(name) } })
                }
            }
        }
    }
}

private fun emphasize(label: String, match: String?): AnnotatedString = buildAnnotatedString {
    append(label)
    val at = if (match.isNullOrEmpty()) -1 else label.indexOf(match, ignoreCase = true)
    if (at >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), at, at + match!!.length)
}

/**
 * Sync's row ⋮: a small gray 18dp glyph in a 42dp square. The row stays 42dp; Material's 48dp minimum touch
 * target extends past the button instead of making every row taller.
 */
@Composable
private fun RowMenuButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(ROW_HEIGHT)) {
        Icon(Symbols.MoreVert, description, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(18.dp))
    }
}

/**
 * A "Recently searched & visited" entry without Explore's ⋮: a feed opened, or a past search.
 * Used by the search page before anything is typed (SearchScreen.kt).
 */
@Composable
internal fun RecentRow(recent: Recent, iconUrl: String?, onClick: () -> Unit) {
    if (recent.query != null) {
        QueryRow(recent, iconUrl, onClick)
    } else {
        val name = recent.subreddit.orEmpty()
        Row(
            Modifier.fillMaxWidth().height(ROW_HEIGHT).clickable(onClick = onClick).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeedIcon(name, iconUrl)
            Spacer(Modifier.width(16.dp))
            Text(Format.feedName(name), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A past search: `"voice" in /r/ObsidianMD` with the community's icon, or a search glyph for all of Reddit. */
@Composable
private fun QueryRow(recent: Recent, iconUrl: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val sub = recent.subreddit
        if (sub == null) Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(Symbols.Search, null) } else FeedIcon(sub, iconUrl)
        Spacer(Modifier.width(16.dp))
        Text(
            if (sub == null) t("\"{0}\"", recent.query) else t("\"{0}\" in /r/{1}", recent.query, sub),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The front page gets Sync's white house on Reddit orange, Popular and All glyphs, communities their icon or a lettered circle.
 * Also used by the navigation drawer's feed rows (HomeChrome.kt).
 */
@Composable
internal fun FeedIcon(name: String, iconUrl: String?) {
    if (name.isEmpty()) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(FrontpageOrange), contentAlignment = Alignment.Center) {
            Icon(Symbols.Home, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        return
    }
    val glyph: ImageVector? = when (name.lowercase()) {
        "popular" -> AppIcons.TrendingUp
        "all" -> AppIcons.Bars
        else -> null
    }
    if (glyph != null) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(glyph, null) }
        return
    }
    Avatar(iconUrl, name, 32.dp)
}

/** The ⋮ beside Explore's search field: which sections show, plus housekeeping. */
@Composable
private fun ExploreOptionsMenu(container: AppContainer, state: ExploreState) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Symbols.MoreVert, t("Explore options")) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            ExploreSection.entries.forEach { section ->
                val visible = section !in state.hidden
                DropdownMenuItem(
                    text = { Text(t("Show {0}", section.label.let { if (I18n.locale.language == "en") it.lowercase() else it })) },
                    trailingIcon = { Checkbox(checked = visible, onCheckedChange = null) },
                    onClick = { container.explore.setVisible(section, !visible) },
                )
            }
            DropdownMenuItem(
                text = { Text(t("Duplicate favorites")) },
                trailingIcon = { Checkbox(checked = state.duplicateFavorites, onCheckedChange = null) },
                onClick = { container.explore.setDuplicateFavorites(!state.duplicateFavorites) },
            )
            HorizontalDivider()
            DropdownMenuItem(text = { Text(t("Reload subscriptions")) }, onClick = {
                open = false
                scope.launch { container.refreshSubscriptions(force = true) }
            })
            DropdownMenuItem(text = { Text(t("Clear search history")) }, onClick = { open = false; container.explore.clearRecents() })
            DropdownMenuItem(text = { Text(t("Clear most visited")) }, onClick = { open = false; container.explore.clearVisits() })
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
    menu: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Symbols.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Box(Modifier.weight(1f)) {
            val hint = t("Search...")
            if (value.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
            )
        }
        if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Symbols.Close, t("Clear")) } else menu()
    }
}

/** Sync's tonal dialog button. */
@Composable
private fun SearchButton(label: String, isDefault: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val content: @Composable RowScope.() -> Unit = {
        // The default also carries the keyboard's search glyph, so it reads as "what Enter does" without color.
        if (isDefault) {
            Icon(Symbols.Search, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val shape = MaterialTheme.shapes.small
    val padding = PaddingValues(horizontal = 16.dp)
    if (isDefault) {
        Button(onClick = onClick, shape = shape, contentPadding = padding, modifier = modifier.height(40.dp), content = content)
    } else {
        FilledTonalButton(onClick = onClick, shape = shape, contentPadding = padding, modifier = modifier.height(40.dp), content = content)
    }
}

@Composable
private fun ActionRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(ROW_HEIGHT).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) { Icon(icon, null) }
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
