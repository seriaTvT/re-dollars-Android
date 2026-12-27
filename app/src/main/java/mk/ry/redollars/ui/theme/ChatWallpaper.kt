package mk.ry.redollars.ui.theme

import androidx.core.graphics.scale
import android.graphics.BitmapFactory
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.graphics.ImageBitmap
import mk.ry.redollars.R
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

val ColorScheme.floatingSurface: Color
    get() = if (surface.luminance() < .5f) surfaceContainerHigh else surface

val ColorScheme.incomingBubble: Color
    get() = if (surface.luminance() < .5f) surfaceContainer else surface

enum class ChatWallpaper(val label: String, val start: Color, val end: Color) {
    ORIGINAL("原版", Color.Unspecified, Color.Unspecified),
    PIXEL("放映室", Color(0xFFFF83AC), Color(0xFF9887FF)),
    TIDE("潮汐", Color(0xFF29C9AA), Color(0xFF448AFF)),
    ORBIT("星轨", Color(0xFF596BFF), Color(0xFFC16BE8)),
    PAPER("手帐", Color(0xFFE5A04B), Color(0xFFEC8060)),
    MIST("薄雾", Color.Unspecified, Color.Unspecified),
    PLAIN("纯色", Color.Unspecified, Color.Unspecified),
}

@Composable
fun Modifier.wallpaper(settings: WallpaperSettings): Modifier {
    val file = settings.photo
    if (!settings.usePhoto || file == null) return wallpaper(settings.style, intensity = settings.intensity)
    val cs = MaterialTheme.colorScheme
    val blur = settings.blurred
    val photo by key(file) {
        produceState<ImageBitmap?>(null, blur) {
            value = withContext(Dispatchers.IO) {
                // Low-pass the image once, including on Android 8–11 without RenderEffect.
                val options = BitmapFactory.Options().apply { inSampleSize = if (blur) 4 else 1 }
                val source = BitmapFactory.decodeFile(file.path, options) ?: return@withContext null
                var bitmap = source
                if (blur) {
                    while (maxOf(bitmap.width, bitmap.height) > 64) {
                        bitmap = bitmap.scale(maxOf(1, bitmap.width / 2),
                            maxOf(1, bitmap.height / 2), true)
                    }
                }
                bitmap.asImageBitmap()
            }
        }
    }
    val image = photo ?: return wallpaper(settings.style, intensity = settings.intensity)
    return drawWithCache {
        val scale = maxOf(size.width / image.width, size.height / image.height)
        val dst = IntSize((image.width * scale).toInt(), (image.height * scale).toInt())
        val origin = IntOffset((size.width.toInt() - dst.width) / 2, (size.height.toInt() - dst.height) / 2)
        onDrawBehind {
            drawRect(cs.background)
            drawImage(image, dstOffset = origin, dstSize = dst, alpha = .48f)
        }
    }
}

