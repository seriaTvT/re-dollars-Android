package mk.ry.redollars.net

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink

/** Session-scoped, never serialized or logged. A changed cookie jar needs a new identity check. */
internal class PostingContext(
    val uid: Long,
    private val formhash: String,
    private val cookies: String,
) {
    fun request(owner: Long, currentCookies: String?, message: String): Request? {
        if (uid <= 0 || owner != uid || cookies.isBlank() || currentCookies != cookies ||
            formhash.isBlank() || message.isBlank()) return null
        val form = FormBody.Builder().add("message", message).add("formhash", formhash).build()
        // Prevent replay on retryable responses, including HTTP 408/503.
        val once = object : RequestBody() {
            override fun contentType() = form.contentType()
            override fun contentLength() = form.contentLength()
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) = form.writeTo(sink)
        }
        return Request.Builder().url(Config.DOLLARS_POST_URL)
            .header("Cookie", cookies)
            .header("User-Agent", Config.BROWSER_UA)
            .header("Origin", Config.BGM_HOST)
            .header("Referer", Config.BGM_HOST + "/")
            .header("X-Requested-With", "XMLHttpRequest")
            .post(once).build()
    }
}

internal enum class PostReceipt { SENT, EXPIRED, REJECTED, UNKNOWN }

internal fun readReceipt(code: Int, loginRedirect: Boolean, body: String): PostReceipt {
    if (code == 401 || loginRedirect) return PostReceipt.EXPIRED
    if (code !in 200..299) return PostReceipt.UNKNOWN
    val data = runCatching { AppJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
    val status = data?.get("status") as? JsonPrimitive
    if (status == null || !status.isString) return PostReceipt.UNKNOWN
    return when (status.content) {
        "ok" -> PostReceipt.SENT
        "error", "fail", "failed" -> PostReceipt.REJECTED
        else -> PostReceipt.UNKNOWN
    }
}
