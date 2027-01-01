package com.conexion.apuntes.documento

import android.content.Context
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.Writer
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Glifo/carácter individual extraído desde un PDF en coordenadas `pt` de página `.xopp` (origen arriba-izquierda). */
data class GlifoPdf(
    val texto: String,
    val rectPt: RectanguloPt,
    val lineaIdx: Int,
)

/** Resultado de una selección de texto PDF (texto unido + rectángulos fusionados por renglón). */
data class ResultadoSeleccionTextoPdf(
    val texto: String,
    val rectangulosPt: List<RectanguloPt>,
)

/**
 * Extractor real de texto de páginas PDF usando `pdfbox-android` (`PDFTextStripper`),
 * con caché LRU por `(ruta, lastModified, pageNo)` para selección lineal/rectangular,
 * copia al portapapeles y resaltado/subrayado vectorial `.xopp` (`F4.6`).
 */
object ExtractorTextoPdf {

    private data class ClaveCache(
        val path: String,
        val lastModified: Long,
        val pageNo: Int,
        val anchoPt: Int,
        val altoPt: Int,
    )

    private const val MAX_CACHE_PAGINAS = 24
    private val cache: MutableMap<ClaveCache, List<GlifoPdf>> = Collections.synchronizedMap(
        object : LinkedHashMap<ClaveCache, List<GlifoPdf>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ClaveCache, List<GlifoPdf>>?): Boolean =
                size > MAX_CACHE_PAGINAS
        },
    )

    /** Extrae todos los glifos con posición de la página [pageNo] (base 1) escalados a `(anchoPaginaPt, altoPaginaPt)`. */
    fun extraerGlifosPagina(
        context: Context?,
        archivoPdf: File,
        pageNo: Int,
        anchoPaginaPt: Float,
        altoPaginaPt: Float,
    ): List<GlifoPdf> {
        if (!archivoPdf.isFile || pageNo < 1) return emptyList()
        val clave = ClaveCache(
            path = archivoPdf.absolutePath,
            lastModified = archivoPdf.lastModified(),
            pageNo = pageNo,
            anchoPt = anchoPaginaPt.toInt(),
            altoPt = altoPaginaPt.toInt(),
        )
        cache[clave]?.let { return it }

        ExportadorPdf.asegurarPdfBoxInicializado(context)
        val extraidos = try {
            PDDocument.load(archivoPdf).use { doc ->
                extraerDesdeDocumento(doc, pageNo, anchoPaginaPt, altoPaginaPt)
            }
        } catch (_: Throwable) {
            emptyList()
        }
        cache[clave] = extraidos
        return extraidos
    }

    /** Variante directa sobre un [PDDocument] ya abierto (útil en tests JVM). */
    fun extraerDesdeDocumento(
        doc: PDDocument,
        pageNo: Int,
        anchoPaginaPt: Float,
        altoPaginaPt: Float,
    ): List<GlifoPdf> {
        if (pageNo !in 1..doc.numberOfPages) return emptyList()
        val pdPage = doc.getPage(pageNo - 1)
        val mediaBox = pdPage.cropBox ?: pdPage.mediaBox
        val escX = anchoPaginaPt / max(1f, mediaBox.width)
        val escY = altoPaginaPt / max(1f, mediaBox.height)

        val glifos = ArrayList<GlifoPdf>(256)
        var lineaActual = 0
        var ultimoBaseY = Float.NaN

        val stripper = object : PDFTextStripper() {
            override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                if (textPositions.isNullOrEmpty()) return
                for (tp in textPositions) {
                    val u = tp.unicode ?: continue
                    if (u.isEmpty()) continue
                    val yDir = tp.yDirAdj
                    val h = max(2f, tp.heightDir)
                    val w = max(0.5f, tp.widthDirAdj)
                    val x = tp.xDirAdj
                    if (!ultimoBaseY.isNaN() && abs(yDir - ultimoBaseY) > h * 0.65f) {
                        lineaActual++
                    }
                    ultimoBaseY = yDir

                    val left = (x * escX).coerceIn(0f, anchoPaginaPt)
                    val top = ((yDir - h) * escY).coerceIn(0f, altoPaginaPt)
                    val right = ((x + w) * escX).coerceIn(left + 0.5f, anchoPaginaPt)
                    val bottom = ((yDir + h * 0.18f) * escY).coerceIn(top + 1f, altoPaginaPt)
                    glifos.add(GlifoPdf(u, RectanguloPt(left, top, right, bottom), lineaActual))
                }
            }
        }
        stripper.sortByPosition = true
        stripper.startPage = pageNo
        stripper.endPage = pageNo
        stripper.writeText(doc, object : Writer() {
            override fun write(cbuf: CharArray, off: Int, len: Int) = Unit
            override fun flush() = Unit
            override fun close() = Unit
        })
        return glifos
    }

    /** Selecciona todos los glifos que intersectan [rectPt], ordenados por renglón y X. */
    fun seleccionarEnRectangulo(glifos: List<GlifoPdf>, rectPt: RectanguloPt): ResultadoSeleccionTextoPdf {
        if (glifos.isEmpty()) return ResultadoSeleccionTextoPdf("", emptyList())
        val dentro = glifos.filter { it.rectPt.intersecta(rectPt) }
        return construirResultado(dentro)
    }

    /** Selección lineal entre un punto inicial y uno final (ideal para arrastrar sobre un renglón). */
    fun seleccionarLineal(
        glifos: List<GlifoPdf>,
        inicioX: Float,
        inicioY: Float,
        finX: Float,
        finY: Float,
    ): ResultadoSeleccionTextoPdf {
        if (glifos.isEmpty()) return ResultadoSeleccionTextoPdf("", emptyList())
        val iA = indiceGlifoMasCercano(glifos, inicioX, inicioY)
        val iB = indiceGlifoMasCercano(glifos, finX, finY)
        val lo = min(iA, iB)
        val hi = max(iA, iB)
        return construirResultado(glifos.subList(lo, hi + 1))
    }

    /** Genera trazos `.xopp` de resaltado (`HIGHLIGHTER`) alineados a cada rectángulo de renglón. */
    fun generarTrazosResaltado(
        rectangulosPt: List<RectanguloPt>,
        colorArgb: Int,
    ): List<ElementoPagina.Trazo> = rectangulosPt.mapNotNull { r ->
        val alto = (r.bottom - r.top).coerceAtLeast(4f)
        val yCentro = (r.top + r.bottom) * 0.5f
        if (r.right - r.left < 1f) return@mapNotNull null
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.HIGHLIGHTER,
            colorArgb = colorArgb,
            anchoBase = alto * 0.96f,
            puntos = floatArrayOf(r.left, yCentro, r.right, yCentro),
            capStyle = EstiloExtremo.BUTT,
        )
    }

    /** Genera trazos `.xopp` de subrayado fino (`PEN`) bajo cada rectángulo de renglón. */
    fun generarTrazosSubrayado(
        rectangulosPt: List<RectanguloPt>,
        colorArgb: Int,
        grosorPt: Float = 1.4f,
    ): List<ElementoPagina.Trazo> = rectangulosPt.mapNotNull { r ->
        if (r.right - r.left < 1f) return@mapNotNull null
        val y = r.bottom + 0.5f
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = colorArgb,
            anchoBase = grosorPt.coerceAtLeast(0.6f),
            puntos = floatArrayOf(r.left, y, r.right, y),
            capStyle = EstiloExtremo.ROUND,
        )
    }

    private fun indiceGlifoMasCercano(glifos: List<GlifoPdf>, x: Float, y: Float): Int {
        var mejorIdx = 0
        var mejorDist = Float.POSITIVE_INFINITY
        for ((i, g) in glifos.withIndex()) {
            val cx = (g.rectPt.left + g.rectPt.right) * 0.5f
            val cy = (g.rectPt.top + g.rectPt.bottom) * 0.5f
            val d = hypot(cx - x, (cy - y) * 2.2f)
            if (d < mejorDist) {
                mejorDist = d
                mejorIdx = i
            }
        }
        return mejorIdx
    }

    private fun construirResultado(seleccionados: List<GlifoPdf>): ResultadoSeleccionTextoPdf {
        if (seleccionados.isEmpty()) return ResultadoSeleccionTextoPdf("", emptyList())
        val agrupados = seleccionados
            .groupBy { it.lineaIdx }
            .toSortedMap()

        val sb = StringBuilder()
        val rects = ArrayList<RectanguloPt>(agrupados.size)
        var primeraLinea = true
        for ((_, grupo) in agrupados) {
            if (!primeraLinea) sb.append('\n')
            primeraLinea = false
            val ordenados = grupo.sortedBy { it.rectPt.left }
            var ultimoRight = Float.NaN
            var minL = Float.POSITIVE_INFINITY
            var minT = Float.POSITIVE_INFINITY
            var maxR = Float.NEGATIVE_INFINITY
            var maxB = Float.NEGATIVE_INFINITY
            for (g in ordenados) {
                val r = g.rectPt
                val anchoChar = max(1f, r.right - r.left)
                if (!ultimoRight.isNaN() && r.left - ultimoRight > anchoChar * 0.45f) {
                    if (sb.isNotEmpty() && sb.last() != ' ' && sb.last() != '\n') sb.append(' ')
                }
                sb.append(g.texto)
                ultimoRight = r.right
                if (r.left < minL) minL = r.left
                if (r.top < minT) minT = r.top
                if (r.right > maxR) maxR = r.right
                if (r.bottom > maxB) maxB = r.bottom
            }
            if (minL < maxR && minT < maxB) {
                rects.add(RectanguloPt(minL, minT, maxR, maxB))
            }
        }
        return ResultadoSeleccionTextoPdf(sb.toString().trim(), rects)
    }

    fun limpiarCache() {
        cache.clear()
    }
}
