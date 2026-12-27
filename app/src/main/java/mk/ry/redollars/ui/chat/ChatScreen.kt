package mk.ry.redollars.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.TextButton
import kotlinx.coroutines.delay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import mk.ry.redollars.ui.theme.wallpaper
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TopAppBarDefaults
import coil3.compose.AsyncImage
import mk.ry.redollars.ui.render.avatarUrl
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.draw.shadow
import mk.ry.redollars.ui.theme.floatingSurface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ripple
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import mk.ry.redollars.net.visibleTo
import androidx.compose.runtime.rememberUpdatedState
import mk.ry.redollars.ChatViewModel
import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.net.WsUser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    onSend: (String) -> Unit,
    onOpenLogin: () -> Unit,
) {
    val connected by vm.connected.collectAsState()
    val offline by vm.offline.collectAsState()
    val syncFailed by vm.syncFailed.collectAsState()
    val retrySeconds by vm.retrySeconds.collectAsState()
    var focusRequest by remember { mutableIntStateOf(0) }
    val onlineCount by vm.onlineCount.collectAsState()
    val window by vm.messageWindow.collectAsState()
    val typingUsers by vm.typingUsers.collectAsState()
    val notifications by vm.notifications.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val onlineUsers by vm.onlineUsers.collectAsState()
    var showDebug by rememberSaveable { mutableStateOf(false) }
    var showNotifications by rememberSaveable { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(false) }
    val dateScope = rememberCoroutineScope()
    val context = LocalContext.current
    if (showCalendar) HistoryDatePicker(onDate = { selected ->
        dateScope.launch {
            val id = try {
                vm.firstOn(selected)
            } catch (_: Exception) {
                ensureActive()
                android.widget.Toast.makeText(context, "日期查询失败，请稍后重试", android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (id != null) vm.pendingJumpId = id
            else android.widget.Toast.makeText(context, "当天没有消息", android.widget.Toast.LENGTH_SHORT).show()
        }
    }, close = { showCalendar = false })
    val blocked by vm.blockedUsers.collectAsState()
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var showListen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm) {
        vm.openListen.collect { open ->
            if (open) {
                showListen = true
                vm.openListen.value = false
            }
        }
    }
    var showGallery by rememberSaveable { mutableStateOf(false) }
    var showBlockManager by rememberSaveable { mutableStateOf(false) }

    // Reuse the decoded photo for the settings preview.
    val backdrop = Modifier.wallpaper(vm.wallpaper)
    Scaffold(
        modifier = backdrop,
        containerColor = Color.Transparent,
        topBar = {
            ChatTopBar(
                avatar = vm.session?.avatar,
                onSettings = { vm.showAccount = true },
                connected = connected,
                offline = offline,
                syncFailed = syncFailed,
                retrySeconds = retrySeconds,
                onRetry = vm::retryConnection,
                onlineCount = onlineCount,
                notificationCount = notifications.size,
                debugOn = showDebug,
                onToggleDebug = { showDebug = !showDebug },
                onSearch = { showSearch = true },
                onCalendar = { showCalendar = true },
                onListen = { showListen = true },
                onGallery = { showGallery = true },
                onBlockManager = { showBlockManager = true },
                onNotifications = { if (vm.authReady) showNotifications = true else onOpenLogin() },
                // Logged in: open the account sheet (status + logout). Logged out: the
                // login WebView, as before.
                onAccount = { if (vm.session != null) vm.showAccount = true else onOpenLogin() },
            )
        },
        bottomBar = {
            ChatComposer(
                value = vm.composerValue,
                onValueChange = vm::onComposerChanged,
                uid = vm.session?.uid,
                sending = vm.sending,
                uploading = vm.uploading,
                onCancelUpload = vm::cancelUpload,
                restoring = vm.restoring && !vm.waitingForNetwork,
                onRetryRecovery = if (vm.recoveryFailed) vm::retryRecovery else null,
                waitingForNetwork = vm.waitingForNetwork,
                // Diagnostic statuses (post/edit pipeline, internal ids) only surface
                // when the debug panel is enabled.
                status = if (vm.restoring || (vm.sendStatusIsDebug && !showDebug)) null else vm.sendStatus,
                focusRequest = focusRequest,
                onJumpTo = { vm.pendingJumpId = it },
                replyTo = vm.replyTo,
                onCancelReply = vm::cancelReply,
                editing = vm.editing != null,
                onCancelEdit = vm::cancelEdit,
                mentionCandidates = vm.mentionCandidates,
                onPickMention = vm::pickMention,
                onInsertSmiley = vm::insertSmiley,
                favorites = favorites,
                onPickSticker = vm::insertSticker,
                onUploadFavorite = vm::uploadFavorite,
                onRemoveFavorite = vm::removeFavorite,
                onAttachImages = vm::attachImages,
                onAttachFile = vm::attachFile,
                recordingVoice = vm.recordingVoice,
                recordSeconds = vm.recordSeconds,
                voiceDraft = vm.voiceDraft.takeIf { vm.editing == null },
                onStartVoice = vm::startVoiceRecording,
                onStopVoice = vm::stopVoiceRecording,
                onCancelVoice = vm::cancelVoiceRecording,
                onSend = onSend,
                onLogin = onOpenLogin,
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            ListenStrip(vm) { showListen = true }
            AnimatedVisibility(visible = showDebug) {
                DebugPanel(vm.logs, connected, onlineCount, vm.session)
            }
            MessageList(
                liveMessages = window.visible,
                blocked = blocked,
                fetchContext = vm::historyContext,
                restoring = vm.restoring,
                oldestId = window.oldestId,
                ownUid = vm.session?.uid,
                canModify = vm.authReady,
                onlineUsers = onlineUsers,
                onShowProfile = { vm.profileUid = it },
                onMention = { vm.mentionUser(it.uid, it.nickname); focusRequest++ },
                historyFailed = vm.historyFailed,
                historyExhausted = window.oldestId != null && window.oldestId == vm.exhaustedAt,
                loadingOlder = vm.loadingOlder,
                onLoadOlder = vm::loadOlder,
                onReact = vm::toggleReaction,
                onReply = { vm.startReply(it); focusRequest++ },
                onEdit = { vm.startEdit(it); focusRequest++ },
                onDelete = vm::deleteMessage,
                onJumpTo = { vm.pendingJumpId = it },
                jumpToId = vm.pendingJumpId,
                onJumpHandled = { vm.pendingJumpId = null },
                typingUsers = typingUsers,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (showSearch) {
        SearchSheet(
            search = vm::searchMessages,
            blocked = blocked,
            onOpen = { showSearch = false; vm.pendingJumpId = it },
            onDismiss = { showSearch = false },
        )
    }
    if (showListen) {
        ListenSheet(vm, onDismiss = { showListen = false }, onLogin = {
            showListen = false
            onOpenLogin()
        })
    }
    if (showGallery) {
        GallerySheet(fetch = vm::fetchGallery, blocked = blocked, onDismiss = { showGallery = false })
    }
    if (showBlockManager) {
        val localBlocked by vm.localBlockedUsers.collectAsState()
        val siteBlocked by vm.siteBlockedUsers.collectAsState()
        val siteUnblocked by vm.siteUnblockedUsers.collectAsState()
        BlockManagerSheet(
            localBlocked = localBlocked,
            siteBlocked = siteBlocked,
            siteUnblocked = siteUnblocked,
            onUnblockLocal = vm::unblockLocal,
            onSetSiteUnblocked = vm::setSiteUnblocked,
            loadProfile = vm::loadProfile,
            onDismiss = { showBlockManager = false },
        )
    }

    if (vm.showAccount) {
        val reminder by vm.reminderPreference.collectAsState()
        AccountSheet(
            realtime = reminder.requested,
            onRealtime = vm::toggleRealtime,
            session = vm.session,
            wallpaper = vm.wallpaper,
            backdrop = backdrop,
            mode = vm.themeMode,
            onMode = vm::selectMode,
            dynamicColor = vm.dynamicColor,
            onToggleColor = vm::toggleDynamicColor,
            chatSize = vm.chatSize,
            onSize = vm::selectChatSize,
            onBlockManager = { vm.showAccount = false; showBlockManager = true },
            onLogout = vm::logout,
            onDismiss = { vm.showAccount = false },
        )
    }

    vm.profileUid?.let { uid ->
        // The profile button toggles the RD (app-local) list only; Bangumi-side
        // blocks are managed in the 屏蔽管理 sheet.
        val localBlocked by vm.localBlockedUsers.collectAsState()
        UserProfileSheet(
            uid = uid,
            online = uid in onlineUsers,
            blocked = uid in localBlocked,
            canBlock = uid != vm.session?.uid,
            onToggleBlock = { vm.toggleBlock(uid) },
            loadProfile = vm::loadProfile,
            onDismiss = { vm.profileUid = null },
        )
    }

    if (showNotifications) {
        NotificationsSheet(
            notifications = notifications,
            onOpen = { item ->
                showNotifications = false
                vm.openNotification(item)
            },
            onMarkAllRead = vm::markAllNotificationsRead,
            onDismiss = { showNotifications = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatTopBar(
    avatar: String?,
    onSettings: () -> Unit,
    connected: Boolean,
    offline: Boolean,
    syncFailed: Boolean,
    retrySeconds: Int,
    onRetry: () -> Unit,
    onlineCount: Int,
    notificationCount: Int,
    debugOn: Boolean,
    onToggleDebug: () -> Unit,
    onSearch: () -> Unit,
    onCalendar: () -> Unit,
    onListen: () -> Unit,
    onGallery: () -> Unit,
    onBlockManager: () -> Unit,
    onNotifications: () -> Unit,
    onAccount: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val width = LocalWindowInfo.current.containerSize.width
    val compact = with(LocalDensity.current) { width.toDp() < 250.dp + 108.sp.toDp() }
    TopAppBar(
        modifier = Modifier.windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .shadow(2.dp, RoundedCornerShape(28.dp)),
        windowInsets = WindowInsets(0),
        expandedHeight = 56.dp,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.floatingSurface),
        navigationIcon = {
            IconButton(onClick = onAccount, modifier = Modifier.padding(start = 2.dp)) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    if (avatar.isNullOrBlank()) {
                        Icon(Icons.Filled.AccountCircle, "账号", tint = cs.primary)
                    } else {
                        AsyncImage(avatarUrl(avatar), "账号", contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize())
                    }
                }
            }
        },
        title = {
            Column(Modifier.clip(RoundedCornerShape(8.dp)).then(
                if (!offline && (retrySeconds > 0 || syncFailed)) Modifier.clickable(onClickLabel = "重试连接或同步", onClick = onRetry)
                else Modifier
            )) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = cs.primary)) { append("Re:") }
                        append("Dollars")
                    },
                    maxLines = 1,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, letterSpacing = (-0.5).sp),
                    fontWeight = FontWeight.Bold,
                )
                StatusLine(connected, onlineCount, retrySeconds, offline, syncFailed)
            }
        },
        actions = {
            IconButton(onClick = onListen, modifier = Modifier.size(44.dp)) {
                MusicGlyph()
            }
            if (!compact) IconButton(onClick = onSearch, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Filled.Search, contentDescription = "搜索")
            }
            IconButton(onClick = onNotifications, modifier = Modifier.size(44.dp)) {
                BadgedBox(
                    badge = {
                        if (notificationCount > 0) {
                            Badge { Text(if (notificationCount > 99) "99+" else "$notificationCount") }
                        }
                    },
                ) {
                    Icon(Icons.Filled.Notifications, contentDescription = "通知")
                }
            }
            Box {
                var showMenu by remember { mutableStateOf(false) }
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                }
                DropdownMenu(shape = RoundedCornerShape(20.dp), expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (compact) DropdownMenuItem(
                        text = { Text("搜索") },
                        onClick = { showMenu = false; onSearch() },
                    )
                    DropdownMenuItem(
                        text = { Text("按日期跳转") },
                        onClick = { showMenu = false; onCalendar() },
                    )
                    DropdownMenuItem(
                        text = { Text("图片墙") },
                        onClick = {
                            showMenu = false
                            onGallery()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("屏蔽管理") },
                        onClick = {
                            showMenu = false
                            onBlockManager()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("外观与账号") },
                        onClick = { showMenu = false; onSettings() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (debugOn) "隐藏调试信息" else "调试信息") },
                        onClick = {
                            showMenu = false
                            onToggleDebug()
                        },
                    )
                }
            }
        },
    )
}

