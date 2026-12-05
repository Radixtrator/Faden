package io.github.radixtrator.resync

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.radixtrator.resync.data.ApiConfig
import io.github.radixtrator.resync.data.Comment
import io.github.radixtrator.resync.data.CommentSort
import io.github.radixtrator.resync.data.CommentTree
import io.github.radixtrator.resync.data.DemoWrites
import io.github.radixtrator.resync.data.LinkFlair
import io.github.radixtrator.resync.data.MoreComments
import io.github.radixtrator.resync.data.NsfwMode
import io.github.radixtrator.resync.data.Parser
import io.github.radixtrator.resync.data.Wiki
import io.github.radixtrator.resync.ui.compose.insert
import io.github.radixtrator.resync.ui.compose.numberLines
import io.github.radixtrator.resync.data.WikiLink
import io.github.radixtrator.resync.data.PostLayout
import io.github.radixtrator.resync.data.ReportReason
import io.github.radixtrator.resync.data.SwipeAction
import io.github.radixtrator.resync.ui.common.armedStage
import io.github.radixtrator.resync.ui.common.firstParagraph
import io.github.radixtrator.resync.ui.common.footnoteLinks
import io.github.radixtrator.resync.ui.common.isImageLink
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import io.github.radixtrator.resync.data.PostMedia
import io.github.radixtrator.resync.data.ProfileItem
import io.github.radixtrator.resync.data.RedditClient
import io.github.radixtrator.resync.data.RedditException
import io.github.radixtrator.resync.data.Settings
import io.github.radixtrator.resync.data.Redgifs
import io.github.radixtrator.resync.data.RedgifsVideo
import io.github.radixtrator.resync.data.ThemeMode
import io.github.radixtrator.resync.data.ViewOptions
import io.github.radixtrator.resync.data.DashTracks
import io.github.radixtrator.resync.data.dashTracks
import io.github.radixtrator.resync.data.fileName
import io.github.radixtrator.resync.data.flairsOf
import io.github.radixtrator.resync.ui.common.Format
import io.github.radixtrator.resync.ui.common.RULE
import io.github.radixtrator.resync.ui.common.hasSpoiler
import io.github.radixtrator.resync.ui.common.redditMarkup
import io.github.radixtrator.resync.ui.compose.insertLink
import io.github.radixtrator.resync.ui.compose.prefixLines
import io.github.radixtrator.resync.ui.compose.wrap
import io.github.radixtrator.resync.ui.navigation.FeedRoute
import io.github.radixtrator.resync.ui.navigation.ImageRoute
import io.github.radixtrator.resync.ui.navigation.PostRoute
import io.github.radixtrator.resync.ui.navigation.RedditLinks
import io.github.radixtrator.resync.ui.navigation.UserRoute
import io.github.radixtrator.resync.ui.navigation.VideoRoute
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import io.github.radixtrator.resync.data.UserWhere
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Fixtures are the debug demo assets (synthetic, generated), so tests and demo mode can't drift apart.
private fun fixture(name: String) =
    RedditClient.JSON.parseToJsonElement(File("src/debug/assets/demo/$name").readText())

class ParserTest {

    @Test
    fun `listing maps every media kind`() {
        val listing = Parser.postListing(fixture("listing.json"))
        assertEquals("t3_dm0007", listing.after)
        val byId = listing.items.associateBy { it.id }

        assertIs<PostMedia.None>(byId.getValue("dm0001").media)
        assertTrue(byId.getValue("dm0001").stickied)

        val image = assertIs<PostMedia.Image>(byId.getValue("dm0002").media)
        assertEquals(1080, image.preview?.width, "picks the first resolution at least 1080 wide")

        val gallery = assertIs<PostMedia.Gallery>(byId.getValue("dm0003").media)
        assertEquals(3, gallery.images.size)
        assertEquals(1080, gallery.preview?.width)
        // Each picture keeps its narrower renditions, so feeds swiping through it load fitting sizes.
        assertEquals(listOf(640), gallery.images.first().smaller.map { it.width })
        assertEquals(listOf(640, 1080), gallery.images[1].smaller.map { it.width }, "a landscape picture wider than its renditions")

        assertIs<PostMedia.Link>(byId.getValue("dm0004").media)

        val video = assertIs<PostMedia.Video>(byId.getValue("dm0005").media)
        assertTrue(video.url.endsWith(".m3u8"))

        assertTrue(byId.getValue("dm0006").spoiler)
    }

    @Test
    fun `comment tree flattens depth first with more stubs`() {
        val page = Parser.comments(fixture("comments.json"))
        assertEquals("dm0007", page.post.id)
        val ids = page.comments.map { it.id to it.depth }
        assertEquals(
            listOf("ca1" to 0, "cb1" to 0, "cb2" to 1, "cb3" to 2, "cb4" to 3, "cb9" to 1, "cc1" to 0, "cd1" to 0, "ce1" to 0),
            ids,
        )
        val first = page.comments.first() as Comment
        assertEquals("moderator", first.distinguished)
        assertTrue((page.comments.first { it.id == "cc1" } as Comment).edited, "numeric edited timestamp counts as edited")
        assertTrue((page.comments.first { it.id == "cb4" } as Comment).isSubmitter)
        assertEquals(true, (page.comments.first { it.id == "cd1" } as Comment).likes)
        assertEquals(listOf("cb5", "cb6"), (page.comments.first { it.id == "cb9" } as MoreComments).children)
    }

