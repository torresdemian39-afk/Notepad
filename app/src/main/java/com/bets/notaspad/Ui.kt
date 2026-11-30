package com.bets.notaspad

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

object Ui {
    /** Modo oscuro: solo cambia la interfaz, nunca el papel. */
    var dark = false
    val BG: Int get() = if (dark) Color.rgb(28, 29, 33) else Color.rgb(247, 247, 245)
    var custom = 0
    var font: android.graphics.Typeface = android.graphics.Typeface.DEFAULT
    val SURFACE: Int get() = if (custom != 0) custom else if (dark) Color.rgb(40, 42, 47) else Color.WHITE
    /** Color del texto/icono sobre un botón. */
    val ON_SURFACE: Int get() = if (custom != 0) (if (luminance(custom) < 0.55f) Color.WHITE else Color.rgb(25, 25, 28)) else INK
    val INK: Int get() = if (dark) Color.rgb(232, 233, 236) else Color.rgb(29, 29, 31)
    val MUTED: Int get() = if (dark) Color.rgb(150, 153, 160) else Color.rgb(110, 112, 118)
    var ACCENT = Color.rgb(47, 107, 255)
    val LINE: Int get() = if (dark) Color.rgb(58, 60, 66) else Color.rgb(224, 224, 220)
    val DESK: Int get() = if (dark) Color.rgb(18, 19, 22) else Color.rgb(220, 223, 228)

    val PEN_COLORS = listOf(
        Color.rgb(20, 20, 22), Color.rgb(90, 92, 98), Color.rgb(30, 90, 255), Color.rgb(0, 160, 230),
        Color.rgb(225, 40, 50), Color.rgb(250, 130, 20), Color.rgb(20, 150, 80), Color.rgb(0, 150, 140),
        Color.rgb(130, 70, 220), Color.rgb(230, 70, 160), Color.rgb(140, 90, 50)
    )
    val HL_COLORS = listOf(
        Color.rgb(255, 224, 70), Color.rgb(140, 240, 140), Color.rgb(255, 138, 216),
        Color.rgb(124, 200, 255), Color.rgb(255, 179, 92), Color.rgb(197, 155, 255)
    )
    val PALETTE = PEN_COLORS + HL_COLORS + listOf(
        Color.WHITE, Color.rgb(200, 200, 200), Color.rgb(255, 220, 200), Color.rgb(120, 30, 30),
        Color.rgb(20, 40, 90), Color.rgb(60, 90, 40), Color.rgb(250, 200, 0)
    )

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun bg(ctx: Context, on: Boolean, borderless: Boolean = false): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(ctx, 10f).toFloat()
        if (borderless) {
            setColor(if (on) ACCENT else if (custom != 0) custom else Color.argb(0, 0, 0, 0))
        } else {
            setColor(if (on) ACCENT else SURFACE)
            setStroke(dp(ctx, 1f), if (on) ACCENT else LINE)
        }
    }

    fun chip(ctx: Context, text: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 14f
        setTextColor(ON_SURFACE)
        typeface = font
        gravity = Gravity.CENTER
        val h = dp(ctx, 12f)
        val v = dp(ctx, 8f)
        setPadding(h, v, h, v)
        minHeight = dp(ctx, 40f)
        minWidth = dp(ctx, 40f)
        background = bg(ctx, false)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(ctx, 3f), dp(ctx, 2f), dp(ctx, 3f), dp(ctx, 2f)) }
    }

    fun darkChip(ctx: Context, text: String, onClick: () -> Unit): TextView = chip(ctx, text, onClick).apply {
        setTextColor(Color.WHITE)
        background = bg(ctx, false, true)
    }

    fun setOn(ctx: Context, v: View, on: Boolean) {
        if (v is android.widget.ImageView) {
            v.background = bg(ctx, on, borderless = true)
            (v.drawable as? IconDrawable)?.let { it.color = if (on) Color.WHITE else iconInk(); it.invalidateSelf() }
            return
        }
        v.background = bg(ctx, on)
        if (v is TextView) v.setTextColor(if (on) Color.WHITE else ON_SURFACE)
    }

    /** Aplica el tema (oscuro o claro) antes de crear la interfaz. */
    fun iconInk(): Int = if (custom != 0) ON_SURFACE else INK

    fun applyTheme(act: Activity) {
        dark = Prefs.darkUi
        ACCENT = Prefs.accent
        custom = Prefs.buttonColor
        font = Fonts.typeface(Prefs.uiFont, false, false)
        act.setTheme(if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
    }

    fun styleBars(act: Activity) {
        act.window.statusBarColor = BG
        act.window.navigationBarColor = BG
        act.window.decorView.systemUiVisibility = if (dark) 0 else (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR)
    }

    fun hint(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 13f
        setTextColor(MUTED)
        typeface = font
        setPadding(dp(ctx, 8f), 0, dp(ctx, 8f), 0)
    }

    fun sep(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(LINE)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, 1f), dp(ctx, 28f)).apply { setMargins(dp(ctx, 8f), 0, dp(ctx, 8f), 0) }
    }

    /** Deslizador logarítmico (útil para grosores). */
    fun seek(ctx: Context, label: String, lo: Float, hi: Float, value: Float, fmt: (Float) -> String, onChange: (Float) -> Unit): LinearLayout {
        val ll = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tv = TextView(ctx).apply { textSize = 13f; setTextColor(INK); typeface = font; text = "$label ${fmt(value)}"; minWidth = dp(ctx, 96f) }
        val sb = SeekBar(ctx)
        sb.max = 1000
        sb.progress = ((ln(value.coerceIn(lo, hi) / lo) / ln(hi / lo)) * 1000f).toInt()
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                val v = lo * (hi / lo).pow(p / 1000f)
                tv.text = "$label ${fmt(v)}"
                if (fromUser) onChange(v)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        ll.addView(tv)
        ll.addView(sb, LinearLayout.LayoutParams(dp(ctx, 170f), -2))
        return ll
    }

    /** Deslizador lineal 0..100 */
    fun lseek(ctx: Context, label: String, value: Int, fmt: (Int) -> String, onChange: (Int) -> Unit): LinearLayout {
        val ll = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(ctx, 6f), 0, dp(ctx, 6f)) }
        val tv = TextView(ctx).apply { textSize = 14f; setTextColor(INK); text = "$label: ${fmt(value)}" }
        val sb = SeekBar(ctx)
        sb.max = 100
        sb.progress = value
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                tv.text = "$label: ${fmt(p)}"
                if (fromUser) onChange(p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        ll.addView(tv)
        ll.addView(sb, LinearLayout.LayoutParams(-1, -2))
        return ll
    }

    fun spinner(ctx: Context, items: List<String>, sel: Int): Spinner = Spinner(ctx).apply {
        adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(sel.coerceIn(0, maxOf(0, items.size - 1)))
    }

    fun labeled(ctx: Context, label: String, v: View): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(ctx, 6f), 0, dp(ctx, 4f))
        addView(TextView(ctx).apply { text = label; textSize = 12f; setTextColor(MUTED); typeface = font })
        addView(v, LinearLayout.LayoutParams(-1, -2))
    }

    fun sameRgb(a: Int, b: Int): Boolean = (a and 0xFFFFFF) == (b and 0xFFFFFF)
}

