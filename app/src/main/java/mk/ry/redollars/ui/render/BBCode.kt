package mk.ry.redollars.ui.render

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import mk.ry.redollars.ui.theme.incomingBubble
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import mk.ry.redollars.bmo.BmoImage
import mk.ry.redollars.net.ReplyDetails
import mk.ry.redollars.net.LinkPreview

// ---------------------------------------------------------------------------
// Block-level parsing
// ---------------------------------------------------------------------------

internal sealed interface Block
private data class TextBlock(val text: String) : Block
internal data class MaskedImageBlock(val id: Int, val url: String) : Block
private data class ImageBlock(val urls: List<String>) : Block
private data class QuoteBlock(val inner: String) : Block
private data class CodeBlock(val content: String) : Block
private data class LinkBlock(val label: String, val url: String) : Block
private data class AudioBlock(val url: String) : Block
private data class VideoBlock(val url: String) : Block

private val BLOCK_REGEX = Regex(
    "\\[img\\]([\\s\\S]+?)\\[/img\\]" +                        // 1
        "|\\[quote(?:=(\\d+))?\\]([\\s\\S]*?)\\[/quote\\]" +   // 2 id, 3 body
        "|\\[code\\]([\\s\\S]*?)\\[/code\\]" +                 // 4
        "|\\[video\\]([\\s\\S]+?)\\[/video\\]" +               // 5
        "|\\[audio\\]([\\s\\S]+?)\\[/audio\\]" +               // 6
        "|\\[file=([^\\]]*)\\]([\\s\\S]+?)\\[/file\\]" +        // 7 name, 8 url
        """|\[mask](\d+):img\[/mask]""",
    RegexOption.IGNORE_CASE,
)

internal class MessageLayout(message: String, revealed: Set<Int>) {
    val blocks: List<Block>
    init {
        val images = mutableMapOf<Int, String>()
        val safe = message.mapMasks(revealed) { id, hidden ->
            if (hidden == null || hidden.isEmpty()) return@mapMasks ""
            val url = maskedPhoto.matchEntire(hidden.trim())?.groupValues?.get(1)?.trim()
            if (url != null && isHttpUrl(url)) {
                images[id] = url
                "[mask]${id}:img[/mask]"
            } else "[mask]${id}:${maskCover(hidden)}[/mask]"
        }
        blocks = parseBlocks(safe, images)
    }
    val photos = blocks.filterIsInstance<ImageBlock>().flatMap { it.urls }
}

private val maskedPhoto = Regex("""\[img]([^\[]+)\[/img]""", RegexOption.IGNORE_CASE)

private fun parseBlocks(message: String, images: Map<Int, String>): List<Block> {
    val out = ArrayList<Block>()
    var cursor = 0

    fun addImage(url: String, gluedToPrev: Boolean) {
        val prev = out.lastOrNull()
        if (gluedToPrev && prev is ImageBlock) {
            out[out.size - 1] = ImageBlock(prev.urls + url.trim())
        } else {
            out.add(ImageBlock(listOf(url.trim())))
        }
    }

    for (m in BLOCK_REGEX.findAll(message)) {
        val between = message.substring(cursor, m.range.first)
        val betweenBlank = between.isBlank()
        if (!betweenBlank) out.add(TextBlock(between))
        cursor = m.range.last + 1

        val g = m.groups
        when {
            g[9] != null -> {
                val id = g[9]!!.value.toInt()
                images[id]?.let { out.add(MaskedImageBlock(id, it)) }
            }
            g[1] != null -> addImage(g[1]!!.value, betweenBlank)
            // Reply quotes are empty inline (content lives in reply_details, rendered
            // as a ReplyHeader), so only keep quotes that actually carry text.
            g[3] != null -> if (g[3]!!.value.isNotBlank()) out.add(QuoteBlock(g[3]!!.value))
            g[4] != null -> out.add(CodeBlock(g[4]!!.value))
            g[5] != null -> out.add(VideoBlock(g[5]!!.value.trim()))
            g[6] != null -> out.add(AudioBlock(g[6]!!.value.trim()))
            g[8] != null -> out.add(LinkBlock(g[7]?.value?.trim().orEmpty().ifEmpty { "[附件]" }, g[8]!!.value.trim()))
        }
    }
    if (cursor < message.length) {
        val tail = message.substring(cursor)
        if (tail.isNotBlank()) out.add(TextBlock(tail))
    }
    if (out.isEmpty()) out.add(TextBlock(message))
    return out
}

