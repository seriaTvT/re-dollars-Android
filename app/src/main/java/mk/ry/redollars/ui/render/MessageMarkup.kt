package mk.ry.redollars.ui.render

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val maskTokens = Regex("""\[code][\s\S]*?\[/code]|\[/?mask]""", RegexOption.IGNORE_CASE)

/** Remove hidden content before media, links or inline images can be resolved.
 * Source offsets remain stable when other spoilers are opened. Truncated replies
 * may end inside a mask, so the final range extends to the end of the string. */
internal fun String.renderMasks(revealed: Set<Int> = emptySet(), placeholder: (Int) -> String): String {
    if (!contains("[mask]", true)) return this
    val output = StringBuilder()
    var cursor = 0
    var hiddenDepth = 0
    for (token in maskTokens.findAll(this)) {
        if (token.value.startsWith("[code]", true)) continue
        val start = token.range.first
        val opening = token.value[1] != '/'
        if (hiddenDepth == 0) {
            output.append(this, cursor, start)
            if (opening) {
                output.append(placeholder(start))
                if (start !in revealed) hiddenDepth++
            }
        } else {
            hiddenDepth += if (opening) 1 else -1
        }
        cursor = token.range.last + 1
    }
    if (hiddenDepth == 0) output.append(this, cursor, length)
    return output.toString()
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
