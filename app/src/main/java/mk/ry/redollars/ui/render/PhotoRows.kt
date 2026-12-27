package mk.ry.redollars.ui.render

/** Balance the final four thumbnails as two pairs, preserving viewer indices. */
internal fun photoRows(size: Int): List<IntRange> = buildList {
    var index = 0
    while (index < size) {
        val count = when (val remaining = size - index) {
            1, 2 -> remaining
            4 -> 2
            else -> 3
        }
        add(index until index + count)
        index += count
    }
}
