package mk.ry.redollars.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import mk.ry.redollars.data.MessageRepository
import mk.ry.redollars.di.ApplicationScope
import javax.inject.Inject

/** Mention/reply pushes from the backend tailer (data-only FCM messages; we render
 *  the notification ourselves so blocking and foreground suppression apply). */
@AndroidEntryPoint
class RedollarsMessagingService : FirebaseMessagingService() {

    @Inject lateinit var repo: MessageRepository
    @Inject @field:ApplicationScope lateinit var scope: CoroutineScope

    override fun onNewToken(token: String) {
        scope.launch { repo.registerPushToken(token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        // FCM does not include the recipient UID. Resolve against the current
        // account's unread list before displaying anything after a user switch.
        kotlinx.coroutines.runBlocking { repo.checkBackgroundMentions() }
    }

    companion object {
        const val EXTRA_JUMP_MESSAGE_ID = "jump_message_id"
    }
}
