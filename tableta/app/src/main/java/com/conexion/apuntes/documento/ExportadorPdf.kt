package com.conexion.apuntes.documento

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.conexion.apuntes.motor.MotorTrazo
import com.conexion.apuntes.motor.RenderizadorFondo
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Exportador PDF 100% vectorial (`F3.7`) con doble estrategia según el tipo de cuaderno:
 *
 * 1. **Cuaderno sin PDF base:** usa `android.graphics.pdf.PdfDocument` (backend vectorial nativo
 *    de Android) dibujando plantillas vectoriales ([RenderizadorFondo]), trazos con suavizado
 *    Catmull-Rom / presión variable / estilos discontinuos / resaltador `Multiply` ([MotorTrazo]),
 *    imágenes `<image>` / `<teximage>` y texto `<text>` en coordenadas PostScript exactas (`pt`).
 * 2. **PDF anotado (`doc.xopp.bg.pdf`):** usa `pdfbox-android` (`PDDocument.load(...)` +
 *    `PDPageContentStream(..., AppendMode.APPEND, true, true)`) superponiendo los trazos,
 *    resaltadores (`PDExtendedGraphicsState` + `BlendMode.MULTIPLY`), imágenes (`PDImageXObject`),
 *    texto y hojas en blanco intercaladas con conversión exacta de eje Y (`yPdf = alto - yXopp`),
 *    **conservando 100% intacto el texto seleccionable/buscable, enlaces y vectores del PDF original**.
 */
object ExportadorPdf {

    private val pdfBoxInicializado = AtomicBoolean(false)
    private const val KAPPA_CIRCULO = 0.55228475f
    private val SQRT3 = sqrt(3f)
    private val SQRT3_OVER_2 = SQRT3 * 0.5f

    /** Inicializa los recursos de `pdfbox-android` una única vez (idempotente y seguro entre hilos). */
    fun asegurarPdfBoxInicializado(context: Context?) {
        if (context == null) return
        if (pdfBoxInicializado.compareAndSet(false, true)) {
            try {
                PDFBoxResourceLoader.init(context.applicationContext)
            } catch (_: Throwable) {
                pdfBoxInicializado.set(false)
            }
        }
    }

    /**
     * Exporta [documento] a [salidaPdf] de forma atómica (`.tmp` → renombrado final).
     *
     * Si existe un PDF base ([archivoBgPdf] o resuelto desde [archivoXoppReferencia]) y el documento
     * contiene páginas [FondoPagina.Pdf], usa superposición vectorial PDFBox (`AppendMode.APPEND`);
     * de lo contrario usa `android.graphics.pdf.PdfDocument` (o PDFBox puro si `context == null`).
     */
    @Throws(IOException::class)
    fun exportarDocumento(
        context: Context?,
        documento: Documento,
        salidaPdf: File,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ) {
        if (documento.paginas.isEmpty()) {
            throw IOException("El documento no contiene páginas para exportar")
        }
        salidaPdf.parentFile?.mkdirs()

        val pdfBase = resolverPdfBase(documento, archivoBgPdf, archivoXoppReferencia)
        val tienePaginasPdf = documento.paginas.any { it.fondo is FondoPagina.Pdf }

        val archivoTmp = File(salidaPdf.parentFile ?: File("."), "${salidaPdf.name}.tmp")
        try {
            if (tienePaginasPdf && pdfBase != null && pdfBase.isFile && pdfBase.length() > 0L) {
                asegurarPdfBoxInicializado(context)
                exportarPdfAnotadoConPdfBox(documento, pdfBase, archivoTmp)
            } else if (context != null) {
                exportarCuadernoConAndroidPdfDocument(documento, archivoTmp, archivoXoppReferencia)
            } else {
                exportarCuadernoConPdfBoxPuro(documento, archivoTmp)
            }

            if (salidaPdf.exists() && !salidaPdf.delete()) {
                archivoTmp.copyTo(salidaPdf, overwrite = true)
                archivoTmp.delete()
            } else if (!archivoTmp.renameTo(salidaPdf)) {
                archivoTmp.copyTo(salidaPdf, overwrite = true)
                archivoTmp.delete()
            }
        } catch (e: IOException) {
            archivoTmp.delete()
            throw e
        } catch (e: Throwable) {
            archivoTmp.delete()
            throw IOException("Error al exportar PDF vectorial: ${e.message}", e)
        }
    }

    /** Atajo conveniente desde archivo `.xopp` en disco. */
    @Throws(IOException::class)
    fun exportarDesdeXopp(
        context: Context?,
        archivoXopp: File,
        archivoBgPdf: File?,
        salidaPdf: File,
    ) {
        val doc = CodecXopp.leerArchivo(archivoXopp)
        exportarDocumento(
            context = context,
            documento = doc,
            salidaPdf = salidaPdf,
            archivoBgPdf = archivoBgPdf,
            archivoXoppReferencia = archivoXopp,
        )
    }

    // --- Estrategia 1: Cuaderno sin PDF base (`android.graphics.pdf.PdfDocument`) ---

