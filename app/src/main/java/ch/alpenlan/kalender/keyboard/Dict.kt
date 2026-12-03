package ch.alpenlan.kalender.keyboard

import android.content.Context
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Wörterbuch pro Sprache: häufigste Wörter aus den Assets, dazu eigene gelernte Wörter.
 * Alles bleibt auf dem Handy.
 */
class Dict private constructor(private val words: Array<String>, private val keys: Array<String>, private val freq: IntArray) {

    companion object {
        private val cache = ConcurrentHashMap<String, Dict>()
        private val loading = ConcurrentHashMap.newKeySet<String>()

        /** Gibt das Wörterbuch zurück, sobald es geladen ist (lädt im Hintergrund). */
        fun get(ctx: Context, lang: String, swiss: Boolean): Dict? {
            val id = lang + if (swiss) "_ch" else ""
            cache[id]?.let { return it }
            if (loading.add(id)) thread(name = "kb-dict-$id", isDaemon = true) {
                runCatching { cache[id] = load(ctx.applicationContext, lang, swiss) }
                loading.remove(id)
            }
            return null
        }

        private fun load(ctx: Context, lang: String, swiss: Boolean): Dict {
            val rows = ArrayList<Pair<String, Int>>(26000)
            val seen = HashSet<String>()
            ctx.assets.open("kb/$lang.txt").bufferedReader().useLines { lines ->
                lines.forEach { l ->
                    val t = l.indexOf('\t'); if (t <= 0) return@forEach
                    var w = l.substring(0, t)
                    if (swiss) w = w.replace("ß", "ss")
                    if (seen.add(w)) rows += w to l.substring(t + 1).toInt()
                }
            }
            rows.sortBy { key(it.first) }
            return Dict(rows.map { it.first }.toTypedArray(), rows.map { key(it.first) }.toTypedArray(), rows.map { it.second }.toIntArray())
        }

        /** Vergleichsschlüssel: klein, ohne Akzente (é → e, ü → u) */
        fun key(w: String): String = Normalizer.normalize(w.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").replace("ß", "ss")
    }

    fun contains(w: String): Boolean {
        val k = key(w)
        var i = lower(k)
        while (i < keys.size && keys[i] == k) { if (words[i].equals(w, ignoreCase = true)) return true; i++ }
        return false
    }

    private fun lower(k: String): Int {
        var lo = 0; var hi = keys.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (keys[m] < k) lo = m + 1 else hi = m }
        return lo
    }

    /** Wörter, die mit dem Getippten beginnen – häufigste zuerst. */
    fun complete(prefix: String, user: Map<String, Int>, max: Int = 3): List<String> {
        val k = key(prefix)
        if (k.isEmpty()) return emptyList()
        val found = ArrayList<Pair<String, Int>>()
        var i = lower(k)
        while (i < keys.size && keys[i].startsWith(k)) { found += words[i] to freq[i]; i++ }
        user.forEach { (w, n) -> if (key(w).startsWith(k)) found += w to (200 + n * 10).coerceAtMost(260) }
        // gleiche Wörter mit Akzent oder Grossschreibung leicht bevorzugen, wenn sie genau passen
        return found.sortedByDescending { (w, f) -> f + (if (w.startsWith(prefix, ignoreCase = true)) 8 else 0) + (if (w.length == prefix.length) 4 else 0) }
            .map { it.first }.distinctBy { it.lowercase() }.take(max)
    }

    /** Ähnliches, häufiges Wort für Tippfehler (Abstand 1), oder null. */
    fun correct(w: String, user: Map<String, Int>): String? {
        if (w.length < 3 || contains(w) || user.containsKey(w) || user.containsKey(w.lowercase())) return null
        val k = key(w)
        var best: String? = null; var bestF = 150 // nur häufige Wörter ersetzen
        for (i in keys.indices) {
            val c = keys[i]
            if (abs(c.length - k.length) > 1 || c.isEmpty() || c[0] != k[0]) continue
            if (freq[i] > bestF && dist1(k, c)) { best = words[i]; bestF = freq[i] }
        }
        return best
    }

    /** Genau ein Tippfehler (ersetzt, fehlt, zu viel, vertauscht)? */
    private fun dist1(a: String, b: String): Boolean {
        if (a == b) return false
        if (a.length == b.length) {
            val d = a.indices.filter { a[it] != b[it] }
            return d.size == 1 || (d.size == 2 && d[1] == d[0] + 1 && a[d[0]] == b[d[1]] && a[d[1]] == b[d[0]])
        }
        val (s, l) = if (a.length < b.length) a to b else b to a
        var i = 0
        while (i < s.length && s[i] == l[i]) i++
        return s.substring(i) == l.substring(i + 1)
    }
}
