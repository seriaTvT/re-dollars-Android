package mk.ry.redollars.ui.chat

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import mk.ry.redollars.ChatViewModel
import mk.ry.redollars.listen.*
import mk.ry.redollars.ui.render.avatarUrl

@Composable
internal fun MusicGlyph() {
    val tint = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(23.dp).semantics { contentDescription = "一起听" }) {
        val u = size.width / 24
        for ((x, y) in listOf(8 to 18, 19 to 15)) {
            drawCircle(tint, 3.4f*u, Offset((x-2.4f)*u, y*u))
            drawLine(tint, Offset(x*u, (y-12)*u), Offset(x*u, y*u), 2*u, StrokeCap.Round)
        }
        drawLine(tint, Offset(8*u, 6*u), Offset(19*u, 3*u), 2.5f*u, StrokeCap.Round)
    }
}

@Composable
private fun JoinButton(vm: ChatViewModel) {
    val listening by vm.listen.listening.collectAsState()
    val joined = listening == Listening.PLAYING
    FilledTonalIconButton(onClick = vm::toggleListening, enabled = !vm.recordingVoice) {
        if (joined) {
            Row(Modifier.semantics { contentDescription = "暂停收听" }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(2) { Box(Modifier.size(4.dp, 16.dp).background(LocalContentColor.current, CircleShape)) }
            }
        } else Icon(Icons.Default.PlayArrow, if (listening == Listening.PAUSED) "恢复收听" else "加入收听")
    }
}

@Composable
internal fun ListenStrip(vm: ChatViewModel, open: () -> Unit) {
    val listening by vm.listen.listening.collectAsState()
    val joined = listening == Listening.PLAYING
    if (listening == Listening.OFF) return
    val snapshot by vm.listen.snapshot.collectAsState()
    val track = snapshot?.state?.current
    val error by vm.listen.playbackError.collectAsState()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Artwork(track, 36)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(track?.title ?: "等待点歌", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge)
                    Text(if (!joined) "已暂停 · 恢复后跟随房间" else if (track?.youtubeVideoId() != null) "打开一起听观看 YouTube" else error ?: track?.subtitle ?: "一起听", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                JoinButton(vm)
                IconButton(onClick = { vm.listen.setJoined(false) }) {
                    Icon(Icons.Default.Close, "结束收听")
                }
            }
            snapshot?.let { Timeline(it, false) }
        }
    }
}

