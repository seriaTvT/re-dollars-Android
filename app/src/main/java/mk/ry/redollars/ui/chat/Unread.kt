package mk.ry.redollars.ui.chat

import mk.ry.redollars.net.MessageDto

/** Only count visible incoming messages after the last live edge we saw. */
internal fun unreadMessages(messages: List<MessageDto>, lastReadId: Long?, ownUid: Long?): List<MessageDto> {
    if (lastReadId == null) return emptyList()
    return messages.asReversed().takeWhile { it.id > lastReadId }
        .filter { it.uid != ownUid && !it.isDeleted }.asReversed()
}
