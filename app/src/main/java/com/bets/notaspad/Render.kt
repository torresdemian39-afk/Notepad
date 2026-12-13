package com.bets.notaspad

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object Fonts {
    val builtIn: List<Pair<String, String>> = listOf(
        "Sans" to "sans-serif",
        "Sans medio" to "sans-serif-medium",
        "Sans ligera" to "sans-serif-light",
        "Sans condensada" to "sans-serif-condensed",
        "Serif" to "serif",
        "Monoespaciada" to "monospace",
        "Serif mono" to "serif-monospace",
        "Casual" to "casual",
        "Cursiva" to "cursive",
        "Versalitas" to "sans-serif-smallcaps"
    )
    private val cache = HashMap<String, Typeface>()

    fun all(): List<Pair<String, String>> = builtIn + Store.fontFiles().map { it.nameWithoutExtension to "file:" + it.name }

    fun name(key: String): String = all().firstOrNull { it.second == key }?.first ?: "Sans"

    fun typeface(key: String, bold: Boolean, italic: Boolean): Typeface {
        val base = cache.getOrPut(key) {
            try {
                if (key.startsWith("file:")) Typeface.createFromFile(File(Store.fontDir, key.removePrefix("file:")))
                else Typeface.create(key, Typeface.NORMAL)
            } catch (e: Exception) {
                Typeface.DEFAULT
            }
        }
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return if (style == Typeface.NORMAL) base else Typeface.create(base, style)
    }
}

object Render {

