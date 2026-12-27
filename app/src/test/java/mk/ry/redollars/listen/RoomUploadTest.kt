package mk.ry.redollars.listen

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class RoomUploadTest {
    private val track = RoomAction.Upload("https://example.org/fixture", "fixture", 5000)

    @Test fun cancelAtFullProgressPreventsQueueSubmissionAndIgnoresLateProgress() = runBlocking {
        val gate = RoomUpload()
        lateinit var late: (Int) -> Unit
        var submissions = 0
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.prepare { report ->
                late = report
                report(100)
                try { awaitCancellation() } catch (_: CancellationException) { track }
            }
            submissions++
        }
        assertEquals(100, gate.progress.value)
        assertTrue(gate.cancel())
        job.join()
        assertEquals(0, submissions)
        assertNull(gate.progress.value)
        assertFalse(gate.cancel())
        gate.prepare { report ->
            report(20)
            late(99)
            assertEquals(20, gate.progress.value)
            track
        }
        assertNull(gate.progress.value)
    }

    @Test fun cannotCancelOnceQueueRequestStarts() = runBlocking {
        val gate = RoomUpload()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            assertEquals(track, gate.prepare { track })
            yield()
        }
        assertNull(gate.progress.value)
        assertFalse(gate.cancel())
        job.join()
        assertFalse(job.isCancelled)
    }
}