@Composable
private fun StatusLine(connected: Boolean, onlineCount: Int, retrySeconds: Int, offline: Boolean, syncFailed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (connected && !syncFailed && !offline) Color(0xFF30BE90) else Color(0xFFFF9F0A)),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = when {
                offline -> "离线 · 等待网络"
                connected && syncFailed -> "同步失败 · 重试"
                connected -> "$onlineCount 人在线"
                retrySeconds > 0 -> "${retrySeconds}s 后重连 · 重试"
                else -> "正在连接…"
            },
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MessageList(
    liveMessages: List<MessageDto>,
    blocked: Set<Long>,
    fetchContext: suspend (Long) -> mk.ry.redollars.net.HistoryPage?,
    restoring: Boolean,
    oldestId: Long?,
    ownUid: Long?,
    canModify: Boolean,
    onlineUsers: Set<Long>,
    onShowProfile: (Long) -> Unit,
    onMention: (MessageDto) -> Unit,
    loadingOlder: Boolean,
    historyFailed: Boolean,
    historyExhausted: Boolean,
    onLoadOlder: () -> Unit,
    onReact: (Long, String) -> Unit,
    onReply: (MessageDto) -> Unit,
    onEdit: (MessageDto) -> Unit,
    onDelete: (Long) -> Unit,
    onJumpTo: (Long) -> Unit,
    jumpToId: Long?,
    onJumpHandled: () -> Unit,
    typingUsers: List<WsUser>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val liveState = rememberLazyListState()
    val archiveState = rememberLazyListState()
    val history = remember(ownUid) { HistoryNavigation(fetchContext) }
    val page = history.page
    val archive = page != null
    val messages = remember(page, blocked, liveMessages) {
        page?.messages?.mapNotNull { it.visibleTo(blocked) } ?: liveMessages
    }
    val listState = if (archive) archiveState else liveState
    val atBottom by remember(listState) { derivedStateOf { !listState.canScrollForward } }
    val store = remember(ownUid) { ReadingStore(context, ownUid) }
    val saved = remember(store) { store.load() }
    var lastReadId by remember(store) { mutableStateOf(saved.read.takeIf { it > 0 }) }
    var initialized by remember(store) { mutableStateOf(false) }
    var pinned by remember(store) { mutableStateOf(true) }
    var restoreId by remember(store) { mutableStateOf(saved.id.takeIf { it > 0 }) }
    var highlight by remember { mutableStateOf<Long?>(null) }
    val target = jumpToId ?: restoreId
    val newest = liveMessages.lastOrNull()?.id
    val historyHeader = page?.before ?: (loadingOlder || historyFailed || historyExhausted)
    val liveHeader by rememberUpdatedState(loadingOlder || historyFailed || historyExhausted)
    val unread = remember(liveMessages, lastReadId, ownUid) {
        unreadMessages(liveMessages, lastReadId, ownUid)
    }
    val firstUnread = unread.firstOrNull()?.id
    fun clearTarget() {
        restoreId = null
        onJumpHandled()
    }
    fun latest() {
        history.reset()
        clearTarget()
        pinned = true
        initialized = true
        scope.launch {
            androidx.compose.runtime.withFrameNanos { }
            liveState.scrollToItem(liveMessages.lastIndex.coerceAtLeast(0) + if (liveHeader) 1 else 0,
                liveState.layoutInfo.viewportSize.height)
        }
    }
    androidx.activity.compose.BackHandler(archive || history.loading || history.error != null) {
        history.reset()
        clearTarget()
        if (!initialized) latest()
    }
    LaunchedEffect(highlight) {
        delay(1600)
        highlight = null
    }
    LaunchedEffect(store, restoring, newest != null, target) {
        if (initialized || newest == null || (!restoring && target != null)) return@LaunchedEffect
        liveState.scrollToItem(liveMessages.lastIndex + if (liveHeader) 1 else 0, liveState.layoutInfo.viewportSize.height)
        if (!restoring) initialized = true
    }

    val index = remember(messages, target) { if (target == null) -1 else messages.indexOfFirst { it.id == target } }
    val inLive = remember(liveMessages, target) { target != null && liveMessages.any { it.id == target } }
    LaunchedEffect(store, restoring, target, index, archive, inLive, historyHeader, oldestId != null) {
        if (target == null || restoring) return@LaunchedEffect
        if (jumpToId == null && oldestId == null) {
            // Give Room a chance to restore an offline anchor before fetching context.
            delay(400)
        }
        when {
            index >= 0 -> {
                if (!archive) pinned = false
                val viewport = snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
                val offset = if (jumpToId == null) saved.offset else -viewport / 5
                val row = index + if (historyHeader) 1 else 0
                if (!initialized || jumpToId == null || archive) listState.scrollToItem(row, offset)
                else listState.animateScrollToItem(row, offset)
                if (jumpToId != null) highlight = target
                history.error = null
                initialized = true
                if (!archive) pinned = !listState.canScrollForward
                clearTarget()
            }
            inLive -> history.reset()
            page?.messages?.any { it.id == target } == true -> {
                android.widget.Toast.makeText(context, "消息已被屏蔽", android.widget.Toast.LENGTH_SHORT).show()
                history.reset()
                clearTarget()
            }
            else -> history.load(target)
        }
    }
    LaunchedEffect(listState, store, target) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) {
                if (!archive) pinned = false
                if (target != null) history.cancelRequest()
                clearTarget()
                initialized = true
            }
        }
    }
    LaunchedEffect(store, initialized, target, archive, restoring) {
        if (!initialized || target != null || restoring) return@LaunchedEffect
        snapshotFlow {
            if (!listState.isScrollInProgress && !archive && !listState.canScrollForward) {
                readingPoint(listState, (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.key as? Long)
                    ?: lastReadId ?: 0L, true)
            } else readingPoint(listState, lastReadId ?: 0L, !archive)
        }.collect { point ->
            if (point != null && (point.id == 0L || archive || !pinned)) {
                if (point.id == 0L) {
                    pinned = true
                    lastReadId = point.read
                }
                store.save(point)
            }
        }
    }

    LaunchedEffect(liveState, target, archive, historyFailed, oldestId, loadingOlder, store) {
        if (archive || target != null || historyFailed || loadingOlder || oldestId == null || liveMessages.isEmpty()) return@LaunchedEffect
        snapshotFlow { initialized && liveState.firstVisibleItemIndex <= 3 }
            .filter { it }.collect { onLoadOlder() }
    }

    LaunchedEffect(store, archive, target) {
        if (archive || target != null) return@LaunchedEffect
        snapshotFlow {
            val info = liveState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            if (!initialized || !pinned || liveState.isScrollInProgress ||
                !liveState.canScrollForward || last == null) null
            else Triple(info.totalItemsCount, info.viewportSize.height, last.offset + last.size)
        }.collect { layout ->
            if (layout != null && pinned && !liveState.isScrollInProgress)
                liveState.scrollToItem(layout.first - 1, layout.second)
        }
    }

    val cs = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 6.dp),
        ) {
            if (!archive && messages.isEmpty() && !historyHeader && oldestId != null) {
                item(key = "filtered") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = onLoadOlder) { Text("当前记录均已屏蔽，加载更早消息") }
                    }
                }
            }
            if (page?.before == true) {
                item(key = "context-start") {
                    TextButton(modifier = Modifier.fillMaxWidth(), enabled = !history.loading,
                        onClick = {
                            scope.launch {
                                // At index zero the stable key is the button, not the message.
                                // Move the anchor to the first message before prepending.
                                if (listState.firstVisibleItemIndex == 0 && messages.isNotEmpty()) {
                                    listState.scrollToItem(1)
                                }
                                history.load(page.messages.first().id, true)
                            }
                        }) {
                        Text("加载更早消息")
                    }
                }
            } else if (!archive && historyHeader) {
                item(key = "history-spinner") {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        when {
                            loadingOlder -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            historyFailed -> TextButton(onClick = onLoadOlder) { Text("加载失败，点击重试") }
                            else -> Text("已到最早的消息", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            itemsIndexed(messages, key = { _, m -> m.id }) { i, m ->
                val prev = messages.getOrNull(i - 1)
                val next = messages.getOrNull(i + 1)
                if (prev == null || !sameDay(prev.timestamp, m.timestamp)) {
                    DayDivider(m.timestamp)
                }
                if (m.id == firstUnread) {
                    Box(Modifier.fillMaxWidth().background(cs.primaryContainer).padding(4.dp),
                        contentAlignment = Alignment.Center) {
                        Text("以下是新消息", style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer)
                    }
                }
                val tint by animateColorAsState(
                    if (highlight == m.id) cs.primary.copy(alpha = .19f) else Color.Transparent,
                    animationSpec = tween(260),
                )
                val first = m.id == firstUnread || !groupable(prev, m)
                val last = (firstUnread != null && next?.id == firstUnread) || !groupable(m, next)
                val own = ownUid == m.uid
                MessageRow(
                    modifier = Modifier.background(tint),
                    m = m,
                    isOwn = own,
                    firstInGroup = first,
                    lastInGroup = last,
                    showTime = if (own) last || next?.timestamp?.div(60) != m.timestamp / 60
                        else first || prev?.timestamp?.div(60) != m.timestamp / 60,
                    ownUid = ownUid,
                    canModify = canModify,
                    online = m.uid in onlineUsers,
                    onShowProfile = onShowProfile,
                    onMention = { onMention(m) },
                    onReact = { emoji -> onReact(m.id, emoji) },
                    onReply = { onReply(m) },
                    onEdit = { onEdit(m) },
                    onDelete = { onDelete(m.id) },
                    onJumpTo = onJumpTo,
                )
            }
            if (page?.after == true) {
                item(key = "context-end") {
                    TextButton(modifier = Modifier.fillMaxWidth(), enabled = !history.loading,
                        onClick = { scope.launch { history.load(page.messages.last().id, false) } }
                    ) { Text("加载后续消息") }
                }
            }
        }
        if (history.loading || history.error != null) {
            Surface(Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
                shape = CircleShape, shadowElevation = 3.dp, color = cs.surfaceContainerHigh) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(history.error ?: "正在定位…",
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelMedium)
                    if (history.error != null && target != null) TextButton(onClick = {
                        scope.launch { history.load(target) }
                    }) { Text("重试") }
                }
            }
        }
        if (oldestId == null && !archive && target == null) {

            Text("等待聊天消息…", Modifier.align(Alignment.Center),
                color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }

        // Typing indicator floats over the list (FloatingUI.tsx parity): it must never
        // resize the LazyColumn viewport, or its appearance shoves the pinned bottom
        // message up and back down on every keystroke burst.
        AnimatedVisibility(
            visible = typingUsers.isNotEmpty(),
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 6.dp),
        ) {
            TypingIndicator(typingUsers)
        }

        AnimatedVisibility(
            visible = archive || history.error != null || (!atBottom && initialized),
            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.8f, animationSpec = tween(150)),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.8f, animationSpec = tween(120)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 12.dp),
        ) {
            ScrollToBottomButton(
                unreadCount = unread.size,
                onClick = { latest() },
                onFirstUnread = firstUnread?.let { id -> { onJumpTo(id) } },
            )
        }
    }
}

