package mk.ry.redollars.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import mk.ry.redollars.ui.render.SmileyImage
import mk.ry.redollars.ui.render.LocalImageViewer

@Composable
internal fun DraftPreview(media: List<DraftMedia>, value: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    if (media.isEmpty()) return
    val state = rememberLazyListState()
    val openViewer = LocalImageViewer.current
    val cs = MaterialTheme.colorScheme
    var previous by remember { mutableIntStateOf(0) }
    LaunchedEffect(media.size) {
        if (media.size > previous) {
            val index = media.indexOfLast { it.range.last < value.selection.end }
            if (index >= 0) state.scrollToItem(index)
        }
        previous = media.size
    }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(media) { index, item ->
            Box(Modifier.size(76.dp)) {
                SmileyImage(
                    model = item.url,
                    contentDescription = "预览${item.label}",
                    modifier = Modifier.align(Alignment.BottomStart).size(66.dp)
                        .clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh)
                        .clickable { openViewer(media.map { it.url }, index) }.padding(6.dp),
                )
                Box(
                    Modifier.align(Alignment.TopEnd).size(34.dp).clip(CircleShape)
                        .clickable { onChange(value.withoutMedia(item.range)) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Close, "移除${item.label}",
                        tint = cs.surface,
                        modifier = Modifier.size(22.dp).background(cs.onSurface, CircleShape).padding(3.dp))
                }
            }
        }
    }
}
