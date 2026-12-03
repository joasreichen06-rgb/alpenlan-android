package ch.alpenlan.kalender.wecker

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
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Fallblatt-Uhr. Die Ziffern sind TextClocks – das System zählt selbst weiter,
 * die App wird dafür nie geweckt. Neu gezeichnet wird nur, wenn sich ein Wecker ändert.
 */
class WeckerWidget : AppWidgetProvider() {
    companion object {
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, WeckerWidget::class.java))
            ids.forEach { update(ctx, mgr, it) }
        }

        private fun update(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val v = RemoteViews(ctx.packageName, R.layout.wecker_widget)
            val next = runCatching { Scheduler.nextAlarm(ctx) }.getOrNull()
            v.setTextViewText(R.id.w_next, next?.let { (_, at) ->
                val day = when (at.toLocalDate()) {
                    LocalDate.now() -> ""
                    LocalDate.now().plusDays(1) -> "morgen "
                    else -> at.format(DateTimeFormatter.ofPattern("EE ", Locale.GERMAN))
                }
                "⏰ $day${at.format(DateTimeFormatter.ofPattern("HH:mm"))}"
            } ?: "")

            // Ziffergrösse an die Widgethöhe anpassen
            val opts = mgr.getAppWidgetOptions(id)
            val h = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110).coerceAtLeast(80)
            val w = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250).coerceAtLeast(160)
            val digit = minOf((h - 56) * 0.78f, (w - 70) / 2 * 0.5f).coerceIn(28f, 120f)
            v.setTextViewTextSize(R.id.w_hh, TypedValue.COMPLEX_UNIT_DIP, digit)
            v.setTextViewTextSize(R.id.w_mm, TypedValue.COMPLEX_UNIT_DIP, digit)

            val open = PendingIntent.getActivity(ctx, 77, Intent(ctx, WeckerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            v.setOnClickPendingIntent(R.id.w_root, open)
            mgr.updateAppWidget(id, v)
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = ids.forEach { update(ctx, mgr, it) }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle) = update(ctx, mgr, id)
}
