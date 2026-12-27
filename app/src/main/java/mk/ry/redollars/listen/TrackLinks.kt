package mk.ry.redollars.listen

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val videoId = Regex("[a-zA-Z0-9_-]{11}")
private val youtubeHosts = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")
private val shareUrl = Regex("""https?://[^\s<>【】「」《》，。！；]+""", RegexOption.IGNORE_CASE)

private fun HttpUrl.youtubeId(): String? {
    if (host !in youtubeHosts) return null
    val id = when {
        host == "youtu.be" -> pathSegments.firstOrNull()
        encodedPath == "/watch" -> queryParameter("v")
        pathSegments.firstOrNull() in setOf("shorts", "embed", "live") -> pathSegments.getOrNull(1)
        else -> null
    }
    return id?.takeIf(videoId::matches)
}

internal fun sharedLink(text: String): String =
    shareUrl.find(text)?.value?.trimEnd(')', '）', ',', '.', '!', ']', '】') ?: text.trim()

internal fun youtubeInput(input: String) = sharedLink(input).toHttpUrlOrNull()?.host in youtubeHosts

internal fun durationMillis(value: String): Long? {
    val match = Regex("""(\d{1,3})[:：]([0-5]\d)""").matchEntire(value.trim()) ?: return null
    return (match.groupValues[1].toLong() * 60 + match.groupValues[2].toLong())
        .takeIf { it > 0 }?.times(1000)
}

internal fun orderLink(input: String, duration: String): RoomAction.Link {
    val link = sharedLink(input)
    val url = link.toHttpUrlOrNull() ?: throw ListenFailure("请粘贴有效的歌曲链接")
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) throw ListenFailure("请检查链接")
    if (url.host in youtubeHosts) {
        val id = url.youtubeId() ?: throw ListenFailure("请使用单个 YouTube 视频的链接")
        val ms = durationMillis(duration) ?: throw ListenFailure("请填写实际时长，格式为 分:秒")
        return RoomAction.Link("https://www.youtube.com/watch?v=$id", ms)
    }
    if (url.host !in setOf("music.163.com", "y.music.163.com", "163cn.tv", "b23.tv", "bilibili.com",
            "www.bilibili.com", "m.bilibili.com", "bili2233.cn") &&
        !url.host.endsWith(".music.163.com") && !url.host.endsWith(".bilibili.com")) {
        throw ListenFailure("支持网易云音乐、哔哩哔哩和 YouTube 链接")
    }
    return RoomAction.Link(link)
}

internal fun Track.youtubeVideoId(): String? = if (source != "youtube") null
    else sourceId?.takeIf(videoId::matches) ?: playUrl?.toHttpUrlOrNull()?.youtubeId()

internal fun Track.sourcePage(position: Long = 0): String? = when (source) {
    "youtube" -> youtubeVideoId()?.let {
        val seconds = position.coerceIn(0, durationMs.coerceAtLeast(0)) / 1000
        "https://www.youtube.com/watch?v=$it" + if (seconds > 0) "&t=${seconds}s" else ""
    }
    "netease" -> sourceId?.toLongOrNull()?.takeIf { it > 0 }?.let { "https://music.163.com/song?id=$it" }
    "bilibili" -> sourceId?.takeIf { it.matches(Regex("BV[0-9a-zA-Z]{10}")) }?.let {
        "https://www.bilibili.com/video/$it" + if (position > 0) "?t=${position / 1000}" else ""
    }
    else -> null
}

internal fun Track.artwork(): String? {
    val url = cover?.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return url.toString().takeIf {
        url.host.endsWith(".music.126.net") || url.host.endsWith(".ytimg.com") ||
            url.host.endsWith(".hdslb.com") || url.host == "rd.ry.mk"
    }
}