class ColorDot(ctx: Context, val color: Int, private val chosen: Boolean) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = Ui.dp(context, 38f)
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val r = width / 2f
        val d = resources.displayMetrics.density
        if (chosen) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.5f * d
            p.color = Ui.ACCENT
            c.drawCircle(r, r, r - p.strokeWidth, p)
        }
        p.style = Paint.Style.FILL
        p.color = color
        c.drawCircle(r, r, r * 0.6f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f * d
        p.color = Color.argb(50, 0, 0, 0)
        c.drawCircle(r, r, r * 0.6f, p)
    }
}

class ColorPickerView(ctx: Context, init: Int) : View(ctx) {
    private val hsv = FloatArray(3)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sv = RectF()
    private val hueR = RectF()
    var onChange: ((Int) -> Unit)? = null

    init { Color.colorToHSV(init, hsv) }

    fun color(): Int = Color.HSVToColor(hsv)

    fun setColor(c: Int) {
        Color.colorToHSV(c, hsv)
        invalidate()
        onChange?.invoke(color())
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val hueW = 30f * d
        val gap = 14f * d
        sv.set(0f, 0f, width - hueW - gap, height.toFloat())
        hueR.set(width - hueW, 0f, width.toFloat(), height.toFloat())
        val hueColor = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(sv.left, 0f, sv.right, 0f, Color.WHITE, hueColor, Shader.TileMode.CLAMP)
        c.drawRect(sv, p)
        p.shader = LinearGradient(0f, sv.top, 0f, sv.bottom, Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP)
        c.drawRect(sv, p)
        p.shader = LinearGradient(
            0f, hueR.top, 0f, hueR.bottom,
            intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(hueR, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * d
        p.color = Color.WHITE
        c.drawCircle(sv.left + hsv[1] * sv.width(), sv.top + (1f - hsv[2]) * sv.height(), 9f * d, p)
        val hy = hsv[0] / 360f * hueR.height()
        c.drawRect(hueR.left - 2f * d, hy - 3f * d, hueR.right + 2f * d, hy + 3f * d, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        if (e.x <= sv.right + 4f) {
            hsv[1] = ((e.x - sv.left) / sv.width()).coerceIn(0f, 1f)
            hsv[2] = 1f - ((e.y - sv.top) / sv.height()).coerceIn(0f, 1f)
        } else {
            hsv[0] = (e.y / height * 360f).coerceIn(0f, 359.9f)
        }
        invalidate()
        onChange?.invoke(color())
        return true
    }
}

fun pickColor(act: Activity, init: Int, cb: (Int) -> Unit) {
    val ll = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val p = Ui.dp(act, 20f)
        setPadding(p, Ui.dp(act, 8f), p, 0)
    }
    val picker = ColorPickerView(act, init)
    val preview = View(act)
    val hex = EditText(act).apply { setText(String.format("#%06X", 0xFFFFFF and init)); textSize = 16f; isSingleLine = true }
    preview.background = GradientDrawable().apply { cornerRadius = Ui.dp(act, 8f).toFloat(); setColor(init) }
    picker.onChange = { c ->
        (preview.background as? GradientDrawable)?.setColor(c)
        if (!hex.hasFocus()) hex.setText(String.format("#%06X", 0xFFFFFF and c))
    }
    var row: LinearLayout? = null
    Ui.PALETTE.forEachIndexed { i, c ->
        if (i % 9 == 0) {
            row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            ll.addView(row)
        }
        val d = ColorDot(act, c, false)
        d.setOnClickListener { picker.setColor(c) }
        row?.addView(d)
    }
    val custom = Prefs.customColors
    if (custom.isNotEmpty()) {
        ll.addView(TextView(act).apply { text = "Recientes"; textSize = 12f; setTextColor(Ui.MUTED); setPadding(0, Ui.dp(act, 6f), 0, 0) })
        val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        for (c in custom) {
            val d = ColorDot(act, c, false)
            d.setOnClickListener { picker.setColor(c) }
            r.addView(d)
        }
        ll.addView(HorizontalScrollView(act).apply { addView(r) })
    }
    ll.addView(picker, LinearLayout.LayoutParams(-1, Ui.dp(act, 220f)).apply { topMargin = Ui.dp(act, 10f) })
    val bottom = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    bottom.addView(preview, LinearLayout.LayoutParams(Ui.dp(act, 56f), Ui.dp(act, 36f)).apply { rightMargin = Ui.dp(act, 12f) })
    bottom.addView(hex, LinearLayout.LayoutParams(0, -2, 1f))
    ll.addView(bottom)
    AlertDialog.Builder(act)
        .setTitle("Color")
        .setView(ScrollView(act).apply { addView(ll) })
        .setPositiveButton("Usar") { _, _ ->
            val c = try { Color.parseColor(hex.text.toString().trim()) } catch (e: Exception) { picker.color() }
            Prefs.addCustom(c)
            cb(c)
        }
        .setNegativeButton("Cancelar", null)
        .show()
}

/** Vista previa del tipo de hoja. */
class PagePreview(ctx: Context) : View(ctx) {
    var page = Page()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(Ui.dp(context, 150f), Ui.dp(context, 190f))
    }

    override fun onDraw(c: Canvas) {
        val pad = Ui.dp(context, 6f).toFloat()
        val s = min((width - pad * 2) / page.w, (height - pad * 2) / page.h)
        c.save()
        c.translate((width - page.w * s) / 2f, (height - page.h * s) / 2f)
        c.drawRect(1f, 2f, page.w * s + 1f, page.h * s + 2f, Paint().apply { color = Color.argb(40, 0, 0, 0) })
        c.scale(s, s)
        Render.drawPage(c, page)
        c.restore()
    }
}

class FormatForm(ctx: Context, size: PaperSize, landscape: Boolean, tpl: Template, paper: Int) {
    val view = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private val sSize = Ui.spinner(ctx, PaperSize.values().map { it.label }, size.ordinal)
    private val sOri = Ui.spinner(ctx, listOf("Vertical", "Horizontal"), if (landscape) 1 else 0)
    private val sTpl = Ui.spinner(ctx, Template.values().map { it.label }, tpl.ordinal)
    private val sPaper = Ui.spinner(ctx, PAPER_COLORS.map { it.first }, maxOf(0, PAPER_COLORS.indexOfFirst { it.second == paper }))
    private val preview = PagePreview(ctx)

    init {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(Ui.labeled(ctx, "Tamaño de hoja", sSize))
        col.addView(Ui.labeled(ctx, "Orientación", sOri))
        col.addView(Ui.labeled(ctx, "Tipo de hoja", sTpl))
        col.addView(Ui.labeled(ctx, "Color del papel", sPaper))
        view.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        view.addView(preview, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(ctx, 12f) })
        val l = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) { update() }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        for (s in listOf(sSize, sOri, sTpl, sPaper)) s.onItemSelectedListener = l
        update()
    }

    private fun update() {
        preview.page = Page(size = size(), landscape = landscape(), template = template(), paper = paper())
        preview.invalidate()
    }

    fun size(): PaperSize = PaperSize.values()[sSize.selectedItemPosition.coerceAtLeast(0)]
    fun landscape(): Boolean = sOri.selectedItemPosition == 1
    fun template(): Template = Template.values()[sTpl.selectedItemPosition.coerceAtLeast(0)]
    fun paper(): Int = PAPER_COLORS[sPaper.selectedItemPosition.coerceAtLeast(0)].second
}
