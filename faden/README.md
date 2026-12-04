# Faden

A from-scratch Reddit client for Android, modeled on the behavior and feel of Sync for Reddit
(discontinued June 2023). No Sync code or assets are used; Sync was only a reference for how it behaved.

Kotlin, Jetpack Compose (Material 3), Navigation 3, OkHttp, Coil 3, kotlinx.serialization.

## Install and updates

Install with [Obtainium](https://github.com/ImranR98/Obtainium) to get notified of new versions:
[add Faden to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Radixtrator/Faden),
or in Obtainium tap **Add app** and paste `https://github.com/Radixtrator/Faden`. Obtainium checks this repo's
GitHub releases and offers each new APK as an update. The APK is also attached to every
[release](https://github.com/Radixtrator/Faden/releases) for installing by hand.

## Reddit API access

On October 31, 2026, Reddit cut off every API app that isn't registered on its official Developer Platform.
Personal apps no longer work and new ones can't be created. RedReader's client ID is still supported, so Faden asks
for it on first launch, following Boost for Reddit's
[API setup guide](https://github.com/rubenmayayo/boost-for-reddit/blob/main/REDDIT_API_SETUP.md) (also linked from
the Setup screen):

- **Client ID**: the `App ID: ...` line Reddit emails you after you authorize RedReader once (paste the whole line).
- **Redirect URI**: defaults to `redreader://rr_oauth_redir`. It must match the app the ID belongs to.
- **User agent**: defaults to `org.quantumbadger.redreader/1.25.1`.

The redirect URI defaults to RedReader's because it has to match RedReader's client ID, which is what most people
enter, and the user agent defaults to RedReader's as well. Reddit's API rules ask apps not to fake their user agent,
so Reddit could block this setup at any time. All three values can be changed under Settings › Everything else ›
Reddit API.

Logged out, Faden uses app-only tokens (`installed_client` grant). Logging in uses Reddit's OAuth
page in a WebView and intercepts the redirect, so no intent filter is needed for any redirect scheme.

## Build

Gradle needs a JDK it supports (Android Studio's bundled JBR works):

```bash
JAVA_HOME=~/.local/share/AndroidStudio/android-studio-rabbit1-linux/android-studio/jbr ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk` (package `io.github.radixtrator.resync.debug`).

CI (`.github/workflows/ci.yml`) runs the same two tasks on every push and pull request and keeps the debug APK
as a workflow artifact for a week.

Debug builds have a "browse bundled demo data" option on the setup screen, backed by synthetic
JSON in `app/src/debug/assets/demo/` (generated; the unit tests use the same files).

## Releases

Pushing a version tag builds a signed APK and publishes it as a GitHub release
(`.github/workflows/release.yml`), which is what Obtainium picks up.

### One-time setup

1. Make a release key. `keytool` asks for a keystore password, then for name/organization fields (labels only,
   anything or blank is fine). **Keep the keystore safe and out of the repo**: every release must be signed
   with it, or installed copies can't update.

   ```bash
   keytool -genkeypair -v -keystore ~/resync-release.keystore -alias resync -keyalg RSA -keysize 4096 -validity 10000
   ```

2. Add it as repository secrets. Each `gh secret set` without `--body` prompts for the value, so passwords stay
   out of shell history (or use Settings › Secrets and variables › Actions):

   ```bash
   base64 -w0 ~/resync-release.keystore | gh secret set RESYNC_KEYSTORE_BASE64
   gh secret set RESYNC_KEYSTORE_PASSWORD
   gh secret set RESYNC_KEY_PASSWORD        # same as the keystore password unless you set a separate one
   gh secret set RESYNC_KEY_ALIAS --body resync
   ```

   `gh secret list` should then show all four.

3. In Obtainium, add `https://github.com/Radixtrator/Faden` as an app source.

### Publishing a release

First add a `## 0.2.0` section of short bullets to `app/src/main/assets/whats-new.md`. That list is the
release's "What's new", what the app shows after updating, and what its "new version is out" notice reads back
from the release, so write it for people using the app.

```bash
git tag v0.2.0 && git push origin v0.2.0      # v0.2.0-beta.1 publishes a pre-release
gh run watch                                  # follow the build
```

The version name comes from the tag and the version code is derived from it (1.2.3 → 10203), so tags must be
`vMAJOR.MINOR.PATCH` and keep increasing. Unit tests run before the build, and the release notes are the
version's whats-new.md section followed by the commits since the last release. Pre-releases are skipped by Obtainium unless "Include prereleases" is on.

If a run fails before publishing, fix the cause on `main`, then move the tag to the fixed commit and push it again:

```bash
git tag -f v0.2.0 && git push -f origin v0.2.0
```

Local signed builds read the same secret names as environment variables, with `RESYNC_KEYSTORE` set to the
keystore's path.

## Layout

```
data/          ApiConfig, AccountStore (multiple accounts), Settings (JSON in SharedPreferences),
               RedditClient (OAuth + HTTP), RedditApi (endpoints), Parser, CommentTree, DemoWrites
ui/navigation  Routes, Navigator (push/pop, in-app link routing, Custom Tabs, media dispatch)
ui/common      ListingViewModel + PagedList/PagedGrid (shared paging), the six post layouts, actions sheet,
               markdown HTML rendering with tappable spoilers, swipe-to-dismiss / slide-back gestures
ui/home        Sync's shell: bottom nav (Posts/Explore/Inbox), Explore sheet, account card, More actions FAB
ui/feed        Feed with large header and chips, sort sheet (time ranges), subreddit info sheet
ui/post        Post + threaded comments: rails, collapse, load more, single-thread view, jump buttons
ui/profile     User profile: karma, tabs (overview/posts/comments/saved/upvoted), sorting
ui/inbox       Inbox/unread/messages/sent, mark read, reply
ui/search      Post and community search, optionally scoped to a subreddit
ui/compose     Markdown editor (reply, edit, private message) with formatting toolbar; post submission
ui/media       Zoomable image/gallery viewer, Media3 video player (HLS/mp4, looping GIF clips)
ui/settings    Theme (system/light/dark/black), Material You, layout, NSFW, spoilers, behavior
```

## Features

- Front page, popular, all, subreddits and multis, with every sort (Top/Controversial by hour…all)
- Sync's six feed layouts (List, Compact, Smaller cards, Small cards, Cards, Slides), chosen per feed;
  cards tile into two columns on wide screens; read posts are dimmed
- Explore like Sync's: favorites, subscriptions and moderated communities with icons, most visited with counts,
  recently searched & visited, a default feed to open at launch, and a ⋮ per row
- Sync-style navigation: bottom nav, Explore sheet to jump between feeds, account switcher under the avatar,
  More actions grid (toolbar ⋮ or the ⋯ FAB), toolbar/nav/FAB hide on scroll
- Threaded comments, Sync-style: a rail for every ancestor level, tap to fold replies (with a "+N" pill),
  long-press for the inline action bar (vote, save, profile, reply, go to parent, options), comment sort
  sheet, in-thread search, collapse all, load more and "continue this thread" in-app
- Off-Reddit links in posts and comments get footnote numbers and a preview card each; reopening a post
  returns to where you left off, with the same threads folded
- Sync's extended swipe on posts and comments: drag left, further for the next of three configurable
  actions (defaults: upvote/downvote/hide on posts, upvote/save/reply on comments)
- Voting, saving, hiding, deleting, sharing; reddit links (posts, comments, subs, users,
  i.redd.it, v.redd.it, .gifv) open in-app, everything else in Custom Tabs
- Media: zoomable image and gallery viewer, animated GIFs, v.redd.it/mp4 video, swipe up or down to close
- Profiles, inbox (with unread badge), search, community info with join/leave and sidebar
- Writing: replies, edits, private messages, text, link, photo, gallery and video posts, pictures in posts and
  comments, markdown toolbar; sharing a link, picture or video to Faden starts a post
- Notifications: inbox (with Reply and Mark read actions), new posts in watched communities, post reminders
- Moderation: modqueue, reports, spam, edited, unmoderated and comments with approve/remove/spam; a Moderate
  menu on posts and comments in communities you moderate (lock, sticky, distinguish, NSFW/spoiler, ignore reports,
  ban and mute); modmail
- Multiple accounts with a switcher, plus logged-out browsing
- Settings: black (AMOLED) theme, Material You, NSFW hide/blur/show, spoiler blur, default
  comment sort, muted videos, slide-to-go-back, in-app browser

Not yet: widgets.
