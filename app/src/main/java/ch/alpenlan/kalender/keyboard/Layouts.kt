package ch.alpenlan.kalender.keyboard

/** Was eine Taste tut. */
enum class KeyType { CHAR, SHIFT, DEL, SYM, SYM_PAGE, LANG, ENTER, SPACE, ABC }

data class Key(
    val label: String,
    val type: KeyType = KeyType.CHAR,
    /** Zeichen bei langem Druck (klein oben rechts) */
    val hint: String? = null,
    /** weitere Zeichen im Langdruck-Fenster */
    val more: List<String> = emptyList(),
    val width: Float = 1f,
) {
    val func: Boolean get() = type != KeyType.CHAR && type != KeyType.SPACE
}

data class KbLayout(val id: String, val name: String, val short: String, val lang: String, val rows: List<String>, val swiss: Boolean = false)

object Layouts {
    val all = listOf(
        KbLayout("ch_de", "Schweiz Deutsch", "CH", "de", listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), swiss = true),
        KbLayout("de", "Deutsch", "DE", "de", listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm")),
        KbLayout("ch_fr", "Schweiz Französisch", "CH-FR", "fr", listOf("qwertzuiopè", "asdfghjkléà", "yxcvbnm"), swiss = true),
        KbLayout("fr", "Français", "FR", "fr", listOf("azertyuiop", "qsdfghjklm", "wxcvbn'")),
        KbLayout("en", "English", "EN", "en", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")),
        KbLayout("it", "Italiano", "IT", "it", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all[0]

    /** Akzente und Varianten für den Langdruck, je nach Sprache sortiert. */
    private fun accents(lang: String, c: Char): List<String> {
        val base = when (c) {
            'a' -> "àáâäæãåā"
            'e' -> "éèêëēęė"
            'i' -> "îïíìī"
            'o' -> "öôóòœøõō"
            'u' -> "üùûúū"
            'c' -> "çćč"
            'n' -> "ñń"
            's' -> if (lang == "de") "ßśš" else "śšß"
            'y' -> "ÿý"
            'z' -> "žźż"
            'l' -> "ł"
            'g' -> "ğ"
            'd' -> "ð"
            't' -> "þ"
            else -> ""
        }
        val first = when (lang) {
            "fr" -> mapOf('e' to "éèêë", 'a' to "àâæ", 'u' to "ùûü", 'i' to "îï", 'o' to "ôœ", 'c' to "ç")
            "it" -> mapOf('e' to "èé", 'a' to "à", 'u' to "ù", 'i' to "ìí", 'o' to "òó")
            "de" -> mapOf('a' to "ä", 'o' to "ö", 'u' to "ü", 's' to "ß")
            else -> emptyMap()
        }[c].orEmpty()
        return (first + base).toList().distinct().map { it.toString() }
    }

    // Symbole auf den Buchstabentasten (wie Samsung), wenn die Zahlenreihe sichtbar ist
    private val symRow = listOf("%\\|=[]<>{}", "@#&*-+=()", "`\"':;!?")
    private val numRow = "1234567890"

    fun letters(l: KbLayout, numberRow: Boolean): List<List<Key>> {
        val rows = mutableListOf<List<Key>>()
        if (numberRow) rows += numRow.map { Key(it.toString(), more = numMore(it)) }
        l.rows.forEachIndexed { r, s ->
            val keys = s.mapIndexed { i, ch ->
                val hint = when {
                    !numberRow && r == 0 -> numRow.getOrNull(i)?.toString()
                    else -> (if (numberRow) symRow[r] else symRow.getOrElse(r) { "" }).getOrNull(i)?.toString()
                }
                val acc = accents(l.lang, ch)
                Key(ch.toString(), hint = hint, more = acc.filter { it != hint })
            }.toMutableList()
            if (r == l.rows.lastIndex) {
                rows += listOf(Key("⇧", KeyType.SHIFT, width = 1.5f)) + keys + Key("⌫", KeyType.DEL, width = 1.5f)
            } else rows += keys
        }
        rows += bottom(l)
        return rows
    }

    private fun numMore(c: Char) = when (c) {
        '1' -> listOf("¹", "½", "⅓", "¼"); '2' -> listOf("²", "⅔"); '3' -> listOf("³", "¾"); '0' -> listOf("°", "ⁿ", "∅")
        else -> emptyList()
    }

    private fun bottom(l: KbLayout) = listOf(
        Key("!#1", KeyType.SYM, width = 1.5f),
        Key("🌐", KeyType.LANG),
        Key(",", hint = "?", more = listOf("!", ";", ":", "…", "-")),
        Key(l.short, KeyType.SPACE, width = 4.4f),
        Key(".", hint = "!", more = listOf("?", "…", "@", "/", "&")),
        Key("↵", KeyType.ENTER, width = 1.5f),
    )

    fun symbols(page: Int, swiss: Boolean): List<List<Key>> {
        val cur = if (swiss) "CHF" else "€"
        fun l(s: String) = s.map { it.toString() }
        val rows: List<List<String>> = if (page == 0) listOf(
            l("1234567890"),
            l("+×÷=/_<>[]"),
            listOf("!", "@", "#", cur, "%", "^", "&", "*", "(", ")"),
            l("-'\":;,?"),
        ) else listOf(
            l("`~\\|{}€£¥$"),
            l("°•○●□■♤♡◇♧"),
            l("☆▪¤《》¡¿«»§"),
            l("‰¢©®™✓…"),
        )
        val out = mutableListOf<List<Key>>()
        rows.forEachIndexed { r, items ->
            val keys = items.map { Key(it, more = symMore(it)) }
            if (r == 3) out += listOf(Key(if (page == 0) "1/2" else "2/2", KeyType.SYM_PAGE, width = 1.5f)) + keys + Key("⌫", KeyType.DEL, width = 1.5f)
            else out += keys
        }
        out += listOf(
            Key("ABC", KeyType.ABC, width = 1.5f),
            Key("🌐", KeyType.LANG),
            Key(","),
            Key(" ", KeyType.SPACE, width = 4.4f),
            Key("."),
            Key("↵", KeyType.ENTER, width = 1.5f),
        )
        return out
    }

    private fun symMore(s: String) = when (s) {
        "-" -> listOf("–", "—", "·"); "'" -> listOf("‘", "’", "‚"); "\"" -> listOf("“", "”", "„", "«", "»")
        "€" -> listOf("$", "£", "¥", "CHF"); "CHF" -> listOf("€", "$", "£"); "?" -> listOf("¿"); "!" -> listOf("¡")
        "%" -> listOf("‰"); "=" -> listOf("≠", "≈", "≤", "≥"); "+" -> listOf("±"); "*" -> listOf("★", "†")
        else -> emptyList()
    }

    /** Zahlenfelder (PIN, Betrag) */
    fun numpad(phone: Boolean): List<List<Key>> = listOf(
        listOf(Key("1"), Key("2"), Key("3"), Key(if (phone) "+" else "-")),
        listOf(Key("4"), Key("5"), Key("6"), Key(if (phone) "*" else ",")),
        listOf(Key("7"), Key("8"), Key("9"), Key("⌫", KeyType.DEL)),
        listOf(Key(if (phone) "#" else "."), Key("0", more = if (phone) listOf("+") else emptyList()), Key(" ", KeyType.SPACE), Key("↵", KeyType.ENTER)),
    )
}
