package ch.alpenlan.kalender.keyboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import ch.alpenlan.kalender.R

/**
 * Alpenlan Tastatur. Läuft nur, wenn sie offen ist; kein Netz, alles Gelernte bleibt lokal.
 */
class AlpenlanIme : InputMethodService(), KeysListener, ToolbarListener, EditHost {

    private lateinit var prefs: KbPrefs
    private lateinit var keys: KeysView
    private lateinit var toolbar: ToolbarView
    private lateinit var frame: FrameLayout
    private var panel: View? = null

    private enum class Mode { LETTERS, SYM1, SYM2, NUM, PHONE }
    private var mode = Mode.LETTERS
    private var layout = Layouts.all[0]

    // Eingabefeld
    private var noLearn = false          // Passwort o. ä.: nichts lernen, keine Vorschläge
    private var predict = true
    private var capsAllowed = true
    private var fieldKind = 0            // 1 = E-Mail, 2 = Adresse

    private val word = StringBuilder()   // aktuelles Wort (unterstrichen im Feld)
    private var lastShiftTap = 0L
    private var lastSpaceAt = 0L
    private var autoSpace = false        // Leerzeichen kam automatisch nach einem Vorschlag
    private var undo: Pair<String, String>? = null // (getippt, ersetzt durch) für Rückgängig per Löschtaste

