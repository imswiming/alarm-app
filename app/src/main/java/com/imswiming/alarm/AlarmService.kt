package com.imswiming.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.ServiceCompat

/** The alarm that is ringing right now, if any. */
object Ringing {
    val current = mutableStateOf<Alarm?>(null)
}

private const val ACTION_SNOOZE = "snooze"
private const val ACTION_DISMISS = "dismiss"
private const val CHANNEL_RINGING = "ringing"
private const val CHANNEL_MISSED = "missed"
private const val NOTIFICATION_RINGING = 1
private const val RING_LIMIT_MS = 10 * 60 * 1000L

fun serviceIntent(context: Context, snooze: Boolean): Intent =
    Intent(context, AlarmService::class.java).setAction(if (snooze) ACTION_SNOOZE else ACTION_DISMISS)

class AlarmService : Service() {
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var screenLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable {
        Ringing.current.value?.let { notifyMissed(it) }
        finish()
    }

    // Lighting the screen at once would make Android show a small banner instead of the
    // full-screen alarm, so only step in if the screen is still off a moment later.
    private val wake = Runnable {
        if (!getSystemService(PowerManager::class.java).isInteractive) wakeScreen()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SNOOZE -> {
                snooze()
                finish()
            }
            ACTION_DISMISS -> finish()
            else -> {
                val id = intent?.getIntExtra(EXTRA_ID, TEST_ID) ?: TEST_ID
                val alarm = AlarmStore(this).get(id) ?: Alarm(TEST_ID, 0, 0, label = "Test alarm", snoozeMinutes = 1)
                ring(alarm.copy(snoozeMinutes = AlarmStore(this).snoozeFor(alarm)))
            }
        }
        return START_NOT_STICKY
    }

    private fun ring(alarm: Alarm) {
        stopNoise()
        Ringing.current.value = alarm
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        ServiceCompat.startForeground(this, NOTIFICATION_RINGING, notification(alarm), type)

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "alarm:ringing")
            .apply { acquire(RING_LIMIT_MS + 10_000) }
        handler.removeCallbacks(wake)
        handler.postDelayed(wake, 3_000)

        // With "Display over other apps" allowed, take over the screen even while the
        // phone is in use, when Android would otherwise only show a banner.
        if (Settings.canDrawOverlays(this)) {
            startActivity(Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        play(alarm.sound)
        if (alarm.vibrate) {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java).vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 800, 800), 0),
                alarmAudio(),
            )
        }
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, RING_LIMIT_MS)
    }

    /**
     * Lights the screen directly. The full-screen notification should do this, but
     * some phones ignore it. The deprecated flags are still the way to do it from a service.
     */
    @Suppress("DEPRECATION")
    private fun wakeScreen() {
        screenLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "alarm:screen")
            .apply { acquire(RING_LIMIT_MS) }
    }

    private fun alarmAudio() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /** Tries the chosen sound, then the phone's defaults, so a missing file never means silence. */
    private fun play(chosen: String) {
        val candidates = listOfNotNull(
            chosen.takeIf { it.isNotEmpty() }?.let(Uri::parse),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
        )
        for (uri in candidates) {
            val next = MediaPlayer()
            try {
                next.setAudioAttributes(alarmAudio())
                next.setDataSource(this, uri)
                next.isLooping = true
                next.prepare()
                next.start()
                player = next
                return
            } catch (e: Exception) {
                next.release()
            }
        }
    }

    private fun notification(alarm: Alarm): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        // The service plays the sound itself, so the channel is silent.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RINGING, "Ringing alarm", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) },
        )
        val screen = PendingIntent.getActivity(
            this, 1, Intent(this, RingActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(title: String, snooze: Boolean) = Notification.Action.Builder(
            null,
            title,
            PendingIntent.getService(this, if (snooze) 2 else 3, serviceIntent(this, snooze), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        return Notification.Builder(this, CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("Alarm")
            .setContentText(alarm.label)
            .setStyle(Notification.BigTextStyle().bigText(alarm.label))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .setFullScreenIntent(screen, true)
            .addAction(action("Snooze", true))
            .addAction(action("Dismiss", false))
            .build()
    }

    private fun notifyMissed(alarm: Alarm) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_MISSED, "Missed alarms", NotificationManager.IMPORTANCE_DEFAULT),
        )
        manager.notify(
            1000 + alarm.id,
            Notification.Builder(this, CHANNEL_MISSED)
                .setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle("Missed alarm")
                .setContentText(alarm.label.ifEmpty { "Rang for 10 minutes" })
                .setStyle(Notification.BigTextStyle().bigText(alarm.label.ifEmpty { "Rang for 10 minutes" }))
                .build(),
        )
    }

    private fun snooze() {
        val ringing = Ringing.current.value ?: return
        val until = System.currentTimeMillis() + ringing.snoozeMinutes * 60_000L
        if (ringing.id == TEST_ID) {
            Scheduler.setAt(this, TEST_ID, until)
            return
        }
        val store = AlarmStore(this)
        val alarm = store.get(ringing.id) ?: return
        val snoozed = alarm.copy(enabled = true, snoozeUntil = until, doneAt = 0)
        store.save(snoozed)
        Scheduler.apply(this, snoozed)
    }

    private fun stopNoise() {
        handler.removeCallbacks(wake)
        player?.release()
        player = null
        getSystemService(Vibrator::class.java).cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        screenLock?.takeIf { it.isHeld }?.release()
        screenLock = null
    }

    private fun finish() {
        handler.removeCallbacks(timeout)
        stopNoise()
        Ringing.current.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopNoise()
        Ringing.current.value = null
    }
}
