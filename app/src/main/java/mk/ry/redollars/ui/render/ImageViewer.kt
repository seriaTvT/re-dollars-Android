package mk.ry.redollars.ui.render

import androidx.compose.runtime.staticCompositionLocalOf

/** Preserve the tapped index even when a gallery contains duplicate URLs. */
data class ImageSet(val urls: List<String>, val initialIndex: Int) {
    init { require(initialIndex in urls.indices) }
}

class ImageViewer(private val open: (ImageSet) -> Unit) {
    operator fun invoke(url: String) = open(ImageSet(listOf(url), 0))
    operator fun invoke(urls: List<String>, index: Int) = open(ImageSet(urls, index))
}

val LocalImageViewer = staticCompositionLocalOf { ImageViewer {} }
