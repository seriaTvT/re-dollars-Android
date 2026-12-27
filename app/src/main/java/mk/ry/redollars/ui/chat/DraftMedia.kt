package mk.ry.redollars.ui.chat

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import mk.ry.redollars.ui.render.Smilies

internal data class DraftMedia(val range: IntRange, val url: String, val label: String, val inline: Boolean)

private val mediaPattern = Regex(
    """\[(img|sticker|emoji)](https?://[^\s\[]+?)\[/\1]|\((?:bgm|musume_|blake_)\d{1,4}\)|\(bmoC[A-Za-z0-9_-]+\)|\[code][\s\S]*?\[/code]""",
    RegexOption.IGNORE_CASE,
)

internal fun draftMedia(text: String): List<DraftMedia> = mediaPattern.findAll(text).mapNotNull { match ->
    if (match.value.startsWith("[code]", ignoreCase = true)) return@mapNotNull null
    val url = match.groups[2]?.value ?: match.value.takeIf { it.startsWith("(bmoC") }
        ?: Smilies.urlFor(match.value) ?: return@mapNotNull null
    val label = when (match.groups[1]?.value?.lowercase()) {
        "img" -> "图片"
        "sticker" -> "贴纸"
        else -> "表情"
    }
    DraftMedia(match.range, url, label, inline = match.groups[1]?.value?.lowercase() !in listOf("img", "sticker"))
}.toList()

internal fun TextFieldValue.withoutMedia(range: IntRange): TextFieldValue {
    fun adjust(offset: Int) = offset - (offset - range.first).coerceIn(0, range.last - range.first + 1)
    return TextFieldValue(text.removeRange(range), TextRange(adjust(selection.start), adjust(selection.end)))
}

internal fun recentCodes(previous: List<String>, picked: String): List<String> =
    (listOf(picked) + previous).distinct().take(32)

/** Standalone stickers have no surrounding text. Mixed messages keep the inline renderer. */
internal fun standaloneSticker(body: String): String? {
    val text = body.trim()
    if (!(text.startsWith('(') || text.startsWith('['))) return null
    val match = mediaPattern.matchEntire(text) ?: return null
    return when (match.groups[1]?.value?.lowercase()) {
        "emoji", "sticker" -> match.groups[2]?.value
        null -> if (text.startsWith('(')) Smilies.urlFor(text) else null
        else -> null
    }
}
