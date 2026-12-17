@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.radixtrator.resync.ui.common

import android.Manifest
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.radixtrator.resync.data.PostMedia
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.radixtrator.resync.data.NsfwMode
import io.github.radixtrator.resync.data.Post
import io.github.radixtrator.resync.data.PostLayout
import io.github.radixtrator.resync.data.RemindIn
import io.github.radixtrator.resync.data.SwipeAction
import io.github.radixtrator.resync.i18n.t
import io.github.radixtrator.resync.notify.Notifications
import io.github.radixtrator.resync.ui.feed.AddToMultiSheet
import io.github.radixtrator.resync.ui.navigation.ComposeMode
import io.github.radixtrator.resync.ui.navigation.ComposeRoute
import io.github.radixtrator.resync.ui.navigation.FeedRoute
import io.github.radixtrator.resync.ui.navigation.LocalAccount
import io.github.radixtrator.resync.ui.navigation.LocalContainer
import io.github.radixtrator.resync.ui.navigation.LocalFrontpageOrAllFeed
import io.github.radixtrator.resync.ui.navigation.LocalSettings
import io.github.radixtrator.resync.ui.navigation.LocalNavigator
import io.github.radixtrator.resync.ui.navigation.UserRoute

/** Things a list can do to a post; implemented by [ListingViewModel]. */
class PostCallbacks(
    val onVote: (Post, Int) -> Unit,
    val onToggleSave: (Post) -> Unit,
    val onHide: ((Post) -> Unit)?,
    val onDelete: (Post) -> Unit,
    val onMarkRead: (Post) -> Unit,
)

fun ListingViewModel<*>.postCallbacks(allowHide: Boolean = true) = PostCallbacks(
    onVote = ::vote,
    onToggleSave = ::toggleSave,
    onHide = if (allowHide) ::hide else null,
    onDelete = ::delete,
    onMarkRead = ::markRead,
)

/** How long after a first tap a second one still opens a guarded NSFW post (see [Settings.nsfwDoubleTap]). */
const val NSFW_TAP_WINDOW_MS = 2_000L

/**
 * Whether a tap at [now] opens the post, given the time of the last tap that didn't ([armedAt], 0 for none). Only
 * a second tap within [NSFW_TAP_WINDOW_MS] does.
 */
fun nsfwSecondTap(armedAt: Long, now: Long): Boolean = armedAt > 0 && now - armedAt in 0..NSFW_TAP_WINDOW_MS

/** A tap this long after an earlier one that didn't open the post reads as "why won't it open?", not a stray tap. */
const val NSFW_RETRY_WINDOW_MS = 10_000L

/**
 * Whether a tap at [now] that doesn't open the post should explain why: only when it's a retry, tapping the same post
 * again too slowly after an earlier tap ([armedAt]) also did nothing. That's someone who forgot the setting is on;
 * a lone stray tap, which the setting is there to swallow, stays silent.
 */
fun nsfwForgotSetting(armedAt: Long, now: Long): Boolean =
    armedAt > 0 && now - armedAt in (NSFW_TAP_WINDOW_MS + 1)..NSFW_RETRY_WINDOW_MS

/**
 * Wraps [post]'s open actions for "Double tap to open NSFW posts": in the Frontpage, Popular and All feeds the first
 * tap on an NSFW post does nothing, and a second one within [NSFW_TAP_WINDOW_MS] opens it. A toast reminds of the
 * setting only when a slow second tap suggests it was forgotten ([nsfwForgotSetting]). Elsewhere, or with the
 * setting off, actions pass straight through.
 */
@Composable
fun rememberNsfwTapGuard(post: Post): (() -> Unit) -> Unit {
    val guarded = post.over18 && LocalSettings.current.nsfwDoubleTap && LocalFrontpageOrAllFeed.current
    val context = LocalContext.current
    val armedAt = remember(post.id) { longArrayOf(0L) }
    return remember(guarded, post.id, context) {
        { open ->
            val now = SystemClock.elapsedRealtime()
            when {
                !guarded -> open()
                nsfwSecondTap(armedAt[0], now) -> { armedAt[0] = 0L; open() }
                else -> {
                    if (nsfwForgotSetting(armedAt[0], now)) {
                        Toast.makeText(context, t("Double tap to open NSFW posts is on: tap twice quickly"), Toast.LENGTH_SHORT).show()
                    }
                    armedAt[0] = now
                }
            }
        }
    }
}

