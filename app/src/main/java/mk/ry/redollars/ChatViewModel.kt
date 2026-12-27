package mk.ry.redollars

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import mk.ry.redollars.net.AuthCheck
import mk.ry.redollars.listen.ListenFailure
import mk.ry.redollars.listen.ListenService
import mk.ry.redollars.listen.RoomAction
import mk.ry.redollars.net.Config
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import mk.ry.redollars.data.MessageRepository
import mk.ry.redollars.data.Delivery
import mk.ry.redollars.net.AppJson
import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.net.NotificationItem
import mk.ry.redollars.net.UploadResult
import mk.ry.redollars.net.UserSearchDto
import mk.ry.redollars.net.WsUser
import mk.ry.redollars.voice.VoiceRecorder
import mk.ry.redollars.ui.theme.ThemeMode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okio.BufferedSink
import okio.source
import java.io.File
import java.io.IOException
import javax.inject.Inject

data class SessionInfo(val uid: Long, val name: String, val formhash: String, val avatar: String? = null)

/** A recorded voice clip: playable locally at once, sendable once [url] is set. */
data class VoiceDraft(
    val file: File,
    val durationSec: Int,
    val url: String? = null,
    val error: String? = null,
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val repo: MessageRepository,
    @param:ApplicationContext private val appContext: Context,
) : ViewModel() {

    private val sessionHintPrefs =
        appContext.getSharedPreferences("session_hint", Context.MODE_PRIVATE)
    /** True if login completed on a previous launch; drives silent auto-login on open. */
    val hadPriorSession: Boolean = sessionHintPrefs.getBoolean("had_session", false)

    private val appearance = appContext.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    var dynamicColor by mutableStateOf(appearance.getBoolean("dynamic", false))
        private set

    var themeMode by mutableStateOf(ThemeMode.entries.firstOrNull {
        it.name == appearance.getString("mode", null)
    } ?: ThemeMode.SYSTEM)
        private set
    var chatSize by mutableStateOf(appearance.getInt("chat_size", 15).coerceIn(13, 21))
        private set

    fun selectMode(mode: ThemeMode) {
        themeMode = mode
        appearance.edit().putString("mode", mode.name).apply()
    }

    fun selectChatSize(size: Int) {
        chatSize = size.coerceIn(13, 21)
        appearance.edit().putInt("chat_size", chatSize).apply()
    }

    fun toggleDynamicColor() {
        dynamicColor = !dynamicColor
        appearance.edit().putBoolean("dynamic", dynamicColor).apply()
    }

    val openListen = repo.openListen
    val listen = repo.listen
    var roomBusy by mutableStateOf(false)
        private set
    val roomUploadProgress = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    var roomNotice by mutableStateOf<String?>(null)
    var roomActionVersion by mutableStateOf(0)
        private set

    fun saveListenVolume() {
        appContext.getSharedPreferences("redollars", Context.MODE_PRIVATE)
            .edit().putFloat("listen_volume", listen.volume.value).apply()
    }

    fun toggleListening() {
        if (listen.joined) listen.pause()
        else if (recordingVoice) roomNotice = "录音结束后可加入"
        else try {
            ListenService.start(appContext)
        } catch (_: IllegalStateException) {
            roomNotice = "请返回前台后重试收听"
        }
    }

    fun submitLink(input: String, duration: String, joinAfter: Boolean) =
        roomRequest(joinAfter) { mk.ry.redollars.listen.orderLink(input, duration) }

    fun submitRoom(action: RoomAction) = roomRequest { action }

    fun orderAudio(uri: Uri, title: String, joinAfter: Boolean) = roomRequest(joinAfter) {
        withContext(Dispatchers.IO) {
            val size = contentLength(uri)
            if (size !in 1..MAX_FILE_BYTES.toLong()) throw ListenFailure("请选择不超过 200 MB 的本地音频")
            val mime = appContext.contentResolver.getType(uri)
            if (mime?.startsWith("audio/") != true) throw ListenFailure("请选择音频文件")
            val duration = runCatching {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(appContext, uri)
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                } finally {
                    retriever.release()
                }
            }.getOrNull() ?: throw ListenFailure("无法读取音频时长")
            if (duration !in 1..1_200_000L) throw ListenFailure("音频最长 20 分钟")
            val name = displayName(uri) ?: "audio"
            roomUploadProgress.value = 0
            val upload = repo.uploadFile(uriRequestBody(uri, mime, size) { percent ->
                roomUploadProgress.value = percent
            }, name)
            val url = upload.url ?: throw ListenFailure("上传失败，请检查文件和网络")
            RoomAction.Upload(url, title.trim().ifBlank { name.substringBeforeLast('.') }, duration)
        }
    }

    private fun roomRequest(joinAfter: Boolean = false, makeAction: suspend () -> RoomAction) {
        if (roomBusy || !authReady) return
        if (offline.value) {
            roomNotice = "网络不可用，请联网后重试"
            return
        }
        val owner = session?.uid ?: return
        roomBusy = true
        roomNotice = null
        viewModelScope.launch {
            try {
                val action = makeAction()
                if (!authReady || session?.uid != owner) throw ListenFailure("账号已变更，请重新点歌")
                listen.submit(action)
                if (session?.uid != owner) return@launch
                roomActionVersion++
                roomNotice = if (action is RoomAction.Upload || action is RoomAction.Link) "点歌成功" else "操作成功"
                if (joinAfter && !listen.joined && !recordingVoice && backgroundSince == 0L) toggleListening()
            } catch (e: ListenFailure) {
                roomNotice = e.message
            } catch (e: Exception) {
                ensureActive()
                roomNotice = "未收到确认，请先检查队列"
            } finally {
                roomUploadProgress.value = null
                roomBusy = false
            }
        }
    }

    // ---- Observable state from the repository ----
    val messageWindow = repo.messages.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000), MessageRepository.MessageWindow()
    )
    val offline = repo.offline
    val syncFailed = repo.syncFailed
    val retrySeconds = repo.retrySeconds
    fun retryConnection() = repo.retryConnection()
    val connected: StateFlow<Boolean> = repo.connected
    val onlineCount: StateFlow<Int> = repo.onlineCount
    val typingUsers: StateFlow<List<WsUser>> = repo.typingUsers
    val notifications: StateFlow<List<NotificationItem>> = repo.notifications
    /** Saved sticker image URLs (favorites tab in the smiley picker). */
    val favorites: StateFlow<List<String>> = repo.favorites
    /** Effective blocklist (RD local ∪ (Bangumi − app-side overrides)); blocked
     *  users vanish from list/typing/notifications. */
    val blockedUsers: StateFlow<Set<Long>> = repo.blockedUsers
    /** App-local (RD) blocklist — the profile-sheet toggle. */
    val localBlockedUsers: StateFlow<Set<Long>> = repo.localBlockedUsers
    /** Bangumi's ignore list as harvested from the site. */
    val siteBlockedUsers: StateFlow<Set<Long>> = repo.siteBlockedUsers
    /** Site-ignored uids whose block was lifted app-side only. */
    val siteUnblockedUsers: StateFlow<Set<Long>> = repo.siteUnblockedUsers
    /** uids currently online among recently-visible authors (presence dots). */
    val onlineUsers: StateFlow<Set<Long>> = repo.onlineUsers

    // ---- UI-only state ----
    var session by mutableStateOf<SessionInfo?>(null); private set
    val restoring get() = !showLogin && pageUrl != null && session == null
    var showLogin by mutableStateOf(false); private set
    /** Account sheet (identity + backend status + logout) for a logged-in user. */
    var showAccount by mutableStateOf(false)
    private val _sendStatus = mutableStateOf<String?>(null)
    var sendStatus: String?
        get() = _sendStatus.value
        // Plain assignments are user-facing; setting one clears the debug flag.
        private set(value) {
            _sendStatus.value = value
            sendStatusIsDebug = false
        }
    /** True when the current [sendStatus] is diagnostic noise (post/edit pipeline,
     *  internal ids). The UI hides these unless the debug panel is enabled. */
    var sendStatusIsDebug by mutableStateOf(false); private set

    /** Set a debug-only status (see [sendStatusIsDebug]). */
    private fun setDebugStatus(message: String?) {
        sendStatus = message // resets the flag…
        sendStatusIsDebug = true // …then marks this one as debug
    }
    var loadingOlder by mutableStateOf(false); private set
    var historyFailed by mutableStateOf(false); private set
    var exhaustedAt by mutableStateOf<Long?>(null); private set
    /** Message id the list should scroll to (set when opening a notification). */
    var pendingJumpId by mutableStateOf<Long?>(null)
    /** Message being replied to; the send path prefixes `[quote=id][/quote]`. */
    var replyTo by mutableStateOf<MessageDto?>(null); private set
    /** Composer contents + cursor, hoisted so edit prefill, smiley insertion and
     *  mention completion can all manipulate it. */
    private val drafts = appContext.getSharedPreferences("chat_drafts", Context.MODE_PRIVATE)
    private var draftWrite: Job? = null
    private var beforeEdit: TextFieldValue? = null
    private var fieldValue by mutableStateOf(TextFieldValue(""))
    var composerValue: TextFieldValue
        get() = fieldValue
        private set(value) {
            val changed = value.text != fieldValue.text || value.selection != fieldValue.selection
            fieldValue = value
            if (changed && draftOwner != null && editing == null) {
                draftWrite?.cancel()
                if (value.text.isEmpty()) saveDraft() else draftWrite = viewModelScope.launch {
                    delay(350)
                    saveDraft()
                }
            }
        }

    // Only verified accounts can restore drafts. Editing an existing message
    // must never overwrite the independent unsent text.
    private fun saveDraft() {
        val uid = draftOwner ?: return
        val draft = beforeEdit ?: composerValue
        val editor = drafts.edit().putString(uid.toString(), draft.text.ifEmpty { null })
        if (draft.text.isEmpty()) editor.remove("start_$uid").remove("end_$uid")
        else editor.putInt("start_$uid", draft.selection.start).putInt("end_$uid", draft.selection.end)
        if (editing == null) {
            val reply = replyTo
            editor.putLong("reply_$uid", reply?.id ?: 0L)
            if (reply == null) editor.remove("target_$uid")
            else if (drafts.getLong("reply_$uid", 0) != reply.id || !drafts.contains("target_$uid")) {
                // Deep history is outside the Room tail. Keep only the data used by ReplyStrip.
                val snapshot = MessageDto(reply.id, reply.timestamp, reply.uid, reply.nickname,
                    reply.avatar, mk.ry.redollars.ui.render.messagePreview(reply.message).take(512))
                editor.putString("target_$uid", AppJson.encodeToString(snapshot))
            }
        }
        editor.apply()
    }

    /** Suggestions for the trailing `@query` at the cursor (mention autocomplete). */
    var mentionCandidates by mutableStateOf<List<UserSearchDto>>(emptyList())
        private set
    /** Message being edited (id + any hidden leading quote to restore on save). */
    var editing by mutableStateOf<EditingState?>(null); private set
    /** True once the backend Bearer token is validated for this session's uid. */
    val authReady get() = session != null
    var pageId by mutableStateOf(0); private set
    var pageUrl by mutableStateOf<String?>(null); private set
    private var draftOwner: Long? = null
    private var candidate: Long? = null
    private var returnedToken: String? = null
    private var validation: Job? = null
    private var timeout: Job? = null
    private var clearingCookies = false
    private var authNonce: String? = null
    /** uid whose profile sheet is open (tap an avatar). */
    var profileUid by mutableStateOf<Long?>(null)
    val logs: SnapshotStateList<String> = mutableStateListOf()

    data class EditingState(val id: Long, val hiddenQuote: String?)

    private var started = false
    internal data class PendingPost(val id: String, val uid: Long, val body: String,
        val draft: String, val replyId: Long?, val voice: VoiceDraft?, val delivery: Delivery)
    private var uncertain: PendingPost? = null
    private var checkJob: Job? = null
    internal var resend by mutableStateOf<PendingPost?>(null)
        private set
    internal var possibleEcho by mutableStateOf<Long?>(null)
        private set
    private var retryLogin by mutableStateOf(false)
    val waitingForNetwork get() = retryLogin && offline.value
    private var pending by mutableStateOf<PendingPost?>(null)
    private var verifying by mutableStateOf(false)
    val sending get() = pending != null || verifying
    private var postTimeout: Job? = null

    init {
        viewModelScope.launch {
            offline.collect { disconnected ->
                if (!disconnected && retryLogin && session == null && !showLogin && !clearingCookies) {
                    beginLogin(silent = true)
                }
            }
        }
        viewModelScope.launch { repo.logs.collect { log(it) } }
        viewModelScope.launch {
            repo.pushJumpRequests.collect { id ->
                if (id != null) {
                    pendingJumpId = id
                    repo.pushJumpRequests.value = null
                }
            }
        }
    }

    val realtime = repo.realtime
    fun toggleRealtime(enabled: Boolean) {
        if (enabled && authReady) repo.alerts.startLive() else repo.alerts.stopLive()
    }

    fun shouldAskNotifications(): Boolean {
        if (sessionHintPrefs.getBoolean("notification_requested", false)) return false
        sessionHintPrefs.edit().putBoolean("notification_requested", true).apply()
        return true
    }

    private fun registerPush() {
        if (com.google.firebase.FirebaseApp.getApps(appContext).isEmpty()) return
        com.google.firebase.messaging.FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                viewModelScope.launch { repo.registerPushToken(token) }
            }
    }

    fun start() {
        if (started) return
        started = true
        repo.connect(uid = 0)
        if (hadPriorSession) {
            if (offline.value) retryLogin = true else beginLogin(silent = true)
        }
    }

    fun openLogin() {
        if (!clearingCookies && session == null) beginLogin(silent = false)
    }

    private fun beginLogin(silent: Boolean) {
        retryLogin = false
        resetAttempt()
        showLogin = !silent
        sendStatus = if (silent) "正在恢复登录…" else null
        navigate(if (silent) HOME else "$HOME/login")
    }

    private fun navigate(url: String?) {
        pageId++
        pageUrl = url
        timeout?.cancel()
        if (url != null) timeout = viewModelScope.launch {
            delay(if (showLogin) 180_000 else 20_000)
            failLogin("登录超时，请重试", temporary = true)
        }
    }

    private fun resetAttempt() {
        validation?.cancel()
        validation = null
        candidate = null
        returnedToken = null
        authNonce = null
        navigate(null)
        showLogin = false
    }

    fun failLogin(reason: String, temporary: Boolean = false) {
        retryLogin = temporary && !showLogin && sessionHintPrefs.getBoolean("had_session", false)
        if (temporary) repo.alerts.stopLive() else repo.disableAlerts()
        resetAttempt()
        stopTyping()
        if (recordingVoice) cancelVoiceRecording()
        session = null
        showAccount = false
        postTimeout?.cancel()
        checkJob?.cancel()
        verifying = false
        uncertain = null
        possibleEcho = null
        resend = null
        pending = null
        repo.connect(0)
        sendStatus = reason
    }

    fun onGuestPage() {
        if (!showLogin || returnedToken != null) {
            failLogin("Bangumi 会话已失效，请重新登录")
        }
    }

    fun onLoggedIn(info: SessionInfo) {
        if (pageUrl == null || authNonce != null || validation?.isActive == true) return
        if (candidate != null && candidate != info.uid) {
            failLogin("授权账号与 Bangumi 不一致，请重试")
            return
        }
        candidate = info.uid
        if (session != null) {
            session = null
            repo.connect(0)
        }
        val fresh = returnedToken
        val token = fresh ?: repo.savedToken()
        validation = viewModelScope.launch {
            val result = if (token == null) AuthCheck.INVALID else repo.checkToken(token, info.uid)
            ensureActive()
            when (result) {
                AuthCheck.UNAVAILABLE -> failLogin("暂时无法验证账号，请检查网络后重试", temporary = true)
                AuthCheck.INVALID, AuthCheck.MISMATCH -> {
                    if (fresh != null) {
                        failLogin("授权未通过，请确认使用同一个 Bangumi 账号")
                    } else {
                        repo.disableAlerts()
                        repo.setAuthToken(null)
                        if (!showLogin) {
                            failLogin("需要重新授权，请点击登录")
                            return@launch
                        }
                        val nonce = java.util.UUID.randomUUID().toString()
                        authNonce = nonce
                        navigate(Config.rymkAuthStartUrl(nonce))
                    }
                }
                AuthCheck.VERIFIED -> {
                    val profile = repo.fetchUserProfile(info.uid)
                    ensureActive()
                    val name = profile?.nickname?.takeIf { it.isNotBlank() } ?: info.name
                    val avatar = profile?.avatar?.let { it.medium ?: it.large ?: it.small }
                    if (draftOwner != info.uid) {
                        if (draftOwner != null) clearDraft()
                        val replyId = drafts.getLong("reply_${info.uid}", 0L)
                        val restoredReply = if (replyId > 0) {
                            repo.draftReply(replyId, drafts.getString("target_${info.uid}", null))
                        } else null
                        ensureActive()
                        replyTo = restoredReply
                        val text = drafts.getString(info.uid.toString(), null).orEmpty()
                        setComposer(text, TextRange(
                            drafts.getInt("start_${info.uid}", text.length).coerceIn(0, text.length),
                            drafts.getInt("end_${info.uid}", text.length).coerceIn(0, text.length),
                        ))
                        draftOwner = info.uid
                    }
                    repo.setAuthToken(requireNotNull(token))
                    sessionHintPrefs.edit().putBoolean("had_session", true).apply()
                    session = info.copy(name = name, avatar = avatar)
                    timeout?.cancel()
                    showLogin = false
                    sendStatus = null
                    returnedToken = null
                    repo.connect(info.uid, name, avatar)
                    repo.alerts.activate(info.uid)
                    registerPush()
                }
            }
        }
    }

    fun onAuthorization(token: String?, state: String?) {
        if (authNonce == null || authNonce != state) return
        authNonce = null
        if (token.isNullOrBlank()) {
            failLogin("未完成授权，已返回游客模式")
            return
        }
        // Recheck the actual posting origin and UID after the OAuth redirects.
        returnedToken = token
        navigate(HOME)
    }

    fun onIgnoreUsers(list: List<String>) = repo.setSiteIgnoreList(list)

    private fun clearDraft() {
        stopTyping()
        cancelVoiceRecording()
        uploadJob?.cancel()
        draftWrite?.cancel()
        draftOwner?.let { drafts.edit().remove(it.toString()).remove("reply_$it")
            .remove("delivery_$it").remove("target_$it").remove("start_$it").remove("end_$it").apply() }
        draftOwner = null
        beforeEdit = null
        editing = null
        replyTo = null
        setComposer("")
    }

    fun logout() {
        repo.listen.setJoined(false)
        clearDraft()
        repo.setAuthToken(null)
        sessionHintPrefs.edit().putBoolean("had_session", false).apply()
        showAccount = false
        failLogin("正在退出登录…")
        clearingCookies = true
        android.webkit.CookieManager.getInstance().removeAllCookies {
            clearingCookies = false
            sendStatus = null
        }
    }

    fun dismissLogin() {
        sessionHintPrefs.edit().putBoolean("had_session", false).apply()
        failLogin("已取消登录")
    }

    // ---- Composer typing signals: start immediately, stop after 2.5s idle or on send. ----
    private var typingStopJob: Job? = null
    private var typingActive = false

    fun onComposerChanged(value: TextFieldValue) {
        val textChanged = value.text != composerValue.text
        composerValue = value
        updateMentionSuggestions(value)
        if (session == null || !textChanged) return // cursor moves aren't typing
        if (value.text.isBlank()) {
            stopTyping()
            return
        }
        if (!typingActive) {
            typingActive = true
            repo.sendTyping(true)
        }
        typingStopJob?.cancel()
        typingStopJob = viewModelScope.launch {
            delay(2_500)
            stopTyping()
        }
    }

    private fun stopTyping() {
        typingStopJob?.cancel()
        typingStopJob = null
        if (typingActive) {
            typingActive = false
            repo.sendTyping(false)
        }
    }

    /** Programmatic composer reset (send/edit flows); cursor to end, suggestions gone. */
    private fun setComposer(text: String, selection: TextRange = TextRange(text.length)) {
        composerValue = TextFieldValue(text, selection)
        mentionJob?.cancel()
        mentionCandidates = emptyList()
        mentionStart = -1
    }

    /** Replace the current selection with [snippet], cursor after it. */
    fun insertAtCursor(snippet: String) {
        val v = composerValue
        val text = v.text.replaceRange(v.selection.min, v.selection.max, snippet)
        composerValue = TextFieldValue(text, TextRange(v.selection.min + snippet.length))
    }

    fun insertSmiley(code: String) = insertAtCursor(code)

    /** Long-press an author's avatar to mention them. Messages carry a uid + nickname
     *  but no `@username` handle, so we insert the resolved `[user=id]` BBCode directly —
     *  exactly what [transformMentions] emits for a completed @-mention — rather than the
     *  readable `@name` the completer inserts. */
    fun mentionUser(uid: Long, nickname: String) {
        insertAtCursor("[user=$uid]${nickname.ifBlank { uid.toString() }}[/user] ")
    }

    /** A saved sticker was picked from the panel (SmileyPanel.tsx insert format). */
    fun insertSticker(url: String) = insertAtCursor("[sticker]$url[/sticker]")

    // ---- Image upload + sticker favorites ----

    private var uploadJob: Job? = null
    var uploading by mutableStateOf(false)
        private set

    /** Upload picked images and insert an [img] tag per success. */
    fun attachImages(uris: List<Uri>) {
        if (!authReady || uris.isEmpty() || uploading) return
        uploadJob = viewModelScope.launch {
            uploading = true
            try {
                uris.forEachIndexed { i, uri ->
                    sendStatus = "正在上传图片 ${i + 1}/${uris.size}…"
                    val res = readAndUpload(uri)
                    ensureActive()
                    if (res.url != null) {
                        insertAtCursor("[img]${res.url}[/img]")
                    } else {
                        sendStatus = "上传失败 · ${res.error}"
                        return@launch
                    }
                }
                sendStatus = null
            } finally {
                uploading = false
            }
        }
    }

    /** Upload a picked image straight into the sticker favorites (panel upload tile). */
    fun uploadFavorite(uri: Uri) {
        if (!authReady || uploading) return
        uploadJob = viewModelScope.launch {
            uploading = true
            try {
                sendStatus = "正在上传贴纸…"
                val res = readAndUpload(uri)
                ensureActive()
                if (res.url != null) {
                    repo.addFavorite(res.url)
                    sendStatus = "已收藏贴纸"
                } else {
                    sendStatus = "上传失败 · ${res.error}"
                }
            } finally {
                uploading = false
            }
        }
    }

    /** Upload any picked document/video/audio; images route through the image
     *  endpoint (auth), everything else through the no-auth file endpoint, and the
     *  inserted tag follows the mime: [img] / [video] / [audio] / [file=name]. */
    fun attachFile(uri: Uri) {
        if (!authReady || uploading) return
        uploadJob = viewModelScope.launch {
            uploading = true
            try {
                sendStatus = "正在上传文件…"
                val name = withContext(Dispatchers.IO) { displayName(uri) } ?: "file"
                val mime = appContext.contentResolver.getType(uri) ?: "application/octet-stream"
                val res: UploadResult
                val tag: String
                if (mime.startsWith("image/")) {
                    res = readAndUpload(uri)
                    tag = res.url?.let { "[img]$it[/img]" }.orEmpty()
                } else {
                    val size = withContext(Dispatchers.IO) { contentLength(uri) }
                    res = if (size > MAX_FILE_BYTES) UploadResult(error = "Too large (max 200MB)")
                    else repo.uploadFile(uriRequestBody(uri, mime, size), name)
                    tag = res.url?.let {
                        when {
                            mime.startsWith("video/") -> "[video]$it[/video]"
                            mime.startsWith("audio/") -> "[audio]$it[/audio]"
                            else -> "[file=$name]$it[/file]"
                        }
                    }.orEmpty()
                }
                ensureActive()
                if (res.url != null) {
                    insertAtCursor(tag)
                    sendStatus = "已添加附件"
                } else {
                    sendStatus = "上传失败 · ${res.error}"
                }
            } finally {
                uploading = false
            }
        }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        appContext.contentResolver
            .query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    /** Save an image URL (e.g. from the lightbox) as a sticker favorite. */
    fun addFavorite(url: String) {
        if (!authReady) return noteSend("请先登录")
        viewModelScope.launch {
            repo.addFavorite(url)
            sendStatus = "已收藏贴纸"
        }
    }

    fun removeFavorite(url: String) {
        if (!authReady) return
        viewModelScope.launch { repo.removeFavorite(url) }
    }

    // ---- Voice messages (useVoiceRecorder.ts): record -> upload -> [audio] on send ----

    private val voiceRecorder = VoiceRecorder(appContext)
    private var voiceTicker: Job? = null

    var recordingVoice by mutableStateOf(false)
        private set
    var recordSeconds by mutableStateOf(0)
        private set
    var voiceDraft by mutableStateOf<VoiceDraft?>(null)
        private set

    fun startVoiceRecording() {
        if (!authReady || recordingVoice || editing != null) return
        discardVoiceDraft()
        repo.listen.setJoined(false)
        if (!voiceRecorder.start()) {
            sendStatus = "无法启动录音"
            return
        }
        recordingVoice = true
        recordSeconds = 0
        voiceTicker = viewModelScope.launch {
            while (recordingVoice) {
                delay(1_000)
                recordSeconds++
                if (recordSeconds >= MAX_VOICE_SECONDS) {
                    stopVoiceRecording()
                }
            }
        }
    }

    /** Stop recording and upload right away, so the send path stays synchronous:
     *  the draft becomes sendable once its URL arrives. */
    fun stopVoiceRecording() {
        if (!recordingVoice) return
        recordingVoice = false
        voiceTicker?.cancel()
        val file = voiceRecorder.stop()
        if (file == null) {
            sendStatus = "录音失败"
            return
        }
        val draft = VoiceDraft(file, recordSeconds.coerceAtLeast(1))
        voiceDraft = draft
        viewModelScope.launch {
            sendStatus = "正在上传语音…"
            val res = repo.uploadFile(file.asRequestBody("audio/mp4".toMediaType()), file.name)
            if (voiceDraft?.file == file) { // still the current draft
                voiceDraft = draft.copy(url = res.url, error = res.error)
                sendStatus = if (res.url != null) "语音已就绪" else "语音上传失败 · ${res.error}"
            }
        }
    }

    fun cancelVoiceRecording() {
        if (recordingVoice) {
            recordingVoice = false
            voiceTicker?.cancel()
            voiceRecorder.cancel()
        }
        discardVoiceDraft()
    }

    private fun discardVoiceDraft() {
        voiceDraft?.file?.delete()
        voiceDraft = null
    }

    private suspend fun readAndUpload(uri: Uri): UploadResult = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver
        val mime = resolver.getType(uri) ?: "image/jpeg"
        val size = contentLength(uri)
        if (size > MAX_IMAGE_BYTES) return@withContext UploadResult(error = "Too large (max 50MB)")
        val ext = when (mime) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/avif" -> "avif"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            else -> "jpg"
        }
        repo.uploadImage(uriRequestBody(uri, mime, size), "image-${System.currentTimeMillis()}.$ext")
    }

    /** Declared size of a content Uri, or -1 when the provider doesn't say. */
    private fun contentLength(uri: Uri): Long = runCatching {
        appContext.contentResolver
            .query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)
            ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L }
    }.getOrNull() ?: -1L

    /** Streams the Uri into the request on write, so a 200MB pick never sits on the
     *  heap. Opened per attempt, which also keeps OkHttp retries safe. */
    private fun uriRequestBody(uri: Uri, mime: String, size: Long,
        progress: ((Int) -> Unit)? = null): RequestBody =
        object : RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                val input = appContext.contentResolver.openInputStream(uri)
                    ?: throw IOException("Could not read file")
                input.source().use { source ->
                    if (progress == null || size <= 0) sink.writeAll(source)
                    else {
                        val buffer = okio.Buffer()
                        var written = 0L
                        while (true) {
                            val count = source.read(buffer, 64 * 1024L)
                            if (count < 0) break
                            sink.write(buffer, count)
                            written += count
                            progress((written * 100 / size).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
        }

    // ---- Mention autocomplete (MentionCompleter.tsx parity) ----

    private var mentionJob: Job? = null
    private var mentionStart = -1 // index of the '@' the suggestions would replace
    /** username -> user for every candidate ever shown; lets the send path resolve
     *  plain `@username` tokens to `[user=id]` BBCode without a network round-trip. */
    private val mentionCache = HashMap<String, UserSearchDto>()
    private val mentionQuery = Regex("""(^|\s)@(\S{1,30})$""")

    private fun updateMentionSuggestions(value: TextFieldValue) {
        mentionJob?.cancel()
        val cursor = if (value.selection.collapsed) value.selection.end else -1
        val match = if (cursor >= 0) mentionQuery.find(value.text.take(cursor)) else null
        if (match == null) {
            mentionStart = -1
            mentionCandidates = emptyList()
            return
        }
        val query = match.groupValues[2]
        mentionStart = cursor - query.length - 1
        mentionJob = viewModelScope.launch {
            delay(250) // debounce, MENTION_DEBOUNCE parity
            val users = repo.searchUsers(query)
            for (u in users) if (u.username.isNotBlank()) mentionCache[u.username] = u
            mentionCandidates = users
        }
    }

    /** A suggestion was tapped: swap the `@query` for `@username ` (web parity — the
     *  readable BBCode form is produced at send time by [transformMentions]). */
    fun pickMention(user: UserSearchDto) {
        val start = mentionStart
        val cursor = composerValue.selection.end
        if (start < 0 || start >= cursor || user.username.isBlank()) return
        val replacement = "@${user.username} "
        val text = composerValue.text.replaceRange(start, cursor, replacement)
        mentionCache[user.username] = user
        composerValue = TextFieldValue(text, TextRange(start + replacement.length))
        mentionJob?.cancel()
        mentionCandidates = emptyList()
        mentionStart = -1
    }

    private val mentionToken = Regex("""(^|\s|\[/[^\]]+\])@([\p{L}\p{N}_']{1,30})""")
    private val codeBlockToken = Regex("""\[code\][\s\S]*?\[/code\]""", RegexOption.IGNORE_CASE)

    /** `@username` -> `[user=id]nickname[/user]` for users seen in the completer;
     *  [code] blocks are left untouched (mentions.ts parity, minus its network lookup). */
    private fun transformMentions(text: String): String {
        if ('@' !in text || mentionCache.isEmpty()) return text
        val blocks = mutableListOf<String>()
        val masked = codeBlockToken.replace(text) { m ->
            blocks.add(m.value)
            "\u0000CB${blocks.size - 1}\u0000"
        }
        var out = mentionToken.replace(masked) { m ->
            val user = mentionCache[m.groupValues[2]]
            if (user != null) "${m.groupValues[1]}[user=${user.id}]${user.nickname}[/user]"
            else m.value
        }
        blocks.forEachIndexed { i, b -> out = out.replace("\u0000CB$i\u0000", b) }
        return out
    }

    /** Open a notification: mark it read and ask the list to jump to its message. */
    fun openNotification(item: NotificationItem) {
        viewModelScope.launch { repo.markNotificationRead(item.id) }
        pendingJumpId = item.messageId
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { repo.markAllNotificationsRead() }
    }

    /** Toggle a reaction as the logged-in user (tap a chip or pick from long-press). */
    fun toggleReaction(messageId: Long, emoji: String) {
        val info = session ?: run {
            sendStatus = "请先登录再回应"
            return
        }
        viewModelScope.launch {
            if (!repo.toggleReaction(messageId, info.uid, info.name, emoji) && session == info) {
                sendStatus = "回应失败，请稍后重试"
            }
        }
    }

    /** Resolve a profile for the profile sheet (backend user cache). */
    suspend fun loadProfile(uid: Long) = repo.fetchUserProfile(uid)

    /** RD (app-local) block/unblock from the profile sheet. */
    fun toggleBlock(uid: Long) {
        val nowBlocked = uid !in repo.localBlockedUsers.value
        repo.setBlocked(uid, nowBlocked)
        sendStatus = if (nowBlocked) "已 RD 屏蔽该用户" else "已取消 RD 屏蔽"
    }

    /** Remove a user from the RD (app-local) blocklist (block manager). */
    fun unblockLocal(uid: Long) = repo.setBlocked(uid, false)

    /** Lift/restore a Bangumi-side block app-only; the site's ignore list stays as-is. */
    fun setSiteUnblocked(uid: Long, unblocked: Boolean) = repo.setSiteUnblocked(uid, unblocked)

    suspend fun historyContext(id: Long) = repo.context(id)
    suspend fun firstOn(date: java.time.LocalDate) = repo.firstOn(date)

    /** Full-text search page (search sheet). */
    suspend fun searchMessages(query: String, offset: Int) = repo.searchMessages(query, offset)

    /** Media wall page (gallery sheet). */
    suspend fun fetchGallery(offset: Int) = repo.fetchGallery(offset)

    /** Page one more window of history above the oldest displayed message. */
    fun loadOlder() {
        val oldest = messageWindow.value.oldestId ?: return
        if (loadingOlder || exhaustedAt == oldest) return
        loadingOlder = true
        historyFailed = false
        viewModelScope.launch {
            try {
                if (repo.loadOlder(oldest) < 0) {
                    exhaustedAt = oldest
                } else {
                    // Room publishes the new window asynchronously. Don't page twice
                    // from the same cursor while a notification jump is in progress.
                    historyFailed = withTimeoutOrNull(4000) {
                        messageWindow.first { (it.oldestId ?: Long.MAX_VALUE) < oldest }
                    } == null
                }
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                log("History failed: ${e.message}")
                historyFailed = true
            } finally {
                loadingOlder = false
            }
        }
    }

    /** Driven by the UI lifecycle (foreground/background). */
    private var backgroundSince = 0L

    fun setForeground(active: Boolean) {
        repo.setForeground(active)
        val now = android.os.SystemClock.elapsedRealtime()
        if (!active) {
            saveDraft()
            backgroundSince = now
        } else if (backgroundSince != 0L) {
            if (now - backgroundSince >= 300_000 && session != null && !sending && !offline.value) {
                session = null
                repo.connect(0)
                beginLogin(silent = true)
            }
            backgroundSince = 0L
        }
    }

    fun externalLog(line: String) = log(line)

    fun startReply(m: MessageDto) {
        if (editing != null) cancelEdit()
        replyTo = m
        saveDraft()
    }

    fun cancelReply() {
        replyTo = null
        saveDraft()
    }

    // ---- Edit / delete own messages (needs the backend token) ----

    private val leadingQuote = Regex("""^\[quote=\d+\]\[/quote\]""")

    fun startEdit(m: MessageDto) {
        if (sending || uploading) return noteSend("请等待发送或上传完成")
        if (recordingVoice) return noteSend("请先结束录音")
        if (editing == null) {
            saveDraft()
            beforeEdit = composerValue.copy(composition = null)
        }
        val hidden = leadingQuote.find(m.message)?.value
        editing = EditingState(m.id, hidden)
        setComposer(if (hidden != null) m.message.removePrefix(hidden) else m.message)
    }

    fun cancelEdit() {
        val saved = beforeEdit ?: return
        beforeEdit = null
        editing = null
        composerValue = saved
        updateMentionSuggestions(saved)
    }

    fun submitEdit(text: String) {
        val edit = editing ?: return
        viewModelScope.launch {
            sendStatus = "正在保存修改…"
            val body = (edit.hiddenQuote ?: "") + transformMentions(text)
            val ok = repo.editMessage(edit.id, body)
            if (ok) setDebugStatus("Edited (id=${edit.id})") else sendStatus = "编辑失败"
            if (ok && editing == edit && composerValue.text.trim() == text) cancelEdit()
        }
    }

    fun deleteMessage(id: Long) {
        viewModelScope.launch {
            if (repo.deleteMessage(id)) setDebugStatus("Deleted (id=$id)") else sendStatus = "删除失败"
        }
    }

    /**
     * Called right before the WebView fires the in-page fetch. Returns the full
     * outgoing body: replies are `[quote=<id>][/quote]<text>` (sendMessage.ts parity).
     */
    internal fun beginSend(text: String): PendingPost? {
        val uid = session?.uid ?: return null
        if (sending || uploading || editing != null) return null
        if (offline.value) {
            saveDraft()
            noteSend("网络不可用，联网后请再次点击发送")
            return null
        }
        stopTyping()
        val content = transformMentions(text)
        // Voice rides along on its own line (sendMessage.ts attachVoice).
        val voice = voiceDraft?.url?.let { "[audio]$it[/audio]" }
        val merged = when {
            voice == null -> content
            content.isBlank() -> voice
            else -> "$content\n$voice"
        }
        val body = replyTo?.let { "[quote=${it.id}][/quote]$merged" } ?: merged
        val delivery = Delivery(uid, body, messageWindow.value.visible.lastOrNull()?.id ?: 0L,
            System.currentTimeMillis() / 1000)
        val post = PendingPost(java.util.UUID.randomUUID().toString(), uid, body,
            composerValue.text, replyTo?.id, voiceDraft, delivery)
        val previous = drafts.getString("delivery_$uid", null)?.let {
            runCatching { AppJson.decodeFromString<Delivery>(it) }.getOrNull()
        }
        if (previous != null && previous.samePost(uid, body)) {
            possibleEcho = messageWindow.value.visible.lastOrNull(previous::matches)?.id ?: possibleEcho
            resend = post
            return null
        }
        return dispatch(post)
    }

    internal fun dismissResend() { resend = null }

    internal fun confirmResend(): PendingPost? {
        val post = resend ?: return null
        resend = null
        if (pending != null || session?.uid != post.uid || editing != null || uploading ||
            post.draft != composerValue.text || replyTo?.id != post.replyId || voiceDraft != post.voice) return null
        if (offline.value) {
            noteSend("网络不可用，联网后请再次点击发送")
            return null
        }
        return dispatch(post.copy(delivery = post.delivery.copy(
            afterId = messageWindow.value.visible.lastOrNull()?.id ?: 0L,
            startedSec = System.currentTimeMillis() / 1000)))
    }

    private fun dispatch(post: PendingPost): PendingPost {
        checkJob?.cancel()
        verifying = false
        uncertain = null
        possibleEcho = null
        saveDraft()
        drafts.edit().putString("delivery_${post.uid}", AppJson.encodeToString(post.delivery)).apply()
        pending = post
        sendStatus = "发送中…"
        postTimeout = viewModelScope.launch {
            delay(12_000)
            if (pending == post) checkDelivery(post)
        }
        return post
    }

    private fun checkDelivery(post: PendingPost) {
        pending = null
        uncertain = post
        verifying = true
        sendStatus = "回执未到，正在核对…"
        checkJob = viewModelScope.launch {
            val echo = try {
                withTimeoutOrNull(6_000) { confirmLoop(post, 4) }
            } catch (e: Exception) {
                ensureActive()
                null
            }
            if (uncertain != post) return@launch
            verifying = false
            possibleEcho = echo?.id
            sendStatus = if (echo != null) "发现相同消息，请先核对再重发"
                else "送达未确认，草稿已保留"
        }
    }

    fun noteSend(message: String) {
        sendStatus = message
    }

    fun onWebPostResult(json: String) {
        viewModelScope.launch(Dispatchers.Main.immediate) {
            val post = pending ?: uncertain ?: return@launch
            val obj = runCatching { AppJson.parseToJsonElement(json).jsonObject }.getOrNull()
            if ((obj?.get("id") as? JsonPrimitive)?.content != post.id) return@launch
            postTimeout?.cancel()
            val result = (obj["result"] as? JsonPrimitive)?.content
            if (result !in setOf("sent", "expired", "rejected")) {
                if (pending == post) checkDelivery(post)
                return@launch
            }
            checkJob?.cancel()
            verifying = false
            pending = null
            uncertain = null
            resend = null
            possibleEcho = null
            drafts.edit().remove("delivery_${post.uid}").apply()
            when (result) {
                "sent" -> {
                    if (composerValue.text == post.draft && editing == null) setComposer("")
                    if (beforeEdit?.text == post.draft) beforeEdit = TextFieldValue("")
                    if (post.replyId != null && replyTo?.id == post.replyId) cancelReply()
                    if (post.voice != null && voiceDraft == post.voice) discardVoiceDraft()
                    saveDraft()
                    sendStatus = null
                    confirmLoop(post, 6)
                }
                "expired" -> failLogin("登录已失效，请重新登录后检查消息")
                "rejected" -> sendStatus = "Bangumi 拒绝了消息，草稿已保留"
            }
        }
    }

    private suspend fun confirmLoop(post: PendingPost, attempts: Int): MessageDto? {
        repeat(attempts) { attempt ->
            delay(350L + attempt * 200L)
            messageWindow.value.visible.lastOrNull(post.delivery::matches)?.let { return it }
            if (offline.value || session?.uid != post.uid) return null
            repo.confirm(post.delivery)?.let { return it }
        }
        return null
    }

    private fun log(line: String) {
        logs.add(line)
        while (logs.size > 100) logs.removeAt(0)
    }

    private companion object {
        const val HOME = Config.BGM_HOST
        const val MAX_IMAGE_BYTES = 50 * 1024 * 1024 // upload server's image cap
        const val MAX_FILE_BYTES = 200 * 1024 * 1024 // upload server's file cap
        const val MAX_VOICE_SECONDS = 600 // safety cap on a single recording
    }

    // No onCleared: the repository is an app-scoped singleton — its WebSocket is
    // quiesced by setForeground(false), not torn down with the ViewModel.
}
