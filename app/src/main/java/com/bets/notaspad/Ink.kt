package com.bets.notaspad

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import kotlin.math.max

/** Convierte escritura a mano en texto con ML Kit (el modelo se descarga una vez y luego funciona sin internet). */
object Handwriting {

    private fun tagsFor(lang: String): List<String> = when (lang) {
        "en" -> listOf("en-US", "en")
        "pt" -> listOf("pt-BR", "pt")
        "fr" -> listOf("fr-FR", "fr")
        else -> listOf("es-MX", "es-419", "es", "es-ES")
    }

    fun recognize(strokes: List<StrokeItem>, lang: String, cb: (String?, String?) -> Unit) {
        if (strokes.isEmpty()) { cb(null, "No hay trazos seleccionados"); return }
        var id: DigitalInkRecognitionModelIdentifier? = null
        for (t in tagsFor(lang)) {
            id = try { DigitalInkRecognitionModelIdentifier.fromLanguageTag(t) } catch (e: Exception) { null }
            if (id != null) break
        }
        val ident = id
        if (ident == null) { cb(null, "Idioma no disponible para reconocimiento"); return }
        val model = DigitalInkRecognitionModel.builder(ident).build()
        val mgr = RemoteModelManager.getInstance()
        mgr.isModelDownloaded(model)
            .addOnSuccessListener { ok ->
                if (ok == true) {
                    doRecognize(model, strokes, cb)
                } else {
                    mgr.download(model, DownloadConditions.Builder().build())
                        .addOnSuccessListener { doRecognize(model, strokes, cb) }
                        .addOnFailureListener { cb(null, "No se pudo descargar el modelo de escritura. Conéctate a internet la primera vez.") }
                }
            }
            .addOnFailureListener { e -> cb(null, e.message ?: "Error al preparar el reconocimiento") }
    }

    private fun splitLines(strokes: List<StrokeItem>): List<List<StrokeItem>> {
        val order = HashMap<String, Int>()
        strokes.forEachIndexed { i, s -> order[s.id] = i }
        val sorted = strokes.sortedBy { it.bounds().centerY() }
        val lines = ArrayList<MutableList<StrokeItem>>()
        var bottom = -Float.MAX_VALUE
        for (s in sorted) {
            val b = s.bounds()
            if (lines.isEmpty() || b.centerY() > bottom) {
                lines.add(mutableListOf(s))
                bottom = b.bottom
            } else {
                lines[lines.size - 1].add(s)
                bottom = max(bottom, b.centerY() + (b.bottom - b.centerY()) * 0.5f)
            }
        }
        return lines.map { line -> line.sortedBy { order[it.id] ?: 0 } }
    }

    private fun doRecognize(model: DigitalInkRecognitionModel, strokes: List<StrokeItem>, cb: (String?, String?) -> Unit) {
        val rec = DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).build())
        val lines = splitLines(strokes)
        val out = ArrayList<String>()
        fun next(i: Int) {
            if (i >= lines.size) {
                rec.close()
                val text = out.joinToString("\n").trim()
                if (text.isEmpty()) cb(null, "No se reconoció texto") else cb(text, null)
                return
            }
            val ink = Ink.builder()
            var t = 0L
            for (s in lines[i]) {
                val sb = Ink.Stroke.builder()
                for (k in 0 until s.count) {
                    sb.addPoint(Ink.Point.create(s.pts[k * 3], s.pts[k * 3 + 1], t))
                    t += 8L
                }
                ink.addStroke(sb.build())
                t += 120L
            }
            rec.recognize(ink.build())
                .addOnSuccessListener { r ->
                    val c = r.candidates.firstOrNull()
                    if (c != null) out.add(c.text)
                    next(i + 1)
                }
                .addOnFailureListener { e ->
                    rec.close()
                    cb(null, e.message ?: "Error de reconocimiento")
                }
        }
        next(0)
    }
}
