package com.bets.notaspad

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout

enum class Icon { PEN, HIGHLIGHTER, ERASER, LASSO, SHAPES, TEXT, LASER, HAND, UNDO, REDO, IMAGE, EXPORT, SETTINGS, FULLSCREEN, BACK, ADD_PAGE, PAGES, PAGE_MENU, PASTE, MOON, HANDWRITING, CUTOUT, TAPE, MAP, TABLE, STICKY, LAYERS, ROTATE, BRUSH }

/** Iconos dibujados con trazos en una cuadrícula de 24×24. */
class IconDrawable(private val icon: Icon, var color: Int) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    override fun draw(c: Canvas) {
        val b = bounds
        val s = minOf(b.width(), b.height()) / 24f
        c.save()
        c.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f)
        c.scale(s, s)
        p.color = color
        p.strokeWidth = 1.8f
        p.style = Paint.Style.STROKE
        val path = Path()
        when (icon) {
            Icon.PEN -> {
                path.moveTo(4f, 20f); path.lineTo(5.5f, 14.5f); path.lineTo(16f, 4f); path.lineTo(20f, 8f); path.lineTo(9.5f, 18.5f); path.close()
                path.moveTo(13.5f, 6.5f); path.lineTo(17.5f, 10.5f)
            }
            Icon.HIGHLIGHTER -> {
                path.moveTo(8f, 14f); path.lineTo(15f, 4f); path.lineTo(20f, 9f); path.lineTo(10f, 16f); path.close()
                path.moveTo(8f, 14f); path.lineTo(6f, 18f); path.lineTo(8.5f, 18.5f); path.lineTo(10f, 16f)
                path.moveTo(3f, 21f); path.lineTo(13f, 21f)
            }
            Icon.ERASER -> {
                path.moveTo(8f, 20f); path.lineTo(3.5f, 15.5f); path.lineTo(13f, 6f); path.lineTo(19.5f, 12.5f); path.lineTo(12f, 20f); path.close()
                path.moveTo(8f, 20f); path.lineTo(20f, 20f)
                path.moveTo(8.5f, 10.5f); path.lineTo(15f, 17f)
            }
            Icon.LASSO -> {
                path.addOval(RectF(3f, 3f, 21f, 15f), Path.Direction.CW)
                path.moveTo(7f, 13.5f); path.quadTo(5f, 18f, 9f, 20.5f)
            }
            Icon.SHAPES -> {
                path.addCircle(8f, 15.5f, 5f, Path.Direction.CW)
                path.addRect(RectF(11f, 3f, 21f, 13f), Path.Direction.CW)
            }
            Icon.TEXT -> {
                path.moveTo(5f, 5f); path.lineTo(19f, 5f)
                path.moveTo(12f, 5f); path.lineTo(12f, 20f)
                path.moveTo(9f, 20f); path.lineTo(15f, 20f)
            }
            Icon.LASER -> {
                c.drawCircle(12f, 12f, 3f, Paint(p).apply { style = Paint.Style.FILL })
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    path.moveTo(12f + 6f * Math.cos(a).toFloat(), 12f + 6f * Math.sin(a).toFloat())
                    path.lineTo(12f + 9f * Math.cos(a).toFloat(), 12f + 9f * Math.sin(a).toFloat())
                }
            }
            Icon.HAND -> {
                path.moveTo(12f, 3f); path.lineTo(12f, 21f); path.moveTo(3f, 12f); path.lineTo(21f, 12f)
                path.moveTo(9f, 6f); path.lineTo(12f, 3f); path.lineTo(15f, 6f)
                path.moveTo(9f, 18f); path.lineTo(12f, 21f); path.lineTo(15f, 18f)
                path.moveTo(6f, 9f); path.lineTo(3f, 12f); path.lineTo(6f, 15f)
                path.moveTo(18f, 9f); path.lineTo(21f, 12f); path.lineTo(18f, 15f)
            }
            Icon.UNDO -> {
                path.moveTo(8f, 5f); path.lineTo(4f, 9f); path.lineTo(8f, 13f)
                path.moveTo(4f, 9f); path.lineTo(14f, 9f); path.quadTo(20f, 9f, 20f, 14.5f); path.quadTo(20f, 20f, 14f, 20f); path.lineTo(9f, 20f)
            }
            Icon.REDO -> {
                path.moveTo(16f, 5f); path.lineTo(20f, 9f); path.lineTo(16f, 13f)
                path.moveTo(20f, 9f); path.lineTo(10f, 9f); path.quadTo(4f, 9f, 4f, 14.5f); path.quadTo(4f, 20f, 10f, 20f); path.lineTo(15f, 20f)
            }
            Icon.IMAGE -> {
                path.addRoundRect(RectF(3f, 4f, 21f, 20f), 2.5f, 2.5f, Path.Direction.CW)
                path.addCircle(8.5f, 9f, 1.6f, Path.Direction.CW)
                path.moveTo(3.5f, 18f); path.lineTo(9f, 12.5f); path.lineTo(13f, 16f); path.lineTo(16f, 13f); path.lineTo(20.5f, 17.5f)
            }
            Icon.EXPORT -> {
                path.moveTo(12f, 3f); path.lineTo(12f, 15f)
                path.moveTo(7.5f, 7.5f); path.lineTo(12f, 3f); path.lineTo(16.5f, 7.5f)
                path.moveTo(4f, 14f); path.lineTo(4f, 20f); path.lineTo(20f, 20f); path.lineTo(20f, 14f)
            }
            Icon.SETTINGS -> {
                path.addCircle(12f, 12f, 3.2f, Path.Direction.CW)
                path.addCircle(12f, 12f, 7f, Path.Direction.CW)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0 + 22.5)
                    path.moveTo(12f + 7f * Math.cos(a).toFloat(), 12f + 7f * Math.sin(a).toFloat())
                    path.lineTo(12f + 9.5f * Math.cos(a).toFloat(), 12f + 9.5f * Math.sin(a).toFloat())
                }
            }
            Icon.FULLSCREEN -> {
                path.moveTo(4f, 9f); path.lineTo(4f, 4f); path.lineTo(9f, 4f)
                path.moveTo(15f, 4f); path.lineTo(20f, 4f); path.lineTo(20f, 9f)
                path.moveTo(20f, 15f); path.lineTo(20f, 20f); path.lineTo(15f, 20f)
                path.moveTo(9f, 20f); path.lineTo(4f, 20f); path.lineTo(4f, 15f)
            }
            Icon.BACK -> {
                path.moveTo(15f, 5f); path.lineTo(8f, 12f); path.lineTo(15f, 19f)
            }
            Icon.ADD_PAGE -> {
                path.addRoundRect(RectF(5f, 3f, 19f, 21f), 2f, 2f, Path.Direction.CW)
                path.moveTo(12f, 8.5f); path.lineTo(12f, 15.5f); path.moveTo(8.5f, 12f); path.lineTo(15.5f, 12f)
            }
            Icon.PAGES -> {
                path.addRoundRect(RectF(8f, 3f, 20f, 17f), 2f, 2f, Path.Direction.CW)
                path.moveTo(5f, 7f); path.lineTo(5f, 19f); path.quadTo(5f, 21f, 7f, 21f); path.lineTo(16f, 21f)
            }
            Icon.PAGE_MENU -> {
                path.addRoundRect(RectF(5f, 3f, 19f, 21f), 2f, 2f, Path.Direction.CW)
                path.moveTo(8.5f, 8f); path.lineTo(15.5f, 8f)
                path.moveTo(8.5f, 12f); path.lineTo(15.5f, 12f)
                path.moveTo(8.5f, 16f); path.lineTo(12.5f, 16f)
            }
            Icon.PASTE -> {
                path.addRoundRect(RectF(5f, 5f, 19f, 21f), 2f, 2f, Path.Direction.CW)
                path.addRoundRect(RectF(9f, 3f, 15f, 7f), 1.5f, 1.5f, Path.Direction.CW)
            }
            Icon.MOON -> {
                val a = Path().apply { addCircle(12f, 12f, 8f, Path.Direction.CW) }
                val b2 = Path().apply { addCircle(16.5f, 8.5f, 7f, Path.Direction.CW) }
                a.op(b2, Path.Op.DIFFERENCE)
                p.style = Paint.Style.FILL
                c.drawPath(a, p)
                p.style = Paint.Style.STROKE
            }
            Icon.HANDWRITING -> {
                path.moveTo(3f, 17f); path.quadTo(5f, 9f, 7f, 15f); path.quadTo(9f, 20f, 11f, 13f)
                path.moveTo(14f, 6f); path.lineTo(21f, 6f); path.moveTo(17.5f, 6f); path.lineTo(17.5f, 18f)
            }
            Icon.CUTOUT -> {
                path.addCircle(12f, 9f, 3.5f, Path.Direction.CW)
                path.moveTo(5.5f, 20f); path.quadTo(12f, 11f, 18.5f, 20f)
                val dash = Paint(p).apply { strokeWidth = 1.4f; pathEffect = android.graphics.DashPathEffect(floatArrayOf(2f, 2f), 0f) }
                c.drawRoundRect(RectF(2.5f, 2.5f, 21.5f, 21.5f), 3f, 3f, dash)
            }
            Icon.TAPE -> {
                path.moveTo(3f, 9f); path.lineTo(19f, 4f); path.lineTo(21f, 10f); path.lineTo(5f, 15f); path.close()
                path.moveTo(8f, 7.5f); path.lineTo(10f, 13.5f); path.moveTo(13f, 6f); path.lineTo(15f, 12f)
            }
            Icon.MAP -> {
                path.addRoundRect(RectF(8f, 9f, 16f, 15f), 2f, 2f, Path.Direction.CW)
                path.addCircle(4.5f, 4.5f, 2.5f, Path.Direction.CW)
                path.addCircle(19.5f, 4.5f, 2.5f, Path.Direction.CW)
                path.addCircle(12f, 20.5f, 2.5f, Path.Direction.CW)
                path.moveTo(6.3f, 6.3f); path.lineTo(9f, 9f); path.moveTo(17.7f, 6.3f); path.lineTo(15f, 9f); path.moveTo(12f, 15f); path.lineTo(12f, 18f)
            }
            Icon.TABLE -> {
                path.addRoundRect(RectF(3f, 4f, 21f, 20f), 2f, 2f, Path.Direction.CW)
                path.moveTo(3f, 9.5f); path.lineTo(21f, 9.5f); path.moveTo(3f, 14.8f); path.lineTo(21f, 14.8f)
                path.moveTo(9f, 4f); path.lineTo(9f, 20f); path.moveTo(15f, 4f); path.lineTo(15f, 20f)
            }
            Icon.STICKY -> {
                path.moveTo(4f, 4f); path.lineTo(20f, 4f); path.lineTo(20f, 15f); path.lineTo(15f, 20f); path.lineTo(4f, 20f); path.close()
                path.moveTo(20f, 15f); path.lineTo(15f, 15f); path.lineTo(15f, 20f)
            }
            Icon.LAYERS -> {
                path.moveTo(12f, 3f); path.lineTo(21f, 8f); path.lineTo(12f, 13f); path.lineTo(3f, 8f); path.close()
                path.moveTo(3f, 12.5f); path.lineTo(12f, 17.5f); path.lineTo(21f, 12.5f)
                path.moveTo(3f, 16.5f); path.lineTo(12f, 21.5f); path.lineTo(21f, 16.5f)
            }
            Icon.ROTATE -> {
                path.addArc(RectF(4f, 4f, 20f, 20f), -60f, 300f)
                path.moveTo(16f, 3f); path.lineTo(16.5f, 6.8f); path.lineTo(12.8f, 7.5f)
            }
            Icon.BRUSH -> {
                path.moveTo(20f, 3f); path.lineTo(11f, 12f)
                path.moveTo(11f, 12f); path.quadTo(7f, 11f, 6f, 15f); path.quadTo(5.5f, 18.5f, 3f, 20f); path.quadTo(9f, 21f, 11f, 17f); path.quadTo(12.5f, 14f, 11f, 12f)
            }
        }
        c.drawPath(path, p)
        c.restore()
    }

    override fun setAlpha(alpha: Int) { p.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { p.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Botón con icono; mantener presionado muestra su nombre. */
fun iconButton(ctx: Context, icon: Icon, label: String, onClick: () -> Unit): ImageView = ImageView(ctx).apply {
    setImageDrawable(IconDrawable(icon, Ui.iconInk()))
    val pad = Ui.dp(ctx, 9f)
    setPadding(pad, pad, pad, pad)
    background = Ui.bg(ctx, false, borderless = true)
    contentDescription = label
    tooltipText = label
    setOnClickListener { onClick() }
    layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 44f), Ui.dp(ctx, 44f)).apply {
        setMargins(Ui.dp(ctx, 2f), Ui.dp(ctx, 2f), Ui.dp(ctx, 2f), Ui.dp(ctx, 2f)); gravity = Gravity.CENTER_VERTICAL
    }
}
