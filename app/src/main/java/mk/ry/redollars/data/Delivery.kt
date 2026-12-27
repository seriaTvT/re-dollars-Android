package mk.ry.redollars.data

import kotlinx.serialization.Serializable
import mk.ry.redollars.net.MessageDto

/** A matching echo is evidence, not an idempotency key. Only the original
 * browser receipt may automatically clear the draft. */
@Serializable
internal data class Delivery(
    val uid: Long,
    val body: String,
    val afterId: Long,
    val startedSec: Long,
) {
    fun matches(row: MessageDto): Boolean =
        row.uid == uid && row.id > afterId && !row.isDeleted &&
            row.timestamp in (startedSec - 3)..(startedSec + 120) &&
            normalize(row.message) == normalize(body)

    fun samePost(owner: Long, text: String) = owner == uid && normalize(text) == normalize(body)

    private fun normalize(text: String) = text.trim().replace(deliverySpaces, " ")
}

// Keep the generated serializer companion accessible to release-mode callers.
private val deliverySpaces = Regex("""\s+""")
