package mk.ry.redollars.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import kotlin.math.roundToInt
import mk.ry.redollars.bmo.BmoImage
import mk.ry.redollars.ui.render.SmileyImage

/** Keep the wire representation as the editor's source of truth. Each smiley
 * occupies one full-width glyph in the layout and one cursor step on screen. */
internal class InlineSmileys(val raw: String) : VisualTransformation, OffsetMapping {
    private val media = draftMedia(raw)
    val items = media.filter { it.inline }
    val attachments = media.filterNot { it.inline }
    private val positions = IntArray(items.size)
    private val display = buildAnnotatedString {
        var start = 0
        items.forEachIndexed { index, item ->
            append(raw.substring(start, item.range.first))
            positions[index] = length
            // A space at the end of a line can extend past the line box. Use a
            // full-width, breakable non-space so consecutive icons always wrap.
            withStyle(SpanStyle(fontSize = 1.45.em, color = Color.Transparent)) { append('图') }
            start = item.range.last + 1
        }
        append(raw.substring(start))
    }

    override fun filter(text: AnnotatedString): TransformedText {
        // BasicTextField can query the old transformation during an IME update.
        if (text.text != raw || items.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        return TransformedText(display, this)
    }

    override fun originalToTransformed(offset: Int): Int {
        var removed = 0
        for ((index, item) in items.withIndex()) {
            if (offset <= item.range.first) break
            if (offset <= item.range.last) return positions[index] + 1
            removed += item.range.last - item.range.first
        }
        return offset - removed
    }

    override fun transformedToOriginal(offset: Int): Int {
        val index = positions.binarySearch(offset)
        val previous = if (index >= 0) index - 1 else -index - 2
        if (previous < 0) return offset
        return items[previous].range.last + offset - positions[previous]
    }

    // Soft keyboards edit the raw text, so one backspace would otherwise leave
    // a broken token. Extend just the affected deletion to the token boundaries.
    fun normalize(old: TextFieldValue, next: TextFieldValue): TextFieldValue {
        if (items.isEmpty() || old.text != raw || next.composition != null) return next
        val count = raw.length - next.text.length
        if (count > 0 && next.selection.collapsed) {
            val start = next.selection.start
            val end = start + count
            val left = items.firstOrNull { start in it.range }?.range?.first ?: start
            val right = items.firstOrNull { end - 1 in it.range }?.range?.last?.plus(1) ?: end
            if ((left != start || right != end) && raw.removeRange(start, end) == next.text) {
                return TextFieldValue(raw.removeRange(left, right), TextRange(left))
            }
        }
        if (next.text != raw) return next
        fun snap(offset: Int, previous: Int): Int {
            val range = items.firstOrNull { offset > it.range.first && offset <= it.range.last }?.range
                ?: return offset
            return if (offset < previous) range.first else range.last + 1
        }
        return next.copy(selection = TextRange(snap(next.selection.start, old.selection.start),
            snap(next.selection.end, old.selection.end)))
    }

    @Composable
    fun Images(layout: TextLayoutResult?) {
        if (layout == null || layout.layoutInput.text.text != display.text) return
        val density = LocalDensity.current
        items.forEachIndexed { i, item ->
            val rect = layout.getBoundingBox(positions[i])
            val side = minOf(rect.width, rect.height) * .9f
            if (side > 0f) key(i, item.url) {
                Box(Modifier.offset {
                    IntOffset((rect.center.x - side / 2).roundToInt(), (rect.center.y - side / 2).roundToInt())
                }) {
                    val size = Modifier.size(with(density) { side.toDp() })
                    if (item.url.startsWith("(bmoC")) BmoImage(item.url, size)
                    else SmileyImage(item.url, raw.substring(item.range), size)
                }
            }
        }
    }
}
