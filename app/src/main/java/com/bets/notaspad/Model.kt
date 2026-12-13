package com.bets.notaspad

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.RenderNode
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

fun newId(): String = UUID.randomUUID().toString().replace("-", "").substring(0, 16)

/** 1 mm en puntos (unidad de la hoja = punto tipográfico 1/72"). */
const val MM = 2.8346457f

enum class PaperSize(val label: String, val w: Float, val h: Float) {
    CARTA("Carta (Letter)", 612f, 792f),
    A4("A4", 595f, 842f),
    OFICIO("Oficio México", 612f, 964f),
    LEGAL("Legal (EE. UU.)", 612f, 1008f),
    A5("A5", 420f, 595f),
    A3("A3", 842f, 1191f),
    FRANCESA("Francesa 16.5 × 21 cm", 468f, 595f),
    TABLOIDE("Tabloide", 792f, 1224f),
    CUADRADA("Cuadrada", 700f, 700f),
    PANTALLA("Pantalla 16:10", 1000f, 625f)
}

enum class Template(val label: String) {
    BLANCO("Blanco"),
    RAYA("Raya"),
    RAYA_ANGOSTA("Raya angosta"),
    DOBLE_RAYA("Doble raya"),
    CUADRO_CHICO("Cuadrícula chica 5 mm"),
    CUADRO_GRANDE("Cuadrícula grande 7 mm"),
    MILIMETRICO("Milimétrico"),
    FRANCES("Francés (Seyès)"),
    PUNTOS("Puntos"),
    CORNELL("Cornell"),
    PENTAGRAMA("Pentagrama"),
    ISOMETRICO("Isométrico")
}

enum class Brush(val label: String) {
    PLUMA("Bolígrafo"),
    FUENTE("Pluma fuente"),
    PINCEL("Pincel"),
    LAPIZ("Lápiz"),
    PLUMON("Plumón"),
    CALIGRAFIA("Caligrafía"),
    AEROGRAFO("Aerógrafo"),
    NEON("Neón"),
    RESALTADOR("Resaltador"),
    CUSTOM("Personalizado")
}

enum class ShapeKind(val label: String) {
    LINEA("Línea"),
    FLECHA("Flecha"),
    RECTANGULO("Rectángulo"),
    ELIPSE("Elipse"),
    TRIANGULO("Triángulo"),
    ROMBO("Rombo"),
    ESTRELLA("Estrella"),
    HEXAGONO("Hexágono"),
    POLIGONO("Polígono")
}

val PAPER_COLORS: List<Pair<String, Int>> = listOf(
    "Blanco" to Color.rgb(255, 255, 255),
    "Crema" to Color.rgb(251, 246, 232),
    "Amarillo" to Color.rgb(255, 248, 205),
    "Gris claro" to Color.rgb(241, 242, 244),
    "Verde suave" to Color.rgb(234, 245, 236),
    "Azul suave" to Color.rgb(234, 241, 251),
    "Rosa suave" to Color.rgb(252, 236, 240),
    "Pizarra" to Color.rgb(43, 47, 54),
    "Negro" to Color.rgb(18, 18, 20)
)

val COVER_COLORS: List<Int> = listOf(
    Color.rgb(47, 107, 255), Color.rgb(226, 72, 72), Color.rgb(32, 160, 110), Color.rgb(250, 160, 40),
    Color.rgb(130, 80, 220), Color.rgb(236, 90, 160), Color.rgb(40, 44, 52), Color.rgb(0, 150, 170),
    Color.rgb(150, 110, 80), Color.rgb(120, 130, 140)
)

fun luminance(c: Int): Float = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f

inline fun <reified T : Enum<T>> enumOr(name: String?, def: T): T =
    try { if (name.isNullOrEmpty()) def else enumValueOf<T>(name) } catch (e: Exception) { def }

fun floatsToB64(a: FloatArray): String {
    val bb = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    bb.asFloatBuffer().put(a)
    return Base64.encodeToString(bb.array(), Base64.NO_WRAP)
}

fun b64ToFloats(s: String): FloatArray {
    val bytes = Base64.decode(s, Base64.NO_WRAP)
    val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    val a = FloatArray(fb.remaining())
    fb.get(a)
    return a
}

