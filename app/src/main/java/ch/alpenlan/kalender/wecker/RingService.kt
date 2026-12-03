package ch.alpenlan.kalender.wecker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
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
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import ch.alpenlan.kalender.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Was gerade klingelt – geteilt zwischen Dienst und Klingel-Bildschirm. */
data class Ringing(val id: Int, val kind: String, val startedAt: Long)

object RingBus {
    val ringing = MutableStateFlow<Ringing?>(null)
    val state: StateFlow<Ringing?> get() = ringing
    /** Bis wann der Ton gedämpft ist (während eine Aufgabe gelöst wird). */
    @Volatile var quietUntil = 0L
    fun quiet(ms: Long = 30_000) { quietUntil = System.currentTimeMillis() + ms }
}

/**
 * Läuft nur, solange es klingelt: Ton (sanft lauter), Vibration, Benachrichtigung mit Vollbild.
 * Hört nach 15 Minuten von selbst auf, damit nichts unnötig Strom zieht.
 */
class RingService : Service() {
    companion object {
        const val CHANNEL = "wecker_klingeln"
        private const val NOTIF_ID = 4_242
        private const val ACT_STOP = "stop"
        private const val ACT_SNOOZE = "snooze"
        private const val AUTO_STOP_MS = 15 * 60_000L

        fun start(ctx: Context, id: Int, kind: String) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, RingService::class.java).putExtra(Scheduler.EXTRA_ID, id).putExtra(Scheduler.EXTRA_KIND, kind))
        }

        /** Gelöst/abgeschaltet. */
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, RingService::class.java).setAction(ACT_STOP)) }
        fun snooze(ctx: Context) { ctx.startService(Intent(ctx, RingService::class.java).setAction(ACT_SNOOZE)) }

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Wecker klingelt", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Klingelnder Wecker und abgelaufener Timer"
                    setSound(null, null)            // der Ton kommt vom Dienst selbst
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                })
            }
        }
    }

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var current: Ringing? = null
    private var gentle = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACT_STOP -> { done(snoozed = false); return START_NOT_STICKY }
            ACT_SNOOZE -> { done(snoozed = true); return START_NOT_STICKY }
        }
        val id = intent?.getIntExtra(Scheduler.EXTRA_ID, 0) ?: 0
        val kind = intent?.getStringExtra(Scheduler.EXTRA_KIND) ?: "alarm"
        // Klingelt schon etwas? Das alte gilt als erledigt, das neue übernimmt.
        current?.let { old -> if (old.kind == "alarm") WeckerStore.get(this, old.id)?.let { Scheduler.finished(this, it) } }
        stopSound()

        val alarm = if (kind == "alarm") WeckerStore.get(this, id) else null
        val r = Ringing(id, kind, System.currentTimeMillis())
        current = r
        ensureChannel(this)
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification(r, alarm),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
        RingBus.ringing.value = r
        RingBus.quietUntil = 0
        gentle = alarm?.gentle ?: false
        startSound(alarm?.ringtone.orEmpty())
        if (alarm?.vibrate != false) startVibration()
        handler.post(volumeTick)
        handler.postDelayed(autoStop, AUTO_STOP_MS)
        // Vollbild direkt öffnen, wenn möglich (bei entsperrtem Handy kommt sonst nur die Benachrichtigung)
        runCatching { startActivity(Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        return START_NOT_STICKY
    }

    private fun notification(r: Ringing, a: Alarm?): Notification {
        val full = PendingIntent.getActivity(this, 2, Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = if (r.kind == "timer") "Timer abgelaufen" else (a?.label?.ifBlank { null } ?: "Wecker")
        val text = if (r.kind == "timer") "Tippen zum Ausschalten" else a?.let { "${it.timeText} · " + if (it.challenge != Challenge.NONE) "${it.challenge.label} zum Ausschalten" else "Tippen zum Ausschalten" } ?: ""
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true).setAutoCancel(false)
            .setContentIntent(full).setFullScreenIntent(full, true)
        val canSnooze = a != null && a.maxSnooze > 0 && WeckerStore.snoozes(this, a.id) < a.maxSnooze
        if (canSnooze) b.addAction(0, "Schlummern ${a!!.snoozeMin} min", PendingIntent.getService(this, 3,
            Intent(this, RingService::class.java).setAction(ACT_SNOOZE), PendingIntent.FLAG_IMMUTABLE))
        // Ohne Aufgabe (oder beim Timer) direkt ausschaltbar – mit Aufgabe nur über den Klingel-Bildschirm
        if (r.kind == "timer" || a?.challenge == Challenge.NONE) b.addAction(0, "Aus", PendingIntent.getService(this, 4,
            Intent(this, RingService::class.java).setAction(ACT_STOP), PendingIntent.FLAG_IMMUTABLE))
        return b.build()
    }

    private fun startSound(tone: String) {
        val am = getSystemService(AudioManager::class.java)
        // Lautstärke für Wecker auf 0? Dann wäre der Wecker nutzlos – auf die Hälfte stellen.
        if (am.getStreamVolume(AudioManager.STREAM_ALARM) == 0)
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM) / 2, 0)
        val uri: Uri? = tone.takeIf { it.isNotBlank() }?.let(Uri::parse)
            ?: RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@RingService, uri!!)
                isLooping = true
                setWakeMode(this@RingService, PowerManager.PARTIAL_WAKE_LOCK)
                prepare()
                setVolume(if (gentle) 0.1f else 1f, if (gentle) 0.1f else 1f)
                start()
            }
        }.getOrNull()
    }

    private fun startVibration() {
        vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        @Suppress("DEPRECATION")
        vibrator?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 700, 500, 700, 1200), 0),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
        )
    }

    private val volumeTick = object : Runnable {
        override fun run() {
            val r = current ?: return
            val now = System.currentTimeMillis()
            val ramp = if (gentle) (0.1f + (now - r.startedAt) / 60_000f).coerceAtMost(1f) else 1f
            val v = if (now < RingBus.quietUntil) minOf(ramp, 0.12f) else ramp
            runCatching { player?.setVolume(v, v) }
            handler.postDelayed(this, 500)
        }
    }

    private val autoStop = Runnable { done(snoozed = false) }

    private fun stopSound() {
        handler.removeCallbacks(volumeTick)
        handler.removeCallbacks(autoStop)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
    }

    private fun done(snoozed: Boolean) {
        val r = current
        stopSound()
        if (r != null && r.kind == "alarm") {
            WeckerStore.get(this, r.id)?.let { a -> if (snoozed) Scheduler.snooze(this, a) else Scheduler.finished(this, a) }
        }
        current = null
        RingBus.ringing.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopSound()
        if (current != null) RingBus.ringing.value = null
        super.onDestroy()
    }
}
