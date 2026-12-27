package mk.ry.redollars.ui.render

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ThumbnailCacheTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun collisionInOldKeysCannotShowAnotherVideo() {
        val left = "https://example.org/Aa"
        val right = "https://example.org/BB"
        assertEquals(left.hashCode(), right.hashCode())
        assertNotEquals(posterKey(left), posterKey(right))
        assertEquals(64, posterKey(left).length)
    }

    @Test fun posterDecodeBoundsIncludePortraitAndLandscape() {
        assertEquals(1, posterSample(640, 360))
        assertEquals(1, posterSample(-1, -1))
        assertEquals(4, posterSample(1080, 1920))
        assertEquals(8, posterSample(3840, 2160))
    }

    @Test fun evictOldFramesWithTheirDurationAndRemoveOrphans() {
        val old = folder.newFile("old.jpg").apply { writeText("frame"); setLastModified(1000) }
        val duration = folder.newFile("old.dur").apply { writeText("123") }
        val latest = folder.newFile("latest.jpg").apply { writeText("frame") }
        val latestTime = folder.newFile("latest.dur").apply { writeText("456") }
        val orphan = folder.newFile("orphan.dur")
        val unrelated = folder.newFile("marker")
        trimPosters(folder.root, 8)
        assertFalse(old.exists())
        assertFalse(duration.exists())
        assertFalse(orphan.exists())
        assertTrue(latest.exists())
        assertTrue(latestTime.exists())
        assertTrue(unrelated.exists())
    }
}
