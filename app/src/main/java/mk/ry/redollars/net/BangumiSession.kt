package mk.ry.redollars.net

import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import mk.ry.redollars.SessionInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject

internal sealed interface SiteProbe {
    class Candidate(val info: SessionInfo, val ignored: List<String>?, val posting: PostingContext?) : SiteProbe
    data object BrowserRequired : SiteProbe
    data object Unavailable : SiteProbe
}

private val uidAssignment = Regex("""(?m)(?:^|[;,])\s*(?:(?:var|const|let)\s+)?(?:window\.)?CHOBITS_UID\s*=\s*(['"]?)([0-9]+)\1\s*(?=[;,]|$)""")
private val ignoreAssignment = Regex("""(?m)(?:^|[;,])\s*(?:(?:var|const|let)\s+)?(?:window\.)?data_ignore_users\s*=\s*(\[[^\]]*])\s*(?=[;,]|$)""")

/** Never evaluate site JavaScript. Unknown markup goes to the existing browser check. */
internal fun parseHomepage(html: String, cookies: String? = null): SiteProbe {
    val document = Jsoup.parse(html)
    val scripts = document.select("script:not([src])").map { it.data() }
    val uid = scripts.flatMap { uidAssignment.findAll(it).map { match -> match.groupValues[2] } }
        .distinct().singleOrNull()?.toLongOrNull()?.takeIf { it > 0 } ?: return SiteProbe.BrowserRequired
    val hash = document.selectFirst("input[name=formhash]")?.attr("value")
        ?.takeIf { it.isNotBlank() && it != "null" } ?: return SiteProbe.BrowserRequired
    val array = scripts.firstNotNullOfOrNull { ignoreAssignment.find(it)?.groupValues?.get(1) }
    val ignored = array?.let {
        val values = runCatching { AppJson.parseToJsonElement(it) as? JsonArray }.getOrNull()
        values?.map { value -> (value as? JsonPrimitive)?.contentOrNull ?: return@let null }
    }
    // Preserve the cached block list if absent. A computed list needs browser evaluation.
    if (ignored == null && scripts.any { "data_ignore_users" in it }) return SiteProbe.BrowserRequired
    return SiteProbe.Candidate(SessionInfo(uid, uid.toString()), ignored,
        cookies?.let { PostingContext(uid, hash, it) })
}

/** The browser remains the sole persistent cookie store. No redirection of manual Cookie headers. */
class BangumiSession @Inject constructor(http: OkHttpClient) {
    private val client = http.newBuilder()
        .followRedirects(false).followSslRedirects(false)
        .callTimeout(12, TimeUnit.SECONDS).build()

    private val sender = client.newBuilder().retryOnConnectionFailure(false)
        .callTimeout(10, TimeUnit.SECONDS).build()

    internal suspend fun preparePost(context: PostingContext, uid: Long, message: String): Request? =
        withContext(Dispatchers.IO) {
            val cookies = runCatching { CookieManager.getInstance().getCookie(Config.DOLLARS_POST_URL) }.getOrNull()
            context.request(uid, cookies, message)
        }

    internal suspend fun post(request: Request): PostReceipt = withContext(Dispatchers.IO) {
        try {
            sender.newCall(request).execute().use { response ->
                val location = response.header("Location")?.let { request.url.resolve(it) }
                val login = response.isRedirect && location?.host == request.url.host && location.encodedPath == "/login"
                readReceipt(response.code, login, response.peekBody(64 * 1024).string())
            }
        } catch (_: IOException) {
            PostReceipt.UNKNOWN
        }
    }

    internal suspend fun probe(): SiteProbe = withContext(Dispatchers.IO) {
        val cookies = runCatching { CookieManager.getInstance().getCookie(Config.BGM_HOST + "/") }.getOrNull()
        fetch(cookies)
    }

    internal suspend fun fetch(cookies: String?): SiteProbe {
        if (cookies.isNullOrBlank()) return SiteProbe.BrowserRequired
        val request = try {
            Request.Builder().url(Config.BGM_HOST + "/")
                .header("Cookie", cookies)
                .header("User-Agent", Config.BROWSER_UA)
                .header("Cache-Control", "no-store").build()
        } catch (_: IllegalArgumentException) {
            return SiteProbe.BrowserRequired
        }
        return try {
            client.newCall(request).readAsync { response ->
                when {
                    response.code == 429 || response.code >= 500 -> SiteProbe.Unavailable
                    response.code != 200 || response.request.url != request.url -> SiteProbe.BrowserRequired
                    else -> {
                        val limit = 4L * 1024 * 1024
                        val body = response.peekBody(limit + 1)
                        if (body.contentLength() > limit) SiteProbe.BrowserRequired
                        else parseHomepage(body.string(), cookies)
                    }
                }
            }
        } catch (_: IOException) {
            SiteProbe.Unavailable
        }
    }
}
