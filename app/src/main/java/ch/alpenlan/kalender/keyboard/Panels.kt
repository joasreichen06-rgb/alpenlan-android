package ch.alpenlan.kalender.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import ch.alpenlan.kalender.R

private fun Context.dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

private fun pill(ctx: Context, color: Int, down: Int = KbColors.keyDown, radius: Float = 10f) = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { setColor(down); cornerRadius = ctx.dp(radius) })
    addState(intArrayOf(android.R.attr.state_selected), GradientDrawable().apply { setColor(KbColors.keyDown); cornerRadius = ctx.dp(radius) })
    addState(intArrayOf(), GradientDrawable().apply { setColor(color); cornerRadius = ctx.dp(radius); setStroke(1, KbColors.rim) })
}

private fun label(ctx: Context, s: String, size: Float = 15f, color: Int = KbColors.fg, bold: Boolean = false) = TextView(ctx).apply {
    text = s; textSize = size; setTextColor(color); gravity = Gravity.CENTER
    typeface = ResourcesCompat.getFont(ctx, if (bold) R.font.inter_semibold else R.font.inter_medium)
}

// ------------------------------------------------------------------ Emoji

@SuppressLint("ViewConstructor")
class EmojiPanel(ctx: Context, private val prefs: KbPrefs, private val onEmoji: (String) -> Unit, private val onDelete: () -> Unit) : LinearLayout(ctx) {
    private val groups: List<Pair<String, List<String>>> = runCatching {
        ctx.assets.open("kb/emoji.txt").bufferedReader().readLines().mapNotNull { l ->
            val t = l.indexOf('\t'); if (t < 0) null else l.substring(0, t) to l.substring(t + 1).split(' ').filter { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())
    private var current = 0
    private val grid = GridView(ctx)
    private val tabs = LinearLayout(ctx)
    private var items: List<String> = emptyList()

    init {
        orientation = VERTICAL
        setBackgroundColor(KbColors.ground)
        grid.numColumns = GridView.AUTO_FIT
        grid.columnWidth = ctx.dp(44f).toInt()
        grid.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        grid.selector = pill(ctx, Color.TRANSPARENT)
        grid.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(p: Int) = items[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
                val tv = (cv as? TextView) ?: TextView(ctx).apply {
                    textSize = 26f; gravity = Gravity.CENTER; layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ctx.dp(46f).toInt())
                }
                tv.text = items[p]; return tv
            }
        }
        grid.setOnItemClickListener { _, _, p, _ ->
            val e = items[p]
            onEmoji(e)
            prefs.recentEmoji = listOf(e) + prefs.recentEmoji.filter { it != e }
        }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(ctx).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(ctx.dp(4f).toInt(), ctx.dp(4f).toInt(), ctx.dp(4f).toInt(), ctx.dp(6f).toInt()) }
        val scroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }
        bar.addView(scroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        val del = label(ctx, "⌫", 20f).apply {
            background = pill(ctx, KbColors.keyFunc)
            setOnClickListener { onDelete() }
        }
        bar.addView(del, LayoutParams(ctx.dp(58f).toInt(), ctx.dp(40f).toInt()).apply { leftMargin = ctx.dp(6f).toInt() })
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        (listOf("🕘") + groups.map { it.first }).forEachIndexed { i, icon ->
            tabs.addView(label(ctx, icon, 18f).apply {
                background = pill(ctx, Color.TRANSPARENT)
                setOnClickListener { select(i) }
            }, LayoutParams(ctx.dp(42f).toInt(), ctx.dp(40f).toInt()))
        }
        select(if (prefs.recentEmoji.isEmpty()) 1 else 0)
    }

    private fun select(i: Int) {
        current = i
        items = if (i == 0) prefs.recentEmoji else groups.getOrNull(i - 1)?.second.orEmpty()
        for (c in 0 until tabs.childCount) tabs.getChildAt(c).isSelected = c == i
        (grid.adapter as BaseAdapter).notifyDataSetChanged()
        grid.setSelection(0)
    }
}

// ------------------------------------------------------------------ Zwischenablage

