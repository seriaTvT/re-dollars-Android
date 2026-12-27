package mk.ry.redollars.ui.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import mk.ry.redollars.ui.render.ImageSet
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageZoomTest {
    private val screen = IntSize(400, 800)
    private val photo = IntSize(1600, 900)

    @Test fun zoomFollowsTheTapAndRespectsLetterboxing() {
        val zoom = ImageZoom().transform(screen, photo, Offset(100f, 200f), Offset.Zero, 2f)
        assertEquals(Offset(100f, 0f), zoom.offset)
        val edge = zoom.transform(screen, photo, Offset.Zero, Offset(600f, 600f), 1f)
        assertEquals(Offset(200f, 0f), edge.offset)
    }

    @Test fun zoomLimitsAndReset() {
        val zoom = ImageZoom().transform(screen, photo, Offset.Zero, Offset.Zero, 50f)
        assertEquals(5f, zoom.scale)
        assertEquals(ImageZoom(), zoom.transform(screen, photo, Offset.Zero, Offset.Zero, .1f))
    }

    @Test fun repeatedImagesHaveDistinctPositions() {
        assertEquals(2, ImageSet(listOf("a", "b", "a"), 2).initialIndex)
    }
}
