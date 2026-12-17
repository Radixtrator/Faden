package io.github.radixtrator.resync

import io.github.radixtrator.resync.notify.InboxWorker
import android.content.Context
import android.widget.Toast
import io.github.radixtrator.resync.data.Account
import io.github.radixtrator.resync.data.Multi
import io.github.radixtrator.resync.data.MultiNames
import io.github.radixtrator.resync.ui.common.Format
import io.github.radixtrator.resync.data.ModAction
import io.github.radixtrator.resync.data.AccountStore
import io.github.radixtrator.resync.data.ApiConfig
import io.github.radixtrator.resync.data.ApiConfigStore
import io.github.radixtrator.resync.data.AuthPrefs
import io.github.radixtrator.resync.data.AvatarCache
import io.github.radixtrator.resync.data.Backup
import io.github.radixtrator.resync.data.AccountsBackup
import io.github.radixtrator.resync.data.BackupDocument
import io.github.radixtrator.resync.data.BackupPart
import io.github.radixtrator.resync.data.RestoreResult
import io.github.radixtrator.resync.data.Comment
import io.github.radixtrator.resync.data.DraftStore
import io.github.radixtrator.resync.data.ExploreStore
import io.github.radixtrator.resync.data.DeferredWrites
import io.github.radixtrator.resync.data.FilterStore
import io.github.radixtrator.resync.data.HistoryPrefs
import io.github.radixtrator.resync.data.MediaDownloads
import io.github.radixtrator.resync.data.NotifiedMessages
import io.github.radixtrator.resync.data.Post
import io.github.radixtrator.resync.data.PostMemoryStore
import io.github.radixtrator.resync.data.ThreadVisits
import io.github.radixtrator.resync.data.AppUpdates
import io.github.radixtrator.resync.data.DonationPrompt
import io.github.radixtrator.resync.data.VersionNotes
import io.github.radixtrator.resync.data.WhatsNew
import io.github.radixtrator.resync.data.RecentPostsStore
import io.github.radixtrator.resync.data.RedditApi
import io.github.radixtrator.resync.data.OfflineCache
import io.github.radixtrator.resync.data.RedditClient
import io.github.radixtrator.resync.data.ReportReason
import io.github.radixtrator.resync.data.SettingsStore
import io.github.radixtrator.resync.data.Subreddit
import io.github.radixtrator.resync.data.UserTags
import io.github.radixtrator.resync.data.Reminder
import io.github.radixtrator.resync.data.Reminders
import io.github.radixtrator.resync.data.SavedLabels
import io.github.radixtrator.resync.notify.ReminderWorker
import io.github.radixtrator.resync.data.VisitedStore
import io.github.radixtrator.resync.data.WatchStore
import io.github.radixtrator.resync.i18n.t
import io.github.radixtrator.resync.watch.WatchWorker
import kotlinx.coroutines.CoroutineScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Things one screen changes that others showing the same content should reflect. */
sealed interface ContentEvent {
    data class Replied(val parentFullname: String, val comment: Comment) : ContentEvent
    data class Edited(val fullname: String, val body: String, val bodyHtml: String?) : ContentEvent
    data class Deleted(val fullname: String) : ContentEvent
    /** Reddit accepted moderator [action] on [fullname]. */
    data class Moderated(val fullname: String, val action: ModAction) : ContentEvent
}

