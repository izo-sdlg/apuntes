package com.conexion.apuntes.desktop.lienzo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.desktop.documento.RenderizadorPdfDesktop
import com.conexion.apuntes.desktop.editor.EditorDesktopViewModel
import com.conexion.apuntes.desktop.editor.EstadoImagenSeleccionada
import com.conexion.apuntes.desktop.editor.OverlaysAvanzadosLienzo
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.motor.IndiceEspacialDocumento
import com.conexion.apuntes.motor.ModoSeleccion
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** Marco vertical de una página en coordenadas globales del documento (`pt`). */
data class MarcoPaginaPt(
    val paginaIndice: Int,
    val leftPt: Float,
    val topPt: Float,
    val widthPt: Float,
    val heightPt: Float,
) {
    val rightPt: Float get() = leftPt + widthPt
    val bottomPt: Float get() = topPt + heightPt
}

/** Disposición vertical centrada de todas las páginas del documento en `pt`. */
class LayoutDocumentoDesktop(
    val marcos: List<MarcoPaginaPt>,
    val anchoMaxPt: Float,
    val altoTotalPt: Float,
) {
    /** Resuelve en qué página cae `(docXPt, docYPt)` y las coordenadas locales `(xPt, yPt)` dentro de ella. */
    fun localizarPagina(docXPt: Float, docYPt: Float, margenToleranciaPt: Float = 24f): Triple<Int, Float, Float>? {
        for (m in marcos) {
            if (docYPt in (m.topPt - margenToleranciaPt)..(m.bottomPt + margenToleranciaPt) &&
                docXPt in (m.leftPt - margenToleranciaPt)..(m.rightPt + margenToleranciaPt)
            ) {
                return Triple(
                    m.paginaIndice,
                    (docXPt - m.leftPt).coerceIn(0f, m.widthPt),
                    (docYPt - m.topPt).coerceIn(0f, m.heightPt),
                )
            }
        }
        return null
    }

    /** Página más visible en el centro del viewport. */
    fun paginaCentral(centroDocYPt: Float): Int {
        if (marcos.isEmpty()) return 0
        var mejor = 0
        var distMin = Float.POSITIVE_INFINITY
        for (m in marcos) {
            val mid = (m.topPt + m.bottomPt) * 0.5f
            val d = kotlin.math.abs(mid - centroDocYPt)
            if (d < distMin) {
                distMin = d
                mejor = m.paginaIndice
            }
        }
        return mejor
    }

    companion object {
        const val SEPARACION_PAGINAS_PT = 22f
        const val MARGEN_SUPERIOR_PT = 0f
        const val MARGEN_INFERIOR_PT = 96f

        fun construir(documento: Documento): LayoutDocumentoDesktop {
            val maxW = documento.paginas.maxOfOrNull { it.width } ?: 595.2756f
            val lista = ArrayList<MarcoPaginaPt>(documento.paginas.size)
            var y = MARGEN_SUPERIOR_PT
            documento.paginas.forEachIndexed { idx, p ->
                val left = (maxW - p.width) * 0.5f
                lista.add(MarcoPaginaPt(idx, left, y, p.width, p.height))
                y += p.height + SEPARACION_PAGINAS_PT
            }
            return LayoutDocumentoDesktop(
                marcos = lista,
                anchoMaxPt = maxW,
                altoTotalPt = y + MARGEN_INFERIOR_PT,
            )
        }
    }
}

/**
 * Cámara 2D del lienzo Windows (`zoom` `1.20x..10x`, paneo suave y zoom anclado al foco/cursor).
 * Opera en píxeles físicos del viewport (`viewportAnchoPx`, `viewportAltoPx`) para encajar
 * 1:1 con las coordenadas cliente de `apuntes_winink.dll`.
 */
