package mk.ry.redollars.listen

import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import mk.ry.redollars.net.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class Listener(val id: Long = 0, val nickname: String = "", val avatar: String = "")

@Serializable
data class Audience(val count: Int = 0, val users: List<Listener> = emptyList())

@Serializable
data class Track(
    val id: Long, val title: String, val source: String, val durationMs: Long,
    val artist: String = "", val addedBy: Listener? = null,
    val sourceId: String? = null, val cover: String? = null, val status: String = "",
    val streamUrl: String? = null, val playUrl: String? = null,
) {
    val sourceLabel get() = when (source) {
        "netease" -> "网易云"
        "youtube" -> "YouTube"
        "bilibili" -> "哔哩哔哩"
        "upload" -> "上传"
        else -> source
    }
    val subtitle get() = listOfNotNull(artist.takeIf { it.isNotBlank() }, sourceLabel,
        addedBy?.nickname?.takeIf { it.isNotBlank() }?.let { "$it 点播" }).joinToString(" · ")
}

@Serializable
data class RoomState(
    val current: Track? = null, val startedAtMs: Long? = null,
    val queue: List<Track> = emptyList(), val serverNow: Long,
)

data class Snapshot(val state: RoomState, val offset: Long) {
    fun position(now: Long): Long {
        val start = state.startedAtMs ?: return 0
        val duration = state.current?.durationMs ?: return 0
        return (now + offset - start).coerceIn(0, duration.coerceAtLeast(0))
    }
}

internal fun sample(previous: Snapshot?, incoming: RoomState, now: Long): Snapshot {
    if (previous != null && incoming.serverNow < previous.state.serverNow) return previous
    val delta = incoming.serverNow - now
    val old = previous?.offset
    return Snapshot(incoming, if (old == null || delta >= old) delta else old + (delta - old) / 10)
}

sealed interface RoomAction {
    data class Link(val input: String, val duration: Long? = null) : RoomAction
    data class Upload(val url: String, val title: String, val duration: Long) : RoomAction
    data class Skip(val track: Track) : RoomAction
    data class Remove(val track: Track) : RoomAction
    data class Schedule(val track: Track, val placement: String, val fromHistory: Boolean = false) : RoomAction
}

class ListenFailure(message: String) : Exception(message)