/** Manual DI: one instance per process, owned by [FadenApp]. */
class AppContainer(context: Context) {
    // Named for the app's old name, Resync; renaming it would lose existing installs' data.
    private val prefs = context.getSharedPreferences("resync", Context.MODE_PRIVATE)
    val configStore = ApiConfigStore(prefs)
    val settings = SettingsStore(prefs)
    // The high-churn stores (read posts, comment positions, thread visits, recents, explore) have their own file;
    // moved here from "resync" on the first launch of the version that split them.
    private val history = context.getSharedPreferences(HistoryPrefs.FILE, Context.MODE_PRIVATE).also { HistoryPrefs.migrate(prefs, it) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** On-device comment translation; see [Translator]. */
    val translator = io.github.radixtrator.resync.translate.Translator(context.applicationContext, settings, scope)
    // Their writes are coalesced and flushed to disk shortly after the last change, and whenever an activity stops.
    private val historyWrites = DeferredWrites(scope)
    val visited = VisitedStore(history, historyWrites)
    // Stores no screen needs for the first frame load (and parse) when first used, not at launch.
    val postMemory by lazy { PostMemoryStore(history, historyWrites) }
    val threadVisits by lazy { ThreadVisits(history, historyWrites) }
    val appUpdates by lazy { AppUpdates(prefs) }
    val donation by lazy { DonationPrompt(prefs) }

    /** Whether this install has been updated in place, rather than installed fresh at this version. */
    val hadEarlierVersion: Boolean
        get() = runCatching {
            val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            info.lastUpdateTime > info.firstInstallTime
        }.getOrDefault(false)

    /** whats-new.md's sections, newest first: what each version changed. */
    val whatsNew: List<VersionNotes> by lazy {
        runCatching { appContext.assets.open("whats-new.md").bufferedReader().use { WhatsNew.parse(it.readText()) } }.getOrDefault(emptyList())
    }
    val explore = ExploreStore(history, historyWrites)
    private val multiNames = MultiNames(prefs).also { Format.multiNames = it.load() }

    /** Records your multireddits' names (see [MultiNames]); called wherever the list is loaded. */
    fun rememberMultis(multis: List<Multi>) {
        Format.multiNames = multiNames.save(multis)
    }
    val downloads by lazy { MediaDownloads(appContext) }
    val watch = WatchStore(prefs)
    val notifiedMessages by lazy { NotifiedMessages(prefs) }
    val tags = UserTags(prefs)
    val reminders by lazy { Reminders(prefs) }
    val savedLabels by lazy { SavedLabels(prefs) }
    val filters = FilterStore(prefs)
    val recentPosts by lazy { RecentPostsStore(history, historyWrites) }
    val drafts by lazy { DraftStore(prefs) }
    val readAloud by lazy { ReadAloud(appContext) }
    private val appContext = context.applicationContext
    // Logins have their own file, left out of phone-to-phone transfers; moved here from "resync" on the first launch
    // of the version that split them, before AccountStore reads it.
    private val auth = context.getSharedPreferences(AuthPrefs.FILE, Context.MODE_PRIVATE).also { AuthPrefs.migrate(prefs, it) }
    private val accountStore = AccountStore(auth)
    val client = RedditClient(configStore, accountStore, context.assets, OfflineCache(File(context.cacheDir, "reddit-api")))
    val api = RedditApi(client)
    val avatars by lazy { AvatarCache(api) }

    private val _username = MutableStateFlow(accountStore.active?.username)
    /** Active account name, or null when browsing logged out. Feeds reload when it changes. */
    val username: StateFlow<String?> = _username.asStateFlow()

    private val _accounts = MutableStateFlow(accountStore.accounts.map { it.username })
    val accounts: StateFlow<List<String>> = _accounts.asStateFlow()

    private val _inboxCount = MutableStateFlow(0)
    val inboxCount: StateFlow<Int> = _inboxCount.asStateFlow()

    private val _avatar = MutableStateFlow<String?>(null)
    /** The active account's avatar URL, for the toolbar's account button. */
    val avatar: StateFlow<String?> = _avatar.asStateFlow()

    private val _subscriptions = MutableStateFlow<List<String>>(emptyList())
    /** The active account's subscriptions, shared by every feed and the Explore sheet. */
    val subscriptions: StateFlow<List<String>> = _subscriptions.asStateFlow()

    private val _moderated = MutableStateFlow<List<String>>(emptyList())
    val moderated: StateFlow<List<String>> = _moderated.asStateFlow()

    private val _subredditIcons = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Icons of subscribed and moderated communities, by lowercase name. */
    val subredditIcons: StateFlow<Map<String, String>> = _subredditIcons.asStateFlow()

    private val _events = MutableSharedFlow<ContentEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<ContentEvent> = _events.asSharedFlow()

    val isConfigured: Boolean get() = configStore.load() != null || configStore.demoMode

    init {
        (context.applicationContext as? android.app.Application)?.registerActivityLifecycleCallbacks(
            object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityStopped(activity: android.app.Activity) = historyWrites.flush()
                override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
                override fun onActivityStarted(activity: android.app.Activity) = Unit
                override fun onActivityResumed(activity: android.app.Activity) = Unit
                override fun onActivityPaused(activity: android.app.Activity) = Unit
                override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
                override fun onActivityDestroyed(activity: android.app.Activity) = Unit
            },
        )
    }

    /** Reports [fullname] in the background (the sheet that asked is gone by then) and says how it went. */
    fun report(fullname: String, reason: ReportReason?, other: String? = null) {
        scope.launch {
            val result = runCatching { api.report(fullname, reason, other) }
            Toast.makeText(appContext, result.fold({ t("Reported") }, { t("Couldn't report: {0}", it.message) }), Toast.LENGTH_SHORT).show()
        }
    }

    /** Sync's Watch: notify about [community]'s posts from now on, keeping the hourly check scheduled only while needed. */
    fun setWatching(community: String, on: Boolean) {
        if (on) watch.watch(community, since = System.currentTimeMillis() / 1000) else watch.unwatch(community)
        WatchWorker.schedule(appContext, !watch.isEmpty)
    }