    @Test
    fun `collapsing hides descendants and counts them`() {
        val all = Parser.comments(fixture("comments.json")).comments
        val visible = CommentTree.visible(all, collapsed = setOf("cb1"))
        assertEquals(listOf("ca1", "cb1", "cc1", "cd1", "ce1"), visible.map { it.node.id })
        assertEquals(3, visible.first { it.node.id == "cb1" }.hiddenCount, "cb2, cb3, cb4; the more stub isn't a comment")

        val nested = CommentTree.visible(all, collapsed = setOf("cb2"))
        assertEquals(2, nested.first { it.node.id == "cb2" }.hiddenCount)
        assertTrue(nested.any { it.node.id == "cb9" }, "sibling more stub at the collapsed comment's depth stays visible")
    }

    @Test
    fun `more rows load each comment's own page and splice in with fixed depths`() {
        val all = Parser.comments(fixture("comments.json")).comments
        val more = all.first { it.id == "cb9" } as MoreComments
        val page = Parser.comments(fixture("comment_cb5.json")).comments
        val cb5 = CommentTree.subtree(page, "cb5")
        assertEquals(listOf("cb5", "cb6"), cb5.map { it.id })
        assertTrue(CommentTree.subtree(page, "gone").isEmpty(), "a deleted comment is missing from its page")

        // The row lists cb6 too, but it came along as cb5's reply.
        val loaded = CommentTree.mergeThreads(listOf("cb5" to cb5, "cb6" to CommentTree.subtree(page, "cb6")), rest = emptyList())
        assertEquals(listOf("cb5", "cb6"), loaded.nodes.map { it.id })
        assertTrue(loaded.remaining.isEmpty())

        val spliced = CommentTree.splice(all, more, loaded.nodes, loaded.remaining)
        val after = spliced.map { it.id to it.depth }
        val at = after.indexOf("cb5" to 1)
        assertTrue(at > 0, "cb5 placed at depth 1: $after")
        assertEquals("cb6" to 2, after[at + 1])
        assertTrue(spliced.none { it is MoreComments && it.id == "cb9" })

        val partial = CommentTree.splice(all, more, loaded.nodes.take(1), remaining = listOf("x1"))
        val leftover = partial.filterIsInstance<MoreComments>().first { it.id == "cb9" }
        assertEquals(listOf("x1"), leftover.children)
    }

    @Test
    fun `merging more threads keeps failures and unloaded parents for later`() {
        fun c(id: String, parent: String, depth: Int = 0) = Comment(
            id = id, depth = depth, parentId = parent, fullname = "t1_$id", author = "a", body = "", bodyHtml = "",
            score = 1, scoreHidden = false, createdUtc = 0, edited = false, isSubmitter = false, distinguished = null,
            stickied = false, likes = null, flair = null,
        )
        val loaded = CommentTree.mergeThreads(
            listOf(
                // a's page leaves b and g on its own "more" row: they stay there, not on this one.
                "a" to listOf(c("a", "t3_p"), MoreComments("m1", 1, "t1_a", 2, listOf("b", "g"))),
                "b" to listOf(c("b", "t1_a")),
                "f" to null,
                // d's parent e hasn't loaded yet, so d waits until after it.
                "d" to listOf(c("d", "t1_e")),
            ),
            rest = listOf("e", "g"),
        )
        assertEquals(listOf("a", "m1"), loaded.nodes.map { it.id })
        assertEquals(listOf("f", "e", "d"), loaded.remaining)
    }

    @Test
    fun `client id accepts the email line`() {
        assertEquals("AbC_def-12345", ApiConfig.parseClientId("App ID: AbC_def-12345"))
        assertEquals("AbC_def-12345", ApiConfig.parseClientId("  AbC_def-12345 \n"))
        assertNull(ApiConfig.parseClientId("short"))
        assertNull(ApiConfig.parseClientId("has spaces? no!"))
    }

    @Test
    fun `reddit links route in app`() {
        assertEquals(PostRoute("abc123"), RedditLinks.route("https://www.reddit.com/r/Android/comments/abc123/some_title/"))
        assertEquals(PostRoute("abc123"), RedditLinks.route("https://old.reddit.com/comments/abc123"))
        assertEquals(PostRoute("abc123"), RedditLinks.route("https://redd.it/abc123"))
        assertEquals(FeedRoute("productivity"), RedditLinks.route("https://www.reddit.com/r/productivity"))
        assertEquals(FeedRoute("pics+aww"), RedditLinks.route("https://reddit.com/r/pics+aww/"))
        assertEquals(UserRoute("someone"), RedditLinks.route("https://www.reddit.com/user/someone"))
        assertEquals(UserRoute("some-one"), RedditLinks.route("https://reddit.com/u/some-one/"))
        assertEquals(
            PostRoute("abc123", "def456", context = 3),
            RedditLinks.route("https://www.reddit.com/r/Android/comments/abc123/title/def456/?context=3"),
        )
        assertEquals(ImageRoute(listOf("https://i.redd.it/x1.jpg")), RedditLinks.route("https://i.redd.it/x1.jpg"))
        assertEquals(VideoRoute("https://v.redd.it/abc/HLSPlaylist.m3u8"), RedditLinks.route("https://v.redd.it/abc"))
        assertEquals(VideoRoute("https://i.imgur.com/abc.mp4", loop = true), RedditLinks.route("https://i.imgur.com/abc.gifv"))
        assertNull(RedditLinks.route("https://example.com/r/foo"))
        assertNull(RedditLinks.route("https://example.com/article"))
    }

