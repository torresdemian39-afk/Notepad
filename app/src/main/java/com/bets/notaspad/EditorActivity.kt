package com.bets.notaspad

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

class EditorActivity : Activity(), NoteCanvas.Host {

    companion object {
        const val REQ_IMAGE = 1
        const val REQ_PDF = 2
        const val REQ_PNG = 3
        const val REQ_ZIP = 4
        const val REQ_FONT = 5
    }

    private lateinit var nb: Notebook
    private lateinit var cv: NoteCanvas
    private val ts = ToolState()
    private lateinit var optRow: LinearLayout
    private lateinit var selBar: LinearLayout
    private lateinit var selScroll: HorizontalScrollView
    private lateinit var pageLabel: TextView
    private lateinit var undoBtn: View
    private lateinit var redoBtn: View
    private lateinit var titleView: TextView
    private val toolChips = HashMap<Tool, View>()
    private val handler = Handler(Looper.getMainLooper())
    private var fullscreen = false
    private var pngPage = 0
    private var toast: Toast? = null

    private val autosave = object : Runnable {
        override fun run() {
            if (nb.modified) save()
            handler.postDelayed(this, 30000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        Prefs.init(this)
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id")
        val loaded = if (id != null) Store.load(id) else null
        if (loaded == null) {
            Toast.makeText(this, "No se pudo abrir la libreta", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        nb = loaded
        if (nb.pages.isEmpty()) nb.pages.add(Page())
        ts.load()
        if (Prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Ui.styleBars(this)
        buildUi()
        handler.postDelayed(autosave, 30000)
    }

    override fun onPause() {
        super.onPause()
        if (::nb.isInitialized) {
            save()
            ts.save()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(autosave)
        super.onDestroy()
    }

    private fun save() {
        try {
            Store.save(nb)
            nb.modified = false
        } catch (e: Exception) {
            toast("Error al guardar")
        }
    }

    private fun dp(v: Float) = Ui.dp(this, v)
    private fun chip(t: String, f: () -> Unit) = Ui.chip(this, t, f)

    private fun toast(s: String) {
        toast?.cancel()
        toast = Toast.makeText(this, s, Toast.LENGTH_SHORT).also { it.show() }
    }

    private fun bar(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
    }

    private fun scroller(child: View): HorizontalScrollView = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        setBackgroundColor(Ui.BG)
        addView(child)
    }

    // ---------- Interfaz ----------

    private fun buildUi() {
        val root = FrameLayout(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        val top = bar().apply { setBackgroundColor(Ui.BG); setPadding(dp(8f), dp(6f), dp(8f), dp(2f)) }
        top.addView(iconButton(this, Icon.BACK, "Libretas") { finish() })
        titleView = TextView(this).apply {
            text = nb.title
            textSize = 17f
            setTextColor(Ui.INK)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            maxWidth = dp(280f)
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10f), 0, dp(10f), 0)
            setOnClickListener { rename() }
        }
        top.addView(titleView)
        val actions = bar()
        undoBtn = iconButton(this, Icon.UNDO, "Deshacer") { cv.undo() }
        redoBtn = iconButton(this, Icon.REDO, "Rehacer") { cv.redo() }
        pageLabel = chip("1 / ${nb.pages.size}") { showPages() }
        actions.addView(undoBtn)
        actions.addView(redoBtn)
        actions.addView(Ui.sep(this))
        actions.addView(pageLabel)
        actions.addView(iconButton(this, Icon.ADD_PAGE, "Agregar hoja") { val c = cv.currentPage(); cv.addPage(c + 1, nb.pages[c]) })
        actions.addView(iconButton(this, Icon.PAGE_MENU, "Opciones de hoja (tamaño, tipo, color)") { pageMenu(cv.currentPage()) })
        actions.addView(iconButton(this, Icon.PAGES, "Ver todas las hojas") { showPages() })
        actions.addView(Ui.sep(this))
        actions.addView(iconButton(this, Icon.IMAGE, "Insertar imagen") { pickImage() })
        actions.addView(iconButton(this, Icon.PASTE, "Pegar") { cv.paste() })
        actions.addView(iconButton(this, Icon.EXPORT, "Exportar") { exportMenu() })
        actions.addView(iconButton(this, Icon.MOON, if (Ui.dark) "Modo claro" else "Modo oscuro") { toggleDark() })
        actions.addView(iconButton(this, Icon.SETTINGS, "Ajustes") { settings() })
        actions.addView(iconButton(this, Icon.FULLSCREEN, "Pantalla completa") { toggleFullscreen() })
        top.addView(scroller(actions), LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(top)

        val tools = bar()
        val labels = listOf(
            Triple(Tool.PEN, Icon.PEN, "Pluma"), Triple(Tool.HIGHLIGHTER, Icon.HIGHLIGHTER, "Resaltador"),
            Triple(Tool.ERASER, Icon.ERASER, "Borrador"), Triple(Tool.LASSO, Icon.LASSO, "Lazo: seleccionar, mover, tamaño"),
            Triple(Tool.SHAPE, Icon.SHAPES, "Formas"), Triple(Tool.TEXT, Icon.TEXT, "Texto"),
            Triple(Tool.LASER, Icon.LASER, "Láser"), Triple(Tool.HAND, Icon.HAND, "Mano: desplazar")
        )
        for ((t, ic, l) in labels) {
            val c = iconButton(this, ic, l) { selectTool(t) }
            toolChips[t] = c
            tools.addView(c)
        }
        tools.addView(Ui.sep(this))
        optRow = bar().apply { setPadding(0, 0, dp(8f), 0) }
        tools.addView(optRow)
        col.addView(scroller(tools))
        col.addView(View(this).apply { setBackgroundColor(Ui.LINE) }, LinearLayout.LayoutParams(-1, dp(1f)))

        cv = NoteCanvas(this, nb, ts, this)
        col.addView(cv, LinearLayout.LayoutParams(-1, 0, 1f))

        selBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        selScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            background = GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0xF0202329.toInt()) }
            elevation = dp(8f).toFloat()
            addView(selBar)
            visibility = View.GONE
        }
        root.addView(selScroll, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(24f); leftMargin = dp(16f); rightMargin = dp(16f)
        })
        setContentView(root)
        selectTool(ts.tool)
        historyChanged()
    }

    private fun selectTool(t: Tool) {
        ts.tool = t
        for ((k, v) in toolChips) Ui.setOn(this, v, k == t)
        if (t != Tool.LASSO) cv.clearSelection()
        buildOptions()
        cv.invalidate()
    }

    private fun colorDots(colors: List<Int>, current: Int, set: (Int) -> Unit) {
        val all = colors + Prefs.customColors.filter { c -> colors.none { Ui.sameRgb(it, c) } }
        for (c in all) {
            val d = ColorDot(this, c, Ui.sameRgb(c, current))
            d.setOnClickListener { set(c); buildOptions() }
            optRow.addView(d)
        }
        optRow.addView(chip("+") { pickColor(this, current) { c -> set(c); buildOptions() } })
    }

    private fun fmt1(v: Float): String = String.format("%.1f", v)

    private fun buildOptions() {
        optRow.removeAllViews()
        when (ts.tool) {
            Tool.PEN -> {
                for (b in Brush.values()) {
                    if (b == Brush.RESALTADOR) continue
                    val c = chip(b.label) { ts.brush = b; buildOptions() }
                    Ui.setOn(this, c, ts.brush == b)
                    optRow.addView(c)
                }
                optRow.addView(Ui.sep(this))
                colorDots(Ui.PEN_COLORS, ts.penColor) { ts.penColor = it }
                optRow.addView(Ui.sep(this))
                optRow.addView(Ui.seek(this, "Grosor", 0.4f, 40f, ts.penSize, { fmt1(it) }) { ts.penSize = it })
                optRow.addView(Ui.seek(this, "Opacidad", 0.05f, 1f, ts.penOpacity, { "${(it * 100).roundToInt()}%" }) { ts.penOpacity = it })
            }
            Tool.HIGHLIGHTER -> {
                colorDots(Ui.HL_COLORS, ts.hlColor) { ts.hlColor = it }
                optRow.addView(Ui.sep(this))
                optRow.addView(Ui.seek(this, "Grosor", 4f, 48f, ts.hlSize, { fmt1(it) }) { ts.hlSize = it })
                optRow.addView(Ui.hint(this, "Mantén al final del trazo para hacerlo recto"))
            }
            Tool.ERASER -> {
                for (m in EraserMode.values()) {
                    val c = chip(m.label) { ts.eraserMode = m; buildOptions() }
                    Ui.setOn(this, c, ts.eraserMode == m)
                    optRow.addView(c)
                }
                val hl = chip("Solo resaltador") { ts.eraserHlOnly = !ts.eraserHlOnly; buildOptions() }
                Ui.setOn(this, hl, ts.eraserHlOnly)
                optRow.addView(hl)
                optRow.addView(Ui.sep(this))
                optRow.addView(Ui.seek(this, "Tamaño", 3f, 80f, ts.eraserSize, { fmt1(it) }) { ts.eraserSize = it })
                optRow.addView(chip("Limpiar hoja") {
                    val pi = cv.currentPage()
                    confirm("¿Borrar todo el contenido de la hoja ${pi + 1}?") { cv.clearPage(pi) }
                })
            }
            Tool.LASSO -> {
                optRow.addView(chip("Seleccionar todo") { cv.selectAll(cv.currentPage()) })
                optRow.addView(chip("✍ Escritura → texto") { selectedStrokesToText() })
                optRow.addView(chip("✂ Quitar fondo") { selectedImageEditor() })
                optRow.addView(Ui.hint(this, "Toca o rodea objetos · arrastra para mover · esquina = tamaño · punto de arriba = girar"))
            }
            Tool.SHAPE -> {
                for (k in ShapeKind.values()) {
                    if (k == ShapeKind.POLIGONO) continue
                    val c = chip(k.label) { ts.shapeKind = k; buildOptions() }
                    Ui.setOn(this, c, ts.shapeKind == k)
                    optRow.addView(c)
                }
                val f = chip("Relleno") { ts.shapeFill = !ts.shapeFill; buildOptions() }
                Ui.setOn(this, f, ts.shapeFill)
                optRow.addView(f)
                optRow.addView(Ui.sep(this))
                colorDots(Ui.PEN_COLORS, ts.shapeColor) { ts.shapeColor = it }
                optRow.addView(Ui.seek(this, "Grosor", 0.5f, 20f, ts.shapeWidth, { fmt1(it) }) { ts.shapeWidth = it })
            }
            Tool.TEXT -> {
                optRow.addView(Ui.hint(this, "Toca la hoja para escribir; toca un texto para editarlo."))
                optRow.addView(chip("Fuente: " + Fonts.name(ts.textFont)) { chooseFont { k -> ts.textFont = k; buildOptions() } })
                val b = chip("B") { ts.textBold = !ts.textBold; buildOptions() }
                Ui.setOn(this, b, ts.textBold)
                optRow.addView(b)
                val i = chip("I") { ts.textItalic = !ts.textItalic; buildOptions() }
                Ui.setOn(this, i, ts.textItalic)
                optRow.addView(i)
                optRow.addView(Ui.seek(this, "Tamaño", 6f, 120f, ts.textSize, { "${it.roundToInt()} pt" }) { ts.textSize = it })
                colorDots(Ui.PEN_COLORS, ts.textColor) { ts.textColor = it }
                optRow.addView(chip("Importar fuente") { pickFont() })
            }
            Tool.LASER -> optRow.addView(Ui.hint(this, "Puntero láser: señala sin dejar marca (ideal para presentar)."))
            Tool.HAND -> optRow.addView(Ui.hint(this, "Mano: desplaza la libreta con el stylus. Pellizca con dos dedos para hacer zoom."))
        }
    }

    private fun selectedStrokesToText() {
        val strokes = cv.selectedItems().filterIsInstance<StrokeItem>()
        if (strokes.isEmpty()) { toast("Primero rodea con el Lazo lo que escribiste a mano"); return }
        convertToText(strokes)
    }

    private fun selectedImageEditor() {
        val img = cv.selectedItems().filterIsInstance<ImageItem>().firstOrNull()
        if (img == null) { toast("Primero toca una imagen con el Lazo"); return }
        openImageEditor(img)
    }

    private fun toggleDark() {
        save()
        Prefs.darkUi = !Ui.dark
        recreate()
    }

    // ---------- Host del lienzo ----------

    override fun selectionChanged() {
        if (!::selBar.isInitialized) return
        val items = cv.selectedItems()
        selBar.removeAllViews()
        if (items.isEmpty()) {
            selScroll.visibility = View.GONE
            return
        }
        selScroll.visibility = View.VISIBLE
        fun add(t: String, f: () -> Unit) { selBar.addView(Ui.darkChip(this, t, f)) }
        if (cv.selLocked) {
            selBar.addView(TextView(this).apply { text = "Bloqueado"; setTextColor(0xFFFFB25C.toInt()); setPadding(dp(10f), 0, dp(6f), 0) })
            add("Desbloquear") { cv.unlockSel() }
            add("✕") { cv.clearSelection() }
            return
        }
        add("Eliminar") { cv.deleteSel() }
        add("Duplicar") { cv.duplicateSel() }
        add("Copiar") { cv.copySel() }
        add("Cortar") { cv.cutSel() }
        add("Color") { pickColor(this, 0xFF000000.toInt()) { c -> cv.recolorSel(c) } }
        val groups = items.map { it.groupId }.distinct()
        if (items.size > 1 && !(groups.size == 1 && groups[0] != null)) add("Agrupar") { cv.groupSel() }
        if (items.any { it.groupId != null }) add("Desagrupar") { cv.ungroupSel() }
        add("Bloquear") { cv.lockSel() }
        add("Al frente") { cv.frontSel() }
        add("Al fondo") { cv.backSel() }
        val strokes = items.filterIsInstance<StrokeItem>()
        if (strokes.isNotEmpty()) {
            add("Suavizar") { cv.smoothSel() }
            add("✍ Convertir a texto") { convertToText(strokes) }
        }
        val single = items.singleOrNull()
        if (single is TextItem) add("Editar texto") { showTextDialog(cv.selPage, single, 0f, 0f) }
        if (single is ImageItem) {
            add("✂ Quitar fondo / recortar") { openImageEditor(single) }
            if (single.orig != single.file) add("Imagen original") { cv.replaceItem(cv.selPage, single, single.copy(file = single.orig)) }
        }
        add("✕") { cv.clearSelection() }
    }

    override fun pageChanged(index: Int) {
        if (::pageLabel.isInitialized) pageLabel.text = "${index + 1} / ${nb.pages.size}"
    }

    override fun historyChanged() {
        if (!::undoBtn.isInitialized) return
        undoBtn.alpha = if (cv.canUndo()) 1f else 0.4f
        redoBtn.alpha = if (cv.canRedo()) 1f else 0.4f
    }

    override fun editText(pageIndex: Int, item: TextItem?, x: Float, y: Float) = showTextDialog(pageIndex, item, x, y)

    override fun stylusDetected() {
        if (Prefs.stylusMode == 0) toast("Stylus detectado: ahora el dedo solo desplaza y hace zoom")
    }

    override fun message(text: String) = toast(text)

    // ---------- Texto ----------

    private fun makeText(text: String, font: String, size: Float, color: Int, bold: Boolean, italic: Boolean, align: Int, left: Float, top: Float, w: Float): TextItem {
        val t = TextItem(newId(), null, false, text, font, size, color, bold, italic, align, left + w / 2f, 0f, w, 0f)
        val h = Render.textLayout(t).height
        return t.copy(cy = top + h / 2f)
    }

    private fun chooseFont(cb: (String) -> Unit) {
        val fonts = Fonts.all()
        val ad = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, fonts.map { it.first }) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.typeface = Fonts.typeface(fonts[position].second, false, false)
                v.textSize = 20f
                return v
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Fuente")
            .setAdapter(ad) { _, w -> cb(fonts[w].second) }
            .setNeutralButton("Importar fuente…") { _, _ -> pickFont() }
            .show()
    }

