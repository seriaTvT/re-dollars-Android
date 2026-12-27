package mk.ry.redollars.ui.chat

import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.net.SEARCH_LIMIT
import mk.ry.redollars.net.visibleTo

/** The server counts raw hits, including overlaps and messages hidden by the client. */
internal data class SearchResults(
    val hits: List<MessageDto> = emptyList(),
    val offset: Int = 0,
    val more: Boolean = false,
    val searched: Boolean = false,
    val retryOffset: Int? = null,
) {
    fun receive(from: Int, page: List<MessageDto>?): SearchResults {
        if (page == null) return copy(retryOffset = from)
        val previous = if (from == 0) emptyList() else hits
        return SearchResults(
            hits = (previous + page).associateBy { it.id }.values.toList(),
            offset = from + page.size,
            more = page.size >= SEARCH_LIMIT,
            searched = true,
        )
    }

    fun visible(blocked: Set<Long>) = hits.mapNotNull {
        if (it.id <= 0 || it.isDeleted) null else it.visibleTo(blocked)
    }
}
