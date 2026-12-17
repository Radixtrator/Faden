package io.github.radixtrator.resync.data

import io.github.radixtrator.resync.i18n.t
import kotlinx.serialization.Serializable

data class Listing<T>(val items: List<T>, val after: String?)

/** [smaller]: Reddit's narrower renditions of the same image, narrowest first, for small thumbnails and columns. */
data class ImageSource(val url: String, val width: Int, val height: Int, val smaller: List<ImageSource> = emptyList()) {
    val aspectRatio: Float get() = if (width > 0 && height > 0) width.toFloat() / height else 16f / 9f

    /** The narrowest rendition at least [widthPx] wide, so a 64dp thumbnail doesn't download a 1080px image. */
    fun urlFor(widthPx: Int): String = smaller.firstOrNull { it.width >= widthPx }?.url ?: url
}

sealed interface PostMedia {
    data object None : PostMedia
    /** [mp4]: Reddit's mp4 of an animated GIF, which feed previews autoplay (Data options › "Autoplay"). */
    data class Image(val preview: ImageSource?, val url: String, val isGif: Boolean, val mp4: String? = null) : PostMedia
    data class Gallery(val preview: ImageSource?, val images: List<ImageSource>) : PostMedia
    /**
     * [loop]: GIF-like clip (no audio, repeats) rather than a real video. [url] can be a RedGifs or Streamable page, which
     * the player resolves to its mp4 ([ClipHosts]); [fallback] is then Reddit's own copy, played if the site can't be reached.
     */
    data class Video(val preview: ImageSource?, val url: String, val loop: Boolean = false, val fallback: String? = null) : PostMedia
    /** [title]: the linked page's own title, from Reddit's embed info (a YouTube video's name), when it has one. */
    data class Link(val thumbnail: ImageSource?, val url: String, val title: String? = null) : PostMedia
}

data class Post(
    val id: String,
    val fullname: String,
    val subreddit: String,
    val author: String,
    val title: String,
    val selfText: String,
    val selfTextHtml: String?,
    val url: String,
    val domain: String,
    val permalink: String,
    val score: Int,
    val numComments: Int,
    val createdUtc: Long,
    val over18: Boolean,
    val spoiler: Boolean,
    val stickied: Boolean,
    val isSelf: Boolean,
    /** true = upvoted, false = downvoted, null = no vote. */
    val likes: Boolean?,
    val saved: Boolean,
    val flair: String?,
    val media: PostMedia,
    /** The flair's own background (ARGB), or null for a neutral chip. */
    val flairColor: Int? = null,
    val locked: Boolean = false,
    val authorFlair: String? = null,
    /** Share of votes that are upvotes, 0..1; null when Reddit didn't say. */
    val upvoteRatio: Float? = null,
    /** "moderator" or "admin" when the author posted as one. */
    val distinguished: String? = null,
    /** When the post was last edited (epoch seconds); null if never. */
    val editedUtc: Long? = null,
    /** A text post's feed preview (its first paragraph, "…" under it if more follows), made once when parsed; null if it has no text. */
    val previewText: String? = null,
    /** The post this one crossposts, whose media and text it shows; null for an ordinary post. */
    val crosspostOf: CrosspostSource? = null,
    /** A poll post's options and votes; null for other posts. */
    val poll: Poll? = null,
    /** A moderator's "ignore reports" on this post (only shown to the community's moderators). */
    val ignoreReports: Boolean = false,
    /** Its community's icon, when the listing carried it (feeds ask for sr_detail); null otherwise. */
    val subredditIcon: String? = null,
)

/** Where a crosspost came from: the original post's [id], community and author. */
data class CrosspostSource(val id: String, val subreddit: String, val author: String)

/**
 * A poll post's [options]. Reddit only gives the per-option counts once you've voted or the poll has closed, so
 * [PollOption.votes] is null before that; [endsAtMillis] is when voting closes, [selected] the option id you voted for.
 */
data class Poll(val options: List<PollOption>, val totalVotes: Int, val endsAtMillis: Long?, val selected: String?) {
    fun isOpen(nowMillis: Long = System.currentTimeMillis()): Boolean = endsAtMillis == null || nowMillis < endsAtMillis
    val hasResults: Boolean get() = options.any { it.votes != null }
}

data class PollOption(val id: String, val text: String, val votes: Int?)

sealed interface CommentNode {
    val id: String
    val depth: Int
    val parentId: String
}

data class Comment(
    override val id: String,
    override val depth: Int,
    override val parentId: String,
    val fullname: String,
    val author: String,
    val body: String,
    val bodyHtml: String,
    val score: Int,
    val scoreHidden: Boolean,
    val createdUtc: Long,
    val edited: Boolean,
    val isSubmitter: Boolean,
    val distinguished: String?,
    val stickied: Boolean,
    val likes: Boolean?,
    val flair: String?,
    val saved: Boolean = false,
    /** The author's account id (t2_…), for fetching their profile picture. */
    val authorFullname: String? = null,
    /** GIFs posted in the comment (Giphy picks and uploads), from its media_metadata. */
    val gifs: List<CommentGif> = emptyList(),
    /** Locked by a moderator: no more replies. */
    val locked: Boolean = false,
    /** A moderator's "ignore reports" on this comment (only shown to the community's moderators). */
    val ignoreReports: Boolean = false,
) : CommentNode

