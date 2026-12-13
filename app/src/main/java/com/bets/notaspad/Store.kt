package com.bets.notaspad

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.util.LruCache
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object Store {
    lateinit var nbDir: File
    lateinit var imgDir: File
    lateinit var fontDir: File
    lateinit var pdfDir: File
    private var ready = false
    // Un solo hilo de escritura: los guardados nunca se pisan entre sí.
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    private val cache = object : LruCache<String, Bitmap>(96 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    class Meta(val id: String, val title: String, val cover: Int, val updated: Long, val pages: Int, val style: String = "pagina", val image: String = "")

    fun init(ctx: Context) {
        if (ready) return
        val base = ctx.filesDir
        nbDir = File(base, "notebooks").apply { mkdirs() }
        imgDir = File(base, "images").apply { mkdirs() }
        fontDir = File(base, "fonts").apply { mkdirs() }
        pdfDir = File(base, "pdfs").apply { mkdirs() }
        ready = true
    }

    fun metas(): List<Meta> = (nbDir.listFiles() ?: emptyArray())
        .filter { it.name.endsWith(".meta") }
        .mapNotNull { f ->
            try {
                val o = JSONObject(f.readText())
                Meta(o.getString("id"), o.getString("title"), o.getInt("cover"), o.getLong("updated"), o.getInt("pages"), o.optString("cs", "pagina"), o.optString("ci", ""))
            } catch (e: Exception) {
                null
            }
        }
        .sortedByDescending { it.updated }

    fun load(id: String): Notebook? = try {
        Notebook.fromJson(JSONObject(File(nbDir, "$id.json").readText()))
    } catch (e: Exception) {
        null
    }

    private fun writeFiles(snap: Notebook) {
        val tmp = File(nbDir, "${snap.id}.tmp")
        tmp.writeText(snap.toJson().toString())
        tmp.renameTo(File(nbDir, "${snap.id}.json"))
        writeMeta(snap)
    }

    /** Guardado completo con miniatura; espera a que termine (al salir de la libreta). */
    fun save(nb: Notebook) {
        nb.updated = System.currentTimeMillis()
        val snap = nb.snapshot()
        try {
            val bmp = Exporter.thumbnail(nb.pages[0], 360)
            FileOutputStream(thumb(nb.id)).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
            bmp.recycle()
        } catch (e: Exception) {
        }
        writer.submit(Runnable { writeFiles(snap) }).get()
    }

    /** Autoguardado: copia rápida aquí y el JSON se escribe en segundo plano para no trabar el trazo. */
    fun saveAsync(nb: Notebook) {
        nb.updated = System.currentTimeMillis()
        val snap = nb.snapshot()
        writer.execute { try { writeFiles(snap) } catch (e: Exception) {} }
    }

    fun writeMeta(nb: Notebook) {
        val o = JSONObject()
        o.put("id", nb.id); o.put("title", nb.title); o.put("cover", nb.cover)
        o.put("updated", nb.updated); o.put("pages", nb.pages.size)
        o.put("cs", nb.coverStyle); o.put("ci", nb.coverImage)
        File(nbDir, "${nb.id}.meta").writeText(o.toString())
    }

    fun thumb(id: String): File = File(nbDir, "$id.png")

    // shortcut: no borra el PDF de la libreta (las copias duplicadas lo comparten), limpiar huérfanos si ocupa mucho espacio.
    fun delete(id: String) {
        File(nbDir, "$id.json").delete()
        File(nbDir, "$id.meta").delete()
        thumb(id).delete()
    }

    fun saveImage(bmp: Bitmap): String {
        val name = newId() + ".png"
        FileOutputStream(File(imgDir, name)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache.put(name, bmp)
        return name
    }

    fun bitmap(name: String): Bitmap? {
        val c = cache.get(name)
        if (c != null) return c
        val f = File(imgDir, name)
        if (!f.exists()) return null
        val b = BitmapFactory.decodeFile(f.absolutePath) ?: return null
        cache.put(name, b)
        return b
    }

    fun fontFiles(): List<File> = if (!ready) emptyList() else (fontDir.listFiles() ?: emptyArray()).filter { it.isFile }.sortedBy { it.name }
}

object Exporter {
    fun thumbnail(page: Page, widthPx: Int): Bitmap {
        val s = widthPx / page.w
        val bmp = Bitmap.createBitmap(widthPx, max(1, (page.h * s).roundToInt()), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(s, s)
        Render.drawPage(c, page, sync = true)
        return bmp
    }

    fun pdf(nb: Notebook, out: OutputStream) {
        val doc = PdfDocument()
        try {
            nb.pages.forEachIndexed { i, p ->
                val info = PdfDocument.PageInfo.Builder(p.w.roundToInt(), p.h.roundToInt(), i + 1).create()
                val pg = doc.startPage(info)
                Render.drawPage(pg.canvas, p, sync = true)
                doc.finishPage(pg)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    fun png(page: Page, out: OutputStream, scale: Float = 3f) {
        val bmp = Bitmap.createBitmap((page.w * scale).roundToInt(), (page.h * scale).roundToInt(), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        Render.drawPage(c, page, sync = true)
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
    }

    fun backup(nb: Notebook, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("notebook.json"))
            z.write(nb.toJson().toString().toByteArray(Charsets.UTF_8))
            z.closeEntry()
            val files = LinkedHashSet<String>()
            for (p in nb.pages) for (it in p.items) if (it is ImageItem) { files.add(it.file); files.add(it.orig) }
            if (nb.coverImage.isNotEmpty()) files.add(nb.coverImage)
            for (pdf in nb.pages.map { it.pdf }.filter { it.isNotEmpty() }.toSet()) {
                val f = File(Store.pdfDir, pdf)
                if (!f.exists()) continue
                z.putNextEntry(ZipEntry("pdfs/$pdf"))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
            val brushes = LinkedHashSet<String>()
            for (p in nb.pages) for (it in p.items) if (it is StrokeItem) { val cb = it.custom; if (cb != null && !cb.startsWith("builtin:")) brushes.add(cb) }
            for (b in brushes) for (f in BrushLib.files(b)) {
                z.putNextEntry(ZipEntry("brushes/" + f.name))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
            for (f in files) {
                val file = File(Store.imgDir, f)
                if (!file.exists()) continue
                z.putNextEntry(ZipEntry("images/$f"))
                file.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }

    fun restore(input: InputStream): Notebook? {
        var json: String? = null
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null) {
                val name = e.name
                if (name == "notebook.json") {
                    json = z.readBytes().toString(Charsets.UTF_8)
                } else if (name.startsWith("pdfs/") && !e.isDirectory) {
                    val f = File(Store.pdfDir, File(name).name)
                    FileOutputStream(f).use { z.copyTo(it) }
                } else if (name.startsWith("brushes/") && !e.isDirectory) {
                    val f = File(BrushLib.dir, File(name).name)
                    FileOutputStream(f).use { z.copyTo(it) }
                } else if (name.startsWith("images/") && !e.isDirectory) {
                    val f = File(Store.imgDir, File(name).name)
                    FileOutputStream(f).use { z.copyTo(it) }
                }
                z.closeEntry()
                e = z.nextEntry
            }
        }
        val s = json ?: return null
        val nb = Notebook.fromJson(JSONObject(s))
        nb.id = newId()
        nb.title = nb.title + " (importada)"
        BrushLib.reload()
        Store.save(nb)
        return nb
    }
}

enum class Tool { PEN, HIGHLIGHTER, ERASER, LASSO, SHAPE, TEXT, TAPE, MAP, LASER, HAND }

enum class EraserMode(val label: String) { PRECISO("Preciso"), TRAZO("Trazo completo") }

object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) sp = ctx.getSharedPreferences("notaspad", Context.MODE_PRIVATE)
    }

    val raw: SharedPreferences get() = sp

    /** 0 = automático, 1 = solo stylus, 2 = dedo y stylus */
    var stylusMode: Int
        get() = sp.getInt("stylusMode", 0)
        set(v) { sp.edit().putInt("stylusMode", v).apply() }

    /** Botón lateral: 0 = borrador, 1 = lazo, 2 = nada */
    var buttonAction: Int
        get() = sp.getInt("buttonAction", 0)
        set(v) { sp.edit().putInt("buttonAction", v).apply() }

    var pressureGamma: Float
        get() = sp.getFloat("gamma", 1f)
        set(v) { sp.edit().putFloat("gamma", v).apply() }

    var smoothing: Float
        get() = sp.getFloat("smooth", 0.35f)
        set(v) { sp.edit().putFloat("smooth", v).apply() }

    var holdShape: Boolean
        get() = sp.getBoolean("holdShape", true)
        set(v) { sp.edit().putBoolean("holdShape", v).apply() }

    var tapGestures: Boolean
        get() = sp.getBoolean("tapGestures", true)
        set(v) { sp.edit().putBoolean("tapGestures", v).apply() }

    var rotateGesture: Boolean
        get() = sp.getBoolean("rotate", true)
        set(v) { sp.edit().putBoolean("rotate", v).apply() }

    /** Fuente de la interfaz (clave de Fonts). */
    var uiFont: String
        get() = sp.getString("uiFont", "sans-serif") ?: "sans-serif"
        set(v) { sp.edit().putString("uiFont", v).apply() }

    var accent: Int
        get() = sp.getInt("accent", Color.rgb(47, 107, 255))
        set(v) { sp.edit().putInt("accent", v).apply() }

    /** 0 = automático */
    var buttonColor: Int
        get() = sp.getInt("buttonColor", 0)
        set(v) { sp.edit().putInt("buttonColor", v).apply() }

    var darkUi: Boolean
        get() = sp.getBoolean("darkUi", false)
        set(v) { sp.edit().putBoolean("darkUi", v).apply() }

    var keepScreenOn: Boolean
        get() = sp.getBoolean("keepOn", true)
        set(v) { sp.edit().putBoolean("keepOn", v).apply() }

    var inkLang: String
        get() = sp.getString("inkLang", "es") ?: "es"
        set(v) { sp.edit().putString("inkLang", v).apply() }

    var customColors: List<Int>
        get() = (sp.getString("custom", "") ?: "").split(",").mapNotNull { it.trim().toIntOrNull() }
        set(v) { sp.edit().putString("custom", v.joinToString(",")).apply() }

    fun addCustom(c: Int) {
        customColors = (listOf(c) + customColors.filter { it != c }).take(10)
    }
}

class ToolState {
    var tool = Tool.PEN
    var brush = Brush.PLUMA
    val brushSizes = HashMap<Brush, Float>()
    var penColor = Color.BLACK
    var penOpacity = 1f
    var hlColor = Color.rgb(255, 224, 70)
    var hlSize = 14f
    var eraserMode = EraserMode.PRECISO
    var eraserSize = 14f
    var eraserHlOnly = false
    var shapeKind = ShapeKind.RECTANGULO
    var shapeColor = Color.BLACK
    var shapeWidth = 2f
    var shapeFill = false
    var textFont = "sans-serif"
    var textSize = 16f
    var textColor = Color.BLACK
    var textBold = false
    var textItalic = false
    var customBrush: String? = null
    var tapeColor = Color.rgb(255, 150, 170)
    var tapeWidth = 22f
    var tapePattern = 1
    var nodeShape = 0
    var nodeColor = Color.rgb(47, 107, 255)

    var penSize: Float
        get() = brushSizes[brush] ?: defaultSize(brush)
        set(v) { brushSizes[brush] = v }

    fun defaultSize(b: Brush): Float = when (b) {
        Brush.PLUMA -> 2.2f
        Brush.FUENTE -> 2.6f
        Brush.PINCEL -> 4f
        Brush.LAPIZ -> 1.8f
        Brush.PLUMON -> 4f
        Brush.CALIGRAFIA -> 3.5f
        Brush.AEROGRAFO -> 10f
        Brush.NEON -> 3f
        Brush.RESALTADOR -> 14f
        Brush.CUSTOM -> 12f
    }

    fun save() {
        val o = JSONObject()
        o.put("tool", tool.name); o.put("brush", brush.name)
        val sz = JSONObject()
        for ((k, v) in brushSizes) sz.put(k.name, v.toDouble())
        o.put("sizes", sz)
        o.put("penColor", penColor); o.put("penOpacity", penOpacity.toDouble())
        o.put("hlColor", hlColor); o.put("hlSize", hlSize.toDouble())
        o.put("eraserMode", eraserMode.name); o.put("eraserSize", eraserSize.toDouble()); o.put("eraserHl", eraserHlOnly)
        o.put("shapeKind", shapeKind.name); o.put("shapeColor", shapeColor); o.put("shapeWidth", shapeWidth.toDouble()); o.put("shapeFill", shapeFill)
        o.put("textFont", textFont); o.put("textSize", textSize.toDouble()); o.put("textColor", textColor)
        o.put("textBold", textBold); o.put("textItalic", textItalic)
        val cb = customBrush
        if (cb != null) o.put("customBrush", cb)
        o.put("tapeColor", tapeColor); o.put("tapeWidth", tapeWidth.toDouble()); o.put("tapePattern", tapePattern)
        o.put("nodeShape", nodeShape); o.put("nodeColor", nodeColor)
        Prefs.raw.edit().putString("tools", o.toString()).apply()
    }

    fun load() {
        val s = Prefs.raw.getString("tools", null) ?: return
        try {
            val o = JSONObject(s)
            tool = enumOr(o.optString("tool"), Tool.PEN)
            if (tool == Tool.LASER || tool == Tool.HAND) tool = Tool.PEN
            brush = enumOr(o.optString("brush"), Brush.PLUMA)
            if (brush == Brush.RESALTADOR) brush = Brush.PLUMA
            val sz = o.optJSONObject("sizes")
            if (sz != null) for (k in sz.keys()) brushSizes[enumOr(k, Brush.PLUMA)] = sz.getDouble(k).toFloat()
            penColor = o.optInt("penColor", penColor)
            penOpacity = o.optDouble("penOpacity", 1.0).toFloat()
            hlColor = o.optInt("hlColor", hlColor)
            hlSize = o.optDouble("hlSize", 14.0).toFloat()
            eraserMode = enumOr(o.optString("eraserMode"), EraserMode.PRECISO)
            eraserSize = o.optDouble("eraserSize", 14.0).toFloat()
            eraserHlOnly = o.optBoolean("eraserHl", false)
            shapeKind = enumOr(o.optString("shapeKind"), ShapeKind.RECTANGULO)
            shapeColor = o.optInt("shapeColor", shapeColor)
            shapeWidth = o.optDouble("shapeWidth", 2.0).toFloat()
            shapeFill = o.optBoolean("shapeFill", false)
            textFont = o.optString("textFont", "sans-serif")
            textSize = o.optDouble("textSize", 16.0).toFloat()
            textColor = o.optInt("textColor", textColor)
            textBold = o.optBoolean("textBold", false)
            textItalic = o.optBoolean("textItalic", false)
            customBrush = if (o.has("customBrush")) o.getString("customBrush") else null
            if (brush == Brush.CUSTOM && customBrush == null) brush = Brush.PLUMA
            tapeColor = o.optInt("tapeColor", tapeColor)
            tapeWidth = o.optDouble("tapeWidth", 22.0).toFloat()
            tapePattern = o.optInt("tapePattern", 1)
            nodeShape = o.optInt("nodeShape", 0)
            nodeColor = o.optInt("nodeColor", nodeColor)
        } catch (e: Exception) {
        }
    }
}


object ImageLoad {
    /** Carga una imagen de la galería, corrige la rotación EXIF y la reduce a maxSide. */
    fun load(ctx: Context, uri: android.net.Uri, maxSide: Int): Bitmap? {
        try {
            val cr = ctx.contentResolver
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            while (opts.outWidth / sample > maxSide * 2 || opts.outHeight / sample > maxSide * 2) sample *= 2
            val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp: Bitmap = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) } ?: return null
            val exif: Int? = try {
                cr.openInputStream(uri)?.use {
                    android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
                }
            } catch (e: Exception) {
                null
            }
            val deg = when (exif) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            val sc = kotlin.math.min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
            if (deg != 0f || sc < 1f) {
                val m = android.graphics.Matrix()
                m.postScale(sc, sc)
                m.postRotate(deg)
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            return bmp
        } catch (e: Exception) {
            return null
        }
    }
}


object PdfImport {
    /** Copia el PDF a la app y crea una libreta con una hoja por página. Lanza excepción si no se puede abrir. */
    fun create(ctx: Context, uri: android.net.Uri, title: String): Notebook {
        val name = newId() + ".pdf"
        val f = File(Store.pdfDir, name)
        ctx.contentResolver.openInputStream(uri)?.use { inp -> FileOutputStream(f).use { inp.copyTo(it) } } ?: throw IllegalStateException("No se pudo leer")
        val sizes = try { PdfPages.pageSizes(name) } catch (e: Exception) { f.delete(); throw e }
        if (sizes.isEmpty()) { f.delete(); throw IllegalStateException("PDF vacío") }
        val nb = Notebook(title = title, cover = COVER_COLORS[5], coverStyle = "pagina")
        sizes.forEachIndexed { i, (w, h) ->
            nb.pages.add(Page(template = Template.BLANCO).also { it.cw = w; it.ch = h; it.pdf = name; it.pdfPage = i })
        }
        Store.save(nb)
        return nb
    }
}