    /** Runs moderator [action] on [fullname] in the background, says how it went and tells open screens once Reddit accepts it. */
    fun moderate(fullname: String, action: ModAction) {
        scope.launch {
            runCatching { action.run(api, fullname) }
                .onSuccess {
                    emit(ContentEvent.Moderated(fullname, action))
                    Toast.makeText(appContext, action.done, Toast.LENGTH_SHORT).show()
                }
                .onFailure { Toast.makeText(appContext, t("Moderation failed: {0}", it.message), Toast.LENGTH_SHORT).show() }
        }
    }

    /** Bans [user] from [subreddit] ([days] null = permanent), in the background like [moderate]. */
    fun ban(subreddit: String, user: String, days: Int?, reason: String, message: String, note: String) {
        scope.launch {
            val result = runCatching { api.ban(subreddit, user, days, reason, message, note) }
            Toast.makeText(appContext, result.fold({ t("Banned u/{0}", user) }, { t("Couldn't ban: {0}", it.message) }), Toast.LENGTH_SHORT).show()
        }
    }

    fun mute(subreddit: String, user: String) {
        scope.launch {
            val result = runCatching { api.mute(subreddit, user) }
            Toast.makeText(appContext, result.fold({ t("Muted u/{0}", user) }, { t("Couldn't mute: {0}", it.message) }), Toast.LENGTH_SHORT).show()
        }
    }

    /** Sync's post Watch: notify about new comments on [post] from now on. */
    fun setWatchingPost(post: Post, on: Boolean) {
        if (on) watch.watchPost(post) else watch.unwatchPost(post.id)
        WatchWorker.schedule(appContext, !watch.isEmpty)
    }

    /** Post options › Remind me: a notification about [post] in [millis]; replaces any reminder it already has. */
    fun remind(post: Post, millis: Long) {
        val reminder = Reminder(post.id, post.title, post.subreddit, System.currentTimeMillis() + millis)
        reminders.set(reminder)
        ReminderWorker.schedule(appContext, reminder)
    }

    fun cancelReminder(postId: String) {
        reminders.remove(postId)
        ReminderWorker.cancel(appContext, postId)
    }

    fun unwatchPost(id: String) {
        watch.unwatchPost(id)
        WatchWorker.schedule(appContext, !watch.isEmpty)
    }

    /** Settings › Backup now: the backed-up preferences, plus the accounts encrypted with [accountsPassword] if given. */
    fun exportBackup(accountsPassword: CharArray? = null): String = Backup.export(prefs, accountsPassword = accountsPassword, history = history, auth = auth)

    /** Whether there are signed-in accounts Backup now could include. */
    val hasBackupAccounts: Boolean get() = Backup.accountsIn(prefs, auth) != null

    /** Where the copy taken before the last restore lives: private storage, excluded from any cloud backup. */
    private val preRestoreFile get() = java.io.File(appContext.noBackupFilesDir, "pre-restore-snapshot.json")

    init {
        dropUndoCopyIfOld()
    }

    /** When the copy taken before the last restore was made, or null if there's none to go back to. */
    fun preRestoreSnapshotCreated(): String? {
        dropUndoCopyIfOld()
        return preRestoreFile.takeIf { it.exists() }?.let { runCatching { Backup.snapshotCreated(it.readText()) }.getOrNull() }
    }

    /**
     * The pre-restore copy holds every account's login, so it isn't kept for good: Undo last restore lasts
     * [UNDO_KEEP_MS] (checked at launch and when Backup opens), and logging out drops it at once.
     */
    private fun dropUndoCopyIfOld() {
        val file = preRestoreFile
        if (file.exists() && System.currentTimeMillis() - file.lastModified() > UNDO_KEEP_MS) dropUndoCopy()
    }

    private fun dropUndoCopy() {
        preRestoreFile.delete()
        java.io.File(preRestoreFile.parentFile, preRestoreFile.name + ".tmp").delete() // left by an interrupted write
    }

    /**
     * Settings › Restore from backup. First saves everything as it is now (accounts included) so the restore can be
     * undone. The stores keep what they loaded in memory, so the caller must restart the app straight away.
     */
    fun restoreBackup(
        doc: BackupDocument,
        includeApiConfig: Boolean,
        parts: Set<BackupPart>,
        accounts: AccountsBackup?,
    ): RestoreResult {
        historyWrites.flush() // so the saved copy has what's in memory
        writeAtomically(preRestoreFile, Backup.snapshot(prefs, history = history, auth = auth))
        val result = Backup.restore(prefs, doc, includeApiConfig, parts, accounts, history, auth)
        historyWrites.cancel() // the stores still hold the old data; it mustn't overwrite what was just restored
        return result
    }

    /** Puts everything back as it was before the last restore. The caller must restart the app straight away. */
    fun undoRestore() {
        Backup.restoreSnapshot(prefs, preRestoreFile.readText(), history, auth)
        historyWrites.cancel()
        preRestoreFile.delete()
    }

