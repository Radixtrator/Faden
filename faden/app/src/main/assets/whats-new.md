# What's new in Faden

<!--
  The short list of what each version changed, newest first. The app shows a version's bullets after
  updating to it, and the release workflow copies them into that version's GitHub release, which is also
  what the in-app update notice reads. Add a "## x.y.z" section before tagging vx.y.z.
-->

## 0.19.0
- Random and Random nsfw show a loading animation while they pick a community, and the community they open has a floating Next random button for another of the same kind
- Back from a random community goes straight to the front page
- Translate comments and posts on your phone: Translate in a comment's or post's options. Each language downloads once from Mozilla (the engine in Firefox), then translating works offline and sends nothing anywhere
- Hide text when collapsed: a collapsed comment can fold to just who wrote it, in Settings › Comment options
- Subreddit icons beside subreddit names in feeds. Turn them on in Customize view › Image options
- Two more post title sizes: Medium and Extra large
- Read posts are easier to tell apart: their titles and thumbnails fade
- Hold a tab in the navigation bar: Posts scrolls to the top, Explore shows what you viewed recently, Inbox switches accounts
- Volume buttons scroll feeds, and scroll a post when there's no comment to jump to
- Holding an image shows a filling ring, so you can see the menu is about to open
- Multireddits show their name instead of a list of communities
- Status bar icons are light in dark mode
- Faden in 10 more languages: Spanish, Portuguese (Brazil), French, Italian, Dutch, Polish, Swedish, Turkish, Russian and Japanese, plus plain German. They're translated by AI and say so in Settings › General › Language
- The r/ich_iel German is now its own language, ich_iel
- Pure black (AMOLED) in Settings › Dark mode makes every dark theme black, Material You and Follow system included

## 0.18.1
- Double tap to open NSFW posts no longer shows a message on every first tap. It only reminds you the setting is on when a second tap comes too slowly to open the post

## 0.18.0
- Reddit API setup explains Reddit's October 31, 2026 cutoff and walks you through using RedReader's client ID, with a link to the full guide
- Submit feedback: report a bug or suggest an idea on GitHub from Settings › Everything else
- Double tap to open NSFW posts: in the Frontpage, Popular and All feeds, an NSFW post opens only on a second tap. Turn it on in Settings › Content

## 0.17.0
- Offline reading: feeds and threads you've already opened still load without a connection, marked "Offline – showing saved copy"
- Video posts: pick a video when posting, or share one to Faden, and watch it upload
- Moderators get a Moderate menu on posts and comments in their communities: lock, sticky, distinguish, mark NSFW or spoiler, ignore reports, and ban or mute
- Choose whether searching from a community looks in that community or all of Reddit, in Settings › General › Default search scope. The default search button is the filled one
- Message notifications come for all your accounts, not just the one you're on. Tapping one switches to that account, and Mark read and Reply act as it
- Swipe up or down on your avatar to switch to the next or previous account

## 0.16.0
- When a picture can't be loaded at full size, the image viewer shows the copy from the feed instead of an error
- Every tenth time you open Faden, it asks whether you'd like to support it on Ko-fi. Tick "Don't show this again" to stop it for good; donating stops it too

## 0.15.0
- The settings search takes you straight to the setting: its page scrolls to the row and the row lights up once
- View in feed: settings pages have a View in feed button that shows your feed with the change, right where you left it. The Settings pill at the top takes you back to the settings
- Close images by has a third choice, "Single tap, hold for the bar": a tap, Back or a fling always closes the image, and holding the picture shows its info bar. Find it in Settings › Media
- With Close videos by set to Single tap, Back and a fling up or down close the video too, and holding the video shows or hides its controls
- German reads more naturally: everyday words like Feed, Flair, Backup, Link and Sub, with a few r/ich_iel favorites kept (Lases, Pfosten, Faden, Hochwählen, Edith)
- Post options has a Save row, so you can save or unsave a post from the ⋮ menu
- List, Compact and Smaller cards can show Save, Hide, Share and Mod tools buttons under each post. Turn them on in Customize view › Buttons
- Share images and videos as files: the viewer's Share button asks whether to send the file or its link, and Post options › Share › ⋮ has an Image file or Video file row
- Load more comments works again: Reddit blocked the way Faden used to load them, so hidden comments are now loaded one by one
- Mark all as read no longer shows an error after marking your inbox read
- On a beta, the update notice offers the final release once it's out

