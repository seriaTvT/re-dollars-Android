package mk.ry.redollars.ui.chat

import mk.ry.redollars.ui.render.photoRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoRowsTest {
    @Test fun balanceRemainders() {
        assertEquals(listOf(3, 2, 2), photoRows(7).map { it.count() })
        assertEquals(listOf(3, 2), photoRows(5).map { it.count() })
    }

    @Test fun preserveEveryImageExactlyOnceInOrder() {
        for (n in 2..100) {
            val rows = photoRows(n)
            assertTrue(rows.all { it.count() in 2..3 })
            assertEquals((0 until n).toList(), rows.flatten())
        }
    }
}
