package com.bets.notaspad

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val reqImport = 10
    private val reqCover = 11
    private val reqPdf = 12
    private var coverTarget: String? = null
    private var pendingCover: ((String) -> Unit)? = null
    private val thumbCache = HashMap<String, android.graphics.Bitmap>()
    private lateinit var grid: GridView
    private lateinit var empty: TextView
    private var metas: List<Store.Meta> = emptyList()

    private fun dp(v: Float) = Ui.dp(this, v)

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = metas.size
        override fun getItem(position: Int): Any = metas[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val m = metas[position]
            val ctx = this@MainActivity
            val ll = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(6f)) }
            val cover = CoverView(ctx).apply {
                style = m.style; color = m.cover; title = m.title; fixedHeight = dp(240f)
                elevation = dp(3f).toFloat()
                thumb = if (m.style == "pagina") loadCached("t:" + m.id + m.updated) { Store.thumb(m.id).let { f -> if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null } } else null
                image = if (m.style == "imagen" && m.image.isNotEmpty()) Store.bitmap(m.image) else null
            }
            ll.addView(cover, LinearLayout.LayoutParams(-1, -2))
            ll.addView(TextView(ctx).apply {
                text = m.title; textSize = 15f; setTextColor(Ui.INK); maxLines = 1
                ellipsize = TextUtils.TruncateAt.END; setPadding(dp(2f), dp(10f), 0, 0)
                typeface = Typeface.create(Ui.font, Typeface.BOLD)
            })
            ll.addView(TextView(ctx).apply {
                text = "${m.pages} ${if (m.pages == 1) "hoja" else "hojas"} · " + DateFormat.format("d MMM yyyy", m.updated)
                textSize = 12f; setTextColor(Ui.MUTED); setPadding(dp(2f), 0, 0, 0)
            })
            return ll
        }
    }

    private fun loadCached(key: String, f: () -> android.graphics.Bitmap?): android.graphics.Bitmap? {
        thumbCache[key]?.let { return it }
        val b = f() ?: return null
        thumbCache[key] = b
        return b
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        Prefs.init(this)
        BrushLib.init(this)
        Ui.applyTheme(this)
        super.onCreate(savedInstanceState)
        Ui.styleBars(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(28f), dp(22f), dp(24f), dp(14f))
        }
        head.addView(TextView(this).apply {
            text = "Mis libretas"; textSize = 30f; setTextColor(Ui.INK)
            typeface = Typeface.create(Ui.font, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(iconButton(this, Icon.MOON, if (Ui.dark) "Modo claro" else "Modo oscuro") { Prefs.darkUi = !Ui.dark; recreate() })
        head.addView(Ui.chip(this, "Abrir PDF") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf")
            try { startActivityForResult(i, reqPdf) } catch (e: Exception) { Toast.makeText(this, "No hay explorador de archivos", Toast.LENGTH_SHORT).show() }
        })
        head.addView(Ui.chip(this, "Importar respaldo") { importBackup() })
        head.addView(Ui.chip(this, "+ Nueva libreta") { newNotebook() }.also { Ui.setOn(this, it, true) })
        root.addView(head)

        val frame = FrameLayout(this)
        grid = GridView(this).apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(190f)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = dp(26f)
            horizontalSpacing = dp(22f)
            setPadding(dp(28f), dp(8f), dp(28f), dp(28f))
            clipToPadding = false
            adapter = this@MainActivity.adapter
        }
        empty = TextView(this).apply {
            text = "Aún no tienes libretas.\nToca «+ Nueva libreta» para empezar."
            textSize = 17f; setTextColor(Ui.MUTED); gravity = Gravity.CENTER
        }
        frame.addView(grid, FrameLayout.LayoutParams(-1, -1))
        frame.addView(empty, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        grid.setOnItemClickListener { _, _, p, _ -> open(metas[p].id) }
        grid.setOnItemLongClickListener { _, _, p, _ -> options(metas[p]); true }
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.darkUi != Ui.dark) { recreate(); return }
        refresh()
    }

    private fun refresh() {
        thumbCache.clear()
        metas = Store.metas()
        adapter.notifyDataSetChanged()
        empty.visibility = if (metas.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun open(id: String) {
        startActivity(Intent(this, EditorActivity::class.java).putExtra("id", id))
    }

    private fun coverRow(initial: Int, onPick: (Int) -> Unit): HorizontalScrollView {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        var current = initial
        fun fill() {
            row.removeAllViews()
            for (c in COVER_COLORS) {
                val d = ColorDot(this, c, c == current)
                d.setOnClickListener { current = c; onPick(c); fill() }
                row.addView(d)
            }
        }
        fill()
        return HorizontalScrollView(this).apply { addView(row) }
    }

    private fun newNotebook() {
        val ll = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22f), dp(8f), dp(22f), 0) }
        val title = EditText(this).apply { setText("Libreta ${metas.size + 1}"); isSingleLine = true; selectAll() }
        ll.addView(Ui.labeled(this, "Nombre", title))
        var cover = COVER_COLORS[metas.size % COVER_COLORS.size]
        var style = "liso"
        var image = ""
        val preview = CoverView(this).apply { this.style = style; color = cover; this.title = "Libreta ${metas.size + 1}"; fixedHeight = dp(150f) }
        val styleSp = Ui.spinner(this, Covers.styles.map { it.second }, Covers.styles.indexOfFirst { it.first == style })
        styleSp.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                style = Covers.styles[pos].first
                if (style == "imagen" && image.isEmpty()) {
                    pendingCover = { name -> image = name; preview.image = Store.bitmap(name); preview.invalidate() }
                    pickCoverImage()
                }
                preview.style = style; preview.invalidate()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
        ll.addView(Ui.labeled(this, "Color de portada", coverRow(cover) { cover = it; preview.color = it; preview.invalidate() }))
        val coverBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        coverBox.addView(Ui.labeled(this, "Diseño de portada", styleSp), LinearLayout.LayoutParams(0, -2, 1f))
        coverBox.addView(preview, LinearLayout.LayoutParams(dp(115f), -2).apply { leftMargin = dp(12f) })
        ll.addView(coverBox)
        val form = FormatForm(this, PaperSize.CARTA, false, Template.RAYA, PAPER_COLORS[0].second)
        ll.addView(form.view)
        AlertDialog.Builder(this)
            .setTitle("Nueva libreta")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("Crear") { _, _ ->
                val nb = Notebook(title = title.text.toString().trim().ifEmpty { "Libreta" }, cover = cover, coverStyle = style, coverImage = image)
                nb.pages.add(Page(size = form.size(), landscape = form.landscape(), template = form.template(), paper = form.paper()))
                Store.save(nb)
                open(nb.id)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun options(m: Store.Meta) {
        val opts = arrayOf("Abrir", "Renombrar", "Portada…", "Duplicar", "Eliminar")
        AlertDialog.Builder(this).setTitle(m.title).setItems(opts) { _, w ->
            when (w) {
                0 -> open(m.id)
                1 -> rename(m)
                2 -> recolor(m)
                3 -> {
                    val nb = Store.load(m.id)
                    if (nb != null) {
                        nb.id = newId()
                        nb.title = nb.title + " (copia)"
                        Store.save(nb)
                        refresh()
                    }
                }
                4 -> AlertDialog.Builder(this)
                    .setMessage("¿Eliminar «${m.title}»? No se puede deshacer.")
                    .setPositiveButton("Eliminar") { _, _ -> Store.delete(m.id); refresh() }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }.show()
    }

    private fun rename(m: Store.Meta) {
        val et = EditText(this).apply { setText(m.title); isSingleLine = true; selectAll() }
        val box = FrameLayout(this).apply { setPadding(dp(22f), dp(8f), dp(22f), 0); addView(et) }
        AlertDialog.Builder(this).setTitle("Renombrar").setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val nb = Store.load(m.id) ?: return@setPositiveButton
                val t = et.text.toString().trim()
                if (t.isNotEmpty()) { nb.title = t; Store.save(nb); refresh() }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun recolor(m: Store.Meta) {
        var cover = m.cover
        var style = m.style
        var image = m.image
        val ll = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22f), dp(8f), dp(22f), 0) }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val views = ArrayList<CoverView>()
        fun refreshViews() { for (v in views) { v.color = cover; v.alpha = if (v.style == style) 1f else 0.55f; v.invalidate() } }
        var row: LinearLayout? = null
        Covers.styles.forEachIndexed { i, st ->
            if (i % 5 == 0) { row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }; grid.addView(row) }
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(4f), dp(4f), dp(4f), dp(4f)) }
            val cvw = CoverView(this).apply {
                this.style = st.first; color = cover; title = m.title; fixedHeight = dp(110f)
                thumb = if (st.first == "pagina") Store.thumb(m.id).let { f -> if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null } else null
                this.image = if (image.isNotEmpty()) Store.bitmap(image) else null
                setOnClickListener {
                    style = st.first
                    if (style == "imagen") {
                        pendingCover = { name -> image = name; for (v in views) if (v.style == "imagen") { v.image = Store.bitmap(name); v.invalidate() } }
                        pickCoverImage()
                    }
                    refreshViews()
                }
            }
            views.add(cvw)
            cell.addView(cvw, LinearLayout.LayoutParams(dp(84f), -2))
            cell.addView(TextView(this).apply { text = st.second; textSize = 11f; setTextColor(Ui.MUTED); gravity = Gravity.CENTER })
            row?.addView(cell)
        }
        refreshViews()
        ll.addView(Ui.labeled(this, "Color", coverRow(cover) { cover = it; refreshViews() }))
        ll.addView(HorizontalScrollView(this).apply { addView(grid) })
        AlertDialog.Builder(this).setTitle("Portada de «${m.title}»").setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("Guardar") { _, _ ->
                val nb = Store.load(m.id) ?: return@setPositiveButton
                nb.cover = cover
                nb.coverStyle = style
                nb.coverImage = image
                Store.save(nb)
                refresh()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun pickCoverImage() {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(Intent.createChooser(i, "Imagen de portada"), reqCover) } catch (e: Exception) { Toast.makeText(this, "No hay galería", Toast.LENGTH_SHORT).show() }
    }

    private fun importBackup() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try { startActivityForResult(i, reqImport) } catch (e: Exception) { Toast.makeText(this, "No hay explorador de archivos", Toast.LENGTH_SHORT).show() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == reqPdf) {
            var title = "PDF"
            try {
                contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) title = (c.getString(idx) ?: title).removeSuffix(".pdf").removeSuffix(".PDF")
                }
            } catch (e: Exception) {}
            val wait = AlertDialog.Builder(this).setMessage("Abriendo PDF…").setCancelable(false).show()
            Thread {
                val nb = try { PdfImport.create(this, uri, title) } catch (e: Exception) { null }
                runOnUiThread {
                    wait.dismiss()
                    if (nb == null) Toast.makeText(this, "No se pudo abrir el PDF (¿tiene contraseña?)", Toast.LENGTH_LONG).show()
                    else open(nb.id)
                }
            }.start()
            return
        }
        if (requestCode == reqCover) {
            val bmp = ImageLoad.load(this, uri, 1400)
            if (bmp == null) { Toast.makeText(this, "No se pudo abrir la imagen", Toast.LENGTH_SHORT).show(); return }
            val name = Store.saveImage(bmp)
            pendingCover?.invoke(name)
            pendingCover = null
            return
        }
        if (requestCode != reqImport) return
        val nb = try { contentResolver.openInputStream(uri)?.use { Exporter.restore(it) } } catch (e: Exception) { null }
        Toast.makeText(this, if (nb != null) "Libreta importada" else "El archivo no es un respaldo válido", Toast.LENGTH_SHORT).show()
        refresh()
    }
}
