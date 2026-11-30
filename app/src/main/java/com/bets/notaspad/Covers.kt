package com.bets.notaspad

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import kotlin.math.max
import kotlin.math.min

object Covers {
    val styles: List<Pair<String, String>> = listOf(
        "pagina" to "Primera hoja",
        "liso" to "Lisa",
        "rayas" to "Rayas",
        "puntos" to "Lunares",
        "cuadros" to "Cuadros",
        "geo" to "Geométrica",
        "ondas" to "Ondas",
        "degradado" to "Degradado",
        "lino" to "Lino",
        "imagen" to "Imagen propia"
    )

    private fun shade(c: Int, t: Float): Int = if (t >= 0) Brushes.blend(c, Color.WHITE, t) else Brushes.blend(c, Color.BLACK, -t)

    fun draw(c: Canvas, w: Float, h: Float, style: String, color: Int, title: String, image: Bitmap?, thumb: Bitmap?, radius: Float) {
        val clip = Path().apply { addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW) }
        c.save()
        c.clipPath(clip)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = color
        c.drawRect(0f, 0f, w, h, p)
        val light = shade(color, 0.22f)
        val dark = shade(color, -0.18f)
        val u = w / 12f
        when (style) {
            "pagina" -> if (thumb != null) {
                val pad = w * 0.09f
                val s = min((w - pad * 1.6f) / thumb.width, (h - pad * 2) / thumb.height)
                val tw = thumb.width * s
                val th = thumb.height * s
                val l = pad + (w - pad * 1.6f - tw) / 2f + pad * 0.6f
                val t = (h - th) / 2f
                c.drawRect(l + 2f, t + 3f, l + tw + 2f, t + th + 3f, Paint().apply { this.color = Color.argb(60, 0, 0, 0) })
                c.drawBitmap(thumb, null, RectF(l, t, l + tw, t + th), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            "rayas" -> {
                p.color = light
                var x = -h
                while (x < w) { val path = Path(); path.moveTo(x, h); path.lineTo(x + u, h); path.lineTo(x + u + h, 0f); path.lineTo(x + h, 0f); path.close(); c.drawPath(path, p); x += u * 2.2f }
            }
            "puntos" -> {
                p.color = light
                var y = u
                var row = 0
                while (y < h + u) {
                    var x = if (row % 2 == 0) u else u * 2f
                    while (x < w + u) { c.drawCircle(x, y, u * 0.32f, p); x += u * 2f }
                    y += u * 1.6f; row++
                }
            }
            "cuadros" -> {
                p.color = Color.argb(70, Color.red(light), Color.green(light), Color.blue(light))
                var x = 0f
                while (x < w) { c.drawRect(x, 0f, x + u, h, p); x += u * 2.5f }
                var y = 0f
                while (y < h) { c.drawRect(0f, y, w, y + u, p); y += u * 2.5f }
            }
            "geo" -> {
                val cols = intArrayOf(light, dark, shade(color, 0.45f), shade(color, -0.35f))
                val rnd = java.util.Random(title.hashCode().toLong())
                val sz = w / 4f
                var y = 0f
                while (y < h) {
                    var x = 0f
                    while (x < w) {
                        p.color = cols[rnd.nextInt(cols.size)]
                        val path = Path()
                        when (rnd.nextInt(3)) {
                            0 -> { path.moveTo(x, y); path.lineTo(x + sz, y); path.lineTo(x, y + sz); path.close() }
                            1 -> { path.moveTo(x + sz, y); path.lineTo(x + sz, y + sz); path.lineTo(x, y + sz); path.close() }
                            else -> path.addCircle(x + sz / 2f, y + sz / 2f, sz * 0.3f, Path.Direction.CW)
                        }
                        c.drawPath(path, p)
                        x += sz
                    }
                    y += sz
                }
            }
            "ondas" -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = u * 0.45f
                p.color = light
                var y = u
                while (y < h + u) {
                    val path = Path()
                    path.moveTo(0f, y)
                    var x = 0f
                    var up = true
                    while (x < w) { path.quadTo(x + u, y + (if (up) -u else u), x + u * 2f, y); x += u * 2f; up = !up }
                    c.drawPath(path, p)
                    y += u * 1.8f
                }
                p.style = Paint.Style.FILL
            }
            "degradado" -> {
                p.shader = LinearGradient(0f, 0f, w, h, shade(color, 0.35f), shade(color, -0.35f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p)
                p.shader = null
            }
            "lino" -> {
                p.strokeWidth = 1f
                val rnd = java.util.Random(7)
                for (i in 0 until (w + h).toInt() / 2) {
                    p.color = if (rnd.nextBoolean()) Color.argb(30, 255, 255, 255) else Color.argb(26, 0, 0, 0)
                    val v = rnd.nextFloat()
                    if (i % 2 == 0) c.drawLine(0f, v * h, w, v * h, p) else c.drawLine(v * w, 0f, v * w, h, p)
                }
            }
            "imagen" -> if (image != null) {
                val s = max(w / image.width, h / image.height)
                val iw = image.width * s
                val ih = image.height * s
                c.drawBitmap(image, null, RectF((w - iw) / 2f, (h - ih) / 2f, (w + iw) / 2f, (h + ih) / 2f), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            else -> {}
        }
        // Lomo
        p.style = Paint.Style.FILL
        p.shader = null
        p.color = Color.argb(70, 0, 0, 0)
        c.drawRect(0f, 0f, w * 0.06f, h, p)
        p.color = Color.argb(40, 255, 255, 255)
        c.drawRect(w * 0.06f, 0f, w * 0.068f, h, p)
        // Etiqueta con el título
        if (style != "pagina" && title.isNotEmpty()) {
            val lw = w * 0.7f
            val lh = h * 0.2f
            val l = w * 0.19f
            val t = h * 0.2f
            p.color = Color.argb(238, 255, 255, 255)
            c.drawRoundRect(RectF(l, t, l + lw, t + lh), radius * 0.6f, radius * 0.6f, p)
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
            tp.color = Color.rgb(30, 30, 34)
            tp.textSize = min(lh * 0.32f, w * 0.085f)
            tp.typeface = Ui.font
            val lay = StaticLayout.Builder.obtain(title, 0, title.length, tp, max(10, (lw - lh * 0.4f).toInt()))
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build()
            c.save()
            c.translate(l + lh * 0.2f, t + (lh - lay.height) / 2f)
            lay.draw(c)
            c.restore()
        }
        c.restore()
    }
}

class CoverView(ctx: Context) : View(ctx) {
    var style = "liso"
    var color = Color.BLUE
    var title = ""
    var image: Bitmap? = null
    var thumb: Bitmap? = null
    var fixedHeight = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (fixedHeight > 0) fixedHeight else (w * 1.3f).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onDraw(c: Canvas) {
        Covers.draw(c, width.toFloat(), height.toFloat(), style, color, title, image, thumb, Ui.dp(context, 10f).toFloat())
    }
}
