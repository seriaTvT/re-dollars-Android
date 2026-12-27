package mk.ry.redollars.ui.render

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mk.ry.redollars.net.Config
import java.io.File

/**
 * Inline `[video]url[/video]` player. The chat list shows a poster: the clip's first
 * frame with a play badge and duration (fetched via MediaMetadataRetriever range
 * requests, cached in memory and on disk), or a light host-label card until/unless a
 * frame is available. Tapping opens a fullscreen dialog that plays the clip with
 * ExoPlayer. The platform VideoView/MediaPlayer stack silently failed on the
 * Cloudflare-fronted mp4s (play→pause flicker, no duration), so we use media3 with a
 * browser-UA HTTP data source — matching what the web's `<video>` does — and surface any
 * remaining error with an "open externally" fallback.
 */
@Composable
fun VideoBlockView(url: String) {
    var open by remember(url) { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val host = remember(url) {
        runCatching { Uri.parse(url).host }.getOrNull()?.removePrefix("www.") ?: "视频"
    }

    val m = androidx.compose.runtime.key(url) {
        produceState(metaCache.get(url), url) {
            if (value == null) value = withContext(posterDispatcher) {
                posterLocks[(url.hashCode() and Int.MAX_VALUE) % posterLocks.size].withLock {
                    metaCache.get(url) ?: loadVideoMeta(File(ctx.cacheDir, "vthumb"), url)
                        ?.also { metaCache.put(url, it) }
                }
            }
        }.value
    }
    if (m != null) {
        val ratio = if (m.frame.height > 0) m.frame.width.toFloat() / m.frame.height else 16f / 9f
        Box(
            Modifier
                .padding(vertical = 4.dp)
                .widthIn(max = 320.dp)
                .aspectRatio(ratio)
                .clip(RoundedCornerShape(10.dp))
                .clickable { open = true },
        ) {
            Image(
                bitmap = m.frame,
                contentDescription = "视频 · $host",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .size(44.dp)
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.PlayArrow,
                    contentDescription = "播放视频",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
            if (m.durationMs > 0) {
                Text(
                    text = formatDuration(m.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    } else {
        Row(
            Modifier
                .padding(vertical = 4.dp)
                .widthIn(max = 320.dp)
                .clickable { open = true }
                .background(cs.surfaceVariant, RoundedCornerShape(10.dp))
                .border(1.dp, cs.outlineVariant, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).background(cs.primary, RoundedCornerShape(50)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = "播放视频", tint = cs.onPrimary)
            }
            Text(
                text = "视频 · $host",
                style = MaterialTheme.typography.bodyMedium,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }

    if (open) VideoDialog(url) { open = false }
}

private class VideoMeta(bitmap: Bitmap, val durationMs: Long) {
    val frame: ImageBitmap = bitmap.asImageBitmap()
    val bytes = bitmap.allocationByteCount
}

private val posterDispatcher = Dispatchers.IO.limitedParallelism(2)
private val posterLocks = Array(16) { Mutex() }
private val metaCache = object : LruCache<String, VideoMeta>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: VideoMeta) = value.bytes
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

/** First frame + duration for a remote clip, disk-cached as JPEG (+ a `.dur` sidecar)
 *  so app restarts don't refetch. Null when the host/container defeats the retriever —
 *  the caller keeps the plain card. */
private fun loadVideoMeta(dir: File, url: String): VideoMeta? = runCatching {
    dir.mkdirs()
    val key = posterKey(url)
    val jpg = File(dir, "$key.jpg")
    val dur = File(dir, "$key.dur")
    if (jpg.exists()) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(jpg.absolutePath, options)
        options.inSampleSize = posterSample(options.outWidth, options.outHeight)
        options.inJustDecodeBounds = false
        BitmapFactory.decodeFile(jpg.absolutePath, options)?.let { cached ->
            jpg.setLastModified(System.currentTimeMillis())
            val durationMs = runCatching { dur.readText().toLong() }.getOrDefault(0L)
            return@runCatching VideoMeta(cached, durationMs)
        }
    }
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(url, mapOf("User-Agent" to Config.BROWSER_UA))
        val durationMs = retriever
            .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull() ?: 0L
        val frame = if (android.os.Build.VERSION.SDK_INT >= 27) {
            retriever.getScaledFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, POSTER_EDGE, POSTER_EDGE)
        } else {
            val original = retriever.frameAtTime ?: return@runCatching null
            val scale = POSTER_EDGE.toFloat() / maxOf(original.width, original.height)
            if (scale >= 1f) original else Bitmap.createScaledBitmap(original,
                (original.width * scale).toInt().coerceAtLeast(1),
                (original.height * scale).toInt().coerceAtLeast(1), true)
        } ?: return@runCatching null
        runCatching {
            jpg.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            dur.writeText(durationMs.toString())
            trimPosters(dir)
        }
        VideoMeta(frame, durationMs)
    } finally {
        runCatching { retriever.release() }
    }
}.getOrNull()

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoDialog(url: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    val player = remember {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Config.BROWSER_UA)
            .setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(url))
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        loading = state == Player.STATE_BUFFERING
                    }

                    override fun onPlayerError(e: PlaybackException) {
                        loading = false
                        error = "播放失败：${e.errorCodeName} (${e.errorCode})"
                    }
                })
                prepare()
            }
    }

    val audio = LocalAudioPlayer.current
    DisposableEffect(Unit) {
        audio?.stopForVideo()
        onDispose { player.release() }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).align(Alignment.Center),
                factory = { c ->
                    PlayerView(c).apply {
                        this.player = player
                        useController = true
                    }
                },
            )

            if (loading && error == null) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            error?.let { msg ->
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(msg, color = Color.White, textAlign = TextAlign.Center)
                    TextButton(onClick = {
                        runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .setDataAndType(Uri.parse(url), "video/*")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        onClose()
                    }) { Text("用浏览器打开", color = Color.White) }
                }
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
            }
        }
    }
}