    @Test
    fun `web links from other apps route in app`() {
        assertEquals(PostRoute("abc123"), RedditLinks.route("https://www.reddit.com/gallery/abc123"))
        assertEquals(PostRoute("abc123"), RedditLinks.route("https://redd.it/abc123?utm_source=share"))
        assertEquals(FeedRoute("pics"), RedditLinks.route("https://www.reddit.com/r/pics/top/?t=week"))
        assertEquals(FeedRoute(), RedditLinks.route("https://www.reddit.com/"))
        assertEquals(UserRoute("someone", UserWhere.SUBMITTED), RedditLinks.route("https://www.reddit.com/user/someone/submitted/"))
        // Your own saved items aren't someone else's to open; the browser gets that page.
        assertNull(RedditLinks.route("https://www.reddit.com/user/someone/saved"))
        assertNull(RedditLinks.route("https://www.reddit.com/r/pics/wiki/index"))

        assertTrue(RedditLinks.isShareLink("https://www.reddit.com/r/pics/s/AbC123xyz"))
        assertTrue(RedditLinks.isShareLink("https://reddit.com/u/some-one/s/AbC123/"))
        assertFalse(RedditLinks.isShareLink("https://www.reddit.com/r/pics/comments/abc123/"))
        assertNull(RedditLinks.route("https://www.reddit.com/r/pics/s/AbC123xyz"))

        assertTrue(RedditLinks.isRedditPage("https://old.reddit.com/r/pics/wiki"))
        assertTrue(RedditLinks.isRedditPage("https://redd.it/abc"))
        assertFalse(RedditLinks.isRedditPage("https://notreddit.com/r/pics"))
        assertFalse(RedditLinks.isRedditPage("https://example.com/?u=https://reddit.com"))
    }

    @Test
    fun `redgifs links play in app`() {
        assertEquals("cleverhappydog", Redgifs.id("https://www.redgifs.com/watch/CleverHappyDog"))
        assertEquals("cleverhappydog", Redgifs.id("https://v3.redgifs.com/watch/cleverhappydog?utm=x"))
        assertEquals("cleverhappydog", Redgifs.id("https://redgifs.com/ifr/cleverhappydog"))
        assertNull(Redgifs.id("https://www.redgifs.com/users/someone"))
        assertNull(Redgifs.id("https://example.com/watch/abc"))
        assertEquals(
            VideoRoute("https://www.redgifs.com/watch/CleverHappyDog", loop = true),
            RedditLinks.route("https://www.redgifs.com/watch/CleverHappyDog"),
        )
        val media = Parser.post(
            RedditClient.JSON.parseToJsonElement(
                """{"id":"rg1","title":"t","url":"https://www.redgifs.com/watch/cleverhappydog","domain":"redgifs.com",
                "post_hint":"rich:video","preview":{"images":[{"source":{"url":"https://i.redd.it/p.jpg","width":640,"height":480},
                "resolutions":[]}],"reddit_video_preview":{"fallback_url":"https://v.redd.it/x/DASH_480.mp4","is_gif":true}}}""",
            ).jsonObject,
        ).media
        val video = assertIs<PostMedia.Video>(media)
        assertEquals("https://www.redgifs.com/watch/cleverhappydog", video.url)
        assertEquals("https://v.redd.it/x/DASH_480.mp4", video.fallback)
        assertTrue(video.loop)
    }

    @Test
    fun `redgifs api response gives sd and hd files`() {
        fun parse(json: String) = Redgifs.parseGif(RedditClient.JSON.parseToJsonElement(json).jsonObject)
        assertEquals(
            RedgifsVideo("https://media.redgifs.com/A-mobile.mp4", "https://media.redgifs.com/A.mp4", hasAudio = true),
            parse("""{"gif":{"id":"a","hasAudio":true,"urls":{"sd":"https://media.redgifs.com/A-mobile.mp4","hd":"https://media.redgifs.com/A.mp4"}}}"""),
        )
        assertEquals(
            RedgifsVideo("https://media.redgifs.com/B.mp4", "https://media.redgifs.com/B.mp4", hasAudio = false),
            parse("""{"gif":{"urls":{"hd":"https://media.redgifs.com/B.mp4"}}}"""),
        )
        assertNull(parse("""{"gif":{"urls":{}}}"""))
        assertNull(parse("""{"error":{"code":"NotFound"}}"""))
    }

    @Test
    fun `gif-like media loops, real video doesn't`() {
        val byId = Parser.postListing(fixture("listing.json")).items.associateBy { it.id }
        assertEquals(false, assertIs<PostMedia.Video>(byId.getValue("dm0005").media).loop)
        assertTrue(assertIs<PostMedia.Image>(byId.getValue("dm0008").media).isGif)
    }