class ListenRoom(
    http: OkHttpClient, private val scope: CoroutineScope,
    private val membership: (Boolean) -> Unit, private val token: () -> String?,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val client = http.newBuilder().retryOnConnectionFailure(false).followRedirects(false).build()
    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    val snapshot = _snapshot.asStateFlow()
    private val _audience = MutableStateFlow(Audience())
    val audience = _audience.asStateFlow()
    private val _listening = MutableStateFlow(Listening.OFF)
    val listening = _listening.asStateFlow()
    val joined get() = listening.value == Listening.PLAYING
    val loadError = MutableStateFlow(false)
    val playbackError = MutableStateFlow<String?>(null)
    val volume = MutableStateFlow(.8f)
    internal val readyVideo = MutableStateFlow<VideoKey?>(null)
    internal val videoReport = MutableStateFlow<VideoReport?>(null)
    internal fun clearVideo() {
        readyVideo.value = null
        videoReport.value = null
    }
    internal val restart = MutableStateFlow(0L)
    fun resync() {
        if (joined) restart.update { it + 1 }
        else refresh(force = true)
    }
    private var stateRevision = 0L
    private var listenerRevision = 0L
    private var refreshJob: Job? = null

    fun setJoined(value: Boolean) = change(if (value) Listening.PLAYING else Listening.OFF)

    internal fun pause() {
        if (joined) change(Listening.PAUSED)
    }

    private fun change(target: Listening) {
        if (_listening.value == target) return
        clearVideo()
        val wasJoined = joined
        _listening.value = target
        playbackError.value = null
        if (wasJoined != joined) membership(joined)
    }

    fun onConnect() {
        if (joined) membership(true)
        refresh(force = true)
    }

    @Synchronized fun receive(json: JsonObject) {
        try {
            if (json["type"]?.jsonPrimitive?.content == "listen_listeners") {
                _audience.value = AppJson.decodeFromJsonElement<Audience>(json)
                listenerRevision++
            } else {
                accept(json.getValue("state"))
            }
        } catch (_: Exception) {
            refresh()
        }
    }

    private fun accept(data: JsonElement) {
        val updated = sample(_snapshot.value, AppJson.decodeFromJsonElement(data), now())
        if (updated === _snapshot.value) return
        _snapshot.value = updated
        stateRevision++
        loadError.value = false
    }

    fun refresh(force: Boolean = false) { refreshAsync(force) }

    @Synchronized internal fun refreshAsync(force: Boolean = false): Job {
        if (force) refreshJob?.cancel()
        refreshJob?.takeIf { it.isActive }?.let { return it }
        val revision = listenerRevision
        val before = stateRevision
        return scope.launch {
            try {
                val data = request("/state")
                synchronized(this@ListenRoom) {
                    ensureActive()
                    accept(data.getValue("state"))
                    if (revision == listenerRevision) {
                        _audience.value = AppJson.decodeFromJsonElement(data.getValue("listeners"))
                    }
                }
            } catch (e: Exception) {
                synchronized(this@ListenRoom) {
                    ensureActive()
                    if (before == stateRevision) loadError.value = true
                }
            }
        }.also { refreshJob = it }
    }

    suspend fun history(offset: Int): List<Track> =
        AppJson.decodeFromJsonElement(request("/history?offset=$offset&limit=20").getValue("data"))

    suspend fun submit(action: RoomAction) {
        val auth = token() ?: throw ListenFailure("请重新登录")
        val queue = snapshot.value?.state?.queue.orEmpty()
        val queuedId = when (action) {
            is RoomAction.Remove -> action.track.id
            is RoomAction.Schedule -> action.track.id.takeUnless { action.fromHistory }
            else -> null
        }
        if (queuedId != null && queue.none { it.id == queuedId }) {
            throw ListenFailure("队列已变化，请重新选择")
        }
        if (action is RoomAction.Schedule && action.placement !in setOf("now", "next", "end"))
            throw ListenFailure("不支持的排程方式")
        try {
            val response = when (action) {
                is RoomAction.Link -> request("/tracks", auth, buildJsonObject {
                    put("input", action.input)
                    action.duration?.let { put("durationMs", it) }
                })
                is RoomAction.Upload -> request("/tracks", auth, buildJsonObject {
                    put("source", "upload")
                    put("url", action.url)
                    put("title", action.title)
                    put("durationMs", action.duration)
                })
                is RoomAction.Skip -> {
                    if (snapshot.value?.state?.current?.id != action.track.id) throw ListenFailure("歌曲已切换")
                    request("/control", auth, buildJsonObject {
                        put("action", "skip")
                        put("trackId", action.track.id)
                    })
                }
                is RoomAction.Remove -> request("/tracks/${action.track.id}", auth)
                is RoomAction.Schedule -> request("/tracks/${action.track.id}/schedule", auth,
                    buildJsonObject { put("when", action.placement) })
            }
            response["state"]?.let { synchronized(this) { accept(it) } }
        } finally {
            refresh(force = true)
        }
    }

    private suspend fun request(path: String, auth: String? = null, body: JsonObject? = null) =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url("${Config.BACKEND_API_URL}/listen$path")
                .header("User-Agent", Config.USER_AGENT)
            if (auth != null) {
                req.header("Authorization", "Bearer $auth")
                if (body == null) req.delete()
                else req.post(body.toString().toRequestBody("application/json".toMediaType()))
            }
            client.newCall(req.build()).execute().use { response ->
                if (response.code == 401) throw ListenFailure("授权已过期，请重新登录")
                val json = AppJson.parseToJsonElement(response.body.string()).jsonObject
                if (!response.isSuccessful || json["status"]?.jsonPrimitive?.booleanOrNull != true) {
                    throw ListenFailure(json["message"]?.jsonPrimitive?.contentOrNull?.take(120) ?: "操作失败，HTTP ${response.code}")
                }
                json
            }
        }
}
