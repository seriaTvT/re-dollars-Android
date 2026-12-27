package mk.ry.redollars.ui.render

private val media = Regex("""\[(img|video|audio|file|sticker|emoji)(?:=[^\]]*)?][\s\S]*?\[/\1]""", RegexOption.IGNORE_CASE)
private val quote = Regex("""\[quote(?:=\d+)?][\s\S]*?\[/quote]""", RegexOption.IGNORE_CASE)
private val tag = Regex("""\[/?[a-zA-Z][^\]]*]""")
private val whitespace = Regex("""\s+""")
private val hiddenReply = Regex("""^\[quote=\d+]\[/quote]""")

internal fun copyBody(content: String) = content.replaceFirst(hiddenReply, "")

internal fun messagePreview(content: String): String = content.renderMasks { "[剧透]" }.replace(quote, "")
    .replace(media) {
        when (it.groupValues[1].lowercase()) {
            "img" -> "[图片]"
            "video" -> "[视频]"
            "audio" -> "[语音]"
            "emoji" -> "[表情]"
            "sticker" -> "[贴纸]"
            else -> "[附件]"
        }
    }
    .replace(tag, "")
    .replace(whitespace, " ")
    .trim().ifEmpty { "…" }