    @Test
    fun `inbox parses replies and messages with thread context`() {
        val inbox = Parser.inbox(fixture("inbox.json")).items
        assertEquals(3, inbox.size)
        val reply = inbox[0]
        assertTrue(reply.isComment && reply.isNew)
        assertEquals("dm0007", reply.postId)
        assertEquals("cb4", reply.commentId)
        val message = inbox[1]
        assertTrue(!message.isComment)
        assertEquals("t4_m1", message.fullname)
        assertNull(message.postId)
    }

    @Test
    fun `profile, about and community search parse`() {
        val user = Parser.user(fixture("user_about.json"))
        assertEquals("early_bird", user.name)
        assertEquals(48211, user.commentKarma)

        val items = Parser.profileListing(fixture("user_overview.json")).items
        assertEquals(listOf("t1_ub1", "t3_dm0002", "t1_ub2"), items.map { it.fullname })
        val comment = assertIs<ProfileItem.CommentItem>(items[0]).comment
        assertEquals("dm0007", comment.postId)
        assertIs<ProfileItem.PostItem>(items[1])

        val about = Parser.subreddit(fixture("subreddit_about.json").jsonObject.getValue("data").jsonObject)
        assertEquals("Android", about.name)
        assertTrue(about.isSubscribed)
        assertTrue(about.iconUrl!!.startsWith("https://"))

        assertEquals(3, Parser.subredditListing(fixture("subreddit_search.json")).items.size)
        assertEquals(2, Parser.me(fixture("me.json")).inboxCount)
    }

    @Test
    fun `blank icons fall back and richtext flair drops emoji`() {
        // Shapes seen on the live API: unset icons are "", richtext flair spells emoji as :name:.
        val sub = RedditClient.JSON.parseToJsonElement(
            """{"display_name":"Android","community_icon":"","icon_img":"https://b.thumbs.redditmedia.com/a.png"}""",
        ).jsonObject
        assertEquals("https://b.thumbs.redditmedia.com/a.png", Parser.subreddit(sub).iconUrl)

        val post = RedditClient.JSON.parseToJsonElement(
            """{"id":"p1","title":"t","link_flair_text":":edit: Impression/Review",
               "link_flair_richtext":[{"e":"emoji","a":":edit:","u":"https://emoji.redditmedia.com/e.png"},
                                      {"e":"text","t":" Impression/Review"}]}""",
        ).jsonObject
        assertEquals("Impression/Review", Parser.post(post).flair)
    }

    @Test
    fun `flair colors, locks and author flair parse`() {
        val colored = Parser.post(
            RedditClient.JSON.parseToJsonElement(
                """{"id":"p2","title":"t","link_flair_text":"OC","link_flair_background_color":"#0dd3bb",
                   "link_flair_text_color":"light","locked":true,"author_flair_text":"SeraBeeves"}""",
            ).jsonObject,
        )
        assertEquals(0xFF0DD3BB.toInt(), colored.flairColor)
        assertTrue(colored.locked)
        assertEquals("SeraBeeves", colored.authorFlair)

        // Unset colors come through as "" (or "transparent"), which means a neutral chip.
        val plain = Parser.post(
            RedditClient.JSON.parseToJsonElement("""{"id":"p3","title":"t","link_flair_background_color":""}""").jsonObject,
        )
        assertEquals(null, plain.flairColor)
        assertTrue(!plain.locked)
    }

    @Test
    fun `moderator posts and edit times parse`() {
        fun post(json: String) = Parser.post(RedditClient.JSON.parseToJsonElement(json).jsonObject)
        val modPost = post("""{"id":"p4","title":"t","distinguished":"moderator","edited":1730000000.0}""")
        assertEquals("moderator", modPost.distinguished)
        assertEquals(1730000000L, modPost.editedUtc)
        val plain = post("""{"id":"p5","title":"t","distinguished":null,"edited":false}""")
        assertEquals(null, plain.distinguished)
        assertEquals(null, plain.editedUtc)
    }

    @Test
    fun `link flairs parse, dropping blank and repeated ones`() {
        val flairs = Parser.linkFlairs(
            RedditClient.JSON.parseToJsonElement(
                """[{"text":"OC","background_color":"#0dd3bb"},{"text":"  ","background_color":""},
                   {"text":"Politics","background_color":""},{"text":"OC","background_color":"#000000"}]""",
            ),
        )
        assertEquals(listOf(LinkFlair("OC", 0xFF0DD3BB.toInt()), LinkFlair("Politics", null)), flairs)

        // When Reddit won't list them, they come from posts, most used first.
        fun post(id: String, flair: String?) = Parser.post(
            RedditClient.JSON.parseToJsonElement("""{"id":"$id","title":"t","link_flair_text":${flair?.let { "\"$it\"" } ?: "null"}}""").jsonObject,
        )
        val used = flairsOf(listOf(post("1", "Art"), post("2", "OC"), post("3", null), post("4", "OC")))
        assertEquals(listOf("OC", "Art"), used.map { it.text })
    }

    @Test
    fun `community rules and moderators parse`() {
        val rules = Parser.rules(
            RedditClient.JSON.parseToJsonElement(
                """{"rules":[{"short_name":"No screenshots","description_html":"<div class=\"md\"><p>Or AI images.</p></div>"},
                   {"short_name":"Be civil","description_html":""},{"short_name":" "}]}""",
            ),
        )
        assertEquals(listOf("No screenshots", "Be civil"), rules.map { it.name })
        assertEquals(null, rules[1].descriptionHtml)
        val mods = Parser.moderators(
            RedditClient.JSON.parseToJsonElement("""{"kind":"UserList","data":{"children":[{"name":"spez"},{"name":"tragopanic"}]}}"""),
        )
        assertEquals(listOf("spez", "tragopanic"), mods)
    }

