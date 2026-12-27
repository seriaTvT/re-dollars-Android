package mk.ry.redollars.ui.chat

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import mk.ry.redollars.listen.*
import kotlin.math.roundToInt

@Composable
internal fun RoomVideoDialog(room: ListenRoom, video: VideoKey, track: Track,
                             openSource: () -> Unit, dismiss: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(context, video) {
        val noisy = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && room.readyVideo.value == video)
                    room.setJoined(false)
            }
        }
        ContextCompat.registerReceiver(context, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(noisy) }
    }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
            BoxWithConstraints(Modifier.safeDrawingPadding()) {
                val enoughSpace = maxWidth >= 200.dp && maxHeight >= 260.dp
                val tall = maxHeight >= 394.dp
                val height = (maxWidth * 9 / 16).coerceAtMost(maxHeight - if (tall) 166.dp else 60.dp)
                    .coerceAtLeast(200.dp)
                Column(Modifier.fillMaxWidth()) {
                    if (tall) Text(track.title, Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    var attempt by remember(video) { mutableIntStateOf(0) }
                    val report by room.videoReport.collectAsState()
                    val state = report?.takeIf { it.key == video }?.state ?: RoomVideo.LOADING
                    if (enoughSpace && resumed) key(video, attempt) {
                        EmbeddedRoomPlayer(room, video, Modifier.fillMaxWidth().height(height))
                    }
                    if (tall || !enoughSpace) Text(
                        if (enoughSpace) RoomVideo.label(state) else "窗口过小，请放大窗口或在原站观看",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (state < RoomVideo.LOADING && enoughSpace) {
                            TextButton(onClick = { attempt++ }) { Text("重试") }
                        }
                        TextButton(onClick = openSource) { Text("原站") }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { room.pause(); dismiss() }) { Text("暂停") }
                        TextButton(onClick = dismiss) { Text("关闭视频") }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbeddedRoomPlayer(room: ListenRoom, video: VideoKey, modifier: Modifier) {
    val uri = LocalUriHandler.current
    var browser by remember { mutableStateOf<WebView?>(null) }
    AndroidView(modifier = modifier, factory = { context ->
        WebView(context).apply {
            // WRAP_CONTENT can give Chromium a zero-height CSS viewport inside AndroidView.
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mediaPlaybackRequiresUserGesture = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame) return false
                    if (request.hasGesture() && request.url.scheme == "https") {
                        runCatching { uri.openUri(request.url.toString()) }
                    }
                    return true
                }
            }
            browser = this
        }
    }, onRelease = { view ->
        browser = null
        view.onPause()
        view.stopLoading()
        view.destroy()
    })
    LifecycleResumeEffect(browser) {
        val view = browser
        view?.onResume()
        onPauseOrDispose {
            if (view != null && view === browser) {
                view.keepScreenOn = false
                view.evaluateJavascript("window.haltRoom && haltRoom()", null)
                view.onPause()
            }
        }
    }
    DisposableEffect(video) {
        onDispose {
            if (room.videoReport.value?.key == video) room.videoReport.value = null
        }
    }
    LaunchedEffect(browser, video) {
        val view = browser ?: return@LaunchedEffect
        fun volume() = (room.volume.value * 100).roundToInt().coerceIn(0, 100)
        fun target() = room.snapshot.value?.videoPosition(video, SystemClock.elapsedRealtime())
        fun active() = browser === view && room.joined && room.readyVideo.value == video
        // Don't start loading until the dialog has laid out an actual player viewport.
        while (active() && (!view.isShown || !view.hasWindowFocus() || view.width == 0 || view.height == 0)) delay(50)
        if (!active()) return@LaunchedEffect
        val initial = target() ?: return@LaunchedEffect
        val start = SystemClock.elapsedRealtime()
        room.videoReport.value = VideoReport(video, RoomVideo.LOADING)
        view.loadDataWithBaseURL("https://${view.context.packageName}/",
            RoomVideo.html(video.video, initial, volume()), "text/html", "utf-8", null)
        while (active()) {
            delay(750)
            if (!active()) break
            val ms = target()
            if (ms == null) {
                view.evaluateJavascript("window.haltRoom && haltRoom()", null)
                room.refresh()
                break
            }
            view.evaluateJavascript("window.syncRoom ? syncRoom($ms, ${volume()}) : -1") { raw ->
                if (active()) {
                    val code = raw?.toIntOrNull() ?: RoomVideo.LOADING
                    val timedOut = code == RoomVideo.LOADING && SystemClock.elapsedRealtime() - start > 15_000
                    val status = if (timedOut) RoomVideo.TIMEOUT else code
                    if (room.videoReport.value?.state != status) {
                        view.keepScreenOn = status == RoomVideo.PLAYING
                        room.videoReport.value = VideoReport(video, status)
                        if (status == RoomVideo.ENDED) room.refresh()
                    }
                }
            }
        }
    }
}
