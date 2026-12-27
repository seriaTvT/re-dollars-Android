package mk.ry.redollars.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import mk.ry.redollars.MainActivity
import mk.ry.redollars.net.Config
import mk.ry.redollars.ui.render.avatarUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

import android.content.Context
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import dagger.hilt.android.qualifiers.ApplicationContext
import mk.ry.redollars.net.NotificationItem
import mk.ry.redollars.ui.render.messagePreview
import javax.inject.Singleton

@Singleton
class MentionAlerts @Inject constructor(
    @param:ApplicationContext private val context: Context,
    http: OkHttpClient,
) {
    private val http = http.newBuilder().callTimeout(2, java.util.concurrent.TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("mention_alerts", Context.MODE_PRIVATE)
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val manager = context.getSystemService(NotificationManager::class.java)
    val account get() = prefs.getLong("owner", 0L)
    private val choice = MutableStateFlow(LiveReminder(account, prefs.getBoolean("live", false)))
    internal val preference = choice.asStateFlow()
    private var verifiedUid: Long? = null

    fun enabled() = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun visible() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    @Synchronized fun activate(uid: Long) {
        val next = choice.value.forAccount(uid)
        if (account != uid) {
            clear()
            prefs.edit().putLong("owner", uid).putLong("since", System.currentTimeMillis() / 1000).apply()
        }
        choice.value = next
        verifiedUid = uid
        ensureChannel()
        if (jobs.getPendingJob(JOB) == null) {
            jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, MentionJob::class.java))
                .setPeriodic(15 * 60_000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).build())
        }
    }

    @Synchronized fun setRequested(requested: Boolean) {
        if (requested && (account <= 0 || account != verifiedUid)) return
        prefs.edit().putBoolean("live", requested).apply()
        choice.value = choice.value.copy(requested = requested)
        if (!requested) stopService()
    }

    @Synchronized fun canRunLive() = choice.value.canRun(verifiedUid, enabled())

    /** Only start from a visible, authenticated activity. Never clear a choice on OS denial. */
    @Synchronized fun reconcileLive(uid: Long, running: Boolean, foreground: Boolean) {
        if (uid != verifiedUid) return
        if (!canRunLive()) {
            if (running) stopService()
        } else if (foreground && !running) {
            runCatching { context.startForegroundService(Intent(context, MentionService::class.java)) }
        }
    }

    private fun stopService() {
        context.stopService(Intent(context, MentionService::class.java))
    }

    @Synchronized fun pauseLive() {
        verifiedUid = null
        stopService()
    }

    @Synchronized fun clear() {
        pauseLive()
        choice.value = LiveReminder(0, false)
        jobs.cancel(JOB)
        clearDisplayed()
        prefs.edit().clear().apply()
    }

    fun clearDisplayed(messageId: Long? = null) {
        manager.activeNotifications.filter {
            it.tag?.startsWith("mention:") == true && (messageId == null || it.tag.endsWith(":$messageId"))
        }.forEach { manager.cancel(it.tag, it.id) }
    }

    fun deliver(owner: Long, item: NotificationItem) {
        val messageId = item.messageId
        val notifyId = messageId.toInt()
        synchronized(this) {
            if (account != owner || owner <= 0 || !enabled()) return
            val seen = prefs.getString("seen", "").orEmpty().split(',').filter { it.isNotBlank() }
            if (!shouldAlert(item, prefs.getLong("since", 0L), seen)) return
            prefs.edit().putString("seen", (seen.takeLast(199) + messageId.toString()).joinToString(",")).apply()
            if (visible()) return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val title = item.nickname.ifBlank { "uid ${item.uid}" } +
            if (item.type == "reply") " 回复了你" else " 提及了你"
        val preview = messagePreview(item.content).take(500)
        ensureChannel()

        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .setAction("mention:$owner:$messageId")
            .putExtra(RedollarsMessagingService.EXTRA_JUMP_MESSAGE_ID, messageId)
        val tap = PendingIntent.getActivity(
            context, notifyId, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setOnlyAlertOnce(true)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
        if (item.avatar.isNotBlank()) fetchAvatar(item.avatar)?.let { builder.setLargeIcon(it) }

        runCatching {
            synchronized(this) {
                if (owner == account && !visible() && enabled()) {
                    NotificationManagerCompat.from(context).notify("mention:$owner:$messageId", notifyId, builder.build())
                }
            }
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService<NotificationManager>() ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "提及与回复", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    /** lain.bgm.tv sits behind Cloudflare: fetch through our OkHttp client (never a
     *  platform loader), on this FCM callback's worker thread. */
    private fun fetchAvatar(avatar: String?): Bitmap? = runCatching {
        val req = Request.Builder()
            .url(avatarUrl(avatar, 'm'))
            .header("User-Agent", Config.BROWSER_UA)
            .build()
        http.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@runCatching null
            val bytes = res.body?.bytes() ?: return@runCatching null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let(::circleCrop)
        }
    }.getOrNull()

    private fun circleCrop(source: Bitmap): Bitmap {
        val size = minOf(source.width, source.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val path = Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) }
        canvas.clipPath(path)
        canvas.drawBitmap(
            source,
            (size - source.width) / 2f,
            (size - source.height) / 2f,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
        return output
    }

    companion object {
        const val CHANNEL_ID = "mentions"
        const val JOB = 6825
    }
}
