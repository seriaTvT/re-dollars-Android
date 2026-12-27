package mk.ry.redollars.listen

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.jsonObject
import mk.ry.redollars.net.AppJson
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ListenExperienceTest {
    private val track = Track(7, "Example", "youtube", 135000, "Artist", Listener(42, "小林"),
        sourceId = "example_id1")

    @Test fun sharedLinksAndDuration() {
        assertEquals(RoomAction.Link("https://www.youtube.com/watch?v=example_id1", 135000),
            orderLink("分享 https://youtu.be/example_id1?si=abc。", "2：15"))
        assertEquals(RoomAction.Link("https://b23.tv/test"), orderLink("分享 https://b23.tv/test 复制打开", ""))
        assertEquals(RoomAction.Link("https://music.163.com/song?id=7"),
            orderLink("https://music.163.com/song?id=7", ""))
        assertThrows(ListenFailure::class.java) { orderLink("https://youtube.com/playlist?list=x", "3:23") }
        assertThrows(ListenFailure::class.java) { orderLink("https://youtube.com.example.org/", "3:23") }
        assertThrows(ListenFailure::class.java) { orderLink("https://youtu.be/example_id1", "") }
        for (bad in listOf("0:00", "0:60", "-1:34", "1", "1:2")) assertNull(durationMillis(bad))
    }

    @Test fun originLinkUsesRoomTimeAndDoesNotExposeStream() {
        assertEquals("https://www.youtube.com/watch?v=example_id1&t=64s",
            track.copy(streamUrl = "https://rd.ry.mk/test").sourcePage(64900))
        assertNull(track.copy(sourceId = null, playUrl = "https://example.org/watch?v=example_id1").sourcePage())
        assertNull(track.copy(source = "upload").sourcePage())
        assertNull(track.copy(cover = "https://i.ytimg.com.example.com/x").artwork())
    }

    @Test fun filteringDoesNotChangeQueueTimes() {
        val snap = sample(null, RoomState(track, 1000, serverNow = 31000), 0)
        assertEquals(105000L, snap.waitMs(0, 0))
        assertEquals(115000L, snap.waitMs(5000, 15000))
        assertEquals(15000L, snap.waitMs(200000, 15000))
        for (term in listOf("EXAM", " 小林", "artist", "YouTube")) assertTrue(track.matchesFilter(term))
        assertFalse(track.matchesFilter("other"))
    }

    @Test fun queueWritesUseTrackRecordAndHistoryCanBeReadded() = runBlocking {
        val calls = mutableListOf<String>()
        val payload = """{"status":true,"state":{"serverNow":100,"queue":[{"id":7,"title":"T","source":"upload","durationMs":135000}]},"listeners":{"count":0}}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method != "GET") {
                val body = Buffer()
                request.body?.writeTo(body)
                calls.add("${request.method} ${request.url.encodedPath.substringAfter("/listen")} ${body.readUtf8()}".trim())
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("OK")
                .code(200).body(payload.toResponseBody()).build()
        }.build()
        val room = ListenRoom(client, this, {}, { "test" }, { 123 })
        room.receive(AppJson.parseToJsonElement(payload).jsonObject)
        val old = track.copy(id = 8)
        assertTrue(runCatching { room.submit(RoomAction.Remove(old)) }.exceptionOrNull() is ListenFailure)
        assertTrue(runCatching { room.submit(RoomAction.Schedule(old, "next")) }.exceptionOrNull() is ListenFailure)
        room.submit(RoomAction.Schedule(old, "end", fromHistory = true))
        room.submit(RoomAction.Schedule(track, "next"))
        room.submit(RoomAction.Remove(track))
        room.submit(orderLink("https://youtu.be/example_id1", "2:15"))
        assertEquals(listOf(
            """POST /tracks/8/schedule {"when":"end"}""",
            """POST /tracks/7/schedule {"when":"next"}""",
            "DELETE /tracks/7",
            """POST /tracks {"input":"https://www.youtube.com/watch?v=example_id1","durationMs":135000}"""
        ), calls)
        assertFalse(room.joined)
    }

    private fun delayedRefresh(fail: Boolean) = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            check(release.await(3, TimeUnit.SECONDS))
            if (fail) throw java.io.IOException("simulated failure")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"status":true,"state":{"serverNow":99},"listeners":{"count":1}}""".toResponseBody()).build()
        }.build()
        val room = ListenRoom(client, this, {}, { null }, { 100 })
        val refresh = room.refreshAsync()
        yield()
        try {
            assertTrue(started.await(3, TimeUnit.SECONDS))
            room.receive(AppJson.parseToJsonElement("""{"type":"listen_state","state":{"serverNow":101}}""").jsonObject)
            room.receive(AppJson.parseToJsonElement("""{"type":"listen_listeners","count":8}""").jsonObject)
        } finally {
            release.countDown()
        }
        refresh.join()
        assertEquals(101L, room.snapshot.value?.state?.serverNow)
        assertEquals(8, room.audience.value.count)
        assertFalse(room.loadError.value)
    }

    @Test fun olderRefreshCannotReplaceNewerRoomAndListenerFrames() = delayedRefresh(false)
    @Test fun oldNetworkErrorCannotMaskSuccessfulSocketUpdate() = delayedRefresh(true)

    @Test fun manualResyncDoesNotLeaveOrRejoinTheRoom() = runBlocking {
        val calls = mutableListOf<Boolean>()
        val room = ListenRoom(OkHttpClient(), this, { calls.add(it) }, { null }, { 1000 })
        room.setJoined(true)
        room.resync()
        assertEquals(1L, room.restart.value)
        assertEquals(listOf(true), calls)
        room.pause()
        assertEquals(listOf(true, false), calls)
    }
}
