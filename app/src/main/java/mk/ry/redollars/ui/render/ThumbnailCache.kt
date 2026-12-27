package mk.ry.redollars.ui.render

import java.io.File
import java.security.MessageDigest

internal const val POSTER_EDGE = 640

/** Downsample old, full-size JPEGs before allocating the pixels. */
internal fun posterSample(width: Int, height: Int): Int {
    val longest = maxOf(width, height)
    var sample = 1
    while (longest.toLong() > POSTER_EDGE.toLong() * sample) sample *= 2
    return sample
}

internal fun posterKey(url: String): String =
    MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") {
        (it.toInt() and 255).toString(16).padStart(2, '0')
    }

/** Only touches files in the dedicated video thumbnail cache. */
@Synchronized
internal fun trimPosters(dir: File, budget: Long = 32L * 1024 * 1024) {
    val files = dir.listFiles() ?: return
    val posters = files.filter { it.extension == "jpg" }
    val names = posters.mapTo(hashSetOf()) { it.nameWithoutExtension }
    files.filter { it.extension == "dur" && it.nameWithoutExtension !in names }.forEach { it.delete() }
    var total = files.sumOf { if (it.extension == "jpg" || it.extension == "dur") it.length() else 0L }
    if (total <= budget) return
    for (jpg in posters.sortedBy { it.lastModified() }) {
        val duration = File(dir, jpg.nameWithoutExtension + ".dur")
        val bytes = jpg.length() + duration.length()
        if (jpg.delete()) {
            duration.delete()
            total -= bytes
        }
        if (total <= budget) break
    }
}
