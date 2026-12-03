package ch.alpenlan.kalender.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import ch.alpenlan.kalender.R

enum class Tool { EMOJI, CLIPBOARD, EDIT, HIDE, BACK }

interface ToolbarListener {
    fun onLogo()
    fun onTool(t: Tool)
    fun onSuggestion(word: String, index: Int)
    fun onSuggestionLong(word: String)
}

/** Leiste über den Tasten: Logo, Werkzeuge oder Wortvorschläge. */
@SuppressLint("ViewConstructor")
class ToolbarView(ctx: Context, private val l: ToolbarListener) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity
    private val inter: Typeface = ResourcesCompat.getFont(ctx, R.font.inter_medium) ?: Typeface.DEFAULT
    private val interBold: Typeface = ResourcesCompat.getFont(ctx, R.font.inter_semibold) ?: Typeface.DEFAULT_BOLD
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = inter }
    private val icons = HashMap<Int, Drawable>()
    private fun icon(id: Int) = icons.getOrPut(id) { ContextCompat.getDrawable(context, id)!!.mutate() }

    /** Vorschläge: [0] links, [1] Mitte (wird bei Leertaste genommen), [2] rechts */
    var suggestions: List<String> = emptyList(); set(v) { field = v; invalidate() }
    /** Index des Vorschlags, der bei Leertaste automatisch übernommen wird (-1 = keiner) */
    var autoIndex = -1; set(v) { field = v; invalidate() }
    var panelTitle: String? = null; set(v) { field = v; invalidate() }

    private val tools = listOf(Tool.EMOJI to R.drawable.kb_emoji, Tool.CLIPBOARD to R.drawable.kb_clipboard, Tool.EDIT to R.drawable.kb_cursor)
    private var down: Any? = null
    private var downAt = 0L

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (44 * d).toInt())

    private val logoRect get() = RectF(0f, 0f, 52 * d, height.toFloat())
    private fun toolRect(i: Int) = RectF(52 * d + i * 50 * d, 0f, 52 * d + (i + 1) * 50 * d, height.toFloat())
    private val hideRect get() = RectF(width - 50 * d, 0f, width.toFloat(), height.toFloat())
    private val backRect get() = RectF(52 * d, 0f, 52 * d + 64 * d, height.toFloat())
    private fun slotRect(i: Int): RectF {
        val left = 52 * d; val w = (width - left) / 3f
        return RectF(left + i * w, 0f, left + (i + 1) * w, height.toFloat())
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(KbColors.groundTop)
        drawIcon(c, R.drawable.kb_logo, logoRect, 30f, 14f, if (down == "logo") KbColors.fg else KbColors.blue)
        when {
            panelTitle != null -> {
                pill(c, backRect, down == Tool.BACK)
                text.typeface = interBold; text.textSize = 14f * sp; text.color = KbColors.fg
                c.drawText("ABC", backRect.centerX(), backRect.centerY() + 5 * sp, text)
                text.typeface = inter; text.color = KbColors.dim; text.textSize = 13f * sp
                c.drawText(panelTitle!!, (backRect.right + width) / 2f, backRect.centerY() + 4.5f * sp, text)
            }
            suggestions.isNotEmpty() -> {
                paint.color = 0x1FEEF2F7; paint.strokeWidth = 1f
                for (i in 0..2) {
                    val rc = slotRect(i)
                    val w = suggestions.getOrNull(i) ?: continue
                    if (down == i) pill(c, RectF(rc.left + 3 * d, 6 * d, rc.right - 3 * d, height - 6 * d), true)
                    text.typeface = if (i == autoIndex) interBold else inter
                    text.color = if (i == autoIndex) KbColors.fg else KbColors.fg2
                    text.textSize = 16f * sp
                    val shown = fit(w, rc.width() - 12 * d)
                    c.drawText(shown, rc.centerX(), rc.centerY() + 5.5f * sp, text)
                    if (i < 2) c.drawLine(rc.right, 14 * d, rc.right, height - 14 * d, paint)
                }
            }
            else -> {
                tools.forEachIndexed { i, (t, id) ->
                    val rc = toolRect(i)
                    if (down == t) pill(c, RectF(rc.left + 5 * d, 5 * d, rc.right - 5 * d, height - 5 * d), true)
                    drawIcon(c, id, rc, 22f, 22f, KbColors.fg2)
                }
                if (down == Tool.HIDE) pill(c, RectF(hideRect.left + 5 * d, 5 * d, hideRect.right - 5 * d, height - 5 * d), true)
                drawIcon(c, R.drawable.kb_hide, hideRect, 22f, 22f, KbColors.fg2)
            }
        }
    }

    private fun fit(s: String, max: Float): String {
        if (text.measureText(s) <= max) return s
        var t = s
        while (t.length > 2 && text.measureText("$t…") > max) t = t.dropLast(1)
        return "$t…"
    }

    private fun pill(c: Canvas, rc: RectF, on: Boolean) {
        paint.style = Paint.Style.FILL; paint.color = if (on) KbColors.keyDown else KbColors.key
        c.drawRoundRect(rc.left, rc.top + 6 * d, rc.right, rc.bottom - 6 * d, 99 * d, 99 * d, paint)
    }

    private fun drawIcon(c: Canvas, id: Int, rc: RectF, wDp: Float, hDp: Float, color: Int) {
        val dr = icon(id); dr.setTint(color)
        val w = (wDp * d).toInt(); val h = (hDp * d).toInt()
        val cx = rc.centerX().toInt(); val cy = rc.centerY().toInt()
        dr.setBounds(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2); dr.draw(c)
    }

    private fun hit(x: Float, y: Float): Any? = when {
        logoRect.contains(x, y) -> "logo"
        panelTitle != null -> if (backRect.contains(x, y)) Tool.BACK else null
        suggestions.isNotEmpty() -> (0..2).firstOrNull { slotRect(it).contains(x, y) && suggestions.getOrNull(it) != null }
        else -> tools.indices.firstOrNull { toolRect(it).contains(x, y) }?.let { tools[it].first } ?: if (hideRect.contains(x, y)) Tool.HIDE else null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = hit(e.x, e.y); downAt = e.eventTime; invalidate() }
            MotionEvent.ACTION_UP -> {
                val h = hit(e.x, e.y)
                if (h != null && h == down) {
                    val long = e.eventTime - downAt > 500
                    when (h) {
                        "logo" -> l.onLogo()
                        is Tool -> l.onTool(h)
                        is Int -> suggestions.getOrNull(h)?.let { if (long) l.onSuggestionLong(it) else l.onSuggestion(it, h) }
                    }
                }
                down = null; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { down = null; invalidate() }
        }
        return true
    }
}
