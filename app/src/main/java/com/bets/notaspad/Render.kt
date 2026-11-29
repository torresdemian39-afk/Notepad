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

    fun drawPage(c: Canvas, page: Page, ids: Set<String>? = null, xf: Matrix? = null) {
        val bg = Paint()
        bg.color = page.paper
        c.drawRect(0f, 0f, page.w, page.h, bg)
        drawTemplate(c, page)
        val dark = page.isDark()
        for (item in page.items) {
            if (xf != null && ids != null && ids.contains(item.id)) {
                c.save(); c.concat(xf); drawItem(c, item, dark); c.restore()
            } else {
                drawItem(c, item, dark)
            }
        }
    }

    fun drawItem(c: Canvas, item: Item, dark: Boolean) {
        when (item) {
            is StrokeItem -> Brushes.draw(c, item, dark)
            is ShapeItem -> drawShape(c, item)
            is ImageItem -> drawImage(c, item)
            is TextItem -> drawText(c, item)
        }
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
            Brush.PLUMA -> arrayOf(variablePath(pts, n) { i -> sz * (0.75f + 0.45f * pr(i)) })
            Brush.FUENTE -> arrayOf(variablePath(pts, n) { i -> sz * (0.3f + 1.25f * pr(i)) })
            Brush.PINCEL -> arrayOf(variablePath(pts, n) { i ->
                val t = min(1f, min((i + 1) / 7f, (n - i) / 7f))
                sz * (0.12f + 1.9f * pr(i).pow(1.3f)) * (0.3f + 0.7f * t)
            })
            Brush.LAPIZ -> arrayOf(variablePath(pts, n) { i -> sz * (0.55f + 0.6f * pr(i)) })
            Brush.PLUMON -> arrayOf(variablePath(pts, n) { sz * 1.1f })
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

    /** Une círculos y cuadriláteros con la misma orientación: grosor variable sin huecos ni solapes visibles. */
    private fun variablePath(pts: FloatArray, n: Int, width: (Int) -> Float): Path {
        val path = Path()
        path.fillType = Path.FillType.WINDING
        var px = 0f; var py = 0f; var pr = 0f
        for (i in 0 until n) {
            val x = pts[i * 3]
            val y = pts[i * 3 + 1]
            val r = max(0.2f, width(i) / 2f)
            path.addCircle(x, y, r, Path.Direction.CW)
            if (i > 0) {
                val dx = x - px
                val dy = y - py
                val d = hypot(dx, dy)
                if (d > 0.01f) {
                    val nx = -dy / d
                    val ny = dx / d
                    quad(path, px + nx * pr, py + ny * pr, x + nx * r, y + ny * r, x - nx * r, y - ny * r, px - nx * pr, py - ny * pr)
                }
            }
            px = x; py = y; pr = r
        }
        return path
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

    private fun pencilShader(color: Int): BitmapShader {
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
