package ch.alpenlan.kalender.wecker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Aufgabe, die gelöst werden muss, bevor der Wecker verstummt. */
enum class Challenge(val label: String) { NONE("Keine"), MATH("Rechnen"), SCAN("Code scannen"), SHAKE("Schütteln"), TYPE("Abtippen") }

data class Alarm(
    val id: Int,
    val hour: Int = 7,
    val minute: Int = 0,
    /** Bit 0 = Montag … Bit 6 = Sonntag; 0 = einmalig */
    val days: Int = 0b0011111,
    val enabled: Boolean = true,
    val label: String = "",
    val challenge: Challenge = Challenge.NONE,
    val mathCount: Int = 3,
    val mathLevel: Int = 1,          // 0 leicht, 1 mittel, 2 schwer
    val scanCode: String = "",
    val scanName: String = "",
    val shakeCount: Int = 30,
    val snoozeMin: Int = 9,
    val maxSnooze: Int = 3,          // 0 = kein Schlummern
    val vibrate: Boolean = true,
    val gentle: Boolean = true,      // sanft lauter werden
    val ringtone: String = "",       // leer = Standard-Weckton
    val skipNext: Boolean = false,   // nächstes Klingeln auslassen (nur bei Wiederholung)
) {
    val timeText get() = "%02d:%02d".format(hour, minute)

    fun daysText(): String = when (days) {
        0 -> "Einmalig"
        0b1111111 -> "Täglich"
        0b0011111 -> "Mo – Fr"
        0b1100000 -> "Sa, So"
        else -> DAY_SHORT.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(" ")
    }

    /** Nächster Zeitpunkt, an dem dieser Wecker klingelt (oder null, wenn aus). */
    fun next(now: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? {
        if (!enabled) return null
        val t = LocalTime.of(hour, minute)
        var skipped = !skipNext
        for (add in 0..14) {
            val d: LocalDate = now.toLocalDate().plusDays(add.toLong())
            val at = ZonedDateTime.of(LocalDateTime.of(d, t), now.zone)
            if (!at.isAfter(now)) continue
            if (days == 0) return at
            if (days and (1 shl (d.dayOfWeek.value - 1)) != 0) {
                if (!skipped) { skipped = true; continue }
                return at
            }
        }
        return null
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("hour", hour).put("minute", minute).put("days", days).put("enabled", enabled)
        .put("label", label).put("challenge", challenge.name).put("mathCount", mathCount).put("mathLevel", mathLevel)
        .put("scanCode", scanCode).put("scanName", scanName).put("shakeCount", shakeCount)
        .put("snoozeMin", snoozeMin).put("maxSnooze", maxSnooze).put("vibrate", vibrate).put("gentle", gentle)
        .put("ringtone", ringtone).put("skipNext", skipNext)

    companion object {
        val DAY_SHORT = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

        fun fromJson(j: JSONObject) = Alarm(
            id = j.getInt("id"), hour = j.optInt("hour", 7), minute = j.optInt("minute"), days = j.optInt("days"),
            enabled = j.optBoolean("enabled", true), label = j.optString("label"),
            challenge = runCatching { Challenge.valueOf(j.optString("challenge")) }.getOrDefault(Challenge.NONE),
            mathCount = j.optInt("mathCount", 3), mathLevel = j.optInt("mathLevel", 1),
            scanCode = j.optString("scanCode"), scanName = j.optString("scanName"), shakeCount = j.optInt("shakeCount", 30),
            snoozeMin = j.optInt("snoozeMin", 9), maxSnooze = j.optInt("maxSnooze", 3), vibrate = j.optBoolean("vibrate", true),
            gentle = j.optBoolean("gentle", true), ringtone = j.optString("ringtone"), skipNext = j.optBoolean("skipNext"),
        )
    }
}

/** Alles, was der Wecker speichert: kleine Datenmengen, darum einfach in SharedPreferences (auch aus Empfängern lesbar). */
object WeckerStore {
    private const val P = "alpenlan_wecker"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(P, Context.MODE_PRIVATE)

    fun alarms(ctx: Context): List<Alarm> = runCatching {
        val a = JSONArray(prefs(ctx).getString("alarms", "[]"))
        (0 until a.length()).map { Alarm.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList()).sortedWith(compareBy({ it.hour }, { it.minute }))

    fun save(ctx: Context, list: List<Alarm>) {
        val a = JSONArray(); list.forEach { a.put(it.toJson()) }
        prefs(ctx).edit().putString("alarms", a.toString()).apply()
    }

    fun get(ctx: Context, id: Int) = alarms(ctx).firstOrNull { it.id == id }
    fun upsert(ctx: Context, al: Alarm) = save(ctx, alarms(ctx).filter { it.id != al.id } + al)
    fun delete(ctx: Context, id: Int) = save(ctx, alarms(ctx).filter { it.id != id })
    fun newId(ctx: Context) = (alarms(ctx).maxOfOrNull { it.id } ?: 0) + 1

    // Schlummern: wie oft schon geschlummert (pro Klingeln)
    fun snoozes(ctx: Context, id: Int) = prefs(ctx).getInt("snz_$id", 0)
    fun setSnoozes(ctx: Context, id: Int, n: Int) = prefs(ctx).edit().putInt("snz_$id", n).apply()
    fun snoozeUntil(ctx: Context, id: Int) = prefs(ctx).getLong("snzAt_$id", 0L)
    fun setSnoozeUntil(ctx: Context, id: Int, t: Long) = prefs(ctx).edit().putLong("snzAt_$id", t).apply()

    // Timer: Ende als Zeitpunkt, damit nichts im Hintergrund zählen muss
    fun timerEnd(ctx: Context) = prefs(ctx).getLong("timerEnd", 0L)
    fun timerTotal(ctx: Context) = prefs(ctx).getLong("timerTotal", 0L)
    fun timerPausedLeft(ctx: Context) = prefs(ctx).getLong("timerPaused", 0L)
    fun setTimer(ctx: Context, end: Long, total: Long, pausedLeft: Long = 0L) =
        prefs(ctx).edit().putLong("timerEnd", end).putLong("timerTotal", total).putLong("timerPaused", pausedLeft).apply()

    // Stoppuhr: Startzeit + bereits gelaufene Zeit, Runden
    fun swStart(ctx: Context) = prefs(ctx).getLong("swStart", 0L)
    fun swAcc(ctx: Context) = prefs(ctx).getLong("swAcc", 0L)
    fun swLaps(ctx: Context): List<Long> = prefs(ctx).getString("swLaps", "")!!.split(',').mapNotNull { it.toLongOrNull() }
    fun setSw(ctx: Context, start: Long, acc: Long, laps: List<Long>) =
        prefs(ctx).edit().putLong("swStart", start).putLong("swAcc", acc).putString("swLaps", laps.joinToString(",")).apply()

    // Weltuhren
    fun zones(ctx: Context): List<String> = prefs(ctx).getString("zones", "Europe/London,America/New_York,Asia/Tokyo")!!
        .split(',').filter { it.isNotBlank() && runCatching { ZoneId.of(it) }.isSuccess }
    fun setZones(ctx: Context, z: List<String>) = prefs(ctx).edit().putString("zones", z.joinToString(",")).apply()

    fun dayOfWeekBit(d: DayOfWeek) = 1 shl (d.value - 1)
}
