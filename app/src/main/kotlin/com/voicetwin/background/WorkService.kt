package com.voicetwin.background

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.voicetwin.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the process at foreground priority while [ForegroundKeepAlive] holds work, so speaking and
 * checking a take carry on in the background (the cached-app freezer would otherwise pause them).
 * Speaking runs as media playback with a Stop action; checking a take as a short service.
 */
@AndroidEntryPoint
class WorkService : Service() {
    @Inject lateinit var keepAlive: ForegroundKeepAlive

    private val scope = MainScope()
    private var watcher: Job? = null
    private var lastStartId = 0
    private var shownType = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            keepAlive.requestStop()
            return START_NOT_STICKY
        }
        // startForegroundService() must be answered with startForeground(), even if the work already ended.
        show(keepAlive.current.value ?: ForegroundKeepAlive.Notice(Work.CHECKING_TAKE, "VoiceTwin", null), force = true)
        if (watcher == null) {
            watcher = scope.launch {
                keepAlive.current.collect { n -> if (n == null) finish() else show(n) }
            }
        }
        return START_NOT_STICKY
    }

    private fun show(n: ForegroundKeepAlive.Notice, force: Boolean = false) {
        val type = typeFor(n.work)
        val notification = notification(n)
        if (!force && type == shownType) {
            if (canNotify()) {
                try {
                    NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
                } catch (_: SecurityException) {
                    // Notifications were turned off meanwhile; the service keeps running regardless.
                }
            }
            return
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            shownType = type
        } catch (e: RuntimeException) {
            // E.g. switching type while in the background is refused; the previous type stays.
            Log.w(TAG, "startForeground refused: ${e.javaClass.simpleName}")
        }
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        shownType = -1
        stopSelf(lastStartId)
    }

    /** A short service may run about 3 minutes (Android 14+); past that it must stop. */
    override fun onTimeout(startId: Int) = finish()

    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun typeFor(work: Work): Int = when {
        work != Work.CHECKING_TAKE && Build.VERSION.SDK_INT >= 29 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        work == Work.CHECKING_TAKE && Build.VERSION.SDK_INT >= 34 -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
        else -> 0
    }

    private fun canNotify() = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun notification(n: ForegroundKeepAlive.Notice): android.app.Notification {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Speaking and checking takes")
                .setDescription("Shows while VoiceTwin speaks or checks a take, so it can keep going in the background.")
                .build()
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val speaking = n.work != Work.CHECKING_TAKE
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_voicetwin)
            .setContentTitle(n.title)
            .setContentText(n.text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(if (speaking) NotificationCompat.CATEGORY_TRANSPORT else NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (speaking) {
                    val stop = PendingIntent.getService(
                        this@WorkService, 1, Intent(this@WorkService, WorkService::class.java).setAction(ACTION_STOP),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    )
                    addAction(0, "Stop", stop)
                }
            }
            .build()
    }

    private companion object {
        const val TAG = "WorkService"
        const val CHANNEL = "background-work"
        const val NOTIFICATION_ID = 7
        const val ACTION_STOP = "com.voicetwin.action.STOP_SPEAKING"
    }
}
