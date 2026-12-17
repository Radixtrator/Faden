package io.github.radixtrator.resync.ui.navigation

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.UriHandler
import androidx.core.net.toUri
import androidx.navigation3.runtime.NavKey
import io.github.radixtrator.resync.AppContainer
import io.github.radixtrator.resync.data.Post
import io.github.radixtrator.resync.data.PostCache
import io.github.radixtrator.resync.data.PostMedia
import io.github.radixtrator.resync.data.RedditApi
import io.github.radixtrator.resync.data.Settings
import io.github.radixtrator.resync.data.ShareLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import io.github.radixtrator.resync.ui.media.ScreenSnapshot
import io.github.radixtrator.resync.i18n.t

/**
 * Screen-to-screen navigation plus link handling. Provided as both LocalNavigator and LocalUriHandler,
 * so links tapped inside rendered markdown get the same in-app routing.
 */
class Navigator(
    private val context: Context,
    private val backStack: MutableList<NavKey>,
    private val settings: () -> Settings,
    /** For resolving Share links in the background. */
    private val scope: CoroutineScope,
    /** The user agent Reddit is asked with, which it wants to see before it answers a Share link. */
    private val userAgent: () -> String,
    /** This is [listPane]: the navigator the feed sees while a post is open beside it. */
    private val inListPane: Boolean = false,
    /** Random's loading flag and history, one for this navigator and its [listPane]. */
    private val random: RandomPicks = RandomPicks(),
) : UriHandler {

    /**
     * For the feed in Tablet mode's dual pane (ui/home/DualPane.kt), whose post sits on top of it in the
     * back stack. It acts as if that post weren't there: opening another post or feed replaces the open
     * post instead of stacking on it, back closes the feed (and its post), and [top] is the feed.
     * Other pages (media, profiles, search...) still open over both panes, keeping the post.
     */
    val listPane: Navigator by lazy { Navigator(context, backStack, settings, scope, userAgent, inListPane = true, random = random) }

    val canPop: Boolean get() = backStack.size > 1

    val top: NavKey get() = if (inListPane) backStack.lastOrNull { it !is PostRoute } ?: backStack.last() else backStack.last()

    fun push(route: NavKey) {
        if (inListPane && (route is PostRoute || route is FeedRoute)) closeDetailPane()
        // The image viewer sits on a blurred copy of the page it opens from.
        if (route is ImageRoute) ScreenSnapshot.capture()
        backStack.add(route)
    }

    fun pop() {
        if (inListPane) closeDetailPane()
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    /** Pops while [predicate] holds for the top screen, never past the root. */
    fun popWhile(predicate: (NavKey) -> Boolean) {
        if (inListPane) closeDetailPane()
        while (backStack.size > 1 && predicate(backStack.last())) backStack.removeAt(backStack.lastIndex)
    }

    /**
     * Takes the top screens off while [predicate] holds for them, never the root, and returns them bottom first, to
     * put back later with [pushAll] (Settings › "View in feed" uncovers the page under the settings this way).
     */
    fun takeWhile(predicate: (NavKey) -> Boolean): List<NavKey> {
        val taken = ArrayDeque<NavKey>()
        while (backStack.size > 1 && predicate(backStack.last())) taken.addFirst(backStack.removeAt(backStack.lastIndex))
        return taken.toList()
    }

    fun pushAll(routes: List<NavKey>) {
        backStack.addAll(routes)
    }

    /** Swaps the current screen, e.g. the submit form for the post it created. */
    fun replaceTop(route: NavKey) {
        if (inListPane) closeDetailPane()
        backStack.add(route)
        backStack.removeAt(backStack.lastIndex - 1)
    }

    /** Closes the post(s) open in the dual pane's right side, back down to the feed under them. */
    private fun closeDetailPane() {
        while (backStack.size > 1 && backStack.last() is PostRoute) backStack.removeAt(backStack.lastIndex)
    }

    fun resetTo(route: NavKey) {
        backStack.add(route)
        backStack.subList(0, backStack.lastIndex).clear()
    }

    override fun openUri(uri: String) {
        if (RedditLinks.isShareLink(uri)) {
            scope.launch {
                val target = ShareLinks.resolve(uri, userAgent())
                if (target == null) openExternal(uri) else RedditLinks.route(target)?.let(::push) ?: openExternal(target)
            }
            return
        }
        RedditLinks.route(uri)?.let(::push) ?: if (YouTube.isVideo(uri)) openApp(uri) else openExternal(uri)
    }

    /**
     * Hands [uri] to whichever app opens it, skipping the in-app browser, so a YouTube link plays in the YouTube app
     * (or a browser when there's none).
     */
    private fun openApp(uri: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            openExternal(uri)
        } catch (_: SecurityException) {
            openExternal(uri)
        }
    }

    fun openExternal(uri: String) {
        // Links come from posts, comments and wikis: only pass on the schemes Reddit itself links, never file:,
        // content: or intent: ones (a file: URI would also crash the app on Android 7+).
        val scheme = uri.substringBefore(':', "").lowercase()
        if (scheme !in EXTERNAL_SCHEMES) {
            Toast.makeText(context, t("No app can open {0}", uri), Toast.LENGTH_SHORT).show()
            return
        }
        // Faden opens reddit.com links itself, so ones it has no page for go to a browser by name, not back here.
        val browser = if (RedditLinks.isRedditPage(uri)) browserPackage() else null
        try {
            if (settings().inAppBrowser && uri.startsWith("http")) {
                CustomTabsIntent.Builder().setShowTitle(true).build().apply {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    browser?.let { intent.setPackage(it) }
                }.launchUrl(context, uri.toUri())
            } else {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, uri.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply { browser?.let(::setPackage) },
                )
            }
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, t("No app can open {0}", uri), Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, t("No app can open {0}", uri), Toast.LENGTH_SHORT).show()
        }
    }

    /** The default browser, else any app that opens web pages, other than Faden. */
    private fun browserPackage(): String? {
        val probe = Intent(Intent.ACTION_VIEW, "https://example.com".toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        val pm = context.packageManager
        // With no default browser the "default" is the system's chooser, package "android".
        pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            ?.takeIf { it != "android" && it != context.packageName }
            ?.let { return it }
        return pm.queryIntentActivities(probe, 0).map { it.activityInfo.packageName }.firstOrNull { it != context.packageName }
    }

    fun share(url: String, title: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_TEXT, url)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /**
     * True while Random / Random nsfw is picking a community (the first pick of a run fetches the pool, which takes a
     * few requests); MainActivity draws a loading overlay meanwhile.
     */
    val randomLoading: Boolean get() = random.loading.value

    /**
     * Opens a random community from all of Reddit (not just yours); [nsfw] picks an NSFW one. It opens straight over
     * the home feed, wherever Random was tapped, so back from it (or from any "Next random") lands on the front page.
     */
    suspend fun openRandomCommunity(api: RedditApi, nsfw: Boolean = false) = pickRandom(api, nsfw) {
        popWhile { true }
        push(it)
    }

    /** The floating "Next random": swaps this random community for another of the same kind, keeping back simple. */
    suspend fun nextRandomCommunity(api: RedditApi, nsfw: Boolean) = pickRandom(api, nsfw) { replaceTop(it) }

    private suspend fun pickRandom(api: RedditApi, nsfw: Boolean, open: (FeedRoute) -> Unit) {
        if (random.loading.value) return
        random.loading.value = true
        try {
            val pool = runCatching { api.randomCommunityPool(nsfw) }.getOrNull().orEmpty()
            val pick = choose(pool, random.recent)
            if (pick == null) {
                Toast.makeText(context, t("Couldn't find a random community"), Toast.LENGTH_SHORT).show()
            } else {
                random.recent.addLast(pick.lowercase())
                open(FeedRoute(pick, random = nsfw))
            }
        } finally {
            random.loading.value = false
        }
    }

    /**
     * Picks the next random community from [pool], or null when it's empty. [recent] holds the lowercase names
     * Random has already opened this run, oldest first.
     */
    private fun choose(pool: List<String>, recent: ArrayDeque<String>): String? {
        // Skip what this run has already shown, until the whole pool has been seen; then start over.
        while (recent.size > 100) recent.removeFirst()
        return pool.filter { it.lowercase() !in recent }.randomOrNull()
            ?: pool.filter { it.lowercase() != recent.lastOrNull() }.randomOrNull()
            ?: pool.randomOrNull()
    }

    /**
     * Opens [post]'s comment page. The post as shown here (with any vote or save just made) is remembered, so
     * the page can draw it straight away while the comments load.
     */
    fun openPost(post: Post) {
        PostCache.put(post)
        push(PostRoute(post.id))
    }

    /**
     * What tapping a post's media does: viewer for images/galleries, player for video, else the link. [start]: the
     * gallery picture the viewer opens on.
     */
    fun openMedia(post: Post, start: Int = 0) {
        when (val m = post.media) {
            is PostMedia.Image -> push(ImageRoute(listOf(m.url), postId = post.id, fallbacks = listOf(m.preview?.url)))
            is PostMedia.Gallery -> push(ImageRoute(m.images.map { it.url }, start = start, postId = post.id))
            is PostMedia.Video -> push(VideoRoute(m.url, loop = m.loop, postId = post.id, fallback = m.fallback))
            is PostMedia.Link -> openUri(m.url)
            PostMedia.None -> openPost(post)
        }
    }
}

