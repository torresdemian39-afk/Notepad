package com.bets.notaspad

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object BgRemove {
    private fun dist(a: Int, b: Int): Int {
        val dr = Color.red(a) - Color.red(b)
        val dg = Color.green(a) - Color.green(b)
        val db = Color.blue(a) - Color.blue(b)
        return sqrt((dr * dr + dg * dg + db * db).toDouble()).toInt()
    }

    /** Relleno por inundación desde las semillas; los píxeles parecidos se vuelven transparentes. */
    fun flood(bmp: Bitmap, seeds: IntArray, tol: Int) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val removed = BooleanArray(w * h)
        val queue = IntArray(w * h)
        for (seed in seeds) {
            if (seed < 0 || seed >= px.size || removed[seed]) continue
            val ref = px[seed]
            var head = 0
            var tail = 0
            queue[tail++] = seed
            removed[seed] = true
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                var j = i - 1
                if (x > 0 && !removed[j] && (Color.alpha(px[j]) < 16 || dist(px[j], ref) <= tol)) { removed[j] = true; queue[tail++] = j }
                j = i + 1
                if (x < w - 1 && !removed[j] && (Color.alpha(px[j]) < 16 || dist(px[j], ref) <= tol)) { removed[j] = true; queue[tail++] = j }
                j = i - w
                if (y > 0 && !removed[j] && (Color.alpha(px[j]) < 16 || dist(px[j], ref) <= tol)) { removed[j] = true; queue[tail++] = j }
                j = i + w
                if (y < h - 1 && !removed[j] && (Color.alpha(px[j]) < 16 || dist(px[j], ref) <= tol)) { removed[j] = true; queue[tail++] = j }
            }
        }
        for (i in px.indices) {
            if (removed[i]) { px[i] = 0; continue }
            val x = i % w
            val y = i / w
            val edge = (x > 0 && removed[i - 1]) || (x < w - 1 && removed[i + 1]) ||
                (y > 0 && removed[i - w]) || (y < h - 1 && removed[i + w])
            if (edge) px[i] = (px[i] and 0x00FFFFFF) or ((Color.alpha(px[i]) / 2) shl 24)
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    /** Fondo automático: parte de los bordes cuyo color se parece al color medio del borde. */
    fun auto(bmp: Bitmap, tol: Int) {
        val w = bmp.width
        val h = bmp.height
        val border = ArrayList<Int>()
        for (x in 0 until w) { border.add(x); border.add((h - 1) * w + x) }
        for (y in 0 until h) { border.add(y * w); border.add(y * w + w - 1) }
        var r = 0L; var g = 0L; var b = 0L
        for (i in border) {
            val c = bmp.getPixel(i % w, i / w)
            r += Color.red(c); g += Color.green(c); b += Color.blue(c)
        }
        val n = max(1, border.size)
        val avg = Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        val seeds = border.filter { dist(bmp.getPixel(it % w, it / w), avg) <= tol * 2 }.toIntArray()
        flood(bmp, seeds, tol)
    }
}