/** Applies the NSFW "hide" setting to a list of posts. */
@Composable
fun <T> List<T>.visiblePosts(postOf: (T) -> Post?): List<T> {
    val hideNsfw = LocalFeedDisplay.current.nsfw == NsfwMode.HIDE
    return remember(this, hideNsfw) { if (hideNsfw) filterNot { postOf(it)?.over18 == true } else this }
}

/**
 * A post in [layout] (by default the user's global choice). Feeds lay items out in a grid that owns
 * the spacing; elsewhere ([standalone]) card layouts get their own margins.
 */
@Composable
fun PostListItem(
    post: Post,
    showSubreddit: Boolean,
    callbacks: PostCallbacks,
    layout: PostLayout = LocalFeedDisplay.current.layout,
    standalone: Boolean = true,
) {
    val nav = LocalNavigator.current
    var sheetOpen by remember { mutableStateOf(false) }
    val guard = rememberNsfwTapGuard(post)
    val actions = remember(post, callbacks, guard) {
        PostActions(
            onOpen = { guard { nav.openPost(post) } },
            onMedia = { guard { nav.openMedia(post) } },
            onMore = { sheetOpen = true },
            onVote = { callbacks.onVote(post, it) },
            onToggleSave = { callbacks.onToggleSave(post) },
            // Customize view's Hide button shows only where the list can hide.
            onHide = callbacks.onHide?.let { hide -> { hide(post) } },
        )
    }
    val display = LocalFeedDisplay.current
    val margins = if (standalone) Modifier.padding(horizontal = layout.gutter, vertical = layout.spacing / 2) else Modifier
    // Hide only exists where the list can drop the post (not on profiles' own lists, for instance).
    val canHide = callbacks.onHide != null
    val stages = remember(display.postSwipeStages, canHide) { display.postSwipeStages.filter { it != SwipeAction.HIDE || canHide } }
    SwipeActions(
        stages = stages,
        enabled = display.postSwipe,
        shape = layout.swipeShape,
        modifier = margins,
        onAction = { action ->
            when (action) {
                SwipeAction.UPVOTE -> callbacks.onVote(post, if (post.likes == true) 0 else 1)
                SwipeAction.DOWNVOTE -> callbacks.onVote(post, if (post.likes == false) 0 else -1)
                SwipeAction.SAVE -> callbacks.onToggleSave(post)
                SwipeAction.PROFILE -> nav.push(UserRoute(post.author))
                SwipeAction.SHARE -> nav.share("https://www.reddit.com${post.permalink}", post.title)
                SwipeAction.HIDE -> callbacks.onHide?.invoke(post)
                SwipeAction.MARK_READ -> callbacks.onMarkRead(post)
                SwipeAction.REPLY -> Unit
            }
        },
    ) { PostLayoutItem(layout, post, showSubreddit, actions) }
    if (sheetOpen) {
        PostActionsSheet(
            post = post,
            onDismiss = { sheetOpen = false },
            onHide = callbacks.onHide?.let { hide -> { hide(post) } },
            onDelete = { callbacks.onDelete(post) },
            onToggleSave = { callbacks.onToggleSave(post) },
            onMarkRead = { callbacks.onMarkRead(post) },
        )
    }
}

/**
 * Sync's "Post options" sheet: the actions Faden has, in Sync's order and groups. [onMarkRead] is null
 * in the post header, where Sync leaves it out.
 */
