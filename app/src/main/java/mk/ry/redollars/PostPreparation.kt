package mk.ry.redollars

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The first send can wait for a document. Only the original, still-current tap may dispatch. */
internal class PostPreparation {
    var current by mutableStateOf<ChatViewModel.PendingPost?>(null)
        private set

    fun begin(post: ChatViewModel.PendingPost) {
        check(current == null)
        current = post
    }

    fun cancel() { current = null }

    fun take(
        expected: ChatViewModel.PendingPost, uid: Long?, foreground: Boolean, online: Boolean,
        draft: String, replyId: Long?, voice: VoiceDraft?, busy: Boolean,
    ): ChatViewModel.PendingPost? {
        if (current !== expected) return null
        cancel()
        return expected.takeIf {
            uid == it.uid && foreground && online && !busy &&
                draft == it.draft && replyId == it.replyId && voice == it.voice
        }
    }
}