/**
 * A GIF or picture in a comment (the name is from when only GIFs were shown): [id] is its media_metadata key ("giphy|abc" or an upload's id), [url] the animated
 * image, [page] where Reddit links it (Giphy's page for Giphy picks).
 */
data class CommentGif(val id: String, val url: String, val width: Int = 0, val height: Int = 0, val page: String? = null)

/** A "load more comments" stub. Empty [children] means "continue this thread" (needs a new page). */
data class MoreComments(
    override val id: String,
    override val depth: Int,
    override val parentId: String,
    val count: Int,
    val children: List<String>,
) : CommentNode

data class PostWithComments(val post: Post, val comments: List<CommentNode>)

/** Listing sorts, as Sync's sort sheet lists them. [timed] sorts take a [TimeRange]. */
enum class SortKind(val path: String, private val en: String, val timed: Boolean = false) {
    BEST("best", "Best"),
    HOT("hot", "Hot"),
    NEW("new", "New"),
    RISING("rising", "Rising"),
    TOP("top", "Top", timed = true),
    CONTROVERSIAL("controversial", "Controversial", timed = true),
    /** Sync's "Comments" sort: the feed's newest comments instead of its posts. */
    COMMENTS("comments", "Comments");

    val label: String get() = t(en)
}

enum class TimeRange(val param: String, private val en: String) {
    HOUR("hour", "Hour"),
    DAY("day", "Day"),
    WEEK("week", "Week"),
    MONTH("month", "Month"),
    YEAR("year", "Year"),
    ALL("all", "All");

    val label: String get() = t(en)
}

@Serializable
data class Sort(val kind: SortKind, val time: TimeRange? = null) {
    val path: String get() = kind.path
    val label: String get() = time?.let { "${kind.label} · ${it.label}" } ?: kind.label

    companion object {
        val BEST = Sort(SortKind.BEST)
        val HOT = Sort(SortKind.HOT)
    }
}

/** Something to report a post or comment for: one of the community's rules, or one of Reddit's own. */
data class ReportReason(val text: String, val siteRule: Boolean)

/** One of a community's rules: its short name and, when it has one, the longer explanation. */
data class SubredditRule(val name: String, val descriptionHtml: String?)

/** One of a community's post flairs, for the Flairs chip. [color] is its background (ARGB), if it has one. */
data class LinkFlair(val text: String, val color: Int?, val id: String? = null)

/** The post flairs used in [posts], most used first. */
fun flairsOf(posts: List<Post>): List<LinkFlair> = posts
    .mapNotNull { post -> post.flair?.let { LinkFlair(it, post.flairColor) } }
    .groupBy { it.text }
    .entries
    .sortedByDescending { it.value.size }
    .map { it.value.first() }

data class Subreddit(
    val name: String,
    val fullname: String,
    val title: String,
    val publicDescription: String,
    val descriptionHtml: String?,
    val subscribers: Int,
    val iconUrl: String?,
    val bannerUrl: String?,
    val isSubscribed: Boolean,
    val over18: Boolean,
    val createdUtc: Long,
)

data class UserProfile(
    val name: String,
    val linkKarma: Int,
    val commentKarma: Int,
    val createdUtc: Long,
    val iconUrl: String?,
    val description: String?,
    val bannerUrl: String? = null,
)

/** A comment seen outside its thread (profiles, saved), so it carries its post's info. */
data class UserComment(
    val id: String,
    val fullname: String,
    val author: String,
    val body: String,
    val bodyHtml: String,
    val score: Int,
    val createdUtc: Long,
    val subreddit: String,
    val postId: String,
    val postTitle: String,
    val likes: Boolean?,
    val saved: Boolean,
    val scoreHidden: Boolean = false,
    val authorFlair: String? = null,
    val distinguished: String? = null,
)

/** A post or a comment: profiles mix them, and so do feeds on Sync's "Comments" sort. */
sealed interface ProfileItem {
    val fullname: String

    data class PostItem(val post: Post) : ProfileItem {
        override val fullname get() = post.fullname
    }

    data class CommentItem(val comment: UserComment) : ProfileItem {
        override val fullname get() = comment.fullname
    }
}

data class InboxItem(
    val id: String,
    val fullname: String,
    /** Comment/post replies and mentions are t1; private messages are t4. */
    val isComment: Boolean,
    val author: String,
    val dest: String,
    val subject: String,
    val postTitle: String?,
    val subreddit: String?,
    val body: String,
    val bodyHtml: String,
    val createdUtc: Long,
    val isNew: Boolean,
    val postId: String?,
    val commentId: String?,
)

data class Me(val name: String, val inboxCount: Int, val iconUrl: String? = null)

