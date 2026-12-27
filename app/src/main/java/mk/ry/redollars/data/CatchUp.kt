package mk.ry.redollars.data

import mk.ry.redollars.net.MessageDto
import java.io.IOException

internal data class CatchUp(val rows: List<MessageDto>, val reset: Boolean = false)

/** IDs are sparse. Only crossing the oldest tail ID proves that the gap is closed.
 * Stage the pages until then so failure leaves the cached timeline untouched. */
internal suspend fun catchUp(
    anchor: Long,
    tail: List<MessageDto>,
    maxPages: Int,
    newer: suspend (Long) -> List<MessageDto>,
): CatchUp {
    val first = tail.minOfOrNull { it.id } ?: throw IOException("Missing live tail")
    if (anchor == 0L || first <= anchor) return CatchUp(tail)
    val bridge = mutableListOf<MessageDto>()
    var cursor = anchor
    repeat(maxPages) {
        val page = newer(cursor).filter { it.id > cursor }
        cursor = page.maxOfOrNull { it.id } ?: throw IOException("No progress during catch-up")
        bridge.addAll(page)
        if (cursor >= first) {
            return CatchUp((tail + bridge).associateBy { it.id }.values.sortedBy { it.id })
        }
    }
    // Bound network use after a long absence. Older pages remain available on demand.
    return CatchUp(tail, reset = true)
}