@SuppressLint("ViewConstructor")
class ClipPanel(ctx: Context, private val prefs: KbPrefs, private val onPaste: (String) -> Unit) : FrameLayout(ctx) {
    private val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(ctx.dp(8f).toInt(), ctx.dp(6f).toInt(), ctx.dp(8f).toInt(), ctx.dp(8f).toInt()) }

    init {
        setBackgroundColor(KbColors.ground)
        addView(ScrollView(ctx).apply { addView(list) })
        refresh()
    }

    fun refresh() {
        list.removeAllViews()
        val clips = prefs.clips
        if (clips.isEmpty()) {
            list.addView(label(context, "Noch nichts kopiert.\nKopierter Text erscheint hier, solange die Tastatur offen ist.", 14f, KbColors.dim).apply {
                setPadding(0, context.dp(40f).toInt(), 0, 0)
            })
            return
        }
        clips.forEach { c ->
            list.addView(TextView(context).apply {
                text = c; textSize = 15f; setTextColor(KbColors.fg); maxLines = 3; ellipsize = TextUtils.TruncateAt.END
                typeface = ResourcesCompat.getFont(context, R.font.inter_medium)
                background = pill(context, KbColors.key, radius = 12f)
                val p = context.dp(12f).toInt(); setPadding(p, p, p, p)
                setOnClickListener { onPaste(c) }
                setOnLongClickListener { prefs.clips = prefs.clips.filter { it != c }; refresh(); true }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = context.dp(6f).toInt() })
        }
        list.addView(label(context, "Lang drücken zum Entfernen", 12f, KbColors.dim).apply { setPadding(0, context.dp(4f).toInt(), 0, 0) })
    }
}

// ------------------------------------------------------------------ Textbearbeitung (Cursor, Markieren, Kopieren …)

interface EditHost {
    fun key(code: Int, shift: Boolean)
    fun menu(id: Int)
}

@SuppressLint("ViewConstructor")
class EditPanel(ctx: Context, private val host: EditHost) : LinearLayout(ctx) {
    private var selecting = false
    private lateinit var selBtn: TextView

    init {
        orientation = HORIZONTAL
        setBackgroundColor(KbColors.ground)
        val p = ctx.dp(6f).toInt(); setPadding(p, p, p, p)

        // links: Pfeilkreuz
        val pad = LinearLayout(ctx).apply { orientation = VERTICAL }
        fun row(vararg v: View?) = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            v.forEach { addView(it ?: View(ctx), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(p / 2, p / 2, p / 2, p / 2) }) }
        }
        fun btn(s: String, size: Float = 20f, func: Boolean = true, action: () -> Unit) = label(ctx, s, size).apply {
            background = pill(ctx, if (func) KbColors.keyFunc else KbColors.key)
            setOnClickListener { action() }
        }
        fun move(code: Int) = { host.key(code, selecting) }
        selBtn = btn("Markieren", 14f) { selecting = !selecting; selBtn.isSelected = selecting; selBtn.setTextColor(if (selecting) KbColors.blue else KbColors.fg) }
        pad.addView(row(null, btn("▲", action = move(KeyEvent.KEYCODE_DPAD_UP)), null), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        pad.addView(row(btn("◀", action = move(KeyEvent.KEYCODE_DPAD_LEFT)), selBtn, btn("▶", action = move(KeyEvent.KEYCODE_DPAD_RIGHT))), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        pad.addView(row(btn("⇤", action = move(KeyEvent.KEYCODE_MOVE_HOME)), btn("▼", action = move(KeyEvent.KEYCODE_DPAD_DOWN)), btn("⇥", action = move(KeyEvent.KEYCODE_MOVE_END))), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(pad, LayoutParams(0, LayoutParams.MATCH_PARENT, 3f))

        // rechts: Aktionen
        val acts = LinearLayout(ctx).apply { orientation = VERTICAL }
        listOf(
            "Alles markieren" to android.R.id.selectAll,
            "Kopieren" to android.R.id.copy,
            "Ausschneiden" to android.R.id.cut,
            "Einfügen" to android.R.id.paste,
        ).forEach { (t, id) ->
            acts.addView(btn(t, 14f, func = false) { host.menu(id); if (id != android.R.id.selectAll) { selecting = false; selBtn.isSelected = false; selBtn.setTextColor(KbColors.fg) } },
                LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(p / 2, p / 2, p / 2, p / 2) })
        }
        addView(acts, LayoutParams(0, LayoutParams.MATCH_PARENT, 2f))
    }
}
