package com.bets.notaspad

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
class NoteCanvas(
    ctx: Context,
    private val nb: Notebook,
    private val ts: ToolState,
    private val host: Host
) : View(ctx) {

    interface Host {
        fun selectionChanged()
        fun pageChanged(index: Int)
        fun historyChanged()
        fun editText(pageIndex: Int, item: TextItem?, x: Float, y: Float)
        fun stylusDetected()
        fun message(text: String)
        fun editItem(pageIndex: Int, item: Item)
        fun mapTap(pageIndex: Int, node: NodeItem?, x: Float, y: Float)
        fun mapLinkNew(pageIndex: Int, from: NodeItem, x: Float, y: Float)
    }

    private class Edit(val page: Page, val before: List<Item>, val after: List<Item>)
    private class LaserPt(val x: Float, val y: Float, val t: Long)

    companion object {
        var clipboard: List<Item> = emptyList()
    }

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop.toFloat()

    var scale = 1f
        private set
    private var tx = 0f
    private var ty = 0f
    private var fitted = false
    private val gap = 28f
    private var tops = FloatArray(0)
    private var lefts = FloatArray(0)
    /** Ancho total del contenido (en modo libro, dos hojas). */
    private var maxW = 1f
    private var maxPageW = 1f
    private var totalH = 1f
    private var lastReportedPage = -1

    private val undoStack = ArrayList<Edit>()
    private val redoStack = ArrayList<Edit>()

    // Selección
    var selPage = -1
        private set
    private val sel = LinkedHashSet<String>()
    var selLocked = false
        private set
    private var pending: Matrix? = null
    private var dragMode = 0
    private var dragBounds = RectF()

    // Entrada
    private enum class Mode { NONE, DRAW, NAV }
    private var mode = Mode.NONE
    private var drawPointer = -1
    private var drawIsFinger = false
    private var stylusSeen = false
    private var actTool: Tool? = null
    private var actPage = -1
    private var liveId = newId()
    private val live = FloatList()
    private var liveShape: ShapeItem? = null
    private var snapped = false
    private val lasso = FloatList()
    private var startX = 0f
    private var startY = 0f
    private var smX = 0f
    private var smY = 0f
    private var rawX = 0f
    private var rawY = 0f
    private var rawP = 0.5f
    private var lastX = 0f
    private var lastY = 0f
    private var eraseBefore: List<Item>? = null
    private var eraseChanged = false
    private var showEraser = false
    private var handX = 0f
    private var handY = 0f
    private var holdX = 0f
    private var holdY = 0f
    private var gammaNow = 1f
    private var smoothNow = 0.35f
    private val laser = ArrayList<LaserPt>()

    // Navegación con dedos
    private var lastFx = 0f
    private var lastFy = 0f
    private var lastSpan = 0f
    private var navMoved = 0f
    private var tapStart = 0L
    private var tapMax = 0

    // Hover del stylus
    private var hovering = false
    private var hoverX = 0f
    private var hoverY = 0f
    private var hoverEraser = false

    private val holdRunnable = Runnable { onHold() }

    // Rotación libre de la vista con dos dedos
    var viewRot = 0f
        private set
    private var lastAngle = 0f
    private var liveTape: TapeItem? = null
    private val liveChunks = ArrayList<Path>()
    private var liveBuilt = 0
    private var liveInChunk = 0
    private val liveBox = RectF()
    private var dragHide: Set<String>? = null
    private var mapFrom: NodeItem? = null

    private val shadowPaint = Paint().apply { color = Color.argb(38, 0, 0, 0) }

    init {
        isFocusable = true
        relayout()
    }

    // ---------- Disposición ----------

    /** Coloca las hojas según el modo de vista: 0 cascada, 1 libro (de dos en dos), 2 horizontal. */
    fun relayout() {
        val n = nb.pages.size
        tops = FloatArray(n)
        lefts = FloatArray(n)
        maxPageW = 1f
        var maxPageH = 1f
        for (p in nb.pages) { maxPageW = max(maxPageW, p.w); maxPageH = max(maxPageH, p.h) }
        when (nb.viewMode) {
            1 -> {
                var y = gap
                var rowW = 1f
                var i = 0
                while (i < n) {
                    val a = nb.pages[i]
                    val b = nb.pages.getOrNull(i + 1)
                    rowW = max(rowW, a.w + (if (b != null) gap / 2f + b.w else 0f))
                    i += 2
                }
                i = 0
                while (i < n) {
                    val a = nb.pages[i]
                    val b = nb.pages.getOrNull(i + 1)
                    val w = a.w + (if (b != null) gap / 2f + b.w else 0f)
                    val x0 = (rowW - w) / 2f
                    tops[i] = y; lefts[i] = x0
                    if (b != null) { tops[i + 1] = y; lefts[i + 1] = x0 + a.w + gap / 2f }
                    y += max(a.h, b?.h ?: 0f) + gap
                    i += 2
                }
                maxW = rowW
                totalH = y
            }
            2 -> {
                var x = gap
                for (i in 0 until n) {
                    lefts[i] = x
                    tops[i] = gap + (maxPageH - nb.pages[i].h) / 2f
                    x += nb.pages[i].w + gap
                }
                maxW = x
                totalH = maxPageH + gap * 2
            }
            else -> {
                var y = gap
                for (i in 0 until n) {
                    tops[i] = y
                    lefts[i] = (maxPageW - nb.pages[i].w) / 2f
                    y += nb.pages[i].h + gap
                }
                maxW = maxPageW
                totalH = y
            }
        }
        if (width > 0) clamp()
        invalidate()
    }

    private fun left(i: Int): Float = lefts[i]

    fun setViewMode(m: Int) {
        val cp = currentPage()
        nb.viewMode = m
        nb.modified = true
        relayout()
        fitWidthAt(cp)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (!fitted && w > 0) {
            fitted = true
            fitWidthAt(nb.lastPage.coerceIn(0, max(0, nb.pages.size - 1)))
        } else {
            clamp()
        }
        reportPage()
    }

    fun fitWidth() = fitWidthAt(currentPage())

    private fun fitWidthAt(cp: Int) {
        if (width == 0) return
        scale = (width * 0.94f / (if (nb.viewMode == 1) maxW else maxPageW)).coerceIn(0.2f, 8f)
        scrollToPage(cp)
    }

    fun fitPage() {
        if (width == 0 || nb.pages.isEmpty()) return
        val cp = currentPage()
        val p = nb.pages[cp]
        val w = if (nb.viewMode == 1) maxW else p.w
        scale = min(width * 0.94f / w, height * 0.94f / p.h).coerceIn(0.2f, 8f)
        scrollToPage(cp)
        ty = -(tops[cp] * scale) + (height - p.h * scale) / 2f
        clamp()
        invalidate()
    }

    fun scrollToPage(i: Int) {
        if (i !in nb.pages.indices) return
        val p = nb.pages[i]
        ty = -(tops[i] - gap / 2f) * scale
        val cx = if (nb.viewMode == 1) maxW / 2f else lefts[i] + p.w / 2f
        tx = width / 2f - cx * scale
        clamp()
        invalidate()
        reportPage()
    }

    private fun clamp() {
        val cw = maxW * scale
        val ch = totalH * scale
        if (viewRot != 0f) {
            tx = tx.coerceIn(min(-cw + 80f * density, width - 80f * density), width - 80f * density)
            ty = ty.coerceIn(min(-ch + 80f * density, height - 80f * density), height - 80f * density)
            return
        }
        tx = if (cw <= width) (width - cw) / 2f else tx.coerceIn(width - cw - 60f * density, 60f * density)
        val lo = min(0f, height - ch) - 120f * density
        ty = ty.coerceIn(lo, 120f * density)
    }

    private fun zoomAt(fx: Float, fy: Float, f: Float) {
        val ns = (scale * f).coerceIn(0.2f, 8f)
        val r = ns / scale
        tx = fx - (fx - tx) * r
        ty = fy - (fy - ty) * r
        scale = ns
    }

    private fun unrotMatrix(): Matrix = Matrix().apply { setRotate(-viewRot, width / 2f, height / 2f) }

    private fun unrot(x: Float, y: Float): FloatArray {
        val p = floatArrayOf(x, y)
        if (viewRot != 0f) unrotMatrix().mapPoints(p)
        return p
    }

    fun resetRotation() {
        viewRot = 0f
        clamp()
        invalidate()
    }

    /** La hoja más cercana al centro de la pantalla (sirve para todos los modos de vista). */
    fun currentPage(): Int {
        if (nb.pages.isEmpty()) return 0
        val wx = (width / 2f - tx) / scale
        val wy = (height / 2f - ty) / scale
        var best = 0
        var bd = Float.MAX_VALUE
        for (i in nb.pages.indices) {
            val p = nb.pages[i]
            val dx = max(0f, max(lefts[i] - wx, wx - (lefts[i] + p.w)))
            val dy = max(0f, max(tops[i] - wy, wy - (tops[i] + p.h)))
            val d = dx * dx + dy * dy
            if (d < bd) { bd = d; best = i }
        }
        return best
    }

    private fun reportPage() {
        val c = currentPage()
        if (c != lastReportedPage) {
            lastReportedPage = c
            if (nb.lastPage != c) { nb.lastPage = c; nb.modified = true }
            host.pageChanged(c)
        }
    }

    fun forceReportPage() {
        lastReportedPage = -1
        reportPage()
    }

    private fun pageAt(wx: Float, wy: Float): Int {
        for (i in nb.pages.indices) {
            val p = nb.pages[i]
            val l = left(i)
            if (wy >= tops[i] && wy <= tops[i] + p.h && wx >= l && wx <= l + p.w) return i
        }
        return -1
    }

    // ---------- Historial ----------

    private fun pruneLinks(page: Page) {
        val ids = HashSet<String>()
        for (it in page.items) if (it is NodeItem) ids.add(it.id)
        page.items.removeAll { it is LinkItem && (it.from !in ids || it.to !in ids) }
    }

    private fun refreshLinks(page: Page) {
        val nodes = HashMap<String, NodeItem>()
        for (it in page.items) if (it is NodeItem) nodes[it.id] = it
        for (it in page.items) if (it is LinkItem) Render.linkEnds(it, nodes, null, null)
    }

    /** Asigna la capa activa a un objeto nuevo (o conserva la suya si existe en la hoja). */
    private fun stamp(page: Page, item: Item, keep: Boolean = false): Item {
        if (keep && item.layer.isNotEmpty() && page.layers.any { it.id == item.layer }) return item
        return item.withLayer(page.active().id)
    }

    private fun pushEdit(page: Page, before: List<Item>) {
        pruneLinks(page)
        undoStack.add(Edit(page, before, page.items.toList()))
        if (undoStack.size > 100) undoStack.removeAt(0)
        redoStack.clear()
        page.dirty = true
        nb.modified = true
        host.historyChanged()
        invalidate()
    }

    private inline fun edit(pi: Int, block: (Page) -> Unit) {
        if (pi < 0 || pi >= nb.pages.size) return
        val page = nb.pages[pi]
        val before = page.items.toList()
        block(page)
        pushEdit(page, before)
    }

    fun canUndo(): Boolean = undoStack.isNotEmpty()
    fun canRedo(): Boolean = redoStack.isNotEmpty()

    fun undo() {
        while (undoStack.isNotEmpty()) {
            val e = undoStack.removeAt(undoStack.size - 1)
            if (!nb.pages.contains(e.page)) continue
            e.page.items.clear()
            e.page.items.addAll(e.before)
            e.page.dirty = true
            redoStack.add(e)
            break
        }
        afterHistory()
    }

    fun redo() {
        while (redoStack.isNotEmpty()) {
            val e = redoStack.removeAt(redoStack.size - 1)
            if (!nb.pages.contains(e.page)) continue
            e.page.items.clear()
            e.page.items.addAll(e.after)
            e.page.dirty = true
            undoStack.add(e)
            break
        }
        afterHistory()
    }

    private fun afterHistory() {
        clearSelection()
        nb.modified = true
        host.historyChanged()
        invalidate()
    }

    // ---------- Dibujo ----------

    /** Graba la hoja una vez; solo se vuelve a grabar cuando cambia (no en cada cuadro). */
    private fun ensureNode(page: Page, hide: Set<String>?): RenderNode {
        var node = page.node
        if (node == null) {
            node = RenderNode("page")
            page.node = node
            page.dirty = true
        }
        if (page.dirty) {
            node.setPosition(0, 0, ceil(page.w).toInt(), ceil(page.h).toInt())
            val rc = node.beginRecording()
            try {
                Render.drawPage(rc, page, hide = hide)
            } finally {
                node.endRecording()
            }
            page.dirty = false
        }
        return node
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        PdfPages.listener = { f, idx ->
            for (p in nb.pages) if (p.pdf == f && p.pdfPage == idx) p.dirty = true
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        PdfPages.listener = null
        super.onDetachedFromWindow()
    }

    /** Lo que se arrastra se dibuja aparte con la matriz en curso; la hoja grabada no se toca. */
    private fun drawDragged(c: Canvas, page: Page) {
        val m = pending ?: return
        val hide = dragHide ?: return
        val dark = page.isDark()
        var nodes: HashMap<String, NodeItem>? = null
        for (it in page.items) {
            if (it.id !in hide) continue
            if (it is LinkItem) {
                val nm = nodes ?: HashMap<String, NodeItem>().also { mm -> for (x in page.items) if (x is NodeItem) mm[x.id] = x; nodes = mm }
                Render.drawLink(c, it, nm, sel, m)
            } else {
                c.save(); c.concat(m); Render.drawItem(c, it, dark); c.restore()
            }
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Ui.DESK)
        if (nb.pages.isEmpty()) return
        c.save()
        if (viewRot != 0f) c.rotate(viewRot, width / 2f, height / 2f)
        c.save()
        c.translate(tx, ty)
        c.scale(scale, scale)
        // Zona visible en coordenadas de hoja (con giro se usa el círculo que la contiene).
        val cxw = (width / 2f - tx) / scale
        val cyw = (height / 2f - ty) / scale
        val hx = (if (viewRot != 0f) hypot(width.toFloat(), height.toFloat()) else width.toFloat()) / 2f / scale
        val hy = (if (viewRot != 0f) hypot(width.toFloat(), height.toFloat()) else height.toFloat()) / 2f / scale
        for (i in nb.pages.indices) {
            val page = nb.pages[i]
            val top = tops[i]
            val l = left(i)
            val visible = top + page.h >= cyw - hy && top <= cyw + hy && l + page.w >= cxw - hx && l <= cxw + hx
            if (!visible) {
                // Libera la memoria de hojas lejanas (sobre todo PDFs); se regraban al volver.
                val near = top + page.h >= cyw - hy * 3 && top <= cyw + hy * 3 && l + page.w >= cxw - hx * 3 && l <= cxw + hx * 3
                if (!near && page.node != null) { page.node?.discardDisplayList(); page.node = null }
                continue
            }
            c.save()
            c.translate(l, top)
            c.drawRect(1.5f, 2.5f, page.w + 1.5f, page.h + 2.5f, shadowPaint)
            val hide = if (i == selPage) dragHide else null
            if (c.isHardwareAccelerated) {
                c.drawRenderNode(ensureNode(page, hide))
            } else {
                Render.drawPage(c, page, hide = hide)
            }
            if (hide != null) drawDragged(c, page)
            if (i == actPage && actTool != null) drawLive(c, page)
            if (i == selPage && sel.isNotEmpty()) drawSelection(c)
            c.restore()
        }
        if (laser.isNotEmpty()) drawLaser(c)
        c.restore()
        c.restore()
        if (hovering && actTool == null) drawHover(c)
    }

    private fun penColor(): Int {
        val c = ts.penColor
        return Color.argb((255 * ts.penOpacity).roundToInt().coerceIn(10, 255), Color.red(c), Color.green(c), Color.blue(c))
    }

    private fun drawLive(c: Canvas, page: Page) {
        val dark = page.isDark()
        when (actTool) {
            Tool.PEN, Tool.HIGHLIGHTER -> {
                val sh = liveShape
                val brush = if (actTool == Tool.HIGHLIGHTER) Brush.RESALTADOR else ts.brush
                if (sh != null) {
                    Render.drawItem(c, sh, dark)
                } else if (live.size >= 3 && brush != Brush.NEON && brush != Brush.CUSTOM) {
                    drawLiveChunks(c, brush, dark)
                } else if (live.size >= 3) {
                    val hl = actTool == Tool.HIGHLIGHTER
                    val s = StrokeItem(
                        liveId, null, false,
                        if (hl) Brush.RESALTADOR else ts.brush,
                        if (hl) ts.hlColor else penColor(),
                        if (hl) ts.hlSize else ts.penSize,
                        live.toArray(),
                        if (!hl && ts.brush == Brush.CUSTOM) ts.customBrush else null
                    )
                    Brushes.draw(c, s, dark)
                }
            }
            Tool.SHAPE -> liveShape?.let { Render.drawItem(c, it, dark) }
            Tool.TAPE -> liveTape?.let { Render.drawItem(c, it, dark) }
            Tool.MAP -> {
                val f = mapFrom
                if (f != null && hypot(lastX - startX, lastY - startY) > 10f / scale) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE; strokeWidth = 2f * density / scale; color = Ui.ACCENT
                        pathEffect = DashPathEffect(floatArrayOf(6f * density / scale, 4f * density / scale), 0f)
                    }
                    c.drawLine(f.cx, f.cy, lastX, lastY, p)
                }
            }
            Tool.LASSO -> if (lasso.size >= 4) {
                val path = Path()
                path.moveTo(lasso.data[0], lasso.data[1])
                var i = 2
                while (i < lasso.size) { path.lineTo(lasso.data[i], lasso.data[i + 1]); i += 2 }
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 1.5f * density / scale
                    color = Ui.ACCENT
                    pathEffect = DashPathEffect(floatArrayOf(6f * density / scale, 5f * density / scale), 0f)
                }
                c.drawPath(path, p)
                c.drawPath(path, Paint().apply { color = Color.argb(25, 47, 107, 255) })
            }
            Tool.ERASER -> if (showEraser) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * density / scale; color = Color.argb(160, 80, 80, 80) }
                c.drawCircle(lastX, lastY, ts.eraserSize / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 255, 255, 255) })
                c.drawCircle(lastX, lastY, ts.eraserSize / 2f, p)
            }
            else -> {}
        }
    }

    /**
     * Trazo en curso por trozos: los trozos terminados no cambian, así la GPU no rehace todo el trazo
     * en cada cuadro. Se pinta opaco dentro de una capa y la opacidad se aplica una sola vez.
     */
    private fun drawLiveChunks(c: Canvas, brush: Brush, dark: Boolean) {
        val n = live.size / 3
        val hl = brush == Brush.RESALTADOR
        val sz = if (hl) ts.hlSize else ts.penSize
        if (snapped || liveBuilt > n) resetLive()
        val seed = liveId.hashCode().toLong()
        while (liveBuilt < n) {
            if (liveChunks.isEmpty() || liveInChunk >= 24) { liveChunks.add(Path().apply { fillType = Path.FillType.WINDING }); liveInChunk = 0 }
            Brushes.addLivePiece(liveChunks[liveChunks.size - 1], brush, sz, live.data, liveBuilt, seed)
            val x = live.data[liveBuilt * 3]
            val y = live.data[liveBuilt * 3 + 1]
            val m = sz * 2.5f + 2f
            liveBox.union(x - m, y - m, x + m, y + m)
            liveBuilt++
            liveInChunk++
        }
        val color = if (hl) ts.hlColor else penColor()
        val layer = Paint()
        layer.alpha = (Color.alpha(color) * Brushes.alphaFactor(brush)).toInt().coerceIn(1, 255)
        if (hl && !dark) layer.blendMode = android.graphics.BlendMode.MULTIPLY
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = color or -0x1000000
        if (brush == Brush.LAPIZ) fill.shader = Brushes.pencilShader(color)
        c.saveLayer(liveBox, layer)
        for (p in liveChunks) c.drawPath(p, fill)
        c.restore()
    }

    private fun resetLive() {
        liveChunks.clear()
        liveBuilt = 0
        liveInChunk = 0
        liveBox.setEmpty()
    }

    private fun drawSelection(c: Canvas) {
        val b = selBounds() ?: return
        c.save()
        pending?.let { c.concat(it) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density / scale
            color = if (selLocked) Color.rgb(230, 140, 30) else Ui.ACCENT
            pathEffect = DashPathEffect(floatArrayOf(6f * density / scale, 4f * density / scale), 0f)
        }
        c.drawRect(b, p)
        if (!selLocked) {
            val hr = 8f * density / scale
            val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
            val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * density / scale; color = Ui.ACCENT }
            c.drawCircle(b.right, b.bottom, hr, fillP)
            c.drawCircle(b.right, b.bottom, hr, ring)
            val ry = b.top - 28f * density / scale
            c.drawLine(b.centerX(), b.top, b.centerX(), ry + hr, ring)
            c.drawCircle(b.centerX(), ry, hr, fillP)
            c.drawCircle(b.centerX(), ry, hr, ring)
        }
        c.restore()
    }

    private fun drawLaser(c: Canvas) {
        val now = System.currentTimeMillis()
        laser.removeAll { now - it.t > 900 }
        if (laser.isEmpty()) return
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 5f * density / scale }
        for (i in 1 until laser.size) {
            val a = laser[i - 1]
            val b = laser[i]
            if (b.t - a.t > 150) continue
            val age = (now - b.t) / 900f
            p.color = Color.argb(((1f - age) * 230).toInt().coerceIn(0, 255), 255, 40, 40)
            c.drawLine(a.x, a.y, b.x, b.y, p)
        }
        val l = laser[laser.size - 1]
        c.drawCircle(l.x, l.y, 6f * density / scale, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 255, 60, 60) })
        postInvalidateOnAnimation()
    }

    private fun drawHover(c: Canvas) {
        val r = when {
            hoverEraser || ts.tool == Tool.ERASER -> ts.eraserSize * scale / 2f
            ts.tool == Tool.PEN -> ts.penSize * scale / 2f
            ts.tool == Tool.HIGHLIGHTER -> ts.hlSize * scale / 2f
            else -> 3f * density
        }
        val col = when {
            hoverEraser || ts.tool == Tool.ERASER -> Color.rgb(90, 90, 90)
            ts.tool == Tool.PEN -> ts.penColor
            ts.tool == Tool.HIGHLIGHTER -> ts.hlColor
            else -> Ui.ACCENT
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * density; color = col }
        c.drawCircle(hoverX, hoverY, max(3f * density, r), p)
    }

    // ---------- Entrada táctil / stylus ----------

    private fun isPen(tt: Int) = tt == MotionEvent.TOOL_TYPE_STYLUS || tt == MotionEvent.TOOL_TYPE_ERASER

    private fun pres(tt: Int, raw: Float): Float =
        if (isPen(tt)) raw.coerceIn(0.01f, 1f).pow(gammaNow) else 0.5f

    private fun effectiveTool(e: MotionEvent, idx: Int): Tool {
        val tt = e.getToolType(idx)
        if (tt == MotionEvent.TOOL_TYPE_ERASER) return Tool.ERASER
        if (tt == MotionEvent.TOOL_TYPE_STYLUS &&
            (e.buttonState and (MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0
        ) {
            return when (Prefs.buttonAction) {
                0 -> Tool.ERASER
                1 -> Tool.LASSO
                else -> ts.tool
            }
        }
        return ts.tool
    }

    private fun fingerCanDraw(): Boolean {
        if (ts.tool == Tool.TEXT || ts.tool == Tool.LASSO || ts.tool == Tool.MAP) return true
        return when (Prefs.stylusMode) {
            0 -> !stylusSeen
            1 -> false
            else -> true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(raw: MotionEvent): Boolean {
        val e = MotionEvent.obtain(raw)
        if (viewRot != 0f) e.transform(unrotMatrix())
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                requestUnbufferedDispatch(e)
                hovering = false
                tapStart = e.eventTime
                tapMax = 1
                navMoved = 0f
                val tt = e.getToolType(0)
                if (isPen(tt) && !stylusSeen) {
                    stylusSeen = true
                    host.stylusDetected()
                }
                val isFinger = tt == MotionEvent.TOOL_TYPE_FINGER
                if (!isFinger || fingerCanDraw()) {
                    mode = Mode.DRAW
                    drawPointer = e.getPointerId(0)
                    drawIsFinger = isFinger
                    beginAction(e, 0, effectiveTool(e, 0))
                } else {
                    mode = Mode.NAV
                    navReset(raw, -1)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                tapMax = max(tapMax, e.pointerCount)
                val ai = e.actionIndex
                val tt = e.getToolType(ai)
                if (isPen(tt)) {
                    if (!(mode == Mode.DRAW && !drawIsFinger)) {
                        if (mode == Mode.DRAW) cancelAction()
                        if (!stylusSeen) { stylusSeen = true; host.stylusDetected() }
                        mode = Mode.DRAW
                        drawPointer = e.getPointerId(ai)
                        drawIsFinger = false
                        beginAction(e, ai, effectiveTool(e, ai))
                    }
                } else {
                    if (mode == Mode.DRAW && drawIsFinger) {
                        cancelAction()
                        mode = Mode.NAV
                        navReset(raw, -1)
                    } else if (mode == Mode.NAV) {
                        navReset(raw, -1)
                    }
                    // Si dibuja el stylus, los dedos/palma se ignoran (rechazo de palma).
                }
            }
            MotionEvent.ACTION_MOVE -> {
                when (mode) {
                    Mode.DRAW -> {
                        val idx = e.findPointerIndex(drawPointer)
                        if (idx >= 0) moveAction(e, idx)
                    }
                    Mode.NAV -> navMove(raw)
                    else -> {}
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val ai = e.actionIndex
                if (mode == Mode.NAV) {
                    navReset(raw, ai)
                } else if (mode == Mode.DRAW && e.getPointerId(ai) == drawPointer) {
                    if ((e.flags and MotionEvent.FLAG_CANCELED) != 0) cancelAction() else { moveAction(e, ai); endAction() }
                    mode = Mode.NONE
                }
            }
            MotionEvent.ACTION_UP -> {
                if (mode == Mode.DRAW) {
                    if ((e.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        cancelAction()
                    } else {
                        val idx = e.findPointerIndex(drawPointer)
                        if (idx >= 0) moveAction(e, idx)
                        endAction()
                    }
                } else if (mode == Mode.NAV) {
                    snapRotation()
                    val quick = e.eventTime - tapStart < 300 && navMoved < touchSlop * 2
                    if (Prefs.tapGestures && quick) {
                        if (tapMax == 2) { undo(); host.message("Deshacer") }
                        else if (tapMax == 3) { redo(); host.message("Rehacer") }
                    }
                }
                mode = Mode.NONE
            }
            MotionEvent.ACTION_CANCEL -> {
                if (mode == Mode.DRAW) cancelAction()
                mode = Mode.NONE
            }
        }
        e.recycle()
        return true
    }

    private fun snapRotation() {
        var r = viewRot % 360f
        if (r > 180f) r -= 360f
        if (r <= -180f) r += 360f
        val near = (r / 90f).roundToInt() * 90f
        if (abs(r - near) < 6f) r = near
        if (r == -180f) r = 180f
        if (r != viewRot) {
            val u0 = unrot(width / 2f, height / 2f)
            viewRot = if (abs(r) < 0.01f) 0f else r
            val u1 = unrot(width / 2f, height / 2f)
            tx += u1[0] - u0[0]
            ty += u1[1] - u0[1]
            clamp()
            invalidate()
        }
    }

    private fun angle(e: MotionEvent, exclude: Int): Float {
        var a = -1
        var b = -1
        for (i in 0 until e.pointerCount) {
            if (i == exclude) continue
            if (a < 0) a = i else if (b < 0) b = i
        }
        if (a < 0 || b < 0) return 0f
        return Math.toDegrees(atan2((e.getY(b) - e.getY(a)).toDouble(), (e.getX(b) - e.getX(a)).toDouble())).toFloat()
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        val tt = e.getToolType(0)
        if (isPen(tt)) {
            when (e.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    hovering = true
                    hoverX = e.x
                    hoverY = e.y
                    hoverEraser = tt == MotionEvent.TOOL_TYPE_ERASER ||
                        (Prefs.buttonAction == 0 && (e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0)
                }
                MotionEvent.ACTION_HOVER_EXIT -> hovering = false
            }
            invalidate()
            return true
        }
        return super.onHoverEvent(e)
    }

    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_SCROLL) {
            val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if ((e.metaState and android.view.KeyEvent.META_CTRL_ON) != 0) {
                zoomAt(e.x, e.y, if (v > 0) 1.1f else 0.9f)
            } else {
                ty += v * 80f * density
            }
            clamp()
            invalidate()
            reportPage()
            return true
        }
        return super.onGenericMotionEvent(e)
    }

    private fun navReset(e: MotionEvent, exclude: Int) {
        var sx = 0f
        var sy = 0f
        var n = 0
        for (i in 0 until e.pointerCount) {
            if (i == exclude) continue
            sx += e.getX(i); sy += e.getY(i); n++
        }
        if (n == 0) return
        lastFx = sx / n
        lastFy = sy / n
        lastSpan = span(e, exclude)
        lastAngle = angle(e, exclude)
    }

    private fun span(e: MotionEvent, exclude: Int): Float {
        var a = -1
        var b = -1
        for (i in 0 until e.pointerCount) {
            if (i == exclude) continue
            if (a < 0) a = i else if (b < 0) b = i
        }
        if (a < 0 || b < 0) return 0f
        return hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b))
    }

    private fun navMove(e: MotionEvent) {
        var sx = 0f
        var sy = 0f
        val n = e.pointerCount
        for (i in 0 until n) { sx += e.getX(i); sy += e.getY(i) }
        val fx = sx / n
        val fy = sy / n
        val sp = span(e, -1)
        val ang = angle(e, -1)
        val dx = fx - lastFx
        val dy = fy - lastFy
        val rr = Math.toRadians(-viewRot.toDouble())
        val cs = kotlin.math.cos(rr).toFloat()
        val sn = kotlin.math.sin(rr).toFloat()
        tx += dx * cs - dy * sn
        ty += dx * sn + dy * cs
        navMoved += abs(dx) + abs(dy)
        if (sp > 0f && lastSpan > 0f) {
            if (Prefs.rotateGesture) {
                var da = ang - lastAngle
                while (da > 180f) da -= 360f
                while (da < -180f) da += 360f
                if (abs(da) > 0.05f) {
                    val u0 = unrot(fx, fy)
                    viewRot += da
                    val u1 = unrot(fx, fy)
                    tx += u1[0] - u0[0]
                    ty += u1[1] - u0[1]
                    navMoved += abs(da) * 3f
                }
            }
            val u = unrot(fx, fy)
            zoomAt(u[0], u[1], sp / lastSpan)
            navMoved += abs(sp - lastSpan)
        }
        lastFx = fx
        lastFy = fy
        lastSpan = sp
        lastAngle = ang
        clamp()
        invalidate()
        reportPage()
    }

    private fun armHold(sx: Float, sy: Float) {
        holdX = sx
        holdY = sy
        removeCallbacks(holdRunnable)
        if (Prefs.holdShape) postDelayed(holdRunnable, 600)
    }

    private fun checkHold(sx: Float, sy: Float) {
        if (hypot(sx - holdX, sy - holdY) > 8f * density) armHold(sx, sy)
    }

    private fun onHold() {
        val t = actTool ?: return
        if ((t != Tool.PEN && t != Tool.HIGHLIGHTER) || snapped || live.size < 9) return
        val pts = live.toArray()
        if (t == Tool.HIGHLIGHTER || ts.brush == Brush.AEROGRAFO) {
            val n = pts.size / 3
            live.clear()
            live.add3(pts[0], pts[1], pts[2])
            live.add3(pts[(n - 1) * 3], pts[(n - 1) * 3 + 1], pts[(n - 1) * 3 + 2])
            snapped = true
        } else {
            val sh = Geo.recognize(pts, penColor(), ts.penSize) ?: return
            liveShape = sh
            snapped = true
        }
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    private fun beginAction(e: MotionEvent, idx: Int, tool: Tool) {
        val sx = e.getX(idx)
        val sy = e.getY(idx)
        gammaNow = Prefs.pressureGamma
        smoothNow = Prefs.smoothing.coerceIn(0f, 0.9f)
        actTool = tool
        actPage = -1
        dragMode = 0
        when (tool) {
            Tool.HAND -> { handX = sx; handY = sy; return }
            Tool.LASER -> {
                laser.add(LaserPt((sx - tx) / scale, (sy - ty) / scale, System.currentTimeMillis()))
                invalidate()
                return
            }
            else -> {}
        }
        val wx = (sx - tx) / scale
        val wy = (sy - ty) / scale
        if (selPage >= 0 && sel.isNotEmpty()) {
            if (tool == Tool.LASSO && !selLocked) {
                val lx = wx - left(selPage)
                val ly = wy - tops[selPage]
                val h = hitSelection(lx, ly)
                if (h != 0) {
                    dragMode = h
                    dragBounds = RectF(selBounds() ?: RectF())
                    startX = lx
                    startY = ly
                    pending = Matrix()
                    val hide = HashSet<String>(sel)
                    for (it in nb.pages[selPage].items) if (it is LinkItem && (it.from in sel || it.to in sel)) hide.add(it.id)
                    dragHide = hide
                    nb.pages[selPage].dirty = true
                    return
                }
            }
            clearSelection()
        }
        val pi = pageAt(wx, wy)
        if (pi < 0) { actTool = null; return }
        val creates = tool == Tool.PEN || tool == Tool.HIGHLIGHTER || tool == Tool.SHAPE || tool == Tool.TAPE || tool == Tool.MAP
        val al = nb.pages[pi].active()
        if (creates && (!al.visible || al.locked)) {
            host.message("La capa activa «${al.name}» está " + (if (!al.visible) "oculta" else "bloqueada"))
            actTool = null
            return
        }
        actPage = pi
        refreshLinks(nb.pages[pi])
        val lx = wx - left(pi)
        val ly = wy - tops[pi]
        startX = lx; startY = ly
        lastX = lx; lastY = ly
        val p = pres(e.getToolType(idx), e.getPressure(idx))
        when (tool) {
            Tool.PEN, Tool.HIGHLIGHTER -> {
                live.clear()
                resetLive()
                liveShape = null
                snapped = false
                liveId = newId()
                smX = lx; smY = ly
                rawX = lx; rawY = ly; rawP = p
                live.add3(lx, ly, p)
                armHold(sx, sy)
            }
            Tool.ERASER -> {
                eraseBefore = nb.pages[pi].items.toList()
                eraseChanged = false
                showEraser = true
                eraseAt(lx, ly)
            }
            Tool.LASSO -> {
                lasso.clear()
                lasso.add2(lx, ly)
            }
            Tool.SHAPE -> liveShape = Geo.makeShape(ts.shapeKind, lx, ly, lx, ly, ts.shapeColor, ts.shapeWidth, ts.shapeFill)
            Tool.TAPE -> liveTape = TapeItem(newId(), null, false, lx, ly, lx, ly, ts.tapeWidth, ts.tapeColor, ts.tapePattern)
            Tool.MAP -> {
                val page = nb.pages[pi]
                mapFrom = page.items.lastOrNull { it is NodeItem && page.editable(it) && Geo.itemHit(it, lx, ly, 2f) } as? NodeItem
            }
            else -> {}
        }
        invalidate()
    }

    private fun moveAction(e: MotionEvent, idx: Int) {
        val tt = e.getToolType(idx)
        for (h in 0 until e.historySize) {
            handleMove(e.getHistoricalX(idx, h), e.getHistoricalY(idx, h), pres(tt, e.getHistoricalPressure(idx, h)))
        }
        handleMove(e.getX(idx), e.getY(idx), pres(tt, e.getPressure(idx)))
        invalidate()
    }

    private fun handleMove(sx: Float, sy: Float, p: Float) {
        val tool = actTool ?: return
        if (tool == Tool.HAND) {
            tx += sx - handX
            ty += sy - handY
            handX = sx
            handY = sy
            clamp()
            reportPage()
            return
        }
        if (tool == Tool.LASER) {
            laser.add(LaserPt((sx - tx) / scale, (sy - ty) / scale, System.currentTimeMillis()))
            return
        }
        if (dragMode != 0) {
            if (selPage < 0) return
            updateDrag((sx - tx) / scale - left(selPage), (sy - ty) / scale - tops[selPage])
            return
        }
        val pi = actPage
        if (pi < 0) return
        val lx = (sx - tx) / scale - left(pi)
        val ly = (sy - ty) / scale - tops[pi]
        when (tool) {
            Tool.PEN, Tool.HIGHLIGHTER -> {
                if (snapped) {
                    if (liveShape == null && live.size >= 6) {
                        live.data[3] = lx
                        live.data[4] = ly
                    }
                    return
                }
                checkHold(sx, sy)
                smX += (lx - smX) * (1f - smoothNow)
                smY += (ly - smY) * (1f - smoothNow)
                rawX = lx; rawY = ly; rawP = p
                val n = live.size
                val minD = if (tool == Tool.PEN && ts.brush == Brush.AEROGRAFO) ts.penSize * 0.3f else max(0.8f / scale, 0.35f)
                if (hypot(smX - live.data[n - 3], smY - live.data[n - 2]) >= minD) live.add3(smX, smY, p)
            }
            Tool.ERASER -> {
                eraseSegment(lastX, lastY, lx, ly)
                lastX = lx
                lastY = ly
            }
            Tool.LASSO -> {
                val n = lasso.size
                if (hypot(lx - lasso.data[n - 2], ly - lasso.data[n - 1]) > 2f / scale) lasso.add2(lx, ly)
            }
            Tool.SHAPE -> liveShape = Geo.makeShape(ts.shapeKind, startX, startY, lx, ly, ts.shapeColor, ts.shapeWidth, ts.shapeFill)
            Tool.TAPE -> liveTape = liveTape?.copy(x1 = lx, y1 = ly)
            Tool.MAP -> { lastX = lx; lastY = ly }
            else -> {}
        }
    }

    private fun endAction() {
        removeCallbacks(holdRunnable)
        val tool = actTool ?: return
        actTool = null
        if (dragMode != 0) {
            commitDrag()
            dragMode = 0
            invalidate()
            return
        }
        val pi = actPage
        when (tool) {
            Tool.PEN, Tool.HIGHLIGHTER -> if (pi >= 0) commitLive(pi, tool)
            Tool.ERASER -> {
                val b = eraseBefore
                if (pi >= 0 && b != null && eraseChanged) pushEdit(nb.pages[pi], b)
                eraseBefore = null
                showEraser = false
            }
            Tool.LASSO -> if (pi >= 0) finishLasso(pi)
            Tool.SHAPE -> {
                val s = liveShape
                if (pi >= 0 && s != null) {
                    val b = s.bounds()
                    val minSize = 4f + s.width * 2f
                    if (b.width() > minSize || b.height() > minSize) edit(pi) { it.items.add(stamp(it, s)) }
                }
                liveShape = null
            }
            Tool.TAPE -> {
                val t = liveTape
                if (pi >= 0 && t != null && hypot(t.x1 - t.x0, t.y1 - t.y0) > 8f) edit(pi) { it.items.add(stamp(it, t)) }
                liveTape = null
            }
            Tool.MAP -> if (pi >= 0) {
                val page = nb.pages[pi]
                val from = mapFrom
                val moved = hypot(lastX - startX, lastY - startY) > 10f / scale
                if (!moved) {
                    host.mapTap(pi, from, startX, startY)
                } else if (from != null) {
                    val target = page.items.lastOrNull { it is NodeItem && it.id != from.id && page.editable(it) && Geo.itemHit(it, lastX, lastY, 4f) } as? NodeItem
                    if (target != null) addLink(pi, from.id, target.id) else host.mapLinkNew(pi, from, lastX, lastY)
                }
                mapFrom = null
            }
            Tool.TEXT -> if (pi >= 0) {
                val page = nb.pages[pi]
                val hit = page.items.lastOrNull { page.editable(it) && (it is TextItem || it is StickyItem || it is NodeItem || it is TableItem) && Geo.itemHit(it, startX, startY, 4f) }
                if (hit == null || hit is TextItem) host.editText(pi, hit as? TextItem, startX, startY) else host.editItem(pi, hit)
            }
            else -> {}
        }
        actPage = -1
        invalidate()
    }

    private fun cancelAction() {
        removeCallbacks(holdRunnable)
        if (actTool == Tool.ERASER) {
            val b = eraseBefore
            if (actPage >= 0 && b != null && eraseChanged) {
                val pg = nb.pages[actPage]
                pg.items.clear()
                pg.items.addAll(b)
                pg.dirty = true
            }
        }
        if (dragMode != 0) {
            pending = null
            dragMode = 0
            if (selPage >= 0) nb.pages[selPage].dirty = true
        }
        actTool = null
        actPage = -1
        live.clear()
        resetLive()
        dragHide = null
        liveShape = null
        liveTape = null
        mapFrom = null
        lasso.clear()
        eraseBefore = null
        showEraser = false
        invalidate()
    }

    private fun commitLive(pi: Int, tool: Tool) {
        val shape = liveShape
        if (snapped && shape != null) {
            edit(pi) { it.items.add(stamp(it, shape)) }
        } else if (live.size >= 3) {
            if (!snapped) {
                val n = live.size
                if (hypot(rawX - live.data[n - 3], rawY - live.data[n - 2]) > 0.3f) live.add3(rawX, rawY, rawP)
            }
            val hl = tool == Tool.HIGHLIGHTER
            val st = StrokeItem(
                liveId, null, false,
                if (hl) Brush.RESALTADOR else ts.brush,
                if (hl) ts.hlColor else penColor(),
                if (hl) ts.hlSize else ts.penSize,
                live.toArray(),
                if (!hl && ts.brush == Brush.CUSTOM) ts.customBrush else null
            )
            edit(pi) { it.items.add(stamp(it, st)) }
        }
        live.clear()
        resetLive()
        liveShape = null
        snapped = false
    }

    // ---------- Borrador ----------

    private fun eraseSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        val r = ts.eraserSize / 2f
        val d = hypot(x1 - x0, y1 - y0)
        val steps = max(1, (d / max(0.5f, r * 0.5f)).toInt())
        for (k in 1..steps) {
            val t = k.toFloat() / steps
            eraseAt(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)
        }
    }

    private fun eraseAt(x: Float, y: Float) {
        if (actPage < 0) return
        val page = nb.pages[actPage]
        val r = ts.eraserSize / 2f
        var any = false
        for (it in page.items) {
            if (!erasable(page, it)) continue
            val b = it.bounds()
            if (x < b.left - r || x > b.right + r || y < b.top - r || y > b.bottom + r) continue
            any = true
            break
        }
        if (!any) return
        val out = ArrayList<Item>(page.items.size)
        var changed = false
        for (it in page.items) {
            if (!erasable(page, it)) { out.add(it); continue }
            if (ts.eraserHlOnly && !(it is StrokeItem && it.brush == Brush.RESALTADOR)) { out.add(it); continue }
            val b = it.bounds()
            if (x < b.left - r || x > b.right + r || y < b.top - r || y > b.bottom + r) { out.add(it); continue }
            if (ts.eraserMode == EraserMode.TRAZO || it !is StrokeItem) {
                if (Geo.itemHit(it, x, y, r)) changed = true else out.add(it)
            } else {
                val parts = Geo.splitStroke(it, x, y, r)
                if (parts == null) out.add(it) else { changed = true; out.addAll(parts) }
            }
        }
        if (changed) {
            page.items.clear()
            page.items.addAll(out)
            page.dirty = true
            eraseChanged = true
        }
    }

    private fun erasable(page: Page, it: Item): Boolean =
        page.editable(it) && (it is StrokeItem || it is ShapeItem || it is TapeItem || it is LinkItem)

    // ---------- Lazo y selección ----------

    private fun finishLasso(pi: Int) {
        val page = nb.pages[pi]
        val poly = lasso.toArray()
        lasso.clear()
        var len = 0f
        for (i in 1 until poly.size / 2) len += hypot(poly[i * 2] - poly[i * 2 - 2], poly[i * 2 + 1] - poly[i * 2 - 1])
        if (len < 12f / scale) {
            val hit = page.items.lastOrNull { it !is LinkItem && page.layerOf(it).let { l -> l.visible && !l.locked } && Geo.itemHit(it, startX, startY, 6f / scale) }
            if (hit != null) selectItems(pi, listOf(hit), hit.locked)
            return
        }
        val chosen = page.items.filter { it !is LinkItem && page.editable(it) && Geo.itemInLasso(it, poly) }
        if (chosen.isNotEmpty()) selectItems(pi, chosen, false)
    }

    private fun selectItems(pi: Int, chosen: List<Item>, locked: Boolean) {
        val ids = chosen.map { it.id }.toHashSet()
        val groups = HashSet<String>()
        for (c in chosen) {
            val g = c.groupId
            if (g != null) groups.add(g)
        }
        sel.clear()
        for (it in nb.pages[pi].items) {
            val g = it.groupId
            if (it.id in ids || (g != null && g in groups)) sel.add(it.id)
        }
        for (it in nb.pages[pi].items) if (it is LinkItem && it.from in sel && it.to in sel) sel.add(it.id)
        selPage = pi
        selLocked = locked
        host.selectionChanged()
        invalidate()
    }

    fun selectAll(pi: Int) {
        if (pi !in nb.pages.indices) return
        val page = nb.pages[pi]
        val items = page.items.filter { it !is LinkItem && page.editable(it) }
        if (items.isEmpty()) return
        selectItems(pi, items, false)
    }

    fun clearSelection() {
        if (sel.isEmpty() && selPage < 0) return
        sel.clear()
        selPage = -1
        selLocked = false
        pending = null
        host.selectionChanged()
        invalidate()
    }

    fun selectedItems(): List<Item> =
        if (selPage !in nb.pages.indices) emptyList() else nb.pages[selPage].items.filter { it.id in sel }

    fun selBounds(): RectF? {
        if (selPage !in nb.pages.indices) return null
        var r: RectF? = null
        for (it in nb.pages[selPage].items) {
            if (it.id !in sel || it is LinkItem) continue
            val b = it.bounds()
            if (r == null) r = RectF(b) else r.union(b)
        }
        return r
    }

    private fun hitSelection(lx: Float, ly: Float): Int {
        val b = selBounds() ?: return 0
        val hr = 20f * density / scale
        if (hypot(lx - b.right, ly - b.bottom) < hr) return 2
        if (hypot(lx - b.centerX(), ly - (b.top - 28f * density / scale)) < hr) return 3
        if (lx >= b.left - hr / 2f && lx <= b.right + hr / 2f && ly >= b.top - hr / 2f && ly <= b.bottom + hr / 2f) return 1
        return 0
    }

    private fun updateDrag(lx: Float, ly: Float) {
        val b = dragBounds
        val m = Matrix()
        when (dragMode) {
            1 -> m.setTranslate(lx - startX, ly - startY)
            2 -> {
                val d0 = max(1f, hypot(startX - b.left, startY - b.top))
                val s = (hypot(lx - b.left, ly - b.top) / d0).coerceIn(0.05f, 30f)
                m.setScale(s, s, b.left, b.top)
            }
            3 -> {
                val cx = b.centerX()
                val cy = b.centerY()
                var deg = Math.toDegrees((atan2(ly - cy, lx - cx) - atan2(startY - cy, startX - cx)).toDouble()).toFloat()
                val snap = (deg / 15f).roundToInt() * 15f
                if (abs(deg - snap) < 3f) deg = snap
                m.setRotate(deg, cx, cy)
            }
        }
        pending = m
    }

    private fun commitDrag() {
        dragHide = null
        val m = pending ?: return
        pending = null
        if (selPage < 0) return
        nb.pages[selPage].dirty = true
        if (m.isIdentity) return
        mapSel { it.transformed(m) }
        host.selectionChanged()
    }

    private fun mapSel(f: (Item) -> Item) {
        edit(selPage) { p ->
            for (i in p.items.indices) {
                val item = p.items[i]
                if (item.id in sel) p.items[i] = f(item)
            }
        }
    }

    private fun remap(items: List<Item>): List<Item> {
        val gm = HashMap<String, String>()
        val idm = HashMap<String, String>()
        for (it in items) idm[it.id] = newId()
        return items.map { item ->
            val g = item.groupId
            var n: Item = item.withId(idm[item.id] ?: newId()).withGroup(if (g == null) null else gm.getOrPut(g) { newId() }).withLocked(false)
            if (n is LinkItem) n = n.copy(from = idm[n.from] ?: n.from, to = idm[n.to] ?: n.to)
            n
        }
    }

    // ---------- Acciones de selección (las usa la barra) ----------

    fun deleteSel() {
        if (sel.isEmpty()) return
        edit(selPage) { p -> p.items.removeAll { it.id in sel } }
        clearSelection()
    }

    fun duplicateSel() {
        val items = selectedItems()
        if (items.isEmpty()) return
        val pi = selPage
        val m = Matrix().apply { setTranslate(18f, 18f) }
        val copies = remap(items).map { it.transformed(m) }
        edit(pi) { p -> p.items.addAll(copies.map { stamp(p, it, true) }) }
        selectItems(pi, copies, false)
    }

    fun copySel() {
        val items = selectedItems()
        if (items.isEmpty()) return
        clipboard = items
        host.message("Copiado")
    }

    fun cutSel() {
        copySel()
        deleteSel()
    }

    fun paste() {
        if (clipboard.isEmpty()) { host.message("No hay nada copiado"); return }
        val pi = currentPage()
        val m = Matrix().apply { setTranslate(18f, 18f) }
        val items = remap(clipboard).map { it.transformed(m) }
        edit(pi) { p -> p.items.addAll(items.map { stamp(p, it, true) }) }
        selectItems(pi, items, false)
    }

    fun recolorSel(c: Int) = mapSel { it.withColor(c) }

    fun groupSel() {
        val g = newId()
        mapSel { it.withGroup(g) }
        host.selectionChanged()
        host.message("Agrupado")
    }

    fun ungroupSel() {
        mapSel { it.withGroup(null) }
        host.selectionChanged()
        host.message("Desagrupado")
    }

    fun lockSel() {
        mapSel { it.withLocked(true) }
        selLocked = true
        host.selectionChanged()
        host.message("Bloqueado: no se moverá ni se borrará")
    }

    fun unlockSel() {
        mapSel { it.withLocked(false) }
        selLocked = false
        host.selectionChanged()
        invalidate()
    }

    fun unlockAll(pi: Int) {
        edit(pi) { p -> for (i in p.items.indices) if (p.items[i].locked) p.items[i] = p.items[i].withLocked(false) }
        host.message("Todo desbloqueado")
    }

    fun frontSel() {
        edit(selPage) { p ->
            val s = p.items.filter { it.id in sel }
            p.items.removeAll { it.id in sel }
            p.items.addAll(s)
        }
    }

    fun backSel() {
        edit(selPage) { p ->
            val s = p.items.filter { it.id in sel }
            p.items.removeAll { it.id in sel }
            p.items.addAll(0, s)
        }
    }

    fun smoothSel() {
        mapSel { if (it is StrokeItem) Geo.smooth(it) else it }
        host.message("Trazos suavizados")
    }

    fun replaceWithText(ids: Set<String>, t: TextItem, removeStrokes: Boolean) {
        val pi = selPage
        if (pi < 0) return
        edit(pi) { p ->
            if (removeStrokes) p.items.removeAll { it.id in ids }
            p.items.add(stamp(p, t))
        }
        selectItems(pi, listOf(t), false)
    }

    fun replaceItem(pi: Int, old: Item, new: Item) {
        edit(pi) { p ->
            val i = p.items.indexOfFirst { it.id == old.id }
            if (i >= 0) p.items[i] = new else p.items.add(new)
        }
        if (selPage == pi) host.selectionChanged()
    }

    fun putNew(pi: Int, item: Item) {
        edit(pi) { it.items.add(stamp(it, item)) }
    }

    // ---------- Mapas conceptuales, inserciones y capas ----------

    fun makeNode(text: String, x: Float, y: Float): NodeItem {
        val size = 13f
        val longest = text.lines().maxOfOrNull { it.length } ?: 1
        val w = (longest * size * 0.58f + size * 2.4f).coerceIn(90f, 230f)
        val perLine = max(1f, (w - size * 1.2f) / (size * 0.58f))
        var lines = 0
        for (ln in text.lines()) lines += max(1, ceil(ln.length / perLine).toInt())
        val h = max(44f, lines * size * 1.15f + size * 1.8f)
        val stroke = ts.nodeColor
        val fill = Color.rgb((Color.red(stroke) + 255 * 4) / 5, (Color.green(stroke) + 255 * 4) / 5, (Color.blue(stroke) + 255 * 4) / 5)
        return NodeItem(newId(), null, false, text, ts.nodeShape, fill, stroke, Color.rgb(25, 25, 28), size, x, y, w, h, 0f)
    }

    fun addLink(pi: Int, from: String, to: String) {
        if (pi !in nb.pages.indices) return
        val page = nb.pages[pi]
        if (page.items.any { it is LinkItem && ((it.from == from && it.to == to) || (it.from == to && it.to == from)) }) return
        edit(pi) { it.items.add(stamp(it, LinkItem(newId(), null, false, from, to, Color.rgb(90, 95, 105), 1.6f, true))) }
    }

    fun addNode(pi: Int, node: NodeItem, linkFrom: String?) {
        if (pi !in nb.pages.indices) return
        edit(pi) { p ->
            p.items.add(stamp(p, node))
            if (linkFrom != null) p.items.add(stamp(p, LinkItem(newId(), null, false, linkFrom, node.id, Color.rgb(90, 95, 105), 1.6f, true)))
        }
    }

    fun visibleCenter(pi: Int): FloatArray {
        val page = nb.pages[pi]
        val x = ((width / 2f - tx) / scale - left(pi)).coerceIn(40f, max(40f, page.w - 40f))
        val y = ((height / 2f - ty) / scale - tops[pi]).coerceIn(40f, max(40f, page.h - 40f))
        return floatArrayOf(x, y)
    }

    /** Inserta objetos centrados en la vista actual y los deja seleccionados. */
    fun insertCentered(items: List<Item>) {
        if (items.isEmpty()) return
        val pi = currentPage()
        val page = nb.pages[pi]
        val al = page.active()
        if (!al.visible || al.locked) { host.message("La capa activa está oculta o bloqueada"); return }
        var r: RectF? = null
        for (it in items) {
            if (it is LinkItem) continue
            val b = it.bounds()
            if (r == null) r = RectF(b) else r.union(b)
        }
        val box = r ?: RectF()
        val c = visibleCenter(pi)
        val m = Matrix().apply { setTranslate(c[0] - box.centerX(), c[1] - box.centerY()) }
        val placed = items.map { it.transformed(m) }
        edit(pi) { p -> p.items.addAll(placed.map { stamp(p, it) }) }
        selectItems(pi, placed, false)
    }

    fun putAll(pi: Int, items: List<Item>) {
        if (items.isEmpty()) return
        edit(pi) { it.items.addAll(items) }
    }

    fun removeLayerItems(pi: Int, layerId: String) {
        if (pi !in nb.pages.indices) return
        val page = nb.pages[pi]
        edit(pi) { p -> p.items.removeAll { page.layerIdOf(it) == layerId } }
    }

    fun moveSelToLayer(layerId: String) {
        mapSel { it.withLayer(layerId) }
        host.message("Movido a la capa")
    }

    fun layersChanged(pi: Int) {
        if (pi in nb.pages.indices) nb.pages[pi].dirty = true
        clearSelection()
        nb.modified = true
        invalidate()
    }

    fun removeItem(pi: Int, id: String) {
        edit(pi) { p -> p.items.removeAll { it.id == id } }
        clearSelection()
    }

    fun clearPage(pi: Int) {
        edit(pi) { it.items.clear() }
        clearSelection()
    }

    fun addImage(file: String, bw: Int, bh: Int) {
        if (bw <= 0 || bh <= 0) return
        val pi = currentPage()
        val page = nb.pages[pi]
        val s = min(page.w * 0.6f / bw, page.h * 0.45f / bh)
        val w = bw * s
        val h = bh * s
        var cx = (width / 2f - tx) / scale - left(pi)
        var cy = (height / 2f - ty) / scale - tops[pi]
        cx = cx.coerceIn(w / 2f, max(w / 2f, page.w - w / 2f))
        cy = cy.coerceIn(h / 2f, max(h / 2f, page.h - h / 2f))
        val item = ImageItem(newId(), null, false, file, file, cx, cy, w, h, 0f, page.active().id)
        edit(pi) { it.items.add(item) }
        if (ts.tool != Tool.LASSO) host.message("Imagen agregada. Usa Lazo para moverla.")
        selectItems(pi, listOf(item), false)
    }

    // ---------- Hojas ----------

    fun addPage(index: Int, like: Page?) {
        val p = Page(
            size = like?.size ?: PaperSize.CARTA,
            landscape = like?.landscape ?: false,
            template = like?.template ?: Template.RAYA,
            paper = like?.paper ?: Color.WHITE
        )
        nb.pages.add(index.coerceIn(0, nb.pages.size), p)
        pagesChanged()
        scrollToPage(nb.pages.indexOf(p))
    }

    fun duplicatePage(i: Int) {
        if (i !in nb.pages.indices) return
        nb.pages.add(i + 1, nb.pages[i].copyPage())
        pagesChanged()
        scrollToPage(i + 1)
    }

    fun deletePage(i: Int) {
        if (i !in nb.pages.indices) return
        if (nb.pages.size <= 1) { clearPage(i); return }
        nb.pages.removeAt(i)
        pagesChanged()
    }

    fun movePage(i: Int, d: Int) {
        val j = i + d
        if (i !in nb.pages.indices || j !in nb.pages.indices) return
        val p = nb.pages.removeAt(i)
        nb.pages.add(j, p)
        pagesChanged()
        scrollToPage(j)
    }

    fun setFormat(indices: List<Int>, size: PaperSize, land: Boolean, tpl: Template, paper: Int) {
        for (i in indices) {
            if (i !in nb.pages.indices) continue
            val p = nb.pages[i]
            p.size = size
            p.landscape = land
            p.template = tpl
            p.paper = paper
            p.dirty = true
        }
        pagesChanged()
    }

    private fun pagesChanged() {
        clearSelection()
        nb.modified = true
        relayout()
        forceReportPage()
        host.historyChanged()
    }
}
