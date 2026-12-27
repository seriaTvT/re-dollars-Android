package mk.ry.redollars.push

import mk.ry.redollars.net.NotificationItem

internal fun shouldAlert(item: NotificationItem, since: Long, seen: List<String>): Boolean {
    val timestamp = if (item.timestamp > 10_000_000_000L) item.timestamp / 1000 else item.timestamp
    return item.type in setOf("mention", "reply") && item.messageId > 0 && item.uid > 0 &&
        timestamp >= since && item.messageId.toString() !in seen
}

internal data class LiveReminder(val owner: Long, val requested: Boolean) {
    fun forAccount(uid: Long) = if (uid == owner) this else LiveReminder(uid, false)
    fun canRun(verifiedUid: Long?, allowed: Boolean) =
        requested && owner > 0 && owner == verifiedUid && allowed
}
