package com.bets.notaspad

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Pincel de sello: una textura que se estampa a lo largo del trazo. */
class CustomBrush(
    val id: String,
    val name: String,
    val stamp: String,
    val spacing: Float = 0.15f,
    val scatter: Float = 0f,
    val rotJitter: Float = 0f,
    val sizeJitter: Float = 0f,
    val opacity: Float = 0.8f,
    val pressureSize: Boolean = true,
    val pressureOpacity: Boolean = false,
    val follow: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("stamp", stamp)
        .put("spacing", spacing.toDouble()).put("scatter", scatter.toDouble()).put("rotation", rotJitter.toDouble())
        .put("sizeJitter", sizeJitter.toDouble()).put("opacity", opacity.toDouble())
        .put("pressureSize", pressureSize).put("pressureOpacity", pressureOpacity).put("follow", follow)

    companion object {
        fun fromJson(o: JSONObject, id: String, stamp: String): CustomBrush = CustomBrush(
            id, o.optString("name", "Pincel"), stamp,
            o.optDouble("spacing", 0.15).toFloat().coerceIn(0.02f, 3f),
            o.optDouble("scatter", 0.0).toFloat().coerceIn(0f, 3f),
            o.optDouble("rotation", 0.0).toFloat().coerceIn(0f, 360f),
            o.optDouble("sizeJitter", 0.0).toFloat().coerceIn(0f, 1f),
            o.optDouble("opacity", 0.8).toFloat().coerceIn(0.02f, 1f),
            o.optBoolean("pressureSize", true),
            o.optBoolean("pressureOpacity", false),
            o.optBoolean("follow", false)
        )
    }
}

object BrushLib {
    lateinit var dir: File
    private var ready = false
    private var userBrushes: List<CustomBrush> = emptyList()
    private val stamps = HashMap<String, Bitmap>()
    private val main = Handler(Looper.getMainLooper())

    val builtins: List<CustomBrush> = listOf(
        CustomBrush("builtin:tiza", "Tiza", "builtin:tiza", spacing = 0.12f, rotJitter = 360f, sizeJitter = 0.2f, opacity = 0.7f),
        CustomBrush("builtin:acuarela", "Acuarela", "builtin:acuarela", spacing = 0.08f, sizeJitter = 0.15f, opacity = 0.18f, scatter = 0.08f),
        CustomBrush("builtin:carbon", "Carboncillo", "builtin:carbon", spacing = 0.1f, rotJitter = 360f, opacity = 0.55f, pressureOpacity = true),
        CustomBrush("builtin:suave", "Aerógrafo suave", "builtin:suave", spacing = 0.1f, opacity = 0.12f),
        CustomBrush("builtin:estrellas", "Estrellas", "builtin:estrellas", spacing = 1.2f, scatter = 0.9f, rotJitter = 360f, sizeJitter = 0.6f, opacity = 1f),
        CustomBrush("builtin:pasto", "Hierba", "builtin:pasto", spacing = 0.35f, scatter = 0.25f, rotJitter = 30f, sizeJitter = 0.4f, opacity = 0.9f)
    )

    fun init(ctx: Context) {
        if (ready) return
        dir = File(ctx.filesDir, "brushes").apply { mkdirs() }
        ready = true
        reload()
    }

    fun reload() {
        if (!ready) return
        userBrushes = (dir.listFiles() ?: emptyArray()).filter { it.name.endsWith(".json") }.mapNotNull { f ->
            try {
                val o = JSONObject(f.readText())
                CustomBrush.fromJson(o, o.getString("id"), o.getString("stamp"))
            } catch (e: Exception) {
                null
            }
        }.sortedBy { it.name }
    }

