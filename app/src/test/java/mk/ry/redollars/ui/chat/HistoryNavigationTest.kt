package mk.ry.redollars.ui.chat

import kotlinx.coroutines.*
import mk.ry.redollars.net.*
import org.junit.Assert.*
import org.junit.Test

class HistoryNavigationTest {
    private fun page(vararg ids: Long) = HistoryPage(ids.map { MessageDto(it, 1, 7) }, true, true)

    @Test fun mergePagesWithoutDuplicatesOrGapsInOrdering() {
        val center = page(20, 31, 55)
        val earlier = center.extend(page(5, 20, 31), true)
        val later = earlier.extend(page(31, 55, 89), false)
        assertEquals(listOf(5L, 20L, 31L, 55L, 89L), later.messages.map { it.id })
        assertFalse(later.extend(page(55, 89), false).after)
        assertFalse(later.extend(page(5, 20), true).before)
    }

    @Test fun blockedUsersAndQuotedMediaStayHidden() {
        val row = MessageDto(15, 1, 7, replyDetails = ReplyDetails(8, content = "text", firstImage = "image"))
        assertNull(row.visibleTo(setOf(7)))
        val reply = row.visibleTo(setOf(8))!!.replyDetails!!
        assertNull(reply.firstImage)
        assertEquals("[已屏蔽]", reply.content)
    }

    @Test fun cancelledRequestCannotReplaceNewerNavigation() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val history = HistoryNavigation { if (it == 20L) gate.await(); page(it) }
        val old = async(start = CoroutineStart.UNDISPATCHED) { history.load(20) }
        history.reset()
        assertTrue(history.load(30))
        gate.complete(Unit)
        assertFalse(old.await())
        assertEquals(30L, history.page!!.messages.single().id)
    }

    @Test fun failureKeepsPreviousPageAndAllowsRetry() = runBlocking {
        var fail = false
        val history = HistoryNavigation { if (fail) error("offline") else page(it) }
        history.load(42)
        fail = true
        assertFalse(history.load(23))
        assertFalse(history.loading)
        assertNotNull(history.error)
        assertEquals(42L, history.page!!.messages.single().id)
        fail = false
        assertTrue(history.load(23))
        assertNull(history.error)
    }
}