    /**
     * hide: objetos que no se graban (se dibujan aparte mientras se arrastran).
     * sync: renderiza el PDF de fondo en este momento (exportar/miniaturas) en vez de pedirlo en segundo plano.
     */
    fun drawPage(c: Canvas, page: Page, ids: Set<String>? = null, xf: Matrix? = null, hide: Set<String>? = null, sync: Boolean = false) {
        val bg = Paint()
        bg.color = page.paper
        c.drawRect(0f, 0f, page.w, page.h, bg)
        if (page.pdf.isNotEmpty()) {
            val bmp = PdfPages.get(page, sync)
            if (bmp != null) c.drawBitmap(bmp, null, RectF(0f, 0f, page.w, page.h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        drawTemplate(c, page)
        val dark = page.isDark()
        var nodes: HashMap<String, NodeItem>? = null
        for (item in page.items) if (item is NodeItem) {
            val m = nodes ?: HashMap<String, NodeItem>().also { nodes = it }
            m[item.id] = item
        }
        val first = page.layers[0].id
        val known = HashSet<String>()
        for (l in page.layers) known.add(l.id)
        for (layer in page.layers) {
            if (!layer.visible) continue
            val faded = layer.opacity < 0.995f
            if (faded) c.saveLayerAlpha(0f, 0f, page.w, page.h, (layer.opacity * 255).toInt().coerceIn(0, 255))
            for (pass in 0..1) {
                for (item in page.items) {
                    val lid = if (item.layer.isNotEmpty() && item.layer in known) item.layer else first
                    if (lid != layer.id) continue
                    if ((item is LinkItem) != (pass == 0)) continue
                    if (hide != null && hide.contains(item.id)) continue
                    if (item is LinkItem) {
                        drawLink(c, item, nodes, ids, xf)
                    } else if (xf != null && ids != null && ids.contains(item.id)) {
                        c.save(); c.concat(xf); drawItem(c, item, dark); c.restore()
                    } else {
                        drawItem(c, item, dark)
                    }
                }
            }
            if (faded) c.restore()
        }
    }

    /** Calcula los extremos del conector a partir de los nodos (siguiendo un arrastre en curso). */
    fun linkEnds(l: LinkItem, nodes: Map<String, NodeItem>?, ids: Set<String>?, xf: Matrix?): Boolean {
        if (nodes == null) return false
        val a = nodes[l.from] ?: return false
        val b = nodes[l.to] ?: return false
        val pa = floatArrayOf(a.cx, a.cy)
        val pb = floatArrayOf(b.cx, b.cy)
        var sa = 1f
        var sb = 1f
        if (xf != null && ids != null) {
            if (ids.contains(a.id)) { xf.mapPoints(pa); sa = matrixScale(xf) }
            if (ids.contains(b.id)) { xf.mapPoints(pb); sb = matrixScale(xf) }
        }
        val dx = pb[0] - pa[0]
        val dy = pb[1] - pa[1]
        val d = hypot(dx, dy)
        if (d < 1f) return false
        fun edge(hw: Float, hh: Float): Float {
            val tx = if (abs(dx) > 0.001f) hw / abs(dx) else Float.MAX_VALUE
            val ty = if (abs(dy) > 0.001f) hh / abs(dy) else Float.MAX_VALUE
            return min(tx, ty)
        }
        val ta = edge(a.w * sa / 2f + 3f, a.h * sa / 2f + 3f)
        val tb = edge(b.w * sb / 2f + 3f, b.h * sb / 2f + 3f)
        l.ex0 = pa[0] + dx * ta; l.ey0 = pa[1] + dy * ta
        l.ex1 = pb[0] - dx * tb; l.ey1 = pb[1] - dy * tb
        l.resetBounds()
        return true
    }

    fun drawLink(c: Canvas, l: LinkItem, nodes: Map<String, NodeItem>?, ids: Set<String>?, xf: Matrix?) {
        if (!linkEnds(l, nodes, ids, xf)) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = l.color; style = Paint.Style.STROKE; strokeWidth = l.width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        c.drawLine(l.ex0, l.ey0, l.ex1, l.ey1, p)
        if (l.arrow) {
            val a = atan2(l.ey1 - l.ey0, l.ex1 - l.ex0)
            val len = max(8f, l.width * 4f)
            val path = Path()
            path.moveTo(l.ex1 - len * cos(a - 0.45f), l.ey1 - len * sin(a - 0.45f))
            path.lineTo(l.ex1, l.ey1)
            path.lineTo(l.ex1 - len * cos(a + 0.45f), l.ey1 - len * sin(a + 0.45f))
            c.drawPath(path, p)
        }
    }

    fun drawItem(c: Canvas, item: Item, dark: Boolean) {
        when (item) {
            is StrokeItem -> Brushes.draw(c, item, dark)
            is ShapeItem -> drawShape(c, item)
            is ImageItem -> drawImage(c, item)
            is TextItem -> drawText(c, item)
            is StickyItem -> drawSticky(c, item)
            is TableItem -> drawTable(c, item)
            is TapeItem -> drawTape(c, item)
            is NodeItem -> drawNode(c, item)
            is LinkItem -> {}
        }
    }

    private fun layoutFor(text: String, size: Float, color: Int, font: String, width: Int, align: Layout.Alignment, bold: Boolean = false): StaticLayout {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.textSize = max(1f, size)
        tp.color = color
        tp.isSubpixelText = true
        tp.typeface = Fonts.typeface(font, bold, false)
        return StaticLayout.Builder.obtain(text, 0, text.length, tp, max(4, width))
            .setAlignment(align).setLineSpacing(0f, 1.08f).setIncludePad(false).build()
    }

    private fun drawSticky(c: Canvas, s: StickyItem) {
        c.save()
        c.rotate(s.rot, s.cx, s.cy)
        val l = s.cx - s.w / 2f; val t = s.cy - s.h / 2f; val r = s.cx + s.w / 2f; val b = s.cy + s.h / 2f
        val fold = min(s.w, s.h) * 0.14f
        c.drawRect(l + 2f, t + 3f, r + 2f, b + 3f, Paint().apply { color = Color.argb(40, 0, 0, 0) })
        val body = Path()
        body.moveTo(l, t); body.lineTo(r, t); body.lineTo(r, b - fold); body.lineTo(r - fold, b); body.lineTo(l, b); body.close()
        c.drawPath(body, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color })
        val corner = Path()
        corner.moveTo(r, b - fold); corner.lineTo(r - fold, b - fold); corner.lineTo(r - fold, b); corner.close()
        c.drawPath(corner, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Brushes.blend(s.color, Color.BLACK, 0.18f) })
        val pad = max(4f, s.w * 0.07f)
        val lay = (s.cache as? StaticLayout) ?: layoutFor(s.text, s.size, s.textColor, s.font, (s.w - pad * 2).toInt(), Layout.Alignment.ALIGN_NORMAL).also { s.cache = it }
        c.save()
        c.clipRect(l, t, r, b)
        c.translate(l + pad, t + pad)
        lay.draw(c)
        c.restore()
        c.restore()
    }

    private fun drawTable(c: Canvas, tb: TableItem) {
        c.save()
        c.rotate(tb.rot, tb.cx, tb.cy)
        val l = tb.cx - tb.w / 2f; val t = tb.cy - tb.h / 2f
        val cw = tb.w / tb.cols
        val rh = tb.h / tb.rows
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tb.lineColor; style = Paint.Style.STROKE; strokeWidth = max(0.6f, tb.size * 0.07f) }
        c.drawRect(l, t, l + tb.w, t + tb.h, Paint().apply { color = Color.argb(235, 255, 255, 255) })
        if (tb.header && Color.alpha(tb.headColor) > 0) c.drawRect(l, t, l + tb.w, t + rh, Paint().apply { color = tb.headColor })
        @Suppress("UNCHECKED_CAST")
        val lays: Array<StaticLayout?> = (tb.cache as? Array<StaticLayout?>) ?: arrayOfNulls<StaticLayout>(tb.rows * tb.cols).also { tb.cache = it }
        val pad = max(2f, tb.size * 0.35f)
        for (r in 0 until tb.rows) for (col in 0 until tb.cols) {
            val txt = tb.cell(r, col)
            if (txt.isEmpty()) continue
            val idx = r * tb.cols + col
            val lay = lays[idx] ?: layoutFor(txt, tb.size, tb.textColor, "sans-serif", (cw - pad * 2).toInt(), Layout.Alignment.ALIGN_NORMAL, tb.header && r == 0).also { lays[idx] = it }
            c.save()
            c.clipRect(l + col * cw, t + r * rh, l + (col + 1) * cw, t + (r + 1) * rh)
            c.translate(l + col * cw + pad, t + r * rh + max(pad, (rh - lay.height) / 2f))
            lay.draw(c)
            c.restore()
        }
        for (r in 0..tb.rows) c.drawLine(l, t + r * rh, l + tb.w, t + r * rh, line)
        for (col in 0..tb.cols) c.drawLine(l + col * cw, t, l + col * cw, t + tb.h, line)
        c.restore()
    }

