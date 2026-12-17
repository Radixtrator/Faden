@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.radixtrator.resync.ui.post

import io.github.radixtrator.resync.ui.common.Symbols
import io.github.radixtrator.resync.ui.common.AvatarKind
import io.github.radixtrator.resync.ui.common.Avatar
import io.github.radixtrator.resync.i18n.I18n
import io.github.radixtrator.resync.i18n.t
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.radixtrator.resync.data.Comment
import io.github.radixtrator.resync.ui.navigation.LocalContainer
import io.github.radixtrator.resync.translate.Translation
import io.github.radixtrator.resync.translate.TranslationModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import io.github.radixtrator.resync.data.MoreComments
import io.github.radixtrator.resync.ui.navigation.ImageRoute
import io.github.radixtrator.resync.data.SwipeAction
import io.github.radixtrator.resync.ui.common.AppIcons
import io.github.radixtrator.resync.ui.common.Format
import io.github.radixtrator.resync.ui.common.CommentGifs
import io.github.radixtrator.resync.ui.common.GifBody
import io.github.radixtrator.resync.ui.common.LinkCards
import io.github.radixtrator.resync.ui.common.LocalFeedDisplay
import io.github.radixtrator.resync.ui.common.LocalMinuteClock
import io.github.radixtrator.resync.ui.common.cachedGifBody
import io.github.radixtrator.resync.ui.common.RedditBodyText
import io.github.radixtrator.resync.ui.common.StateToggle
import io.github.radixtrator.resync.ui.common.SwipeActions
import io.github.radixtrator.resync.ui.common.distinguishedMarks
import io.github.radixtrator.resync.ui.common.rememberRedditText
import io.github.radixtrator.resync.ui.common.userTagStyle
import io.github.radixtrator.resync.ui.navigation.LocalNavigator
import io.github.radixtrator.resync.ui.navigation.LocalUserTags
import io.github.radixtrator.resync.ui.navigation.UserRoute
import io.github.radixtrator.resync.ui.theme.FadenColors
import kotlin.math.absoluteValue

// --- Comments ---

/** Indent per depth; rails sit at each multiple of it. Deeper replies stop indenting at [MAX_DEPTH]. */
private val INDENT = 16.dp
internal const val MAX_DEPTH = 10

/**
 * Selftext and comment bodies (measured from sync-reference 23 and 55). The font's own line spacing, like
 * Sync, so lines holding a larger link grow.
 */
internal val CommentBody: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = TextUnit.Unspecified)

private fun railColor(level: Int) = FadenColors.Depth[(level - 1) % FadenColors.Depth.size]

/**
 * For each row of a comment list at these [depths], which thread levels carry on below it, as bits (bit L = level L): level L
 * continues while a later row sits at depth L before any row shallower than L. A reply that is its parent's last one has its
 * own level's bit clear, and so do the rows under it for that level, so threads stop at the last reply instead of running on.
 */
internal fun threadContinuations(depths: List<Int>): IntArray {
    val capped = depths.map { it.coerceIn(0, MAX_DEPTH) }
    val out = IntArray(capped.size)
    var seen = 0 // levels with a row further down, not yet cut off by a shallower one
    for (i in capped.indices.reversed()) {
        val d = capped[i]
        out[i] = seen and ((1 shl (d + 1)) - 2) // levels 1..d
        seen = (seen and ((1 shl (d + 1)) - 1)) or (1 shl d) // a row at d ends every deeper level and starts its own
    }
    return out
}

/**
 * Draws a thread for every ancestor level 1..[depth] that [continues] down past this row, as a straight line. With [branchY]
 * (the header's vertical centre), the comment's own level also loops into the content: the thread leaves the vertical in a
 * quarter-circle elbow at that height and ends in a round cap just before the avatar; below the elbow it carries on only if a
 * sibling follows, so the last reply's thread ends at its avatar. Verticals run butt-capped edge to edge so threads stay
 * continuous across rows; the strokes, path and radii are built once per size.
 */
