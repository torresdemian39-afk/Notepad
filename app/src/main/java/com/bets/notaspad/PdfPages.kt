package com.bets.notaspad

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.LruCache
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Renderiza páginas de PDF como fondo de las hojas, en segundo plano y con caché. */
object PdfPages {
    // shortcut: resolución fija 2.5x (nítido hasta ~250% de zoom), subir o renderizar por mosaicos si se necesita más.
    private const val SCALE = 2.5f

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val pending = HashSet<String>()
    private val cache = object : LruCache<String, Bitmap>(110 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private var openFile: String? = null
    private var renderer: PdfRenderer? = null
    private var pfd: ParcelFileDescriptor? = null

    /** Se llama en el hilo principal cuando una página ya está lista. */
    var listener: ((file: String, index: Int) -> Unit)? = null

    fun file(name: String): File = File(Store.pdfDir, name)

    private fun key(page: Page) = page.pdf + "#" + page.pdfPage

    private fun rendererFor(name: String): PdfRenderer {
        val r = renderer
        if (r != null && openFile == name) return r
        try { renderer?.close() } catch (e: Exception) {}
        try { pfd?.close() } catch (e: Exception) {}
        val fd = ParcelFileDescriptor.open(file(name), ParcelFileDescriptor.MODE_READ_ONLY)
        val nr = PdfRenderer(fd)
        pfd = fd
        renderer = nr
        openFile = name
        return nr
    }

    /** Tamaños de las páginas en puntos. Lanza excepción si el PDF no se puede abrir (p. ej. con contraseña). */
    fun pageSizes(name: String): List<Pair<Float, Float>> = synchronized(lock) {
        val r = rendererFor(name)
        (0 until r.pageCount).map { i -> r.openPage(i).use { Pair(it.width.toFloat(), it.height.toFloat()) } }
    }

    private fun render(name: String, index: Int, w: Float, h: Float): Bitmap? = synchronized(lock) {
        try {
            val r = rendererFor(name)
            if (index !in 0 until r.pageCount) return@synchronized null
            r.openPage(index).use { pg ->
                val bmp = Bitmap.createBitmap((w * SCALE).roundToInt().coerceAtLeast(1), (h * SCALE).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                pg.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bmp
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Devuelve la página si ya está lista; si no, la pide (o la renderiza ya si sync). */
    fun get(page: Page, sync: Boolean): Bitmap? {
        val k = key(page)
        cache.get(k)?.let { return it }
        if (sync) {
            val b = render(page.pdf, page.pdfPage, page.w, page.h) ?: return null
            cache.put(k, b)
            return b
        }
        synchronized(pending) { if (!pending.add(k)) return null }
        val name = page.pdf
        val idx = page.pdfPage
        val w = page.w
        val h = page.h
        exec.execute {
            val b = render(name, idx, w, h)
            if (b != null) cache.put(k, b)
            synchronized(pending) { pending.remove(k) }
            if (b != null) main.post { listener?.invoke(name, idx) }
        }
        return null
    }
}