## 0.13.0
- Autoplaying videos show how much time is left, and a button turns on their sound. Your music pauses while a clip plays with sound and resumes afterwards
- Zoomed pictures and videos glide on after you pan them, and stop at the picture's edges
- Always show download button: the image viewer can keep a download button on screen. Turn it on in Settings › Media
- The settings search finds settings by everyday English and German words, like "font", "mute" or "dunkel"
- The settings search shows your last searches when it opens
- Switch rows in Settings no longer get a tinted background when switched on

## 0.12.0
- Share to Faden: links, text and pictures shared from other apps open Create post, filled in
- Launcher shortcuts: hold Faden's icon for your first favorite community, Search, Inbox and New post
- Gallery posts: Create post takes up to 20 photos
- Polls show their options, and the results once Reddit shares them. Voting opens reddit.com, since Reddit's API can't vote
- Crossposts show the original post's media and text, with a row that opens the original
- Streamable clips play in Faden's own player, with sound. YouTube previews show the video's title and open in the YouTube app
- Remind me: Post options can bring a post back as a notification later
- Labels on saved posts: give saved posts and comments your own labels, and filter your Saved tab by them
- Autoplay can differ per view, for example only in Swipe mode: Customize view has an Autoplay choice for Cards, Slides and Swipe mode
- Volume key navigation: the volume buttons can jump between top-level comments. Turn it on in Settings › Comment options
- Live comments refresh rate has Sync's nine choices, from every 2 to every 60 seconds
- Flair filters also hide posts by the author's flair, not only the post's

## 0.11.0
- Autoplay: videos and GIFs can play muted in Cards and Slides as you scroll, one at a time. Turn it on in Settings › Data options › Autoplay
- Videos can close with a single tap, like images: Settings › Media › Close videos by
- A comment you've just posted or edited shows its text instead of raw HTML

## 0.10.0
- Searching shows your recently visited communities and recent searches: tap Explore's search field, or open Search before typing
- Explore and the navigation drawer have a Feeds section with Frontpage, Popular and All. Hide it from Explore's ⋮ menu if you don't want it
- Comment threads end at the last reply instead of running on to the bottom of the card

## 0.9.0
- Tap a post's flair to see the community's posts with that flair
- Below the last comment, the page shows the background color instead of looking like one long card
- Support Faden: a link to donate on Ko-fi, under Settings › Everything else. Faden stays free either way
- Pictures linked in comments from sites other than Reddit, imgur and Giphy wait for a tap before loading, so those sites can't see who's reading
- Moving to a new phone no longer copies your Reddit logins; log in again there. Settings and history still come along
- Undo last restore stays available for 7 days, and goes away when you log out

## 0.8.1
- Comment threads are rounded at both ends, so a collapsed comment is a neat rounded panel instead of square at the bottom

## 0.8.0
- Faden has its own look: blue with orange accents, the Figtree typeface, rounder cards and a new app icon. Prefer the old colors? Pick Classic in Settings › Theme management
- Communities and profiles show their banner at the top of the page
- Comment threads are drawn as threads, each reply looping off its parent, and top-level threads sit on their own panels
- Scores and comment counts sit in small pills, and post titles are bolder
- New icons throughout, a slimmer navigation bar and rail, and new loading animations
- Accent colors are generated so text stays readable in light, dark and black; downvotes are now violet
- Settings › View type opens Customize view directly, with the default layout and media preview size in it
- Faster scrolling and theme changes, lighter memory use in the image viewer, and videos that replay from a cache
- Better TalkBack support: toggles, choices, color swatches, search fields and the video seek bar announce themselves
- Drag the top sheet up to close it

## 0.7.0
- Resync is now called Faden. It's the same app, so your settings, accounts and updates carry on
- Pick the app's language in Settings › General: English or German (Deutsch, in r/ich_iel's words: Pfosten, Faden, Hochwähli)
- If the app crashes, it shows a report you can copy or share instead of closing

## 0.6.0
- Pictures posted in comments show in the comment instead of as a preview.redd.it link
- Faden tells you when a new version is out, and what changed once you've updated

## 0.5.0
- Reddit links from other apps open in Faden (allow them in Settings › Link handling)
- Search your settings from the top of the Settings page
- Comments posted since you last opened a thread are labeled "New"
- Changing a feed's sort only asks once whether to keep it
- Hold a comment to collapse it and tap it for options (Settings › Comment options swaps them)
