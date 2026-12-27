package mk.ry.redollars.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class DraftMediaTest {
    @Test fun identifiesCompleteMediaAndIgnoresExamples() {
        val text = "[code](bgm24)[/code] (bgm9999)[img]https://example.org/a.png[/img]" +
            "(blake_05)[sticker]https://example.org/b[/sticker][img]file:///bad[/img]"
        assertEquals(listOf("图片", "表情", "贴纸"), draftMedia(text).map { it.label })
    }

    @Test fun removingOneDuplicatePreservesTextAndReverseSelection() {
        val text = "猫(bgm24)鱼(bgm24)🐟"
        val token = draftMedia(text).last()
        val result = TextFieldValue(text, TextRange(text.length, 3)).withoutMedia(token.range)
        assertEquals("猫(bgm24)鱼🐟", result.text)
        assertEquals(TextRange(result.text.length, 3), result.selection)
    }

    @Test fun cursorInsideRemovedTokenMovesToStart() {
        val text = "a(bgm25)b"
        val result = TextFieldValue(text, TextRange(4)).withoutMedia(draftMedia(text).single().range)
        assertEquals(TextRange(1), result.selection)
    }

    @Test fun onlyIsolatedStickersCanLeaveTheBubble() {
        assertEquals("https://example.org/a", standaloneSticker("[sticker]https://example.org/a[/sticker]"))
        assertEquals("https://lain.bgm.tv/img/smiles/tv/01.gif", standaloneSticker(" (bgm24) "))
        for (mixed in listOf("a(bgm24)", "(bgm24)(bgm25)", "[code](bgm24)[/code]",
            "[img]https://example.org/b[/img]", "[sticker]file:///private[/sticker]")) {
            assertEquals(null, standaloneSticker(mixed))
        }
    }

    @Test fun recentPicksAreUniqueAndBounded() {
        val codes = (1..40).map { "(bgm$it)" }
        val updated = recentCodes(codes, "(bgm20)")
        assertEquals(32, updated.size)
        assertEquals("(bgm20)", updated.first())
        assertEquals(updated.distinct(), updated)
    }
}
