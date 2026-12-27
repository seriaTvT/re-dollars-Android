package mk.ry.redollars.ui.render

import org.junit.Assert.*
import org.junit.Test

class MessageMarkupTest {
    @Test fun hiddenMediaNeverReachesBlockParser() {
        val src = "图[MASK][img]a[/img]\n[img]b[/img][/mask]尾"
        assertEquals("图#1尾", src.renderMasks { "#$it" })
        assertEquals("图#1[img]a[/img]\n[img]b[/img]尾", src.renderMasks(setOf(1)) { "#$it" })
        assertEquals("图[剧透]尾", messagePreview(src))
    }

    @Test fun independentlyRevealsNestedAndAdjacentMasks() {
        val src = "[mask]A[mask]B[/mask]C[/mask][mask]D[/mask]"
        assertEquals("**", src.renderMasks { "*" })
        assertEquals("*A*C*", src.renderMasks(setOf(0)) { "*" })
        assertEquals("*A*BC*", src.renderMasks(setOf(0, 7)) { "*" })
        assertEquals("**D", src.renderMasks(setOf(src.lastIndexOf("[mask]"))) { "*" })
    }

    @Test fun previewHidesTruncatedMessagesAndUrls() {
        assertEquals("前[剧透]", messagePreview("前[mask]秘密\nhttps://example.org/a"))
        assertEquals("[剧透] 后", messagePreview("[mask][url=https://example.org]秘密[/url][/mask] 后"))
    }

    @Test fun literalTagsInsideCodeStayLiteral() {
        val code = "[code][mask]example[/mask][/code]"
        assertEquals(code, code.renderMasks { "*" })
    }

    @Test fun galleryUsesOnlyRevealedPhotosAndKeepsDuplicatePositions() {
        val src = "[img]a[/img]文[mask][img]b[/img][img]c[/img][/mask]尾[img]a[/img]"
        assertEquals(listOf("a", "a"), MessageLayout(src, emptySet()).photos)
        assertEquals(listOf("a", "b", "c", "a"), MessageLayout(src, setOf(src.indexOf("[mask]"))).photos)
    }

    @Test fun webLinksOnly() {
        assertTrue(isHttpUrl("https://bgm.tv/subject/1"))
        assertFalse(isHttpUrl("intent://example.org"))
        assertFalse(isHttpUrl("https://example.org@other.org"))
        assertFalse(isHttpUrl("https://"))
        assertFalse(isHttpUrl("https://example.org/\nnext"))
    }

    @Test fun preservesBalancedParenthesesInLinks() {
        assertEquals("https://example.org/a(b)", bareLink("https://example.org/a(b))."))
        assertEquals("https://example.org/p?a=2", bareLink("https://example.org/p?a=2!"))
    }
}
