package mk.ry.redollars.ui.render

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val maskTokens = Regex("""\[code][\s\S]*?\[/code]|\[/?mask]""", RegexOption.IGNORE_CASE)

/** Remove hidden content before media, links or inline images can be resolved.
 * Source offsets remain stable when other spoilers are opened. Truncated replies
 * may end inside a mask, so the final range extends to the end of the string. */
internal fun String.renderMasks(revealed: Set<Int> = emptySet(), placeholder: (Int) -> String): String =
    mapMasks(revealed) { id, _ -> placeholder(id) }

// A null body marks an already revealed opening tag. Closed and truncated masks
// share the same scanner so a hidden nested URL never becomes an active link.
internal fun String.mapMasks(revealed: Set<Int>, replacement: (Int, String?) -> String): String {
    if (!contains("[mask]", true)) return this
    val output = StringBuilder()
    var cursor = 0
    var hiddenDepth = 0
    var id = 0
    for (token in maskTokens.findAll(this)) {
        if (token.value.startsWith("[code]", true)) continue
        val start = token.range.first
        val opening = token.value[1] != '/'
        if (hiddenDepth == 0) {
            output.append(this, cursor, start)
            if (opening) {
                if (start in revealed) output.append(replacement(start, null))
                else {
                    id = start
                    hiddenDepth++
                }
            }
        } else {
            hiddenDepth += if (opening) 1 else -1
            if (hiddenDepth == 0) output.append(replacement(id, substring(id + 6, start)))
        }
        cursor = token.range.last + 1
    }
    if (hiddenDepth == 0) output.append(this, cursor, length)
    else output.append(replacement(id, substring(id + 6)))
    return output.toString()
}

internal fun maskedThumbnail(url: String): String {
    val parsed = url.toHttpUrlOrNull() ?: return url
    val path = parsed.encodedPath
    if (parsed.host != "lsky.ry.mk" || !path.startsWith("/i/") || path.startsWith("/i/thumbs/")) return url
    return parsed.newBuilder().encodedPath("/i/thumbs/" + path.removePrefix("/i/")).build().toString()
}

// Use inert glyphs so selection, accessibility and link detection cannot expose the source.
internal fun maskCover(body: String): String = buildString {
    for (c in body) when {
        c == '\n' -> append(c)
        c.isLowSurrogate() -> Unit
        c.code < 128 -> append('x')
        else -> append('口')
    }
    if (isBlank()) append("口口")
}

internal fun isHttpUrl(value: String): Boolean {
    if (!value.startsWith("https://", true) && !value.startsWith("http://", true)) return false
    if (value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
    val url = value.toHttpUrlOrNull() ?: return false
    return url.username.isEmpty() && url.password.isEmpty()
}

internal fun bareLink(raw: String): String {
    var end = raw.trimEnd('.', ',', ';', '!', '?', ':').length
    var excess = raw.count { it == ')' } - raw.count { it == '(' }
    while (end > 0 && raw[end - 1] == ')' && excess-- > 0) end--
    return raw.substring(0, end)
}
