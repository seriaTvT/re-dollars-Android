package mk.ry.redollars.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import mk.ry.redollars.ui.render.ImageSet
import mk.ry.redollars.ui.render.SmileyImage

@Composable
fun Lightbox(images: ImageSet, onDismiss: () -> Unit, onSaveSticker: ((String) -> Unit)? = null) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val pager = rememberPagerState(initialPage = images.initialIndex) { images.urls.size }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
                ZoomPage(images.urls[page], onDismiss)
            }
            Row(
                Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(shape = CircleShape, color = Color.Black.copy(alpha = .6f)) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭图片", tint = Color.White) }
                }
                if (images.urls.size > 1) Text(
                    "${pager.currentPage + 1} / ${images.urls.size}", color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.background(Color.Black.copy(alpha = .6f), CircleShape)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
                if (onSaveSticker != null) {
                    Surface(shape = CircleShape, color = Color.Black.copy(alpha = .6f)) {
                        IconButton(onClick = {
                            onSaveSticker(images.urls[pager.currentPage])
                            onDismiss()
                        }) { Icon(Icons.Filled.Star, "收藏为贴纸", tint = Color.White) }
                    }
                } else Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun ZoomPage(url: String, onDismiss: () -> Unit) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var image by remember(url) { mutableStateOf(IntSize.Zero) }
    var zoom by remember(viewport, url) { mutableStateOf(ImageZoom()) }
    var failed by remember(url) { mutableStateOf(false) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    val transform = rememberTransformableState { centroid, factor, pan, _ ->
        zoom = zoom.transform(viewport, image, centroid, pan, factor)
    }
    Box(
        Modifier.fillMaxSize().onSizeChanged { viewport = it }
            .transformable(transform, canPan = { zoom.scale > 1f })
            .pointerInput(viewport, url) {
                detectTapGestures(
                    onTap = { if (zoom.scale > 1f) zoom = ImageZoom() else onDismiss() },
                    onDoubleTap = { point ->
                        zoom = if (zoom.scale > 1f) ImageZoom()
                            else zoom.transform(viewport, image, point, Offset.Zero, 2.5f)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        key(attempt) {
            SmileyImage(
                model = url, contentDescription = "图片",
                onLoaded = { w, h -> image = IntSize(w, h) },
                onFailure = { failed = true },
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                },
            )
        }
        if (failed) {
            FilledTonalButton(onClick = { failed = false; attempt++ }) { Text("图片加载失败，重试") }
        } else if (image == IntSize.Zero) {
            CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 2.dp)
        }
    }
}
