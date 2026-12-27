package mk.ry.redollars.data

import mk.ry.redollars.net.AuthCheck
import android.net.ConnectivityManager
import android.net.Network
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import mk.ry.redollars.data.db.MessageDao
import mk.ry.redollars.data.db.toDto
import mk.ry.redollars.data.db.toEntity
import mk.ry.redollars.di.ApplicationScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mk.ry.redollars.net.DollarsWs
import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.net.visibleTo
import mk.ry.redollars.net.NotificationItem
import mk.ry.redollars.net.ReactionDto
import mk.ry.redollars.net.AppJson
import mk.ry.redollars.net.GalleryResponse
import mk.ry.redollars.net.RestApi
import mk.ry.redollars.net.UploadApi
import mk.ry.redollars.net.UploadResult
import mk.ry.redollars.net.UserProfileDto
import mk.ry.redollars.net.UserSearchDto
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import mk.ry.redollars.net.WsEvent
import mk.ry.redollars.net.WsUser
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for chat messages. Room is authoritative; REST and the
 * WebSocket both write into it, and the UI observes [messages]. Cold start shows the
 * cached rows immediately, then [connect] triggers a gap-recovery sync.
 *
 * App-scoped singleton: the WebSocket and DB writes survive configuration changes;
 * [setForeground] quiesces the socket when the UI is hidden.
 */