    @Test
    fun `profile pictures parse, skipping NSFW ones`() {
        val avatars = Parser.avatars(
            RedditClient.JSON.parseToJsonElement(
                """{"t2_a":{"name":"alice","profile_img":"https://styles.redditmedia.com/a.png","profile_over_18":false},
                   "t2_b":{"name":"bob","profile_img":"https://styles.redditmedia.com/b.png","profile_over_18":true},
                   "t2_c":{"name":"carol","profile_img":""}}""",
            ),
        )
        assertEquals(mapOf("t2_a" to "https://styles.redditmedia.com/a.png"), avatars)
    }

    @Test
    fun `report reasons follow the rule kinds, then Reddit's rules`() {
        val json = RedditClient.JSON.parseToJsonElement(
            """{"rules":[{"kind":"link","short_name":"No screenshots","violation_reason":"Screenshot"},
                {"kind":"comment","short_name":"Be civil"},{"kind":"all","short_name":"No spam","violation_reason":"Spam"}],
               "site_rules":["Spam","Personal information"]}""",
        )
        assertEquals(
            listOf(ReportReason("Be civil", false), ReportReason("Spam", false), ReportReason("Personal information", true)),
            Parser.reportReasons(json, comment = true),
        )
        assertEquals(listOf("Screenshot", "Spam", "Personal information"), Parser.reportReasons(json, comment = false).map { it.text })
    }

    @Test
    fun `trophies and profile banners parse`() {
        val trophies = Parser.trophies(
            RedditClient.JSON.parseToJsonElement(
                """{"kind":"TrophyList","data":{"trophies":[
                   {"kind":"t6","data":{"name":"14-Year Club","icon_70":"https://www.redditstatic.com/awards2/14_year_club-70.png","description":null}},
                   {"kind":"t6","data":{"name":"Verified Email","icon_40":"https://www.redditstatic.com/awards2/verified_email-40.png"}}]}}""",
            ),
        )
        assertEquals(listOf("14-Year Club", "Verified Email"), trophies.map { it.name })
        assertEquals("https://www.redditstatic.com/awards2/verified_email-40.png", trophies[1].iconUrl)
        val user = Parser.user(
            RedditClient.JSON.parseToJsonElement(
                """{"data":{"name":"exampleuser","link_karma":1,"comment_karma":2,"subreddit":{"banner_img":"https://styles.redditmedia.com/b.png","public_description":""}}}""",
            ),
        )
        assertEquals("https://styles.redditmedia.com/b.png", user.bannerUrl)
        assertEquals(null, user.description)
    }

    @Test
    fun `api errors surface as exceptions and posted comments parse`() {
        val error = RedditClient.JSON.parseToJsonElement(
            """{"json":{"errors":[["SUBREDDIT_NOEXIST","that community doesn't exist","sr"]]}}""",
        )
        val e = assertFailsWith<RedditException> { Parser.submittedId(error) }
        assertEquals("That community doesn't exist", e.message)

        val reply = Parser.postedComment(DemoWrites.respond("/api/comment", mapOf("thing_id" to "t1_cb1", "text" to "Hi <there>")))
        assertEquals("t1_cb1", reply?.parentId)
        assertEquals("Hi <there>", reply?.body)
        assertTrue(reply!!.bodyHtml.contains("&lt;there&gt;"))
        assertEquals("dm0007", Parser.submittedId(DemoWrites.respond("/api/submit", emptyMap())))
    }

    @Test
    fun `markdown helpers wrap and prefix`() {
        val selected = TextFieldValue("say hello now", TextRange(4, 9))
        assertEquals("say **hello** now", selected.wrap("**").text)
        assertEquals(TextRange(6, 11), selected.wrap("**").selection)

        val cursor = TextFieldValue("ab", TextRange(1))
        assertEquals("a>!!<b", cursor.wrap(">!", "!<").text)
        assertEquals(TextRange(3), cursor.wrap(">!", "!<").selection)

        val lines = TextFieldValue("one\ntwo\nthree", TextRange(5, 10))
        assertEquals("one\n> two\n> three", lines.prefixLines("> ").text)

        val link = TextFieldValue("see docs", TextRange(4, 8)).insertLink()
        assertEquals("see [docs](https://)", link.text)
        assertEquals("https://", link.text.substring(link.selection.start, link.selection.end))
    }