// Use the same artwork for the full viewport and the scaled swatches.
@Composable
fun Modifier.wallpaper(style: ChatWallpaper, miniature: Boolean = false, intensity: Int = 50): Modifier {
    val cs = MaterialTheme.colorScheme
    if (style == ChatWallpaper.ORIGINAL) return originalWallpaper(miniature, intensity)
    val dark = cs.surface.luminance() < .5f
    return drawWithCache {
        val base = cs.background
        val tint = if (dark) .19f else .24f
        val start = if (style.start == Color.Unspecified) cs.primary else style.start
        val end = if (style.end == Color.Unspecified) cs.tertiary else style.end
        val strength = when (style) {
            ChatWallpaper.PLAIN -> 0f
            ChatWallpaper.MIST -> .06f
            else -> tint
        }
        val wash = Brush.linearGradient(listOf(lerp(base, start, strength),
            lerp(base, end, strength * .58f), lerp(base, start, strength * .8f)),
            end = Offset(size.width, size.height * .8f))
        val ink = lerp(start, cs.onSurface, .36f).copy(alpha = (if (dark) .17f else .13f) * (intensity / 50f))
        val unit = 1.dp.toPx() * if (miniature) .54f else 1f
        val path = Path()
        val dots = Path()
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        val width = size.width / unit
        val height = size.height / unit
        when (style) {
            ChatWallpaper.PIXEL -> {
                val tv = listOf("..#...#..", "...#.#...", ".#######.", "#.......#",
                    "#.#...#.#", "#...#...#", "#.......#", ".#######.", "..#...#..")
                val heart = listOf(".##.##.", "#######", "#######", ".#####.", "..###..", "...#...")
                val star = listOf("..#..", "..#..", "#####", "..#..", "..#..")
                for (row in 0..(height / 60).toInt()) {
                    for (col in -1..(width / 66).toInt()) {
                        val x = 12 + col * 66 + (row % 2) * 33
                        val y = 16 + row * 60 + (col % 2) * 9
                        val sprite = when ((col + row + 3) % 3) {
                            0 -> tv
                            1 -> star
                            else -> heart
                        }
                        sprite.forEachIndexed { j, line ->
                            var i = line.indexOf('#')
                            while (i >= 0) {
                                val until = line.indexOf('.', i).let { if (it < 0) line.length else it }
                                dots.addRect(Rect(point(x + 2f * i, y + 2f * j),
                                    point(x + 2f * until, y + 2f * (j + 1))))
                                i = line.indexOf('#', until)
                            }
                        }
                    }
                }
            }
            ChatWallpaper.TIDE -> {
                for (row in -1..(height / 18).toInt() + 1) {
                    val y = row * 18f * unit
                    val offset = (row * 6 + 160) % 160f
                    path.moveTo((offset - 160) * unit, y)
                    for (col in -1..(width / 160).toInt()) {
                        val x = (col * 160 + offset) * unit
                        path.cubicTo(x + 55 * unit, y - 42 * unit, x + 105 * unit,
                            y + 42 * unit, x + 160 * unit, y)
                    }
                }
            }
            ChatWallpaper.ORBIT -> {
                val center = point(width * .8f, height * .38f)
                for (i in 1..((width + height) / 36).toInt()) {
                    val radius = i * 36 * unit
                    path.addOval(Rect(center, radius))
                    val angle = i * 2.4
                    dots.addOval(Rect(center + Offset(
                        cos(angle).toFloat(), sin(angle).toFloat()
                    ) * radius, 4 * unit))
                }
            }
            ChatWallpaper.PAPER -> {
                for (i in 0..(width / 22).toInt()) {
                    path.moveTo(i * 22 * unit, 0f)
                    path.lineTo(i * 22 * unit, size.height)
                }
                for (i in 0..(height / 22).toInt()) {
                    path.moveTo(0f, i * 22 * unit)
                    path.lineTo(size.width, i * 22 * unit)
                }
            }
            else -> Unit
        }
        onDrawBehind {
            drawRect(wash)
            drawPath(path, ink, style = Stroke(unit))
            drawPath(dots, ink)
        }
    }
}

// Lossless transparent rendering of https://lsky.ry.mk/i/2026/01/03/background.svg
// rsvg-convert -w 1125 background.svg | magick png:- -define webp:lossless=true rd_background.webp
@Composable
private fun Modifier.originalWallpaper(miniature: Boolean, intensity: Int): Modifier {
    val resources = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val artwork by produceState<ImageBitmap?>(null, resources, miniature) {
        value = withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply { inSampleSize = if (miniature) 4 else 1 }
            BitmapFactory.decodeResource(resources, R.drawable.rd_background, options)?.asImageBitmap()
        }
    }
    val image = artwork
    return drawWithCache {
        val tint = ColorFilter.tint(cs.onSurface)
        val alpha = if (miniature) .42f else intensity * .0036f
        // Show a recognizable detail in the swatch. Keep the full pattern proportional in chat.
        val scale = if (image == null) 1f else maxOf(size.width / image.width, size.height / image.height) *
            (if (miniature) 2.8f else 1f)
        val dst = IntSize(((image?.width ?: 0) * scale).toInt(), ((image?.height ?: 0) * scale).toInt())
        val origin = IntOffset((size.width.toInt() - dst.width) / 2, (size.height.toInt() - dst.height) / 2)
        onDrawBehind {
            drawRect(cs.background)
            if (image != null && alpha > 0f) {
                drawImage(image, dstOffset = origin, dstSize = dst, alpha = alpha,
                    colorFilter = tint, filterQuality = FilterQuality.Medium)
            }
        }
    }
}
