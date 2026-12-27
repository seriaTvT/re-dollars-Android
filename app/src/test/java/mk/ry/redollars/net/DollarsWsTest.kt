package mk.ry.redollars.net

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.junit.Assert.*
import org.junit.Test

class DollarsWsTest {
    private class Socket(val listener: WebSocketListener) : WebSocket {
        var closed = false
        override fun close(code: Int, reason: String?): Boolean {
            closed = true
            return true
        }
        override fun cancel() { closed = true }
        override fun request(): Request = error("unused")
        override fun queueSize() = 0L
        override fun send(text: String) = true
        override fun send(bytes: ByteString) = true
        fun fail() = listener.onFailure(this, java.io.IOException("offline"), null)
    }

    @Test fun replaceAndRetry() = runBlocking {
        val sockets = mutableListOf<Socket>()
        val factory = object : WebSocket.Factory {
            override fun newWebSocket(request: Request, listener: WebSocketListener) =
                Socket(listener).also { sockets.add(it) }
        }
        val ws = DollarsWs(factory, this) {}
        ws.connect(0)
        ws.connect(123)
        assertTrue(sockets.first().closed)
        sockets.first().fail()
        ws.retryNow()
        assertEquals(2, sockets.size)
        sockets.last().fail()
        withTimeout(2000) { ws.retrySeconds.first { it > 0 } }
        ws.retryNow()
        ws.retryNow()
        assertEquals(3, sockets.size)
        assertEquals(0, ws.retrySeconds.value)
        ws.setActive(false)
        sockets.last().fail()
        ws.retryNow()
        assertEquals(3, sockets.size)
        ws.setActive(true)
        assertEquals(4, sockets.size)
        ws.close()
        ws.retryNow()
        assertEquals(4, sockets.size)
    }

    @Test fun offlineAndHandoverRespectForegroundAndLiveService() = runBlocking {
        val sockets = mutableListOf<Socket>()
        val ws = DollarsWs(object : WebSocket.Factory {
            override fun newWebSocket(request: Request, listener: WebSocketListener) =
                Socket(listener).also { sockets.add(it) }
        }, this) {}
        ws.networkChanged(false)
        ws.connect(123)
        ws.retryNow()
        assertTrue(sockets.isEmpty())
        ws.networkChanged(true)
        ws.networkChanged(true)
        assertEquals(1, sockets.size)
        ws.networkChanged(true, replaced = true)
        assertTrue(sockets.first().closed)
        assertEquals(2, sockets.size)
        sockets.first().fail()
        ws.networkChanged(false)
        assertTrue(sockets.last().closed)
        assertEquals(0, ws.retrySeconds.value)
        ws.setActive(false)
        ws.networkChanged(true)
        assertEquals(2, sockets.size)
        ws.setActive(false, listening = true)
        assertEquals(3, sockets.size)
        ws.networkChanged(false)
        ws.networkChanged(true)
        assertEquals(4, sockets.size)
        ws.close()
        ws.networkChanged(true, replaced = true)
        assertEquals(4, sockets.size)
    }

    @Test fun notificationsAreBoundToTheCurrentIdentifiedSocket() = runBlocking {
        val sockets = mutableListOf<Socket>()
        val owners = mutableListOf<Long>()
        val ws = DollarsWs(object : WebSocket.Factory {
            override fun newWebSocket(request: Request, listener: WebSocketListener) =
                Socket(listener).also { sockets.add(it) }
        }, this) { if (it is WsEvent.Notification) owners.add(it.owner) }
        val frame = """{"type":"notification","payload":{"message_id":1,"uid":99}}"""
        ws.connect(42)
        val old = sockets.last()
        old.listener.onMessage(old, frame)
        ws.connect(43)
        old.listener.onMessage(old, frame)
        sockets.last().let { it.listener.onMessage(it, frame) }
        assertEquals(listOf(42L, 43L), owners)
        ws.close()
    }
}
