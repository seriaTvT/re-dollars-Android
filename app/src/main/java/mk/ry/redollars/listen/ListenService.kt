package mk.ry.redollars.listen

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import mk.ry.redollars.MainActivity
import mk.ry.redollars.data.MessageRepository
import mk.ry.redollars.net.Config
import mk.ry.redollars.ui.render.AudioPlayer
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import kotlin.math.abs

internal fun Track.audioUrl(): String? {
    if (source == "youtube") return null
    val stream = streamUrl?.toHttpUrlOrNull()
    if (stream?.isHttps == true && stream.host == "rd.ry.mk") return stream.toString()
    val file = playUrl?.toHttpUrlOrNull() ?: return null
    return file.toString().takeIf {
        source == "upload" && file.isHttps && file.host in setOf("lsky.ry.mk", "up.ry.mk", "rd.ry.mk")
    }
}

@AndroidEntryPoint
class ListenService : Service() {
    @Inject lateinit var repo: MessageRepository
    @Inject lateinit var voice: AudioPlayer
    private val room get() = repo.listen
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private lateinit var player: ExoPlayer
    private var loaded: Triple<Long, Long?, String?>? = null
    private val retry = PlaybackRetry()
    private var watching = false
    private var lastRefresh = 0L
    private var waitingForFreshState = false
    private var previousState: Snapshot? = null

