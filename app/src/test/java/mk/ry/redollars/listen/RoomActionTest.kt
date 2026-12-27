package mk.ry.redollars.listen

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import mk.ry.redollars.net.AppJson
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class RoomActionTest {
    private val current = Track(12, "Test", "upload", 24000)
    private val frame = AppJson.parseToJsonElement("""
        {"type":"listen_state","state":{"current":{"id":12,"source":"upload","title":"Test",
        "durationMs":24000},"serverNow":100000,"startedAtMs":90000}}
    """).jsonObject

    @Test fun skipUsesConfirmedTrackAndSessionOnlyOnce() = runBlocking {
        val requests = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.method == "POST") {
                val buffer = Buffer()
                request.body!!.writeTo(buffer)
                requests.add("${request.url.encodedPath} ${request.header("Authorization")} ${buffer.readUtf8()}")
            }
            Response.Builder().protocol(Protocol.HTTP_1_1).code(200).message("OK").request(request)
                .body("""{"status":true,"state":{"serverNow":110000},"listeners":{"count":0}}""".toResponseBody()).build()
        }.build()
        val room = ListenRoom(client, this, {}, { "mock" }, { 1000 })
        room.receive(frame)
        room.submit(RoomAction.Skip(current))
        assertNull(room.snapshot.value?.state?.current)
        assertTrue(runCatching { room.submit(RoomAction.Skip(current)) }.exceptionOrNull() is ListenFailure)
        assertEquals(listOf("""/api/v1/listen/control Bearer mock {"action":"skip","trackId":12}"""), requests)
    }

    @Test fun guestCannotModifyRoom() = runBlocking {
        val room = ListenRoom(OkHttpClient.Builder().addInterceptor { error("unexpected request") }.build(),
            this, {}, { null }, { 1000 })
        room.receive(frame)
        room.receive(AppJson.parseToJsonElement("""{"type":"listen_listeners","count":3,"users":[]}""").jsonObject)
        assertEquals(3, room.audience.value.count)
        assertFalse(room.joined)
        assertTrue(runCatching { room.submit(RoomAction.Remove(current)) }.exceptionOrNull() is ListenFailure)
    }
}