private fun simplifyQuoteInner(s: String): String = s
    .replace(Regex("\\[img\\][\\s\\S]*?\\[/img\\]", RegexOption.IGNORE_CASE), "[图片]")
    .replace(Regex("\\[video\\][\\s\\S]*?\\[/video\\]", RegexOption.IGNORE_CASE), "[视频]")
    .replace(Regex("\\[audio\\][\\s\\S]*?\\[/audio\\]", RegexOption.IGNORE_CASE), "[音频]")
    .replace(Regex("\\[file=[^\\]]*\\][\\s\\S]*?\\[/file\\]", RegexOption.IGNORE_CASE), "[附件]")
    .trim()

// ---------------------------------------------------------------------------
// Inline parsing (styles, links, mentions, smilies)
// ---------------------------------------------------------------------------

private enum class St { BOLD, ITALIC, UNDERLINE, STRIKE, MASK, LINK }

private class MessageActions(
    val previews: Map<String, LinkPreview>,
    val toggle: (Int) -> Unit,
    val showProfile: (Long) -> Unit,
)
private val LocalActions = compositionLocalOf<MessageActions> { error("Missing message actions") }

private val INLINE_REGEX = Regex(
    "\\[b\\]([\\s\\S]*?)\\[/b\\]" +                              // 1
        "|\\[i\\]([\\s\\S]*?)\\[/i\\]" +                        // 2
        "|\\[u\\]([\\s\\S]*?)\\[/u\\]" +                        // 3
        "|\\[s\\]([\\s\\S]*?)\\[/s\\]" +                        // 4
        "|\\[mask\\]([\\s\\S]*?)\\[/mask\\]" +                  // 5
        "|\\[url(?:=([^\\]]+?))?\\]([\\s\\S]*?)\\[/url\\]" +         // 6 href, 7 label
        "|\\[user=([^\\]]+?)\\]([\\s\\S]*?)\\[/user\\]" +       // 8 uid, 9 name
        "|(\\[(?:emoji|sticker)\\][\\s\\S]+?\\[/(?:emoji|sticker)\\]" +
        "|\\((?:musume_|blake_)\\d+\\)|\\(bgm\\d+\\)|\\(bmo(?:C|_)[a-zA-Z0-9_-]+\\))" + // 10 token
        "|(https?://[^\\s<>\"'\\[\\]，。！？：；、【】（）《》「」“”‘’]+)", // 11 bare url
    RegexOption.IGNORE_CASE,
)

private class InlineResult(val annotated: AnnotatedString, val inline: Map<String, InlineTextContent>)

private fun spanFor(styles: Set<St>, linkColor: Color, maskBg: Color): SpanStyle? {
    if (styles.isEmpty()) return null
    val deco = buildList {
        if (St.UNDERLINE in styles) add(TextDecoration.Underline)
        if (St.STRIKE in styles) add(TextDecoration.LineThrough)
    }
    return SpanStyle(
        fontWeight = if (St.BOLD in styles) FontWeight.Bold else null,
        fontStyle = if (St.ITALIC in styles) FontStyle.Italic else null,
        textDecoration = if (deco.isEmpty()) null else TextDecoration.combine(deco),
        color = if (St.MASK in styles) maskBg else if (St.LINK in styles) linkColor else Color.Unspecified,
        background = if (St.MASK in styles) maskBg else Color.Unspecified,
    )
}

