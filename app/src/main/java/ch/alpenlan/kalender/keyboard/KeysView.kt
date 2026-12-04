package ch.alpenlan.kalender.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import ch.alpenlan.kalender.R
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Farben der Alpenlan-Tastatur (Glas auf Nachtblau). */
object KbColors {
    const val ground = 0xFF070B12.toInt()
    const val groundTop = 0xFF0B1424.toInt()
    const val key = 0x17EEF2F7
    const val keyFunc = 0x29EEF2F7
    const val keyDown = 0x40EEF2F7
    const val rim = 0x14EEF2F7
    const val fg = 0xFFEEF2F7.toInt()
    const val fg2 = 0xFFC3CFDF.toInt()
    const val dim = 0xFF7F90A8.toInt()
    const val blue = 0xFF4DA3FF.toInt()
    const val btn = 0xFF2F86E6.toInt()
    const val btnDown = 0xFF4DA3FF.toInt()
    const val bubble = 0xFF1A2740.toInt()
}

interface KeysListener {
    fun onKey(k: Key, text: String)
    fun onDelete(word: Boolean)
    fun onCursor(steps: Int)
    fun onLangLongPress()
    fun onTouchFeedback()
}

enum class Shift { OFF, ON, LOCK }

@SuppressLint("ViewConstructor")
class KeysView(ctx: Context, private val l: KeysListener) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private val inter: Typeface = ResourcesCompat.getFont(ctx, R.font.inter_medium) ?: Typeface.DEFAULT
    private val interSemi: Typeface = ResourcesCompat.getFont(ctx, R.font.inter_semibold) ?: Typeface.DEFAULT_BOLD

    private var rows: List<List<Key>> = emptyList()
    private val rects = ArrayList<Pair<Key, RectF>>()
    var shift = Shift.OFF; set(v) { field = v; invalidate() }
    var enterIcon = R.drawable.kb_enter; set(v) { field = v; invalidate() }
    var spaceLabel = ""; set(v) { field = v; invalidate() }
    var showHints = true
    var preview = true
    var scale = 1f
    private var numberRowFirst = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = inter }
    private val hintP = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT; typeface = inter; color = KbColors.dim }
    private val icons = HashMap<Int, Drawable>()
    private fun icon(id: Int) = icons.getOrPut(id) { ContextCompat.getDrawable(context, id)!!.mutate() }

    fun setRows(r: List<List<Key>>, numberRow: Boolean) {
        rows = r; numberRowFirst = numberRow
        requestLayout(); layoutKeys(); invalidate()
    }

    private val keyH get() = 50f * d * scale
    private val numH get() = 40f * d * scale
    private val gapV get() = 8f * d * scale
    private val gapH = 5f * d
    private val padTop = 6f * d
    private val padBottom = 6f * d

    private fun rowH(i: Int) = if (numberRowFirst && i == 0) numH else keyH

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = padTop + padBottom + rows.indices.sumOf { rowH(it).toDouble() }.toFloat() + max(0, rows.size - 1) * gapV
        setMeasuredDimension(w, h.toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layoutKeys() }

    private fun layoutKeys() {
        rects.clear()
        if (width == 0 || rows.isEmpty()) return
        val side = 4f * d
        val full = width - 2 * side
        // Breite einer Buchstabentaste: längste reine Zeichenzeile bestimmt sie
        val maxChars = rows.filter { r -> r.all { it.type == KeyType.CHAR } }.maxOfOrNull { it.size } ?: 10
        val unit = full / maxChars
        var y = padTop
        rows.forEachIndexed { ri, row ->
            val h = rowH(ri)
            val flexible = row.any { it.width != 1f }
            val total = row.sumOf { it.width.toDouble() }.toFloat()
            val u = if (flexible) full / total else unit
            var x = side + if (flexible) 0f else (full - total * u) / 2
            row.forEach { k ->
                val w = k.width * u
                rects += k to RectF(x + gapH / 2, y, x + w - gapH / 2, y + h)
                x += w
            }
            y += h + gapV
        }
    }

    // ------------------------------------------------------------ Zeichnen

    override fun onDraw(c: Canvas) {
        paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), KbColors.groundTop, KbColors.ground, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        val r = 9f * d
        rects.forEach { (k, rc) ->
            val down = pointers.values.any { it.key === k && !it.cancelled }
            paint.style = Paint.Style.FILL
            paint.color = when {
                k.type == KeyType.ENTER -> if (down) KbColors.btnDown else KbColors.btn
                down -> KbColors.keyDown
                k.type == KeyType.SHIFT && shift != Shift.OFF -> KbColors.keyDown
                k.func -> KbColors.keyFunc
                else -> KbColors.key
            }
            c.drawRoundRect(rc, r, r, paint)
            if (k.type != KeyType.ENTER) {
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = KbColors.rim
                c.drawRoundRect(rc.left + 0.5f, rc.top + 0.5f, rc.right - 0.5f, rc.bottom - 0.5f, r, r, paint)
            }
            drawLabel(c, k, rc)
        }
    }

    private fun drawIcon(c: Canvas, id: Int, rc: RectF, size: Float, color: Int) {
        val dr = icon(id)
        dr.setTint(color)
        val s = (size * d).toInt()
        val cx = rc.centerX().toInt(); val cy = rc.centerY().toInt()
        dr.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
        dr.draw(c)
    }

    private fun drawLabel(c: Canvas, k: Key, rc: RectF) {
        when (k.type) {
            KeyType.SHIFT -> drawIcon(c, when (shift) { Shift.OFF -> R.drawable.kb_shift; Shift.ON -> R.drawable.kb_shift_on; Shift.LOCK -> R.drawable.kb_shift_lock }, rc, 24f,
                if (shift == Shift.LOCK) KbColors.blue else KbColors.fg)
            KeyType.DEL -> drawIcon(c, R.drawable.kb_backspace, rc, 24f, KbColors.fg)
            KeyType.LANG -> drawIcon(c, R.drawable.kb_globe, rc, 21f, KbColors.fg2)
            KeyType.ENTER -> drawIcon(c, enterIcon, rc, 24f, Color.WHITE)
            KeyType.SPACE -> if (spaceLabel.isNotEmpty() && k.label != " ") {
                text.typeface = inter; text.textSize = 12f * sp; text.color = KbColors.dim
                text.letterSpacing = 0.08f
                c.drawText(spaceLabel, rc.centerX(), rc.centerY() + text.textSize * 0.36f, text)
                text.letterSpacing = 0f
            }
            KeyType.SYM, KeyType.ABC, KeyType.SYM_PAGE -> {
                text.typeface = interSemi; text.textSize = 15f * sp; text.color = KbColors.fg
                c.drawText(k.label, rc.centerX(), rc.centerY() + text.textSize * 0.36f, text)
            }
            KeyType.CHAR -> {
                val lbl = shown(k)
                text.typeface = inter; text.color = KbColors.fg
                text.textSize = (if (lbl.length > 1) 16f else if (rc.height() < 45 * d) 18f else 22f) * sp * min(1f, scale + 0.1f)
                c.drawText(lbl, rc.centerX(), rc.centerY() + text.textSize * 0.36f, text)
                if (showHints && k.hint != null) {
                    hintP.textSize = 10f * sp
                    c.drawText(k.hint, rc.right - 4.5f * d, rc.top + 12.5f * d, hintP)
                }
            }
        }
    }

    fun shown(k: Key): String = if (shift != Shift.OFF && k.type == KeyType.CHAR) k.label.uppercase().let { if (k.label == "ß") "ẞ" else it } else k.label

    // ------------------------------------------------------------ Berühren

    private class Ptr(val key: Key, val x0: Float, val y0: Float) {
        var cancelled = false
        var popup: List<String>? = null
        var sel = 0
        var cursor = false
        var cursorX = 0f
        var repeating = false
    }
    private val pointers = HashMap<Int, Ptr>()
    private val h = Handler(Looper.getMainLooper())

    private fun keyAt(x: Float, y: Float): Key? {
        rects.firstOrNull { (_, r) -> x >= r.left - gapH / 2 && x <= r.right + gapH / 2 && y >= r.top - gapV / 2 && y <= r.bottom + gapV / 2 }?.let { return it.first }
        // sonst nächste Taste
        return rects.minByOrNull { (_, r) -> val dx = max(0f, max(r.left - x, x - r.right)); val dy = max(0f, max(r.top - y, y - r.bottom)); dx * dx + dy * dy }?.first
    }
    private fun rectOf(k: Key) = rects.first { it.first === k }.second

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                // schnelles Tippen mit zwei Daumen: vorherige Taste sofort auslösen
                pointers.entries.toList().forEach { (id, p) -> if (p.popup == null && !p.cursor && p.key.type == KeyType.CHAR && !p.cancelled) { fire(p); p.cancelled = true; pointers.remove(id) } }
                val k = keyAt(e.getX(i), e.getY(i)) ?: return true
                val p = Ptr(k, e.getX(i), e.getY(i))
                pointers[e.getPointerId(i)] = p
                l.onTouchFeedback()
                showPreview(k)
                scheduleLong(e.getPointerId(i), p)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val p = pointers[e.getPointerId(i)] ?: continue
                val x = e.getX(i)
                if (p.popup != null) {
                    val sel = popupIndex(p, x, e.getY(i))
                    if (sel != p.sel) { p.sel = sel; bubble.sel = sel; bubble.invalidate(); l.onTouchFeedback() }
                } else if (p.key.type == KeyType.SPACE && (p.cursor || abs(x - p.x0) > 14 * d)) {
                    if (!p.cursor) { p.cursor = true; p.cursorX = p.x0; h.removeCallbacksAndMessages(p); hidePreview() }
                    val step = 12 * d
                    val n = ((x - p.cursorX) / step).toInt()
                    if (n != 0) { l.onCursor(n); p.cursorX += n * step; l.onTouchFeedback() }
                } else if (p.key.type == KeyType.DEL && p.repeating.not() && p.x0 - x > 40 * d) {
                    // Löschtaste nach links ziehen: ganzes Wort weg
                    l.onDelete(true); p.cancelled = true; h.removeCallbacksAndMessages(p)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                val p = pointers.remove(id)
                if (p != null) {
                    h.removeCallbacksAndMessages(p)
                    when {
                        p.popup != null -> { p.popup!!.getOrNull(p.sel)?.let { l.onKey(p.key, it) } }
                        p.cancelled || p.cursor || p.repeating -> {}
                        else -> fire(p)
                    }
                }
                if (pointers.isEmpty()) { hidePreview(); hideBubble() }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pointers.values.forEach { h.removeCallbacksAndMessages(it) }; pointers.clear(); hidePreview(); hideBubble(); invalidate() }
        }
        return true
    }

    private fun fire(p: Ptr) {
        if (p.key.type == KeyType.DEL) l.onDelete(false) else l.onKey(p.key, shown(p.key))
    }

    private fun scheduleLong(id: Int, p: Ptr) {
        val k = p.key
        when {
            k.type == KeyType.DEL -> h.postAtTime({ repeatDel(p, 0) }, p, android.os.SystemClock.uptimeMillis() + 400)
            k.type == KeyType.LANG -> h.postAtTime({ if (pointers[id] === p) { p.cancelled = true; l.onLangLongPress() } }, p, android.os.SystemClock.uptimeMillis() + 400)
            k.type == KeyType.CHAR && (k.hint != null || k.more.isNotEmpty()) -> h.postAtTime({
                if (pointers[id] === p) openPopup(p)
            }, p, android.os.SystemClock.uptimeMillis() + 330)
        }
    }

    private fun repeatDel(p: Ptr, n: Int) {
        if (p.cancelled) return
        p.repeating = true
        l.onDelete(n >= 14) // nach einer Weile wortweise
        h.postAtTime({ repeatDel(p, n + 1) }, p, android.os.SystemClock.uptimeMillis() + if (n >= 14) 160 else 55)
    }

    // ------------------------------------------------------------ Vorschau und Langdruck-Fenster

    private inner class Bubble(ctx: Context) : View(ctx) {
        var items: List<String> = emptyList()
        var sel = -1
        var single = true
        val bp = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            bp.color = KbColors.bubble; bp.style = Paint.Style.FILL
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 12 * d, 12 * d, bp)
            bp.style = Paint.Style.STROKE; bp.strokeWidth = 1f; bp.color = 0x33EEF2F7
            c.drawRoundRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, 12 * d, 12 * d, bp)
            val cols = if (single) 1 else cols(items.size)
            val nRows = (items.size + cols - 1) / cols
            val cw = width.toFloat() / cols
            val ch = height.toFloat() / nRows
            items.forEachIndexed { i, s ->
                val cx = i % cols; val cy = i / cols
                val rc = RectF(cx * cw, cy * ch, (cx + 1) * cw, (cy + 1) * ch)
                if (!single && i == sel) {
                    bp.style = Paint.Style.FILL; bp.color = KbColors.btn
                    c.drawRoundRect(rc.left + 3 * d, rc.top + 3 * d, rc.right - 3 * d, rc.bottom - 3 * d, 9 * d, 9 * d, bp)
                }
                text.typeface = inter; text.color = if (!single && i == sel) Color.WHITE else KbColors.fg
                text.textSize = (if (single) 28f else 20f) * sp * if (s.length > 2) 0.7f else 1f
                c.drawText(s, rc.centerX(), rc.centerY() + text.textSize * 0.36f, text)
            }
        }
    }
    private val bubble = Bubble(ctx)
    private val win = PopupWindow(bubble).apply { isClippingEnabled = false; isTouchable = false; isFocusable = false; animationStyle = 0 }

    private fun place(k: Key, w: Int, hh: Int, alignX: Float? = null) {
        val rc = rectOf(k)
        val loc = IntArray(2); getLocationInWindow(loc)
        var x = (alignX ?: (rc.centerX() - w / 2f)).toInt()
        x = x.coerceIn((4 * d).toInt(), width - w - (4 * d).toInt())
        val y = (rc.top - hh - 6 * d).toInt()
        if (win.isShowing) win.update(loc[0] + x, loc[1] + y, w, hh)
        else { win.width = w; win.height = hh; runCatching { win.showAtLocation(this, Gravity.NO_GRAVITY, loc[0] + x, loc[1] + y) } }
    }

    private fun showPreview(k: Key) {
        if (!preview || k.type != KeyType.CHAR || windowToken == null) return
        bubble.single = true; bubble.items = listOf(shown(k)); bubble.sel = -1
        val rc = rectOf(k)
        place(k, max(rc.width(), 44 * d).toInt() + (8 * d).toInt(), (58 * d).toInt())
        bubble.invalidate()
    }
    private fun hidePreview() { if (bubble.single) hideBubble() }
    private fun hideBubble() { runCatching { win.dismiss() } }

    private fun cols(n: Int) = if (n > 7) (n + 1) / 2 else n
    private val cellW get() = 40 * d
    private val cellH get() = 50 * d

    private fun openPopup(p: Ptr) {
        val k = p.key
        val up = shift != Shift.OFF
        // ohne Zeichen oben rechts beginnt das Fenster mit der Taste selbst (wie Samsung beim Komma)
        val raw = if (k.hint != null) listOf(k.hint) + k.more else listOf(k.label) + k.more
        val list = raw.map { if (up && it.length == 1 && it[0].isLetter()) it.uppercase() else it }
        if (list.size < 2 && k.hint == null) return
        p.popup = list; p.sel = 0
        l.onTouchFeedback()
        val c = cols(list.size)
        val nRows = (list.size + c - 1) / c
        val w = (cellW * c).toInt()
        bubble.single = false; bubble.items = list; bubble.sel = 0
        place(k, w, (cellH * nRows).toInt(), popupLeft(k, c))
        bubble.invalidate()
    }

    private fun popupLeft(k: Key, c: Int): Float {
        val w = cellW * c
        return (rectOf(k).left - 2 * d).coerceIn(4 * d, width - w - 4 * d)
    }

    private fun popupIndex(p: Ptr, x: Float, y: Float): Int {
        val list = p.popup ?: return 0
        val c = cols(list.size)
        val nRows = (list.size + c - 1) / c
        val top = rectOf(p.key).top - cellH * nRows - 6 * d
        val col = ((x - popupLeft(p.key, c)) / cellW).toInt().coerceIn(0, c - 1)
        val row = ((y - top) / cellH).toInt().coerceIn(0, nRows - 1)
        return (row * c + col).coerceIn(0, list.size - 1)
    }

    override fun onDetachedFromWindow() { hideBubble(); h.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }
}
