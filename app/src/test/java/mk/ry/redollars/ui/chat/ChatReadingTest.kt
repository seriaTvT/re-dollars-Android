package mk.ry.redollars.ui.chat

import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.ui.render.copyBody
import mk.ry.redollars.ui.render.messagePreview
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatReadingTest {
    private fun row(id: Long, uid: Long = 42, deleted: Boolean = false) =
        MessageDto(id, 0, uid, isDeleted = deleted)

    @Test fun initialAndHistoryRowsDoNotCount() {
        val rows = listOf(row(1), row(5))
        assertEquals(emptyList<MessageDto>(), unreadMessages(rows, null, 42))
        assertEquals(emptyList<MessageDto>(), unreadMessages(rows, 5, null))
    }

    @Test fun incomingOnlyInReadingOrder() {
        val rows = listOf(row(5), row(7), row(8, 13), row(10, deleted = true), row(11))
        assertEquals(listOf(7L, 11L), unreadMessages(rows, 5, 13).map { it.id })
        assertEquals(listOf(7L, 8L, 11L), unreadMessages(rows.drop(1), 5, null).map { it.id })
    }

    @Test fun copyPreservesUserFormatting() {
        val body = "[b]好[/b] (bgm24) [quote]原文[/quote]"
        assertEquals(body, copyBody("[quote=9000000000][/quote]" + body))
        assertEquals(body, copyBody(body))
    }

    @Test fun previewHidesMediaUrls() {
        assertEquals("[表情] (bgm24)", messagePreview("[emoji]https://example.org/icon.png[/emoji] (bgm24)"))
        assertEquals("你好 [贴纸][图片][语音][视频][附件]", messagePreview(
            "[quote=123][/quote][b]你好[/b]\n[sticker]a[/sticker][IMG]b[/IMG]" +
                "[audio]c[/audio][video]d[/video][file=name]e[/file]"))
    }
}