@Composable
private fun DayDivider(timestampSec: Long) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = dayLabel(timestampSec),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ScrollToBottomButton(
    unreadCount: Int,
    onClick: () -> Unit,
    onFirstUnread: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier.size(48.dp).combinedClickable(
            interactionSource = interactions,
            indication = null,
            role = Role.Button,
            onClick = onClick,
            onLongClickLabel = if (onFirstUnread != null) "跳到第一条未读消息" else null,
            onLongClick = onFirstUnread,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = cs.surfaceContainerHigh,
            contentColor = cs.primary,
            shape = CircleShape,
            shadowElevation = 4.dp,
            modifier = Modifier.size(44.dp),
        ) {
            // Keep the ripple inside the round surface without clipping the badge or shadow.
            Box(Modifier.indication(interactions, ripple()), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = "跳转到最新消息",
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        if (unreadCount > 0) {
            Badge(
                modifier = Modifier.align(Alignment.TopCenter).offset(y = (-6).dp)
                    .border(2.dp, cs.surfaceContainerHigh, CircleShape),
                containerColor = cs.primary,
                contentColor = cs.onPrimary,
            ) {
                Text(if (unreadCount > 99) "99+" else unreadCount.toString(),
                    Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Consecutive messages from the same author within 300s render as one bubble group. */
private fun groupable(a: MessageDto?, b: MessageDto?): Boolean {
    if (a == null || b == null) return false
    return a.uid == b.uid && sameDay(a.timestamp, b.timestamp) && (b.timestamp - a.timestamp) in 0..300
}

private fun sameDay(a: Long, b: Long): Boolean {
    val zone = ZoneId.systemDefault()
    return Instant.ofEpochSecond(a).atZone(zone).toLocalDate() ==
        Instant.ofEpochSecond(b).atZone(zone).toLocalDate()
}

private val WEEKDAYS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val DAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd")

/** Mirrors format.ts formatDate(_, 'label'): 今天 / 昨天 / 周X / yyyy-MM-dd. */
private fun dayLabel(timestampSec: Long): String {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochSecond(timestampSec).atZone(zone).toLocalDate()
    val diff = ChronoUnit.DAYS.between(date, LocalDate.now(zone))
    return when {
        diff == 0L -> "今天"
        diff == 1L -> "昨天"
        diff in 2..6 -> WEEKDAYS[date.dayOfWeek.value - 1]
        else -> date.format(DAY_FMT)
    }
}