private fun Modifier.rails(depth: Int, continues: Int, branchY: Dp? = null) = if (depth < 1) this else drawWithCache {
    val width = 2.5.dp.toPx()
    val butt = Stroke(width)
    val round = Stroke(width, cap = StrokeCap.Round)
    val r = 10.dp.toPx()
    val end = INDENT.toPx() - 2.dp.toPx() - width
    val branch = branchY?.let { y ->
        val cy = y.toPx()
        // Quarter circle from the rail heading down to level heading right, then straight to the avatar.
        Path().apply {
            moveTo(0f, cy - r)
            cubicTo(0f, cy - r * 0.4477f, r * 0.4477f, cy, r, cy)
            lineTo(end.coerceAtLeast(r), cy)
        }
    }
    val elbowTop = branchY?.let { it.toPx() - r }
    onDrawBehind {
        for (level in 1..depth) {
            val x = (INDENT * level).toPx() + width / 2
            val onward = (continues and (1 shl level)) != 0
            if (level == depth && branch != null) {
                // Down into the elbow always; past it only to a following sibling.
                drawLine(railColor(level), Offset(x, 0f), Offset(x, if (onward) size.height else elbowTop!!), strokeWidth = width)
                translate(left = x) { drawPath(branch, railColor(level), style = round) }
            } else if (onward) {
                drawLine(railColor(level), Offset(x, 0f), Offset(x, size.height), strokeWidth = width)
            }
        }
    }
}

/** The header row is 12dp down and as tall as its 22dp avatar or one line of text, whichever is more; this is its centre. */
@Composable
private fun headerCentre(lineHeight: TextUnit, minHeight: Dp = 22.dp): Dp {
    val density = LocalDensity.current
    val line = if (lineHeight.isSp) with(density) { lineHeight.toDp() } else 0.dp
    return 12.dp + maxOf(minHeight, line) / 2
}

private fun contentStart(depth: Int): Dp = INDENT * (depth + 1)

@Composable
internal fun CommentRow(
    comment: Comment,
    avatarUrl: String?,
    collapsed: Boolean,
    hiddenCount: Int,
    isNew: Boolean,
    separated: Boolean,
    endsThread: Boolean,
    /** [threadContinuations] for this row. */
    continues: Int,
    selected: Boolean,
    onToggle: () -> Unit,
    onSelect: () -> Unit,
    onVote: (Int) -> Unit,
    onToggleSave: () -> Unit,
    onReply: () -> Unit,
    onParent: () -> Unit,
    onMore: () -> Unit,
    onShare: () -> Unit,
) {
    val depth = comment.depth.coerceAtMost(MAX_DEPTH)
    val nav = LocalNavigator.current
    val display = LocalFeedDisplay.current
    val headerY = headerCentre(MaterialTheme.typography.bodyMedium.lineHeight)
    // A top-level thread is a panel: the window shows in the 8dp gap above it and in its rounded corners, at the top
    // on the thread's first row and at the bottom on its last (both on a collapsed top-level comment).
    val panel = separated || endsThread
    val shape = threadPanelShape(top = separated, bottom = endsThread)
    Column(if (panel) Modifier.background(MaterialTheme.colorScheme.background) else Modifier) {
        if (separated) Spacer(Modifier.height(8.dp))
        SwipeActions(
            stages = display.commentSwipeStages,
            enabled = display.commentSwipe,
            // Also as a modifier: with swipe off the shape isn't applied.
            modifier = if (panel) Modifier.clip(shape) else Modifier,
            shape = shape,
            onAction = { action ->
                when (action) {
                    SwipeAction.UPVOTE -> onVote(if (comment.likes == true) 0 else 1)
                    SwipeAction.DOWNVOTE -> onVote(if (comment.likes == false) 0 else -1)
                    SwipeAction.SAVE -> onToggleSave()
                    SwipeAction.PROFILE -> if (comment.author != "[deleted]") nav.push(UserRoute(comment.author))
                    SwipeAction.SHARE -> onShare()
                    SwipeAction.REPLY -> onReply()
                    SwipeAction.HIDE, SwipeAction.MARK_READ -> Unit
                }
            },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    // Opaque, so the swipe panel only shows where the row has moved away.
                    .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow)
                    // Comment options › "Tap to collapse" swaps the two: by default hold collapses, tap opens the bar.
                    .combinedClickable(
                        onClick = if (display.tapToCollapse) onToggle else onSelect,
                        onLongClick = if (display.tapToCollapse) onSelect else onToggle,
                    )
                    .rails(depth, continues, headerY)
                    .padding(start = contentStart(depth), end = 16.dp, top = 12.dp, bottom = 12.dp),
            ) {
                // Comment options › "Hide text when collapsed": the header alone, with an arrow to expand it.
                val folded = collapsed && (hiddenCount == 0 || display.collapseHidesText)
                CommentHeader(comment, avatarUrl, collapsed, hiddenCount, isNew, onExpand = if (folded && display.collapseHidesText) onToggle else null)
                // Collapsing a reply chain keeps the comment itself readable (Sync's default); a lone
                // comment folds to its header.
                if (!folded) {
                    // Translate (Comment options): the translation in place of the text, until "Show original".
                    val translator = LocalContainer.current.translator
                    val translation = translator.states[comment.fullname]
                    val shownHtml = (translation as? Translation.Done)?.takeIf { it.showing }?.html ?: comment.bodyHtml
                    val split = remember(shownHtml, comment.gifs, display.commentGifs) {
                        if (display.commentGifs) cachedGifBody(shownHtml, comment.gifs) else GifBody(shownHtml, emptyList())
                    }
                    val body = rememberRedditText(split.html, footnotes = display.linkCards)
                    if (body.text.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        RedditBodyText(body.text, CommentBody)
                    }
                    CommentGifs(
                        split.gifs,
                        onOpen = { i -> nav.push(ImageRoute(split.gifs.map { it.url }, start = i)) },
                        Modifier.padding(top = 8.dp),
                    )
                    LinkCards(body.links, Modifier.padding(top = 10.dp))
                    if (translation != null) TranslationLine(comment.fullname, translation) { translator.toggle(comment) }
                }
            }
        }
        if (selected) {
            CommentActionBar(
                comment = comment,
                depth = depth,
                continues = continues,
                onVote = onVote,
                onToggleSave = onToggleSave,
                onReply = onReply,
                onParent = onParent,
                onMore = onMore,
            )
        }
    }
}

