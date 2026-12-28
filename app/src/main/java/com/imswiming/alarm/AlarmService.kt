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
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.ServiceCompat

/** The alarms ringing right now, oldest first. */
object Ringing {
    val alarms = mutableStateOf(emptyList<Alarm>())

    /** Whether the full-screen display is showing. */
    var onScreen = false
}

/** Stands for every ringing alarm at once. */
const val ALL_ALARMS = Int.MIN_VALUE

private const val ACTION_SNOOZE = "snooze"
private const val ACTION_DISMISS = "dismiss"
private const val CHANNEL_RINGING = "ringing"
private const val CHANNEL_QUIET = "ringing_quiet"
private const val CHANNEL_MISSED = "missed"
private const val NOTIFICATION_RINGING = 1
private const val RING_LIMIT_MS = 10 * 60 * 1000L

fun serviceIntent(context: Context, snooze: Boolean, id: Int): Intent =
    Intent(context, AlarmService::class.java)
        .setAction(if (snooze) ACTION_SNOOZE else ACTION_DISMISS)
        .putExtra(EXTRA_ID, id)

class AlarmService : Service() {
    private var player: MediaPlayer? = null
    private var playing: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var screenLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastStartId = 0

    /** True while the app opens the full screen itself, so no banner should drop over it. */
    private var quiet = false

    // A moment after ringing starts, step in if something didn't work: fall back to the
    // loud notification if the full screen never opened, and light a screen still off.
    // (Lighting it at once would make Android show a banner instead of the full screen.)
    private val check = Runnable {
        if (quiet && !Ringing.onScreen) {
            quiet = false
            showNotification()
        }
        if (!getSystemService(PowerManager::class.java).isInteractive) wakeScreen()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val id = intent?.getIntExtra(EXTRA_ID, TEST_ID) ?: TEST_ID
        when (intent?.action) {
            ACTION_SNOOZE -> stopRinging(id, snooze = true)
            ACTION_DISMISS -> stopRinging(id, snooze = false)
            else -> {
                val alarm = AlarmStore(this).get(id)
                    ?: if (id == TIMER_ID) Alarm(TIMER_ID, 0, 0, label = "Timer finished", snoozeMinutes = 1)
                    else Alarm(TEST_ID, 0, 0, label = "Test alarm", snoozeMinutes = 1)
                ring(alarm.copy(snoozeMinutes = AlarmStore(this).snoozeFor(alarm)))
            }
        }
        return START_NOT_STICKY
    }

    /** Adds [alarm] to whatever is already ringing. */
    private fun ring(alarm: Alarm) {
        Ringing.alarms.value = Ringing.alarms.value.filter { it.id != alarm.id } + alarm
        quiet = Settings.canDrawOverlays(this)
        showNotification()
        holdAwake()

        // With "Display over other apps" allowed, take over the screen even while the
        // phone is in use, when Android would otherwise only show a banner.
        if (quiet) {
            startActivity(Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        updateNoise()

        // Each alarm gives up on its own after ten minutes.
        handler.removeCallbacksAndMessages(alarm.id.toString().intern())
        handler.postAtTime(
            {
                notifyMissed(alarm)
                stopRinging(alarm.id, snooze = false)
            },
            alarm.id.toString().intern(),
            SystemClock.uptimeMillis() + RING_LIMIT_MS,
        )
    }

    private fun stopRinging(id: Int, snooze: Boolean) {
        val (stopping, left) = Ringing.alarms.value.partition { id == ALL_ALARMS || it.id == id }
        stopping.forEach {
            handler.removeCallbacksAndMessages(it.id.toString().intern())
            if (snooze) snooze(it)
        }
        Ringing.alarms.value = left
        if (left.isEmpty()) {
            finish()
        } else {
            showNotification()
            updateNoise()
        }
    }

    private fun showNotification() {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        ServiceCompat.startForeground(this, NOTIFICATION_RINGING, notification(Ringing.alarms.value), type)
    }

    private fun holdAwake() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "alarm:ringing")
            .apply { acquire(RING_LIMIT_MS + 10_000) }
        handler.removeCallbacks(check)
        handler.postDelayed(check, 3_000)
    }

    /** One sound at a time (the newest alarm's), vibrating if any of them asks for it. */
    private fun updateNoise() {
        val alarms = Ringing.alarms.value
        val sound = alarms.last().sound
        if (player == null || playing != sound) {
            player?.release()
            player = null
            play(sound)
            playing = sound
        }
        val vibrator = getSystemService(Vibrator::class.java)
        if (alarms.any { it.vibrate }) {
            @Suppress("DEPRECATION")
            vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 800), 0), alarmAudio())
        } else {
            vibrator.cancel()
        }
    }

    /**
     * Lights the screen directly. The full-screen notification should do this, but
     * some phones ignore it. The deprecated flags are still the way to do it from a service.
     */
    @Suppress("DEPRECATION")
    private fun wakeScreen() {
        screenLock?.takeIf { it.isHeld }?.release()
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

    private fun notification(alarms: List<Alarm>): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        // The service plays the sound itself, so the channel is silent.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_RINGING, "Ringing alarm", NotificationManager.IMPORTANCE_HIGH)
                .apply { setSound(null, null) },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_QUIET, "Ringing alarm (full screen showing)", NotificationManager.IMPORTANCE_LOW),
        )
        val screen = PendingIntent.getActivity(
            this, 1, Intent(this, RingActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val single = alarms.singleOrNull()
        fun action(title: String, snooze: Boolean) = Notification.Action.Builder(
            null,
            title,
            PendingIntent.getService(
                this,
                if (snooze) 2 else 3,
                serviceIntent(this, snooze, single?.id ?: ALL_ALARMS),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        ).build()
        val text = alarms.map { it.label }.filter { it.isNotEmpty() }.joinToString("\n")
        val builder = Notification.Builder(this, if (quiet) CHANNEL_QUIET else CHANNEL_RINGING)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(if (single?.id == TIMER_ID) "Timer" else if (single != null) "Alarm" else "${alarms.size} alarms")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(screen)
            .addAction(action(if (single != null) "Snooze" else "Snooze all", true))
            .addAction(action(if (single != null) "Dismiss" else "Dismiss all", false))
        if (!quiet) builder.setFullScreenIntent(screen, true)
        return builder.build()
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

    private fun snooze(ringing: Alarm) {
        val until = System.currentTimeMillis() + ringing.snoozeMinutes * 60_000L
        if (ringing.id == TEST_ID || ringing.id == TIMER_ID) {
            if (ringing.id == TIMER_ID) AlarmStore(this).timerEndsAt = until
            Scheduler.setAt(this, ringing.id, until)
            return
        }
        val store = AlarmStore(this)
        val alarm = store.get(ringing.id) ?: return
        val snoozed = alarm.copy(enabled = true, snoozeUntil = until, doneAt = 0)
        store.save(snoozed)
        Scheduler.apply(this, snoozed)
    }

    private fun stopNoise() {
        handler.removeCallbacks(check)
        player?.release()
        player = null
        playing = null
        getSystemService(Vibrator::class.java).cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        screenLock?.takeIf { it.isHeld }?.release()
        screenLock = null
    }

    private fun finish() {
        handler.removeCallbacksAndMessages(null)
        stopNoise()
        Ringing.alarms.value = emptyList()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Does nothing if another alarm has started in the meantime.
        stopSelf(lastStartId)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopNoise()
        Ringing.alarms.value = emptyList()
    }
}