fun rotatedBounds(cx: Float, cy: Float, w: Float, h: Float, rot: Float): RectF {
    val r = Math.toRadians(rot.toDouble())
    val c = abs(cos(r)).toFloat()
    val s = abs(sin(r)).toFloat()
    val bw = w * c + h * s
    val bh = w * s + h * c
    return RectF(cx - bw / 2f, cy - bh / 2f, cx + bw / 2f, cy + bh / 2f)
}

/** Objetos de la hoja. Son inmutables: cualquier cambio crea una copia (permite deshacer barato). */
sealed class Item {
    abstract val id: String
    abstract val groupId: String?
    abstract val locked: Boolean
    abstract val layer: String

    @JvmField var cache: Any? = null
    private var bnd: RectF? = null

    fun resetBounds() { bnd = null }

    fun bounds(): RectF {
        val b = bnd
        if (b != null) return b
        val c = computeBounds()
        bnd = c
        return c
    }

    protected abstract fun computeBounds(): RectF
}

data class StrokeItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val brush: Brush,
    val color: Int,
    val size: Float,
    /** x, y, presión */
    val pts: FloatArray,
    val custom: String? = null,
    override val layer: String = ""
) : Item() {
    val count: Int get() = pts.size / 3

    override fun computeBounds(): RectF {
        if (count == 0) return RectF()
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until count) {
            val x = pts[i * 3]; val y = pts[i * 3 + 1]
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            if (y > b) b = y
        }
        val pad = when (brush) {
            Brush.AEROGRAFO -> size * 1.6f
            Brush.NEON -> size * 2.5f
            Brush.PINCEL, Brush.FUENTE -> size * 1.2f
            Brush.CALIGRAFIA -> size * 1.4f
            Brush.CUSTOM -> size * 1.6f
            else -> size * 0.8f
        } + 1f
        return RectF(l - pad, t - pad, r + pad, b + pad)
    }
}

data class ShapeItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val kind: ShapeKind,
    /** x, y */
    val pts: FloatArray,
    val closed: Boolean,
    val color: Int,
    val width: Float,
    val fill: Int,
    val arrow: Boolean,
    override val layer: String = ""
) : Item() {
    override fun computeBounds(): RectF {
        val n = pts.size / 2
        if (n == 0) return RectF()
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until n) {
            val x = pts[i * 2]; val y = pts[i * 2 + 1]
            if (x < l) l = x
            if (x > r) r = x
            if (y < t) t = y
            if (y > b) b = y
        }
        val pad = width * (if (arrow) 5f else 1f) + 1f
        return RectF(l - pad, t - pad, r + pad, b + pad)
    }
}

data class ImageItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val file: String,
    val orig: String,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val rot: Float,
    override val layer: String = ""
) : Item() {
    override fun computeBounds(): RectF = rotatedBounds(cx, cy, w, h, rot)
}

data class TextItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val text: String,
    val font: String,
    val size: Float,
    val color: Int,
    val bold: Boolean,
    val italic: Boolean,
    val align: Int,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val rot: Float,
    override val layer: String = ""
) : Item() {
    override fun computeBounds(): RectF {
        val h = Render.textLayout(this).height.toFloat()
        return rotatedBounds(cx, cy, w, h, rot)
    }
}

/** Nota adhesiva (post-it). */
data class StickyItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val text: String,
    val color: Int,
    val textColor: Int,
    val font: String,
    val size: Float,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val rot: Float,
    override val layer: String = ""
) : Item() {
    override fun computeBounds(): RectF = rotatedBounds(cx, cy, w, h, rot)
}

/** Tabla de filas × columnas. */
data class TableItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val rows: Int,
    val cols: Int,
    val cells: List<String>,
    val header: Boolean,
    val lineColor: Int,
    val headColor: Int,
    val textColor: Int,
    val size: Float,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val rot: Float,
    override val layer: String = ""
) : Item() {
    override fun computeBounds(): RectF = rotatedBounds(cx, cy, w, h, rot)
    fun cell(r: Int, c: Int): String = cells.getOrElse(r * cols + c) { "" }
}

