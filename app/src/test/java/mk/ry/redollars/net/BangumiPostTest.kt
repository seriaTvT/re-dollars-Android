package mk.ry.redollars.net

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder

class BangumiPostTest {
    private val context = PostingContext(42, "test&hash", "sid=abc")

    @Test fun staleSessionNeverProducesRequest() {
        assertNull(context.request(43, "sid=abc", "test"))
        assertNull(context.request(42, "sid=other", "test"))
        assertNull(context.request(42, null, "test"))
        assertNull(context.request(42, "sid=abc", " "))
        assertNull(PostingContext(42, "", "sid=abc").request(42, "sid=abc", "test"))
    }

    @Test fun sameOriginOneShotFormPreservesBbcodeAndSpecialCharacters() {
        val text = "[quote=12][/quote]中文\n+ % & = 😄"
        val req = context.request(42, "sid=abc", text)!!
        assertEquals("POST", req.method)
        assertEquals("https://bgm.tv/dollars?ajax=1", req.url.toString())
        assertEquals("https://bgm.tv", req.header("Origin"))
        assertEquals("https://bgm.tv/", req.header("Referer"))
        assertEquals("sid=abc", req.header("Cookie"))
        assertEquals("XMLHttpRequest", req.header("X-Requested-With"))
        assertNull(req.header("Authorization"))
        assertTrue(req.body!!.isOneShot())
        val buf = Buffer()
        req.body!!.writeTo(buf)
        val fields = buf.readUtf8().split('&').map { URLDecoder.decode(it, "UTF-8") }
        assertEquals(listOf("message=$text", "formhash=test&hash"), fields)
    }

    @Test fun failClosedOnHtmlAndUnrecognizedJson() {
        for (body in listOf("<html>ok</html>", "", "null", "{}", """{"status":true}""",
            """{"status":"maybe"}""")) assertEquals(PostReceipt.UNKNOWN, readReceipt(200, false, body))
        assertEquals(PostReceipt.SENT, readReceipt(200, false, """{"status":"ok"}"""))
        assertEquals(PostReceipt.REJECTED, readReceipt(200, false, """{"status":"error"}"""))
        assertEquals(PostReceipt.UNKNOWN, readReceipt(503, false, """{"status":"ok"}"""))
        assertEquals(PostReceipt.EXPIRED, readReceipt(401, false, ""))
    }

    @Test fun lostResponseAndRedirectNeverReplayThePost() = runBlocking {
        for (code in listOf(0, 302, 307, 408, 503)) {
            var calls = 0
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                calls++
                if (code == 0) throw IOException("lost response")
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("test").header("Location", if (code == 302) "/login" else "https://example.org")
                    .body("".toResponseBody()).build()
            }.build()
            val receipt = BangumiSession(http).post(context.request(42, "sid=abc", "test")!!)
            assertEquals(if (code == 302) PostReceipt.EXPIRED else PostReceipt.UNKNOWN, receipt)
            assertEquals(1, calls)
        }
    }
}