@Composable
fun PostActionsSheet(
    post: Post,
    onDismiss: () -> Unit,
    onHide: (() -> Unit)?,
    onDelete: () -> Unit,
    onToggleSave: () -> Unit,
    onMarkRead: (() -> Unit)? = null,
    /** Offer Translate: only where the post's title and text are shown in full, the post screen. */
    translatable: Boolean = false,
) {
    val nav = LocalNavigator.current
    val clipboard = LocalClipboardManager.current
    val isOwn = LocalAccount.current?.equals(post.author, ignoreCase = true) == true
    val permalink = "https://www.reddit.com${post.permalink}"
    var copying by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var includeTitle by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var addingToMulti by remember { mutableStateOf(false) }
    var reminding by remember { mutableStateOf(false) }
    var labeling by remember { mutableStateOf(false) }
    var moderating by remember { mutableStateOf(false) }
    val moderator = rememberModerates(post.subreddit)
    val container = LocalContainer.current
    val context = LocalContext.current
    val watchedPosts by container.watch.posts.collectAsStateWithLifecycle()
    val watching = post.id in watchedPosts
    val reminders by container.reminders.all.collectAsStateWithLifecycle()
    val reminder = reminders[post.id]?.takeIf { it.atMillis > System.currentTimeMillis() }
    val domain = shortDomain(post)

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    fun watch() {
        container.setWatchingPost(post, true)
        toast(t("Watching: you'll get a notification when new comments arrive"))
        onDismiss()
    }

    // What to do once notifications are allowed: watch, or set the reminder that was picked.
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    // The sheet stays open while Android asks, so the answer still has somewhere to land.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val next = afterPermission
        afterPermission = null
        if (granted) next?.invoke() else toast(t("Allow notifications to watch posts"))
    }

    fun withNotifications(block: () -> Unit) {
        if (Notifications.canNotify(context)) {
            block()
        } else {
            afterPermission = block
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun remind(choice: RemindIn) {
        container.remind(post, choice.millis)
        toast(t("Reminder set: {0}", choice.label))
        onDismiss()
    }

    fun act(block: () -> Unit) {
        onDismiss()
        block()
    }

    fun copy(text: String) = act { clipboard.setText(AnnotatedString(text)) }

    fun filter(message: String, block: () -> Unit) = act {
        block()
        toast(message)
    }

    if (reporting) {
        ReportSheet(post.fullname, post.subreddit, comment = false, onDismiss = onDismiss)
        return
    }
    if (addingToMulti) {
        AddToMultiSheet(container, post.subreddit, onDismiss)
        return
    }
    if (labeling) {
        SavedLabelsSheet(post.fullname, onDismiss)
        return
    }
    if (moderating) {
        PostModSheet(post, onDismiss)
        return
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow, dragHandle = { SheetHandle() }) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            if (reminding) {
                SheetTitle(t("Remind me"), topPadding = 0.dp)
                RemindIn.entries.forEach { choice ->
                    OptionRow(choice.label, Symbols.Schedule, onClick = { withNotifications { remind(choice) } })
                }
                if (reminder != null) {
                    OptionRow(t("Cancel reminder"), Symbols.Close, onClick = {
                        container.cancelReminder(post.id)
                        toast(t("Reminder canceled"))
                        onDismiss()
                    })
                }
            } else if (sharing) {
                // Sync's Share ⋮: what to share, optionally with the title in front.
                SheetTitle(t("Share"), topPadding = 0.dp)
                fun shareUrl(url: String) = act { nav.share(if (includeTitle) "${post.title}\n$url" else url, post.title) }
                OptionRow(t("Include title"), null, onClick = { includeTitle = !includeTitle }, toggled = includeTitle, trailing = {
                    androidx.compose.material3.Switch(checked = includeTitle, onCheckedChange = null)
                })
                val preview = when (val m = post.media) {
                    is PostMedia.Image -> m.url
                    is PostMedia.Gallery -> m.images.firstOrNull()?.url
                    is PostMedia.Video -> m.url
                    else -> null
                }
                preview?.let { url -> OptionRow(t("Post preview"), AppIcons.Link, onClick = { shareUrl(url) }) }
                // The image or video itself, downloaded and handed over as a file instead of a link.
                preview?.let { url ->
                    val video = post.media is PostMedia.Video
                    OptionRow(
                        if (video) t("Video file") else t("Image file"),
                        if (video) AppIcons.PlayCircle else AppIcons.Image,
                        onClick = { act { container.downloads.share(url) } },
                    )
                }
                OptionRow(t("Post comments"), AppIcons.Text, onClick = { shareUrl(permalink) })
                if (!post.isSelf) OptionRow(t("Link"), AppIcons.Link, onClick = { shareUrl(post.url) })
            } else if (copying) {
                SheetTitle(t("Copy"), topPadding = 0.dp)
                OptionRow(t("Copy title"), AppIcons.Text, onClick = { copy(post.title) })
                OptionRow(t("Copy permalink"), AppIcons.Link, onClick = { copy(permalink) })
                if (!post.isSelf) OptionRow(t("Copy link"), AppIcons.Link, onClick = { copy(post.url) })
                OptionRow(t("Copy username"), Symbols.Person, onClick = { copy(post.author) })
            } else if (filtering) {
                SheetTitle(t("Filter"), topPadding = 0.dp)
                OptionRow(t("Filter /r/{0}", post.subreddit), AppIcons.Compass, onClick = {
                    filter(t("Filtered r/{0}", post.subreddit)) { container.filters.filterSubreddit(post.subreddit) }
                })
                OptionRow(t("Filter /u/{0}", post.author), Symbols.AccountCircle, onClick = {
                    filter(t("Filtered u/{0}", post.author)) { container.filters.filterUser(post.author) }
                })
                post.flair?.takeIf { it.isNotBlank() }?.let { flair ->
                    OptionRow(t("Filter flair ({0})", flair), AppIcons.Tag, onClick = {
                        filter(t("Filtered flair {0}", flair)) { container.filters.filterFlair(flair) }
                    })
                }
                if (domain != null) {
                    OptionRow(t("Filter domain ({0})", domain), AppIcons.Link, onClick = {
                        filter(t("Filtered {0}", post.domain)) { container.filters.filterDomain(post.domain) }
                    })
                }
            } else {
                SheetTitle(t("Post options"), topPadding = 0.dp)
                onHide?.let { hide -> OptionRow(t("Hide"), Symbols.Close, onClick = { act(hide) }) }
                onMarkRead?.let { markRead -> OptionRow(t("Mark as read"), Symbols.Check, onClick = { act(markRead) }) }
                OptionRow(
                    if (post.saved) t("Unsave") else t("Save"),
                    if (post.saved) AppIcons.BookmarkFilled else AppIcons.Bookmark,
                    onClick = { act(onToggleSave) },
                )
                OptionRow(t("Share"), Symbols.Share, onClick = { act { nav.share(permalink, post.title) } }, trailing = {
                    IconButton(onClick = { sharing = true }) { Icon(Symbols.MoreVert, t("Share as…")) }
                })
                if (translatable && container.translator.available) {
                    val translated = container.translator.states[post.fullname] as? io.github.radixtrator.resync.translate.Translation.Done
                    val label = when {
                        translated == null -> t("Translate")
                        translated.showing -> t("Show original")
                        else -> t("Show translation")
                    }
                    OptionRow(label, Symbols.Translate, onClick = {
                        act { container.translator.toggle(io.github.radixtrator.resync.translate.TranslateTarget.of(post)) }
                    })
                }
                OptionRow(if (watching) t("Stop watching") else t("Watch"), if (watching) Symbols.NotificationsFilled else Symbols.Notifications, onClick = {
                    when {
                        watching -> {
                            container.setWatchingPost(post, false)
                            toast(t("Stopped watching"))
                            onDismiss()
                        }
                        else -> withNotifications(::watch)
                    }
                })
                OptionRow(
                    reminder?.let { t("Reminder in {0}", Format.timeAgo(System.currentTimeMillis() / 1000, nowSeconds = it.atMillis / 1000)) } ?: t("Remind me..."),
                    Symbols.Schedule,
                    onClick = { reminding = true },
                )
                if (post.saved) OptionRow(t("Labels..."), AppIcons.Tag, onClick = { labeling = true })
                if (!isOwn) OptionRow(t("Report"), AppIcons.Report, onClick = { reporting = true })
                if (moderator) OptionRow(t("Moderate..."), AppIcons.Shield, onClick = { moderating = true })
                HorizontalDivider()
                OptionRow("/u/${post.author}", Symbols.AccountCircle, onClick = { act { nav.push(UserRoute(post.author)) } })
                OptionRow("/r/${post.subreddit}", AppIcons.Compass, onClick = { act { nav.push(FeedRoute(post.subreddit)) } })
                if (domain != null) OptionRow(t("Explore domain ({0})", domain), AppIcons.Compass, onClick = { act { nav.push(FeedRoute(domain = post.domain)) } })
                OptionRow(t("Open in browser"), AppIcons.OpenExternal, onClick = { act { nav.openExternal(permalink) } })
                HorizontalDivider()
                OptionRow(t("Copy..."), AppIcons.Copy, onClick = { copying = true })
                OptionRow(t("Filter..."), AppIcons.Filter, onClick = { filtering = true })
                OptionRow(t("Add r/{0} to multi...", post.subreddit), Symbols.Add, onClick = { addingToMulti = true })
                if (isOwn && post.isSelf) {
                    OptionRow(t("Edit"), Symbols.Edit, onClick = {
                        act { nav.push(ComposeRoute(ComposeMode.EDIT, target = post.fullname, quote = post.title, initial = post.selfText)) }
                    })
                }
                if (isOwn) OptionRow(t("Delete"), Symbols.Delete, onClick = { confirmDelete = true })
            }
        }
    }
    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = t("Delete post?"),
            onConfirm = {
                confirmDelete = false
                act(onDelete)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
fun ConfirmDeleteDialog(title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(t("This can't be undone.")) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(t("Delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}
