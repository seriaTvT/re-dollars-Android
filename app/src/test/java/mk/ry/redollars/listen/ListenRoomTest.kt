package mk.ry.redollars.listen

import mk.ry.redollars.net.AppJson
import org.junit.Assert.*
import org.junit.Test

class ListenRoomTest {
    private val track = Track(12, "Example", "upload", 24000)
    private val state = RoomState(track, 90000, serverNow = 100000)

    @Test fun lateJoinUsesMonotonicClockAndClamps() {
        val snapshot = sample(null, state, 20000)
        assertEquals(10000L, snapshot.position(20000))
        assertEquals(13000L, snapshot.position(23000))
        assertEquals(0L, snapshot.position(100))
        assertEquals(24000L, snapshot.position(99000))
    }

    @Test fun idleHasNoPosition() {
        val idle = AppJson.decodeFromString<RoomState>("""{"serverNow":123,"current":null,"queue":[]}""")
        assertEquals(0L, sample(null, idle, 100).position(300))
        assertNull(idle.current)
    }

    @Test fun olderResponseCannotUndoNewSong() {
        val old = sample(null, state, 1000)
        val next = state.copy(current = track.copy(id = 13), startedAtMs = 115000, serverNow = 115500)
        val updated = sample(old, next, 16500)
        assertSame(updated, sample(updated, state, 16600))
        assertEquals(500L, updated.position(16500))
    }

    @Test fun latePacketOnlySlightlyAdjustsClock() {
        val start = sample(null, state, 2000)
        val later = sample(start, state.copy(serverNow = 101000), 3500)
        assertEquals(start.offset - 50, later.offset)
        assertEquals(start.offset + 10, sample(later, state.copy(serverNow = 102010), 4000).offset)
    }

    @Test fun acceptOnlyKnownHttpsMediaHosts() {
        assertNull(track.copy(playUrl = "file:///sdcard/private").audioUrl())
        assertNull(track.copy(streamUrl = "https://rd.ry.mk.example.com/audio").audioUrl())
        assertNull(track.copy(source = "youtube", playUrl = "https://www.youtube.com/watch").audioUrl())
        assertEquals("https://lsky.ry.mk/test.mp3", track.copy(playUrl = "https://lsky.ry.mk/test.mp3").audioUrl())
        assertEquals("https://rd.ry.mk/test", track.copy(streamUrl = "https://rd.ry.mk/test").audioUrl())
    }
}
