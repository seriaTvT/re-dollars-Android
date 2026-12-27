package mk.ry.redollars.ui.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize

/** Offsets are screen pixels relative to the center of a fitted image. */
internal data class ImageZoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    fun transform(
        viewport: IntSize, image: IntSize, focus: Offset, pan: Offset, factor: Float,
    ): ImageZoom {
        if (viewport.width <= 0 || viewport.height <= 0 || image.width <= 0 || image.height <= 0) return this
        val next = (scale * factor).coerceIn(1f, 5f)
        if (next == 1f) return ImageZoom()
        val fit = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
        val dx = ((image.width * fit * next - viewport.width) / 2).coerceAtLeast(0f)
        val dy = ((image.height * fit * next - viewport.height) / 2).coerceAtLeast(0f)
        val pivot = focus - Offset(viewport.width / 2f, viewport.height / 2f)
        val position = pivot + (offset - pivot) * (next / scale) + pan
        return ImageZoom(next, Offset(position.x.coerceIn(-dx, dx), position.y.coerceIn(-dy, dy)))
    }
}