/**
 * "avatar username [marks] [flair] 859 points • 4h", OP's name in a rounded tinted pill, "New" when posted since
 * the last visit, "+N" when folded.
 */
@Composable
private fun CommentHeader(
    comment: Comment,
    avatarUrl: String?,
    collapsed: Boolean,
    hiddenCount: Int,
    isNew: Boolean,
    /** Set when the comment is folded to this header: an expand arrow at its end. */
    onExpand: (() -> Unit)? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // OP's name sits on its orange pill, so it takes the pill's own content colour.
    val nameColor = when {
        // A moderator speaking as one is named in the moderator green, as on Reddit.
        comment.distinguished == "moderator" -> FadenColors.Moderator
        comment.isSubmitter -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
    }
    val scoreColor = when (comment.likes) {
        true -> FadenColors.Upvote
        false -> FadenColors.Downvote
        null -> muted
    }
    val opPill = MaterialTheme.colorScheme.tertiaryContainer
    val flairBackground = MaterialTheme.colorScheme.surfaceVariant
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val tag = LocalUserTags.current[comment.author.lowercase()]
    val tagStyle = userTagStyle(comment.author)
    val language = I18n.language
    // The age ("4h") is part of the text, so it is rebuilt when the shared clock moves on a minute.
    val minute = LocalMinuteClock.current.value
    val text = remember(comment, nameColor, muted, scoreColor, flairBackground, tag, tagStyle, language, minute) { buildAnnotatedString {
        withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.SemiBold)) { append(comment.author) }
        tag?.let {
            append(" ")
            withStyle(tagStyle) { append(" $it ") }
        }
        // Sync's marks: OP (a person speaking), the moderator shield, the pin. A thin space keeps the OP
        // pill off the first mark.
        if (comment.isSubmitter) {
            append("\u2009 ")
            appendInlineContent("op", "[OP]")
        }
        comment.distinguished?.takeIf { it == "moderator" || it == "admin" }?.let {
            append(" ")
            appendInlineContent(it, "[$it]")
        }
        if (comment.stickied) {
            append(" ")
            appendInlineContent("pin", t("[pinned]"))
        }
        if (comment.locked) {
            append(" ")
            appendInlineContent("lock", t("[locked]"))
        }
        comment.flair?.let {
            append(" ")
            withStyle(SpanStyle(background = flairBackground, color = muted)) { append(" $it ") }
        }
        append(" ")
        withStyle(SpanStyle(color = scoreColor)) {
            append(if (comment.scoreHidden) t("[score hidden]") else Format.points(comment.score, short = true))
        }
        withStyle(SpanStyle(color = muted)) {
            append(" • ${Format.timeAgo(comment.createdUtc)}")
            if (comment.edited) append("*")
        }
    } }
    // A span background can't round its corners, so the OP pill is drawn under the name.
    val pill = remember(comment.isSubmitter, comment.author, opPill) {
        Modifier.drawBehind {
            val result = layout ?: return@drawBehind
            if (!comment.isSubmitter || comment.author.isEmpty()) return@drawBehind
            val first = result.getBoundingBox(0)
            val last = result.getBoundingBox(comment.author.length - 1)
            val pad = 4.dp.toPx()
            drawRoundRect(
                opPill,
                topLeft = Offset(first.left - pad, first.top),
                size = Size(last.right - first.left + 2 * pad, first.height),
                cornerRadius = CornerRadius(6.dp.toPx()),
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        UserAvatar(comment.author, avatarUrl, 22.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            inlineContent = commentMarks(),
            onTextLayout = { layout = it },
            modifier = Modifier.weight(1f).then(pill),
        )
        // Beside the header line rather than in it, where long flair could cut it off.
        if (isNew) {
            Text(
                t("New"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (collapsed && hiddenCount > 0) {
            Text(
                "+$hiddenCount",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (onExpand != null) {
            Icon(
                Symbols.KeyboardArrowDown,
                t("Expand"),
                tint = muted,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onExpand)
                    .padding(2.dp)
                    .size(20.dp),
            )
        }
    }
}

/** Inline marks for comment headers: OP, the moderator or admin shield, the pin. */
@Composable
private fun commentMarks(): Map<String, InlineTextContent> {
    val accent = MaterialTheme.colorScheme.primary
    val op = MaterialTheme.colorScheme.tertiary
    val base = distinguishedMarks()
    val language = I18n.language
    return remember(base, accent, op, language) {
        base + mapOf(
            "op" to InlineTextContent(Placeholder(1.15.em, 1.15.em, PlaceholderVerticalAlign.TextCenter)) { Icon(AppIcons.Speaker, "OP", tint = op) },
            "pin" to InlineTextContent(Placeholder(1.15.em, 1.15.em, PlaceholderVerticalAlign.TextCenter)) { Icon(AppIcons.Pin, t("Pinned"), tint = accent) },
            "lock" to InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.TextCenter)) { Icon(Symbols.LockFilled, t("Locked"), tint = accent) },
        )
    }
}

/** Sync's long-press bar: upvote, downvote, save, profile, reply, go to parent, more. */
@Composable
private fun CommentActionBar(
    comment: Comment,
    depth: Int,
    continues: Int,
    onVote: (Int) -> Unit,
    onToggleSave: () -> Unit,
    onReply: () -> Unit,
    onParent: () -> Unit,
    onMore: () -> Unit,
) {
    val nav = LocalNavigator.current
    val normal = MaterialTheme.colorScheme.onSurface
    // The pill sits inset from where the comment's content starts, on the row's own panel colour, with the threads running past it.
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .rails(depth, continues)
            .padding(start = contentStart(depth), end = 12.dp, top = 2.dp, bottom = 8.dp),
    ) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarToggle(AppIcons.ArrowUp, t("Upvote"), comment.likes == true, FadenColors.Upvote, normal) { onVote(if (it) 1 else 0) }
        BarToggle(AppIcons.ArrowDown, t("Downvote"), comment.likes == false, FadenColors.Downvote, normal) { onVote(if (it) -1 else 0) }
        BarToggle(
            if (comment.saved) AppIcons.BookmarkFilled else AppIcons.Bookmark,
            if (comment.saved) t("Unsave") else t("Save"),
            comment.saved,
            FadenColors.Saved,
            normal,
        ) { onToggleSave() }
        BarButton(Symbols.Person, t("Profile"), normal) { if (comment.author != "[deleted]") nav.push(UserRoute(comment.author)) }
        BarButton(AppIcons.Reply, t("Reply"), normal, onReply)
        BarButton(Symbols.KeyboardArrowUp, t("Go to parent"), normal, onParent)
        BarButton(Symbols.MoreVert, t("Comment options"), normal, onMore)
    }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarButton(icon: ImageVector, description: String, tint: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.weight(1f).fillMaxSize(), colors = IconButtonDefaults.iconButtonColors(contentColor = tint)) {
        Icon(icon, description)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarToggle(
    icon: ImageVector,
    description: String,
    checked: Boolean,
    checkedColor: Color,
    color: Color,
    onCheckedChange: (Boolean) -> Unit,
) {
    StateToggle(checked, onCheckedChange, icon, description, checkedColor, color, Modifier.weight(1f).fillMaxSize())
}

@Composable
internal fun MoreRow(more: MoreComments, separated: Boolean, endsThread: Boolean, continues: Int, loading: Boolean, onClick: () -> Unit) {
    val depth = more.depth.coerceAtMost(MAX_DEPTH)
    val lineY = headerCentre(MaterialTheme.typography.bodyMedium.lineHeight, minHeight = 20.dp)
    // Part of its thread's panel like a comment row: rounded where it starts or ends the thread.
    val panel = separated || endsThread
    Column(if (panel) Modifier.background(MaterialTheme.colorScheme.background) else Modifier) {
        if (separated) Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (panel) Modifier.clip(threadPanelShape(top = separated, bottom = endsThread)) else Modifier)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .combinedClickable(onClick = onClick)
                .rails(depth, continues, lineY)
                .padding(start = contentStart(depth), end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (more.children.isEmpty()) t("Continue this thread") else t("View more ({0})", more.count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            if (loading) {
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }
    }
}

/** The thread panel's shape for one row: the theme's large corners at the [top] and/or [bottom], square elsewhere. */
@Composable
private fun threadPanelShape(top: Boolean, bottom: Boolean): Shape {
    val large = MaterialTheme.shapes.large
    val square = CornerSize(0.dp)
    return if (!top && !bottom) RectangleShape else large.copy(
        topStart = if (top) large.topStart else square,
        topEnd = if (top) large.topEnd else square,
        bottomEnd = if (bottom) large.bottomEnd else square,
        bottomStart = if (bottom) large.bottomStart else square,
    )
}

/** A colored initial: comment listings don't carry avatars, and fetching one per author is too costly. */
@Composable
private fun UserAvatar(name: String, url: String?, size: Dp) {
    val color = FadenColors.Depth[name.hashCode().absoluteValue % FadenColors.Depth.size]
    Avatar(
        url, name, size,
        kind = AvatarKind.User,
        letterStyle = MaterialTheme.typography.labelSmall,
        containerColor = color.copy(alpha = 0.35f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        replaceLetter = true,
    )
}

/** Under a translated comment or post: where it's up to, or which language it came from with a way back to the original. */
@Composable
internal fun TranslationLine(key: String, state: Translation, onToggle: () -> Unit) {
    val translator = LocalContainer.current.translator
    val style = MaterialTheme.typography.labelMedium
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.padding(top = 8.dp).heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Symbols.Translate, contentDescription = null, tint = muted, modifier = Modifier.size(16.dp))
        when (state) {
            is Translation.Working -> {
                val progress = state.progress
                Text(
                    if (progress == null) t("Translating...") else t("Downloading language... {0}%", (progress * 100).toInt().toString()),
                    style = style,
                    color = muted,
                )
                Text(
                    t("Cancel"),
                    style = style,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { translator.cancel(key) }.padding(4.dp),
                )
            }
            is Translation.Done -> {
                val language = TranslationModels.languageName(state.from)
                Text(
                    if (state.showing) t("Translated from {0}", language) else t("Original in {0}", language),
                    style = style,
                    color = muted,
                )
                Text(
                    if (state.showing) t("Show original") else t("Show translation"),
                    style = style,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onToggle() }.padding(4.dp),
                )
            }
        }
    }
}
