package mk.ry.redollars

import mk.ry.redollars.data.Delivery
import org.junit.Assert.*
import org.junit.Test

class PostPreparationTest {
    private val gate = PostPreparation()
    private val post = ChatViewModel.PendingPost("id", 7, "hello", "hello", 3, null,
        Delivery(7, "hello", 20, 10))

    private fun take(expected: ChatViewModel.PendingPost = post, uid: Long? = 7, visible: Boolean = true,
        online: Boolean = true, draft: String = "hello", reply: Long? = 3, busy: Boolean = false) =
        gate.take(expected, uid, visible, online, draft, reply, null, busy)

    @Test fun consumeOnceAndIgnoreStaleCallbacks() {
        gate.begin(post)
        assertSame(post, take())
        assertNull(take())
        val next = post.copy(id = "next")
        gate.begin(next)
        assertNull(take())
        assertSame(next, take(next))
    }

    @Test fun timeoutOrBackgroundCannotDispatchLater() {
        gate.begin(post)
        gate.cancel()
        assertNull(take())
        gate.begin(post)
        assertNull(take(visible = false))
        assertNull(take())
    }

    @Test fun recheckIdentityNetworkAndDraftAfterPageLoad() {
        gate.begin(post)
        assertNull(take(uid = 8))
        gate.begin(post)
        assertNull(take(uid = null))
        gate.begin(post)
        assertNull(take(online = false))
        gate.begin(post)
        assertNull(take(draft = "changed"))
        gate.begin(post)
        assertNull(take(reply = null))
        gate.begin(post)
        assertNull(take(busy = true))
    }
}