private fun smileyInline(src: String, large: Boolean): InlineTextContent {
    val size = if (large) 2.6.em else 1.5.em
    return InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.TextCenter)) {
        SmileyImage(model = src, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

/** `[sticker]url[/sticker]` / `[emoji]url[/emoji]`: an arbitrary image rendered big
 *  (web caps .custom-emoji at 150px); tapping opens the lightbox. */
private val STICKER_TAG =
    Regex("""\[(?:emoji|sticker)\](.+?)\[/(?:emoji|sticker)\]""", RegexOption.IGNORE_CASE)

private val LocalMessageMenu = compositionLocalOf<(() -> Unit)?> { null }

private fun stickerInline(src: String): InlineTextContent =
    InlineTextContent(Placeholder(6.em, 6.em, PlaceholderVerticalAlign.TextCenter)) {
        val openViewer = LocalImageViewer.current
        SmileyImage(
            model = src,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().combinedClickable(onLongClick = LocalMessageMenu.current) { openViewer(src) },
        )
    }

/** A compact `(bmoC…)` code composited natively; the pixel-art bitmap is 63×63,
 *  drawn unfiltered at smiley size (web shows BMO at 21px). */
private fun bmoInline(code: String): InlineTextContent =
    InlineTextContent(Placeholder(1.5.em, 1.5.em, PlaceholderVerticalAlign.TextCenter)) {
        BmoImage(code, Modifier.fillMaxSize())
    }

private fun buildInline(text: String, linkColor: Color, maskBg: Color, actions: MessageActions): InlineResult {
    val inline = LinkedHashMap<String, InlineTextContent>()
    val counter = intArrayOf(0)

    fun appendStyled(b: AnnotatedString.Builder, chunk: String, styles: Set<St>) {
        if (chunk.isEmpty()) return
        val span = spanFor(styles, linkColor, maskBg)
        if (span == null) b.append(chunk) else b.withStyle(span) { append(chunk) }
    }

    fun walk(b: AnnotatedString.Builder, src: String, styles: Set<St>) {
        var i = 0
        for (m in INLINE_REGEX.findAll(src)) {
            if (m.range.first > i) appendStyled(b, src.substring(i, m.range.first), styles)
            val g = m.groups
            when {
                g[1] != null -> walk(b, g[1]!!.value, styles + St.BOLD)
                g[2] != null -> walk(b, g[2]!!.value, styles + St.ITALIC)
                g[3] != null -> walk(b, g[3]!!.value, styles + St.UNDERLINE)
                g[4] != null -> walk(b, g[4]!!.value, styles + St.STRIKE)
                g[5] != null -> {
                    val id = g[5]!!.value.substringBefore(':').toIntOrNull() ?: continue
                    b.withLink(LinkAnnotation.Clickable("mask:$id") { actions.toggle(id) }) {
                        appendStyled(this, g[5]!!.value.substringAfter(':'), styles + St.MASK)
                    }
                }
                g[7] != null -> {
                    val label = g[7]!!.value
                    val href = (g[6]?.value ?: label).trim()
                    if (St.LINK !in styles && isHttpUrl(href)) {
                        b.withLink(LinkAnnotation.Url(href)) {
                            walk(this, label.ifBlank { href }, styles + St.LINK)
                        }
                    } else {
                        appendStyled(b, label, styles)
                    }
                }
                g[9] != null -> {
                    val handle = g[8]!!.value
                    val uid = handle.toLongOrNull()?.takeIf { it > 0 }
                    val label = "@" + g[9]!!.value.removePrefix("@")
                    val link = when {
                        St.LINK in styles -> null
                        uid != null -> LinkAnnotation.Clickable("user:$uid") { actions.showProfile(uid) }
                        handle.matches(Regex("[a-zA-Z0-9_-]+")) -> LinkAnnotation.Url("https://bgm.tv/user/$handle")
                        else -> null
                    }
                    if (link == null) appendStyled(b, label, styles)
                    else b.withLink(link) { appendStyled(this, label, styles + St.LINK) }
                }
                g[10] != null -> {
                    val raw = g[10]!!.value
                    val stickerSrc = STICKER_TAG.find(raw)?.groupValues?.get(1)?.trim()
                    val smileySrc = Smilies.urlFor(raw)
                    when {
                        stickerSrc != null && isHttpUrl(stickerSrc) -> {
                            val key = "sm${counter[0]++}"
                            inline[key] = stickerInline(stickerSrc)
                            b.appendInlineContent(key, raw)
                        }
                        raw.startsWith("(bmoC") -> {
                            val key = "sm${counter[0]++}"
                            inline[key] = bmoInline(raw)
                            b.appendInlineContent(key, raw)
                        }
                        smileySrc != null -> {
                            val key = "sm${counter[0]++}"
                            val large = raw.startsWith("(musume_") || raw.startsWith("(blake_")
                            inline[key] = smileyInline(smileySrc, large)
                            b.appendInlineContent(key, raw)
                        }
                        // Legacy (bmo_name) codes stay as text.
                        else -> appendStyled(b, raw, styles)
                    }
                }
                g[11] != null -> {
                    val raw = g[11]!!.value
                    val href = bareLink(raw)
                    if (St.LINK !in styles && isHttpUrl(href)) {
                        b.withLink(LinkAnnotation.Url(href)) { appendStyled(this, href, styles + St.LINK) }
                        appendStyled(b, raw.substring(href.length), styles)
                    } else appendStyled(b, raw, styles)
                }
            }
            i = m.range.last + 1
        }
        if (i < src.length) appendStyled(b, src.substring(i), styles)
    }

    val anno = buildAnnotatedString { walk(this, text, emptySet()) }
    return InlineResult(anno, inline)
}

// ---------------------------------------------------------------------------
// Composables
// ---------------------------------------------------------------------------

@Composable
fun BBCodeMessage(
    message: String,
    previews: Map<String, LinkPreview>,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    onShowProfile: (Long) -> Unit,
) {
    var revealed by remember(message) { mutableStateOf(emptySet<Int>()) }
    val profile by rememberUpdatedState(onShowProfile)
    val actions = remember(message, revealed, previews) {
        MessageActions(previews, { id ->
            revealed = revealed + id
        }, { profile(it) })
    }
    val body = remember(message, revealed) { MessageLayout(message, revealed) }
    CompositionLocalProvider(LocalMessageMenu provides onLongPress, LocalActions provides actions) {
        MessageBlocks(body, modifier)
    }
}

@Composable
private fun MessageBlocks(body: MessageLayout, modifier: Modifier) {
    val blocks = body.blocks
    // Only pure-text messages collapse (shouldCollapseMessage: no media/quote/code).
    val loneText = blocks.singleOrNull() as? TextBlock
    if (loneText != null) {
        Column(modifier) { CollapsibleInlineText(loneText.text) }
        return
    }
    Column(modifier) {
        var photoIndex = 0
        blocks.forEach { block ->
            when (block) {
                is TextBlock -> InlineText(block.text.trim('\n', '\r'))
                is MaskedImageBlock -> {
                    val actions = LocalActions.current
                    MaskedPhoto(block.url, LocalMessageMenu.current) { actions.toggle(block.id) }
                }
                is ImageBlock -> {
                    ImageStack(block.urls, body.photos, photoIndex)
                    photoIndex += block.urls.size
                }
                is QuoteBlock -> QuoteView(block.inner)
                is CodeBlock -> CodeView(block.content)
                is LinkBlock -> LinkLine(block.label, block.url)
                is AudioBlock -> AudioBlockView(block.url)
                is VideoBlock -> VideoBlockView(block.url)
            }
        }
    }
}

@Composable
private fun InlineText(
    text: String,
    maxLines: Int = Int.MAX_VALUE,
    allowPreview: Boolean = true,
    onOverflow: (Boolean) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val actions = LocalActions.current
    val result = remember(text, cs.primary, cs.surfaceVariant, actions) {
        buildInline(text, linkColor = cs.primary, maskBg = Color(0xFF555555), actions = actions)
    }
    Text(
        text = result.annotated,
        inlineContent = result.inline,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = maxLines,
        onTextLayout = { onOverflow(it.hasVisualOverflow) },
    )
    if (allowPreview && actions.previews.isNotEmpty()) {
        val card = remember(result, actions.previews) { previewFor(result.annotated, actions.previews) }
        if (card != null) LinkCard(card, LocalMessageMenu.current)
    }
}

/** Text-only messages collapse past ~15 lines (COLLAPSE_MAX_HEIGHT ≈ 300px on the
 *  web) with a 展开/收起 toggle; media/quote/code messages never collapse. */
private const val COLLAPSE_LINES = 15

@Composable
private fun CollapsibleInlineText(text: String) {
    var expanded by remember(text) { mutableStateOf(false) }
    var overflowed by remember(text) { mutableStateOf(false) }
    Column {
        InlineText(
            text = text,
            maxLines = if (expanded) Int.MAX_VALUE else COLLAPSE_LINES,
            onOverflow = { if (!expanded) overflowed = it },
        )
        if (overflowed || expanded) {
            Text(
                text = if (expanded) "收起" else "展开",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable { expanded = !expanded }
                    .padding(top = 4.dp, bottom = 2.dp),
            )
        }
    }
}

@Composable
private fun ImageStack(urls: List<String>, photos: List<String>, start: Int) {
    val openViewer = LocalImageViewer.current
    val onLongPress = LocalMessageMenu.current
    if (urls.size == 1) {
        AsyncImage(
            model = urls.first(),
            contentDescription = "查看图片",
            contentScale = ContentScale.Fit,
            modifier = Modifier.padding(vertical = 4.dp)
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp, maxWidth = 300.dp, maxHeight = 320.dp)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(onLongClick = onLongPress) { openViewer(photos, start) },
        )
        return
    }
    val rows = remember(urls.size) { photoRows(urls.size) }
    Column(Modifier.widthIn(max = 320.dp).padding(vertical = 4.dp).clip(RoundedCornerShape(13.dp)),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { index ->
                    AsyncImage(
                        model = urls[index], contentDescription = "查看第 ${index + 1} 张图片",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f).aspectRatio(if (row.count() == 2) 1.16f else 1f)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .combinedClickable(onLongClick = onLongPress) { openViewer(photos, start + index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuoteView(inner: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(12.dp))
            .background(cs.primary.copy(alpha = .08f).compositeOver(cs.incomingBubble)),
    ) {
        Row(Modifier.padding(start = 5.dp, top = 6.dp, bottom = 6.dp).width(3.dp)
            .fillMaxHeight().clip(CircleShape).background(cs.primary)) {}
        Column(Modifier.padding(8.dp)) {
            InlineText(simplifyQuoteInner(inner), allowPreview = false)
        }
    }
}

@Composable
private fun CodeView(content: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(cs.surfaceVariant)
            .horizontalScroll(rememberScrollState()),
    ) {
        Text(
            text = content,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(8.dp),
        )
    }
}

@Composable
private fun LinkLine(label: String, url: String) {
    if (!isHttpUrl(url)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
        return
    }
    val cs = MaterialTheme.colorScheme
    val anno = remember(label, url, cs.primary) {
        buildAnnotatedString {
            withLink(LinkAnnotation.Url(url)) {
                withStyle(SpanStyle(color = cs.primary)) { append(label) }
            }
        }
    }
    Text(anno, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
}

/** Compact reply preview rendered from reply_details (mirrors the userscript). */
@Composable
fun ReplyHeader(reply: ReplyDetails, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(cs.primary.copy(alpha = .08f).compositeOver(cs.incomingBubble))
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.padding(start = 5.dp, top = 6.dp, bottom = 6.dp).width(3.dp)
            .fillMaxHeight().clip(CircleShape).background(cs.primary)) {}
        val thumb = reply.firstImage
        if (!thumb.isNullOrBlank() && (reply.firstImageMasked || reply.content.contains("[mask]", true))) {
            BlurredThumbnail(thumb, Modifier.padding(start = 6.dp).size(32.dp).clip(RoundedCornerShape(8.dp)))
        } else if (!thumb.isNullOrBlank()) {
            AsyncImage(
                model = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.padding(start = 6.dp).size(32.dp).clip(RoundedCornerShape(8.dp)),
            )
        } else {
            AsyncImage(
                model = avatarUrl(reply.avatar, 's'),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.padding(start = 6.dp).size(24.dp).clip(CircleShape),
            )
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(
                text = reply.nickname,
                style = MaterialTheme.typography.labelMedium,
                color = cs.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MessagePreview(
                content = reply.content,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val previewCode = Regex("""\((?:(?:bgm|musume_|blake_)\d+|bmoC[A-Za-z0-9_-]+)\)""")

/** Previews share the pixel renderer without taking taps away from the parent row. */
@Composable
internal fun MessagePreview(
    content: String,
    style: TextStyle,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    maxLines: Int,
    overflow: TextOverflow = TextOverflow.Ellipsis,
) {
    val preview = remember(content) {
        val text = messagePreview(content)
        val inline = mutableMapOf<String, InlineTextContent>()
        val annotated = buildAnnotatedString {
            var start = 0
            for (match in previewCode.findAll(text)) {
                val token = match.value
                val icon = if (token.startsWith("(bmoC")) bmoInline(token)
                    else smileyInline(Smilies.urlFor(token) ?: continue, large = false)
                append(text.substring(start, match.range.first))
                inline[token] = icon
                appendInlineContent(token, token)
                start = match.range.last + 1
            }
            append(text.substring(start))
        }
        InlineResult(annotated, inline)
    }
    Text(preview.annotated, modifier = modifier, inlineContent = preview.inline, style = style, color = color,
        maxLines = maxLines, overflow = overflow)
}
