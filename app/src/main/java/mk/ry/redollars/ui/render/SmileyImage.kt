package mk.ry.redollars.ui.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.asImage
import coil3.compose.AsyncImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.gif.GifDecoder
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.crossfade
import coil3.size.Size

private val pixelAsset = Regex("""https://lain\.bgm\.tv/img/smiles/(?:tv|bgm|tv_vs|tv_500)/[\w]+\.(?:gif|png)""")

@Composable
fun SmileyImage(
    model: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    onLoaded: ((Int, Int) -> Unit)? = null,
    onFailure: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current
    val pixel = model != null && pixelAsset.matches(model)
    val request = remember(ctx, model) {
        if (pixel) ImageRequest.Builder(ctx).data(model).size(Size.ORIGINAL)
            .decoderFactory(PixelGifDecoder).crossfade(false).build() else model
    }
    AsyncImage(
        model = request, contentDescription = contentDescription, modifier = modifier,
        contentScale = ContentScale.Fit,
        onSuccess = { state ->
            val image = state.result.image
            onLoaded?.invoke(image.width, image.height)
        },
        onError = { onFailure?.invoke() },
        filterQuality = if (pixel) FilterQuality.None else FilterQuality.Low,
    )
}

// Compose filterQuality only affects bitmap painters. Coil's GIF drawable scales
// internally, so render each frame at its native resolution before enlarging it.
private object PixelGifDecoder : Decoder.Factory {
    private val delegate = GifDecoder.Factory()

    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
        val decoder = delegate.create(result, options, imageLoader) ?: return null
        return Decoder {
            val decoded = decoder.decode() ?: return@Decoder null
            val movie = (decoded.image as? coil3.DrawableImage)?.drawable
                ?: return@Decoder decoded
            if (movie !is Animatable || movie.intrinsicWidth !in 1..128 || movie.intrinsicHeight !in 1..128) return@Decoder decoded
            DecodeResult(PixelGif(movie).asImage(shareable = false), decoded.isSampled)
        }
    }
}

private class PixelGif(private val movie: Drawable) : Drawable(), Animatable, Drawable.Callback {
    private val frame = Bitmap.createBitmap(movie.intrinsicWidth, movie.intrinsicHeight, Bitmap.Config.ARGB_8888)
    private val source = Canvas(frame)
    private val paint = Paint().apply { isFilterBitmap = false }

    init {
        movie.callback = this
        movie.setBounds(0, 0, frame.width, frame.height)
    }

    override fun draw(canvas: Canvas) {
        frame.eraseColor(Color.TRANSPARENT)
        movie.draw(source)
        canvas.drawBitmap(frame, null, bounds, paint)
    }

    override fun getIntrinsicWidth() = frame.width
    override fun getIntrinsicHeight() = frame.height
    override fun start() = (movie as Animatable).start()
    override fun stop() = (movie as Animatable).stop()
    override fun isRunning() = (movie as Animatable).isRunning
    override fun invalidateDrawable(who: Drawable) = invalidateSelf()
    override fun scheduleDrawable(who: Drawable, what: Runnable, time: Long) = scheduleSelf(what, time)
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
