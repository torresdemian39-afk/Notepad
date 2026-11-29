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
            val cover = FrameLayout(ctx).apply {
                background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(m.cover) }
                setPadding(dp(16f), dp(8f), dp(8f), dp(8f))
                elevation = dp(3f).toFloat()
            }
            val iv = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
            val f = Store.thumb(m.id)
            if (f.exists()) iv.setImageBitmap(BitmapFactory.decodeFile(f.absolutePath))
            cover.addView(iv, FrameLayout.LayoutParams(-1, dp(230f)))
            ll.addView(cover, LinearLayout.LayoutParams(-1, -2))
            ll.addView(TextView(ctx).apply {
                text = m.title; textSize = 15f; setTextColor(Ui.INK); maxLines = 1
                ellipsize = TextUtils.TruncateAt.END; setPadding(dp(2f), dp(10f), 0, 0)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            ll.addView(TextView(ctx).apply {
                text = "${m.pages} ${if (m.pages == 1) "hoja" else "hojas"} · " + DateFormat.format("d MMM yyyy", m.updated)
                textSize = 12f; setTextColor(Ui.MUTED); setPadding(dp(2f), 0, 0, 0)
            })
            return ll
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        Prefs.init(this)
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
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(iconButton(this, Icon.MOON, if (Ui.dark) "Modo claro" else "Modo oscuro") { Prefs.darkUi = !Ui.dark; recreate() })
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
        ll.addView(Ui.labeled(this, "Color de portada", coverRow(cover) { cover = it }))
        val form = FormatForm(this, PaperSize.CARTA, false, Template.RAYA, PAPER_COLORS[0].second)
        ll.addView(form.view)
        AlertDialog.Builder(this)
            .setTitle("Nueva libreta")
            .setView(ScrollView(this).apply { addView(ll) })
            .setPositiveButton("Crear") { _, _ ->
                val nb = Notebook(title = title.text.toString().trim().ifEmpty { "Libreta" }, cover = cover)
                nb.pages.add(Page(size = form.size(), landscape = form.landscape(), template = form.template(), paper = form.paper()))
                Store.save(nb)
                open(nb.id)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun options(m: Store.Meta) {
        val opts = arrayOf("Abrir", "Renombrar", "Color de portada", "Duplicar", "Eliminar")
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
        val box = FrameLayout(this).apply { setPadding(dp(22f), dp(8f), dp(22f), 0); addView(coverRow(cover) { cover = it }) }
        AlertDialog.Builder(this).setTitle("Color de portada").setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                val nb = Store.load(m.id) ?: return@setPositiveButton
                nb.cover = cover
                Store.save(nb)
                refresh()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun importBackup() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        try { startActivityForResult(i, reqImport) } catch (e: Exception) { Toast.makeText(this, "No hay explorador de archivos", Toast.LENGTH_SHORT).show() }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != reqImport || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val nb = try { contentResolver.openInputStream(uri)?.use { Exporter.restore(it) } } catch (e: Exception) { null }
        Toast.makeText(this, if (nb != null) "Libreta importada" else "El archivo no es un respaldo válido", Toast.LENGTH_SHORT).show()
        refresh()
    }
}