/** Cinta decorativa (washi tape). */
data class TapeItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val width: Float,
    val color: Int,
    val pattern: Int,
    override val layer: String = ""
) : Item() {
    override fun computeBounds(): RectF {
        val p = width * 0.8f + 2f
        return RectF(kotlin.math.min(x0, x1) - p, kotlin.math.min(y0, y1) - p, kotlin.math.max(x0, x1) + p, kotlin.math.max(y0, y1) + p)
    }
}

/** Nodo de mapa conceptual. shape: 0 redondeado, 1 elipse, 2 rectángulo, 3 nube/píldora */
data class NodeItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val text: String,
    val shape: Int,
    val fill: Int,
    val stroke: Int,
    val textColor: Int,
    val size: Float,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val h: Float,
    val rot: Float,
    override val layer: String = ""
) : Item() {
    override fun computeBounds(): RectF = rotatedBounds(cx, cy, w, h, rot)
}

/** Conector entre dos nodos; sus extremos siguen a los nodos. */
data class LinkItem(
    override val id: String,
    override val groupId: String?,
    override val locked: Boolean,
    val from: String,
    val to: String,
    val color: Int,
    val width: Float,
    val arrow: Boolean,
    override val layer: String = ""
) : Item() {
    @JvmField var ex0 = 0f
    @JvmField var ey0 = 0f
    @JvmField var ex1 = 0f
    @JvmField var ey1 = 0f

    override fun computeBounds(): RectF {
        val p = width * 5f + 2f
        return RectF(kotlin.math.min(ex0, ex1) - p, kotlin.math.min(ey0, ey1) - p, kotlin.math.max(ex0, ex1) + p, kotlin.math.max(ey0, ey1) + p)
    }
}

fun Item.withLayer(l: String): Item = when (this) {
    is StrokeItem -> copy(layer = l)
    is ShapeItem -> copy(layer = l)
    is ImageItem -> copy(layer = l)
    is TextItem -> copy(layer = l)
    is StickyItem -> copy(layer = l)
    is TableItem -> copy(layer = l)
    is TapeItem -> copy(layer = l)
    is NodeItem -> copy(layer = l)
    is LinkItem -> copy(layer = l)
}

fun Item.withId(nid: String): Item = when (this) {
    is StrokeItem -> copy(id = nid)
    is ShapeItem -> copy(id = nid)
    is ImageItem -> copy(id = nid)
    is TextItem -> copy(id = nid)
    is StickyItem -> copy(id = nid)
    is TableItem -> copy(id = nid)
    is TapeItem -> copy(id = nid)
    is NodeItem -> copy(id = nid)
    is LinkItem -> copy(id = nid)
}

fun Item.withLocked(v: Boolean): Item = when (this) {
    is StrokeItem -> copy(locked = v)
    is ShapeItem -> copy(locked = v)
    is ImageItem -> copy(locked = v)
    is TextItem -> copy(locked = v)
    is StickyItem -> copy(locked = v)
    is TableItem -> copy(locked = v)
    is TapeItem -> copy(locked = v)
    is NodeItem -> copy(locked = v)
    is LinkItem -> copy(locked = v)
}

fun Item.withGroup(g: String?): Item = when (this) {
    is StrokeItem -> copy(groupId = g)
    is ShapeItem -> copy(groupId = g)
    is ImageItem -> copy(groupId = g)
    is TextItem -> copy(groupId = g)
    is StickyItem -> copy(groupId = g)
    is TableItem -> copy(groupId = g)
    is TapeItem -> copy(groupId = g)
    is NodeItem -> copy(groupId = g)
    is LinkItem -> copy(groupId = g)
}

fun Item.withColor(c: Int): Item = when (this) {
    is StrokeItem -> copy(color = Color.argb(Color.alpha(color), Color.red(c), Color.green(c), Color.blue(c)))
    is ShapeItem -> copy(
        color = c,
        fill = if (Color.alpha(fill) > 0) Color.argb(Color.alpha(fill), Color.red(c), Color.green(c), Color.blue(c)) else 0
    )
    is ImageItem -> this
    is TextItem -> copy(color = c)
    is StickyItem -> copy(color = c, textColor = if (luminance(c) < 0.5f) Color.WHITE else Color.rgb(30, 30, 30))
    is TableItem -> copy(lineColor = c, headColor = Color.argb(45, Color.red(c), Color.green(c), Color.blue(c)))
    is TapeItem -> copy(color = c)
    is NodeItem -> copy(stroke = c, fill = Color.argb(Color.alpha(fill), (Color.red(c) + 255 * 3) / 4, (Color.green(c) + 255 * 3) / 4, (Color.blue(c) + 255 * 3) / 4))
    is LinkItem -> copy(color = c)
}

