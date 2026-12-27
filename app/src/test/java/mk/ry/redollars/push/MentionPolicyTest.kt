package mk.ry.redollars.push

import mk.ry.redollars.net.*
import org.junit.Assert.*
import org.junit.Test

class MentionPolicyTest {
    private val item = NotificationItem(1, "mention", 1800000001, 55, 8, "A", "", "hello")

    @Test fun ignorePriorAndDuplicateMessages() {
        assertFalse(shouldAlert(item, 1800000002, emptyList()))
        assertFalse(shouldAlert(item.copy(type = "reply", id = 2), 0, listOf("55")))
        assertTrue(shouldAlert(item, 1800000001, listOf("54")))
    }

    @Test fun rejectUnrelatedOrInvalidEvents() {
        assertFalse(shouldAlert(item.copy(type = "other"), 0, emptyList()))
        assertFalse(shouldAlert(item.copy(messageId = 0), 0, emptyList()))
        assertFalse(shouldAlert(item.copy(uid = 0), 0, emptyList()))
    }

    @Test fun normalizeTimeAndUid() {
        val rest = AppJson.decodeFromString<NotificationRestDto>(
            """{"id":1,"message_id":"55","timestamp":"1800000001000","message":{"uid":8}}""").toItem()
        assertEquals(8L, rest.uid)
        assertFalse(shouldAlert(rest, 1800000002, emptyList()))
        assertTrue(shouldAlert(rest, 1800000001, emptyList()))
        val live = AppJson.decodeFromString<NotificationWsDto>(
            """{"id":1,"message_id":55,"timestamp":1800000001,"uid":"8","type":"reply"}""").toItem()
        assertFalse(shouldAlert(live, 0, listOf(rest.messageId.toString())))
    }
}