    private var vibrator: Vibrator? = null
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClip() }

    override fun onCreate() {
        super.onCreate()
        prefs = KbPrefs(this)
        vibrator = if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        runCatching { getSystemService(ClipboardManager::class.java).addPrimaryClipChangedListener(clipListener) }
    }

    override fun onDestroy() {
        runCatching { getSystemService(ClipboardManager::class.java).removePrimaryClipChangedListener(clipListener) }
        super.onDestroy()
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onCreateInputView(): View {
        keys = KeysView(this, this)
        toolbar = ToolbarView(this, this)
        frame = FrameLayout(this)
        frame.addView(keys, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(KbColors.ground)
            addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // unter der Navigationsleiste nichts verdecken
            setOnApplyWindowInsetsListener { v, ins ->
                val b = if (Build.VERSION.SDK_INT >= 30) ins.getInsets(WindowInsets.Type.navigationBars()).bottom else @Suppress("DEPRECATION") ins.systemWindowInsetBottom
                v.setPadding(0, 0, 0, b); ins
            }
        }
        return root
    }

    // ------------------------------------------------------------------ Feld beginnt

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        closePanel()
        word.clear(); undo = null; autoSpace = false
        keys.scale = prefs.height / 100f
        keys.showHints = prefs.hints
        keys.preview = prefs.preview
        layout = Layouts.byId(prefs.current)

        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val pw = cls == InputType.TYPE_CLASS_TEXT && variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        ) || (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        noLearn = pw || (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        fieldKind = when {
            cls == InputType.TYPE_CLASS_TEXT && variation in setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) -> 1
            cls == InputType.TYPE_CLASS_TEXT && variation == InputType.TYPE_TEXT_VARIATION_URI -> 2
            else -> 0
        }
        predict = prefs.suggestions && !pw && fieldKind == 0 && cls == InputType.TYPE_CLASS_TEXT &&
            (info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0 && variation != InputType.TYPE_TEXT_VARIATION_FILTER
        capsAllowed = prefs.autoCaps && !pw && fieldKind == 0 && cls == InputType.TYPE_CLASS_TEXT
        mode = when (cls) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> Mode.NUM
            InputType.TYPE_CLASS_PHONE -> Mode.PHONE
            else -> Mode.LETTERS
        }
        keys.enterIcon = enterIconFor(info)
        if (predict) Dict.get(this, layout.lang, layout.swiss) // vorladen
        applyRows()
        keys.shift = Shift.OFF
        updateCaps()
        updateSuggestions()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        word.clear()
        closePanel()
        super.onFinishInputView(finishingInput)
    }

    private fun enterIconFor(info: EditorInfo): Int {
        if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return R.drawable.kb_enter
        if ((info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) return R.drawable.kb_enter
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> R.drawable.kb_search
            EditorInfo.IME_ACTION_SEND -> R.drawable.kb_send
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.kb_next
            EditorInfo.IME_ACTION_DONE -> R.drawable.kb_done
            else -> R.drawable.kb_enter
        }
    }

    private fun applyRows() {
        val rows = when (mode) {
            Mode.LETTERS -> Layouts.letters(layout, prefs.numberRow).let { adaptBottom(it) }
            Mode.SYM1 -> Layouts.symbols(0, layout.swiss)
            Mode.SYM2 -> Layouts.symbols(1, layout.swiss)
            Mode.NUM -> Layouts.numpad(false)
            Mode.PHONE -> Layouts.numpad(true)
        }
        keys.spaceLabel = if (mode == Mode.LETTERS && prefs.layouts.size > 1) layout.name else ""
        keys.setRows(rows, mode == Mode.LETTERS && prefs.numberRow)
    }

    /** E-Mail- und Adressfelder: @ bzw. / statt Komma */
    private fun adaptBottom(rows: List<List<Key>>): List<List<Key>> {
        if (fieldKind == 0) return rows
        val last = rows.last().map { k ->
            if (k.label == ",") Key(if (fieldKind == 1) "@" else "/", more = listOf(",", "-", "_")) else k
        }
        return rows.dropLast(1) + listOf(last)
    }

    // ------------------------------------------------------------------ Tasten

    override fun onTouchFeedback() {
        val v = prefs.vibration
        if (v > 0) runCatching {
            val (ms, amp) = when (v) { 1 -> 8L to 70; 2 -> 14L to 140; else -> 20L to 230 }
            vibrator?.vibrate(VibrationEffect.createOneShot(ms, if (vibrator?.hasAmplitudeControl() == true) amp else VibrationEffect.DEFAULT_AMPLITUDE))
        }
        if (prefs.sound) runCatching { getSystemService(AudioManager::class.java).playSoundEffect(AudioManager.FX_KEY_CLICK, 0.4f) }
    }

    override fun onKey(k: Key, text: String) {
        val ic = currentInputConnection ?: return
        when (k.type) {
            KeyType.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                keys.shift = when (keys.shift) {
                    Shift.OFF -> Shift.ON
                    Shift.ON -> if (now - lastShiftTap < 400) Shift.LOCK else Shift.OFF
                    Shift.LOCK -> Shift.OFF
                }
                lastShiftTap = now
            }
            KeyType.SYM -> { mode = Mode.SYM1; applyRows() }
            KeyType.SYM_PAGE -> { mode = if (mode == Mode.SYM1) Mode.SYM2 else Mode.SYM1; applyRows() }
            KeyType.ABC -> { mode = Mode.LETTERS; applyRows(); updateCaps() }
            KeyType.LANG -> nextLayout()
            KeyType.ENTER -> {
                finishWord(ic, autocorrect = false)
                val info = currentInputEditorInfo
                val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
                val multi = ((info?.inputType ?: 0) and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                val noAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
                if (!multi && !noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) ic.performEditorAction(action)
                else ic.commitText("\n", 1)
                autoSpace = false; undo = null
                updateCaps()
            }
            KeyType.SPACE -> space(ic)
            KeyType.DEL -> {}
            KeyType.CHAR -> typeChar(ic, text)
        }
        updateSuggestions()
    }

    private fun isWordChar(s: String) = s.length == 1 && (s[0].isLetterOrDigit() || (s[0] == '\'' && word.isNotEmpty()) || s[0] == '’')

    private fun typeChar(ic: android.view.inputmethod.InputConnection, s: String) {
        undo = null
        if (predict && isWordChar(s)) {
            word.append(s)
            ic.setComposingText(word, 1)
        } else {
            val punct = s.length == 1 && s[0] in ".,!?:;)"
            finishWord(ic, autocorrect = punct && prefs.autocorrect)
            // "Wort ." → "Wort." wenn das Leerzeichen automatisch kam
            if (punct && autoSpace) {
                val before = ic.getTextBeforeCursor(1, 0)?.toString()
                if (before == " ") ic.deleteSurroundingText(1, 0)
            }
            ic.commitText(s, 1)
            if (punct && autoSpace && s[0] != ')') ic.commitText(" ", 1)
        }
        autoSpace = false
        if (keys.shift == Shift.ON) keys.shift = Shift.OFF
        // nach einem Symbol (z. B. Apostroph) zurück zu den Buchstaben – wie Samsung bei ' und Leerzeichen
        if (!predict || !isWordChar(s)) updateCaps()
    }

    private fun space(ic: android.view.inputmethod.InputConnection) {
        val now = SystemClock.uptimeMillis()
        val hadWord = word.isNotEmpty()
        val corrected = finishWord(ic, autocorrect = prefs.autocorrect)
        if (!hadWord && prefs.doubleSpace && now - lastSpaceAt < 600) {
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            if (before.length == 2 && before[1] == ' ' && (before[0].isLetterOrDigit() || before[0] in ")\"'")) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                lastSpaceAt = 0; autoSpace = false
                updateCaps(); return
            }
        }
        ic.commitText(" ", 1)
        if (corrected != null) undo = corrected.first to (corrected.second + " ")
        lastSpaceAt = now
        autoSpace = false
        if (mode == Mode.SYM1 || mode == Mode.SYM2) { mode = Mode.LETTERS; applyRows() }
        updateCaps()
    }

    /** Wort abschliessen; gibt (getippt, ersetzt) zurück, wenn korrigiert wurde. */
    private fun finishWord(ic: android.view.inputmethod.InputConnection, autocorrect: Boolean): Pair<String, String>? {
        if (word.isEmpty()) return null
        val typed = word.toString()
        var out = typed
        if (autocorrect && predict) {
            val d = Dict.get(this, layout.lang, layout.swiss)
            d?.correct(typed, prefs.known())?.let { out = matchCase(typed, it) }
        }
        if (out != typed) ic.commitText(out, 1) else ic.finishComposingText()
        if (!noLearn && predict) {
            val d = Dict.get(this, layout.lang, layout.swiss)
            if (out == typed && d != null && !d.contains(typed)) prefs.learn(typed)
        }
        word.clear()
        return if (out != typed) typed to out else null
    }

    private fun matchCase(typed: String, w: String) = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> w.uppercase()
        typed.first().isUpperCase() -> w.replaceFirstChar { it.uppercase() }
        else -> w
    }

    override fun onDelete(word: Boolean) {
        val ic = currentInputConnection ?: return
        autoSpace = false
        // gerade autokorrigiert? Löschtaste stellt das Getippte wieder her
        undo?.let { (typed, replaced) ->
            val before = ic.getTextBeforeCursor(replaced.length, 0)?.toString()
            undo = null
            if (before == replaced) {
                ic.deleteSurroundingText(replaced.length, 0)
                ic.commitText(typed, 1)
                if (!noLearn) prefs.learn(typed, force = true)
                updateSuggestions(); return
            }
        }
        if (this.word.isNotEmpty()) {
            if (word) this.word.clear() else this.word.deleteCharAt(this.word.length - 1).also {
                // Surrogatpaare nicht halbieren
                if (this.word.isNotEmpty() && Character.isHighSurrogate(this.word.last())) this.word.deleteCharAt(this.word.length - 1)
            }
            if (this.word.isEmpty()) ic.commitText("", 1) else ic.setComposingText(this.word, 1)
        } else {
            val sel = ic.getSelectedText(0)
            when {
                !sel.isNullOrEmpty() -> ic.commitText("", 1)
                word -> {
                    val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
                    var i = before.length
                    while (i > 0 && before[i - 1].isWhitespace()) i--
                    while (i > 0 && !before[i - 1].isWhitespace()) i--
                    val n = (before.length - i).coerceAtLeast(1)
                    ic.deleteSurroundingText(n, 0)
                }
                else -> ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)).also {
                    ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                }
            }
            updateCaps()
        }
        updateSuggestions()
    }

    override fun onCursor(steps: Int) {
        val ic = currentInputConnection ?: return
        if (word.isNotEmpty()) { ic.finishComposingText(); word.clear(); updateSuggestions() }
        val code = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(steps)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    private fun updateCaps() {
        if (!::keys.isInitialized || keys.shift == Shift.LOCK) return
        if (mode != Mode.LETTERS || !capsAllowed) { if (keys.shift == Shift.ON && !capsAllowed) keys.shift = Shift.OFF; return }
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val flags = (info?.inputType ?: 0) and (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        val caps = if (flags != 0) ic.getCursorCapsMode(info!!.inputType) != 0
        else {
            val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
            TextUtils.getCapsMode(before, before.length, TextUtils.CAP_MODE_SENTENCES) != 0
        }
        keys.shift = if (caps) Shift.ON else Shift.OFF
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // Cursor woanders hingetippt: angefangenes Wort abschliessen
        if (word.isNotEmpty() && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            currentInputConnection?.finishComposingText()
            word.clear(); undo = null
            updateSuggestions()
        }
        if (word.isEmpty() && newSelStart == newSelEnd) updateCaps()
    }

    // ------------------------------------------------------------------ Vorschläge

    private fun updateSuggestions() {
        if (!::toolbar.isInitialized) return
        if (!predict || word.isEmpty()) { toolbar.suggestions = emptyList(); toolbar.autoIndex = -1; return }
        val typed = word.toString()
        val d = Dict.get(this, layout.lang, layout.swiss)
        if (d == null) { toolbar.suggestions = listOf("", typed, ""); toolbar.autoIndex = -1; return }
        val known = prefs.known()
        val corr = if (prefs.autocorrect) d.correct(typed, known)?.let { matchCase(typed, it) } else null
        val comp = d.complete(typed, known, 4).map { matchCase(typed, it) }.filter { !it.equals(typed, ignoreCase = false) }
        val center = corr ?: comp.firstOrNull() ?: typed
        val others = comp.filter { it != center }
        val right = others.firstOrNull() ?: ""
        val left = if (center != typed) typed else others.getOrNull(1) ?: ""
        toolbar.suggestions = listOf(left, center, right)
        toolbar.autoIndex = if (corr != null) 1 else -1
    }

    override fun onSuggestion(word: String, index: Int) {
        val ic = currentInputConnection ?: return
        if (word.isEmpty()) return
        val typed = this.word.toString()
        ic.commitText(word, 1)
        if (!noLearn && word == typed) prefs.learn(word, force = true)
        this.word.clear()
        ic.commitText(" ", 1)
        autoSpace = true; undo = null
        if (keys.shift == Shift.ON) keys.shift = Shift.OFF
        updateCaps(); updateSuggestions()
    }

    override fun onSuggestionLong(word: String) {
        if (prefs.userWords().containsKey(word)) { prefs.forget(word); updateSuggestions() }
    }

    // ------------------------------------------------------------------ Layouts

    private fun nextLayout() {
        val list = prefs.layouts
        if (list.size < 2) { onLangLongPress(); return }
        currentInputConnection?.let { finishWord(it, false) }
        val next = list[(list.indexOf(layout.id) + 1) % list.size]
        setLayout(next)
    }

    private fun setLayout(id: String) {
        prefs.current = id
        layout = Layouts.byId(id)
        if (predict) Dict.get(this, layout.lang, layout.swiss)
        if (mode != Mode.NUM && mode != Mode.PHONE) mode = Mode.LETTERS
        applyRows(); updateCaps(); updateSuggestions()
    }

    override fun onLangLongPress() {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; val p = dp(8); setPadding(p, p, p, p) }
        val font = ResourcesCompat.getFont(this, R.font.inter_medium)
        fun item(t: String, on: Boolean, click: () -> Unit) = TextView(this).apply {
            text = t; textSize = 16f; typeface = font; gravity = Gravity.CENTER_VERTICAL
            setTextColor(if (on) KbColors.blue else KbColors.fg)
            val p = dp(14); setPadding(p, 0, p, 0)
            background = android.graphics.drawable.GradientDrawable().apply { setColor(if (on) 0x1A4DA3FF else KbColors.key); cornerRadius = dp(12).toFloat() }
            setOnClickListener { click() }
        }
        val lp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(6) } }
        prefs.layouts.forEach { id ->
            val l = Layouts.byId(id)
            list.addView(item(l.name, id == layout.id) { closePanel(); setLayout(id) }, lp())
        }
        list.addView(item("Layouts verwalten …", false) { closePanel(); openSettings() }, lp())
        list.addView(item("Andere Tastatur wählen …", false) {
            closePanel(); getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }, lp())
        openPanel(ScrollView(this).apply { setBackgroundColor(KbColors.ground); addView(list) }, "Layout")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ Leiste und Fenster

    override fun onLogo() = openSettings()

    private fun openSettings() {
        runCatching { startActivity(Intent(this, TastaturActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun onTool(t: Tool) {
        when (t) {
            Tool.EMOJI -> openPanel(EmojiPanel(this, prefs, onEmoji = { e ->
                currentInputConnection?.let { ic -> finishWord(ic, false); ic.commitText(e, 1) }
            }, onDelete = { onDelete(false) }), "Emoji")
            Tool.CLIPBOARD -> { captureClip(); openPanel(ClipPanel(this, prefs) { s -> currentInputConnection?.commitText(s, 1) }, "Zwischenablage") }
            Tool.EDIT -> openPanel(EditPanel(this, this), "Text bearbeiten")
            Tool.HIDE -> requestHideSelf(0)
            Tool.BACK -> closePanel()
        }
    }

    private fun openPanel(v: View, title: String) {
        closePanel()
        currentInputConnection?.let { finishWord(it, false) }
        toolbar.suggestions = emptyList()
        panel = v
        frame.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, keys.height.coerceAtLeast(dp(220))))
        keys.visibility = View.INVISIBLE
        toolbar.panelTitle = title
    }

    private fun closePanel() {
        panel?.let { frame.removeView(it) }
        panel = null
        if (::keys.isInitialized) keys.visibility = View.VISIBLE
        if (::toolbar.isInitialized) toolbar.panelTitle = null
    }

    override fun key(code: Int, shift: Boolean) {
        val ic = currentInputConnection ?: return
        val meta = if (shift) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
        val t = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        ic.sendKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    override fun menu(id: Int) { currentInputConnection?.performContextMenuAction(id) }

    // ------------------------------------------------------------------ Zwischenablage

    private fun captureClip() {
        runCatching {
            val cm = getSystemService(ClipboardManager::class.java)
            val clip = cm.primaryClip ?: return
            val desc = clip.description
            val sensitive = desc?.extras?.getBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE") == true
            if (sensitive || noLearn) return
            val t = clip.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
            if (t.isEmpty() || t.length > 5000) return
            prefs.clips = listOf(t) + prefs.clips.filter { it != t }
        }
    }
}