    @Test
    fun `spoilers are detected and settings round-trip`() {
        assertTrue(hasSpoiler("""<p>It was <span class="md-spoiler-text">the butler</span>.</p>"""))
        assertTrue(!hasSpoiler("<p>No secrets here</p>"))

        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val custom = Settings(
            theme = ThemeMode.BLACK,
            layout = PostLayout.COMPACT,
            nsfw = NsfwMode.HIDE,
            commentSort = CommentSort.NEW,
            feedLayouts = mapOf("" to PostLayout.SLIDES, "pics" to PostLayout.SMALL_CARDS),
        )
        val text = json.encodeToString(Settings.serializer(), custom)
        assertEquals(custom, json.decodeFromString(Settings.serializer(), text))
        // Each feed keeps its own view; others fall back to the global layout.
        assertEquals(PostLayout.SLIDES, custom.layoutFor(null))
        assertEquals(PostLayout.SMALL_CARDS, custom.layoutFor("Pics"))
        assertEquals(PostLayout.COMPACT, custom.layoutFor("aww"))

        // Swipe stages round-trip, and a damaged list falls back to Sync's defaults.
        val swipes = Settings(postSwipeActions = listOf(SwipeAction.SAVE, SwipeAction.SHARE, SwipeAction.MARK_READ))
        assertEquals(swipes, json.decodeFromString(Settings.serializer(), json.encodeToString(Settings.serializer(), swipes)))
        assertEquals(listOf(SwipeAction.SAVE, SwipeAction.SHARE, SwipeAction.MARK_READ), swipes.postSwipeStages)
        assertEquals(Settings.DEFAULT_COMMENT_SWIPES, Settings(commentSwipeActions = listOf(SwipeAction.HIDE)).commentSwipeStages)
        // Customize view options round-trip per layout; untouched layouts get the defaults.
        val views = Settings(viewOptions = mapOf(PostLayout.LIST to ViewOptions(thumbnails = false, singleLineTitle = true)))
        assertEquals(views, json.decodeFromString(Settings.serializer(), json.encodeToString(Settings.serializer(), views)))
        assertEquals(false, views.viewOptionsFor(PostLayout.LIST).thumbnails)
        assertEquals(ViewOptions(), views.viewOptionsFor(PostLayout.COMPACT))

        // Old or partial blobs load with defaults for anything missing.
        assertEquals(Settings(theme = ThemeMode.DARK), json.decodeFromString(Settings.serializer(), """{"theme":"DARK","removedField":1}"""))
    }

    @Test
    fun `off-reddit links get footnotes and cards`() {
        val text = buildAnnotatedString {
            append("See ")
            withLink(LinkAnnotation.Url("https://i.imgur.com/a.jpg")) { append("this") }
            append(" by ")
            withLink(LinkAnnotation.Url("https://www.reddit.com/u/someone")) { append("u/someone") }
            append(" and ")
            withLink(LinkAnnotation.Url("https://example.com/page")) { append("that") }
            append(", again ")
            withLink(LinkAnnotation.Url("https://i.imgur.com/a.jpg")) { append("this") }
        }
        val result = footnoteLinks(text)
        // Reddit's own links stay plain; a repeated URL keeps its first number.
        assertEquals(listOf("https://i.imgur.com/a.jpg", "https://example.com/page"), result.links)
        assertEquals("See this¹ by u/someone and that², again this¹", result.text.text)
        assertTrue(isImageLink("https://i.imgur.com/a.jpg"))
        assertTrue(isImageLink("https://preview.redd.it/x.jpeg?width=627&format=pjpg"))
        assertTrue(!isImageLink("https://example.com/page"))
    }

    @Test
    fun `selftext previews stop after the first paragraph`() {
        assertEquals("And the winners are...\n…", firstParagraph("And the winners are...\n\ndrumroll\n\n☆ Night Sky"))
        assertEquals("Just one line", firstParagraph("  Just one line \n\n"))
        assertEquals(null, firstParagraph(" \n "))
    }

    @Test
    fun `rules become their own paragraph between blank lines`() {
        val html = "<div class=\"md\"><p>Thanks!</p>\n\n<hr/>\n\n<p><a href=\"/r/pics\">r/pics</a></p>\n</div>"
        assertEquals(
            "<div class=\"md\"><p>Thanks!</p><br><p>$RULE</p><br><p><a href=\"https://www.reddit.com/r/pics\">r/pics</a></p>\n</div>",
            redditMarkup(html, revealSpoilers = true),
        )
        assertEquals("<h2 id=\"wiki_a\">Rules</h2><br><p>Be nice</p>", redditMarkup("<h2 id=\"wiki_a\">Rules</h2>\n\n<p>Be nice</p>", revealSpoilers = true))
        assertEquals(
            "<p>Rules:</p><br><p>1. No screenshots<br>2. Be civil<br>• quoted<br>• twice</p><br><p>3. Last</p>",
            redditMarkup(
                "<p>Rules:</p>\n<ol>\n<li><p>No screenshots</p></li>\n<li>Be civil\n<ul>\n<li>quoted</li>\n<li>twice</li>\n</ul></li>\n</ol>\n<ol start=\"3\">\n<li>Last</li>\n</ol>",
                revealSpoilers = true,
            ),
        )
        assertEquals(
            "<p>a</p><br><p>$RULE</p><p>$RULE</p><p>$RULE</p><br><p>b</p>",
            redditMarkup("<p>a</p>\n<hr/>\n<hr/>\n<hr/>\n<p>b</p>", revealSpoilers = true),
        )
    }

