package mk.ry.redollars.ui.chat

import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.net.SEARCH_LIMIT
import org.junit.Assert.*
import org.junit.Test

class SearchResultsTest {
    private val page = (1L..SEARCH_LIMIT.toLong()).map { MessageDto(it, 100, 7) }

    @Test fun failedFirstPageIsDifferentFromAnEmptySearch() {
        val first = SearchResults().receive(0, null)
        assertEquals(0, first.retryOffset)
        assertFalse(first.searched)
        val empty = first.receive(0, emptyList())
        assertTrue(empty.searched)
        assertFalse(empty.more)
        assertNull(empty.retryOffset)
    }

    @Test fun blockedPageStillAdvancesAndFailuresPreserveResults() {
        val first = SearchResults().receive(0, page)
        assertTrue(first.visible(setOf(7L)).isEmpty())
        assertTrue(first.more)
        assertEquals(SEARCH_LIMIT, first.offset)
        val failed = first.receive(first.offset, null)
        assertEquals(first.hits, failed.hits)
        assertEquals(first.offset, failed.retryOffset)
        val last = failed.receive(failed.retryOffset!!, listOf(page.last(), MessageDto(44, 100, 8)))
        assertEquals(SEARCH_LIMIT + 2, last.offset)
        assertEquals(SEARCH_LIMIT + 1, last.hits.size)
        assertEquals(listOf(44L), last.visible(setOf(7L)).map { it.id })
        assertFalse(last.more)
        assertNull(last.retryOffset)
    }

    @Test fun deletedOverlapRemovesStaleText() {
        val first = SearchResults().receive(0, page)
        val result = first.receive(first.offset, listOf(page.last().copy(isDeleted = true)))
        assertEquals(page.dropLast(1), result.visible(emptySet()))
    }
}
