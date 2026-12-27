package mk.ry.redollars.ui.render

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import mk.ry.redollars.net.LinkPreview
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class PreviewCard(val url: String, val host: String, val info: LinkPreview)

// Match the actual rendered link, never an arbitrary target supplied by metadata.
internal fun previewFor(text: AnnotatedString, previews: Map<String, LinkPreview>): PreviewCard? {
    for (span in text.getLinkAnnotations(0, text.length)) {
        val url = (span.item as? LinkAnnotation.Url)?.url ?: continue
        val info = previews[url] ?: continue
        if (!isHttpUrl(url) || (info.title.isBlank() && info.description.isBlank())) continue
        val host = url.toHttpUrlOrNull()?.host ?: continue
        return PreviewCard(url, host, info)
    }
    return null
}

@Composable
internal fun LinkCard(card: PreviewCard, onLongPress: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    val handler = LocalUriHandler.current
    Column(Modifier.padding(top = 6.dp).widthIn(max = 300.dp)
        .clip(RoundedCornerShape(12.dp)).background(cs.surface.copy(alpha = .72f))
        .combinedClickable(onLongClick = onLongPress, onClickLabel = "打开链接",
            onClick = { runCatching { handler.openUri(card.url) } })
        .padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(card.host, style = MaterialTheme.typography.labelMedium, color = cs.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (card.info.title.isNotBlank()) Text(card.info.title.trim(),
            style = MaterialTheme.typography.titleSmall, color = cs.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (card.info.description.isNotBlank()) Text(card.info.description.trim(),
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}