class CamaraLienzoDesktop(
    var zoom: Float = ZOOM_MIN,
    var offsetXPx: Float = 0f,
    var offsetYPx: Float = 0f,
    var escalaBasePxPorPt: Float = 1.3333f, // 96 DPI = 1.3333 px/pt
    var margenSuperiorReposoPx: Float = MARGEN_SUPERIOR_DESFIJADA_DP,
) {
    val pxPorPt: Float get() = (escalaBasePxPorPt * zoom).coerceIn(0.15f, 32f)

    fun pantallaADocPt(sxPx: Float, syPx: Float): Pair<Float, Float> {
        val s = pxPorPt
        return ((sxPx - offsetXPx) / s) to ((syPx - offsetYPx) / s)
    }

    fun docPtAPantalla(docXPt: Float, docYPt: Float): Pair<Float, Float> {
        val s = pxPorPt
        return (docXPt * s + offsetXPx) to (docYPt * s + offsetYPx)
    }

    /** Ajusta el zoom para encajar el ancho del documento con margen cómodo «Papel Calmo». */
    fun encajarAncho(
        layout: LayoutDocumentoDesktop,
        viewportAnchoPx: Float,
        margenHorizontalPx: Float,
        margenSuperiorPx: Float = margenSuperiorReposoPx,
    ) {
        if (viewportAnchoPx <= 64f || layout.anchoMaxPt <= 1f) return
        val anchoDisponible = (viewportAnchoPx - margenHorizontalPx * 2f).coerceAtLeast(160f)
        val pxPorPtDeseado = anchoDisponible / layout.anchoMaxPt
        zoom = (pxPorPtDeseado / escalaBasePxPorPt).coerceIn(ZOOM_MIN, ZOOM_MAX)
        centrarHorizontal(layout, viewportAnchoPx)
        val topPrimeraPx = (layout.marcos.firstOrNull()?.topPt ?: 0f) * pxPorPt
        offsetYPx = margenSuperiorPx - topPrimeraPx
    }

    fun centrarHorizontal(layout: LayoutDocumentoDesktop, viewportAnchoPx: Float) {
        val docAnchoPx = layout.anchoMaxPt * pxPorPt
        offsetXPx = (viewportAnchoPx - docAnchoPx) * 0.5f
    }

    fun desplazar(dxPx: Float, dyPx: Float, layout: LayoutDocumentoDesktop, viewportAnchoPx: Float, viewportAltoPx: Float) {
        offsetXPx += dxPx
        offsetYPx += dyPx
        acotarScroll(layout, viewportAnchoPx, viewportAltoPx)
    }

    /** Aplica zoom multiplicativo [factor] manteniendo fijo el punto focal `(focoXPx, focoYPx)`. */
    fun aplicarZoomEnFoco(
        factor: Float,
        focoXPx: Float,
        focoYPx: Float,
        layout: LayoutDocumentoDesktop,
        viewportAnchoPx: Float,
        viewportAltoPx: Float,
    ) {
        val (docX, docY) = pantallaADocPt(focoXPx, focoYPx)
        val nuevoZoom = (zoom * factor).coerceIn(ZOOM_MIN, ZOOM_MAX)
        if (nuevoZoom == zoom) return
        zoom = nuevoZoom
        val s = pxPorPt
        offsetXPx = focoXPx - docX * s
        offsetYPx = focoYPx - docY * s
        acotarScroll(layout, viewportAnchoPx, viewportAltoPx)
    }

    fun irAPagina(
        indice: Int,
        layout: LayoutDocumentoDesktop,
        viewportAnchoPx: Float,
        viewportAltoPx: Float = 820f,
        margenTopPx: Float = margenSuperiorReposoPx,
    ) {
        val marco = layout.marcos.getOrNull(indice) ?: return
        centrarHorizontal(layout, viewportAnchoPx)
        offsetYPx = margenTopPx - marco.topPt * pxPorPt
        acotarScroll(layout, viewportAnchoPx, viewportAltoPx)
    }

    fun rangoScrollHorizontalPx(layout: LayoutDocumentoDesktop, viewportAnchoPx: Float): Pair<Float, Float> {
        val docW = layout.anchoMaxPt * pxPorPt
        if (docW <= viewportAnchoPx) {
            val centrado = (viewportAnchoPx - docW) * 0.5f
            return centrado to centrado
        }
        val margenX = min(72f, viewportAnchoPx * 0.12f)
        return (viewportAnchoPx - docW - margenX) to margenX
    }

    fun rangoScrollVerticalPx(layout: LayoutDocumentoDesktop, viewportAltoPx: Float): Pair<Float, Float> {
        val docH = layout.altoTotalPt * pxPorPt
        val topPrimeraPx = (layout.marcos.firstOrNull()?.topPt ?: 0f) * pxPorPt
        val maxY = margenSuperiorReposoPx - topPrimeraPx
        val minY = min(maxY, viewportAltoPx - docH - 80f)
        return minY to maxY
    }

    fun necesitaScrollHorizontal(layout: LayoutDocumentoDesktop, viewportAnchoPx: Float): Boolean =
        layout.anchoMaxPt * pxPorPt > viewportAnchoPx + 16f

    fun necesitaScrollVertical(layout: LayoutDocumentoDesktop, viewportAltoPx: Float): Boolean =
        layout.altoTotalPt * pxPorPt > viewportAltoPx + 16f

    fun fraccionVisibleHorizontal(layout: LayoutDocumentoDesktop, viewportAnchoPx: Float): Float {
        val (minX, maxX) = rangoScrollHorizontalPx(layout, viewportAnchoPx)
        val totalSpan = viewportAnchoPx + (maxX - minX)
        return if (totalSpan <= 1f) 1f else (viewportAnchoPx / totalSpan).coerceIn(0.08f, 1f)
    }

    fun fraccionVisibleVertical(layout: LayoutDocumentoDesktop, viewportAltoPx: Float): Float {
        val (minY, maxY) = rangoScrollVerticalPx(layout, viewportAltoPx)
        val totalSpan = viewportAltoPx + (maxY - minY)
        return if (totalSpan <= 1f) 1f else (viewportAltoPx / totalSpan).coerceIn(0.08f, 1f)
    }

    /** Progreso `0f` = extremo izquierdo, `1f` = extremo derecho. */
    fun progresoScrollHorizontal(layout: LayoutDocumentoDesktop, viewportAnchoPx: Float): Float {
        val (minX, maxX) = rangoScrollHorizontalPx(layout, viewportAnchoPx)
        val rango = maxX - minX
        if (rango <= 1f) return 0f
        return ((maxX - offsetXPx) / rango).coerceIn(0f, 1f)
    }

    /** Progreso `0f` = inicio superior, `1f` = final inferior. */
    fun progresoScrollVertical(layout: LayoutDocumentoDesktop, viewportAltoPx: Float): Float {
        val (minY, maxY) = rangoScrollVerticalPx(layout, viewportAltoPx)
        val rango = maxY - minY
        if (rango <= 1f) return 0f
        return ((maxY - offsetYPx) / rango).coerceIn(0f, 1f)
    }

    fun fijarProgresoScrollHorizontal(progreso: Float, layout: LayoutDocumentoDesktop, viewportAnchoPx: Float) {
        val (minX, maxX) = rangoScrollHorizontalPx(layout, viewportAnchoPx)
        offsetXPx = maxX - progreso.coerceIn(0f, 1f) * (maxX - minX)
    }

    fun fijarProgresoScrollVertical(progreso: Float, layout: LayoutDocumentoDesktop, viewportAltoPx: Float) {
        val (minY, maxY) = rangoScrollVerticalPx(layout, viewportAltoPx)
        offsetYPx = maxY - progreso.coerceIn(0f, 1f) * (maxY - minY)
    }

    fun acotarScroll(layout: LayoutDocumentoDesktop, viewportAnchoPx: Float, viewportAltoPx: Float) {
        val (minX, maxX) = rangoScrollHorizontalPx(layout, viewportAnchoPx)
        offsetXPx = offsetXPx.coerceIn(minX, maxX)

        val (minY, maxY) = rangoScrollVerticalPx(layout, viewportAltoPx)
        offsetYPx = offsetYPx.coerceIn(minY, maxY)
    }

    companion object {
        const val ZOOM_MIN = 1.20f
        const val ZOOM_MAX = 10.0f
        /** `16dp` margen cápsula + `46dp` altura cápsula + `10dp` respiro limpio = `72dp` (`ESPECIFICACION_DISENO.md` §2.1). */
        const val MARGEN_SUPERIOR_DESFIJADA_DP = 72f
        /** `72dp` inicio barra fijada + `54dp` altura barra + `10dp` respiro limpio = `136dp` (`ESPECIFICACION_DISENO.md` §2.1). */
        const val MARGEN_SUPERIOR_FIJADA_DP = 136f
    }
}

