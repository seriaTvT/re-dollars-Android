package mk.ry.redollars.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HistoryPage(
    val messages: List<MessageDto>,
    @SerialName("has_more_before") val before: Boolean,
    @SerialName("has_more_after") val after: Boolean,
) {
    fun extend(other: HistoryPage, older: Boolean): HistoryPage {
        val rows = (messages + other.messages).associateBy { it.id }.values.sortedBy { it.id }
        return if (older) copy(messages = rows, before = other.before && rows.size > messages.size)
        else copy(messages = rows, after = other.after && rows.size > messages.size)
    }
}

internal fun MessageDto.visibleTo(blocked: Set<Long>): MessageDto? {
    if (uid in blocked) return null
    val quote = replyDetails ?: return this
    return if (quote.uid in blocked)
        copy(replyDetails = quote.copy(content = "[已屏蔽]", firstImage = null)) else this
}
