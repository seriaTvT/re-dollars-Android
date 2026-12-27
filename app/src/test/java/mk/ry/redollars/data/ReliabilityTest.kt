package mk.ry.redollars.data

import kotlinx.coroutines.runBlocking
import mk.ry.redollars.net.AppJson
import mk.ry.redollars.net.MessageDto
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class ReliabilityTest {
    private fun row(id: Long) = MessageDto(id, 1000, 2, message = "hello world")

    @Test fun sparseIdsUseActualPages() = runBlocking {
        val requests = mutableListOf<Long>()
        val result = catchUp(10, listOf(row(90000), row(91000)), 5) { cursor ->
            requests.add(cursor)
            when (cursor) {
                10L -> listOf(row(1530), row(89630))
                89630L -> listOf(row(90000).copy(message = "edited"), row(91000))
                else -> error("unexpected request")
            }
        }
        assertFalse(result.reset)
        assertEquals(listOf(10L, 89630L), requests)
        assertEquals(listOf(1530L, 89630L, 90000L, 91000L), result.rows.map { it.id })
        assertEquals("edited", result.rows[2].message)
    }

    @Test fun overlappingTailNeedsNoBridge() = runBlocking {
        val tail = listOf(row(500), row(670))
        for (anchor in listOf(0L, 500L, 600L)) {
            assertEquals(CatchUp(tail), catchUp(anchor, tail, 5) { error("unexpected request") })
        }
    }

    @Test fun failedOrStalledPageDoesNotResetCache() = runBlocking {
        for (page in listOf(emptyList(), listOf(row(12)))) {
            val result = runCatching {
                catchUp(10, listOf(row(25000)), 5) { if (it == 10L) listOf(row(12)) else page }
            }
            assertTrue(result.exceptionOrNull() is IOException)
        }
    }

    @Test fun deepHistoryUsesBoundedNumberOfPages() = runBlocking {
        var reads = 0
        val result = catchUp(10, listOf(row(8000)), 5) {
            reads++
            listOf(row(it + 10))
        }
        assertTrue(result.reset)
        assertEquals(5, reads)
        assertEquals(listOf(row(8000)), result.rows)
    }

    @Test fun receiptMustMatchSenderTimeAndNewId() {
        val attempt = Delivery(2, "hello  world", 50, 1000)
        assertTrue(attempt.matches(row(51)))
        assertFalse(attempt.matches(row(50)))
        assertFalse(attempt.matches(row(51).copy(uid = 3)))
        assertFalse(attempt.matches(row(51).copy(timestamp = 985)))
        assertFalse(attempt.matches(row(51).copy(timestamp = 9000)))
        assertFalse(attempt.matches(row(51).copy(message = "other")))
        assertFalse(attempt.matches(row(51).copy(isDeleted = true)))
    }

    @Test fun releaseCallerCanAccessDeliverySerializerAndReadOldDraft() {
        // Release inlines a direct getstatic Delivery.Companion in ChatViewModel.
        // A generic JSON round trip alone can pass in debug with a private companion.
        val companion = Delivery::class.java.getField("Companion")
        assertTrue(java.lang.reflect.Modifier.isPublic(companion.type.modifiers))
        val old = """{"uid":7,"body":"hi","afterId":25,"startedSec":1000}"""
        val record = AppJson.decodeFromString(Delivery.serializer(), old)
        assertEquals(Delivery(7, "hi", 25, 1000), record)
        assertEquals(record, AppJson.decodeFromString<Delivery>(AppJson.encodeToString(record)))
    }

    @Test fun persistedRetryGuardSeparatesAccountsAndReplyTargets() {
        val body = "[quote=800][/quote]hi"
        val stored = AppJson.encodeToString(Delivery(2, body, 1, 1000))
        val previous = AppJson.decodeFromString<Delivery>(stored)
        assertTrue(previous.samePost(2, " $body\n"))
        assertFalse(previous.samePost(3, body))
        assertFalse(previous.samePost(2, "[quote=801][/quote]hi"))
    }
}
