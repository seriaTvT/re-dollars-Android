package mk.ry.redollars.net

import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class UploadBodyTest {
    @Test fun unreportedAndIncorrectSizesCannotBypassTheLimit() {
        for (size in listOf(-1L, 0L, 1L, 5L, 9L)) {
            val body = UploadBody("image/jpeg", size, 5) { ByteArray(6).inputStream() }
            val sink = Buffer()
            assertThrows(IOException::class.java) { body.writeTo(sink) }
            assertTrue(sink.size <= 5)
        }
    }

    @Test fun exactlyAtLimitWorksAndProgressEndsAtHundred() {
        val progress = mutableListOf<Int>()
        val bytes = ByteArray(80_000)
        val length = bytes.size.toLong()
        val body = UploadBody("audio/mp4", length, length, { progress.add(it) }) { bytes.inputStream() }
        val sink = Buffer()
        body.writeTo(sink)
        assertEquals(length, sink.size)
        assertEquals(100, progress.last())
        assertTrue(body.isOneShot())
        val unknown = UploadBody("image/jpeg", -1, length) { bytes.inputStream() }
        assertEquals(-1L, unknown.contentLength())
        unknown.writeTo(Buffer())
    }

    @Test fun emptyShortAndInaccessibleFilesFailCleanly() {
        for (size in listOf(0, 2)) {
            val body = UploadBody("image/jpeg", 4, 5) { ByteArray(size).inputStream() }
            assertThrows(IOException::class.java) { body.writeTo(Buffer()) }
        }
        val denied = UploadBody("bad/type", -1, 5) { throw SecurityException() }
        assertThrows(IOException::class.java) { denied.writeTo(Buffer()) }
    }
}
