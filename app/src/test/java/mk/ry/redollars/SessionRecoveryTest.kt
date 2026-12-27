package mk.ry.redollars

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SessionRecoveryTest {
    @Test fun onlineTimeoutRetriesTwiceThenWaitsForManualAction() = runBlocking {
        val waits = mutableListOf<Long>()
        var attempts = 0
        val retry = SessionRecovery(this, { attempts++ }, { waits.add(it) })
        retry.update(true, true)
        repeat(3) { retry.failed(temporary = true, silent = true); yield() }
        assertEquals(listOf(2000L, 8000L), waits)
        assertEquals(2, attempts)
        assertTrue(retry.exhausted)
        retry.update(false, false)
        retry.update(true, true)
        yield()
        assertEquals(2, attempts)
        retry.reset()
        retry.request()
        yield()
        assertEquals(3, attempts)
        assertFalse(retry.exhausted)
    }

    @Test fun offlineAndBackgroundDeferAndCoalesceRecovery() = runBlocking {
        var attempts = 0
        val retry = SessionRecovery(this, { attempts++ })
        retry.update(true, false)
        retry.request()
        retry.update(false, true)
        yield()
        assertEquals(0, attempts)
        retry.update(true, true)
        retry.update(true, true)
        yield()
        assertEquals(1, attempts)
    }

    @Test fun stopDuringDelayThenResumeOrCancel() = runBlocking {
        var attempts = 0
        val gate = CompletableDeferred<Unit>()
        val retry = SessionRecovery(this, { attempts++ }, { gate.await() })
        retry.update(true, true)
        retry.failed(true, true)
        yield()
        retry.update(false, true)
        gate.complete(Unit)
        yield()
        assertEquals(0, attempts)
        retry.update(true, true)
        yield()
        assertEquals(1, attempts)
        retry.failed(true, true)
        retry.reset()
        yield()
        assertEquals(1, attempts)
    }

    @Test fun explicitLoginAndInvalidIdentityNeverRetry() = runBlocking {
        val retry = SessionRecovery(this, { fail("unexpected retry") }, {})
        retry.update(true, true)
        retry.failed(true, false)
        yield()
        retry.failed(false, true)
        yield()
        assertFalse(retry.pending)
        assertFalse(retry.exhausted)
    }
}