fun matrixScale(m: Matrix): Float {
    val v = floatArrayOf(0f, 0f, 1f, 0f)
    m.mapPoints(v)
    return hypot(v[2] - v[0], v[3] - v[1])
}

fun matrixAngle(m: Matrix): Float {
    val v = floatArrayOf(0f, 0f, 1f, 0f)
    m.mapPoints(v)
    return Math.toDegrees(atan2((v[3] - v[1]).toDouble(), (v[2] - v[0]).toDouble())).toFloat()
}

fun Item.transformed(m: Matrix): Item {
    val s = matrixScale(m)
    val a = matrixAngle(m)
    return when (this) {
        is StrokeItem -> {
            val n = count
            val xy = FloatArray(n * 2)
            for (i in 0 until n) { xy[i * 2] = pts[i * 3]; xy[i * 2 + 1] = pts[i * 3 + 1] }
            m.mapPoints(xy)
            val np = pts.copyOf()
            for (i in 0 until n) { np[i * 3] = xy[i * 2]; np[i * 3 + 1] = xy[i * 2 + 1] }
            copy(pts = np, size = size * s)
        }
        is ShapeItem -> {
            val np = pts.copyOf()
            m.mapPoints(np)
            copy(pts = np, width = width * s)
        }
        is ImageItem -> {
            val c = floatArrayOf(cx, cy)
            m.mapPoints(c)
            copy(cx = c[0], cy = c[1], w = w * s, h = h * s, rot = rot + a)
        }
        is TextItem -> {
            val c = floatArrayOf(cx, cy)
            m.mapPoints(c)
            copy(cx = c[0], cy = c[1], w = w * s, size = size * s, rot = rot + a)
        }
        is StickyItem -> {
            val c = floatArrayOf(cx, cy)
            m.mapPoints(c)
            copy(cx = c[0], cy = c[1], w = w * s, h = h * s, size = size * s, rot = rot + a)
        }
        is TableItem -> {
            val c = floatArrayOf(cx, cy)
            m.mapPoints(c)
            copy(cx = c[0], cy = c[1], w = w * s, h = h * s, size = size * s, rot = rot + a)
        }
        is NodeItem -> {
            val c = floatArrayOf(cx, cy)
            m.mapPoints(c)
            copy(cx = c[0], cy = c[1], w = w * s, h = h * s, size = size * s, rot = rot + a)
        }
        is TapeItem -> {
            val p = floatArrayOf(x0, y0, x1, y1)
            m.mapPoints(p)
            copy(x0 = p[0], y0 = p[1], x1 = p[2], y1 = p[3], width = width * s)
        }
        is LinkItem -> this
    }
}

