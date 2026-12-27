package mk.ry.redollars.listen

import org.junit.Assert.*
import org.junit.Test

class RoomVideoTest {
    private val track = Track(77, "Title", "youtube", 30_000, sourceId = "example_id1")
    private val state = RoomState(track, 50_000, serverNow = 56_000)
    private val video = requireNotNull(state.videoKey())

    @Test fun lateJoinAndExpiry() {
        val snapshot = sample(null, state, 1000)
        assertEquals(6000L, snapshot.videoPosition(video, 1000))
        assertEquals(8000L, snapshot.videoPosition(video, 3000))
        assertNull(snapshot.videoPosition(video, 25000))
    }

    @Test fun replayAndNewItemsDiscardOldPlayer() {
        val snapshot = sample(null, state, 1000)
        assertNull(snapshot.videoPosition(video.copy(record = 78), 1500))
        assertNull(snapshot.videoPosition(video.copy(start = 55_000), 1500))
        assertNull(snapshot.videoPosition(video.copy(video = "example_id2"), 1500))
        assertNull(state.copy(startedAtMs = null).videoKey())
        assertNull(state.copy(current = track.copy(source = "upload")).videoKey())
    }

    @Test fun onlyVideoIdsEnterPlayerDocument() {
        assertNull(track.copy(sourceId = "invalid</script>").youtubeVideoId())
        assertThrows(IllegalArgumentException::class.java) { RoomVideo.html("</script>", 0, 80) }
        val page = RoomVideo.html(video.video, 6400, 80)
        assertTrue(page.contains("start:6"))
        assertTrue(page.contains("origin:location.origin"))
        assertFalse(page.contains("AndroidPost"))
        assertNull(track.copy(streamUrl = "https://rd.ry.mk/test").audioUrl())
    }

    @Test fun explicitFallbacks() {
        assertEquals(RoomVideo.label(-101), RoomVideo.label(-150))
        assertTrue(RoomVideo.label(-153).contains("来源"))
        assertTrue(RoomVideo.label(RoomVideo.BLOCKED).contains("点按"))
    }
}