    @Throws(IOException::class)
    private fun exportarCuadernoConAndroidPdfDocument(
        documento: Documento,
        salida: File,
        archivoXoppReferencia: File?,
    ) {
        val pdf = PdfDocument()
        try {
            val paintStroke = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintFill = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintTexto = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintBitmap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val pathTemporal = Path()
            val rectDestino = RectF()

            for ((idx, pagina) in documento.paginas.withIndex()) {
                val wPt = max(36f, pagina.width)
                val hPt = max(36f, pagina.height)
                val info = PdfDocument.PageInfo.Builder(
                    max(36, wPt.roundToInt()),
                    max(36, hPt.roundToInt()),
                    idx + 1,
                ).create()
                val page = pdf.startPage(info)
                val canvas = page.canvas

                // 1. Fondo vectorial exacto en coordenadas pt
                when (val fondo = pagina.fondo) {
                    is FondoPagina.Solido -> {
                        RenderizadorFondo.dibujarFondoSolido(
                            canvas = canvas,
                            pagina = pagina,
                            fondo = fondo,
                            regionPt = RectanguloPt(0f, 0f, wPt, hPt),
                            pxPorPt = 2f,
                            modoNoche = false,
                            pintarRellenoPapel = true,
                            paraExportacionPdf = true,
                        )
                    }

                    is FondoPagina.Imagen -> {
                        canvas.drawColor(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB)
                        val archivoImg = resolverFondoImagen(archivoXoppReferencia, fondo)
                        if (archivoImg != null && archivoImg.isFile) {
                            val bmp = BitmapFactory.decodeFile(archivoImg.absolutePath)
                            if (bmp != null) {
                                try {
                                    rectDestino.set(0f, 0f, wPt, hPt)
                                    canvas.drawBitmap(bmp, null, rectDestino, paintBitmap)
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }

                    is FondoPagina.Pdf -> {
                        canvas.drawColor(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB)
                    }
                }

                // 2. Capas visibles en orden Z exacto
                for (capa in pagina.capas) {
                    if (!capa.visible) continue
                    for (el in capa.elementos) {
                        when (el) {
                            is ElementoPagina.Trazo -> {
                                MotorTrazo.dibujarTrazo(
                                    canvas = canvas,
                                    trazo = el,
                                    pxPorPt = 4f,
                                    modoNoche = false,
                                    recolorearTintaOscura = false,
                                    paintStroke = paintStroke,
                                    paintFill = paintFill,
                                    pathTemporal = pathTemporal,
                                )
                            }

                            is ElementoPagina.Imagen -> {
                                dibujarBytesBitmapEnCanvas(canvas, el.pngBytes, el.left, el.top, el.right, el.bottom, paintBitmap, rectDestino)
                            }

                            is ElementoPagina.TexImage -> {
                                dibujarBytesBitmapEnCanvas(canvas, el.previewBytes, el.left, el.top, el.right, el.bottom, paintBitmap, rectDestino)
                            }

                            is ElementoPagina.Texto -> {
                                dibujarTextoEnCanvas(canvas, el, paintTexto)
                            }
                        }
                    }
                }

                pdf.finishPage(page)
            }

            FileOutputStream(salida).use { fos ->
                pdf.writeTo(fos)
                fos.flush()
            }
        } finally {
            pdf.close()
        }
    }

    // --- Estrategia 2: PDF anotado (`PDDocument` + `AppendMode.APPEND`, 100% vectorial) ---

    /**
     * Superpone vectorialmente las anotaciones de [documento] sobre [archivoBgPdf] preservando
     * texto seleccionable/buscable, fuentes, gráficos vectoriales y páginas intercaladas.
     */
    @Throws(IOException::class)
    fun exportarPdfAnotadoConPdfBox(
        documento: Documento,
        archivoBgPdf: File,
        salida: File,
    ) {
        val pdfRefs = documento.paginas.mapNotNull { (it.fondo as? FondoPagina.Pdf)?.pageNo }
        val ordenEstrictoUnico = esEstrictoAscendenteUnico(pdfRefs)

        PDDocument.load(archivoBgPdf).use { srcDoc ->
            val totalOrig = srcDoc.numberOfPages
            if (ordenEstrictoUnico && totalOrig > 0) {
                // Camino óptimo: modifica srcDoc in-place preservando bookmarks, metadatos y enlaces del PDF original
                val paginasOrigRef = (0 until totalOrig).map { srcDoc.getPage(it) }
                val indicesUsados = pdfRefs
                    .map { (it - 1).coerceIn(0, totalOrig - 1) }
                    .toHashSet()

                // 1. Eliminar páginas originales que el usuario haya borrado del cuaderno
                for (idx in (totalOrig - 1) downTo 0) {
                    if (idx !in indicesUsados) {
                        srcDoc.removePage(paginasOrigRef[idx])
                    }
                }

                // 2. Insertar páginas en blanco/plantilla intercaladas en su posición exacta
                val paginasSalida = ArrayList<Pair<Pagina, PDPage>>(documento.paginas.size)
                for ((posDestino, pag) in documento.paginas.withIndex()) {
                    val fondo = pag.fondo
                    val pdPage: PDPage = if (fondo is FondoPagina.Pdf) {
                        val origIdx = (fondo.pageNo - 1).coerceIn(0, totalOrig - 1)
                        paginasOrigRef[origIdx]
                    } else {
                        val nueva = PDPage(PDRectangle(max(36f, pag.width), max(36f, pag.height)))
                        if (posDestino < srcDoc.numberOfPages) {
                            srcDoc.pages.insertBefore(nueva, srcDoc.getPage(posDestino))
                        } else {
                            srcDoc.addPage(nueva)
                        }
                        nueva
                    }
                    paginasSalida.add(pag to pdPage)
                }

                // 3. Superponer vectorialmente cada página (`AppendMode.APPEND` con resetContext = true)
                for ((pag, pdPage) in paginasSalida) {
                    escribirContenidoPaginaPdfBox(
                        pdDoc = srcDoc,
                        pdPage = pdPage,
                        pagina = pag,
                        esPaginaPdfBase = pag.fondo is FondoPagina.Pdf,
                    )
                }

                srcDoc.save(salida)
            } else {
                // Camino general (páginas PDF duplicadas o reordenadas): importar cada página preservando vectores/texto
                PDDocument().use { outDoc ->
                    for (pag in documento.paginas) {
                        val fondo = pag.fondo
                        val pdPage: PDPage = if (fondo is FondoPagina.Pdf && totalOrig > 0) {
                            val origIdx = (fondo.pageNo - 1).coerceIn(0, totalOrig - 1)
                            outDoc.importPage(srcDoc.getPage(origIdx))
                        } else {
                            PDPage(PDRectangle(max(36f, pag.width), max(36f, pag.height))).also {
                                outDoc.addPage(it)
                            }
                        }
                        escribirContenidoPaginaPdfBox(
                            pdDoc = outDoc,
                            pdPage = pdPage,
                            pagina = pag,
                            esPaginaPdfBase = fondo is FondoPagina.Pdf && totalOrig > 0,
                        )
                    }
                    outDoc.save(salida)
                }
            }
        }
    }

    /** Exportador PDFBox puro para cuadernos sin PDF base (usado también en pruebas unitarias JVM). */
    @Throws(IOException::class)
    fun exportarCuadernoConPdfBoxPuro(
        documento: Documento,
        salida: File,
    ) {
        PDDocument().use { outDoc ->
            for (pag in documento.paginas) {
                val pdPage = PDPage(PDRectangle(max(36f, pag.width), max(36f, pag.height)))
                outDoc.addPage(pdPage)
                escribirContenidoPaginaPdfBox(
                    pdDoc = outDoc,
                    pdPage = pdPage,
                    pagina = pag,
                    esPaginaPdfBase = false,
                )
            }
            outDoc.save(salida)
        }
    }

    /**
     * Escribe el fondo vectorial (si no es PDF base) y todos los elementos de las capas visibles
     * en [pdPage] mediante `PDPageContentStream(AppendMode.APPEND, compress=true, resetContext=true)`.
     */
    private fun escribirContenidoPaginaPdfBox(
        pdDoc: PDDocument,
        pdPage: PDPage,
        pagina: Pagina,
        esPaginaPdfBase: Boolean,
    ) {
        val tieneElementosVisibles = pagina.capas.any { it.visible && it.elementos.isNotEmpty() }
        if (esPaginaPdfBase && !tieneElementosVisibles) {
            return
        }

        val box = pdPage.cropBox ?: pdPage.mediaBox
        val rotacion = ((pdPage.rotation % 360) + 360) % 360
        val mapeo = MapeoPaginaPdf(
            anchoPagXopp = max(1f, pagina.width),
            altoPagXopp = max(1f, pagina.height),
            box = box,
            rotacionGrados = rotacion,
        )

        val modo = if (esPaginaPdfBase) {
            PDPageContentStream.AppendMode.APPEND
        } else {
            PDPageContentStream.AppendMode.OVERWRITE
        }

        PDPageContentStream(pdDoc, pdPage, modo, true, true).use { cs ->
            if (!esPaginaPdfBase) {
                val fondoSolido = (pagina.fondo as? FondoPagina.Solido) ?: FondoPagina.Solido(
                    colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                    estilo = EstiloFondoSolido.PLAIN,
                )
                dibujarFondoSolidoPdfBox(cs, pagina, fondoSolido, mapeo)
            }

            for (capa in pagina.capas) {
                if (!capa.visible) continue
                for (el in capa.elementos) {
                    when (el) {
                        is ElementoPagina.Trazo -> dibujarTrazoPdfBox(cs, el, mapeo)
                        is ElementoPagina.Imagen -> dibujarImagenPdfBox(pdDoc, cs, el.id, el.pngBytes, el.left, el.top, el.right, el.bottom, mapeo)
                        is ElementoPagina.TexImage -> dibujarImagenPdfBox(pdDoc, cs, el.id, el.previewBytes, el.left, el.top, el.right, el.bottom, mapeo)
                        is ElementoPagina.Texto -> dibujarTextoPdfBox(cs, el, mapeo)
                    }
                }
            }
        }
    }

    // --- Dibujo vectorial de trazos en PDFBox ---

    private fun dibujarTrazoPdfBox(
        cs: PDPageContentStream,
        trazo: ElementoPagina.Trazo,
        mapeo: MapeoPaginaPdf,
    ) {
        val n = trazo.numPuntos
        if (n == 0) return

        val esResaltador = trazo.tool == HerramientaTrazo.HIGHLIGHTER
        val esDiscontinuo = trazo.estiloLinea != EstiloLinea.PLAIN || !trazo.patronLineaPersonalizado.isNullOrBlank()
        val alphaInt = (trazo.colorArgb ushr 24) and 0xFF
        val alphaFloat = (alphaInt / 255f).coerceIn(0f, 1f)
        val r = ((trazo.colorArgb ushr 16) and 0xFF) / 255f
        val g = ((trazo.colorArgb ushr 8) and 0xFF) / 255f
        val b = (trazo.colorArgb and 0xFF) / 255f

        cs.saveGraphicsState()

        // 1. Relleno opcional (`fill="0..255"`)
        val fillAlpha = trazo.rellenoAlpha
        if (fillAlpha != null && fillAlpha > 0 && n >= 3) {
            cs.saveGraphicsState()
            val gsFill = PDExtendedGraphicsState().apply {
                nonStrokingAlphaConstant = (fillAlpha / 255f).coerceIn(0f, 1f)
                if (esResaltador) blendMode = BlendMode.MULTIPLY
            }
            cs.setGraphicsStateParameters(gsFill)
            cs.setNonStrokingColor(r, g, b)
            val p0 = mapeo.punto(trazo.x(0), trazo.y(0))
            cs.moveTo(p0.first, p0.second)
            for (i in 1 until n) {
                val pi = mapeo.punto(trazo.x(i), trazo.y(i))
                cs.lineTo(pi.first, pi.second)
            }
            cs.closePath()
            cs.fill()
            cs.restoreGraphicsState()
        }

        // Configurar estado gráfico (opacidad y BlendMode.MULTIPLY para resaltadores)
        if (esResaltador || alphaInt < 255) {
            val gs = PDExtendedGraphicsState().apply {
                strokingAlphaConstant = alphaFloat
                nonStrokingAlphaConstant = alphaFloat
                if (esResaltador) {
                    blendMode = BlendMode.MULTIPLY
                }
            }
            cs.setGraphicsStateParameters(gs)
        }

        // 2. Punto único o micro-trazo degenerado (`x y x y`)
        val esPuntoDegenerado = n == 1 || (
            n == 2 && hypot(trazo.x(1) - trazo.x(0), trazo.y(1) - trazo.y(0)) < 0.01f
            )
        if (esPuntoDegenerado) {
            cs.setNonStrokingColor(r, g, b)
            val centro = mapeo.punto(trazo.x(0), trazo.y(0))
            val radioPdf = max(0.25f, trazo.anchoBase * 0.5f) * mapeo.escalaPromedio
            agregarCirculoBezier(cs, centro.first, centro.second, radioPdf)
            cs.fill()
            cs.restoreGraphicsState()
            return
        }

        // 3. Trazo opaco con presión variable -> cápsulas tangenciales suavizadas Catmull-Rom
        val tieneVarPresion = trazo.tienePresion && tieneVariacionPresion(trazo)
        if (tieneVarPresion && !esResaltador && !esDiscontinuo && alphaInt >= 250) {
            val muestras = MotorTrazo.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 3, pasoObjetivoPt = 1.0f)
            cs.setNonStrokingColor(r, g, b)
            val m = muestras.cantidad
            if (m == 1) {
                val c0 = mapeo.punto(muestras.x(0), muestras.y(0))
                agregarCirculoBezier(cs, c0.first, c0.second, max(0.15f, muestras.ancho(0) * 0.5f) * mapeo.escalaPromedio)
                cs.fill()
            } else if (m >= 2) {
                for (i in 0 until m - 1) {
                    val p0 = mapeo.punto(muestras.x(i), muestras.y(i))
                    val p1 = mapeo.punto(muestras.x(i + 1), muestras.y(i + 1))
                    val r0 = max(0.15f, muestras.ancho(i) * 0.5f) * mapeo.escalaPromedio
                    val r1 = max(0.15f, muestras.ancho(i + 1) * 0.5f) * mapeo.escalaPromedio
                    emitirCapsulaPdfBox(cs, p0.first, p0.second, r0, p1.first, p1.second, r1, incluirInicio = (i == 0))
                }
                cs.fill()
            }
            cs.restoreGraphicsState()
            return
        }

        // 4. Trazo uniforme, discontinuo o resaltador -> Path continuo de una sola pasada
        cs.setStrokingColor(r, g, b)
        val anchoPdf = max(0.2f, trazo.anchoBase) * mapeo.escalaPromedio
        cs.setLineWidth(anchoPdf)
        cs.setLineCapStyle(
            when (trazo.capStyle) {
                EstiloExtremo.BUTT -> 0
                EstiloExtremo.SQUARE -> 2
                EstiloExtremo.ROUND -> 1
            },
        )
        cs.setLineJoinStyle(1) // Round join

        aplicarPatronLineaPdfBox(cs, trazo, anchoPdf)

        val muestras = if (!esDiscontinuo && n >= 3) {
            MotorTrazo.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 3, pasoObjetivoPt = 1.2f)
        } else {
            null
        }

        if (muestras != null && muestras.cantidad >= 2) {
            val p0 = mapeo.punto(muestras.x(0), muestras.y(0))
            cs.moveTo(p0.first, p0.second)
            for (i in 1 until muestras.cantidad) {
                val pi = mapeo.punto(muestras.x(i), muestras.y(i))
                cs.lineTo(pi.first, pi.second)
            }
        } else {
            val p0 = mapeo.punto(trazo.x(0), trazo.y(0))
            cs.moveTo(p0.first, p0.second)
            for (i in 1 until n) {
                val pi = mapeo.punto(trazo.x(i), trazo.y(i))
                cs.lineTo(pi.first, pi.second)
            }
        }
        cs.stroke()
        cs.restoreGraphicsState()
    }

    private fun emitirCapsulaPdfBox(
        cs: PDPageContentStream,
        x0: Float,
        y0: Float,
        r0: Float,
        x1: Float,
        y1: Float,
        r1: Float,
        incluirInicio: Boolean,
    ) {
        val dx = x1 - x0
        val dy = y1 - y0
        val d = hypot(dx, dy)
        if (d <= abs(r1 - r0) + 1e-4f) {
            val cx = if (r0 >= r1) x0 else x1
            val cy = if (r0 >= r1) y0 else y1
            agregarCirculoBezier(cs, cx, cy, max(r0, r1))
            return
        }

        val ux = dx / d
        val uy = dy / d
        val cosT = ((r0 - r1) / d).coerceIn(-1f, 1f)
        val sinT = sqrt(max(0f, 1f - cosT * cosT))

        val n1x = ux * cosT - uy * sinT
        val n1y = uy * cosT + ux * sinT
        val n2x = ux * cosT + uy * sinT
        val n2y = uy * cosT - ux * sinT

        // Cuadrilátero tangencial en orientación antihoraria consistente con agregarCirculoBezier (CCW en Y-arriba)
        cs.moveTo(x0 + r0 * n1x, y0 + r0 * n1y)
        cs.lineTo(x1 + r1 * n1x, y1 + r1 * n1y)
        cs.lineTo(x1 + r1 * n2x, y1 + r1 * n2y)
        cs.lineTo(x0 + r0 * n2x, y0 + r0 * n2y)
        cs.closePath()

        if (incluirInicio) {
            agregarCirculoBezier(cs, x0, y0, r0)
        }
        agregarCirculoBezier(cs, x1, y1, r1)
    }

    private fun agregarCirculoBezier(cs: PDPageContentStream, cx: Float, cy: Float, r: Float) {
        val k = r * KAPPA_CIRCULO
        // Círculo exacto en sentido antihorario (CCW en coordenadas PDF Y-arriba)
        cs.moveTo(cx + r, cy)
        cs.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        cs.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        cs.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        cs.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        cs.closePath()
    }

    private fun aplicarPatronLineaPdfBox(
        cs: PDPageContentStream,
        trazo: ElementoPagina.Trazo,
        anchoPdf: Float,
    ) {
        val custom = trazo.patronLineaPersonalizado
        if (!custom.isNullOrBlank()) {
            val vals = custom.trim().split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }.filter { it >= 0f }
            if (vals.size >= 2) {
                cs.setLineDashPattern(vals.toFloatArray(), 0f)
                return
            }
        }
        val u = max(1f, anchoPdf)
        val patron: FloatArray? = when (trazo.estiloLinea) {
            EstiloLinea.PLAIN -> null
            EstiloLinea.DASH -> floatArrayOf(6f * u, 3f * u)
            EstiloLinea.DASHDOT -> floatArrayOf(6f * u, 3f * u, 0.5f * u, 3f * u)
            EstiloLinea.DOT -> floatArrayOf(0.5f * u, 3f * u)
        }
        if (patron != null) {
            cs.setLineDashPattern(patron, 0f)
        }
    }