/** Estado del cursor hover / borrador sobre el lienzo. */
data class EstadoCursorLienzo(
    val visible: Boolean = false,
    val xPx: Float = 0f,
    val yPx: Float = 0f,
    val radioPx: Float = 6f,
    val esBorrador: Boolean = false,
    val modoTablet2en1: Boolean = false,
)

/**
 * Lienzo GPU Skia nativo de Apuntes Windows (`W3.1`):
 * - Capa seca: teselas `512 × 512 px` desde [CacheTeselasSkia] + [IndiceEspacialDocumento].
 * - Capa húmeda: trazo en vivo GPU vía [MotorTrazoSkia].
 * - Cursor de precisión en hover (`3 dp` en Modo 2-en-1; anillo al grosor real en Modo Escritorio).
 */
@Composable
fun LienzoDesktop(
    documento: Documento,
    layout: LayoutDocumentoDesktop,
    camara: CamaraLienzoDesktop,
    indiceEspacial: IndiceEspacialDocumento,
    cacheTeselas: CacheTeselasSkia,
    obtenerTrazoHumedo: () -> TrazoHumedoActivo?,
    obtenerCursor: () -> EstadoCursorLienzo,
    obtenerImagenSeleccionada: () -> EstadoImagenSeleccionada? = { null },
    obtenerOverlaysAvanzados: () -> OverlaysAvanzadosLienzo = { OverlaysAvanzadosLienzo() },
    motorInstrumentos: MotorInstrumentosDesktop? = null,
    archivoBgPdf: File? = null,
    archivoXoppReferencia: File? = null,
    modoNoche: Boolean,
    versionRenderState: State<Long>,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        // IMPORTANTE: leer el State y los getters de trazo húmedo / cursor DENTRO del bloque
        // DrawScope garantiza 0 retraso al escribir y redibujado inmediato en cada frame GPU.
        val renderVersion = versionRenderState.value
        if (renderVersion < 0L) return@Canvas
        val trazoHumedo = obtenerTrazoHumedo()
        val cursor = obtenerCursor()
        val imgSel = obtenerImagenSeleccionada()
        val overlays = obtenerOverlaysAvanzados()
        val ocultarFondo = overlays.ocultarFondo
        val recolorearPdfNoche = overlays.recolorearPdfNoche
        val aplicarFiltroPdfNoche = modoNoche && recolorearPdfNoche && !ocultarFondo

        val skia = drawContext.canvas.nativeCanvas
        val vpW = size.width
        val vpH = size.height
        val pxPorPt = camara.pxPorPt
        val zoomBucket = cacheTeselas.bucketParaEscala(pxPorPt)
        val pxPorPtBucket = cacheTeselas.escalaParaBucket(zoomBucket)
        val tamanoTilePt = CacheTeselasSkia.TAMANO_TESELA_PX / pxPorPtBucket
        val radioEsquinaPx = 14.dp.toPx()

        val (visDocLeft, visDocTop) = camara.pantallaADocPt(0f, 0f)
        val (visDocRight, visDocBottom) = camara.pantallaADocPt(vpW, vpH)

        for (marco in layout.marcos) {
            if (marco.bottomPt < visDocTop - 40f || marco.topPt > visDocBottom + 40f) continue
            val pagina = documento.paginas.getOrNull(marco.paginaIndice) ?: continue

            val pLeftPx = marco.leftPt * pxPorPt + camara.offsetXPx
            val pTopPx = marco.topPt * pxPorPt + camara.offsetYPx
            val pRightPx = marco.rightPt * pxPorPt + camara.offsetXPx
            val pBottomPx = marco.bottomPt * pxPorPt + camara.offsetYPx
            val pageRectPx = Rect.makeLTRB(pLeftPx, pTopPx, pRightPx, pBottomPx)
            val pageRRect = RRect.makeLTRB(pLeftPx, pTopPx, pRightPx, pBottomPx, radioEsquinaPx)

            // Sombra ambiental suave de hoja de papel sobre desk
            Paint().use { pSombra ->
                pSombra.isAntiAlias = true
                pSombra.mode = PaintMode.FILL
                pSombra.color = if (modoNoche) 0x55000000 else 0x161E1B16
                skia.drawRRect(
                    RRect.makeLTRB(pLeftPx, pTopPx + 3f, pRightPx, pBottomPx + 6f, radioEsquinaPx),
                    pSombra,
                )
            }

            skia.save()
            skia.clipRRect(pageRRect, true)

            // Fondo base inmediato mientras cargan teselas
            val colorPapelVisual = when (val f = pagina.fondo) {
                is FondoPagina.Solido -> RenderizadorFondoSkia.resolverColorPapelVisual(f.colorArgb, modoNoche)
                is FondoPagina.Pdf -> when {
                    ocultarFondo -> if (modoNoche) RenderizadorFondoSkia.COLOR_PAPEL_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
                    aplicarFiltroPdfNoche -> RenderizadorFondoSkia.COLOR_PAPEL_NOCHE_ARGB
                    modoNoche -> RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
                    else -> 0xFFFFFFFF.toInt()
                }
                else -> if (modoNoche) RenderizadorFondoSkia.COLOR_PAPEL_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
            }
            Paint().use { pPapel ->
                pPapel.mode = PaintMode.FILL
                pPapel.color = colorPapelVisual
                skia.drawRect(pageRectPx, pPapel)
            }

            val fondoPdfPagina = if (ocultarFondo) null else pagina.fondo as? FondoPagina.Pdf
            val pdfFilePagina = if (fondoPdfPagina != null) {
                RenderizadorPdfDesktop.resolverPdfParaFondo(fondoPdfPagina, archivoBgPdf, archivoXoppReferencia)
            } else {
                null
            }
            val previewPdfRapido = if (fondoPdfPagina != null && pdfFilePagina != null) {
                RenderizadorPdfDesktop.obtenerPreviewRapidoCacheado(
                    pdfFilePagina,
                    fondoPdfPagina.pageNo,
                    if (aplicarFiltroPdfNoche) false else modoNoche,
                )
            } else {
                null
            }
            val recolorearTintaPagina = if (ocultarFondo) {
                modoNoche
            } else {
                RenderizadorFondoSkia.debeRecolorearTintaOscura(pagina.fondo, modoNoche, recolorearPdfNoche)
            }

            // Teselas visibles de la página
            val locLeft = max(0f, visDocLeft - marco.leftPt)
            val locTop = max(0f, visDocTop - marco.topPt)
            val locRight = min(pagina.width, visDocRight - marco.leftPt)
            val locBottom = min(pagina.height, visDocBottom - marco.topPt)

            if (locRight > locLeft && locBottom > locTop) {
                val rango = CacheTeselasSkia.rangoTeselasVisibles(
                    pagina, locLeft, locTop, locRight, locBottom, pxPorPtBucket,
                )
                for (ty in rango[1]..rango[3]) {
                    for (tx in rango[0]..rango[2]) {
                        val clave = ClaveTeselaSkia(
                            paginaIndice = marco.paginaIndice,
                            zoomBucket = zoomBucket,
                            tileX = tx,
                            tileY = ty,
                            modoNoche = modoNoche,
                            recolorearPdfNoche = recolorearPdfNoche,
                            ocultarFondo = ocultarFondo,
                        )
                        val tileImg = cacheTeselas.obtener(clave)
                        val tLeftPt = tx * tamanoTilePt
                        val tTopPt = ty * tamanoTilePt
                        val tRightPt = min(pagina.width, tLeftPt + tamanoTilePt)
                        val tBottomPt = min(pagina.height, tTopPt + tamanoTilePt)

                        if (tileImg != null) {
                            val dst = Rect.makeLTRB(
                                (marco.leftPt + tLeftPt) * pxPorPt + camara.offsetXPx,
                                (marco.topPt + tTopPt) * pxPorPt + camara.offsetYPx,
                                (marco.leftPt + tRightPt) * pxPorPt + camara.offsetXPx,
                                (marco.topPt + tBottomPt) * pxPorPt + camara.offsetYPx,
                            )
                            val srcTile = Rect.makeWH(tileImg.width.toFloat(), tileImg.height.toFloat())
                            skia.drawImageRect(tileImg, srcTile, dst, SamplingMode.LINEAR, null, true)
                        } else {
                            // Solicitar tesela en background y renderizar al vuelo (cero parpadeo en Undo/Redo/Zoom)
                            cacheTeselas.solicitarAsync(
                                clave = clave,
                                documento = documento,
                                indiceEspacial = indiceEspacial,
                                archivoBgPdf = archivoBgPdf,
                                archivoXoppReferencia = archivoXoppReferencia,
                            )
                            val dst = Rect.makeLTRB(
                                (marco.leftPt + tLeftPt) * pxPorPt + camara.offsetXPx,
                                (marco.topPt + tTopPt) * pxPorPt + camara.offsetYPx,
                                (marco.leftPt + tRightPt) * pxPorPt + camara.offsetXPx,
                                (marco.topPt + tBottomPt) * pxPorPt + camara.offsetYPx,
                            )
                            if (previewPdfRapido != null && !previewPdfRapido.isClosed && pagina.width > 1f && pagina.height > 1f) {
                                val src = Rect.makeLTRB(
                                    (tLeftPt / pagina.width) * previewPdfRapido.width,
                                    (tTopPt / pagina.height) * previewPdfRapido.height,
                                    (tRightPt / pagina.width) * previewPdfRapido.width,
                                    (tBottomPt / pagina.height) * previewPdfRapido.height,
                                )
                                if (aplicarFiltroPdfNoche) {
                                    Paint().use { pFiltro ->
                                        pFiltro.colorFilter = RenderizadorFondoSkia.crearFiltroRecoloracionPdfNoche()
                                        skia.drawImageRect(previewPdfRapido, src, dst, SamplingMode.LINEAR, pFiltro, true)
                                    }
                                } else {
                                    skia.drawImageRect(previewPdfRapido, src, dst, SamplingMode.LINEAR, null, true)
                                }
                            }
                            skia.save()
                            skia.translate(pLeftPx, pTopPx)
                            skia.scale(pxPorPt, pxPorPt)
                            val region = RectanguloPt(tLeftPt, tTopPt, tRightPt, tBottomPt)
                            skia.clipRect(Rect.makeLTRB(tLeftPt, tTopPt, tRightPt, tBottomPt))
                            if (!ocultarFondo) {
                                (pagina.fondo as? FondoPagina.Solido)?.let { fSol ->
                                    RenderizadorFondoSkia.dibujarFondoSolido(
                                        canvas = skia,
                                        pagina = pagina,
                                        fondo = fSol,
                                        regionPt = region,
                                        pxPorPt = pxPorPt,
                                        modoNoche = modoNoche,
                                        pintarRellenoPapel = false,
                                    )
                                }
                            }
                            val capasVisibles = BooleanArray(pagina.capas.size) { idx -> pagina.capas[idx].visible }
                            val regExp = RectanguloPt(region.left - 8f, region.top - 8f, region.right + 8f, region.bottom + 8f)
                            val visibles = indiceEspacial.obtenerPagina(marco.paginaIndice)
                                ?.consultarRect(regExp, capasVisibles = capasVisibles)
                                ?: emptyList()
                            if (visibles.size <= 450) {
                                for (el in visibles) {
                                    MotorTrazoSkia.dibujarElemento(
                                        canvas = skia,
                                        elemento = el,
                                        pxPorPt = pxPorPt,
                                        modoNoche = modoNoche,
                                        recolorearTintaOscura = recolorearTintaPagina,
                                        colorPapelVisualArgb = colorPapelVisual,
                                    )
                                }
                            }
                            skia.restore()
                        }
                    }
                }
            }

            // Capa húmeda GPU en vivo (trazo actual sobre la página)
            if (trazoHumedo != null && trazoHumedo.paginaIndice == marco.paginaIndice) {
                skia.save()
                skia.translate(pLeftPx, pTopPx)
                skia.scale(pxPorPt, pxPorPt)
                MotorTrazoSkia.dibujarTrazoHumedo(
                    canvas = skia,
                    humedo = trazoHumedo,
                    pxPorPt = pxPorPt,
                    modoNoche = modoNoche,
                    recolorearTintaOscura = recolorearTintaPagina,
                    colorPapelVisualArgb = colorPapelVisual,
                )
                skia.restore()
            }

            // Vista previa GPU de Formas geométricas y nodos de Spline (`W6.1`)
            val formaViva = overlays.formaViva
            if (formaViva != null && formaViva.paginaIndice == marco.paginaIndice) {
                skia.save()
                skia.translate(pLeftPx, pTopPx)
                skia.scale(pxPorPt, pxPorPt)
                for (tr in formaViva.trazos) {
                    MotorTrazoSkia.dibujarTrazo(
                        canvas = skia,
                        trazo = tr,
                        pxPorPt = pxPorPt,
                        modoNoche = modoNoche,
                        recolorearTintaOscura = recolorearTintaPagina,
                        colorPapelVisualArgb = colorPapelVisual,
                    )
                }
                if (formaViva.nodosSplinePt.isNotEmpty()) {
                    val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                    val fillNodo = if (modoNoche) 0xFF212328.toInt() else 0xFFFCFBF8.toInt()
                    val rNodo = (4.5f / pxPorPt).coerceIn(2.2f, 8f)
                    Paint().use { pFill ->
                        pFill.isAntiAlias = true
                        pFill.mode = PaintMode.FILL
                        pFill.color = fillNodo
                        Paint().use { pStroke ->
                            pStroke.isAntiAlias = true
                            pStroke.mode = PaintMode.STROKE
                            pStroke.strokeWidth = (1.6f / pxPorPt).coerceIn(0.8f, 3f)
                            pStroke.color = accentArgb
                            for ((nx, ny) in formaViva.nodosSplinePt) {
                                skia.drawCircle(nx, ny, rNodo, pFill)
                                skia.drawCircle(nx, ny, rNodo, pStroke)
                            }
                        }
                    }
                }
                skia.restore()
            }

            // Guía interactiva de Espacio Vertical (`W6.1`)
            val vspace = overlays.espacioVertical
            if (vspace != null && vspace.paginaIndice == marco.paginaIndice) {
                val yCortePx = pTopPx + vspace.yCortePt * pxPorPt
                val yActualPx = pTopPx + vspace.yActualPt * pxPorPt
                val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                val bandaArgb = if (modoNoche) 0x265AA9FF else 0x1A007AFF
                Paint().use { pBand ->
                    pBand.mode = PaintMode.FILL
                    pBand.color = bandaArgb
                    skia.drawRect(Rect.makeLTRB(pLeftPx, min(yCortePx, yActualPx), pRightPx, max(yCortePx, yActualPx)), pBand)
                }
                Paint().use { pDash ->
                    pDash.isAntiAlias = true
                    pDash.mode = PaintMode.STROKE
                    pDash.strokeWidth = 1.6.dp.toPx()
                    pDash.color = accentArgb
                    pDash.pathEffect = PathEffect.makeDash(floatArrayOf(7.dp.toPx(), 4.dp.toPx()), 0f)
                    skia.drawLine(pLeftPx, yCortePx, pRightPx, yCortePx, pDash)
                }
                Paint().use { pSolid ->
                    pSolid.isAntiAlias = true
                    pSolid.mode = PaintMode.STROKE
                    pSolid.strokeWidth = 2.dp.toPx()
                    pSolid.color = accentArgb
                    skia.drawLine(pLeftPx, yActualPx, pRightPx, yActualPx, pSolid)
                }
                // Píldora en vivo con desplazamiento en cm
                val signo = if (vspace.deltaCm >= 0f) "+" else "−"
                val textoCm = String.format(Locale.US, "%s%.1f cm", signo, kotlin.math.abs(vspace.deltaCm))
                val cxPill = (pLeftPx + pRightPx) * 0.5f
                val cyPill = yActualPx - 18.dp.toPx()
                val pillW = 68.dp.toPx()
                val pillH = 22.dp.toPx()
                Paint().use { pPill ->
                    pPill.isAntiAlias = true
                    pPill.color = accentArgb
                    skia.drawRRect(RRect.makeLTRB(cxPill - pillW * 0.5f, cyPill - pillH * 0.5f, cxPill + pillW * 0.5f, cyPill + pillH * 0.5f, pillH * 0.5f), pPill)
                }
                val tf = FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.BOLD)
                    ?: FontMgr.default.matchFamilyStyle(null, FontStyle.BOLD)
                Font(tf, 11.dp.toPx()).use { fnt ->
                    Paint().use { pTxt ->
                        pTxt.isAntiAlias = true
                        pTxt.color = 0xFFFFFFFF.toInt()
                        val wTxt = fnt.measureTextWidth(textoCm)
                        skia.drawString(textoCm, cxPill - wTxt * 0.5f, cyPill + 4.dp.toPx(), fnt, pTxt)
                    }
                }
            }

            // Gesto de captura Lazo / Rectángulo en vivo (`W6.1`)
            val gestoSel = overlays.gestoSeleccion
            if (gestoSel != null && gestoSel.paginaIndice == marco.paginaIndice) {
                val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                val fillArgb = if (modoNoche) 0x245AA9FF else 0x18007AFF
                if (gestoSel.modo == ModoSeleccion.LAZO && gestoSel.poligonoPt.size >= 4) {
                    Path().use { path ->
                        val pts = gestoSel.poligonoPt
                        path.moveTo(pLeftPx + pts[0] * pxPorPt, pTopPx + pts[1] * pxPorPt)
                        var i = 2
                        while (i + 1 < pts.size) {
                            path.lineTo(pLeftPx + pts[i] * pxPorPt, pTopPx + pts[i + 1] * pxPorPt)
                            i += 2
                        }
                        path.closePath()
                        Paint().use { pf ->
                            pf.isAntiAlias = true
                            pf.mode = PaintMode.FILL
                            pf.color = fillArgb
                            skia.drawPath(path, pf)
                        }
                        Paint().use { ps ->
                            ps.isAntiAlias = true
                            ps.mode = PaintMode.STROKE
                            ps.strokeWidth = 1.6.dp.toPx()
                            ps.color = accentArgb
                            ps.pathEffect = PathEffect.makeDash(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                            skia.drawPath(path, ps)
                        }
                    }
                } else if (gestoSel.modo == ModoSeleccion.RECTANGULO && gestoSel.rectPt != null) {
                    val r = gestoSel.rectPt
                    val rectPx = Rect.makeLTRB(
                        pLeftPx + r.left * pxPorPt,
                        pTopPx + r.top * pxPorPt,
                        pLeftPx + r.right * pxPorPt,
                        pTopPx + r.bottom * pxPorPt,
                    )
                    Paint().use { pf ->
                        pf.mode = PaintMode.FILL
                        pf.color = fillArgb
                        skia.drawRect(rectPx, pf)
                    }
                    Paint().use { ps ->
                        ps.isAntiAlias = true
                        ps.mode = PaintMode.STROKE
                        ps.strokeWidth = 1.6.dp.toPx()
                        ps.color = accentArgb
                        ps.pathEffect = PathEffect.makeDash(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                        skia.drawRect(rectPx, ps)
                    }
                }
            }

            // Puntero láser efímero GPU (`fadeOut = 550 ms`)
            val ptsLaserPag = overlays.puntosLaser.filter { it.paginaIndice == marco.paginaIndice }
            if (ptsLaserPag.isNotEmpty()) {
                val ahora = overlays.ahoraLaserMs
                val dur = EditorDesktopViewModel.DURACION_LASER_MS.toFloat()
                Paint().use { pGlow ->
                    pGlow.isAntiAlias = true
                    pGlow.mode = PaintMode.STROKE
                    pGlow.strokeCap = PaintStrokeCap.ROUND
                    Paint().use { pCore ->
                        pCore.isAntiAlias = true
                        pCore.mode = PaintMode.STROKE
                        pCore.strokeCap = PaintStrokeCap.ROUND
                        for (i in 1 until ptsLaserPag.size) {
                            val a = ptsLaserPag[i - 1]
                            val b = ptsLaserPag[i]
                            val edad = (ahora - b.tiempoMs).coerceAtLeast(0L)
                            val vida = (1f - edad / dur).coerceIn(0f, 1f)
                            if (vida <= 0.01f || (b.tiempoMs - a.tiempoMs) > 120L) continue
                            val ax = pLeftPx + a.xPt * pxPorPt
                            val ay = pTopPx + a.yPt * pxPorPt
                            val bx = pLeftPx + b.xPt * pxPorPt
                            val by = pTopPx + b.yPt * pxPorPt
                            pGlow.strokeWidth = (9.dp.toPx() * vida).coerceAtLeast(2f)
                            pGlow.color = (((vida * 130f).toInt().coerceIn(0, 255)) shl 24) or 0xFF2D3A
                            skia.drawLine(ax, ay, bx, by, pGlow)
                            pCore.strokeWidth = (3.dp.toPx() * vida).coerceAtLeast(1f)
                            pCore.color = (((vida * 245f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                            skia.drawLine(ax, ay, bx, by, pCore)
                        }
                    }
                }
            }

            skia.restore()

            // Borde sutil hairline alrededor de la hoja
            Paint().use { pBorde ->
                pBorde.isAntiAlias = true
                pBorde.mode = PaintMode.STROKE
                pBorde.strokeWidth = 1f
                pBorde.color = if (modoNoche) 0x1FFFFFFF else 0x181D1F24
                skia.drawRRect(pageRRect, pBorde)
            }

            // Fichas/píldoras de audio sincronizado clicables en 1 clic sobre la hoja (`F5.A10`)
            if (overlays.marcadoresAudio.isNotEmpty()) {
                val marcadoresPag = overlays.marcadoresAudio.filter { it.paginaIndice == marco.paginaIndice }
                if (marcadoresPag.isNotEmpty()) {
                    val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                    val fondoPillArgb = if (modoNoche) 0xEB222429.toInt() else 0xF5FCFBF8.toInt()
                    val fondoActivoArgb = if (modoNoche) 0x385AA9FF else 0x1F007AFF
                    val fondoBadgeIdleArgb = if (modoNoche) 0x335AA9FF else 0x22007AFF
                    val sombraPillArgb = if (modoNoche) 0x52000000 else 0x1E1D1F24
                    val textoInkArgb = if (modoNoche) 0xFFEAE8E3.toInt() else 0xFF1D1F24.toInt()
                    val textoMutedArgb = if (modoNoche) 0xFF9A9CA3.toInt() else 0xFF6B6F76.toInt()
                    val altoPill = 42.dp.toPx()
                    val radioPill = altoPill * 0.5f
                    val radioBadge = 13.5.dp.toPx()
                    val tfAudio = FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.BOLD)
                        ?: FontMgr.default.matchFamilyStyle(null, FontStyle.BOLD)

                    Font(tfAudio, 14.dp.toPx()).use { fnt ->
                        Paint().use { pFill ->
                            pFill.isAntiAlias = true
                            pFill.mode = PaintMode.FILL
                            Paint().use { pStroke ->
                                pStroke.isAntiAlias = true
                                pStroke.mode = PaintMode.STROKE
                                pStroke.strokeWidth = 1.4.dp.toPx()
                                for (m in marcadoresPag) {
                                    val repEste = overlays.audioReproduciendoActivo &&
                                        overlays.archivoAudioReproduciendo.equals(m.archivo, ignoreCase = true)
                                    val esResaltado = overlays.resalteAudioIntensidad > 0.005f &&
                                        (
                                            (overlays.resalteAudioElementoId != null && overlays.resalteAudioElementoId == m.elementoId) ||
                                                (overlays.resalteAudioElementoId == null && overlays.resalteAudioArchivo.equals(m.archivo, ignoreCase = true))
                                            )
                                    val pulso = if (esResaltado) overlays.resalteAudioIntensidad else 0f
                                    val textoPill = m.etiqueta.ifBlank { "Audio" }
                                    val wTxt = fnt.measureTextWidth(textoPill)
                                    val anchoPill = max(128.dp.toPx(), wTxt + 54.dp.toPx())
                                    val ax = pLeftPx + m.xPt * pxPorPt - 6.dp.toPx()
                                    val ay = pTopPx + m.yPt * pxPorPt - altoPill * 0.5f

                                    // Halo sutil pulsante al ubicar desde el Índice de Audios (`F5.A12`)
                                    if (pulso > 0.005f) {
                                        val exp = (2.dp.toPx() + 7.dp.toPx() * pulso)
                                        val rrHalo = RRect.makeLTRB(
                                            ax - exp,
                                            ay - exp,
                                            ax + anchoPill + exp,
                                            ay + altoPill + exp,
                                            radioPill + exp,
                                        )
                                        val alphaHalo = ((pulso * 0.55f) * 255f).toInt().coerceIn(0, 255)
                                        pStroke.strokeWidth = 2.4.dp.toPx()
                                        pStroke.color = (alphaHalo shl 24) or (accentArgb and 0x00FFFFFF)
                                        skia.drawRRect(rrHalo, pStroke)
                                    }

                                    pFill.color = sombraPillArgb
                                    skia.drawRRect(
                                        RRect.makeLTRB(ax, ay + 2.dp.toPx(), ax + anchoPill, ay + altoPill + 2.dp.toPx(), radioPill),
                                        pFill,
                                    )

                                    val rr = RRect.makeLTRB(ax, ay, ax + anchoPill, ay + altoPill, radioPill)
                                    pFill.color = fondoPillArgb
                                    skia.drawRRect(rr, pFill)
                                    if (repEste) {
                                        pFill.color = fondoActivoArgb
                                        skia.drawRRect(rr, pFill)
                                    } else if (pulso > 0.005f) {
                                        val alphaTint = ((pulso * 0.22f) * 255f).toInt().coerceIn(0, 255)
                                        pFill.color = (alphaTint shl 24) or (accentArgb and 0x00FFFFFF)
                                        skia.drawRRect(rr, pFill)
                                    }

                                    pStroke.strokeWidth = (1.4f + 0.9f * pulso).dp.toPx()
                                    pStroke.color = when {
                                        repEste || pulso > 0.15f -> accentArgb
                                        m.disponibleEnDisco -> (accentArgb and 0x00FFFFFF) or 0x7A000000
                                        else -> (textoMutedArgb and 0x00FFFFFF) or 0x66000000
                                    }
                                    skia.drawRRect(rr, pStroke)

                                    val badgeCx = ax + 7.5.dp.toPx() + radioBadge
                                    val badgeCy = ay + altoPill * 0.5f
                                    pFill.color = when {
                                        repEste -> accentArgb
                                        m.disponibleEnDisco -> fondoBadgeIdleArgb
                                        else -> (textoMutedArgb and 0x00FFFFFF) or 0x26000000
                                    }
                                    skia.drawCircle(badgeCx, badgeCy, radioBadge, pFill)

                                    pFill.color = when {
                                        repEste -> 0xFFFFFFFF.toInt()
                                        m.disponibleEnDisco -> accentArgb
                                        else -> textoMutedArgb
                                    }
                                    if (repEste) {
                                        val barW = 3.2.dp.toPx()
                                        val barH = 11.dp.toPx()
                                        val gap = 2.4.dp.toPx()
                                        val rBar = 1.2.dp.toPx()
                                        skia.drawRRect(
                                            RRect.makeLTRB(badgeCx - gap * 0.5f - barW, badgeCy - barH * 0.5f, badgeCx - gap * 0.5f, badgeCy + barH * 0.5f, rBar),
                                            pFill,
                                        )
                                        skia.drawRRect(
                                            RRect.makeLTRB(badgeCx + gap * 0.5f, badgeCy - barH * 0.5f, badgeCx + gap * 0.5f + barW, badgeCy + barH * 0.5f, rBar),
                                            pFill,
                                        )
                                    } else {
                                        Path().use { tri ->
                                            val rTri = 5.4.dp.toPx()
                                            tri.moveTo(badgeCx - rTri * 0.55f, badgeCy - rTri)
                                            tri.lineTo(badgeCx + rTri * 1.05f, badgeCy)
                                            tri.lineTo(badgeCx - rTri * 0.55f, badgeCy + rTri)
                                            tri.closePath()
                                            skia.drawPath(tri, pFill)
                                        }
                                    }

                                    pFill.color = when {
                                        repEste -> accentArgb
                                        m.disponibleEnDisco -> textoInkArgb
                                        else -> textoMutedArgb
                                    }
                                    skia.drawString(textoPill, badgeCx + radioBadge + 9.dp.toPx(), badgeCy + 5.dp.toPx(), fnt, pFill)
                                }
                            }
                        }
                    }
                }
            }

            // Caja de transformación «Papel Calmo» de Selección Avanzada (4 esquinas + manija superior ↻)
            val selAct = overlays.seleccionActiva
            if (selAct != null && selAct.paginaIndice == marco.paginaIndice && !selAct.estaVacia) {
                val caja = selAct.cajaPt
                val sL = (marco.leftPt + caja.left) * pxPorPt + camara.offsetXPx
                val sT = (marco.topPt + caja.top) * pxPorPt + camara.offsetYPx
                val sR = (marco.leftPt + caja.right) * pxPorPt + camara.offsetXPx
                val sB = (marco.topPt + caja.bottom) * pxPorPt + camara.offsetYPx
                val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                val fillManija = if (modoNoche) 0xFF212328.toInt() else 0xFFFCFBF8.toInt()

                Paint().use { pSel ->
                    pSel.isAntiAlias = true
                    pSel.mode = PaintMode.STROKE
                    pSel.strokeWidth = 1.65.dp.toPx()
                    pSel.color = accentArgb
                    pSel.pathEffect = PathEffect.makeDash(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                    skia.drawRect(Rect.makeLTRB(sL, sT, sR, sB), pSel)
                }

                // Tallo + manija superior circular `↻` de rotación
                val rotX = (sL + sR) * 0.5f
                val rotY = sT - 26.dp.toPx()
                val rRot = 10.dp.toPx()
                Paint().use { pStem ->
                    pStem.isAntiAlias = true
                    pStem.mode = PaintMode.STROKE
                    pStem.strokeWidth = 1.5.dp.toPx()
                    pStem.color = accentArgb
                    skia.drawLine(rotX, sT, rotX, rotY + rRot, pStem)
                }
                Paint().use { pFill ->
                    pFill.isAntiAlias = true
                    pFill.mode = PaintMode.FILL
                    pFill.color = fillManija
                    Paint().use { pStroke ->
                        pStroke.isAntiAlias = true
                        pStroke.mode = PaintMode.STROKE
                        pStroke.strokeWidth = 1.8.dp.toPx()
                        pStroke.color = accentArgb
                        // 4 esquinas de escala
                        val rManija = 6.dp.toPx()
                        for ((cx, cy) in arrayOf(sL to sT, sR to sT, sL to sB, sR to sB)) {
                            skia.drawCircle(cx, cy, rManija, pFill)
                            skia.drawCircle(cx, cy, rManija, pStroke)
                        }
                        // Manija rotación `↻`
                        skia.drawCircle(rotX, rotY, rRot, pFill)
                        skia.drawCircle(rotX, rotY, rRot, pStroke)
                        val rArc = 4.5.dp.toPx()
                        skia.drawArc(rotX - rArc, rotY - rArc, rotX + rArc, rotY + rArc, -55f, 275f, false, pStroke)
                    }
                }
            }

            // Marco de selección + 4 manijas circulares «Papel Calmo» sobre imagen seleccionada
            if (imgSel != null && imgSel.paginaIndice == marco.paginaIndice) {
                val iL = (marco.leftPt + imgSel.leftPt) * pxPorPt + camara.offsetXPx
                val iT = (marco.topPt + imgSel.topPt) * pxPorPt + camara.offsetYPx
                val iR = (marco.leftPt + imgSel.rightPt) * pxPorPt + camara.offsetXPx
                val iB = (marco.topPt + imgSel.bottomPt) * pxPorPt + camara.offsetYPx
                val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                val fillManijaArgb = if (modoNoche) 0xFF212328.toInt() else 0xFFFCFBF8.toInt()

                Paint().use { pSel ->
                    pSel.isAntiAlias = true
                    pSel.mode = PaintMode.STROKE
                    pSel.strokeWidth = 1.75.dp.toPx()
                    pSel.color = accentArgb
                    pSel.pathEffect = PathEffect.makeDash(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                    skia.drawRect(Rect.makeLTRB(iL, iT, iR, iB), pSel)
                }

                val rManija = 6.5.dp.toPx()
                val esquinas = arrayOf(iL to iT, iR to iT, iL to iB, iR to iB)
                Paint().use { pFill ->
                    pFill.isAntiAlias = true
                    pFill.mode = PaintMode.FILL
                    pFill.color = fillManijaArgb
                    Paint().use { pStroke ->
                        pStroke.isAntiAlias = true
                        pStroke.mode = PaintMode.STROKE
                        pStroke.strokeWidth = 2.dp.toPx()
                        pStroke.color = accentArgb
                        for ((cx, cy) in esquinas) {
                            skia.drawCircle(cx, cy, rManija, pFill)
                            skia.drawCircle(cx, cy, rManija, pStroke)
                        }
                    }
                }
            }
        }

        // Instrumento geométrico directo (Regla / Escuadra / Compás) por encima de la hoja
        motorInstrumentos?.dibujarEnSkia(skia, camara, modoNoche)

        // Cursor de precisión en hover / borrador
        if (cursor.visible) {
            Paint().use { pCur ->
                pCur.isAntiAlias = true
                if (cursor.esBorrador) {
                    pCur.mode = PaintMode.FILL
                    pCur.color = if (modoNoche) 0x26FF6961 else 0x22C0392B
                    skia.drawCircle(cursor.xPx, cursor.yPx, cursor.radioPx.coerceAtLeast(6f), pCur)
                    pCur.mode = PaintMode.STROKE
                    pCur.strokeWidth = 1.5f
                    pCur.color = if (modoNoche) 0xCCFF6961.toInt() else 0xCCC0392B.toInt()
                    skia.drawCircle(cursor.xPx, cursor.yPx, cursor.radioPx.coerceAtLeast(6f), pCur)
                } else if (cursor.modoTablet2en1) {
                    // Punto minimalista discreto 3dp en 2-en-1
                    pCur.mode = PaintMode.FILL
                    pCur.color = if (modoNoche) 0xAA5AA9FF.toInt() else 0xAA007AFF.toInt()
                    skia.drawCircle(cursor.xPx, cursor.yPx, 1.8.dp.toPx(), pCur)
                } else {
                    // Anillo de precisión al diámetro real en Modo Escritorio (tableta gráfica)
                    val r = cursor.radioPx.coerceIn(3f, 64f)
                    pCur.mode = PaintMode.STROKE
                    pCur.strokeWidth = 1.35f
                    pCur.color = if (modoNoche) 0xCC5AA9FF.toInt() else 0xCC007AFF.toInt()
                    skia.drawCircle(cursor.xPx, cursor.yPx, r, pCur)
                    pCur.mode = PaintMode.FILL
                    skia.drawCircle(cursor.xPx, cursor.yPx, 1.5f, pCur)
                }
            }
        }
    }
}