    @Test
    fun `downloads pick the best DASH video and audio`() {
        val mpd = """
            <MPD><Period>
            <AdaptationSet contentType="video" mimeType="video/mp4">
              <Representation id="1" bandwidth="1200000" width="640" height="360"><BaseURL>DASH_360.mp4</BaseURL></Representation>
              <Representation id="2" bandwidth="4800000" width="1280" height="720"><BaseURL>DASH_720.mp4</BaseURL></Representation>
              <Representation id="3" bandwidth="2400000" width="854" height="480"><BaseURL>DASH_480.mp4</BaseURL></Representation>
            </AdaptationSet>
            <AdaptationSet contentType="audio" mimeType="audio/mp4">
              <Representation id="4" bandwidth="64000"><BaseURL>DASH_AUDIO_64.mp4</BaseURL></Representation>
              <Representation id="5" bandwidth="128000"><BaseURL>DASH_AUDIO_128.mp4</BaseURL></Representation>
            </AdaptationSet>
            </Period></MPD>
        """.trimIndent()
        assertEquals(DashTracks("DASH_720.mp4", "DASH_AUDIO_128.mp4"), dashTracks(mpd))
        val silent = mpd.substringBefore("<AdaptationSet contentType=\"audio\"") + "</Period></MPD>"
        assertEquals(DashTracks("DASH_720.mp4", null), dashTracks(silent))
        assertEquals(null, dashTracks("<MPD></MPD>"))
    }

    @Test
    fun `downloaded files keep their name and get an extension`() {
        assertEquals("yhqizfdsiozh1.jpeg", fileName("https://i.redd.it/yhqizfdsiozh1.jpeg", "image/jpeg"))
        assertEquals("abc.png", fileName("https://preview.redd.it/abc.png?width=640&s=x", "image/png"))
        assertEquals("photo.webp", fileName("https://example.com/photo", "image/webp"))
        assertEquals("clip.mp4", fileName("https://example.com/clip/", "video/mp4"))
    }

    @Test
    fun `swipe stages arm at Sync's distances`() {
        val thresholds = listOf(72f, 144f, 216f)
        assertEquals(-1, armedStage(60f, thresholds, 3))
        assertEquals(0, armedStage(80f, thresholds, 3))
        assertEquals(1, armedStage(155f, thresholds, 3))
        assertEquals(2, armedStage(400f, thresholds, 3))
        // With a stage dropped (no Hide on this list), the second is as far as it goes.
        assertEquals(1, armedStage(400f, thresholds, 2))
    }

    @Test
    fun `counts and ages format compactly`() {
        assertEquals("999", Format.count(999))
        assertEquals("1.2k", Format.count(1234))
        assertEquals("5k", Format.count(5021))
        assertEquals("123k", Format.count(123_456))
        assertEquals("1.5m", Format.count(1_500_000))
        assertEquals("33.6M", Format.members(33_600_000))
        assertEquals("just now", Format.timeAgo(1000, 1030))
        assertEquals("5h", Format.timeAgo(0, 5 * 3600 + 59))
        assertEquals("2y", Format.timeAgo(0, 2L * 365 * 86_400))
    }
}

class RelativeLinkTest {
    @org.junit.Test
    fun `relative links spell out their target unless the text is the path`() {
        org.junit.Assert.assertEquals(
            "<a href=\"https://www.reddit.com/wiki/\">the wiki</a> (/wiki/)",
            redditMarkup("<a href=\"/wiki/\">the wiki</a>", revealSpoilers = true),
        )
        org.junit.Assert.assertEquals(
            "<a href=\"https://www.reddit.com/r/pics\">/r/pics</a>",
            redditMarkup("<a href=\"/r/pics\">/r/pics</a>", revealSpoilers = true),
        )
    }
}

class WikiTest {
    @org.junit.Test
    fun `parses wiki links`() {
        org.junit.Assert.assertEquals(WikiLink("pics", "index"), Wiki.parseLink("https://www.reddit.com/r/pics/wiki/"))
        org.junit.Assert.assertEquals(WikiLink("pics", "rules/faq"), Wiki.parseLink("https://www.reddit.com/r/pics/wiki/Rules/FAQ?x=1"))
        org.junit.Assert.assertNull(Wiki.parseLink("https://www.reddit.com/r/pics/comments/abc"))
    }

    @org.junit.Test
    fun `lists headings`() {
        val h = Wiki.headings("<h1>One</h1><p>x</p><h2 id=\"a\">Two <b>&amp;</b> more</h2>")
        org.junit.Assert.assertEquals(listOf(Wiki.Heading(1, "One"), Wiki.Heading(2, "Two & more")), h)
    }
}

class SearchPathTest {
    @org.junit.Test
    fun `custom feed search paths`() {
        org.junit.Assert.assertEquals("/user/bob/m/news/search", io.github.radixtrator.resync.data.multiSearchPath("bob/news"))
        org.junit.Assert.assertEquals("/user/bob/m/news/search", io.github.radixtrator.resync.data.multiSearchPath("/u/bob/m/news/"))
    }

