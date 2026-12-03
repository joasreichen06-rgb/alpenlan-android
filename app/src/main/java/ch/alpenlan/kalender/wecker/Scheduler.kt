package ch.alpenlan.kalender.wecker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Planung ohne Hintergrunddienst: Android weckt das Handy selbst (setAlarmClock).
 * Bis zum Klingeln läuft von dieser App nichts – kein Akkuverbrauch.
 */
object Scheduler {
    const val EXTRA_ID = "alarm_id"
    const val EXTRA_KIND = "kind"          // "alarm" oder "timer"
    private const val TIMER_REQ = 9_999

    private fun am(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun firePi(ctx: Context, id: Int, kind: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, if (kind == "timer") TIMER_REQ else 10_000 + id,
        Intent(ctx, WeckerReceiver::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_KIND, kind),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun showPi(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 1, Intent(ctx, WeckerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun canExact(ctx: Context) = Build.VERSION.SDK_INT < 31 || am(ctx).canScheduleExactAlarms()

    /** Zeitpunkt, an dem ein Wecker als Nächstes klingelt (Schlummern berücksichtigt). */
    fun nextFor(ctx: Context, a: Alarm, now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        val snz = WeckerStore.snoozeUntil(ctx, a.id)
        if (snz > now.toInstant().toEpochMilli()) return Instant.ofEpochMilli(snz).atZone(ZoneId.systemDefault())
        return a.next(now)
    }

    fun nextAlarm(ctx: Context): Pair<Alarm, ZonedDateTime>? =
        WeckerStore.alarms(ctx).mapNotNull { a -> nextFor(ctx, a)?.let { a to it } }.minByOrNull { it.second }

    /** Alle Wecker neu planen – nach jeder Änderung, nach Neustart und bei Zeitumstellung. */
    fun scheduleAll(ctx: Context) {
        WeckerStore.alarms(ctx).forEach { schedule(ctx, it) }
        WeckerWidget.updateAll(ctx)
    }

    fun schedule(ctx: Context, a: Alarm) {
        val pi = firePi(ctx, a.id, "alarm")
        val at = nextFor(ctx, a)
        if (at == null) { am(ctx).cancel(pi); return }
        am(ctx).setAlarmClock(AlarmManager.AlarmClockInfo(at.toInstant().toEpochMilli(), showPi(ctx)), pi)
    }

    fun cancel(ctx: Context, id: Int) {
        am(ctx).cancel(firePi(ctx, id, "alarm"))
        WeckerStore.setSnoozeUntil(ctx, id, 0)
        WeckerStore.setSnoozes(ctx, id, 0)
    }

    fun snooze(ctx: Context, a: Alarm) {
        WeckerStore.setSnoozes(ctx, a.id, WeckerStore.snoozes(ctx, a.id) + 1)
        WeckerStore.setSnoozeUntil(ctx, a.id, System.currentTimeMillis() + a.snoozeMin * 60_000L)
        schedule(ctx, a)
        WeckerWidget.updateAll(ctx)
    }

    /** Nach dem Abschalten: Schlummern zurücksetzen, Einmal-Wecker ausschalten, «nächstes auslassen» verbrauchen. */
    fun finished(ctx: Context, a: Alarm) {
        WeckerStore.setSnoozeUntil(ctx, a.id, 0)
        WeckerStore.setSnoozes(ctx, a.id, 0)
        val upd = when {
            a.days == 0 -> a.copy(enabled = false)
            else -> a
        }
        WeckerStore.upsert(ctx, upd)
        schedule(ctx, upd)
        WeckerWidget.updateAll(ctx)
    }

    // ---------- Timer ----------
    fun startTimer(ctx: Context, millis: Long, total: Long = millis) {
        val end = System.currentTimeMillis() + millis
        WeckerStore.setTimer(ctx, end, total)
        val pi = firePi(ctx, 0, "timer")
        if (canExact(ctx)) am(ctx).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
        else am(ctx).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
    }

    fun pauseTimer(ctx: Context) {
        val left = (WeckerStore.timerEnd(ctx) - System.currentTimeMillis()).coerceAtLeast(0)
        am(ctx).cancel(firePi(ctx, 0, "timer"))
        WeckerStore.setTimer(ctx, 0, WeckerStore.timerTotal(ctx), left)
    }

    fun stopTimer(ctx: Context) {
        am(ctx).cancel(firePi(ctx, 0, "timer"))
        WeckerStore.setTimer(ctx, 0, 0, 0)
    }
}

/** Android meldet: jetzt klingeln. */
class WeckerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val kind = intent.getStringExtra(Scheduler.EXTRA_KIND) ?: "alarm"
        val id = intent.getIntExtra(Scheduler.EXTRA_ID, 0)
        if (kind == "alarm") {
            val a = WeckerStore.get(ctx, id) ?: return
            // «Nächstes auslassen» wurde damit verbraucht
            if (a.skipNext) WeckerStore.upsert(ctx, a.copy(skipNext = false))
            WeckerStore.setSnoozeUntil(ctx, id, 0)
        } else {
            WeckerStore.setTimer(ctx, 0, 0, 0)
        }
        RingService.start(ctx, id, kind)
    }
}

/** Nach Neustart, App-Update oder Zeitumstellung neu planen. */
class WeckerBootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.scheduleAll(ctx)
        val end = WeckerStore.timerEnd(ctx)
        if (end > System.currentTimeMillis()) Scheduler.startTimer(ctx, end - System.currentTimeMillis(), WeckerStore.timerTotal(ctx))
    }
}