fun Item.toJson(): JSONObject {
    val o = JSONObject()
    o.put("id", id)
    val g = groupId
    if (g != null) o.put("g", g)
    if (locked) o.put("lk", true)
    if (layer.isNotEmpty()) o.put("ly", layer)
    when (this) {
        is StrokeItem -> {
            o.put("t", "s"); o.put("b", brush.name); o.put("c", color)
            o.put("sz", size.toDouble()); o.put("p", floatsToB64(pts))
            val cb = custom
            if (cb != null) o.put("cb", cb)
        }
        is ShapeItem -> {
            o.put("t", "h"); o.put("k", kind.name); o.put("p", floatsToB64(pts)); o.put("cl", closed)
            o.put("c", color); o.put("wd", width.toDouble()); o.put("f", fill); o.put("ar", arrow)
        }
        is ImageItem -> {
            o.put("t", "i"); o.put("file", file); o.put("orig", orig)
            o.put("cx", cx.toDouble()); o.put("cy", cy.toDouble()); o.put("w", w.toDouble()); o.put("h", h.toDouble())
            o.put("r", rot.toDouble())
        }
        is TextItem -> {
            o.put("t", "x"); o.put("tx", text); o.put("fn", font); o.put("sz", size.toDouble()); o.put("c", color)
            o.put("bo", bold); o.put("it", italic); o.put("al", align)
            o.put("cx", cx.toDouble()); o.put("cy", cy.toDouble()); o.put("w", w.toDouble()); o.put("r", rot.toDouble())
        }
        is StickyItem -> {
            o.put("t", "n"); o.put("tx", text); o.put("c", color); o.put("tc", textColor); o.put("fn", font); o.put("sz", size.toDouble())
            o.put("cx", cx.toDouble()); o.put("cy", cy.toDouble()); o.put("w", w.toDouble()); o.put("h", h.toDouble()); o.put("r", rot.toDouble())
        }
        is TableItem -> {
            o.put("t", "tb"); o.put("rows", rows); o.put("cols", cols)
            val arr = JSONArray(); for (c in cells) arr.put(c); o.put("cells", arr)
            o.put("hd", header); o.put("lc", lineColor); o.put("hc", headColor); o.put("tc", textColor); o.put("sz", size.toDouble())
            o.put("cx", cx.toDouble()); o.put("cy", cy.toDouble()); o.put("w", w.toDouble()); o.put("h", h.toDouble()); o.put("r", rot.toDouble())
        }
        is TapeItem -> {
            o.put("t", "tp"); o.put("x0", x0.toDouble()); o.put("y0", y0.toDouble()); o.put("x1", x1.toDouble()); o.put("y1", y1.toDouble())
            o.put("wd", width.toDouble()); o.put("c", color); o.put("pt", pattern)
        }
        is NodeItem -> {
            o.put("t", "nd"); o.put("tx", text); o.put("sh", shape); o.put("f", fill); o.put("c", stroke); o.put("tc", textColor); o.put("sz", size.toDouble())
            o.put("cx", cx.toDouble()); o.put("cy", cy.toDouble()); o.put("w", w.toDouble()); o.put("h", h.toDouble()); o.put("r", rot.toDouble())
        }
        is LinkItem -> {
            o.put("t", "lk2"); o.put("fr", from); o.put("to", to); o.put("c", color); o.put("wd", width.toDouble()); o.put("ar", arrow)
        }
    }
    return o
}

fun itemFromJson(o: JSONObject): Item? {
    val id = o.optString("id").ifEmpty { newId() }
    val g: String? = if (o.has("g")) o.getString("g") else null
    val lk = o.optBoolean("lk", false)
    val ly = o.optString("ly", "")
    fun f(k: String): Float = o.optDouble(k, 0.0).toFloat()
    return try {
        when (o.optString("t")) {
            "s" -> StrokeItem(
                id, g, lk, enumOr(o.optString("b"), Brush.PLUMA), o.getInt("c"), f("sz"), b64ToFloats(o.getString("p")),
                if (o.has("cb")) o.getString("cb") else null, ly
            )
            "h" -> ShapeItem(
                id, g, lk, enumOr(o.optString("k"), ShapeKind.POLIGONO), b64ToFloats(o.getString("p")),
                o.optBoolean("cl", false), o.getInt("c"), f("wd"), o.optInt("f", 0), o.optBoolean("ar", false), ly
            )
            "i" -> {
                val file = o.getString("file")
                ImageItem(id, g, lk, file, o.optString("orig", file), f("cx"), f("cy"), f("w"), f("h"), f("r"), ly)
            }
            "x" -> TextItem(
                id, g, lk, o.optString("tx"), o.optString("fn", "sans-serif"), f("sz"), o.getInt("c"),
                o.optBoolean("bo", false), o.optBoolean("it", false), o.optInt("al", 0), f("cx"), f("cy"), f("w"), f("r"), ly
            )
            "n" -> StickyItem(
                id, g, lk, o.optString("tx"), o.getInt("c"), o.optInt("tc", Color.BLACK), o.optString("fn", "casual"), f("sz"),
                f("cx"), f("cy"), f("w"), f("h"), f("r"), ly
            )
            "tb" -> {
                val arr = o.optJSONArray("cells")
                val cells = ArrayList<String>()
                if (arr != null) for (i in 0 until arr.length()) cells.add(arr.optString(i))
                TableItem(
                    id, g, lk, o.optInt("rows", 3), o.optInt("cols", 3), cells, o.optBoolean("hd", true),
                    o.optInt("lc", Color.DKGRAY), o.optInt("hc", 0), o.optInt("tc", Color.BLACK), f("sz"),
                    f("cx"), f("cy"), f("w"), f("h"), f("r"), ly
                )
            }
            "tp" -> TapeItem(id, g, lk, f("x0"), f("y0"), f("x1"), f("y1"), f("wd"), o.getInt("c"), o.optInt("pt", 0), ly)
            "nd" -> NodeItem(
                id, g, lk, o.optString("tx"), o.optInt("sh", 0), o.optInt("f", Color.WHITE), o.optInt("c", Color.DKGRAY),
                o.optInt("tc", Color.BLACK), f("sz"), f("cx"), f("cy"), f("w"), f("h"), f("r"), ly
            )
            "lk2" -> LinkItem(id, g, lk, o.optString("fr"), o.optString("to"), o.optInt("c", Color.DKGRAY), f("wd"), o.optBoolean("ar", true), ly)
            else -> null
        }
    } catch (e: Exception) {
        null
    }
}

