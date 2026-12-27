package mk.ry.redollars.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import mk.ry.redollars.ui.render.VideoDialog
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import mk.ry.redollars.net.GalleryItemDto
import mk.ry.redollars.net.GalleryResponse
import mk.ry.redollars.ui.render.LocalImageViewer

/** Media wall over the backend /gallery endpoint (GalleryPanel.tsx): thumbnail grid,
 *  tap opens the full image in the lightbox, paging via the trailing tile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GallerySheet(
    fetch: suspend (Int) -> GalleryResponse?,
    blocked: Set<Long>,
    onDismiss: () -> Unit,
) {
    var raw by remember { mutableStateOf<List<GalleryItemDto>>(emptyList()) }
    val items = remember(raw, blocked) { raw.filter { it.uid !in blocked && it.url.isNotBlank() } }
    var hasMore by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var video by remember { mutableStateOf<String?>(null) }
    val openViewer = LocalImageViewer.current
    val scope = rememberCoroutineScope()

    fun loadMore() {
        if (loading || !hasMore) return
        loading = true
        failed = false
        scope.launch {
            try {
                val page = fetch(raw.size)
                if (page != null) {
                    raw = raw + page.items
                    hasMore = page.hasMore && page.items.isNotEmpty()
                } else {
                    failed = true
                }
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { loadMore() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("图片墙", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭图片墙") }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 100.dp),
            modifier = Modifier.fillMaxHeight(0.88f).padding(horizontal = 12.dp),
        ) {
            // No keys: the same url/message can legitimately appear twice.
            itemsIndexed(items) { index, item ->
                val isVideo = item.type == "video"
                Box(
                    Modifier.padding(3.dp).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable {
                            if (isVideo) video = item.url else {
                                val photos = items.filterNot { it.type == "video" }
                                val position = items.take(index).count { it.type != "video" }
                                openViewer(photos.map { it.url }, position)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val model = item.thumbnailUrl?.takeIf { it.isNotBlank() } ?: item.url.takeUnless { isVideo }
                    if (model != null) {
                        AsyncImage(
                            model = model, contentDescription = "媒体 ${index + 1}",
                            contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
                        )
                    }
                    if (isVideo) {
                        Icon(Icons.Filled.PlayArrow, "播放视频", tint = Color.White,
                            modifier = Modifier.background(Color.Black.copy(alpha = .55f), CircleShape).padding(6.dp))
                    }
                }
            }
            if (items.isEmpty() && !hasMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("暂时没有图片或视频")
                    }
                }
            }
            if (hasMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (loading) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            TextButton(onClick = { loadMore() }) { Text(if (failed) "加载失败，点击重试" else "加载更多") }
                        }
                    }
                }
            }
        }
    }
    video?.let { VideoDialog(it) { video = null } }
}
