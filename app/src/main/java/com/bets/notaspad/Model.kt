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
    RESALTADOR("Resaltador")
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

    @JvmField var cache: Any? = null
    private var bnd: RectF? = null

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
    val pts: FloatArray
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
    val arrow: Boolean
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
    val rot: Float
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
    val rot: Float
) : Item() {
    override fun computeBounds(): RectF {
        val h = Render.textLayout(this).height.toFloat()
        return rotatedBounds(cx, cy, w, h, rot)
    }
}

fun Item.withId(nid: String): Item = when (this) {
    is StrokeItem -> copy(id = nid)
    is ShapeItem -> copy(id = nid)
    is ImageItem -> copy(id = nid)
    is TextItem -> copy(id = nid)
}

fun Item.withLocked(v: Boolean): Item = when (this) {
    is StrokeItem -> copy(locked = v)
    is ShapeItem -> copy(locked = v)
    is ImageItem -> copy(locked = v)
    is TextItem -> copy(locked = v)
}

fun Item.withGroup(g: String?): Item = when (this) {
    is StrokeItem -> copy(groupId = g)
    is ShapeItem -> copy(groupId = g)
    is ImageItem -> copy(groupId = g)
    is TextItem -> copy(groupId = g)
}

fun Item.withColor(c: Int): Item = when (this) {
    is StrokeItem -> copy(color = Color.argb(Color.alpha(color), Color.red(c), Color.green(c), Color.blue(c)))
    is ShapeItem -> copy(
        color = c,
        fill = if (Color.alpha(fill) > 0) Color.argb(Color.alpha(fill), Color.red(c), Color.green(c), Color.blue(c)) else 0
    )
    is ImageItem -> this
    is TextItem -> copy(color = c)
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
    }
}

fun Item.toJson(): JSONObject {
    val o = JSONObject()
    o.put("id", id)
    val g = groupId
    if (g != null) o.put("g", g)
    if (locked) o.put("lk", true)
    when (this) {
        is StrokeItem -> {
            o.put("t", "s"); o.put("b", brush.name); o.put("c", color)
            o.put("sz", size.toDouble()); o.put("p", floatsToB64(pts))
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
    }
    return o
}

fun itemFromJson(o: JSONObject): Item? {
    val id = o.optString("id").ifEmpty { newId() }
    val g: String? = if (o.has("g")) o.getString("g") else null
    val lk = o.optBoolean("lk", false)
    fun f(k: String): Float = o.optDouble(k, 0.0).toFloat()
    return try {
        when (o.optString("t")) {
            "s" -> StrokeItem(id, g, lk, enumOr(o.optString("b"), Brush.PLUMA), o.getInt("c"), f("sz"), b64ToFloats(o.getString("p")))
            "h" -> ShapeItem(
                id, g, lk, enumOr(o.optString("k"), ShapeKind.POLIGONO), b64ToFloats(o.getString("p")),
                o.optBoolean("cl", false), o.getInt("c"), f("wd"), o.optInt("f", 0), o.optBoolean("ar", false)
            )
            "i" -> {
                val file = o.getString("file")
                ImageItem(id, g, lk, file, o.optString("orig", file), f("cx"), f("cy"), f("w"), f("h"), f("r"))
            }
            "x" -> TextItem(
                id, g, lk, o.optString("tx"), o.optString("fn", "sans-serif"), f("sz"), o.getInt("c"),
                o.optBoolean("bo", false), o.optBoolean("it", false), o.optInt("al", 0), f("cx"), f("cy"), f("w"), f("r")
            )
            else -> null
        }
    } catch (e: Exception) {
        null
    }
}

class Page(
    var id: String = newId(),
    var size: PaperSize = PaperSize.CARTA,
    var landscape: Boolean = false,
    var template: Template = Template.RAYA,
    var paper: Int = Color.WHITE,
    val items: MutableList<Item> = ArrayList()
) {
    val w: Float get() = if (landscape) size.h else size.w
    val h: Float get() = if (landscape) size.w else size.h
    var node: RenderNode? = null
    var dirty = true

    fun isDark(): Boolean = luminance(paper) < 0.45f

    fun copyPage(): Page = Page(newId(), size, landscape, template, paper, ArrayList(items.map { it.withId(newId()) }))

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id); o.put("sz", size.name); o.put("ls", landscape); o.put("tp", template.name); o.put("pc", paper)
        val arr = JSONArray()
        for (it in items) arr.put(it.toJson())
        o.put("items", arr)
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
    val pages: MutableList<Page> = ArrayList()
) {
    @Volatile var modified = false

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("id", id); o.put("title", title); o.put("cover", cover); o.put("created", created); o.put("updated", updated)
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