class ImageEditor(
    private val act: Activity,
    item: ImageItem,
    private val onSave: (String, Int, Int) -> Unit
) {
    private val dialog = Dialog(act, if (Ui.dark) android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen else android.R.style.Theme_DeviceDefault_Light_NoActionBar_Fullscreen)
    private var work: Bitmap
    private var orig: Bitmap?
    private val undo = ArrayList<Pair<Bitmap, Bitmap?>>()
    /** 0 varita, 1 borrar, 2 restaurar, 3 recortar */
    private var mode = 0
    private var tol = 40
    private var brush = 24f
    private lateinit var ev: EditView
    private lateinit var status: TextView
    private val modeChips = ArrayList<TextView>()

    init {
        val src = Store.bitmap(item.file) ?: Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        work = src.copy(Bitmap.Config.ARGB_8888, true)
        val o = Store.bitmap(item.orig)
        orig = if (o != null && o.width == work.width && o.height == work.height) o else null
    }

    private fun chip(t: String, f: () -> Unit) = Ui.chip(act, t, f)

    fun show() {
        val root = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }
        val pad = Ui.dp(act, 8f)
        val bar1 = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(pad, pad, pad, 0) }
        bar1.addView(chip("Cancelar") { dialog.dismiss() })
        bar1.addView(TextView(act).apply {
            text = "Editar imagen"; textSize = 17f; setTextColor(Ui.INK); setPadding(pad * 2, 0, pad * 2, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bar1.addView(chip("Deshacer") { undoStep() })
        bar1.addView(chip("Guardar") { save() }.also { Ui.setOn(act, it, true) })
        root.addView(bar1)

        val bar2 = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(pad, 0, pad, 0) }
        bar2.addView(chip("Quitar fondo (IA)") { aiRemove() })
        bar2.addView(chip("Quitar fondo (color)") { pushUndo(); BgRemove.auto(work, tol); ev.invalidate() })
        bar2.addView(Ui.sep(act))
        val labels = listOf("Varita mágica", "Borrador", "Restaurar", "Recortar")
        labels.forEachIndexed { i, l ->
            val c = chip(l) { setMode(i) }
            modeChips.add(c)
            bar2.addView(c)
        }
        bar2.addView(chip("Aplicar recorte") { applyCrop() })
        bar2.addView(Ui.sep(act))
        bar2.addView(Ui.seek(act, "Tolerancia", 4f, 160f, tol.toFloat(), { "${it.toInt()}" }) { tol = it.toInt() })
        bar2.addView(Ui.seek(act, "Pincel", 4f, 120f, brush, { "${it.toInt()}" }) { brush = it })
        root.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(bar2) })

        status = Ui.hint(act, "Toca el fondo con la varita para borrarlo. Usa «Restaurar» para recuperar partes.")
        root.addView(status)
        ev = EditView(act)
        root.addView(ev, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog.setContentView(root)
        setMode(0)
        dialog.show()
    }

    private fun setMode(m: Int) {
        if (m == 2 && orig == null) {
            Toast.makeText(act, "No hay original con el mismo tamaño para restaurar", Toast.LENGTH_SHORT).show()
            return
        }
        mode = m
        modeChips.forEachIndexed { i, c -> Ui.setOn(act, c, i == m) }
        if (::ev.isInitialized) { ev.cropR = null; ev.invalidate() }
    }

    private fun pushUndo() {
        undo.add(Pair(work.copy(Bitmap.Config.ARGB_8888, true), orig))
        if (undo.size > 8) undo.removeAt(0)
    }

    private fun undoStep() {
        if (undo.isEmpty()) return
        val p = undo.removeAt(undo.size - 1)
        work = p.first
        orig = p.second
        ev.invalidate()
    }

    private fun aiRemove() {
        status.text = "Analizando imagen… (la primera vez puede descargar el modelo)"
        try {
            val options = SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
            val seg = SubjectSegmentation.getClient(options)
            seg.process(InputImage.fromBitmap(work, 0))
                .addOnSuccessListener { res ->
                    val fg = res.foregroundBitmap
                    if (fg != null) {
                        pushUndo()
                        work = fg.copy(Bitmap.Config.ARGB_8888, true)
                        status.text = "Fondo eliminado. Ajusta con Borrador o Restaurar."
                        ev.invalidate()
                    } else {
                        status.text = "No se encontró un objeto principal. Prueba «Quitar fondo (color)»."
                    }
                    seg.close()
                }
                .addOnFailureListener { e ->
                    status.text = "IA no disponible (${e.message ?: "requiere Google Play y conexión la primera vez"}). Usa «Quitar fondo (color)» o la varita."
                    seg.close()
                }
        } catch (e: Exception) {
            status.text = "IA no disponible en este equipo. Usa «Quitar fondo (color)» o la varita."
        }
    }

    private fun applyCrop() {
        val r = ev.cropR ?: run { Toast.makeText(act, "Elige «Recortar» y arrastra un rectángulo", Toast.LENGTH_SHORT).show(); return }
        val l = r.left.toInt().coerceIn(0, work.width - 1)
        val t = r.top.toInt().coerceIn(0, work.height - 1)
        val w = (r.width().toInt()).coerceIn(1, work.width - l)
        val h = (r.height().toInt()).coerceIn(1, work.height - t)
        if (w < 4 || h < 4) return
        pushUndo()
        work = Bitmap.createBitmap(work, l, t, w, h).copy(Bitmap.Config.ARGB_8888, true)
        val o = orig
        orig = if (o != null) Bitmap.createBitmap(o, l, t, w, h) else null
        ev.cropR = null
        ev.invalidate()
    }

    private fun save() {
        val name = Store.saveImage(work)
        onSave(name, work.width, work.height)
        dialog.dismiss()
    }

    @SuppressLint("ViewConstructor")
    private inner class EditView(ctx: Context) : View(ctx) {
        val dst = RectF()
        var cropR: RectF? = null
        private var cropX = 0f
        private var cropY = 0f
        private var lastBx = 0f
        private var lastBy = 0f
        private var cursorX = -1f
        private var cursorY = -1f
        private val checker: Paint

        init {
            val t = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            t.setPixel(0, 0, Color.rgb(225, 225, 225)); t.setPixel(1, 1, Color.rgb(225, 225, 225))
            t.setPixel(1, 0, Color.WHITE); t.setPixel(0, 1, Color.WHITE)
            val sh = BitmapShader(t, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            val m = Matrix()
            val s = 10f * resources.displayMetrics.density
            m.setScale(s, s)
            sh.setLocalMatrix(m)
            checker = Paint().apply { shader = sh }
        }

        private fun layoutDst() {
            val pad = 24f * resources.displayMetrics.density
            val aw = width - 2 * pad
            val ah = height - 2 * pad
            val s = min(aw / work.width, ah / work.height)
            val w = work.width * s
            val h = work.height * s
            dst.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f)
        }

        override fun onDraw(c: Canvas) {
            layoutDst()
            c.drawRect(dst, checker)
            c.drawBitmap(work, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            val k = dst.width() / work.width
            val cr = cropR
            if (cr != null) {
                val r = RectF(dst.left + cr.left * k, dst.top + cr.top * k, dst.left + cr.right * k, dst.top + cr.bottom * k)
                val dim = Paint().apply { color = Color.argb(110, 0, 0, 0) }
                c.drawRect(dst.left, dst.top, dst.right, r.top, dim)
                c.drawRect(dst.left, r.bottom, dst.right, dst.bottom, dim)
                c.drawRect(dst.left, r.top, r.left, r.bottom, dim)
                c.drawRect(r.right, r.top, dst.right, r.bottom, dim)
                c.drawRect(r, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * resources.displayMetrics.density; color = Color.WHITE })
            }
            if ((mode == 1 || mode == 2) && cursorX >= 0f) {
                c.drawCircle(cursorX, cursorY, brush * resources.displayMetrics.density / 2f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * resources.displayMetrics.density; color = Ui.ACCENT })
            }
        }

        private fun bx(x: Float) = (x - dst.left) / dst.width() * work.width
        private fun by(y: Float) = (y - dst.top) / dst.height() * work.height

        private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, erase: Boolean) {
            val r = brush * resources.displayMetrics.density / (dst.width() / work.width) / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = r * 2f; strokeCap = Paint.Cap.ROUND
            }
            if (erase) {
                p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            } else {
                val o = orig ?: return
                p.shader = BitmapShader(o, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val c = Canvas(work)
            if (x0 == x1 && y0 == y1) c.drawPoint(x0, y0, p) else c.drawLine(x0, y0, x1, y1, p)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            val x = bx(e.x)
            val y = by(e.y)
            when (mode) {
                0 -> if (e.actionMasked == MotionEvent.ACTION_UP) {
                    val ix = x.toInt()
                    val iy = y.toInt()
                    if (ix in 0 until work.width && iy in 0 until work.height) {
                        pushUndo()
                        BgRemove.flood(work, intArrayOf(iy * work.width + ix), tol)
                        invalidate()
                    }
                }
                1, 2 -> {
                    cursorX = e.x; cursorY = e.y
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { pushUndo(); stroke(x, y, x, y, mode == 1); lastBx = x; lastBy = y }
                        MotionEvent.ACTION_MOVE -> { stroke(lastBx, lastBy, x, y, mode == 1); lastBx = x; lastBy = y }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cursorX = -1f
                    }
                    invalidate()
                }
                3 -> {
                    val cx = x.coerceIn(0f, work.width.toFloat())
                    val cy = y.coerceIn(0f, work.height.toFloat())
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) { cropX = cx; cropY = cy }
                    cropR = RectF(min(cropX, cx), min(cropY, cy), max(cropX, cx), max(cropY, cy))
                    invalidate()
                }
            }
            return true
        }
    }
}
