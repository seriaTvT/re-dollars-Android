package mk.ry.redollars.ui.chat

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineSmileysTest {
    @Test fun codesAreOneCursorStepAndOffsetsRoundTrip() {
        val raw = "猫(bgm24)(blake_05)🐟\n(musume_03)"
        val editor = InlineSmileys(raw)
        val displayed = editor.filter(AnnotatedString(raw)).text
        assertEquals(7, displayed.length)
        assertEquals(8, editor.transformedToOriginal(2))
        for (i in 0..displayed.length) {
            assertEquals(i, editor.originalToTransformed(editor.transformedToOriginal(i)))
        }
        val offsets = (0..raw.length).map(editor::originalToTransformed)
        assertTrue(offsets.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test fun stickersAndPicturesStayInTray() {
        val editor = InlineSmileys("[img]https://x/a[/img][sticker]https://x/b[/sticker]" +
            "(bgm25)[emoji]https://x/c[/emoji](bmoCabc)[code](bgm24)[/code]")
        assertEquals(3, editor.items.size)
        assertEquals(listOf("图片", "贴纸"), editor.attachments.map { it.label })
    }

    @Test fun backspaceAndDeleteRemoveOneWholeSmiley() {
        val raw = "A(bgm24)(bgm25)B"
        val old = TextFieldValue(raw, TextRange(8))
        val editor = InlineSmileys(raw)
        val back = editor.normalize(old, TextFieldValue(raw.removeRange(7, 8), TextRange(7)))
        assertEquals("A(bgm25)B", back.text)
        assertEquals(TextRange(1), back.selection)
        val forward = editor.normalize(old, TextFieldValue(raw.removeRange(8, 9), TextRange(8)))
        assertEquals("A(bgm24)B", forward.text)
        assertEquals(TextRange(8), forward.selection)
    }

    @Test fun leaveTypingCompositionAndIncompleteCodesAlone() {
        val editor = InlineSmileys("输入(bgm24")
        assertEquals(0, editor.items.size)
        val next = TextFieldValue("输入(bgm24中", TextRange(9), TextRange(8, 9))
        assertEquals(next, editor.normalize(TextFieldValue(editor.raw), next))
    }
}
