package mk.ry.redollars.net

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class HttpCallTest {
    @Test fun searchFailuresAreRetryableAndEmptyResultsAreValid() = runBlocking {
        var response = ""
        val api = RestApi(OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            if (req.url.queryParameter("q") != "a+b &" || req.url.queryParameter("offset") != "20")
                throw IOException("bad query")
            if (response == "offline") throw IOException("offline")
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("fixture")
                .code(if (response == "busy") 503 else 200).body(response.toResponseBody()).build()
        }.build())
        for (bad in listOf("offline", "busy", "<html>", """{"status":true}""", """{"status":false,"results":[]}""")) {
            response = bad
            assertNull(api.searchMessages("a+b &", 20))
        }
        response = """{"status":true,"results":[]}"""
        assertTrue(api.searchMessages("a+b &", 20)!!.isEmpty())
    }

    @Test fun cancellationStopsTheOkHttpCall() = runBlocking {
        for (operation in listOf("upload", "search", "auth", "profile", "homepage", "notifications", "favorites")) {
            val started = CompletableDeferred<okhttp3.Call>()
            val release = CountDownLatch(1)
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                started.complete(chain.call())
                release.await(5, TimeUnit.SECONDS)
                throw IOException("stopped")
            }.build()
            val job = launch {
                val api = RestApi(http)
                when (operation) {
                    "upload" -> UploadApi(http).uploadFile("data".toRequestBody(), "file")
                    "search" -> api.searchMessages("term", 0)
                    "auth" -> api.authMe("fixture", 7)
                    "profile" -> api.getUser(7)
                    "homepage" -> BangumiSession(http).fetch("sid=fixture")
                    "notifications" -> api.fetchNotifications(7)
                    "favorites" -> api.fetchFavorites(7)
                }
            }
            try {
                val call = withTimeout(3000) { started.await() }
                job.cancelAndJoin()
                assertTrue(call.isCanceled())
            } finally {
                release.countDown()
            }
        }
    }

    @Test fun failedUnreadFetchDoesNotMeanZeroUnread() = runBlocking {
        var body = ""
        val api = RestApi(OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("fixture")
                .code(200).body(body.toResponseBody()).build()
        }.build())
        for (bad in listOf("invalid", """{"status":true}""", """{"status":false,"notifications":[]}""")) {
            body = bad
            assertNull(api.fetchNotifications(42))
        }
        body = """{"status":true,"notifications":[]}"""
        assertTrue(api.fetchNotifications(42)!!.isEmpty())
    }
}
