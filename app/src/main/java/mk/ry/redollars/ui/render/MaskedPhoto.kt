package mk.ry.redollars.ui.render

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import coil3.imageLoader
import coil3.decode.BitmapFactoryDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun MaskedPhoto(url: String, onLongPress: (() -> Unit)?, reveal: () -> Unit) {
    Box(Modifier.padding(vertical = 4.dp).widthIn(max = 280.dp).fillMaxWidth()
        .aspectRatio(1.55f).clip(RoundedCornerShape(12.dp))
        .background(Color(0xFF383838))
        .combinedClickable(onLongClick = onLongPress, onClick = reveal),
        contentAlignment = Alignment.Center) {
        BlurredThumbnail(url, Modifier.matchParentSize())
        Text("显示图片", Modifier.background(Color.Black.copy(alpha = .68f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp), color = Color.White,
            style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun BlurredThumbnail(url: String, modifier: Modifier) {
    val context = LocalContext.current
    // Only a heavily downsampled frame reaches Compose, even on pre-31 devices,
    // during image transitions or on a full-resolution memory cache hit.
    val preview by key(url) {
        produceState<ImageBitmap?>(null) {
            if (!isHttpUrl(url)) return@produceState
            value = withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context).data(maskedThumbnail(url))
                    .decoderFactory(BitmapFactoryDecoder.Factory()).memoryCachePolicy(CachePolicy.DISABLED)
                    .size(96, 96).scale(Scale.FIT).allowHardware(false).build()
                val result = context.imageLoader.execute(request) as? coil3.request.SuccessResult ?: return@withContext null
                val image = result.image
                image.toBitmap().scale(8, 6, true).asImageBitmap()
            }
        }
    }
    Box(modifier.background(Color(0xFF383838))) {
        preview?.let {
            Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = .45f)
        }
    }
}
