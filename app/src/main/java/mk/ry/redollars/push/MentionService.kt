package mk.ry.redollars.push

import android.app.*
import android.content.Intent
import android.os.IBinder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import mk.ry.redollars.MainActivity
import mk.ry.redollars.data.MessageRepository
import javax.inject.Inject

@AndroidEntryPoint
class MentionService : Service() {
    @Inject lateinit var repo: MessageRepository
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("live_chat", "实时提醒服务", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, ID, Intent(this, MentionService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        fun notification(connected: Boolean) = Notification.Builder(this, "live_chat")
            .setContentTitle("Re:Dollars · 实时提醒")
            .setContentText(if (connected) "正在接收提及和回复" else "正在重连…")
            .setSmallIcon(android.R.drawable.stat_notify_chat).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true).setDeleteIntent(stop)
            .addAction(Notification.Action.Builder(null, "关闭实时提醒", stop).build()).build()
        startForeground(ID, notification(repo.connected.value))
        scope.launch { repo.connected.collect { manager.notify(ID, notification(it)) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || !repo.alerts.enabled() || repo.alerts.account <= 0) {
            repo.alerts.stopLive()
            stopSelf()
        } else repo.setRealtime(true)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        repo.setRealtime(false)
        super.onDestroy()
    }

    companion object {
        private const val ID = 6826
        private const val STOP = "mk.ry.redollars.STOP_MENTIONS"
    }
}