@Singleton
class MessageRepository @Inject constructor(
    @ApplicationContext context: android.content.Context,
    val alerts: mk.ry.redollars.push.MentionAlerts,
    private val dao: MessageDao,
    http: OkHttpClient,
    private val prefs: SharedPreferences,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val rest = RestApi(http)
    // Snapshot the old owner once. A later login must never claim an unowned cache.
    private val legacyOwner = prefs.getLong("legacy_cache_owner", -1L).takeIf { it >= 0 }
        ?: alerts.account.also { prefs.edit().putLong("legacy_cache_owner", it).apply() }
    private val credentials = CredentialSlot(prefs, "dollars_auth_token")
    private val pushCredentials = CredentialSlot(prefs, "registered_push")
    @Volatile private var account = AccountScope(0)
    private val ownUid get() = account.uid
    private var favoritesVersion = 0L
    private var notificationsVersion = 0L
    private val ws = DollarsWs(http, scope, ::onWsEvent)
    val openListen = MutableStateFlow(false)
    val realtime = MutableStateFlow(false)
    @Volatile private var foreground = true
    val listen = mk.ry.redollars.listen.ListenRoom(http, scope, { joined ->
        ws.listen(joined)
        ws.setActive(foreground, joined || realtime.value)
    }, { authToken }).apply {
        volume.value = prefs.getFloat("listen_volume", .8f).coerceIn(0f, 1f)
    }
    private val uploads = UploadApi(http)

    /** How many of the newest cached rows the UI shows; grows as the user pages up. */
    private val displayLimit = MutableStateFlow(INITIAL_WINDOW)

    // ---- Blocked users: two separately-managed lists, persisted so blocked users
    // stay hidden on cold start. Room keeps the rows, display filters them.
    //  * RD (app-local) list: toggled from the profile sheet, unblockable for good.
    //  * Bangumi list: data_ignore_users harvested from the verified site homepage
    //    (as user.ts reads it on the web). Owned by the site — the app can only lift
    //    a block *locally* via an override; the site's ignore list is never touched.

    private val blockListSerializer = ListSerializer(Long.serializer())
    private val nameCacheSerializer = MapSerializer(String.serializer(), Long.serializer())

    private val _localBlocked = MutableStateFlow(loadUidSet(PREF_BLOCKED))
    private val _siteBlocked = MutableStateFlow(loadUidSet(PREF_SITE_BLOCKED))
    private val _siteUnblocked = MutableStateFlow(loadUidSet(PREF_SITE_UNBLOCKED))

    /** App-local (RD) blocklist. */
    val localBlockedUsers: StateFlow<Set<Long>> = _localBlocked.asStateFlow()
    /** Bangumi's ignore list as last harvested. */
    val siteBlockedUsers: StateFlow<Set<Long>> = _siteBlocked.asStateFlow()
    /** Site-ignored uids whose block the user lifted app-side only. */
    val siteUnblockedUsers: StateFlow<Set<Long>> = _siteUnblocked.asStateFlow()

    /** What the UI filters by: local ∪ (site − app-side overrides). */
    private val _blockedUsers = MutableStateFlow(effectiveBlocked())
    val blockedUsers: StateFlow<Set<Long>> = _blockedUsers.asStateFlow()

    private fun effectiveBlocked(): Set<Long> =
        _localBlocked.value + (_siteBlocked.value - _siteUnblocked.value)

    private fun loadUidSet(key: String, owner: AccountScope = account): Set<Long> =
        (prefs.getString(owner.key(key), null) ?: if (owner.uid > 0 && owner.uid == legacyOwner)
            prefs.getString(key, null) else null)
            ?.let { runCatching { AppJson.decodeFromString(blockListSerializer, it) }.getOrNull() }
            ?.toSet() ?: emptySet()

    private fun persistUidSet(key: String, set: Set<Long>) {
        prefs.edit()
            .putString(account.key(key), AppJson.encodeToString(blockListSerializer, set.toList()))
            .apply()
    }

    /** Toggle the app-local (RD) block for [uid]. */
    fun setBlocked(uid: Long, blocked: Boolean) {
        _localBlocked.value = if (blocked) _localBlocked.value + uid else _localBlocked.value - uid
        persistUidSet(PREF_BLOCKED, _localBlocked.value)
        onBlockedChanged()
    }

    /** Lift (or restore) a Bangumi-side block, app-only: the site's ignore list is
     *  untouched and later harvests keep respecting the override. */
    fun setSiteUnblocked(uid: Long, unblocked: Boolean) {
        _siteUnblocked.value =
            if (unblocked) _siteUnblocked.value + uid else _siteUnblocked.value - uid
        persistUidSet(PREF_SITE_UNBLOCKED, _siteUnblocked.value)
        onBlockedChanged()
    }

    /** Recompute the effective set and evict newly-blocked users from typing/notifications. */
    private fun onBlockedChanged() {
        val all = effectiveBlocked()
        if (all == _blockedUsers.value) return
        _blockedUsers.value = all
        _typingUsers.value.map { it.id }.filter { it in all }.forEach(::clearTyping)
        _notifications.value = _notifications.value.filterNot { it.uid in all }
    }

    /**
     * Apply Bangumi's `data_ignore_users` (mixed uids and usernames). Usernames
     * resolve to uids through the backend, behind a persistent username→uid cache
     * so repeat launches skip the network (initializeBlockedUsers in user.ts).
     */
    fun setSiteIgnoreList(raw: List<String>) {
        val owner = account
        if (owner.uid <= 0) return
        scope.launch(Dispatchers.Main.immediate) {
            val uids = mutableSetOf<Long>()
            val cache = loadNameCache().toMutableMap()
            val unresolved = mutableListOf<String>()
            for (entry in raw.map { it.trim() }.filter { it.isNotEmpty() }) {
                val numeric = entry.toLongOrNull()
                when {
                    numeric != null -> uids.add(numeric)
                    entry in cache -> uids.add(cache.getValue(entry))
                    else -> unresolved.add(entry)
                }
            }
            if (unresolved.isNotEmpty()) {
                val resolved = runCatching { rest.lookupUsersByName(unresolved) }
                    .getOrDefault(emptyMap())
                if (!account.accepts(owner)) return@launch
                if (resolved.isNotEmpty()) {
                    uids.addAll(resolved.values)
                    cache.putAll(resolved)
                    prefs.edit()
                        .putString(PREF_NAME_CACHE, AppJson.encodeToString(nameCacheSerializer, cache))
                        .apply()
                }
            }
            if (uids != _siteBlocked.value) {
                _siteBlocked.value = uids
                persistUidSet(PREF_SITE_BLOCKED, uids)
                // Overrides only make sense for users still on the site list.
                val overrides = _siteUnblocked.value intersect uids
                if (overrides != _siteUnblocked.value) {
                    _siteUnblocked.value = overrides
                    persistUidSet(PREF_SITE_UNBLOCKED, overrides)
                }
                onBlockedChanged()
                log("Ignore list: ${uids.size} user(s) blocked via Bangumi")
            }
        }
    }

    private fun loadNameCache(): Map<String, Long> =
        prefs.getString(PREF_NAME_CACHE, null)
            ?.let { runCatching { AppJson.decodeFromString(nameCacheSerializer, it) }.getOrNull() }
            ?: emptyMap()

    // A hidden author may own the entire first page. Page by raw Room IDs,
    // independent of which rows survive the block list.
    data class MessageWindow(val oldestId: Long? = null, val visible: List<MessageDto> = emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val messages: Flow<MessageWindow> = kotlinx.coroutines.flow.combine(
        displayLimit.flatMapLatest { limit -> dao.observeRecent(limit) },
        _blockedUsers,
    ) { rows, blocked ->
        val visible = rows.mapNotNull { it.toDto().visibleTo(blocked) }
        MessageWindow(rows.firstOrNull()?.id, visible)
        // The per-row JSON decode in toDto() runs in the collector's context (the
        // ViewModel's Main); keep the whole mapping off the UI thread.
    }.flowOn(kotlinx.coroutines.Dispatchers.Default)

    val retrySeconds = ws.retrySeconds
    fun retryConnection() {
        if (connected.value) requestSync() else ws.retryNow()
    }
    private val network = context.getSystemService(ConnectivityManager::class.java)
    private val _offline = MutableStateFlow(network.activeNetwork == null)
    val offline = _offline.asStateFlow()
    private val _syncFailed = MutableStateFlow(false)
    val syncFailed = _syncFailed.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _onlineCount = MutableStateFlow(0)
    val onlineCount: StateFlow<Int> = _onlineCount.asStateFlow()

    private val _logs = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val logs: SharedFlow<String> = _logs.asSharedFlow()

    /** Users currently typing (never includes ourselves), newest activity last. */
    private val _typingUsers = MutableStateFlow<List<WsUser>>(emptyList())
    val typingUsers: StateFlow<List<WsUser>> = _typingUsers.asStateFlow()

    /** Unread mention/reply notifications, newest first (server keeps only unread). */
    private val _notifications = MutableStateFlow<List<NotificationItem>>(emptyList())
    val notifications: StateFlow<List<NotificationItem>> = _notifications.asStateFlow()

    private val typingClearJobs = HashMap<Long, Job>()
    /** Only import the legacy device-wide cache for the last known reminder owner. */
    private fun migrateCache(owner: AccountScope) {
        if (owner.uid <= 0 || owner.uid != legacyOwner) return
        val editor = prefs.edit()
        for (name in listOf(PREF_FAVORITES, PREF_BLOCKED, PREF_SITE_BLOCKED, PREF_SITE_UNBLOCKED)) {
            val legacy = prefs.getString(name, null) ?: continue
            if (!prefs.contains(owner.key(name))) editor.putString(owner.key(name), legacy)
            editor.remove(name)
        }
        editor.apply()
    }

    /** Change account on the main thread. A reconnect invalidates outstanding account requests. */
    fun connect(uid: Long, name: String? = null, avatar: String? = null, verifiedToken: String? = null) {
        require(uid == 0L || !verifiedToken.isNullOrBlank())
        val next = AccountScope(uid)
        migrateCache(next)
        authToken = verifiedToken
        if (ownUid != uid) {
            typingClearJobs.values.forEach { it.cancel() }
            typingClearJobs.clear()
            _typingUsers.value = emptyList()
            _notifications.value = emptyList()
            _favorites.value = if (uid > 0) loadFavoritesCache(next) else emptyList()
            _localBlocked.value = loadUidSet(PREF_BLOCKED, next)
            _siteBlocked.value = loadUidSet(PREF_SITE_BLOCKED, next)
            _siteUnblocked.value = loadUidSet(PREF_SITE_UNBLOCKED, next)
            onBlockedChanged()
        }
        account = next
        ws.connect(uid, name, avatar)
    }

    /** Broadcast our composer typing state. */
    fun sendTyping(typing: Boolean) = ws.sendTyping(typing)

    suspend fun draftReply(id: Long, snapshot: String?): MessageDto? {
        val row = dao.getById(id)?.toDto() ?: snapshot?.let {
            runCatching { AppJson.decodeFromString<MessageDto>(it) }.getOrNull()
        }
        return row?.takeIf { it.id == id && !it.isDeleted }?.visibleTo(blockedUsers.value)
    }

    /** Resolve a uid's cached profile (true nickname + avatar) from the backend. */
    suspend fun fetchUserProfile(uid: Long): UserProfileDto? = rest.getUser(uid)

    /** Mention autocomplete: users whose nickname/username matches [query]. */
    suspend fun searchUsers(query: String): List<UserSearchDto> =
        rest.searchUsers(query)

    // Context pages can be arbitrarily far from the contiguous Room tail.
    suspend fun context(id: Long) = rest.context(id)
    suspend fun firstOn(date: java.time.LocalDate) = rest.firstOn(date)

    suspend fun searchMessages(query: String, offset: Int) = rest.searchMessages(query, offset)

    /** One page of the chat media wall. */
    suspend fun fetchGallery(offset: Int): GalleryResponse? = rest.fetchGallery(offset)

    // ---- Sticker favorites (favorites.ts): image URLs, local cache + backend sync ----

    private val favListSerializer = ListSerializer(String.serializer())

    private val _favorites = MutableStateFlow<List<String>>(emptyList())
    val favorites: StateFlow<List<String>> = _favorites.asStateFlow()

    private fun loadFavoritesCache(owner: AccountScope): List<String> =
        prefs.getString(owner.key(PREF_FAVORITES), null)
            ?.let { runCatching { AppJson.decodeFromString(favListSerializer, it) }.getOrNull() }
            ?: emptyList()

    private fun persistFavorites(list: List<String>) {
        favoritesVersion++
        _favorites.value = list
        prefs.edit().putString(account.key(PREF_FAVORITES), AppJson.encodeToString(favListSerializer, list)).apply()
    }

    /** Union the backend's list with local additions (favorites.ts sync semantics). */
    suspend fun syncFavorites() {
        val owner = account
        if (owner.uid <= 0) return
        val version = favoritesVersion
        val server = rest.fetchFavorites(owner.uid) ?: return
        if (!account.accepts(owner) || version != favoritesVersion) return
        val merged = (server + _favorites.value).distinct()
        if (merged != _favorites.value) persistFavorites(merged)
    }

    /** Local-first; the backend write is fire-and-forget like the web's. */
    suspend fun addFavorite(url: String) {
        if (ownUid <= 0 || url.isBlank() || url in _favorites.value) return
        persistFavorites(listOf(url) + _favorites.value)
        if (ownUid > 0) runCatching { rest.addFavorite(ownUid, url) }
    }

    suspend fun removeFavorite(url: String) {
        if (ownUid <= 0) return
        persistFavorites(_favorites.value - url)
        if (ownUid > 0) runCatching { rest.removeFavorite(ownUid, url) }
    }

    /** Only real JWTs go to the upload server: legacy opaque dollars_auth tokens get
     *  rejected as an invalid bearer, while no header at all is accepted
     *  (getUploadAuthHeaders in the userscript). */
    private val jwtPattern = Regex("""^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$""")

    /** Upload an image to the upload server. [filePart] streams and carries the mime. */
    suspend fun uploadImage(filePart: okhttp3.RequestBody, fileName: String): UploadResult =
        uploads.uploadImage(filePart, fileName, authToken?.takeIf { jwtPattern.matches(it) })

    /** Upload any non-image file (voice, video, documents) — no auth needed. */
    suspend fun uploadFile(filePart: okhttp3.RequestBody, fileName: String): UploadResult =
        uploads.uploadFile(filePart, fileName)

    // ---- Presence dots (presenceHandlers.ts): track authors in the visible window ----

    private val _onlineUsers = MutableStateFlow<Set<Long>>(emptySet())
    val onlineUsers: StateFlow<Set<Long>> = _onlineUsers.asStateFlow()

    private var presenceSubscribed = setOf<Long>()

    /** Diff-subscribe to [want]; the server then answers a query and pushes updates. */
    private fun syncPresence(want: Set<Long>) {
        val added = want - presenceSubscribed
        val removed = presenceSubscribed - want
        ws.sendPresenceUnsubscribe(removed)
        ws.sendPresenceSubscribe(added)
        presenceSubscribed = want
        if (removed.isNotEmpty()) _onlineUsers.value = _onlineUsers.value - removed
    }

    /** A fresh socket has no server-side subscription state; replay ours. */
    private fun resubscribePresence() {
        val want = presenceSubscribed
        presenceSubscribed = emptySet()
        _onlineUsers.value = emptySet()
        syncPresence(want)
    }

    fun setRealtime(enabled: Boolean) {
        realtime.value = enabled
        ws.setActive(foreground, enabled || listen.joined)
    }

    suspend fun checkBackgroundMentions() {
        val owner = alerts.account
        if (owner <= 0 || !alerts.enabled()) return
        val stamp = account
        val token = runCatching { savedToken() }.getOrNull() ?: return
        when (checkToken(token, owner)) {
            AuthCheck.VERIFIED -> Unit
            AuthCheck.UNAVAILABLE -> return
            else -> {
                withContext(Dispatchers.Main.immediate) {
                    if (account === stamp && alerts.account == owner) disableAlerts()
                }
                return
            }
        }
        val items = rest.fetchNotifications(owner) ?: return
        if (account !== stamp || alerts.account != owner) return
        val user = AccountScope(owner)
        val blocked = loadUidSet(PREF_BLOCKED, user) +
            (loadUidSet(PREF_SITE_BLOCKED, user) - loadUidSet(PREF_SITE_UNBLOCKED, user))
        items.filterNot { it.uid in blocked }.take(5).asReversed().forEach {
            alerts.deliver(owner, it)
        }
    }

    suspend fun refreshNotifications() {
        if (ownUid <= 0) return
        val owner = account
        val uid = owner.uid
        val version = ++notificationsVersion
        val list = rest.fetchNotifications(uid) ?: return
        if (!account.accepts(owner) || notificationsVersion != version) return
        _notifications.value = list.filterNot { it.uid in _blockedUsers.value }
        val newest = _notifications.value.take(5).asReversed()
        scope.launch { newest.forEach { alerts.deliver(uid, it) } }
    }

    suspend fun markNotificationRead(id: Long) {
        if (ownUid <= 0) return
        notificationsVersion++
        _notifications.value.find { it.id == id }?.let { alerts.clearDisplayed(it.messageId) }
        _notifications.value = _notifications.value.filterNot { it.id == id }
        runCatching { rest.markNotificationRead(id, ownUid) }
    }

    suspend fun markAllNotificationsRead() {
        if (ownUid <= 0) return
        notificationsVersion++
        alerts.clearDisplayed()
        _notifications.value = emptyList()
        runCatching { rest.markAllNotificationsRead(ownUid) }
    }

    // ---- Backend auth token (long-lived Bearer; unlocks edit/delete) ----

    // A saved token is a candidate only. Uploads and FCM require a verified session.
    @Volatile private var authToken: String? = null

    suspend fun savedToken() = credentials.read()
    suspend fun saveVerifiedToken(token: String) = credentials.write(token)

    fun forgetToken() {
        authToken = null
        credentials.clear()
    }

    suspend fun checkToken(token: String, uid: Long): AuthCheck = try {
        rest.authMe(token, uid)
    } catch (_: java.io.IOException) {
        AuthCheck.UNAVAILABLE
    } catch (_: IllegalArgumentException) {
        AuthCheck.INVALID
    }

    // ---- FCM push ----

    /** Jump target set by MainActivity when a push notification is tapped. */
    val pushJumpRequests = MutableStateFlow<Long?>(null)

    /** Bind our FCM registration token to this account on the backend. No-op until
     *  the OAuth token exists; called again on every auth-ready and token rotation. */
    private val pushLock = Mutex()
    fun disableAlerts() {
        alerts.clear()
        scope.launch {
            pushLock.lock()
            try {
                val old = runCatching { pushCredentials.read() }.getOrNull() ?: return@launch
                if (alerts.account == 0L && runCatching { rest.unregisterPush(old) }.getOrDefault(false))
                    pushCredentials.clear()
            } finally { pushLock.unlock() }
        }
    }

    suspend fun registerPushToken(fcmToken: String) {
        pushLock.lock()
        try {
            val owner = alerts.account
            val stamp = account
            if (owner <= 0) return
            val token = authToken?.takeIf { stamp.uid == owner } ?: run {
                val saved = runCatching { savedToken() }.getOrNull() ?: return
                if (checkToken(saved, owner) != AuthCheck.VERIFIED) return
                saved
            }
            if (alerts.account != owner || stamp !== account) return
            val ok = runCatching { rest.registerPush(fcmToken, token) }.getOrDefault(false)
            if (ok) {
                if (alerts.account != owner) runCatching { rest.unregisterPush(fcmToken) }
                else runCatching { pushCredentials.write(fcmToken) }
            }
            log(if (ok) "Push token registered" else "Push token registration failed")
        } finally { pushLock.unlock() }
    }

    /** Edit own message; Room is patched immediately, the WS echo re-enriches it. */
    suspend fun editMessage(id: Long, content: String): Boolean {
        val token = authToken ?: return false
        val ok = runCatching { rest.editMessage(id, content, token) }.getOrDefault(false)
        if (ok) {
            dao.getById(id)?.let { row ->
                dao.upsertAll(listOf(row.copy(message = content)))
            }
        } else {
            log("Edit failed (msg=$id)")
        }
        return ok
    }

    /** Delete own message; marked locally at once, the WS broadcast confirms. */
    suspend fun deleteMessage(id: Long): Boolean {
        val token = authToken ?: return false
        val ok = runCatching { rest.deleteMessage(id, token) }.getOrDefault(false)
        if (ok) dao.markDeleted(id) else log("Delete failed (msg=$id)")
        return ok
    }

    /** Foreground/background from the UI lifecycle: pause the socket heartbeat and, on
     *  return, resume/reconnect and catch up on anything missed while away. */
    fun setForeground(active: Boolean) {
        foreground = active
        ws.setActive(active, listen.joined || realtime.value)
        if (active) {
            listen.refresh()
            requestSync()
        }
    }

    // Coalesce overlapping requests, but keep one follow-up for reconnects mid-fetch.
    private val syncRequests = Channel<Unit>(Channel.CONFLATED)
    private fun requestSync() { syncRequests.trySend(Unit) }

    private suspend fun syncNewer() {
        val latest = dao.maxId() ?: 0L
        // A WS frame or send confirmation may already have moved maxId past a gap.
        val anchor = prefs.getLong("synced_tail", latest).coerceAtMost(latest)
        val tail = rest.fetchRecent(CATCHUP_PAGE)
        val batch = catchUp(anchor, tail, MAX_CATCHUP_PAGES) { rest.fetchNewer(it, CATCHUP_PAGE) }
        val rows = batch.rows.map { it.toEntity() }
        if (batch.reset) {
            dao.replaceAll(rows)
            displayLimit.value = INITIAL_WINDOW
        } else dao.upsertAll(rows)
        prefs.edit().putLong("synced_tail", rows.maxOf { it.id }).apply()
        log("Synced ${rows.size} rows (reset=${batch.reset})")
    }

    /**
     * Make one more page of history (older than [beforeId], the oldest loaded id)
     * visible. Cache-first: only hits REST when the cache runs out. Returns the number
     * of additional rows now available, or -1 when history is exhausted.
     */
    suspend fun loadOlder(beforeId: Long): Int {
        val cached = dao.countOlderThan(beforeId)
        // Consume even a partial cached page before requesting older IDs.
        if (cached == 0) {
            val fetched = rest.fetchHistory(beforeId, PAGE_SIZE).filter { it.id < beforeId }
            if (fetched.isEmpty()) return -1
            dao.upsertAll(fetched.map { it.toEntity() })
        }
        val available = (if (cached > 0) cached else dao.countOlderThan(beforeId)).coerceAtMost(PAGE_SIZE)
        displayLimit.value += available
        return available
    }

    /** Toggle our reaction on a message. The WS echo is authoritative; the local patch
     *  just makes the chip respond instantly (and is deduped when the echo lands). */
    suspend fun toggleReaction(messageId: Long, uid: Long, nickname: String, emoji: String): Boolean {
        val res = runCatching { rest.toggleReaction(messageId, uid, nickname, emoji) }.getOrNull()
        if (res?.status != true) {
            log("Reaction toggle failed (msg=$messageId emoji=$emoji)")
            return false
        }
        patchReactions(messageId) { list ->
            val withoutOwn = list.filterNot { it.userId == uid } // server keeps one per user
            when (res.action) {
                "added", "replaced" ->
                    withoutOwn + (res.data ?: ReactionDto(emoji = emoji, userId = uid, nickname = nickname))
                else -> withoutOwn
            }
        }
        return true
    }

    internal suspend fun confirm(delivery: Delivery): MessageDto? {
        val res = runCatching { rest.confirm(delivery.uid, delivery.body) }.getOrNull()
        val msg = if (res?.found == true) res.message?.takeIf(delivery::matches) else null
        if (msg != null) dao.insertConfirmation(msg.toEntity())
        return msg
    }

    fun close() = ws.close()

    private fun onWsEvent(event: WsEvent) {
        when (event) {
            is WsEvent.Listen -> listen.receive(event.frame)
            is WsEvent.Status -> {
                _connected.value = event.connected
                // Every (re)connect catches up via since_db_id; WS delivery is best-effort.
                if (event.connected) {
                    listen.onConnect()
                    resubscribePresence()
                    requestSync()
                    scope.launch(Dispatchers.Main.immediate) { refreshNotifications() }
                    scope.launch(Dispatchers.Main.immediate) { syncFavorites() }
                }
            }
            is WsEvent.OnlineCount -> _onlineCount.value = event.count
            is WsEvent.NewMessages -> {
                scope.launch { dao.upsertAll(event.messages.map { it.toEntity() }) }
                // A delivered message implies its author stopped typing.
                scope.launch(Dispatchers.Main.immediate) {
                    for (m in event.messages) clearTyping(m.uid)
                }
            }
            is WsEvent.Typing -> scope.launch(Dispatchers.Main.immediate) { onTyping(event) }
            is WsEvent.ReactionAdd -> scope.launch {
                patchReactions(event.messageId) { list ->
                    // The server broadcasts remove-then-add on replace, but dedupe anyway.
                    list.filterNot { it.userId == event.reaction.userId && it.emoji == event.reaction.emoji } +
                        event.reaction
                }
            }
            is WsEvent.ReactionRemove -> scope.launch {
                patchReactions(event.messageId) { list ->
                    list.filterNot { it.userId == event.userId && it.emoji == event.emoji }
                }
            }
            is WsEvent.Notification -> {
                val owner = account
                scope.launch(Dispatchers.Main.immediate) {
                    if (!account.accepts(owner) || event.owner != owner.uid ||
                        event.item.uid in _blockedUsers.value) return@launch
                    notificationsVersion++
                    _notifications.value =
                        listOf(event.item) + _notifications.value.filterNot { it.id == event.item.id }
                    scope.launch { alerts.deliver(owner.uid, event.item) }
                }
            }
            is WsEvent.Presence -> {
                val current = _onlineUsers.value.toMutableSet()
                for ((id, active) in event.users) if (active) current.add(id) else current.remove(id)
                _onlineUsers.value = current
            }
            is WsEvent.MessageDeleted -> scope.launch { dao.markDeleted(event.messageId) }
            is WsEvent.MessageEdited -> scope.launch {
                dao.upsertAll(listOf(event.message.toEntity()))
            }
            is WsEvent.Log -> log(event.line)
        }
    }

    private suspend fun patchReactions(
        messageId: Long,
        transform: (List<ReactionDto>) -> List<ReactionDto>,
    ) {
        val row = dao.getById(messageId) ?: return // not cached; next fetch carries them
        val dto = row.toDto()
        dao.upsertAll(listOf(dto.copy(reactions = transform(dto.reactions)).toEntity()))
    }

    private fun onTyping(event: WsEvent.Typing) {
        val uid = event.user.id
        if (uid == ownUid || uid in _blockedUsers.value) return
        if (event.typing) {
            _typingUsers.value = _typingUsers.value.filterNot { it.id == uid } + event.user
            typingClearJobs.remove(uid)?.cancel()
            // Mirrors the userscript's TYPING_AUTO_CLEAR: drop stale indicators after 10s.
            typingClearJobs[uid] = scope.launch(Dispatchers.Main.immediate) {
                kotlinx.coroutines.delay(10_000)
                clearTyping(uid)
            }
        } else {
            clearTyping(uid)
        }
    }

    private fun clearTyping(uid: Long) {
        typingClearJobs.remove(uid)?.cancel()
        _typingUsers.value = _typingUsers.value.filterNot { it.id == uid }
    }

    private fun log(line: String) {
        _logs.tryEmit(line)
    }

    init {
        // Also upgrade credentials when the first launch after an update is offline.
        scope.launch {
            if (prefs.contains("dollars_auth_token")) runCatching { credentials.read() }
            if (prefs.contains("registered_push")) runCatching { pushCredentials.read() }
        }
        ws.networkChanged(!_offline.value)
        network.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var current: Network? = network.activeNetwork
            override fun onAvailable(network: Network) {
                val changed = current != network
                current = network
                _offline.value = false
                ws.networkChanged(true, changed)
                if (foreground) requestSync()
            }

            override fun onLost(network: Network) {
                if (network != current) return
                current = null
                _offline.value = true
                ws.networkChanged(false)
            }
        })
        scope.launch {
            for (request in syncRequests) {
                var backoff = 2_000L
                while (!_offline.value && (foreground || realtime.value || listen.joined)) {
                    try {
                        syncNewer()
                        _syncFailed.value = false
                        break
                    } catch (e: Exception) {
                        ensureActive()
                        log("Sync failed: ${e.javaClass.simpleName}")
                        _syncFailed.value = true
                        withTimeoutOrNull(backoff) { syncRequests.receive() }
                        backoff = (backoff * 2).coerceAtMost(30_000L)
                    }
                }
            }
        }
        // Presence subscriptions follow the authors of the newest cached messages
        // (collectUidsForPresence: last 150; PRESENCE_SYNC_DELAY debounce).
        @OptIn(FlowPreview::class)
        scope.launch {
            messages
                .map { window -> window.visible.takeLast(150).map { it.uid }.toSet() }
                .distinctUntilChanged()
                .debounce(120)
                .collect { want -> syncPresence(want) }
        }
    }

    private companion object {
        const val INITIAL_WINDOW = 300
        const val PAGE_SIZE = 60
        /** Server-side maximum page size for /messages (larger limits are clamped). */
        const val CATCHUP_PAGE = 100
        /** Backfill at most this many pages before jumping to the live tail instead. */
        const val MAX_CATCHUP_PAGES = 5
        const val PREF_FAVORITES = "sticker_favorites"
        const val PREF_BLOCKED = "blocked_users"
        /** Resolved uids from Bangumi's data_ignore_users (refreshed on each harvest). */
        const val PREF_SITE_BLOCKED = "site_blocked_users"
        /** App-side overrides: site-ignored uids whose block the user lifted locally. */
        const val PREF_SITE_UNBLOCKED = "site_unblocked_users"
        /** username→uid cache for ignore-list entries (dollars_blocked_cache parity). */
        const val PREF_NAME_CACHE = "blocked_name_cache"
    }
}