    private fun writeAtomically(file: java.io.File, text: String) {
        val tmp = java.io.File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { t("couldn't save a copy of the current data") }
        }
    }

    fun emit(event: ContentEvent) {
        _events.tryEmit(event)
    }

    suspend fun login(code: String) {
        val name = client.completeLogin(code)
        _accounts.value = accountStore.accounts.map { it.username }
        _username.value = name
    }

    /** null switches to browsing logged out. */
    fun switchAccount(name: String?) {
        if (name == _username.value) return
        accountStore.activeUsername = name
        accountStore.clearSession()
        clearAccountState()
        _username.value = name
    }

    /** Forgets the active account and drops to logged out. */
    fun logout() {
        _username.value?.let { name ->
            accountStore.remove(name)
            // What was saved for offline reading goes with the login.
            scope.launch(Dispatchers.IO) { client.offlineCache.forget(name) }
        }
        accountStore.clearSession()
        dropUndoCopy()
        _accounts.value = accountStore.accounts.map { it.username }
        clearAccountState()
        _username.value = null
        InboxWorker.clearAccounts(appContext, _accounts.value)
    }

    /** When (and for whom) [refreshInboxCount] last succeeded, so opening feeds doesn't hit /api/v1/me every time. */
    @Volatile private var inboxRefreshedAt = 0L
    @Volatile private var inboxRefreshedFor: String? = null

    /** Refreshes the badge and avatar; skipped within a minute of the last success for the same account unless [force]. */
    suspend fun refreshInboxCount(force: Boolean = false) {
        val user = _username.value
        if (user == null) {
            _avatar.value = null
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && inboxRefreshedFor == user && now - inboxRefreshedAt < 60_000) return
        runCatching { api.me() }.onSuccess {
            _inboxCount.value = it.inboxCount
            _avatar.value = it.iconUrl
            inboxRefreshedAt = now
            inboxRefreshedFor = user
        }
    }

    /** The account [refreshSubscriptions] last loaded each list for, so opening feeds doesn't refetch every time. */
    private var subscriptionsLoadedFor: String? = null
    private var moderatedLoadedFor: String? = null

    /** Loads subscriptions and moderated communities once per account; [force] reloads anyway. */
    suspend fun refreshSubscriptions(force: Boolean = false) {
        val user = _username.value
        if (user == null) {
            _subscriptions.value = emptyList()
            _moderated.value = emptyList()
            subscriptionsLoadedFor = null
            moderatedLoadedFor = null
            return
        }
        // Each is marked loaded only once it worked, so a failure retries next time.
        if (force || subscriptionsLoadedFor != user) runCatching { api.subscriptions() }.onSuccess { subs ->
            subscriptionsLoadedFor = user
            _subscriptions.value = subs.map { it.name }
            _subredditIcons.value += subs.iconsByName()
            runCatching { api.multis() }.onSuccess(::rememberMultis)
        }
        // Also what decides where posts and comments offer moderator actions.
        if (force || moderatedLoadedFor != user) runCatching { api.moderated() }.onSuccess { subs ->
            moderatedLoadedFor = user
            _moderated.value = subs.map { it.name }
            _subredditIcons.value += subs.iconsByName()
        }
    }

    fun setInboxCount(count: Int) {
        _inboxCount.value = count
    }

    fun saveConfig(config: ApiConfig) {
        // Tokens are bound to the client ID they were issued for, and demo accounts aren't real.
        if (configStore.demoMode || configStore.load()?.clientId != config.clientId) forgetAllAccounts()
        configStore.demoMode = false
        configStore.save(config)
    }

    fun enableDemo() {
        forgetAllAccounts()
        configStore.demoMode = true
        accountStore.upsert(Account("demo_user", "demo"))
        accountStore.activeUsername = "demo_user"
        _accounts.value = listOf("demo_user")
        _username.value = "demo_user"
    }

    private fun clearAccountState() {
        _inboxCount.value = 0
        _avatar.value = null
        _subscriptions.value = emptyList()
        _moderated.value = emptyList()
        subscriptionsLoadedFor = null
        moderatedLoadedFor = null
    }

    private fun List<Subreddit>.iconsByName() = mapNotNull { sub -> sub.iconUrl?.let { sub.name.lowercase() to it } }.toMap()

    private fun forgetAllAccounts() {
        accountStore.removeAll()
        scope.launch(Dispatchers.IO) { client.offlineCache.clear() }
        dropUndoCopy()
        _accounts.value = emptyList()
        clearAccountState()
        _username.value = null
        InboxWorker.clearAccounts(appContext, _accounts.value)
    }
}

/** How long Settings › Backup › Undo last restore stays available (the copy it needs holds every login). */
private const val UNDO_KEEP_MS = 7 * 24 * 60 * 60 * 1000L
