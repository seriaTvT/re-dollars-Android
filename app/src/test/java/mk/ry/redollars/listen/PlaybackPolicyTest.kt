package mk.ry.redollars.listen

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun pauseResumeAndExitChangeMembershipOnce() = runBlocking {
        val events = mutableListOf<Boolean>()
        val room = ListenRoom(OkHttpClient(), this, { events.add(it) }, { null })
        room.pause()
        assertEquals(Listening.OFF, room.listening.value)
        room.setJoined(true)
        room.pause()
        room.pause()
        assertEquals(Listening.PAUSED, room.listening.value)
        assertFalse(room.joined)
        room.setJoined(true)
        room.setJoined(true)
        room.setJoined(false)
        assertEquals(listOf(true, false, true, false), events)
    }

    @Test fun stopWhilePausedPreventsResumeAndDuplicateLeave() = runBlocking {
        val events = mutableListOf<Boolean>()
        val room = ListenRoom(OkHttpClient(), this, { events.add(it) }, { null })
        room.setJoined(true)
        room.pause()
        room.setJoined(false)
        assertEquals(Listening.OFF, room.listening.value)
        assertEquals(listOf(true, false), events)
    }

    @Test fun recoverableFailuresHaveThreeBoundedAttempts() {
        val retry = PlaybackRetry()
        for (delay in listOf(2000L, 4000L, 8000L)) {
            assertTrue(retry.failed(100, true))
            assertFalse(retry.take(99 + delay))
            assertTrue(retry.take(100 + delay))
            assertFalse(retry.take(101 + delay))
        }
        assertFalse(retry.failed(100, true))
        assertFalse(retry.take(Long.MAX_VALUE))
        retry.reset()
        assertTrue(retry.failed(100, true))
        assertTrue(retry.take(2100))
    }

    @Test fun changingTracksOrPermanentErrorDropsPendingRetry() {
        val retry = PlaybackRetry()
        retry.failed(1, true)
        retry.reset()
        assertFalse(retry.take(3000))
        assertFalse(retry.failed(2, false))
        assertFalse(retry.take(10000))
    }
}