/** Capa de una hoja. */
class Layer(
    var id: String = newId(),
    var name: String = "Capa 1",
    var visible: Boolean = true,
    var locked: Boolean = false,
    var opacity: Float = 1f
) {
    fun copyLayer(): Layer = Layer(id, name, visible, locked, opacity)
    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name).put("v", visible).put("lk", locked).put("o", opacity.toDouble())

    companion object {
        fun fromJson(o: JSONObject): Layer = Layer(
            o.optString("id").ifEmpty { newId() }, o.optString("n", "Capa"), o.optBoolean("v", true),
            o.optBoolean("lk", false), o.optDouble("o", 1.0).toFloat()
        )
    }
}

class Page(
    var id: String = newId(),
    var size: PaperSize = PaperSize.CARTA,
    var landscape: Boolean = false,
    var template: Template = Template.RAYA,
    var paper: Int = Color.WHITE,
    val items: MutableList<Item> = ArrayList(),
    val layers: MutableList<Layer> = arrayListOf(Layer("base", "Capa 1")),
    var activeLayer: String = "base"
) {
    /** Id de la capa real del objeto (los objetos sin capa van a la primera). */
    fun layerIdOf(item: Item): String {
        if (item.layer.isNotEmpty()) for (l in layers) if (l.id == item.layer) return item.layer
        return layers[0].id
    }

    fun layerOf(item: Item): Layer {
        val id = layerIdOf(item)
        return layers.firstOrNull { it.id == id } ?: layers[0]
    }

    fun active(): Layer = layers.firstOrNull { it.id == activeLayer } ?: layers[0].also { activeLayer = it.id }

    /** Se puede seleccionar/borrar: no bloqueado y su capa visible y sin bloquear. */
    fun editable(item: Item): Boolean {
        if (item.locked) return false
        val l = layerOf(item)
        return l.visible && !l.locked
    }

    /** Tamaño propio (hojas de PDF); 0 = usar el tamaño de papel. */
    var cw = 0f
    var ch = 0f
    /** Archivo PDF de fondo y su número de página (vacío = sin PDF). */
    var pdf = ""
    var pdfPage = -1
    val w: Float get() = if (cw > 0f) cw else if (landscape) size.h else size.w
    val h: Float get() = if (ch > 0f) ch else if (landscape) size.w else size.h
    var node: RenderNode? = null
    var dirty = true

    fun isDark(): Boolean = luminance(paper) < 0.45f

    fun copyPage(): Page {
        val idMap = HashMap<String, String>()
        for (it in items) idMap[it.id] = newId()
        val copied = items.map { item ->
            val n = item.withId(idMap[item.id] ?: newId())
            if (n is LinkItem) n.copy(from = idMap[n.from] ?: n.from, to = idMap[n.to] ?: n.to) else n
        }
        return Page(newId(), size, landscape, template, paper, ArrayList(copied), ArrayList(layers.map { it.copyLayer() }), activeLayer)
            .also { it.cw = cw; it.ch = ch; it.pdf = pdf; it.pdfPage = pdfPage }
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id); o.put("sz", size.name); o.put("ls", landscape); o.put("tp", template.name); o.put("pc", paper)
        val arr = JSONArray()
        for (it in items) arr.put(it.toJson())
        o.put("items", arr)
        val la = JSONArray()
        for (l in layers) la.put(l.toJson())
        o.put("layers", la)
        o.put("al", activeLayer)
        if (cw > 0f) { o.put("cw", cw.toDouble()); o.put("ch", ch.toDouble()) }
        if (pdf.isNotEmpty()) { o.put("pdf", pdf); o.put("pp", pdfPage) }
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): Page {
            val p = Page(
                o.optString("id").ifEmpty { newId() },
                enumOr(o.optString("sz"), PaperSize.CARTA),
                o.optBoolean("ls", false),
                enumOr(o.optString("tp"), Template.RAYA),
                o.optInt("pc", Color.WHITE)
            )
            val la = o.optJSONArray("layers")
            if (la != null && la.length() > 0) {
                p.layers.clear()
                for (i in 0 until la.length()) p.layers.add(Layer.fromJson(la.getJSONObject(i)))
            }
            p.activeLayer = o.optString("al", p.layers[0].id)
            p.cw = o.optDouble("cw", 0.0).toFloat()
            p.ch = o.optDouble("ch", 0.0).toFloat()
            p.pdf = o.optString("pdf", "")
            p.pdfPage = o.optInt("pp", -1)
            val arr = o.optJSONArray("items")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val it = itemFromJson(arr.getJSONObject(i))
                    if (it != null) p.items.add(it)
                }
            }
            return p
        }
    }
}