    private fun showTextDialog(pi: Int, old: TextItem?, x: Float, y: Float) {
        if (pi !in nb.pages.indices) return
        var font = old?.font ?: ts.textFont
        var size = old?.size ?: ts.textSize
        var color = old?.color ?: ts.textColor
        var bold = old?.bold ?: ts.textBold
        var italic = old?.italic ?: ts.textItalic
        val ll = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20f), dp(8f), dp(20f), 0) }
        val et = EditText(this).apply {
            setText(old?.text ?: "")
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
        }
        fun refresh() {
            et.typeface = Fonts.typeface(font, bold, italic)
            et.setTextColor(color)
            et.textSize = (size * 1.1f).coerceIn(12f, 40f)
        }
        refresh()
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        lateinit var fontChip: TextView
        fontChip = chip("Fuente: " + Fonts.name(font)) {
            chooseFont { k -> font = k; fontChip.text = "Fuente: " + Fonts.name(k); refresh() }
        }
        lateinit var bChip: TextView
        bChip = chip("B") { bold = !bold; Ui.setOn(this, bChip, bold); refresh() }
        Ui.setOn(this, bChip, bold)
        lateinit var iChip: TextView
        iChip = chip("I") { italic = !italic; Ui.setOn(this, iChip, italic); refresh() }
        Ui.setOn(this, iChip, italic)
        val alignSp = Ui.spinner(this, listOf("Izquierda", "Centro", "Derecha"), old?.align ?: 0)
        row1.addView(fontChip)
        row1.addView(bChip)
        row1.addView(iChip)
        row1.addView(alignSp)
        val colorRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun colors() {
            colorRow.removeAllViews()
            for (c in Ui.PEN_COLORS + Prefs.customColors) {
                val d = ColorDot(this, c, Ui.sameRgb(c, color))
                d.setOnClickListener { color = c; colors(); refresh() }
                colorRow.addView(d)
            }
            colorRow.addView(chip("+") { pickColor(this, color) { c -> color = c; colors(); refresh() } })
        }
        colors()
        ll.addView(et, LinearLayout.LayoutParams(-1, -2))
        ll.addView(scroller(row1))
        ll.addView(Ui.seek(this, "Tamaño", 6f, 120f, size, { "${it.roundToInt()} pt" }) { size = it; refresh() })
        ll.addView(HorizontalScrollView(this).apply { addView(colorRow) })
        val b = AlertDialog.Builder(this)
            .setTitle(if (old == null) "Nuevo texto" else "Editar texto")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("Listo") { _, _ ->
                val align = alignSp.selectedItemPosition.coerceAtLeast(0)
                ts.textFont = font; ts.textSize = size; ts.textColor = color; ts.textBold = bold; ts.textItalic = italic
                val text = et.text.toString()
                if (text.isBlank()) {
                    if (old != null) cv.removeItem(pi, old.id)
                    return@setPositiveButton
                }
                if (old != null) {
                    val oldTop = old.cy - Render.textLayout(old).height / 2f
                    var t = old.copy(text = text, font = font, size = size, color = color, bold = bold, italic = italic, align = align)
                    t = t.copy(cy = oldTop + Render.textLayout(t).height / 2f)
                    cv.replaceItem(pi, old, t)
                } else {
                    val page = nb.pages[pi]
                    val w = (page.w - x - 12f).coerceIn(60f, 380f)
                    cv.putNew(pi, makeText(text, font, size, color, bold, italic, align, x, y, w))
                }
            }
            .setNegativeButton("Cancelar", null)
        if (old != null) b.setNeutralButton("Eliminar") { _, _ -> cv.removeItem(pi, old.id) }
        val d = b.show()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        et.requestFocus()
    }

    private fun convertToText(all: List<StrokeItem>) {
        val strokes = all.filter { it.brush != Brush.RESALTADOR }
        if (strokes.isEmpty()) { toast("Selecciona trazos escritos a mano"); return }
        val wait = AlertDialog.Builder(this).setMessage("Reconociendo escritura…").setCancelable(false).show()
        Handwriting.recognize(strokes, Prefs.inkLang) { text, err ->
            runOnUiThread {
                wait.dismiss()
                if (text == null) toast(err ?: "No se pudo reconocer") else showConvertDialog(text, strokes)
            }
        }
    }

    private fun showConvertDialog(text: String, strokes: List<StrokeItem>) {
        var font = ts.textFont
        var bnd: android.graphics.RectF? = null
        for (s in strokes) {
            val r = s.bounds()
            val cur = bnd
            if (cur == null) bnd = android.graphics.RectF(r) else cur.union(r)
        }
        val box = bnd ?: return
        val lines = max(1, text.lines().size)
        val size = (box.height() / lines * 0.62f).coerceIn(10f, 64f)
        val ll = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20f), dp(8f), dp(20f), 0) }
        val et = EditText(this).apply {
            setText(text)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            typeface = Fonts.typeface(font, false, false)
            textSize = 22f
        }
        lateinit var fc: TextView
        fc = chip("Fuente: " + Fonts.name(font)) {
            chooseFont { k -> font = k; fc.text = "Fuente: " + Fonts.name(k); et.typeface = Fonts.typeface(k, false, false) }
        }
        val del = CheckBox(this).apply { this.text = "Quitar los trazos originales"; isChecked = true }
        ll.addView(et, LinearLayout.LayoutParams(-1, -2))
        ll.addView(fc)
        ll.addView(del)
        AlertDialog.Builder(this)
            .setTitle("Texto reconocido")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("Insertar") { _, _ ->
                val color = strokes[0].color or 0xFF000000.toInt()
                val t = makeText(et.text.toString(), font, size, color, false, false, 0, box.left, box.top, max(120f, box.width() + 20f))
                cv.replaceWithText(strokes.map { it.id }.toSet(), t, del.isChecked)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- Imágenes ----------

    private fun pickImage() {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(Intent.createChooser(i, "Elegir imagen"), REQ_IMAGE) } catch (e: Exception) { toast("No hay app de galería") }
    }

    private fun openImageEditor(img: ImageItem) {
        val pi = cv.selPage
        ImageEditor(this, img) { name, w, h ->
            cv.replaceItem(pi, img, img.copy(file = name, h = img.w * h / max(1, w)))
        }.show()
    }

    private fun loadImage(uri: Uri): Triple<String, Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (opts.outWidth / sample > 4096 || opts.outHeight / sample > 4096) sample *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp: Bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: throw IOException("decode")
        val exif: Int? = try {
            contentResolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        } catch (e: Exception) {
            null
        }
        val orientation = exif ?: ExifInterface.ORIENTATION_NORMAL
        val deg = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val sc = min(1f, 2048f / max(bmp.width, bmp.height))
        if (deg != 0f || sc < 1f) {
            val m = Matrix()
            m.postScale(sc, sc)
            m.postRotate(deg)
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        val name = Store.saveImage(bmp)
        return Triple(name, bmp.width, bmp.height)
    }

    // ---------- Fuentes ----------

    private fun pickFont() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try { startActivityForResult(i, REQ_FONT) } catch (e: Exception) { toast("No hay explorador de archivos") }
    }

    private fun importFont(uri: Uri) {
        try {
            var name = "fuente.ttf"
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
            }
            val low = name.lowercase()
            if (!low.endsWith(".ttf") && !low.endsWith(".otf")) name += ".ttf"
            val f = File(Store.fontDir, File(name).name)
            contentResolver.openInputStream(uri)?.use { inp -> FileOutputStream(f).use { inp.copyTo(it) } }
            Typeface.createFromFile(f)
            toast("Fuente importada: ${f.nameWithoutExtension}")
            buildOptions()
        } catch (e: Exception) {
            toast("No se pudo importar la fuente (usa .ttf u .otf)")
        }
    }

    // ---------- Exportar ----------

    private fun safeName(): String = nb.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "libreta" }

    private fun createDoc(mime: String, name: String, req: Int) {
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name)
        try { startActivityForResult(i, req) } catch (e: Exception) { toast("No hay app para guardar archivos") }
    }

    private fun exportMenu() {
        val opts = arrayOf("PDF de toda la libreta", "Imagen PNG de la hoja actual", "Respaldo completo (.zip)")
        AlertDialog.Builder(this).setTitle("Exportar").setItems(opts) { _, w ->
            when (w) {
                0 -> createDoc("application/pdf", "${safeName()}.pdf", REQ_PDF)
                1 -> { pngPage = cv.currentPage(); createDoc("image/png", "${safeName()} - hoja ${pngPage + 1}.png", REQ_PNG) }
                2 -> createDoc("application/zip", "${safeName()}.zip", REQ_ZIP)
            }
        }.show()
    }

    private fun exportTo(uri: Uri, block: (OutputStream) -> Unit) {
        val wait = AlertDialog.Builder(this).setMessage("Exportando…").setCancelable(false).show()
        handler.postDelayed({
            val ok = try {
                contentResolver.openOutputStream(uri)?.use { block(it) }
                true
            } catch (e: Exception) {
                false
            }
            wait.dismiss()
            toast(if (ok) "Exportado" else "Error al exportar")
        }, 150)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQ_IMAGE -> Thread {
                val r = try { loadImage(uri) } catch (e: Exception) { null }
                runOnUiThread {
                    if (r == null) toast("No se pudo abrir la imagen")
                    else { selectTool(Tool.LASSO); cv.addImage(r.first, r.second, r.third) }
                }
            }.start()
            REQ_PDF -> { save(); exportTo(uri) { Exporter.pdf(nb, it) } }
            REQ_PNG -> exportTo(uri) { Exporter.png(nb.pages[pngPage.coerceIn(0, nb.pages.size - 1)], it) }
            REQ_ZIP -> { save(); exportTo(uri) { Exporter.backup(nb, it) } }
            REQ_FONT -> importFont(uri)
        }
    }

    // ---------- Hojas ----------

    private fun confirm(msg: String, f: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg).setPositiveButton("Sí") { _, _ -> f() }.setNegativeButton("Cancelar", null).show()
    }

    private fun rename() {
        val et = EditText(this).apply { setText(nb.title); isSingleLine = true; setSelection(text.length) }
        val box = FrameLayout(this).apply { setPadding(dp(20f), dp(8f), dp(20f), 0); addView(et) }
        AlertDialog.Builder(this).setTitle("Nombre de la libreta").setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) { nb.title = t; titleView.text = t; nb.modified = true }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun formatDialog(indices: List<Int>) {
        if (indices.isEmpty()) return
        val p = nb.pages[indices[0]]
        val form = FormatForm(this, p.size, p.landscape, p.template, p.paper)
        val box = FrameLayout(this).apply { setPadding(dp(20f), dp(8f), dp(20f), 0); addView(form.view) }
        AlertDialog.Builder(this)
            .setTitle(if (indices.size == 1) "Formato de la hoja ${indices[0] + 1}" else "Formato de todas las hojas")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Aplicar") { _, _ -> cv.setFormat(indices, form.size(), form.landscape(), form.template(), form.paper()) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun pageMenu(pi: Int) {
        if (pi !in nb.pages.indices) return
        val opts = arrayOf(
            "Agregar hoja después", "Agregar hoja antes", "Duplicar hoja",
            "Formato de esta hoja…", "Formato de todas las hojas…",
            "Mover hacia arriba", "Mover hacia abajo",
            "Ajustar al ancho", "Ver hoja completa",
            "Desbloquear todo en esta hoja", "Limpiar hoja", "Eliminar hoja"
        )
        AlertDialog.Builder(this).setTitle("Hoja ${pi + 1} de ${nb.pages.size}").setItems(opts) { _, w ->
            when (w) {
                0 -> cv.addPage(pi + 1, nb.pages[pi])
                1 -> cv.addPage(pi, nb.pages[pi])
                2 -> cv.duplicatePage(pi)
                3 -> formatDialog(listOf(pi))
                4 -> formatDialog(nb.pages.indices.toList())
                5 -> cv.movePage(pi, -1)
                6 -> cv.movePage(pi, 1)
                7 -> cv.fitWidth()
                8 -> cv.fitPage()
                9 -> cv.unlockAll(pi)
                10 -> confirm("¿Borrar todo el contenido de la hoja ${pi + 1}?") { cv.clearPage(pi) }
                11 -> confirm("¿Eliminar la hoja ${pi + 1}?") { cv.deletePage(pi) }
            }
        }.show()
    }

    private fun showPages() {
        val thumbs = HashMap<String, Bitmap>()
        var dlg: AlertDialog? = null
        val grid = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(150f)
            verticalSpacing = dp(14f)
            horizontalSpacing = dp(14f)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        grid.adapter = object : BaseAdapter() {
            override fun getCount(): Int = nb.pages.size
            override fun getItem(position: Int): Any = nb.pages[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val page = nb.pages[position]
                val ll = LinearLayout(this@EditorActivity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                val iv = ImageView(this@EditorActivity).apply {
                    adjustViewBounds = true
                    setBackgroundColor(Ui.LINE)
                    setPadding(1, 1, 1, 1)
                    setImageBitmap(thumbs.getOrPut(page.id) { Exporter.thumbnail(page, 240) })
                }
                ll.addView(iv, LinearLayout.LayoutParams(-1, -2))
                ll.addView(TextView(this@EditorActivity).apply { text = "${position + 1}"; gravity = Gravity.CENTER; setTextColor(Ui.MUTED) })
                return ll
            }
        }
        grid.setOnItemClickListener { _, _, p, _ -> cv.scrollToPage(p); dlg?.dismiss() }
        grid.setOnItemLongClickListener { _, _, p, _ -> dlg?.dismiss(); cv.scrollToPage(p); pageMenu(p); true }
        dlg = AlertDialog.Builder(this)
            .setTitle("Hojas (${nb.pages.size}) · mantén presionada una hoja para más opciones")
            .setView(grid)
            .setNegativeButton("Cerrar", null)
            .show()
    }

    // ---------- Ajustes ----------

    private fun settings() {
        val ll = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22f), dp(8f), dp(22f), 0) }
        fun section(t: String) = ll.addView(TextView(this).apply {
            text = t; textSize = 15f; setTextColor(Ui.ACCENT); setPadding(0, dp(14f), 0, dp(2f))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        section("Stylus y palma")
        val sMode = Ui.spinner(this, listOf(
            "Automático: al detectar el stylus, el dedo solo navega",
            "Solo el stylus dibuja (rechazo de palma total)",
            "Dedo y stylus dibujan"
        ), Prefs.stylusMode)
        ll.addView(Ui.labeled(this, "Quién dibuja", sMode))
        val sBtn = Ui.spinner(this, listOf("Borrador mientras se presiona", "Lazo mientras se presiona", "Sin acción"), Prefs.buttonAction)
        ll.addView(Ui.labeled(this, "Botón lateral del stylus", sBtn))
        val g0 = Prefs.pressureGamma
        val sensInit = (50f - 35f * (kotlin.math.ln(g0.toDouble()) / kotlin.math.ln(2.0)).toFloat()).roundToInt().coerceIn(0, 100)
        var sens = sensInit
        ll.addView(Ui.lseek(this, "Sensibilidad a la presión", sensInit, { "$it" }) { sens = it })
        var smooth = (Prefs.smoothing * 100f / 0.9f).roundToInt().coerceIn(0, 100)
        ll.addView(Ui.lseek(this, "Suavizado del trazo", smooth, { "$it" }) { smooth = it })
        val cHold = CheckBox(this).apply { text = "Dibujar y mantener para crear figuras perfectas"; isChecked = Prefs.holdShape }
        val cTap = CheckBox(this).apply { text = "Toque con 2 dedos = deshacer · 3 dedos = rehacer"; isChecked = Prefs.tapGestures }
        ll.addView(cHold)
        ll.addView(cTap)
        section("General")
        val cOn = CheckBox(this).apply { text = "Mantener la pantalla encendida"; isChecked = Prefs.keepScreenOn }
        ll.addView(cOn)
        val cDark = CheckBox(this).apply { text = "Modo oscuro (solo la interfaz; las hojas no cambian)"; isChecked = Ui.dark }
        ll.addView(cDark)
        val langs = listOf("es", "en", "pt", "fr")
        val sLang = Ui.spinner(this, listOf("Español", "English", "Português", "Français"), max(0, langs.indexOf(Prefs.inkLang)))
        ll.addView(Ui.labeled(this, "Idioma para convertir escritura a texto", sLang))
        AlertDialog.Builder(this)
            .setTitle("Ajustes")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("Listo") { _, _ ->
                Prefs.stylusMode = sMode.selectedItemPosition.coerceAtLeast(0)
                Prefs.buttonAction = sBtn.selectedItemPosition.coerceAtLeast(0)
                Prefs.pressureGamma = 2f.pow((50 - sens) / 35f)
                Prefs.smoothing = smooth / 100f * 0.9f
                Prefs.holdShape = cHold.isChecked
                Prefs.tapGestures = cTap.isChecked
                Prefs.keepScreenOn = cOn.isChecked
                Prefs.inkLang = langs[sLang.selectedItemPosition.coerceIn(0, langs.size - 1)]
                if (cOn.isChecked) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (cDark.isChecked != Ui.dark) toggleDark()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun toggleFullscreen() {
        fullscreen = !fullscreen
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (fullscreen) {
                c.hide(WindowInsets.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                c.show(WindowInsets.Type.systemBars())
            }
        } else {
            window.decorView.systemUiVisibility = if (fullscreen)
                (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
            else (if (Ui.dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && event.isCtrlPressed) {
            when (keyCode) {
                KeyEvent.KEYCODE_Z -> { if (event.isShiftPressed) cv.redo() else cv.undo(); return true }
                KeyEvent.KEYCODE_Y -> { cv.redo(); return true }
                KeyEvent.KEYCODE_C -> { cv.copySel(); return true }
                KeyEvent.KEYCODE_X -> { cv.cutSel(); return true }
                KeyEvent.KEYCODE_V -> { cv.paste(); return true }
                KeyEvent.KEYCODE_D -> { cv.duplicateSel(); return true }
            }
        }
        if ((keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL) && cv.selectedItems().isNotEmpty()) {
            cv.deleteSel()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
