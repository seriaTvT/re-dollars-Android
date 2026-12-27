package mk.ry.redollars.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import mk.ry.redollars.data.db.toEntity
import mk.ry.redollars.data.db.toDto
import mk.ry.redollars.net.AppJson
import mk.ry.redollars.net.LinkPreview
import mk.ry.redollars.net.MessageDto
import mk.ry.redollars.ui.render.previewFor
import org.junit.Assert.*
import org.junit.Test

class TextToolsTest {
    @Test fun emptySelectionInsertsAtCursorAndTogglesOff() {
        val before = TextFieldValue("甲乙", TextRange(1))
        val after = before.toggleFormat("mask")
        assertEquals("甲[mask][/mask]乙", after.text)
        assertEquals(TextRange(7), after.selection)
        assertEquals(before, after.toggleFormat("mask"))
    }

    @Test fun reversedSelectionSurvivesNestedFormatting() {
        val input = TextFieldValue("(bgm24)尾", TextRange(7, 0))
        val bold = input.toggleFormat("b")
        val both = bold.toggleFormat("i")
        assertEquals("[b][i](bgm24)[/i][/b]尾", both.text)
        assertEquals(TextRange(13, 6), both.selection)
        assertEquals(input, both.toggleFormat("i").toggleFormat("b"))
    }

    @Test fun backendPreviewSurvivesRoomRoundTrip() {
        val row = AppJson.decodeFromString<MessageDto>("""{"id":1,"uid":2,"timestamp":"3",
            "link_previews":{"https://bgm.tv/":{"title":"番组计划","description":null,"image":"ignored"}}}""")
        assertEquals(LinkPreview("番组计划"), row.toEntity().toDto().linkPreviews["https://bgm.tv/"])
        assertTrue(row.toEntity().copy(previewsJson = null).toDto().linkPreviews.isEmpty())
    }

    @Test fun hiddenAndUnrelatedLinksCannotProduceCards() {
        val previews = mapOf("https://bgm.tv/" to LinkPreview("番组计划"))
        val body = buildAnnotatedString { append("查看剧透") }
        assertNull(previewFor(body, previews))
        fun text(url: String) = buildAnnotatedString { withLink(LinkAnnotation.Url(url)) { append("标签") } }
        assertNull(previewFor(text("https://example.org/"), previews))
        assertEquals("bgm.tv", previewFor(text("https://bgm.tv/"), previews)?.host)
    }
}