/** Sync's profile sections, in its order. The last four are only yours to see. */
enum class UserWhere(val path: String, private val en: String, val ownOnly: Boolean = false) {
    OVERVIEW("overview", "Overview"),
    COMMENTS("comments", "Comments"),
    SUBMITTED("submitted", "Submitted"),
    UPVOTED("upvoted", "Upvoted", ownOnly = true),
    DOWNVOTED("downvoted", "Downvoted", ownOnly = true),
    SAVED("saved", "Saved", ownOnly = true),
    HIDDEN("hidden", "Hidden", ownOnly = true);

    val label: String get() = t(en)
}

/** A Reddit trophy (14-Year Club, Verified Email…), for the profile's Trophies sheet. */
data class Trophy(val name: String, val iconUrl: String?, val description: String?)

enum class UserSort(val param: String, private val en: String, val time: String? = null) {
    NEW("new", "New"),
    HOT("hot", "Hot"),
    TOP_WEEK("top", "Top: this week", "week"),
    TOP_ALL("top", "Top: all time", "all");

    val label: String get() = t(en)
}

enum class InboxBox(val path: String, private val en: String) {
    INBOX("inbox", "All"),
    UNREAD("unread", "Unread"),
    MESSAGES("messages", "DMs"),
    SENT("sent", "Sent"),
    COMMENT_REPLIES("comments", "Comment replies"),
    POST_REPLIES("selfreply", "Post replies"),
    MENTIONS("mentions", "Mentions"),
    MOD("moderator", "Mod"),
    MOD_UNREAD("moderator/unread", "Mod unread");

    val label: String get() = t(en)
}

enum class SearchSort(val param: String, private val en: String, val time: String? = null) {
    RELEVANCE("relevance", "Relevance"),
    NEW("new", "New"),
    HOT("hot", "Hot"),
    TOP_ALL("top", "Top", "all"),
    TOP_WEEK("top", "Top: this week", "week"),
    COMMENTS("comments", "Comments");

    val label: String get() = t(en)
}

/** Sync's search "Options" modes for post search; "Search subs" is the Communities tab instead. */
enum class SearchMode(private val en: String, private val enHint: String) {
    SEARCH("Search", ""),
    SUBREDDIT("Subreddit", "Community, e.g. pics"),
    CUSTOM_FEED("Custom feed", "Multireddit, e.g. username/feedname"),
    PROFILE("Profile", "Username"),
    DOMAIN("Domain", "Domain, e.g. imgur.com");

    val label: String get() = t(en)
    val hint: String get() = if (enHint.isEmpty()) "" else t(enHint)
}

enum class CommentSort(val param: String, private val en: String) {
    BEST("confidence", "Best"),
    TOP("top", "Top"),
    NEW("new", "New"),
    CONTROVERSIAL("controversial", "Controversial"),
    OLD("old", "Old"),
    QA("qa", "Q&A");

    val label: String get() = t(en)
}

/** One of your custom feeds (multireddits). [path] is like "user/bob/m/news"; [subreddits] are lowercase-agnostic names. */
data class Multi(val name: String, val path: String, val subreddits: List<String>) {
    /** The feed route's community string for it: "a+b+c", which the listing endpoints accept. */
    val feedName: String get() = subreddits.joinToString("+")
}

/**
 * Sync's moderator sections for one community; [path] is under /r/<sub>/about/, except [COMMENTS], which is the
 * community's newest comments (/r/<sub>/comments, [RedditApi.feedComments]).
 */
enum class ModSection(val path: String, private val en: String) {
    MODQUEUE("modqueue", "Modqueue"),
    REPORTS("reports", "Reports"),
    SPAM("spam", "Spam"),
    EDITED("edited", "Edited"),
    UNMODERATED("unmoderated", "Unmoderated"),
    COMMENTS("comments", "Comments");

    val label: String get() = t(en)
}

/** The boxes of new-style mod mail (/api/mod/conversations?state=…). */
enum class ModMailState(val param: String, private val en: String) {
    ALL("all", "All"),
    NEW("new", "New"),
    IN_PROGRESS("inprogress", "In progress"),
    ARCHIVED("archived", "Archived");

    val label: String get() = t(en)
}

/**
 * One mod mail conversation. [community] is the subreddit it belongs to (owner.displayName); [participants] are
 * the authors' names in order of first appearance; [lastUpdatedUtc] is epoch seconds (0 if Reddit sent none).
 * [archived]: Reddit's state 2.
 */
data class ModMailConversation(
    val id: String,
    val subject: String,
    val community: String,
    val participants: List<String>,
    val lastUpdatedUtc: Long,
    val numMessages: Int,
    val highlighted: Boolean,
    val unread: Boolean,
    val archived: Boolean,
)

/** A message in a mod mail conversation; [bodyHtml] is Reddit's rendered HTML. [internal]: a private moderator note. */
data class ModMailMessage(
    val id: String,
    val author: String,
    val bodyHtml: String,
    val bodyMarkdown: String,
    val dateUtc: Long,
    val authorIsMod: Boolean,
    val authorHidden: Boolean,
    val internal: Boolean,
)

/** A conversation with its messages, oldest first. */
data class ModMailThread(val conversation: ModMailConversation, val messages: List<ModMailMessage>)
