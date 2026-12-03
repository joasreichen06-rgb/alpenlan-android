package ch.alpenlan.kalender.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Einstellungen und Gelerntes der Tastatur (nur lokal). */
class KbPrefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("alpenlan_tastatur", Context.MODE_PRIVATE)

    var layouts: List<String>
        get() = p.getString("layouts", "ch_de,en")!!.split(',').filter { id -> Layouts.all.any { it.id == id } }.ifEmpty { listOf("ch_de") }
        set(v) = p.edit().putString("layouts", v.joinToString(",")).apply()
    var current: String
        get() = p.getString("current", layouts.first())!!.takeIf { it in layouts } ?: layouts.first()
        set(v) = p.edit().putString("current", v).apply()

    var numberRow: Boolean get() = p.getBoolean("numberRow", true); set(v) = p.edit().putBoolean("numberRow", v).apply()
    /** 0 aus, 1 leicht, 2 mittel, 3 stark */
    var vibration: Int get() = p.getInt("vibration", 1); set(v) = p.edit().putInt("vibration", v).apply()
    var sound: Boolean get() = p.getBoolean("sound", false); set(v) = p.edit().putBoolean("sound", v).apply()
    var preview: Boolean get() = p.getBoolean("preview", true); set(v) = p.edit().putBoolean("preview", v).apply()
    /** Höhe in Prozent (80–125) */
    var height: Int get() = p.getInt("height", 100); set(v) = p.edit().putInt("height", v).apply()
    var suggestions: Boolean get() = p.getBoolean("suggestions", true); set(v) = p.edit().putBoolean("suggestions", v).apply()
    var autocorrect: Boolean get() = p.getBoolean("autocorrect", true); set(v) = p.edit().putBoolean("autocorrect", v).apply()
    var autoCaps: Boolean get() = p.getBoolean("autoCaps", true); set(v) = p.edit().putBoolean("autoCaps", v).apply()
    var doubleSpace: Boolean get() = p.getBoolean("doubleSpace", true); set(v) = p.edit().putBoolean("doubleSpace", v).apply()
    var hints: Boolean get() = p.getBoolean("hints", true); set(v) = p.edit().putBoolean("hints", v).apply()

    // ---- gelernte Wörter
    fun userWords(): Map<String, Int> = runCatching {
        val j = JSONObject(p.getString("words", "{}")!!)
        j.keys().asSequence().associateWith { j.getInt(it) }
    }.getOrDefault(emptyMap())

    /** Wort zählen. Ab zweimal Tippen gilt es als bekannt. */
    fun learn(w: String, force: Boolean = false) {
        if (w.length < 2 || w.length > 30 || w.any { it.isDigit() }) return
        val j = runCatching { JSONObject(p.getString("words", "{}")!!) }.getOrDefault(JSONObject())
        j.put(w, (j.optInt(w, 0) + if (force) 3 else 1).coerceAtMost(50))
        // klein halten
        if (j.length() > 3000) j.keys().asSequence().toList().sortedBy { j.getInt(it) }.take(500).forEach { j.remove(it) }
        p.edit().putString("words", j.toString()).apply()
    }
    fun forget(w: String) {
        val j = runCatching { JSONObject(p.getString("words", "{}")!!) }.getOrDefault(JSONObject())
        j.remove(w); p.edit().putString("words", j.toString()).apply()
    }
    fun clearWords() = p.edit().remove("words").apply()
    fun learnedCount() = userWords().count { it.value >= 2 }
    /** nur Wörter, die oft genug vorkamen */
    fun known(): Map<String, Int> = userWords().filterValues { it >= 2 }

    // ---- Emoji zuletzt
    var recentEmoji: List<String>
        get() = p.getString("recentEmoji", "😀 👍 ❤️ 😂 🙏 🎉 😊 👌")!!.split(' ').filter { it.isNotBlank() }
        set(v) = p.edit().putString("recentEmoji", v.take(32).joinToString(" ")).apply()

    // ---- Zwischenablage
    var clips: List<String>
        get() = runCatching { JSONArray(p.getString("clips", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
        set(v) = p.edit().putString("clips", JSONArray(v.take(15)).toString()).apply()
}
