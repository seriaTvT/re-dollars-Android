package mk.ry.redollars.listen

enum class Listening { OFF, PLAYING, PAUSED }

/** Retry only recoverable failures. A new track gets its own budget. */
internal class PlaybackRetry {
    private var attempts = 0
    private var due: Long? = null

    fun reset() {
        attempts = 0
        due = null
    }

    fun failed(now: Long, recoverable: Boolean): Boolean {
        if (!recoverable || attempts >= 3) {
            due = null
            return false
        }
        due = now + (2000L shl attempts++)
        return true
    }

    fun take(now: Long): Boolean {
        if (now < (due ?: return false)) return false
        due = null
        return true
    }
}

internal fun Snapshot.waitMs(now: Long, ahead: Long): Long {
    val remaining = (state.current?.durationMs ?: 0L) - position(now)
    return remaining.coerceAtLeast(0) + ahead.coerceAtLeast(0)
}

internal fun Track.matchesFilter(input: String): Boolean {
    val query = input.trim()
    return query.isEmpty() || title.contains(query, true) || subtitle.contains(query, true)
}