    // --- Dibujo vectorial de plantillas de fondo en PDFBox (para hojas intercaladas en PDFs) ---

    private fun dibujarFondoSolidoPdfBox(
        cs: PDPageContentStream,
        pagina: Pagina,
        fondo: FondoPagina.Solido,
        mapeo: MapeoPaginaPdf,
    ) {
        cs.saveGraphicsState()
        val rBg = ((fondo.colorArgb ushr 16) and 0xFF) / 255f
        val gBg = ((fondo.colorArgb ushr 8) and 0xFF) / 255f
        val bBg = (fondo.colorArgb and 0xFF) / 255f
        cs.setNonStrokingColor(rBg, gBg, bBg)
        cs.addRect(mapeo.box.lowerLeftX, mapeo.box.lowerLeftY, mapeo.box.width, mapeo.box.height)
        cs.fill()

        if (fondo.estilo == EstiloFondoSolido.PLAIN) {
            cs.restoreGraphicsState()
            return
        }

        val params = fondo.parametrosConfig()
        val gridArgb = RenderizadorFondo.COLOR_GRID_DIA_ARGB
        val margenArgb = RenderizadorFondo.COLOR_MARGEN_DIA_ARGB
        val grosor = 0.5f * mapeo.escalaPromedio

        cs.setStrokingColor(
            ((gridArgb ushr 16) and 0xFF) / 255f,
            ((gridArgb ushr 8) and 0xFF) / 255f,
            (gridArgb and 0xFF) / 255f,
        )
        cs.setNonStrokingColor(
            ((gridArgb ushr 16) and 0xFF) / 255f,
            ((gridArgb ushr 8) and 0xFF) / 255f,
            (gridArgb and 0xFF) / 255f,
        )
        cs.setLineWidth(grosor)

        fun linea(x0: Float, y0: Float, x1: Float, y1: Float) {
            val a = mapeo.punto(x0, y0)
            val b = mapeo.punto(x1, y1)
            cs.moveTo(a.first, a.second)
            cs.lineTo(b.first, b.second)
        }

        when (fondo.estilo) {
            EstiloFondoSolido.GRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondo.PASO_CUADRICULA_PT
                val margen = params["m1"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
                val leftLim = margen
                val rightLim = max(leftLim, pagina.width - margen)
                val topLim = margen
                val botLim = max(topLim, pagina.height - margen)

                var x = leftLim
                while (x <= rightLim + 0.1f) {
                    linea(x, topLim, x, botLim)
                    x += paso
                }
                var y = topLim
                while (y <= botLim + 0.1f) {
                    linea(leftLim, y, rightLim, y)
                    y += paso
                }
                cs.stroke()
            }

            EstiloFondoSolido.RULED, EstiloFondoSolido.LINED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: RenderizadorFondo.PASO_RENGLON_PT
                var y = 72f
                while (y <= pagina.height - 24f) {
                    linea(0f, y, pagina.width, y)
                    y += paso
                }
                cs.stroke()

                if (fondo.estilo == EstiloFondoSolido.LINED) {
                    val m1 = params["m1"]?.toFloatOrNull() ?: 72f
                    val xMargen = if (m1 < 0f) pagina.width + m1 else m1
                    cs.setStrokingColor(
                        ((margenArgb ushr 16) and 0xFF) / 255f,
                        ((margenArgb ushr 8) and 0xFF) / 255f,
                        (margenArgb and 0xFF) / 255f,
                    )
                    cs.setLineWidth(grosor * 1.35f)
                    linea(xMargen, 0f, xMargen, pagina.height)
                    cs.stroke()
                }
            }

            EstiloFondoSolido.DOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondo.PASO_CUADRICULA_PT
                val radio = 0.75f * mapeo.escalaPromedio
                val nx = floor(pagina.width / paso).toInt()
                val ny = floor(pagina.height / paso).toInt()
                for (iy in 1..ny) {
                    val y = iy * paso
                    for (ix in 1..nx) {
                        val p = mapeo.punto(ix * paso, y)
                        agregarCirculoBezier(cs, p.first, p.second, radio)
                    }
                }
                cs.fill()
            }