    fun user(): List<CustomBrush> = userBrushes
    fun all(): List<CustomBrush> = builtins + userBrushes
    fun get(id: String?): CustomBrush? = if (id == null) null else all().firstOrNull { it.id == id }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        File(dir, "$id.png").delete()
        stamps.remove(id)
        reload()
    }

    /** Archivos del pincel (para respaldos). */
    fun files(id: String): List<File> = listOf(File(dir, "$id.json"), File(dir, "$id.png")).filter { it.exists() }

    fun stamp(b: CustomBrush): Bitmap {
        stamps[b.id]?.let { return it }
        val bmp = if (b.stamp.startsWith("builtin:")) generate(b.stamp.removePrefix("builtin:"))
        else BitmapFactory.decodeFile(File(dir, b.stamp).absolutePath) ?: generate("suave")
        stamps[b.id] = bmp
        return bmp
    }

    // ---------- Sellos incluidos ----------

    private fun generate(key: String): Bitmap {
        val s = 128
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val rnd = java.util.Random(key.hashCode().toLong())
        when (key) {
            "tiza" -> {
                p.color = Color.WHITE
                for (i in 0 until 900) {
                    val a = rnd.nextFloat() * 6.283f
                    val d = 58f * Math.sqrt(rnd.nextDouble()).toFloat()
                    p.alpha = 80 + rnd.nextInt(175)
                    c.drawCircle(64f + cos(a) * d, 64f + sin(a) * d * 0.7f, 1f + rnd.nextFloat() * 2.2f, p)
                }
            }
            "acuarela" -> {
                p.shader = RadialGradient(64f, 64f, 62f, intArrayOf(Color.argb(120, 255, 255, 255), Color.argb(170, 255, 255, 255), Color.argb(0, 255, 255, 255)), floatArrayOf(0f, 0.82f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(64f, 64f, 62f, p)
            }
            "carbon" -> {
                p.color = Color.WHITE
                for (i in 0 until 1400) {
                    val x = rnd.nextFloat() * 128f
                    val y = 40f + rnd.nextFloat() * 48f
                    p.alpha = 40 + rnd.nextInt(215)
                    c.drawRect(x, y, x + 1.5f + rnd.nextFloat() * 3f, y + 1f + rnd.nextFloat(), p)
                }
            }
            "suave" -> {
                p.shader = RadialGradient(64f, 64f, 63f, Color.WHITE, Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP)
                c.drawCircle(64f, 64f, 63f, p)
            }
            "estrellas" -> {
                p.color = Color.WHITE
                val path = android.graphics.Path()
                for (i in 0 until 10) {
                    val a = -Math.PI / 2 + i * Math.PI / 5
                    val r = if (i % 2 == 0) 60.0 else 25.0
                    val x = (64 + r * Math.cos(a)).toFloat()
                    val y = (64 + r * Math.sin(a)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                c.drawPath(path, p)
            }
            "pasto" -> {
                p.color = Color.WHITE
                p.style = Paint.Style.STROKE
                p.strokeCap = Paint.Cap.ROUND
                for (i in 0 until 7) {
                    p.strokeWidth = 3f + rnd.nextFloat() * 3f
                    val x = 30f + rnd.nextFloat() * 68f
                    val path = android.graphics.Path()
                    path.moveTo(x, 124f)
                    path.quadTo(x + (rnd.nextFloat() - 0.5f) * 30f, 70f, x + (rnd.nextFloat() - 0.5f) * 50f, 8f + rnd.nextFloat() * 30f)
                    c.drawPath(path, p)
                }
            }
            else -> {
                p.color = Color.WHITE
                c.drawCircle(64f, 64f, 60f, p)
            }
        }
        return bmp
    }

    // ---------- Instalar ----------

    /** Convierte una imagen en máscara: si es opaca, lo oscuro se vuelve trazo. */
    private fun toMask(src: Bitmap): Bitmap {
        val sc = min(1f, 256f / max(src.width, src.height))
        val b = if (sc < 1f) Bitmap.createScaledBitmap(src, max(1, (src.width * sc).toInt()), max(1, (src.height * sc).toInt()), true) else src
        val w = b.width
        val h = b.height
        val px = IntArray(w * h)
        b.getPixels(px, 0, w, 0, 0, w, h)
        var transparent = false
        for (c in px) if (Color.alpha(c) < 250) { transparent = true; break }
        for (i in px.indices) {
            val c = px[i]
            val a = if (transparent) Color.alpha(c) else (255 - (Color.red(c) * 0.299f + Color.green(c) * 0.587f + Color.blue(c) * 0.114f)).toInt()
            px[i] = Color.argb(a.coerceIn(0, 255), 255, 255, 255)
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun installStamp(bytes: ByteArray, json: JSONObject): CustomBrush {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IllegalArgumentException("La imagen del pincel no es válida")
        val id = "u" + newId()
        val mask = toMask(src)
        File(dir, "$id.png").outputStream().use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val b = CustomBrush.fromJson(json, id, "$id.png")
        File(dir, "$id.json").writeText(b.toJson().toString())
        reload()
        return b
    }

    private fun httpGet(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "NotasPad")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("El servidor respondió ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun looksLikeJson(b: ByteArray): Boolean {
        for (x in b) {
            val ch = x.toInt().toChar()
            if (ch.isWhitespace()) continue
            return ch == '{'
        }
        return false
    }

    /** Instala desde bytes: PNG/JPG (sello) o JSON de NotasPad. */
    fun installBytes(bytes: ByteArray, fallbackName: String, baseUrl: String? = null): CustomBrush {
        if (!looksLikeJson(bytes)) {
            return installStamp(bytes, JSONObject().put("name", fallbackName.substringBeforeLast('.').ifEmpty { "Pincel" }))
        }
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        val st = o.optString("stamp")
        val img: ByteArray = when {
            st.startsWith("data:") -> Base64.decode(st.substringAfter(","), Base64.DEFAULT)
            st.startsWith("http://") || st.startsWith("https://") -> httpGet(st)
            st.isNotEmpty() && baseUrl != null -> httpGet(URL(URL(baseUrl), st).toString())
            else -> throw IllegalArgumentException("El JSON no incluye \"stamp\"")
        }
        if (!o.has("name")) o.put("name", fallbackName)
        return installStamp(img, o)
    }

    fun download(url: String, cb: (CustomBrush?, String?) -> Unit) {
        Thread {
            try {
                val bytes = httpGet(url)
                val name = url.substringAfterLast('/').substringBefore('?').ifEmpty { "Pincel" }
                val b = installBytes(bytes, name, url)
                main.post { cb(b, null) }
            } catch (e: Exception) {
                main.post { cb(null, e.message ?: "No se pudo descargar") }
            }
        }.start()
    }

    // ---------- Dibujo ----------

    fun drawStroke(c: Canvas, s: StrokeItem, b: CustomBrush) {
        val n = s.count
        if (n == 0) return
        val bmp = stamp(b)
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.colorFilter = PorterDuffColorFilter(s.color or -0x1000000, PorterDuff.Mode.SRC_IN)
        val baseAlpha = Color.alpha(s.color) / 255f * b.opacity
        val step = max(0.4f, s.size * b.spacing)
        val rnd = java.util.Random(s.id.hashCode().toLong())
        val m = Matrix()
        var count = 0
        fun stampAt(x: Float, y: Float, p: Float, dir: Float) {
            if (count++ > 5000) return
            var sz = s.size * (if (b.pressureSize) 0.3f + 0.9f * p else 1f)
            sz *= 1f - b.sizeJitter * rnd.nextFloat()
            val ang = (if (b.follow) dir else 0f) + b.rotJitter * (rnd.nextFloat() - 0.5f)
            val sc = s.size * b.scatter * (rnd.nextFloat() - 0.5f) * 2f
            val ox = -sin(Math.toRadians(dir.toDouble())).toFloat() * sc
            val oy = cos(Math.toRadians(dir.toDouble())).toFloat() * sc
            paint.alpha = (255 * baseAlpha * (if (b.pressureOpacity) 0.2f + 0.8f * p else 1f)).toInt().coerceIn(1, 255)
            m.setTranslate(-bw / 2f, -bh / 2f)
            m.postScale(sz / bw, sz / bw)
            m.postRotate(ang)
            m.postTranslate(x + ox, y + oy)
            c.drawBitmap(bmp, m, paint)
        }
        val pts = s.pts
        if (n == 1) { stampAt(pts[0], pts[1], pts[2], 0f); return }
        var carry = 0f
        for (i in 1 until n) {
            val x0 = pts[(i - 1) * 3]; val y0 = pts[(i - 1) * 3 + 1]; val p0 = pts[(i - 1) * 3 + 2]
            val x1 = pts[i * 3]; val y1 = pts[i * 3 + 1]; val p1 = pts[i * 3 + 2]
            val d = hypot(x1 - x0, y1 - y0)
            if (d <= 0f) continue
            val dir = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())).toFloat()
            var t = step - carry
            while (t <= d) {
                val k = t / d
                stampAt(x0 + (x1 - x0) * k, y0 + (y1 - y0) * k, p0 + (p1 - p0) * k, dir)
                t += step
            }
            carry = d - (t - step)
        }
    }
}
