package mk.ry.redollars.net

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class BangumiSessionTest {
    private val form = """<input value="token" type="hidden" name="formhash">"""
    private val page = """<script>var CHOBITS_UID = '42', data_ignore_users = ["alice",23];</script>$form"""

    @Test fun candidateAndBlockListComeFromSiteMarkup() {
        val candidate = parseHomepage(page) as SiteProbe.Candidate
        assertEquals(42L, candidate.info.uid)
        assertEquals(listOf("alice", "23"), candidate.ignored)
        val noList = parseHomepage("<script>window.CHOBITS_UID=42;</script>$form") as SiteProbe.Candidate
        assertNull(noList.ignored)
    }

    @Test fun ambiguousOrDynamicPagesUseBrowserWithoutGrantingAccess() {
        for (html in listOf("", "CHOBITS_UID=42;$form", page.replace("42", "0"),
            page.replace(form, ""), page.replace("'42'", "42+5"),
            page.replace("""["alice",23]""", "getUsers()"),
            page + "<script>const CHOBITS_UID=44;</script>",
            "<script src='a.js'>var CHOBITS_UID=42;</script>$form")) {
            assertEquals(SiteProbe.BrowserRequired, parseHomepage(html))
        }
    }

    @Test fun onlySendCookiesToFixedOriginAndNeverFollowRedirects() = runBlocking {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            val req = chain.request()
            assertEquals("GET", req.method)
            assertEquals("https://bgm.tv/", req.url.toString())
            assertEquals("sid=fixture", req.header("Cookie"))
            assertNull(req.header("Authorization"))
            assertFalse(chain.call().isCanceled())
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("redirect")
                .code(302).header("Location", "https://example.org/").body(page.toResponseBody()).build()
        }.build()
        val site = BangumiSession(http)
        assertEquals(SiteProbe.BrowserRequired, site.fetch(null))
        assertEquals(SiteProbe.BrowserRequired, site.fetch("invalid\nheader"))
        assertEquals(0, calls)
        assertEquals(SiteProbe.BrowserRequired, site.fetch("sid=fixture"))
        assertEquals(1, calls)
    }

    @Test fun transportFailuresAndRateLimitsDoNotSignOut() = runBlocking {
        var code = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            if (code == 0) throw IOException("timeout")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("fixture")
                .code(code).body(page.toResponseBody()).build()
        }.build()
        val site = BangumiSession(http)
        for (value in listOf(0, 429, 503)) {
            code = value
            assertEquals(SiteProbe.Unavailable, site.fetch("sid=fixture"))
        }
        code = 403
        assertEquals(SiteProbe.BrowserRequired, site.fetch("sid=fixture"))
        code = 200
        assertTrue(site.fetch("sid=fixture") is SiteProbe.Candidate)
    }
}
