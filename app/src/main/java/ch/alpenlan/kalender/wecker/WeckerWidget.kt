package ch.alpenlan.kalender.wecker

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.widget.RemoteViews
import ch.alpenlan.kalender.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Fallblatt-Uhr mit Umklapp-Animation.
 * Weitergezählt wird mit einem Wecker, der das Handy NICHT aufweckt: bei dunklem Bildschirm
 * passiert nichts, beim Einschalten klappt die Uhr sofort auf die richtige Zeit.
 */
class WeckerWidget : AppWidgetProvider() {
    companion object {
        private const val TICK = "ch.alpenlan.wecker.WIDGET_TICK"
        private val flippers = intArrayOf(R.id.w_d0, R.id.w_d1, R.id.w_d2, R.id.w_d3)
        private val faces = arrayOf(intArrayOf(R.id.w_d0a, R.id.w_d0b), intArrayOf(R.id.w_d1a, R.id.w_d1b), intArrayOf(R.id.w_d2a, R.id.w_d2b), intArrayOf(R.id.w_d3a, R.id.w_d3b))

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("alpenlan_wecker_widget", Context.MODE_PRIVATE)
        private fun ids(ctx: Context) = AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, WeckerWidget::class.java))
        private fun digits(t: LocalTime = LocalTime.now()) = "%02d%02d".format(t.hour, t.minute)

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            ids(ctx).forEach { full(ctx, mgr, it) }
            scheduleTick(ctx)
        }

        /** Alles neu aufbauen (ohne Animation). */
        private fun full(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val v = RemoteViews(ctx.packageName, R.layout.wecker_widget)
            val p = prefs(ctx)
            val d = digits()
            val side = p.getString("side_$id", "0000")!!
            for (i in 0..3) {
                val s = side[i] - '0'
                faces[i].forEach { v.setTextViewText(it, d[i].toString()) }
                v.setDisplayedChild(flippers[i], s)
            }
            p.edit().putString("dig_$id", d).apply()

            v.setTextViewText(R.id.w_next, nextText(ctx))
            val opts = mgr.getAppWidgetOptions(id)
            val h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 130).coerceAtLeast(90)
            val w = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250).coerceAtLeast(160)
            val tileH = h - 18 - 28
            val tileW = (w - 20 - 17 - 16) / 4f
            val size = minOf(tileH * 0.82f, tileW * 1.3f).coerceIn(30f, 160f)
            faces.forEach { f -> f.forEach { v.setTextViewTextSize(it, TypedValue.COMPLEX_UNIT_DIP, size) } }

            val open = PendingIntent.getActivity(ctx, 77, Intent(ctx, WeckerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, open)
            mgr.updateAppWidget(id, v)
        }

        private fun nextText(ctx: Context): String = runCatching { Scheduler.nextAlarm(ctx) }.getOrNull()?.let { (_, at) ->
            val day = when (at.toLocalDate()) {
                LocalDate.now() -> ""
                LocalDate.now().plusDays(1) -> "morgen "
                else -> at.format(DateTimeFormatter.ofPattern("EE ", Locale.GERMAN))
            }
            "⏰ $day${at.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        } ?: ""

        /** Nur die geänderten Ziffern umklappen. */
        private fun tick(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val p = prefs(ctx)
            val d = digits()
            ids(ctx).forEach { id ->
                val old = p.getString("dig_$id", null)
                if (old == null || old.length != 4) { full(ctx, mgr, id); return@forEach }
                if (old == d) return@forEach
                val side = p.getString("side_$id", "0000")!!.toCharArray()
                val v = RemoteViews(ctx.packageName, R.layout.wecker_widget)
                for (i in 0..3) if (old[i] != d[i]) {
                    val next = 1 - (side[i] - '0')
                    v.setTextViewText(faces[i][next], d[i].toString())
                    v.setDisplayedChild(flippers[i], next)
                    side[i] = ('0' + next)
                }
                // beim Stundenwechsel auch den nächsten Wecker auffrischen
                if (old.substring(0, 2) != d.substring(0, 2)) v.setTextViewText(R.id.w_next, nextText(ctx))
                mgr.partiallyUpdateAppWidget(id, v)
                p.edit().putString("dig_$id", d).putString("side_$id", String(side)).apply()
            }
            scheduleTick(ctx)
        }

        private fun tickPi(ctx: Context) = PendingIntent.getBroadcast(ctx, 9_998, Intent(ctx, WeckerWidget::class.java).setAction(TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun scheduleTick(ctx: Context) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            if (ids(ctx).isEmpty()) { am.cancel(tickPi(ctx)); return }
            val now = System.currentTimeMillis()
            val at = now - now % 60_000 + 60_000
            // RTC (nicht _WAKEUP): weckt das Handy nie
            runCatching { am.setExact(AlarmManager.RTC, at, tickPi(ctx)) }.onFailure { am.set(AlarmManager.RTC, at, tickPi(ctx)) }
        }
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == TICK) tick(ctx) else super.onReceive(ctx, intent)
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) { ids.forEach { full(ctx, mgr, it) }; scheduleTick(ctx) }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle) = full(ctx, mgr, id)

    override fun onDeleted(ctx: Context, ids: IntArray) {
        val e = prefs(ctx).edit(); ids.forEach { e.remove("dig_$it").remove("side_$it") }; e.apply()
    }

    override fun onDisabled(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java).cancel(tickPi(ctx))
    }
}