            EstiloFondoSolido.ISODOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondo.PASO_CUADRICULA_PT
                val dy = paso * SQRT3_OVER_2
                val radio = 0.75f * mapeo.escalaPromedio
                val filas = floor(pagina.height / dy).toInt()
                for (fila in 1..filas) {
                    val y = fila * dy
                    val despX = if (fila % 2 == 0) 0f else paso * 0.5f
                    var x = despX
                    while (x <= pagina.width) {
                        val p = mapeo.punto(x, y)
                        agregarCirculoBezier(cs, p.first, p.second, radio)
                        x += paso
                    }
                }
                cs.fill()
            }

            EstiloFondoSolido.ISOGRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondo.PASO_CUADRICULA_PT
                val pasoX = paso * SQRT3_OVER_2
                var x = 0f
                while (x <= pagina.width) {
                    linea(x, 0f, x, pagina.height)
                    x += pasoX
                }
                val pendiente = 1f / SQRT3
                val minC1 = floor((-pagina.width * pendiente) / paso).toInt() - 1
                val maxC1 = ceil(pagina.height / paso).toInt() + 1
                for (k in minC1..maxC1) {
                    val c = k * paso
                    linea(0f, c, pagina.width, c + pagina.width * pendiente)
                }
                val minC2 = 0
                val maxC2 = ceil((pagina.height + pagina.width * pendiente) / paso).toInt() + 1
                for (k in minC2..maxC2) {
                    val c = k * paso
                    linea(0f, c, pagina.width, c - pagina.width * pendiente)
                }
                cs.stroke()
            }

            EstiloFondoSolido.STAVES -> {
                val margenX = 40f
                val pasoLinea = 7.5f
                var base = 64f
                while (base < pagina.height - 40f) {
                    for (i in 0..4) {
                        linea(margenX, base + i * pasoLinea, pagina.width - margenX, base + i * pasoLinea)
                    }
                    base += 72f
                }
                cs.stroke()
            }

            EstiloFondoSolido.PLAIN -> Unit
        }
        cs.restoreGraphicsState()
    }

    // --- Imágenes y texto en PDFBox ---

    private fun dibujarImagenPdfBox(
        pdDoc: PDDocument,
        cs: PDPageContentStream,
        idElemento: Long,
        bytes: ByteArray,
        leftPt: Float,
        topPt: Float,
        rightPt: Float,
        bottomPt: Float,
        mapeo: MapeoPaginaPdf,
    ) {
        if (bytes.isEmpty()) return
        val pdImg = try {
            PDImageXObject.createFromByteArray(pdDoc, bytes, "img_$idElemento.png")
        } catch (_: Throwable) {
            null
        } ?: return

        val pTL = mapeo.punto(leftPt, topPt)
        val pBR = mapeo.punto(rightPt, bottomPt)
        val x = min(pTL.first, pBR.first)
        val y = min(pTL.second, pBR.second)
        val w = max(1f, abs(pBR.first - pTL.first))
        val h = max(1f, abs(pBR.second - pTL.second))

        cs.saveGraphicsState()
        cs.drawImage(pdImg, x, y, w, h)
        cs.restoreGraphicsState()
    }

    private fun dibujarTextoPdfBox(
        cs: PDPageContentStream,
        texto: ElementoPagina.Texto,
        mapeo: MapeoPaginaPdf,
    ) {
        if (texto.contenido.isEmpty()) return
        val font = try {
            resolverFuentePdfBox(texto.font)
        } catch (_: Throwable) {
            return
        }
        val tamPdf = max(4f, texto.size * mapeo.escalaPromedio)
        val r = ((texto.colorArgb ushr 16) and 0xFF) / 255f
        val g = ((texto.colorArgb ushr 8) and 0xFF) / 255f
        val b = (texto.colorArgb and 0xFF) / 255f

        cs.saveGraphicsState()
        cs.setNonStrokingColor(r, g, b)
        val saltoPt = texto.size * 1.25f
        var lineaIdx = 0
        for (linea in texto.contenido.split('\n')) {
            val segura = sanitizarWinAnsi(linea)
            val yLineaPt = texto.y + texto.size + lineaIdx * saltoPt
            val pos = mapeo.punto(texto.x, yLineaPt)
            cs.beginText()
            cs.setFont(font, tamPdf)
            cs.newLineAtOffset(pos.first, pos.second)
            cs.showText(segura)
            cs.endText()
            lineaIdx++
        }
        cs.restoreGraphicsState()
    }

    // --- Helpers de mapeo de coordenadas PDF (MediaBox/CropBox + rotación) y fuentes ---

    internal class MapeoPaginaPdf(
        val anchoPagXopp: Float,
        val altoPagXopp: Float,
        val box: PDRectangle,
        val rotacionGrados: Int,
    ) {
        private val rotado90o270 = rotacionGrados == 90 || rotacionGrados == 270
        private val anchoVisualPdf = if (rotado90o270) box.height else box.width
        private val altoVisualPdf = if (rotado90o270) box.width else box.height
        private val sx = anchoVisualPdf / anchoPagXopp
        private val sy = altoVisualPdf / altoPagXopp
        val escalaPromedio: Float = (sx + sy) * 0.5f

        /** Convierte coordenadas `(xPt, yPt)` de Xournal++ (origen arriba-izq) al sistema PDF del [box]. */
        fun punto(xPt: Float, yPt: Float): Pair<Float, Float> {
            val u = (xPt * sx)
            val v = (altoPagXopp - yPt) * sy // 0 abajo, altoVisualPdf arriba
            return when (rotacionGrados) {
                90 -> (box.lowerLeftX + (altoVisualPdf - v)) to (box.lowerLeftY + (anchoVisualPdf - u))
                180 -> (box.lowerLeftX + (anchoVisualPdf - u)) to (box.lowerLeftY + (altoVisualPdf - v))
                270 -> (box.lowerLeftX + v) to (box.lowerLeftY + u)
                else -> (box.lowerLeftX + u) to (box.lowerLeftY + v)
            }
        }
    }

    private fun resolverPdfBase(
        documento: Documento,
        archivoBgPdf: File?,
        archivoXoppReferencia: File?,
    ): File? {
        if (archivoBgPdf != null && archivoBgPdf.isFile && archivoBgPdf.length() > 0L) {
            return archivoBgPdf
        }
        val xopp = archivoXoppReferencia ?: return null
        val primerFondoPdf = documento.paginas.firstNotNullOfOrNull { it.fondo as? FondoPagina.Pdf }
        if (primerFondoPdf != null) {
            CodecXopp.resolverArchivoPdfAdjunto(xopp, primerFondoPdf)
                ?.takeIf { it.isFile && it.length() > 0L }
                ?.let { return it }
        }
        return File(xopp.parentFile ?: File("."), "${xopp.name}.${CodecXopp.FILENAME_PDF_ATTACH}")
            .takeIf { it.isFile && it.length() > 0L }
    }

    private fun resolverFondoImagen(archivoXopp: File?, fondo: FondoPagina.Imagen): File? {
        if (archivoXopp == null) {
            val f = File(fondo.filename)
            return if (f.isFile) f else null
        }
        return if (fondo.domain.equals("attach", ignoreCase = true)) {
            File(archivoXopp.parentFile ?: File("."), "${archivoXopp.name}.${fondo.filename}")
        } else {
            val f = File(fondo.filename)
            if (f.isAbsolute) f else File(archivoXopp.parentFile ?: File("."), fondo.filename)
        }
    }

    private fun dibujarBytesBitmapEnCanvas(
        canvas: Canvas,
        bytes: ByteArray,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        paint: Paint,
        rectDestino: RectF,
    ) {
        if (bytes.isEmpty()) return
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        try {
            rectDestino.set(left, top, right, bottom)
            canvas.drawBitmap(bmp, null, rectDestino, paint)
        } finally {
            bmp.recycle()
        }
    }

    private fun dibujarTextoEnCanvas(canvas: Canvas, texto: ElementoPagina.Texto, paint: Paint) {
        paint.reset()
        paint.isAntiAlias = true
        paint.color = texto.colorArgb
        paint.textSize = texto.size.coerceAtLeast(4f)
        val norm = texto.font.lowercase(Locale.ROOT)
        val familia = when {
            norm.contains("mono") || norm.contains("courier") -> Typeface.MONOSPACE
            norm.contains("serif") && !norm.contains("sans") -> Typeface.SERIF
            else -> Typeface.SANS_SERIF
        }
        val estilo = when {
            norm.contains("bold") && (norm.contains("italic") || norm.contains("oblique")) -> Typeface.BOLD_ITALIC
            norm.contains("bold") -> Typeface.BOLD
            norm.contains("italic") || norm.contains("oblique") -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        paint.typeface = Typeface.create(familia, estilo)

        val fm = paint.fontMetrics
        var y = texto.y - fm.ascent
        val salto = texto.size * 1.25f
        for (linea in texto.contenido.split('\n')) {
            canvas.drawText(linea, texto.x, y, paint)
            y += salto
        }
    }

    private fun resolverFuentePdfBox(nombre: String): PDType1Font {
        val norm = nombre.lowercase(Locale.ROOT)
        val bold = norm.contains("bold")
        val italic = norm.contains("italic") || norm.contains("oblique")
        return when {
            norm.contains("mono") || norm.contains("courier") -> when {
                bold && italic -> PDType1Font.COURIER_BOLD_OBLIQUE
                bold -> PDType1Font.COURIER_BOLD
                italic -> PDType1Font.COURIER_OBLIQUE
                else -> PDType1Font.COURIER
            }
            norm.contains("serif") && !norm.contains("sans") -> when {
                bold && italic -> PDType1Font.TIMES_BOLD_ITALIC
                bold -> PDType1Font.TIMES_BOLD
                italic -> PDType1Font.TIMES_ITALIC
                else -> PDType1Font.TIMES_ROMAN
            }
            else -> when {
                bold && italic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
                bold -> PDType1Font.HELVETICA_BOLD
                italic -> PDType1Font.HELVETICA_OBLIQUE
                else -> PDType1Font.HELVETICA
            }
        }
    }

    private fun sanitizarWinAnsi(texto: String): String {
        val sb = StringBuilder(texto.length)
        for (ch in texto) {
            val code = ch.code
            // Rango seguro imprimible de WinAnsiEncoding (ASCII + Latin-1 extendido)
            if ((code in 0x20..0x7E) || (code in 0xA0..0xFF)) {
                sb.append(ch)
            } else if (ch == '\t') {
                sb.append("    ")
            } else {
                sb.append('?')
            }
        }
        return sb.toString()
    }

    private fun tieneVariacionPresion(trazo: ElementoPagina.Trazo): Boolean {
        val pres = trazo.presiones ?: return false
        if (pres.size < 2) return false
        var minW = Float.POSITIVE_INFINITY
        var maxW = Float.NEGATIVE_INFINITY
        for (w in pres) {
            if (w < minW) minW = w
            if (w > maxW) maxW = w
        }
        return (maxW - minW) > 0.03f
    }

    internal fun esEstrictoAscendenteUnico(lista: List<Int>): Boolean {
        var prev = Int.MIN_VALUE
        for (v in lista) {
            if (v <= prev) return false
            prev = v
        }
        return true
    }
}