    private fun drawTape(c: Canvas, tp: TapeItem) {
        val len = hypot(tp.x1 - tp.x0, tp.y1 - tp.y0)
        if (len < 1f) return
        val ang = Math.toDegrees(atan2((tp.y1 - tp.y0).toDouble(), (tp.x1 - tp.x0).toDouble())).toFloat()
        c.save()
        c.translate(tp.x0, tp.y0)
        c.rotate(ang)
        @Suppress("UNCHECKED_CAST")
        val cached = tp.cache as? Array<Path>
        val paths: Array<Path> = cached ?: tapePaths(tp, len).also { tp.cache = it }
        c.drawPath(paths[0], Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tp.color; alpha = (Color.alpha(tp.color) * 0.82f).toInt() })
        val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 255, 255, 255) }
        c.drawPath(paths[1], pp)
        c.restore()
    }

    /** Contorno de la cinta y su patrón ya recortado (se calcula una sola vez). */
    private fun tapePaths(tp: TapeItem, len: Float): Array<Path> {
        val outline = Path()
        val stroke = Path()
        val c = PathCanvas(stroke)
        drawTapeInto(c, tp, len, outline)
        val pat = c.fillPath()
        pat.op(outline, Path.Op.INTERSECT)
        return arrayOf(outline, pat)
    }

    /** Lienzo mínimo que convierte líneas/círculos del patrón en un Path relleno. */
    private class PathCanvas(val target: Path) {
        var strokeWidth = 1f
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
            val d = hypot(x1 - x0, y1 - y0)
            if (d < 1e-3f) return
            val nx = -(y1 - y0) / d * strokeWidth / 2f
            val ny = (x1 - x0) / d * strokeWidth / 2f
            target.moveTo(x0 + nx, y0 + ny); target.lineTo(x1 + nx, y1 + ny); target.lineTo(x1 - nx, y1 - ny); target.lineTo(x0 - nx, y0 - ny); target.close()
        }
        fun dot(x: Float, y: Float, r: Float) = target.addCircle(x, y, r, Path.Direction.CW)
        fun fillPath(): Path = target.apply { fillType = Path.FillType.WINDING }
    }

    private fun drawTapeInto(pc: PathCanvas, tp: TapeItem, len: Float, path: Path) {
        val hw = tp.width / 2f
        val teeth = max(3, (tp.width / 4f).toInt())
        path.moveTo(0f, -hw)
        path.lineTo(len, -hw)
        for (i in 1..teeth) path.lineTo(len + (if (i % 2 == 1) 2.5f else 0f), -hw + tp.width * i / teeth)
        path.lineTo(0f, hw)
        for (i in 1..teeth) path.lineTo(if (i % 2 == 1) -2.5f else 0f, hw - tp.width * i / teeth)
        path.close()
        pc.strokeWidth = max(1f, tp.width * 0.12f)
        when (tp.pattern) {
            1 -> { var x = -tp.width; while (x < len + tp.width) { pc.line(x, hw, x + tp.width, -hw); x += tp.width * 0.45f } }
            2 -> {
                val st = tp.width * 0.33f
                var x = st / 2f
                var row = 0
                while (x < len) {
                    var y = -hw + st / 2f + (if (row % 2 == 0) 0f else st / 2f)
                    while (y < hw) { pc.dot(x, y, st * 0.17f); y += st }
                    x += st; row++
                }
            }
            3 -> {
                pc.strokeWidth = max(0.6f, tp.width * 0.05f)
                val st = tp.width / 4f
                var x = 0f
                while (x < len) { pc.line(x, -hw, x, hw); x += st }
                var y = -hw
                while (y < hw) { pc.line(0f, y, len, y); y += st }
            }
            4 -> {
                val st = tp.width * 0.4f
                var x = 0f
                var px = 0f
                var py = 0f
                var up = true
                while (x < len) { x += st; val ny = if (up) -hw * 0.45f else hw * 0.45f; pc.line(px, py, x, ny); px = x; py = ny; up = !up }
            }
            else -> {}
        }
    }

    private fun drawNode(c: Canvas, nd: NodeItem) {
        c.save()
        c.rotate(nd.rot, nd.cx, nd.cy)
        val r = RectF(nd.cx - nd.w / 2f, nd.cy - nd.h / 2f, nd.cx + nd.w / 2f, nd.cy + nd.h / 2f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = nd.fill }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = nd.stroke; style = Paint.Style.STROKE; strokeWidth = max(1f, nd.size * 0.1f) }
        when (nd.shape) {
            1 -> { c.drawOval(r, fill); c.drawOval(r, stroke) }
            2 -> { c.drawRect(r, fill); c.drawRect(r, stroke) }
            3 -> { val rr = r.height() / 2f; c.drawRoundRect(r, rr, rr, fill); c.drawRoundRect(r, rr, rr, stroke) }
            else -> { val rr = min(r.width(), r.height()) * 0.18f; c.drawRoundRect(r, rr, rr, fill); c.drawRoundRect(r, rr, rr, stroke) }
        }
        val pad = nd.size * 0.6f
        val lay = (nd.cache as? StaticLayout) ?: layoutFor(nd.text, nd.size, nd.textColor, "sans-serif-medium", (nd.w - pad * 2).toInt(), Layout.Alignment.ALIGN_CENTER).also { nd.cache = it }
        c.save()
        c.clipRect(r)
        c.translate(r.left + pad, nd.cy - lay.height / 2f)
        lay.draw(c)
        c.restore()
        c.restore()
    }

    private fun lp(color: Int, w: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = w
    }

    fun drawTemplate(c: Canvas, page: Page) {
        val w = page.w
        val h = page.h
        val dark = page.isDark()
        val main = if (dark) Color.argb(70, 255, 255, 255) else Color.argb(115, 120, 160, 215)
        val soft = if (dark) Color.argb(35, 255, 255, 255) else Color.argb(60, 120, 160, 215)
        val red = Color.argb(if (dark) 120 else 140, 230, 90, 90)
        val p = lp(main, 0.6f)
        val ps = lp(soft, 0.45f)
        val pr = lp(red, 0.7f)
        when (page.template) {
            Template.BLANCO -> {}
            Template.RAYA -> ruled(c, w, h, 7f * MM, 24f * MM, p, pr)
            Template.RAYA_ANGOSTA -> ruled(c, w, h, 5.5f * MM, 22f * MM, p, pr)
            Template.DOBLE_RAYA -> {
                var y = 22f * MM
                val m = 12f * MM
                while (y + 5f * MM < h - 10f * MM) {
                    c.drawLine(m, y, w - m, y, ps)
                    c.drawLine(m, y + 5f * MM, w - m, y + 5f * MM, p)
                    y += 12f * MM
                }
            }
            Template.CUADRO_CHICO -> grid(c, w, h, 5f * MM, p)
            Template.CUADRO_GRANDE -> grid(c, w, h, 7f * MM, p)
            Template.MILIMETRICO -> {
                val ox = (w % (10f * MM)) / 2f
                val oy = (h % (10f * MM)) / 2f
                val a = if (dark) 1 else 0
                grid(c, w, h, MM, lp(if (a == 1) Color.argb(28, 255, 255, 255) else Color.argb(45, 230, 130, 70), 0.25f), ox, oy)
                grid(c, w, h, 5f * MM, lp(if (a == 1) Color.argb(55, 255, 255, 255) else Color.argb(85, 230, 130, 70), 0.45f), ox, oy)
                grid(c, w, h, 10f * MM, lp(if (a == 1) Color.argb(90, 255, 255, 255) else Color.argb(130, 230, 130, 70), 0.8f), ox, oy)
            }
            Template.FRANCES -> {
                val fine = lp(if (dark) Color.argb(40, 255, 255, 255) else Color.argb(75, 150, 140, 220), 0.3f)
                val bold = lp(if (dark) Color.argb(90, 255, 255, 255) else Color.argb(150, 110, 100, 200), 0.6f)
                val top = 20f * MM
                val u = 2f * MM
                var y = top
                var k = 0
                while (y <= h - 8f * MM) {
                    c.drawLine(0f, y, w, y, if (k % 4 == 0) bold else fine)
                    y += u; k++
                }
                val bottom = y - u
                var x = 38f * MM
                while (x <= w) { c.drawLine(x, top, x, bottom, fine); x += 8f * MM }
                c.drawLine(30f * MM, 0f, 30f * MM, h, pr)
            }
            Template.PUNTOS -> {
                val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = main; style = Paint.Style.FILL }
                val s = 5f * MM
                var y = (h % s) / 2f
                while (y <= h) {
                    var x = (w % s) / 2f
                    while (x <= w) { c.drawCircle(x, y, 0.75f, dp); x += s }
                    y += s
                }
            }
            Template.CORNELL -> {
                val top = 22f * MM
                val cue = 60f * MM
                val bottom = h - 48f * MM
                var y = top + 8f * MM
                while (y < bottom - 2f) { c.drawLine(0f, y, w, y, ps); y += 7f * MM }
                c.drawLine(0f, top, w, top, p)
                c.drawLine(cue, top, cue, bottom, p)
                c.drawLine(0f, bottom, w, bottom, p)
            }
            Template.PENTAGRAMA -> {
                val g = 2.2f * MM
                val m = 12f * MM
                val sp = lp(if (dark) Color.argb(110, 255, 255, 255) else Color.argb(150, 90, 90, 100), 0.5f)
                var y = 22f * MM
                while (y + 4 * g < h - 12f * MM) {
                    for (i in 0..4) c.drawLine(m, y + i * g, w - m, y + i * g, sp)
                    c.drawLine(m, y, m, y + 4 * g, sp)
                    c.drawLine(w - m, y, w - m, y + 4 * g, sp)
                    y += 17f * MM
                }
            }
            Template.ISOMETRICO -> {
                val d = 6f * MM * 0.8660254f
                val cx = w / 2f
                val cy = h / 2f
                val r = hypot(w, h)
                c.save()
                c.clipRect(0f, 0f, w, h)
                for (ang in floatArrayOf(30f, 90f, 150f)) {
                    c.save()
                    c.rotate(ang, cx, cy)
                    var y = cy - floor(r / 2f / d) * d
                    while (y <= cy + r / 2f) { c.drawLine(cx - r / 2f, y, cx + r / 2f, y, ps); y += d }
                    c.restore()
                }
                c.restore()
            }
        }
    }

    private fun ruled(c: Canvas, w: Float, h: Float, s: Float, top: Float, p: Paint, margin: Paint) {
        var y = top
        while (y < h - 8f * MM) { c.drawLine(0f, y, w, y, p); y += s }
        c.drawLine(22f * MM, 0f, 22f * MM, h, margin)
    }

    private fun grid(c: Canvas, w: Float, h: Float, s: Float, p: Paint, ox: Float = (w % s) / 2f, oy: Float = (h % s) / 2f) {
        var x = ox - floor(ox / s) * s
        while (x <= w) { c.drawLine(x, 0f, x, h, p); x += s }
        var y = oy - floor(oy / s) * s
        while (y <= h) { c.drawLine(0f, y, w, y, p); y += s }
    }

    fun shapePath(s: ShapeItem): Path {
        val cached = s.cache
        if (cached is Path) return cached
        val p = Path()
        val n = s.pts.size / 2
        if (n > 0) {
            p.moveTo(s.pts[0], s.pts[1])
            for (i in 1 until n) p.lineTo(s.pts[i * 2], s.pts[i * 2 + 1])
            if (s.closed) p.close()
        }
        if (s.arrow && n >= 2) {
            val x1 = s.pts[(n - 1) * 2]; val y1 = s.pts[(n - 1) * 2 + 1]
            val x0 = s.pts[(n - 2) * 2]; val y0 = s.pts[(n - 2) * 2 + 1]
            val a = atan2(y1 - y0, x1 - x0)
            val len = max(10f, s.width * 4.5f)
            val sp = 0.45f
            p.moveTo(x1 - len * cos(a - sp), y1 - len * sin(a - sp))
            p.lineTo(x1, y1)
            p.lineTo(x1 - len * cos(a + sp), y1 - len * sin(a + sp))
        }
        s.cache = p
        return p
    }

    private fun drawShape(c: Canvas, s: ShapeItem) {
        val path = shapePath(s)
        if (s.closed && Color.alpha(s.fill) > 0) {
            c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.fill; style = Paint.Style.FILL })
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = s.color; style = Paint.Style.STROKE; strokeWidth = s.width
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        })
    }

    private fun drawImage(c: Canvas, it: ImageItem) {
        val bmp = Store.bitmap(it.file)
        c.save()
        c.rotate(it.rot, it.cx, it.cy)
        val dst = RectF(it.cx - it.w / 2f, it.cy - it.h / 2f, it.cx + it.w / 2f, it.cy + it.h / 2f)
        if (bmp != null) {
            c.drawBitmap(bmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        } else {
            c.drawRect(dst, Paint().apply { color = Color.argb(60, 128, 128, 128) })
        }
        c.restore()
    }

    fun textLayout(t: TextItem): StaticLayout {
        val cached = t.cache
        if (cached is StaticLayout) return cached
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
        tp.textSize = max(1f, t.size)
        tp.color = t.color
        tp.isSubpixelText = true
        tp.typeface = Fonts.typeface(t.font, t.bold, t.italic)
        val al = when (t.align) {
            1 -> Layout.Alignment.ALIGN_CENTER
            2 -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_NORMAL
        }
        val text = t.text.ifEmpty { " " }
        val l = StaticLayout.Builder.obtain(text, 0, text.length, tp, max(8, t.w.roundToInt()))
            .setAlignment(al).setLineSpacing(0f, 1.12f).setIncludePad(true).build()
        t.cache = l
        return l
    }

    private fun drawText(c: Canvas, t: TextItem) {
        val l = textLayout(t)
        c.save()
        c.rotate(t.rot, t.cx, t.cy)
        c.translate(t.cx - t.w / 2f, t.cy - l.height / 2f)
        l.draw(c)
        c.restore()
    }
}