    override fun onBind(intent: Intent?) = null

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "一起听", NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, "Dollars").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPause() = room.pause()
                override fun onPlay() {
                    if (room.listening.value == Listening.PAUSED) room.setJoined(true)
                }
                override fun onStop() = leave()
            })
            setSessionActivity(openRoom())
            isActive = true
        }
        startForeground(ID, notification(null))
        val http = DefaultHttpDataSource.Factory().setUserAgent(Config.BROWSER_UA)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setWakeMode(androidx.media3.common.C.WAKE_MODE_LOCAL)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val transient = error.errorCode in setOf(
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                )
                if (!room.joined) return
                room.playbackError.value = if (retry.failed(SystemClock.elapsedRealtime(), transient))
                    "连接中断，正在重试…" else "播放失败，等待下一首"
                room.refresh()
                publish()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason in listOf(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
                        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)) leave()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                publish()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && room.joined) room.refresh(force = true)
                publish()
            }
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            LEAVE -> leave()
            PAUSE -> if (room.joined) room.pause() else if (!watching) stopSelf()
            else -> {
                if (!room.joined) {
                    voice.stop()
                    room.setJoined(true)
                }
                if (!watching) watch()
            }
        }
        return START_NOT_STICKY
    }

    private fun watch() {
        watching = true
        scope.launch { room.videoReport.collect { publish() } }
        scope.launch { room.volume.collect { player.volume = it } }
        scope.launch {
            room.listening.collectLatest { mode ->
                when (mode) {
                    Listening.OFF -> stopSelf()
                    Listening.PAUSED -> {
                        player.pause()
                        player.stop()
                        player.clearMediaItems()
                        loaded = null
                        publish()
                        delay(120_000)
                        if (room.listening.value == Listening.PAUSED) leave()
                    }
                    Listening.PLAYING -> room.restart.collectLatest {
                        room.clearVideo()
                        player.stop()
                        player.clearMediaItems()
                        loaded = null
                        retry.reset()
                        room.playbackError.value = null
                        previousState = room.snapshot.value
                        waitingForFreshState = true
                        publish()
                        // Never resume from an old position after a background pause.
                        room.refresh(force = true)
                        lastRefresh = SystemClock.elapsedRealtime()
                        coroutineScope {
                            launch { room.snapshot.collect { sync() } }
                            launch {
                                repo.offline.drop(1).collect { offline ->
                                    if (!offline) {
                                        if (player.playerError != null || room.playbackError.value != null) {
                                            room.resync()
                                        } else room.refresh(force = true)
                                    }
                                }
                            }
                            while (isActive) {
                                delay(2000)
                                sync()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun sync() {
        if (!room.joined) return
        val snapshot = room.snapshot.value
        val track = snapshot?.state?.current
        val now = SystemClock.elapsedRealtime()
        if (waitingForFreshState) {
            if (snapshot == null || snapshot === previousState) {
                if (now - lastRefresh >= 8000 && !repo.offline.value) {
                    lastRefresh = now
                    room.refresh()
                }
                return
            }
            waitingForFreshState = false
            previousState = null
        }
        val position = snapshot?.position(now) ?: 0
        val video = snapshot?.state?.videoKey()?.takeIf { position < (track?.durationMs ?: 0L) }
        if (room.readyVideo.value != video) {
            room.videoReport.value = null
            room.readyVideo.value = video
            publish()
        }
        val src = track?.audioUrl()
        val key = track?.let { Triple(it.id, snapshot.state.startedAtMs, src) }
        val changed = key != loaded
        if (changed) retry.reset()
        if (changed || (!repo.offline.value && retry.take(now))) {
            loaded = key
            player.pause()
            player.stop()
            player.clearMediaItems()
            room.playbackError.value = null
            if (track != null && src == null && track.youtubeVideoId() == null) {
                room.playbackError.value = "当前来源暂不支持，等待下一首"
            }
            if (src != null && snapshot.state.startedAtMs != null && position < track.durationMs) {
                player.setMediaItem(MediaItem.fromUri(src), position)
                player.prepare()
                player.play()
            }
            publish()
        }
        // A delayed room event must not let a longer source overrun the room clock.
        if (track != null && position >= track.durationMs && player.playWhenReady) {
            player.pause()
            room.refresh()
            lastRefresh = now
        }
        if (track != null && player.playbackState == Player.STATE_READY && position < track.durationMs &&
            abs(player.currentPosition - position) > 1500) {
            player.seekTo(position)
            publish()
        }
        val refreshInterval = if (track != null && position >= track.durationMs) 6000 else 30000
        if (!repo.offline.value && now - lastRefresh >= refreshInterval) {
            lastRefresh = now
            room.refresh()
        }
    }

    private fun publish() {
        val track = room.snapshot.value?.state?.current
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, track?.title ?: "一起听")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, track?.artist ?: "Re:Dollars")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, track?.durationMs ?: 0).build())
        val video = room.readyVideo.value
        val report = room.videoReport.value?.takeIf { it.key == video }
        val state = when {
            !room.joined -> PlaybackState.STATE_PAUSED
            video != null -> when (report?.state) {
                RoomVideo.PLAYING -> PlaybackState.STATE_PLAYING
                RoomVideo.BUFFERING, RoomVideo.LOADING -> PlaybackState.STATE_BUFFERING
                else -> PlaybackState.STATE_PAUSED
            }
            player.isPlaying -> PlaybackState.STATE_PLAYING
            room.playbackError.value != null -> PlaybackState.STATE_ERROR
            player.playbackState == Player.STATE_BUFFERING -> PlaybackState.STATE_BUFFERING
            else -> PlaybackState.STATE_CONNECTING
        }
        val actions = when {
            !room.joined -> PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE
            video != null && state == PlaybackState.STATE_PAUSED -> PlaybackState.ACTION_PAUSE
            else -> PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
        } or PlaybackState.ACTION_STOP
        val position = if (video != null) room.snapshot.value?.position(SystemClock.elapsedRealtime()) ?: 0L
            else player.currentPosition
        session.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(state, position, if (state == PlaybackState.STATE_PLAYING) 1f else 0f).build())
        getSystemService(NotificationManager::class.java).notify(ID, notification(track))
    }

    private fun openRoom() = PendingIntent.getActivity(this, 1,
        Intent(this, MainActivity::class.java).setAction(OPEN_ROOM)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(track: Track?): Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, ListenService::class.java).setAction(LEAVE),
            PendingIntent.FLAG_IMMUTABLE)
        val paused = room.listening.value == Listening.PAUSED
        val toggle = PendingIntent.getService(this, 2,
            Intent(this, ListenService::class.java).setAction(if (paused) RESUME else PAUSE),
            PendingIntent.FLAG_IMMUTABLE)
        val icon = if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        val subtitle = when {
            paused -> "已暂停 · 恢复后跟随房间"
            track?.youtubeVideoId() != null -> room.videoReport.value?.let { RoomVideo.label(it.state) }
                ?: "打开一起听，在前台观看 YouTube"
            else -> room.playbackError.value ?: track?.subtitle ?: "等待点歌"
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track?.title ?: "一起听")
            .setContentText(subtitle)
            .setContentIntent(openRoom()).setDeleteIntent(stop).setOngoing(!paused).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, icon),
                if (paused) "恢复收听" else "暂停", toggle).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "退出收听", stop).build())
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0))
            .build()
    }

    private fun leave() {
        room.setJoined(false)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        room.setJoined(false)
        player.release()
        session.release()
        super.onDestroy()
    }

    companion object {
        const val OPEN_ROOM = "mk.ry.redollars.OPEN_LISTEN_ROOM"
        private const val CHANNEL = "listen"
        private const val ID = 9028
        private const val PAUSE = "mk.ry.redollars.PAUSE"
        private const val RESUME = "mk.ry.redollars.RESUME"
        private const val LEAVE = "mk.ry.redollars.LEAVE"
        fun start(context: Context) {
            context.startForegroundService(Intent(context, ListenService::class.java))
        }
    }
}