@Composable
private fun Artwork(track: Track?, size: Int) {
    Box(Modifier.size(size.dp).clip(RoundedCornerShape((size / 4).dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        MusicGlyph()
        track?.artwork()?.let { url ->
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
private fun Timeline(snapshot: Snapshot, labels: Boolean) {
    val duration = snapshot.state.current?.durationMs ?: return
    val now by produceState(SystemClock.elapsedRealtime(), snapshot) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(500)
        }
    }
    val pos = snapshot.position(now)
    LinearProgressIndicator(progress = { pos.toFloat() / duration.coerceAtLeast(1) },
        modifier = Modifier.fillMaxWidth().height(if (labels) 4.dp else 2.dp))
    if (labels) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(clock(pos), style = MaterialTheme.typography.labelSmall)
        Text(clock(duration), style = MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ListenSheet(vm: ChatViewModel, onDismiss: () -> Unit, onLogin: () -> Unit) {
    val room = vm.listen
    val snap by room.snapshot.collectAsState()
    val audience by room.audience.collectAsState()
    val listening by room.listening.collectAsState()
    val joined = listening == Listening.PLAYING
    val error by room.playbackError.collectAsState()
    val failed by room.loadError.collectAsState()
    val state = snap?.state
    val current = state?.current
    val queue = state?.queue.orEmpty()
    val cs = MaterialTheme.colorScheme
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var add by rememberSaveable { mutableStateOf(false) }
    val video by room.readyVideo.collectAsState()
    var watching by rememberSaveable { mutableStateOf(false) }
    val hasVideo = current?.youtubeVideoId() != null
    LaunchedEffect(joined, hasVideo) {
        if (!joined || !hasVideo) watching = false
    }
    var details by remember { mutableStateOf<Track?>(null) }
    var pending by remember { mutableStateOf<RoomAction?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var history by remember(current?.id) { mutableStateOf(emptyList<Track>()) }
    var offset by remember(current?.id) { mutableIntStateOf(0) }
    var more by remember(current?.id) { mutableStateOf(true) }
    var retry by remember(current?.id) { mutableIntStateOf(0) }
    var historyFailed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val offline by vm.offline.collectAsState()
    val uriHandler = LocalUriHandler.current
    fun openSource(track: Track) {
        val live = room.snapshot.value?.takeIf { it.state.current?.id == track.id }
        val page = track.sourcePage(live?.position(SystemClock.elapsedRealtime()) ?: 0) ?: return
        try {
            uriHandler.openUri(page)
            if (room.joined) room.pause()
        } catch (_: IllegalArgumentException) {
            vm.roomNotice = "没有可打开链接的应用"
        }
    }
    LaunchedEffect(offline) {
        while (!offline) {
            if (!room.joined) room.refresh()
            delay(30_000)
        }
    }
    LaunchedEffect(vm.roomActionVersion) {
        if (vm.roomActionVersion > 0 && vm.roomNotice in listOf("点歌成功", "操作成功")) {
            tab = 0
            filter = ""
            searching = false
            delay(3000)
            if (vm.roomNotice in listOf("点歌成功", "操作成功")) vm.roomNotice = null
        }
    }
    var loadedPage by remember(current?.id) { mutableIntStateOf(-1) }
    LaunchedEffect(tab, current?.id, retry, offline) {
        if (tab != 1 || loadedPage == retry || offline) return@LaunchedEffect
        loading = true
        historyFailed = false
        try {
            val from = if (retry == 0) 0 else offset
            val page = room.history(from)
            val oldCount = history.size
            history = (if (from == 0) page else history + page).distinctBy { it.id }
            offset = from + page.size
            more = page.size == 20 && history.size > oldCount
            loadedPage = retry
        } catch (_: Exception) {
            ensureActive()
            historyFailed = true
        } finally { loading = false }
    }
    ModalBottomSheet(onDismissRequest = onDismiss,
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val landscape = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 540
        val compact = searching && tab != 2 && WindowInsets.isImeVisible
        val container = if (landscape) Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            else Modifier.fillMaxWidth().fillMaxHeight(.85f)
        Column(container.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MusicGlyph()
                Text("一起听", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                FilledTonalButton(onClick = {
                    if (vm.authReady) { vm.roomNotice = null; add = true } else onLogin()
                }, enabled = !vm.roomBusy) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Text("点歌")
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "收起一起听") }
            }
            if (!compact) Spacer(Modifier.height(12.dp))
            if (!compact) Surface(shape = RoundedCornerShape(22.dp), color = cs.primaryContainer.copy(alpha = .55f)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = current != null,
                            onClickLabel = "歌曲详情") { details = current }) { Artwork(current, 54) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(current?.title ?: if (state == null) "正在获取房间状态…" else "等待点歌",
                                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(current?.subtitle ?: "加入后自动跟随房间播放", style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurfaceVariant)
                        }
                        JoinButton(vm)
                    }
                    if (current != null) {
                        Spacer(Modifier.height(12.dp))
                        snap?.let { Timeline(it, true) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (joined) "已加入" else if (listening == Listening.PAUSED) "已暂停" else "未加入", style = MaterialTheme.typography.labelMedium, color = cs.primary)
                        if (listening != Listening.OFF) TextButton(onClick = { room.setJoined(false) }) { Text("退出") }
                        Spacer(Modifier.weight(1f))
                        if (current?.sourcePage() != null) {
                            TextButton(onClick = { openSource(current) }) { Text(if (current.source == "youtube") "按进度打开" else "原站") }
                        }
                        if (vm.authReady && current != null) {
                            TextButton(onClick = { pending = RoomAction.Skip(current) }, enabled = !vm.roomBusy && !offline) {
                                Text("全房间切歌")
                            }
                        }
                    }
                    if (joined) {
                        val volume by room.volume.collectAsState()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("音量", style = MaterialTheme.typography.labelMedium)
                            Slider(value = volume, onValueChange = { room.volume.value = it },
                                onValueChangeFinished = vm::saveListenVolume,
                                modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                            Text("${(volume * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (hasVideo) {
                        if (joined) {
                            FilledTonalButton(onClick = { watching = true },
                                enabled = !offline && video != null && video == state.videoKey(),
                                modifier = Modifier.fillMaxWidth()) {
                                Text(if (video == null) "正在同步房间…" else "打开 YouTube 播放器")
                            }
                        } else Text("加入后可在应用内同步观看", style = MaterialTheme.typography.bodySmall)
                    }
                    val note = error ?: if (current != null && !hasVideo && current.audioUrl() == null) "此曲暂不支持原生播放" else null
                    if (note != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(note, Modifier.weight(1f), color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        if (joined && !offline && current?.audioUrl() != null) TextButton(onClick = room::resync) { Text("重新同步") }
                    }
                }
            }
            if (offline) Text("离线 · 等待联网后同步房间", style = MaterialTheme.typography.bodySmall)
            else if (failed) TextButton(onClick = { room.refresh(force = true) }) { Text("房间状态更新失败，点击重试") }
            if (vm.roomBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!add) vm.roomNotice?.let {
                Text(it, Modifier.padding(top = 8.dp).clickable { vm.roomNotice = null }, color = cs.primary,
                    style = MaterialTheme.typography.labelLarge)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("队列 ${queue.size}", "历史", "听众 ${audience.count}").forEachIndexed { index, label ->
                    val selected = tab == index
                    Surface(shape = CircleShape, color = if (selected) cs.primary else cs.surfaceContainerHigh,
                        modifier = Modifier.weight(1f), onClick = { tab = index }) {
                        Box(Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                            Text(label, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                if (tab != 2) IconButton(modifier = Modifier.size(36.dp), onClick = {
                    searching = !searching
                    filter = ""
                }) {
                    Icon(if (searching) Icons.Default.Close else Icons.Default.Search,
                        if (searching) "关闭筛选" else "筛选曲目", modifier = Modifier.size(20.dp))
                }
            }
            if (searching && tab != 2) {
                OutlinedTextField(value = filter, onValueChange = { filter = it }, singleLine = true,
                    placeholder = { Text(if (tab == 1) "筛选已加载的历史记录" else "歌名、歌手或点播人") },
                    shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
            }
            val tracks = if (tab == 0) queue else history
            val rows = remember(tracks, filter) {
                tracks.withIndex().filter { (_, t) -> t.matchesFilter(filter) }
            }
            val waits = remember(tracks) {
                tracks.runningFold(0L) { ms, track -> ms + track.durationMs.coerceAtLeast(0) }
            }
            key(tab) {
                val listSize = if (landscape) Modifier.height(260.dp) else Modifier.weight(1f)
                LazyColumn(listSize.fillMaxWidth()) {
                    if (tab == 2) {
                        itemsIndexed(audience.users) { _, user ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = user.id > 0) {
                                    onDismiss()
                                    vm.profileUid = user.id
                                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(avatarUrl(user.avatar, 'l'), null, Modifier.size(36.dp).clip(CircleShape))
                                Text(user.nickname, Modifier.padding(start = 12.dp))
                            }
                        }
                        if (audience.users.isEmpty()) item { Empty("暂无听众") }
                    } else {
                        itemsIndexed(rows, key = { _, entry -> entry.value.id }) { _, (i, t) ->
                            TrackRow(i, t, tab == 1, vm.authReady && !vm.roomBusy && !offline,
                                snap, waits[i], { details = t }) { pending = it }
                        }
                        if (rows.isEmpty() && tracks.isNotEmpty()) item { Empty("没有匹配的曲目") }
                        if (tab == 1 && offline) item { Empty("联网后可加载历史") }
                        else if (tab == 1 && loading) item { Empty("正在加载…") }
                        else if (tab == 1 && (more || historyFailed)) item {
                            TextButton(onClick = { retry++ }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (historyFailed) "加载失败，重试" else "加载更多")
                            }
                        } else if (tracks.isEmpty()) item { Empty(if (tab == 0) "队列空空，来点一首吧" else "暂无历史") }
                    }
                }
            }
        }
        val activeVideo = video
        if (watching && joined && !offline && current != null && activeVideo != null &&
            activeVideo == state.videoKey()) {
            RoomVideoDialog(room, activeVideo, current, openSource = { openSource(current) },
                dismiss = { watching = false })
        }
        if (add && vm.authReady) AddSong(vm) { add = false }
        details?.let { track ->
            AlertDialog(onDismissRequest = { details = null },
                title = { Text(track.title, maxLines = 4, overflow = TextOverflow.Ellipsis) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Artwork(track, 120)
                        Text(track.subtitle)
                        Text("时长 ${clock(track.durationMs)}")
                        if (track.sourcePage() != null) {
                            TextButton(onClick = { details = null; openSource(track) }) {
                                Text("在${track.sourceLabel}打开")
                            }
                        }
                        if (track.addedBy != null && track.addedBy.id > 0) {
                            TextButton(onClick = { details = null; onDismiss(); vm.profileUid = track.addedBy.id }) {
                                Text("查看点播人")
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } })
        }
        pending?.let { action ->
            val title = when (action) {
                is RoomAction.Skip -> "为所有人切掉《${action.track.title}》？"
                is RoomAction.Remove -> "移除《${action.track.title}》？"
                is RoomAction.Schedule -> "将《${action.track.title}》${placementLabel(action.placement)}？"
                else -> return@let
            }
            AlertDialog(onDismissRequest = { pending = null }, title = { Text(title) },
                text = { Text("此操作会改变所有听众的播放队列。") },
                confirmButton = { TextButton(onClick = { pending = null; vm.submitRoom(action) }) { Text("确认") } },
                dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } })
        }
    }
}

@Composable
private fun Empty(label: String) {
    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}

private fun placementLabel(value: String) = when (value) {
    "now" -> "立即播放"
    "next" -> "设为下一首"
    else -> "加入队尾"
}

@Composable
private fun TrackRow(index: Int, track: Track, history: Boolean, enabled: Boolean,
    snapshot: Snapshot?, ahead: Long, showDetails: () -> Unit, onAction: (RoomAction) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .clickable(onClickLabel = "歌曲详情", onClick = showDetails)
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((index + 1).toString(), Modifier.width(30.dp), style = MaterialTheme.typography.labelMedium, color = cs.primary)
        Artwork(track, 42)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(track.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(clock(track.durationMs), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            if (!history && snapshot != null) QueueWait(snapshot, ahead)
            else if (track.status == "skipped") Text("已切过", style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant)
        }
        if (enabled) Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "歌曲操作") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                listOf("now", "next", "end").forEach { whenTo ->
                    if ((history || whenTo != "end") && (history || index > 0 || whenTo != "next")) {
                        DropdownMenuItem(text = { Text(placementLabel(whenTo)) }, onClick = {
                            menu = false
                            onAction(RoomAction.Schedule(track, whenTo, fromHistory = history))
                        })
                    }
                }
                if (!history) DropdownMenuItem(text = { Text("移出队列", color = cs.error) }, onClick = {
                    menu = false
                    onAction(RoomAction.Remove(track))
                })
            }
        }
    }
}

@Composable
private fun AddSong(vm: ChatViewModel, close: () -> Unit) {
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var input by rememberSaveable { mutableStateOf("") }
    var duration by rememberSaveable { mutableStateOf("") }
    var joinAfter by rememberSaveable { mutableStateOf(false) }
    val mode by vm.listen.listening.collectAsState()
    val progress by vm.roomUploadProgress.collectAsState()
    val youtube = uri == null && youtubeInput(input)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        if (it != null) { uri = it; input = ""; vm.roomNotice = null }
    }
    val initial = rememberSaveable { vm.roomActionVersion }
    LaunchedEffect(vm.roomActionVersion) { if (initial != vm.roomActionVersion) close() }
    AlertDialog(onDismissRequest = { if (!vm.roomBusy) close() }, title = { Text("点歌") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (uri == null) "支持网易云音乐、哔哩哔哩和 YouTube" else "仅上传有权分享的音频，最长 20 分钟。")
            OutlinedTextField(value = input, onValueChange = { input = it; vm.roomNotice = null }, enabled = !vm.roomBusy,
                label = { Text(if (uri == null) "歌曲链接" else "曲名（默认使用文件名）") }, maxLines = 3)
            if (youtube) {
                OutlinedTextField(value = duration, onValueChange = { duration = it; vm.roomNotice = null },
                    label = { Text("视频时长（分:秒）") }, placeholder = { Text("03:45") },
                    singleLine = true, enabled = !vm.roomBusy)
                Text("时长用于同步进度。YouTube 仅在播放器可见时播放。", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(enabled = !vm.roomBusy, onClick = {
                if (uri == null) picker.launch("audio/*") else { uri = null; input = "" }
            }) { Text(if (uri == null) "选择本地音频" else "改用链接") }
            if (mode != Listening.PLAYING && !vm.recordingVoice) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !vm.roomBusy) { joinAfter = !joinAfter }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = joinAfter, onCheckedChange = null, enabled = !vm.roomBusy)
                    Text("点歌成功后加入收听", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (vm.roomBusy) {
                val percent = progress
                if (percent == null || percent >= 100) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    Text("正在上传 $percent%", style = MaterialTheme.typography.labelMedium)
                }
            }
            vm.roomNotice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        TextButton(enabled = !vm.roomBusy && vm.authReady && (uri != null || input.isNotBlank()), onClick = {
            val audio = uri
            if (audio == null) vm.submitLink(input, duration, joinAfter) else vm.orderAudio(audio, input, joinAfter)
        }) { Text(if (uri == null) "加入队列" else "上传并点歌") }
    }, dismissButton = {
        if (progress != null) {
            TextButton(onClick = vm::cancelRoomUpload) { Text("取消上传") }
        } else {
            TextButton(enabled = !vm.roomBusy, onClick = close) { Text("取消") }
        }
    })
}

@Composable
private fun QueueWait(snapshot: Snapshot, ahead: Long) {
    val now by produceState(SystemClock.elapsedRealtime(), snapshot) {
        while (true) {
            value = SystemClock.elapsedRealtime()
            delay(10_000)
        }
    }
    val minutes = (snapshot.waitMs(now, ahead) + 59_999) / 60_000
    Text(if (minutes <= 1) "即将播放" else "约 ${minutes} 分钟", style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary)
}