/** See [Navigator.randomLoading]. */
class RandomPicks {
    val loading = mutableStateOf(false)
    val recent = ArrayDeque<String>()
}

val LocalNavigator = staticCompositionLocalOf<Navigator> { error("No Navigator provided") }
val LocalSettings = compositionLocalOf { Settings() }

/** True inside the Frontpage, r/popular and r/all feeds, where "Blur NSFW only on Frontpage, Popular & All" still blurs. */
val LocalFrontpageOrAllFeed = compositionLocalOf { false }

/** Whether a feed of [subreddit] (null or "" is the front page) is the Frontpage, r/popular or r/all; [domain] feeds are none. */
fun isFrontpageOrAll(subreddit: String?, domain: String? = null): Boolean =
    domain == null && subreddit?.lowercase().let { it == null || it == "" || it == "popular" || it == "all" }

/**
 * Ids of posts the user has opened, for dimming them in feeds. It's the state itself rather than its value, so
 * marking a post read recomposes only rows that read it (through [rememberVisited]), not every row on screen.
 */
val LocalVisited = staticCompositionLocalOf<State<Set<String>>> { mutableStateOf(emptySet()) }

/** Whether [postId] has been opened; the caller recomposes only when that answer changes. */
@Composable
fun rememberVisited(postId: String): Boolean {
    val visited = LocalVisited.current
    return remember(postId, visited) { derivedStateOf { postId in visited.value } }.value
}

/** The app's container, for shared sheets that load or send things themselves (reporting, tagging). */
val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer provided") }

/** Your tags for users (Sync's "Tag user"), by lowercase name. */
val LocalUserTags = compositionLocalOf<Map<String, String>> { emptyMap() }

/** ARGB tag tints by lowercase user name; see [LocalUserTags]. */
val LocalUserTagColors = compositionLocalOf<Map<String, Int>> { emptyMap() }

/** Active account name, or null when logged out. */
val LocalAccount = compositionLocalOf<String?> { null }

/** The link schemes Reddit's markdown allows, and so the only ones [Navigator.openExternal] hands to other apps. */
private val EXTERNAL_SCHEMES = setOf(
    "http", "https", "mailto", "ftp", "steam", "irc", "ircs", "news", "mumble", "ssh", "git", "ts3server",
)