class Notebook(
    var id: String = newId(),
    var title: String = "Libreta",
    var cover: Int = COVER_COLORS[0],
    var created: Long = System.currentTimeMillis(),
    var updated: Long = System.currentTimeMillis(),
    val pages: MutableList<Page> = ArrayList(),
    var coverStyle: String = "pagina",
    var coverImage: String = ""
) {
    /** Hoja donde te quedaste y modo de vista (0 cascada, 1 libro, 2 horizontal). */
    var lastPage = 0
    var viewMode = 0
    @Volatile var modified = false

    /** Copia superficial para guardar en segundo plano (los objetos son inmutables). */
    fun snapshot(): Notebook {
        val n = Notebook(id, title, cover, created, updated, ArrayList(pages.map { p ->
            Page(p.id, p.size, p.landscape, p.template, p.paper, ArrayList(p.items), ArrayList(p.layers.map { it.copyLayer() }), p.activeLayer)
                .also { it.cw = p.cw; it.ch = p.ch; it.pdf = p.pdf; it.pdfPage = p.pdfPage }
        }), coverStyle, coverImage)
        n.lastPage = lastPage
        n.viewMode = viewMode
        return n
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id); o.put("title", title); o.put("cover", cover); o.put("created", created); o.put("updated", updated)
        o.put("cs", coverStyle); o.put("ci", coverImage)
        o.put("lp", lastPage); o.put("vm", viewMode)
        val arr = JSONArray()
        for (p in pages) arr.put(p.toJson())
        o.put("pages", arr)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): Notebook {
            val nb = Notebook(
                o.optString("id").ifEmpty { newId() },
                o.optString("title", "Libreta"),
                o.optInt("cover", COVER_COLORS[0]),
                o.optLong("created", System.currentTimeMillis()),
                o.optLong("updated", System.currentTimeMillis())
            )
            nb.coverStyle = o.optString("cs", "pagina")
            nb.coverImage = o.optString("ci", "")
            nb.lastPage = o.optInt("lp", 0)
            nb.viewMode = o.optInt("vm", 0)
            val arr = o.optJSONArray("pages")
            if (arr != null) for (i in 0 until arr.length()) nb.pages.add(Page.fromJson(arr.getJSONObject(i)))
            if (nb.pages.isEmpty()) nb.pages.add(Page())
            return nb
        }
    }
}

/** Lista de floats que crece sin reasignar en cada punto. */
class FloatList(cap: Int = 512) {
    var data = FloatArray(cap)
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = v
    }

    fun add2(a: Float, b: Float) { add(a); add(b) }
    fun add3(a: Float, b: Float, c: Float) { add(a); add(b); add(c) }
    fun clear() { size = 0 }
    fun toArray(): FloatArray = data.copyOf(size)
}