    @org.junit.Test
    fun `custom feed url names and models`() {
        val name: (String) -> String = { io.github.radixtrator.resync.data.multiName(it) }
        org.junit.Assert.assertEquals("My_cool_feed", name("  My cool feed! "))
        org.junit.Assert.assertEquals("tech_news", name("__tech & news__"))
        org.junit.Assert.assertEquals("ab_feed", name("ab"))
        org.junit.Assert.assertEquals("feed", name("!!!"))
        org.junit.Assert.assertEquals(50, name("x".repeat(80)).length)
        val model = io.github.radixtrator.resync.data.multiModel("Say \"hi\"", emptyList(), "private")
        org.junit.Assert.assertEquals("""{"display_name":"Say \"hi\"","subreddits":[],"visibility":"private"}""", model)
        org.junit.Assert.assertEquals("""{"display_name":"New"}""", io.github.radixtrator.resync.data.multiModel(displayName = "New"))
        org.junit.Assert.assertEquals(
            """{"subreddits":[{"name":"pics"},{"name":"gifs"}]}""",
            io.github.radixtrator.resync.data.multiModel(subreddits = listOf("pics", "gifs")),
        )
    }

    @org.junit.Test
    fun `parses mod mail conversations in conversationIds order`() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """
            {"conversations":{
              "abc":{"id":"abc","subject":"Ban appeal","lastUpdated":"2024-01-02T03:04:05.123456+00:00","isHighlighted":true,
                     "numMessages":3,"state":1,"lastUnread":"2024-01-02T03:04:05.123456+00:00",
                     "authors":[{"name":"alice"},{"name":"modbob","isMod":true},{"name":"alice"}],
                     "owner":{"displayName":"pics","type":"subreddit"}},
              "xyz":{"id":"xyz","subject":"Hi","lastUpdated":null,"isHighlighted":false,"numMessages":1,"state":2,
                     "lastUnread":null,"authors":[],"owner":{"displayName":"gifs"}}
            },
            "conversationIds":["xyz","abc"],
            "messages":{}}
            """,
        )
        val list = Parser.modMailConversations(json)
        org.junit.Assert.assertEquals(listOf("xyz", "abc"), list.map { it.id })
        val appeal = list[1]
        org.junit.Assert.assertEquals("Ban appeal", appeal.subject)
        org.junit.Assert.assertEquals("pics", appeal.community)
        org.junit.Assert.assertEquals(listOf("alice", "modbob"), appeal.participants)
        org.junit.Assert.assertEquals(1704164645L, appeal.lastUpdatedUtc)
        org.junit.Assert.assertEquals(3, appeal.numMessages)
        org.junit.Assert.assertTrue(appeal.highlighted)
        org.junit.Assert.assertTrue(appeal.unread)
        org.junit.Assert.assertFalse(appeal.archived)
        val hi = list[0]
        org.junit.Assert.assertEquals(0L, hi.lastUpdatedUtc)
        org.junit.Assert.assertFalse(hi.unread)
        org.junit.Assert.assertTrue(hi.archived)
        // Demo data and other listings read as empty rather than failing.
        org.junit.Assert.assertTrue(Parser.modMailConversations(kotlinx.serialization.json.Json.parseToJsonElement("""{"kind":"Listing"}""")).isEmpty())
    }

    @org.junit.Test
    fun `parses a mod mail conversation with messages in objIds order`() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """
            {"conversation":{"id":"abc","subject":"Ban appeal","owner":{"displayName":"pics"},"authors":[{"name":"alice"}],
                             "numMessages":2,"state":0,"lastUpdated":"2024-01-02T03:04:05+00:00",
                             "objIds":[{"id":"m1","key":"messages"},{"id":"a1","key":"modActions"},{"id":"m2","key":"messages"}]},
             "messages":{
               "m2":{"id":"m2","body":"<div class=\"md\"><p>No.</p></div>","bodyMarkdown":"No.","date":"2024-01-02T03:04:05+00:00",
                     "isInternal":true,"author":{"name":"modbob","isMod":true,"isHidden":true}},
               "m1":{"id":"m1","body":"<div class=\"md\"><p>Please unban me</p></div>","bodyMarkdown":"Please unban me",
                     "date":"2024-01-01T00:00:00+00:00","isInternal":false,"author":{"name":"alice","isMod":false}}
             }}
            """,
        )
        val thread = Parser.modMailThread(json)
        org.junit.Assert.assertEquals("abc", thread.conversation.id)
        org.junit.Assert.assertEquals("pics", thread.conversation.community)
        org.junit.Assert.assertEquals(listOf("m1", "m2"), thread.messages.map { it.id })
        val first = thread.messages[0]
        org.junit.Assert.assertEquals("alice", first.author)
        org.junit.Assert.assertEquals(1704067200L, first.dateUtc)
        org.junit.Assert.assertTrue(first.bodyHtml.contains("Please unban me"))
        org.junit.Assert.assertFalse(first.authorIsMod)
        val second = thread.messages[1]
        org.junit.Assert.assertTrue(second.authorIsMod)
        org.junit.Assert.assertTrue(second.authorHidden)
        org.junit.Assert.assertTrue(second.internal)
        org.junit.Assert.assertEquals("No.", second.bodyMarkdown)
        assertFailsWith<RedditException> { Parser.modMailThread(kotlinx.serialization.json.Json.parseToJsonElement("""{"messages":{}}""")) }
    }
}

class MarkdownToolsTest {
    @org.junit.Test
    fun `numbers lines and inserts snippets`() {
        val v = TextFieldValue("a\nb", TextRange(0, 3))
        org.junit.Assert.assertEquals("1. a\n2. b", v.numberLines().text)
        org.junit.Assert.assertEquals("a🔥", TextFieldValue("a", TextRange(1)).insert("🔥").text)
    }
}
