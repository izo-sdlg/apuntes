package com.conexion.apuntes.desktop.documento

import com.conexion.apuntes.desktop.lienzo.MotorTrazoSkia
import com.conexion.apuntes.desktop.lienzo.RenderizadorFondoSkia
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloExtremo
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import org.apache.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Exportador PDF 100% vectorial sobre **Apache PDFBox JVM** (`W4.1`):
 *
 * 1. **PDF anotado (`doc.xopp.bg.pdf`):** abre el PDF base con `PDDocument.load(...)` y
 *    superpone las anotaciones con `PDPageContentStream(..., AppendMode.APPEND, compress=true, resetContext=true)`,
 *    **preservando 100% intacto el texto seleccionable/buscable, fuentes, hipervínculos, marcadores
 *    y gráficos vectoriales originales**, con conversión exacta de eje Y, `CropBox` y rotación
 *    (`0°/90°/180°/270°`), soportando páginas intercaladas, borradas, duplicadas o reordenadas.
 * 2. **Cuaderno sin PDF base:** genera un `PDDocument` 100% vectorial con dimensiones exactas en `pt`,
 *    plantillas vectoriales (`plain`, `graph` con cuadrícula 5×5 y borde, `ruled`, `lined`, `dotted`,
 *    `isodotted`, `isograph`, `staves`), trazos suavizados Catmull-Rom con presión variable (cápsulas
 *    tangenciales en sentido antihorario CCW para evitar puntos blancos por *non-zero winding*),
 *    resaltadores con `BlendMode.MULTIPLY`, imágenes PNG/JPG con canal alfa y texto tipográfico.
 * 3. **Guardado atómico con `fsync`:** escribe primero a `.tmp` y reemplaza atómicamente el destino.
 */
object ExportadorPdfDesktop {

    private const val KAPPA_CIRCULO = 0.55228475f
    private val SQRT3 = sqrt(3f)
    private val SQRT3_OVER_2 = SQRT3 * 0.5f

    /**
     * Exporta [documento] a [salidaPdf] eligiendo automáticamente `AppendMode.APPEND` sobre el PDF
     * base cuando existen páginas [FondoPagina.Pdf] y el PDF adjunto está disponible en disco.
     */
    @Throws(IOException::class)
    fun exportarDocumento(
        documento: Documento,
        salidaPdf: File,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ) {
        if (documento.paginas.isEmpty()) {
            throw IOException("El documento no contiene páginas para exportar")
        }
        salidaPdf.parentFile?.mkdirs()

        val pdfBase = RenderizadorPdfDesktop.resolverPdfBase(documento, archivoBgPdf, archivoXoppReferencia)
        val tienePaginasPdf = documento.paginas.any { it.fondo is FondoPagina.Pdf }

        val archivoTmp = File(salidaPdf.parentFile ?: File("."), "${salidaPdf.name}.tmp")
        try {
            if (tienePaginasPdf && pdfBase != null && pdfBase.isFile && pdfBase.length() > 0L) {
                exportarPdfAnotado(documento, pdfBase, archivoTmp, archivoXoppReferencia)
            } else {
                exportarCuadernoPuro(documento, archivoTmp, archivoXoppReferencia)
            }
            // Liberar handle abierto si el destino coincide con un PDF actualmente renderizado
            RenderizadorPdfDesktop.cerrarArchivo(salidaPdf)
            reemplazarAtomico(archivoTmp, salidaPdf)
        } catch (e: IOException) {
            archivoTmp.delete()
            throw e
        } catch (t: Throwable) {
            archivoTmp.delete()
            throw IOException("Error al exportar PDF vectorial (PDFBox): ${t.message}", t)
        }
    }

