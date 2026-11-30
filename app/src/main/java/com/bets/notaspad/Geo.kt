package com.bets.notaspad

import android.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {

    fun distSeg(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val l2 = dx * dx + dy * dy
        var t = if (l2 > 1e-6f) ((px - ax) * dx + (py - ay) * dy) / l2 else 0f
        t = t.coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    fun strokeHit(s: StrokeItem, x: Float, y: Float, r: Float): Boolean {
        val n = s.count
        if (n == 0) return false
        val tol = r + s.size * 0.6f
        if (n == 1) return hypot(x - s.pts[0], y - s.pts[1]) <= tol
        for (i in 1 until n) {
            if (distSeg(x, y, s.pts[(i - 1) * 3], s.pts[(i - 1) * 3 + 1], s.pts[i * 3], s.pts[i * 3 + 1]) <= tol) return true
        }
        return false
    }

    fun shapeHit(s: ShapeItem, x: Float, y: Float, r: Float): Boolean {
        val n = s.pts.size / 2
        if (n == 0) return false
        val tol = r + s.width * 0.6f
        for (i in 1 until n) {
            if (distSeg(x, y, s.pts[(i - 1) * 2], s.pts[(i - 1) * 2 + 1], s.pts[i * 2], s.pts[i * 2 + 1]) <= tol) return true
        }
        if (s.closed && n > 2) {
            if (distSeg(x, y, s.pts[(n - 1) * 2], s.pts[(n - 1) * 2 + 1], s.pts[0], s.pts[1]) <= tol) return true
            if (Color.alpha(s.fill) > 0 && pointInPoly(s.pts, x, y)) return true
        }
        return false
    }

    fun boxHit(cx: Float, cy: Float, w: Float, h: Float, rot: Float, x: Float, y: Float, r: Float): Boolean {
        val a = Math.toRadians(-rot.toDouble())
        val dx = x - cx
        val dy = y - cy
        val rx = (dx * cos(a) - dy * sin(a)).toFloat()
        val ry = (dx * sin(a) + dy * cos(a)).toFloat()
        return abs(rx) <= w / 2f + r && abs(ry) <= h / 2f + r
    }

    fun itemHit(it: Item, x: Float, y: Float, r: Float): Boolean {
        val b = it.bounds()
        if (x < b.left - r || x > b.right + r || y < b.top - r || y > b.bottom + r) return false
        return when (it) {
            is StrokeItem -> strokeHit(it, x, y, r)
            is ShapeItem -> shapeHit(it, x, y, r)
            is ImageItem -> boxHit(it.cx, it.cy, it.w, it.h, it.rot, x, y, r)
            is TextItem -> boxHit(it.cx, it.cy, it.w, Render.textLayout(it).height.toFloat(), it.rot, x, y, r)
            is StickyItem -> boxHit(it.cx, it.cy, it.w, it.h, it.rot, x, y, r)
            is TableItem -> boxHit(it.cx, it.cy, it.w, it.h, it.rot, x, y, r)
            is NodeItem -> boxHit(it.cx, it.cy, it.w, it.h, it.rot, x, y, r)
            is TapeItem -> distSeg(x, y, it.x0, it.y0, it.x1, it.y1) <= it.width / 2f + r
            is LinkItem -> distSeg(x, y, it.ex0, it.ey0, it.ex1, it.ey1) <= it.width * 2f + r + 3f
        }
    }

    fun pointInPoly(xy: FloatArray, x: Float, y: Float): Boolean {
        val n = xy.size / 2
        var inside = false
        var j = n - 1
        for (i in 0 until n) {
            val xi = xy[i * 2]; val yi = xy[i * 2 + 1]
            val xj = xy[j * 2]; val yj = xy[j * 2 + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-9f) + xi) inside = !inside
            j = i
        }
        return inside
    }

    fun itemInLasso(it: Item, poly: FloatArray): Boolean = when (it) {
        is StrokeItem -> {
            val n = it.count
            val step = max(1, n / 40)
            var tot = 0; var ins = 0; var i = 0
            while (i < n) {
                tot++
                if (pointInPoly(poly, it.pts[i * 3], it.pts[i * 3 + 1])) ins++
                i += step
            }
            tot > 0 && ins * 2 >= tot
        }
        is ShapeItem -> {
            val n = it.pts.size / 2
            var ins = 0
            for (i in 0 until n) if (pointInPoly(poly, it.pts[i * 2], it.pts[i * 2 + 1])) ins++
            n > 0 && ins * 2 >= n
        }
        else -> {
            val b = it.bounds()
            pointInPoly(poly, b.centerX(), b.centerY())
        }
    }

    /** Borrado preciso: parte el trazo donde pasa el borrador. Devuelve null si no lo toca. */
    fun splitStroke(s: StrokeItem, x: Float, y: Float, r: Float): List<StrokeItem>? {
        val n = s.count
        val tol = r + s.size * 0.3f
        val keep = BooleanArray(n)
        var touched = false
        for (i in 0 until n) {
            keep[i] = hypot(s.pts[i * 3] - x, s.pts[i * 3 + 1] - y) > tol
            if (!keep[i]) touched = true
        }
        val brk = BooleanArray(n)
        for (i in 1 until n) {
            if (keep[i - 1] && keep[i] &&
                distSeg(x, y, s.pts[(i - 1) * 3], s.pts[(i - 1) * 3 + 1], s.pts[i * 3], s.pts[i * 3 + 1]) <= tol
            ) {
                brk[i] = true; touched = true
            }
        }
        if (!touched) return null
        val out = ArrayList<StrokeItem>()
        var i = 0
        while (i < n) {
            if (!keep[i]) { i++; continue }
            val st = i
            i++
            while (i < n && keep[i] && !brk[i]) i++
            if (i - st >= 2) out.add(s.copy(id = newId(), pts = s.pts.copyOfRange(st * 3, i * 3)))
        }
        return out
    }

    /** Suavizado Chaikin (mejora la escritura temblorosa). */
    fun smooth(s: StrokeItem): StrokeItem {
        var p = s.pts
        repeat(2) {
            val n = p.size / 3
            if (n < 3) return s.copy(pts = p)
            val out = FloatList(n * 6 + 6)
            out.add3(p[0], p[1], p[2])
            for (i in 0 until n - 1) {
                val ax = p[i * 3]; val ay = p[i * 3 + 1]; val ap = p[i * 3 + 2]
                val bx = p[(i + 1) * 3]; val by = p[(i + 1) * 3 + 1]; val bp = p[(i + 1) * 3 + 2]
                out.add3(0.75f * ax + 0.25f * bx, 0.75f * ay + 0.25f * by, 0.75f * ap + 0.25f * bp)
                out.add3(0.25f * ax + 0.75f * bx, 0.25f * ay + 0.75f * by, 0.25f * ap + 0.75f * bp)
            }
            out.add3(p[(n - 1) * 3], p[(n - 1) * 3 + 1], p[(n - 1) * 3 + 2])
            p = out.toArray()
        }
        return s.copy(pts = p)
    }

    private fun rdpRange(xy: FloatArray, a: Int, b: Int, eps: Float, keep: BooleanArray) {
        if (b <= a + 1) return
        var maxD = -1f
        var idx = -1
        for (i in a + 1 until b) {
            val d = distSeg(xy[i * 2], xy[i * 2 + 1], xy[a * 2], xy[a * 2 + 1], xy[b * 2], xy[b * 2 + 1])
            if (d > maxD) { maxD = d; idx = i }
        }
        if (maxD > eps && idx > 0) {
            keep[idx] = true
            rdpRange(xy, a, idx, eps, keep)
            rdpRange(xy, idx, b, eps, keep)
        }
    }

    private fun collect(xy: FloatArray, keep: BooleanArray): FloatArray {
        val out = FloatList(32)
        for (i in keep.indices) if (keep[i]) out.add2(xy[i * 2], xy[i * 2 + 1])
        return out.toArray()
    }

    /** "Dibuja y mantén": convierte un trazo en línea, rectángulo, elipse, triángulo o polígono. */
    fun recognize(pts: FloatArray, color: Int, width: Float): ShapeItem? {
        val n = pts.size / 3
        if (n < 3) return null
        val xy = FloatArray(n * 2)
        for (i in 0 until n) { xy[i * 2] = pts[i * 3]; xy[i * 2 + 1] = pts[i * 3 + 1] }
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until n) {
            l = min(l, xy[i * 2]); r = max(r, xy[i * 2])
            t = min(t, xy[i * 2 + 1]); b = max(b, xy[i * 2 + 1])
        }
        val bw = r - l
        val bh = b - t
        val diag = hypot(bw, bh)
        if (diag < 6f) return null
        val sx = xy[0]; val sy = xy[1]
        val ex = xy[(n - 1) * 2]; val ey = xy[(n - 1) * 2 + 1]
        val closed = hypot(ex - sx, ey - sy) < diag * 0.25f
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        if (!closed) {
            rdpRange(xy, 0, n - 1, diag * 0.06f, keep)
            val v = collect(xy, keep)
            val kind = if (v.size == 4) ShapeKind.LINEA else ShapeKind.POLIGONO
            return ShapeItem(newId(), null, false, kind, v, false, color, width, 0, false)
        }
        val cx = (l + r) / 2f
        val cy = (t + b) / 2f
        val rx = max(1f, bw / 2f)
        val ry = max(1f, bh / 2f)
        var err = 0f
        for (i in 0 until n) {
            val dx = (xy[i * 2] - cx) / rx
            val dy = (xy[i * 2 + 1] - cy) / ry
            err += abs(sqrt(dx * dx + dy * dy) - 1f)
        }
        err /= n
        var far = 0
        var fd = -1f
        for (i in 0 until n) {
            val d = hypot(xy[i * 2] - sx, xy[i * 2 + 1] - sy)
            if (d > fd) { fd = d; far = i }
        }
        keep[far] = true
        rdpRange(xy, 0, far, diag * 0.08f, keep)
        rdpRange(xy, far, n - 1, diag * 0.08f, keep)
        keep[n - 1] = false
        val v = collect(xy, keep)
        val vc = v.size / 2
        if (vc == 3) return ShapeItem(newId(), null, false, ShapeKind.TRIANGULO, v, true, color, width, 0, false)
        if (vc == 4) {
            var axis = true
            for (i in 0 until 4) {
                val j = (i + 1) % 4
                val ang = abs(Math.toDegrees(atan2((v[j * 2 + 1] - v[i * 2 + 1]).toDouble(), (v[j * 2] - v[i * 2]).toDouble()))) % 90.0
                if (ang > 18.0 && ang < 72.0) axis = false
            }
            return if (axis) makeShape(ShapeKind.RECTANGULO, l, t, r, b, color, width, false)
            else ShapeItem(newId(), null, false, ShapeKind.POLIGONO, v, true, color, width, 0, false)
        }
        if (err < 0.16f) return makeShape(ShapeKind.ELIPSE, l, t, r, b, color, width, false)
        return if (vc >= 3) ShapeItem(newId(), null, false, ShapeKind.POLIGONO, v, true, color, width, 0, false) else null
    }

    fun makeShape(kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float, color: Int, width: Float, fill: Boolean): ShapeItem {
        val l = min(x0, x1); val r = max(x0, x1)
        val t = min(y0, y1); val b = max(y0, y1)
        val cx = (l + r) / 2f; val cy = (t + b) / 2f
        val rx = (r - l) / 2f; val ry = (b - t) / 2f
        val fc = if (fill) Color.argb(70, Color.red(color), Color.green(color), Color.blue(color)) else 0
        fun mk(k: ShapeKind, p: FloatArray, closed: Boolean, arrow: Boolean = false) =
            ShapeItem(newId(), null, false, k, p, closed, color, width, if (closed) fc else 0, arrow)
        fun ring(count: Int, start: Double, radius: (Int) -> Float): FloatArray {
            val p = FloatArray(count * 2)
            for (i in 0 until count) {
                val a = start + i * 2.0 * PI / count
                val k = radius(i)
                p[i * 2] = (cx + rx * k * cos(a)).toFloat()
                p[i * 2 + 1] = (cy + ry * k * sin(a)).toFloat()
            }
            return p
        }
        return when (kind) {
            ShapeKind.LINEA -> mk(kind, floatArrayOf(x0, y0, x1, y1), false)
            ShapeKind.FLECHA -> mk(kind, floatArrayOf(x0, y0, x1, y1), false, true)
            ShapeKind.RECTANGULO -> mk(kind, floatArrayOf(l, t, r, t, r, b, l, b), true)
            ShapeKind.ELIPSE -> mk(kind, ring(72, 0.0) { 1f }, true)
            ShapeKind.TRIANGULO -> mk(kind, floatArrayOf(cx, t, r, b, l, b), true)
            ShapeKind.ROMBO -> mk(kind, floatArrayOf(cx, t, r, cy, cx, b, l, cy), true)
            ShapeKind.ESTRELLA -> mk(kind, ring(10, -PI / 2) { i -> if (i % 2 == 0) 1f else 0.42f }, true)
            ShapeKind.HEXAGONO, ShapeKind.POLIGONO -> mk(kind, ring(6, 0.0) { 1f }, true)
        }
    }
}