object Brushes {
    private val pencil = HashMap<Int, BitmapShader>()

    fun blend(a: Int, b: Int, t: Float): Int = Color.argb(
        Color.alpha(a),
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    )

    fun draw(c: Canvas, s: StrokeItem, dark: Boolean) {
        if (s.count == 0) return
        if (s.brush == Brush.CUSTOM) {
            val b = BrushLib.get(s.custom)
            if (b != null) { BrushLib.drawStroke(c, s, b); return }
        }
        val cached = s.cache
        @Suppress("UNCHECKED_CAST")
        val paths: Array<Path> = if (cached is Array<*>) cached as Array<Path> else build(s).also { s.cache = it }
        val alpha = Color.alpha(s.color)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = s.color
        when (s.brush) {
            Brush.RESALTADOR -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = s.size
                paint.strokeCap = Paint.Cap.SQUARE
                paint.strokeJoin = Paint.Join.ROUND
                paint.alpha = (alpha * 0.45f).toInt()
                if (!dark) paint.blendMode = BlendMode.MULTIPLY
                c.drawPath(paths[0], paint)
            }
            Brush.LAPIZ -> {
                paint.shader = pencilShader(s.color)
                paint.alpha = (alpha * 0.85f).toInt()
                c.drawPath(paths[0], paint)
            }
            Brush.AEROGRAFO -> {
                paint.alpha = (alpha * 0.5f).toInt()
                c.drawPath(paths[0], paint)
            }
            Brush.PLUMON -> {
                paint.alpha = (alpha * 0.92f).toInt()
                c.drawPath(paths[0], paint)
            }
            Brush.NEON -> {
                val glow = Paint(Paint.ANTI_ALIAS_FLAG)
                glow.color = s.color
                glow.alpha = (alpha * 0.9f).toInt()
                glow.maskFilter = BlurMaskFilter(max(1f, s.size * 1.4f), BlurMaskFilter.Blur.NORMAL)
                c.drawPath(paths[0], glow)
                val core = Paint(Paint.ANTI_ALIAS_FLAG)
                core.color = blend(s.color, Color.WHITE, 0.7f)
                c.drawPath(paths[1], core)
            }
            else -> c.drawPath(paths[0], paint)
        }
    }

    fun build(s: StrokeItem): Array<Path> {
        val pts = s.pts
        val n = s.count
        val sz = s.size
        fun pr(i: Int): Float = pts[i * 3 + 2]
        return when (s.brush) {
            Brush.RESALTADOR -> arrayOf(polyline(pts, n))
            Brush.CALIGRAFIA -> arrayOf(nibPath(pts, n, sz))
            Brush.AEROGRAFO -> arrayOf(sprayPath(s))
            Brush.NEON -> arrayOf(variablePath(pts, n) { sz }, variablePath(pts, n) { sz * 0.35f })
            Brush.PLUMA, Brush.FUENTE, Brush.PINCEL, Brush.LAPIZ, Brush.PLUMON, Brush.CUSTOM ->
                arrayOf(variablePath(pts, n, widthFn(s.brush, sz, pts, n)))
        }
    }

    private fun polyline(pts: FloatArray, n: Int): Path {
        val p = Path()
        if (n == 0) return p
        p.moveTo(pts[0], pts[1])
        if (n == 1) p.lineTo(pts[0] + 0.1f, pts[1])
        for (i in 1 until n) p.lineTo(pts[i * 3], pts[i * 3 + 1])
        return p
    }

    /**
     * Contorno de grosor variable: un solo polígono (lado izquierdo, tapa, lado derecho, tapa).
     * Mucho más ligero para la GPU que un círculo por punto, sobre todo con zoom.
     */
    private fun variablePath(pts: FloatArray, n: Int, width: (Int) -> Float): Path {
        val path = Path()
        path.fillType = Path.FillType.WINDING
        if (n == 0) return path
        if (n == 1) {
            path.addCircle(pts[0], pts[1], max(0.2f, width(0) / 2f), Path.Direction.CW)
            return path
        }
        val lx = FloatArray(n); val ly = FloatArray(n); val rx = FloatArray(n); val ry = FloatArray(n); val rr = FloatArray(n)
        var nx = 0f
        var ny = -1f
        for (i in 0 until n) {
            val a = max(0, i - 1)
            val b = min(n - 1, i + 1)
            val dx = pts[b * 3] - pts[a * 3]
            val dy = pts[b * 3 + 1] - pts[a * 3 + 1]
            val d = hypot(dx, dy)
            if (d > 1e-4f) { nx = -dy / d; ny = dx / d }
            val r = max(0.2f, width(i) / 2f)
            val x = pts[i * 3]
            val y = pts[i * 3 + 1]
            rr[i] = r
            lx[i] = x + nx * r; ly[i] = y + ny * r
            rx[i] = x - nx * r; ry[i] = y - ny * r
        }
        path.moveTo(lx[0], ly[0])
        for (i in 1 until n) path.lineTo(lx[i], ly[i])
        val e = n - 1
        val ex = pts[e * 3]; val ey = pts[e * 3 + 1]
        val aE = Math.toDegrees(atan2((ly[e] - ey).toDouble(), (lx[e] - ex).toDouble())).toFloat()
        path.arcTo(RectF(ex - rr[e], ey - rr[e], ex + rr[e], ey + rr[e]), aE, -180f, false)
        for (i in e downTo 0) path.lineTo(rx[i], ry[i])
        val sx = pts[0]; val sy = pts[1]
        val aS = Math.toDegrees(atan2((ly[0] - sy).toDouble(), (lx[0] - sx).toDouble())).toFloat()
        path.arcTo(RectF(sx - rr[0], sy - rr[0], sx + rr[0], sy + rr[0]), aS + 180f, -180f, false)
        path.close()
        return path
    }

    /** Ancho por punto de cada pincel (n = Int.MAX_VALUE mientras el trazo sigue vivo). */
    fun widthFn(brush: Brush, sz: Float, pts: FloatArray, n: Int): (Int) -> Float {
        fun pr(i: Int): Float = pts[i * 3 + 2]
        return when (brush) {
            Brush.PLUMA -> { i -> sz * (0.75f + 0.45f * pr(i)) }
            Brush.FUENTE -> { i -> sz * (0.3f + 1.25f * pr(i)) }
            Brush.PINCEL -> { i ->
                val t = min(1f, min((i + 1) / 7f, (n - i) / 7f))
                sz * (0.12f + 1.9f * pr(i).pow(1.3f)) * (0.3f + 0.7f * t)
            }
            Brush.LAPIZ -> { i -> sz * (0.55f + 0.6f * pr(i)) }
            Brush.PLUMON -> { _ -> sz * 1.1f }
            Brush.CUSTOM -> { i -> sz * (0.4f + 0.5f * pr(i)) }
            Brush.CALIGRAFIA -> { _ -> 0.45f }
            else -> { _ -> sz }
        }
    }

    /** Opacidad final de cada pincel (el trazo vivo se pinta opaco y se aplica esto al final). */
    fun alphaFactor(brush: Brush): Float = when (brush) {
        Brush.RESALTADOR -> 0.45f
        Brush.LAPIZ -> 0.85f
        Brush.AEROGRAFO -> 0.5f
        Brush.PLUMON -> 0.92f
        else -> 1f
    }

    /** Agrega al Path del trazo vivo la pieza del punto i (no reconstruye lo anterior). */
    fun addLivePiece(path: Path, brush: Brush, sz: Float, pts: FloatArray, i: Int, seed: Long) {
        val x = pts[i * 3]
        val y = pts[i * 3 + 1]
        val p = pts[i * 3 + 2]
        when (brush) {
            Brush.AEROGRAFO -> {
                val rnd = java.util.Random(seed * 31L + i)
                val rad = sz * (0.6f + 0.8f * p)
                for (k in 0 until 10) {
                    val a = rnd.nextFloat() * 6.2831855f
                    val d = rad * sqrt(rnd.nextFloat())
                    path.addCircle(x + cos(a) * d, y + sin(a) * d, 0.35f + rnd.nextFloat() * 0.5f, Path.Direction.CW)
                }
            }
            Brush.CALIGRAFIA -> {
                path.addCircle(x, y, 0.225f, Path.Direction.CW)
                if (i > 0) {
                    val ang = Math.toRadians(40.0)
                    val ux = cos(ang).toFloat(); val uy = -sin(ang).toFloat()
                    val px = pts[(i - 1) * 3]; val py = pts[(i - 1) * 3 + 1]
                    val ph = sz * (0.7f + 0.6f * pts[(i - 1) * 3 + 2])
                    val h = sz * (0.7f + 0.6f * p)
                    quad(path, px + ux * ph, py + uy * ph, x + ux * h, y + uy * h, x - ux * h, y - uy * h, px - ux * ph, py - uy * ph)
                }
            }
            else -> {
                val w = widthFn(brush, sz, pts, Int.MAX_VALUE)
                val r = max(0.2f, (if (brush == Brush.RESALTADOR) sz else w(i)) / 2f)
                path.addCircle(x, y, r, Path.Direction.CW)
                if (i > 0) {
                    val px = pts[(i - 1) * 3]; val py = pts[(i - 1) * 3 + 1]
                    val pr = max(0.2f, (if (brush == Brush.RESALTADOR) sz else w(i - 1)) / 2f)
                    val d = hypot(x - px, y - py)
                    if (d > 0.01f) {
                        val nx = -(y - py) / d
                        val ny = (x - px) / d
                        quad(path, px + nx * pr, py + ny * pr, x + nx * r, y + ny * r, x - nx * r, y - ny * r, px - nx * pr, py - ny * pr)
                    }
                }
            }
        }
    }

    private fun quad(path: Path, ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, dx: Float, dy: Float) {
        val area = (ax * by - bx * ay) + (bx * cy - cx * by) + (cx * dy - dx * cy) + (dx * ay - ax * dy)
        if (area >= 0f) {
            path.moveTo(ax, ay); path.lineTo(bx, by); path.lineTo(cx, cy); path.lineTo(dx, dy); path.close()
        } else {
            path.moveTo(ax, ay); path.lineTo(dx, dy); path.lineTo(cx, cy); path.lineTo(bx, by); path.close()
        }
    }

    private fun nibPath(pts: FloatArray, n: Int, sz: Float): Path {
        val path = Path()
        path.fillType = Path.FillType.WINDING
        val ang = Math.toRadians(40.0)
        val ux = cos(ang).toFloat()
        val uy = -sin(ang).toFloat()
        var px = pts[0]; var py = pts[1]
        var ph = sz * (0.7f + 0.6f * pts[2])
        for (i in 1 until n) {
            val x = pts[i * 3]
            val y = pts[i * 3 + 1]
            val h = sz * (0.7f + 0.6f * pts[i * 3 + 2])
            quad(path, px + ux * ph, py + uy * ph, x + ux * h, y + uy * h, x - ux * h, y - uy * h, px - ux * ph, py - uy * ph)
            px = x; py = y; ph = h
        }
        path.addPath(variablePath(pts, n) { 0.45f })
        return path
    }

    private fun sprayPath(s: StrokeItem): Path {
        val path = Path()
        path.fillType = Path.FillType.WINDING
        val seed = s.id.hashCode().toLong()
        for (i in 0 until s.count) {
            val rnd = java.util.Random(seed * 31L + i)
            val x = s.pts[i * 3]
            val y = s.pts[i * 3 + 1]
            val p = s.pts[i * 3 + 2]
            val rad = s.size * (0.6f + 0.8f * p)
            for (k in 0 until 10) {
                val a = rnd.nextFloat() * 6.2831855f
                val d = rad * sqrt(rnd.nextFloat())
                path.addCircle(x + cos(a) * d, y + sin(a) * d, 0.35f + rnd.nextFloat() * 0.5f, Path.Direction.CW)
            }
        }
        return path
    }

    fun pencilShader(color: Int): BitmapShader {
        val key = color or -0x1000000
        pencil[key]?.let { return it }
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rnd = java.util.Random(11)
        val px = IntArray(size * size)
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        for (i in px.indices) {
            val v = rnd.nextFloat()
            val a = if (v < 0.7f) 150 + rnd.nextInt(105) else if (v < 0.9f) 60 + rnd.nextInt(80) else 0
            px[i] = Color.argb(a, r, g, b)
        }
        bmp.setPixels(px, 0, size, 0, 0, size, size)
        val sh = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        val m = Matrix()
        m.setScale(0.25f, 0.25f)
        sh.setLocalMatrix(m)
        pencil[key] = sh
        return sh
    }
}