    /** Exporta directamente desde un archivo `.xopp` en disco resolviendo automáticamente `<doc.xopp>.bg.pdf`. */
    @Throws(IOException::class)
    fun exportarDesdeXopp(
        archivoXopp: File,
        salidaPdf: File,
        archivoBgPdf: File? = null,
    ) {
        val doc = CodecXopp.leerArchivo(archivoXopp)
        exportarDocumento(
            documento = doc,
            salidaPdf = salidaPdf,
            archivoBgPdf = archivoBgPdf,
            archivoXoppReferencia = archivoXopp,
        )
    }

    /** Genera los bytes completos del PDF en memoria (útil para pruebas o envío por red). */
    @Throws(IOException::class)
    fun generarBytesPdf(
        documento: Documento,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ): ByteArray {
        val tmp = File.createTempFile("apuntes_pdf_mem_", ".pdf")
        return try {
            exportarDocumento(documento, tmp, archivoBgPdf, archivoXoppReferencia)
            tmp.readBytes()
        } finally {
            tmp.delete()
        }
    }

    /**
     * Superpone vectorialmente las anotaciones de [documento] sobre [archivoBgPdf] mediante
     * `PDPageContentStream(AppendMode.APPEND, true, true)`.
     */
    @Throws(IOException::class)
    fun exportarPdfAnotado(
        documento: Documento,
        archivoBgPdf: File,
        salida: File,
        archivoXoppReferencia: File? = null,
    ) {
        val pdfRefs = documento.paginas.mapNotNull { (it.fondo as? FondoPagina.Pdf)?.pageNo }
        val ordenEstrictoUnico = esEstrictoAscendenteUnico(pdfRefs)

        PDDocument.load(archivoBgPdf).use { srcDoc ->
            val totalOrig = srcDoc.numberOfPages
            if (ordenEstrictoUnico && totalOrig > 0) {
                // Camino óptimo in-place: conserva bookmarks, enlaces, metadatos y texto seleccionable
                val paginasOrigRef = (0 until totalOrig).map { srcDoc.getPage(it) }
                val indicesUsados = pdfRefs
                    .map { (it - 1).coerceIn(0, totalOrig - 1) }
                    .toHashSet()

                // 1. Quitar páginas del PDF original eliminadas por el usuario
                for (idx in (totalOrig - 1) downTo 0) {
                    if (idx !in indicesUsados) {
                        srcDoc.removePage(paginasOrigRef[idx])
                    }
                }

                // 2. Intercalar hojas de apuntes (plantilla/imagen) en su posición exacta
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

                // 3. Superponer trazos/resaltadores/imágenes/texto con AppendMode.APPEND
                for ((pag, pdPage) in paginasSalida) {
                    escribirContenidoPagina(
                        pdDoc = srcDoc,
                        pdPage = pdPage,
                        pagina = pag,
                        esPaginaPdfBase = pag.fondo is FondoPagina.Pdf,
                        archivoXoppReferencia = archivoXoppReferencia,
                    )
                }

                aplicarMetadatosDocumento(srcDoc, documento)
                guardarConFsync(srcDoc, salida)
            } else {
                // Camino general (páginas PDF duplicadas o reordenadas)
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
                        escribirContenidoPagina(
                            pdDoc = outDoc,
                            pdPage = pdPage,
                            pagina = pag,
                            esPaginaPdfBase = fondo is FondoPagina.Pdf && totalOrig > 0,
                            archivoXoppReferencia = archivoXoppReferencia,
                        )
                    }
                    aplicarMetadatosDocumento(outDoc, documento)
                    guardarConFsync(outDoc, salida)
                }
            }
        }
    }

    /** Exportador 100% vectorial sobre `PDDocument` para cuadernos sin PDF de fondo. */
    @Throws(IOException::class)
    fun exportarCuadernoPuro(
        documento: Documento,
        salida: File,
        archivoXoppReferencia: File? = null,
    ) {
        PDDocument().use { outDoc ->
            for (pag in documento.paginas) {
                val pdPage = PDPage(PDRectangle(max(36f, pag.width), max(36f, pag.height)))
                outDoc.addPage(pdPage)
                escribirContenidoPagina(
                    pdDoc = outDoc,
                    pdPage = pdPage,
                    pagina = pag,
                    esPaginaPdfBase = false,
                    archivoXoppReferencia = archivoXoppReferencia,
                )
            }
            aplicarMetadatosDocumento(outDoc, documento)
            guardarConFsync(outDoc, salida)
        }
    }

    // --- Escritura vectorial por página ---

    private fun escribirContenidoPagina(
        pdDoc: PDDocument,
        pdPage: PDPage,
        pagina: Pagina,
        esPaginaPdfBase: Boolean,
        archivoXoppReferencia: File?,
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

        val colorPapelPdf = when (val f = pagina.fondo) {
            is FondoPagina.Solido -> f.colorArgb
            else -> ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB
        }

        val modo = if (esPaginaPdfBase) {
            PDPageContentStream.AppendMode.APPEND
        } else {
            PDPageContentStream.AppendMode.OVERWRITE
        }

        PDPageContentStream(pdDoc, pdPage, modo, true, true).use { cs ->
            if (!esPaginaPdfBase) {
                when (val f = pagina.fondo) {
                    is FondoPagina.Solido -> dibujarFondoSolido(cs, pagina, f, mapeo)
                    is FondoPagina.Imagen -> {
                        dibujarFondoSolido(
                            cs,
                            pagina,
                            FondoPagina.Solido(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB, EstiloFondoSolido.PLAIN),
                            mapeo,
                        )
                        val archivoImg = resolverFondoImagen(archivoXoppReferencia, f)
                        if (archivoImg != null && archivoImg.isFile) {
                            dibujarImagen(
                                pdDoc = pdDoc,
                                cs = cs,
                                nombre = "bg_${archivoImg.name}",
                                bytes = archivoImg.readBytes(),
                                leftPt = 0f,
                                topPt = 0f,
                                rightPt = pagina.width,
                                bottomPt = pagina.height,
                                mapeo = mapeo,
                            )
                        }
                    }
                    is FondoPagina.Pdf -> {
                        dibujarFondoSolido(
                            cs,
                            pagina,
                            FondoPagina.Solido(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB, EstiloFondoSolido.PLAIN),
                            mapeo,
                        )
                    }
                }
            }

            for (capa in pagina.capas) {
                if (!capa.visible) continue
                for (el in capa.elementos) {
                    when (el) {
                        is ElementoPagina.Trazo -> dibujarTrazo(cs, el, colorPapelPdf, mapeo)
                        is ElementoPagina.Imagen -> dibujarImagen(
                            pdDoc = pdDoc,
                            cs = cs,
                            nombre = "img_${el.id}.png",
                            bytes = el.pngBytes,
                            leftPt = el.left,
                            topPt = el.top,
                            rightPt = el.right,
                            bottomPt = el.bottom,
                            mapeo = mapeo,
                        )
                        is ElementoPagina.TexImage -> dibujarImagen(
                            pdDoc = pdDoc,
                            cs = cs,
                            nombre = "tex_${el.id}.png",
                            bytes = el.previewBytes,
                            leftPt = el.left,
                            topPt = el.top,
                            rightPt = el.right,
                            bottomPt = el.bottom,
                            mapeo = mapeo,
                        )
                        is ElementoPagina.Texto -> dibujarTexto(cs, el, mapeo)
                    }
                }
            }
        }
    }

    // --- Trazos vectoriales (Catmull-Rom + presión CCW + resaltador Multiply) ---

    private fun dibujarTrazo(
        cs: PDPageContentStream,
        trazo: ElementoPagina.Trazo,
        colorPapelArgb: Int,
        mapeo: MapeoPaginaPdf,
    ) {
        val n = trazo.numPuntos
        if (n == 0) return

        val esResaltador = trazo.tool == HerramientaTrazo.HIGHLIGHTER
        val esDiscontinuo = trazo.estiloLinea != EstiloLinea.PLAIN || !trazo.patronLineaPersonalizado.isNullOrBlank()
        val colorEfectivo = if (trazo.tool == HerramientaTrazo.ERASER) colorPapelArgb else trazo.colorArgb
        val alphaInt = (colorEfectivo ushr 24) and 0xFF
        val alphaFloat = if (esResaltador) {
            (alphaInt / 255f).coerceIn(0.28f, 0.55f)
        } else {
            (alphaInt / 255f).coerceIn(0f, 1f)
        }
        val r = ((colorEfectivo ushr 16) and 0xFF) / 255f
        val g = ((colorEfectivo ushr 8) and 0xFF) / 255f
        val b = (colorEfectivo and 0xFF) / 255f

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

        // Estado gráfico (opacidad / BlendMode.MULTIPLY para resaltadores)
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

        // 2. Punto único o micro-trazo degenerado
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

        // 3. Trazo opaco con presión variable -> cápsulas tangenciales suavizadas Catmull-Rom en sentido CCW
        if (trazo.tienePresion && tieneVariacionPresion(trazo) && !esResaltador && !esDiscontinuo && alphaInt >= 250) {
            val muestras = MotorTrazoSkia.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 4, pasoObjetivoPt = 0.65f)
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
                    emitirCapsulaCcw(cs, p0.first, p0.second, r0, p1.first, p1.second, r1, incluirInicio = (i == 0))
                }
                cs.fill()
            }
            cs.restoreGraphicsState()
            return
        }

        // 4. Trazo uniforme, discontinuo o resaltador -> Path vectorial continuo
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

        aplicarPatronLinea(cs, trazo, anchoPdf)

        val muestras = if (!esDiscontinuo && n >= 3) {
            MotorTrazoSkia.muestrearCatmullRom(trazo, subdivisionesPorSegmento = 3, pasoObjetivoPt = 1.2f)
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

    /**
     * Emite cuadrilátero tangencial en sentido ANTIHORARIO (CCW, winding +1 en coordenadas PDF Y-arriba),
     * idéntico al sentido CCW de [agregarCirculoBezier] para que la regla *non-zero winding* (`f`)
     * nunca se cancele ni genere puntos blancos en las uniones de trazos con presión variable (`W3.A5`).
     */
    private fun emitirCapsulaCcw(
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

        // CCW (+1): inicio-derecha (n2) -> fin-derecha (n2) -> fin-izquierda (n1) -> inicio-izquierda (n1)
        cs.moveTo(x0 + r0 * n2x, y0 + r0 * n2y)
        cs.lineTo(x1 + r1 * n2x, y1 + r1 * n2y)
        cs.lineTo(x1 + r1 * n1x, y1 + r1 * n1y)
        cs.lineTo(x0 + r0 * n1x, y0 + r0 * n1y)
        cs.closePath()

        if (incluirInicio) {
            agregarCirculoBezier(cs, x0, y0, r0)
        }
        agregarCirculoBezier(cs, x1, y1, r1)
    }

    private fun agregarCirculoBezier(cs: PDPageContentStream, cx: Float, cy: Float, r: Float) {
        val k = r * KAPPA_CIRCULO
        // Círculo CCW (+1 en coordenadas PDF Y-arriba)
        cs.moveTo(cx + r, cy)
        cs.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r)
        cs.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy)
        cs.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r)
        cs.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy)
        cs.closePath()
    }

    private fun aplicarPatronLinea(
        cs: PDPageContentStream,
        trazo: ElementoPagina.Trazo,
        anchoPdf: Float,
    ) {
        val custom = trazo.patronLineaPersonalizado
        if (!custom.isNullOrBlank()) {
            val vals = custom.trim().split(Regex("\\s+")).mapNotNull { it.toFloatOrNull()?.takeIf { v -> v >= 0f } }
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

    // --- Plantillas vectoriales de fondo ---

    private fun dibujarFondoSolido(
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
        val fondoOscuro = RenderizadorFondoSkia.esColorOscuro(fondo.colorArgb)
        val gridArgb = if (fondoOscuro) RenderizadorFondoSkia.COLOR_GRID_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_GRID_DIA_ARGB
        val margenArgb = if (fondoOscuro) RenderizadorFondoSkia.COLOR_MARGEN_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_MARGEN_DIA_ARGB
        val grosor = 0.5f * mapeo.escalaPromedio

        fun fijarColor(argb: Int) {
            val cr = ((argb ushr 16) and 0xFF) / 255f
            val cg = ((argb ushr 8) and 0xFF) / 255f
            val cb = (argb and 0xFF) / 255f
            cs.setStrokingColor(cr, cg, cb)
            cs.setNonStrokingColor(cr, cg, cb)
        }

        fijarColor(gridArgb)
        cs.setLineWidth(grosor)

        fun linea(x0: Float, y0: Float, x1: Float, y1: Float) {
            val a = mapeo.punto(x0, y0)
            val b = mapeo.punto(x1, y1)
            cs.moveTo(a.first, a.second)
            cs.lineTo(b.first, b.second)
        }

        when (fondo.estilo) {
            EstiloFondoSolido.GRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
                val margen = params["m1"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
                val negritaCada = params["bli"]?.toIntOrNull()?.takeIf { it > 1 } ?: 0
                val anchoNegrita = params["blw"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 1.45f

                val leftLim = margen
                val rightLim = max(leftLim, pagina.width - margen)
                val topLim = margen
                val botLim = max(topLim, pagina.height - margen)
                val cols = floor((rightLim - leftLim) / paso).toInt()
                val filas = floor((botLim - topLim) / paso).toInt()

                for (c in 0..cols) {
                    if (negritaCada > 0 && c % negritaCada == 0) continue
                    val x = leftLim + c * paso
                    if (x <= rightLim + 0.1f) linea(x, topLim, x, botLim)
                }
                for (f in 0..filas) {
                    if (negritaCada > 0 && f % negritaCada == 0) continue
                    val y = topLim + f * paso
                    if (y <= botLim + 0.1f) linea(leftLim, y, rightLim, y)
                }
                cs.stroke()

                if (negritaCada > 0) {
                    cs.setLineWidth(grosor * anchoNegrita)
                    for (c in 0..cols step negritaCada) {
                        val x = leftLim + c * paso
                        if (x <= rightLim + 0.1f) linea(x, topLim, x, botLim)
                    }
                    for (f in 0..filas step negritaCada) {
                        val y = topLim + f * paso
                        if (y <= botLim + 0.1f) linea(leftLim, y, rightLim, y)
                    }
                    cs.stroke()
                }
            }

            EstiloFondoSolido.RULED, EstiloFondoSolido.LINED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: RenderizadorFondoSkia.PASO_RENGLON_PT
                val topEnc = params["m1"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 80f
                var y = topEnc
                while (y <= pagina.height - 16f) {
                    linea(0f, y, pagina.width, y)
                    y += paso
                }
                cs.stroke()

                if (fondo.estilo == EstiloFondoSolido.LINED) {
                    val m1 = params["m1"]?.toFloatOrNull() ?: 72f
                    val derecho = params["ma"] == "1" || m1 < 0f
                    val xMargen = if (derecho) pagina.width - abs(m1) else abs(m1)
                    fijarColor(margenArgb)
                    cs.setLineWidth(grosor * 1.35f)
                    linea(xMargen, 0f, xMargen, pagina.height)
                    cs.stroke()
                }
            }

            EstiloFondoSolido.DOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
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
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
                val dy = paso * SQRT3_OVER_2
                val radio = 0.75f * mapeo.escalaPromedio
                val filas = floor(pagina.height / dy).toInt()
                for (fila in 0..filas) {
                    val y = fila * dy
                    val despX = if (fila % 2 == 1) paso * 0.5f else 0f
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
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: RenderizadorFondoSkia.PASO_CUADRICULA_PT
                val pasoX = paso * SQRT3_OVER_2
                var x = 0f
                while (x <= pagina.width) {
                    linea(x, 0f, x, pagina.height)
                    x += pasoX
                }
                val pendiente = 1f / SQRT3
                var y0 = -pagina.width * pendiente
                while (y0 < pagina.height + pagina.width * pendiente) {
                    linea(0f, y0, pagina.width, y0 + pagina.width * pendiente)
                    linea(0f, y0, pagina.width, y0 - pagina.width * pendiente)
                    y0 += paso
                }
                cs.stroke()
            }

            EstiloFondoSolido.STAVES -> {
                val margenX = 36f
                val pasoLinea = 6f
                var top = 64f
                while (top + pasoLinea * 4f < pagina.height - 40f) {
                    for (l in 0..4) {
                        linea(margenX, top + l * pasoLinea, pagina.width - margenX, top + l * pasoLinea)
                    }
                    top += 68f
                }
                cs.stroke()
            }

            EstiloFondoSolido.PLAIN -> Unit
        }
        cs.restoreGraphicsState()
    }

    // --- Imágenes y texto (compatibles con rotación 0°/90°/180°/270° y CropBox) ---

    private fun dibujarImagen(
        pdDoc: PDDocument,
        cs: PDPageContentStream,
        nombre: String,
        bytes: ByteArray,
        leftPt: Float,
        topPt: Float,
        rightPt: Float,
        bottomPt: Float,
        mapeo: MapeoPaginaPdf,
    ) {
        if (bytes.isEmpty() || rightPt - leftPt <= 0.1f || bottomPt - topPt <= 0.1f) return
        val pdImg = try {
            PDImageXObject.createFromByteArray(pdDoc, bytes, nombre)
        } catch (_: Throwable) {
            null
        } ?: return

        // Base afín exacta en espacio PDF (orientación derecha en 0°/90°/180°/270°)
        val pBL = mapeo.punto(leftPt, bottomPt)
        val pBR = mapeo.punto(rightPt, bottomPt)
        val pTL = mapeo.punto(leftPt, topPt)
        val matriz = Matrix(
            pBR.first - pBL.first,
            pBR.second - pBL.second,
            pTL.first - pBL.first,
            pTL.second - pBL.second,
            pBL.first,
            pBL.second,
        )

        cs.saveGraphicsState()
        cs.drawImage(pdImg, matriz)
        cs.restoreGraphicsState()
    }

    private fun dibujarTexto(
        cs: PDPageContentStream,
        texto: ElementoPagina.Texto,
        mapeo: MapeoPaginaPdf,
    ) {
        if (texto.contenido.isEmpty()) return
        val font = resolverFuente(texto.font)
        val tamPdf = max(4f, texto.size * mapeo.escalaPromedio)
        val r = ((texto.colorArgb ushr 16) and 0xFF) / 255f
        val g = ((texto.colorArgb ushr 8) and 0xFF) / 255f
        val b = (texto.colorArgb and 0xFF) / 255f

        // Dirección unitaria de ejes visuales +X y arriba (-Y Xopp) para rotaciones 0°/90°/180°/270°
        val pOrigen = mapeo.punto(0f, 0f)
        val pUx = mapeo.punto(1f, 0f)
        val pUy = mapeo.punto(0f, -1f)
        val uxX = (pUx.first - pOrigen.first) / mapeo.escalaPromedio
        val uxY = (pUx.second - pOrigen.second) / mapeo.escalaPromedio
        val uyX = (pUy.first - pOrigen.first) / mapeo.escalaPromedio
        val uyY = (pUy.second - pOrigen.second) / mapeo.escalaPromedio

        cs.saveGraphicsState()
        cs.setNonStrokingColor(r, g, b)
        val saltoPt = texto.size * 1.25f
        var lineaIdx = 0
        for (linea in texto.contenido.split('\n')) {
            val segura = sanitizarParaFuente(font, linea)
            val yLineaPt = texto.y + texto.size + lineaIdx * saltoPt
            val pos = mapeo.punto(texto.x, yLineaPt)
            cs.beginText()
            cs.setFont(font, tamPdf)
            cs.setTextMatrix(Matrix(uxX, uxY, uyX, uyY, pos.first, pos.second))
            cs.showText(segura)
            cs.endText()
            lineaIdx++
        }
        cs.restoreGraphicsState()
    }

    // --- Mapeo exacto Xournal++ (Y-abajo) -> PDF (Y-arriba + CropBox + rotación) ---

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
            val u = xPt * sx
            val v = (altoPagXopp - yPt) * sy // 0 abajo, altoVisualPdf arriba
            return when (rotacionGrados) {
                90 -> (box.lowerLeftX + (altoVisualPdf - v)) to (box.lowerLeftY + (anchoVisualPdf - u))
                180 -> (box.lowerLeftX + (anchoVisualPdf - u)) to (box.lowerLeftY + (altoVisualPdf - v))
                270 -> (box.lowerLeftX + v) to (box.lowerLeftY + u)
                else -> (box.lowerLeftX + u) to (box.lowerLeftY + v)
            }
        }
    }

    private fun aplicarMetadatosDocumento(pdDoc: PDDocument, documento: Documento) {
        val info = pdDoc.documentInformation
        if (info.title.isNullOrBlank() && documento.titulo.isNotBlank()) {
            info.title = documento.titulo
        }
        if (info.creator.isNullOrBlank()) {
            info.creator = "Apuntes Windows - Papel Calmo"
        }
        info.producer = "Apuntes PDFBox Vectorial"
    }

    @Throws(IOException::class)
    private fun guardarConFsync(pdDoc: PDDocument, destino: File) {
        FileOutputStream(destino, false).use { fos ->
            pdDoc.save(fos)
            fos.flush()
            try {
                fos.fd.sync()
            } catch (_: Throwable) {
            }
        }
    }

    @Throws(IOException::class)
    private fun reemplazarAtomico(origen: File, destino: File) {
        try {
            Files.move(
                origen.toPath(),
                destino.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
            return
        } catch (_: Throwable) {
        }
        try {
            Files.move(origen.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return
        } catch (_: Throwable) {
        }
        if (destino.exists() && !destino.delete()) {
            origen.copyTo(destino, overwrite = true)
            origen.delete()
        } else if (!origen.renameTo(destino)) {
            origen.copyTo(destino, overwrite = true)
            origen.delete()
        }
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

    private fun resolverFuente(nombre: String): PDType1Font {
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

    private fun sanitizarParaFuente(font: PDType1Font, texto: String): String {
        val sb = StringBuilder(texto.length)
        for (ch in texto) {
            when (ch) {
                '\t' -> sb.append("    ")
                '\r' -> Unit
                else -> {
                    val code = ch.code
                    if (code in 0x20..0x7E) {
                        sb.append(ch)
                    } else {
                        val s = ch.toString()
                        val soportado = try {
                            font.encode(s)
                            true
                        } catch (_: Throwable) {
                            false
                        }
                        if (soportado) {
                            sb.append(ch)
                        } else {
                            when (ch) {
                                '→' -> sb.append("->")
                                '←' -> sb.append("<-")
                                '≤' -> sb.append("<=")
                                '≥' -> sb.append(">=")
                                '≠' -> sb.append("!=")
                                '≈' -> sb.append("~=")
                                '–', '—' -> sb.append('-')
                                '‘', '’' -> sb.append('\'')
                                '“', '”' -> sb.append('"')
                                else -> sb.append('?')
                            }
                        }
                    }
                }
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
