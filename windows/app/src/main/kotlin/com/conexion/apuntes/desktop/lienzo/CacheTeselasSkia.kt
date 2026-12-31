package com.conexion.apuntes.desktop.lienzo

import com.conexion.apuntes.desktop.documento.RenderizadorPdfDesktop
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.motor.IndiceEspacialDocumento
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Clave inmutable de tesela `512 × 512 px` en la capa seca GPU Skia. */
data class ClaveTeselaSkia(
    val paginaIndice: Int,
    val zoomBucket: Int,
    val tileX: Int,
    val tileY: Int,
    val modoNoche: Boolean,
    val recolorearPdfNoche: Boolean = false,
    val ocultarFondo: Boolean = false,
)

/**
 * Caché LRU de teselas `512 × 512 px` (`org.jetbrains.skia.Image`) para renderizado fluido
 * en Windows con documentos densos de 7,000+ trazos y zoom `0.15x–10x`.
 *
 * Consulta exclusivamente [IndiceEspacialDocumento] de `nucleo/` para dibujar solo los trazos
 * e imágenes visibles dentro de cada tesela, conservando su orden Z exacto.
 */
class CacheTeselasSkia(
    private val maxTeselas: Int = 96,
    private val onTeselaLista: () -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val lru: MutableMap<ClaveTeselaSkia, Image> = Collections.synchronizedMap(
        object : LinkedHashMap<ClaveTeselaSkia, Image>(maxTeselas + 16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ClaveTeselaSkia, Image>): Boolean {
                val expulsar = size > maxTeselas
                if (expulsar) {
                    try {
                        eldest.value.close()
                    } catch (_: Throwable) {
                    }
                }
                return expulsar
            }
        },
    )

    private val enProceso = ConcurrentHashMap.newKeySet<ClaveTeselaSkia>()
    private val versionesPagina = ConcurrentHashMap<Int, Int>()

    /** Cuantiza `pxPorPt` en buckets discretos (saltos ~1.25x) para evitar re-rasterizar en cada micro-zoom. */
    fun bucketParaEscala(pxPorPt: Float): Int {
        val clamped = pxPorPt.coerceIn(0.2f, 24f)
        return (ln(clamped.toDouble()) / ln(1.25)).roundToInt()
    }

    fun escalaParaBucket(zoomBucket: Int): Float =
        1.25.pow(zoomBucket.toDouble()).toFloat().coerceIn(0.2f, 24f)

    fun obtener(clave: ClaveTeselaSkia): Image? {
        val img = lru[clave]
        return if (img != null && !img.isClosed) img else null
    }

    /**
     * Solicita el renderizado asíncrono de [clave] si no está ya cacheada ni en proceso.
     */
    fun solicitarAsync(
        clave: ClaveTeselaSkia,
        documento: Documento,
        indiceEspacial: IndiceEspacialDocumento,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ) {
        if (obtener(clave) != null) return
        if (!enProceso.add(clave)) return

        val pagina = documento.paginas.getOrNull(clave.paginaIndice)
        if (pagina == null) {
            enProceso.remove(clave)
            return
        }
        val versionInicio = versionesPagina.getOrDefault(clave.paginaIndice, 0)

        scope.launch {
            try {
                val img = renderizarTeselaSincrona(
                    clave = clave,
                    pagina = pagina,
                    indiceEspacial = indiceEspacial,
                    archivoBgPdf = archivoBgPdf,
                    archivoXoppReferencia = archivoXoppReferencia,
                )
                if (img != null) {
                    val versionActual = versionesPagina.getOrDefault(clave.paginaIndice, 0)
                    if (versionActual == versionInicio) {
                        val previa = lru.put(clave, img)
                        if (previa != null && previa !== img) {
                            try {
                                previa.close()
                            } catch (_: Throwable) {
                            }
                        }
                        onTeselaLista()
                    } else {
                        try {
                            img.close()
                        } catch (_: Throwable) {
                        }
                    }
                }
                // Calentar preview rápido ligero de página PDF en segundo plano para futuros zooms sin parpadeo
                val fondoPdf = pagina.fondo as? FondoPagina.Pdf
                if (fondoPdf != null) {
                    val pdfFile = RenderizadorPdfDesktop.resolverPdfParaFondo(
                        fondo = fondoPdf,
                        archivoBgPdf = archivoBgPdf,
                        archivoXoppReferencia = archivoXoppReferencia,
                    )
                    if (pdfFile != null) {
                        RenderizadorPdfDesktop.asegurarPreviewRapido(
                            archivoPdf = pdfFile,
                            pageNo = fondoPdf.pageNo,
                            anchoPagPt = pagina.width,
                            altoPagPt = pagina.height,
                            modoNoche = if (clave.modoNoche && clave.recolorearPdfNoche) false else clave.modoNoche,
                        )
                    }
                }
            } finally {
                enProceso.remove(clave)
            }
        }
    }

    /** Renderiza síncronamente una tesela `512 × 512 px` (útil para tests, previews y fallback). */
    fun renderizarTeselaSincrona(
        clave: ClaveTeselaSkia,
        pagina: Pagina,
        indiceEspacial: IndiceEspacialDocumento,
        archivoBgPdf: File? = null,
        archivoXoppReferencia: File? = null,
    ): Image? {
        val pxPorPt = escalaParaBucket(clave.zoomBucket)
        val tamanoTilePt = TAMANO_TESELA_PX / pxPorPt
        val leftPt = clave.tileX * tamanoTilePt
        val topPt = clave.tileY * tamanoTilePt
        if (leftPt >= pagina.width || topPt >= pagina.height) return null

        val rightPt = min(pagina.width, leftPt + tamanoTilePt)
        val bottomPt = min(pagina.height, topPt + tamanoTilePt)
        val anchoPx = max(1, ceil((rightPt - leftPt) * pxPorPt).toInt().coerceAtMost(TAMANO_TESELA_PX))
        val altoPx = max(1, ceil((bottomPt - topPt) * pxPorPt).toInt().coerceAtMost(TAMANO_TESELA_PX))

        val surface = Surface.makeRasterN32Premul(anchoPx, altoPx)
        return try {
            val canvas = surface.canvas
            val region = RectanguloPt(leftPt, topPt, rightPt, bottomPt)
            val recolorearPdf = clave.modoNoche && clave.recolorearPdfNoche
            val colorPapelVisual = when (val f = pagina.fondo) {
                is FondoPagina.Solido -> RenderizadorFondoSkia.resolverColorPapelVisual(f.colorArgb, clave.modoNoche)
                is FondoPagina.Pdf -> when {
                    clave.ocultarFondo -> if (clave.modoNoche) RenderizadorFondoSkia.COLOR_PAPEL_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
                    recolorearPdf -> RenderizadorFondoSkia.COLOR_PAPEL_NOCHE_ARGB
                    clave.modoNoche -> RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
                    else -> 0xFFFFFFFF.toInt()
                }
                else -> if (clave.modoNoche) RenderizadorFondoSkia.COLOR_PAPEL_NOCHE_ARGB else RenderizadorFondoSkia.COLOR_PAPEL_CALIDO_ARGB
            }

            // Si el fondo es PDF y el fondo no está oculto, rasterizar exactamente esta tesela 512×512 en espacio píxel con PDFBox
            var fondoPdfDibujado = false
            val fondoPdf = if (clave.ocultarFondo) null else pagina.fondo as? FondoPagina.Pdf
            if (fondoPdf != null) {
                val pdfFile = RenderizadorPdfDesktop.resolverPdfParaFondo(
                    fondo = fondoPdf,
                    archivoBgPdf = archivoBgPdf,
                    archivoXoppReferencia = archivoXoppReferencia,
                )
                if (pdfFile != null) {
                    val pdfTile = RenderizadorPdfDesktop.renderizarTeselaPdf(
                        archivoPdf = pdfFile,
                        pageNo = fondoPdf.pageNo,
                        anchoPagXoppPt = pagina.width,
                        altoPagXoppPt = pagina.height,
                        leftPt = leftPt,
                        topPt = topPt,
                        anchoPx = anchoPx,
                        altoPx = altoPx,
                        pxPorPt = pxPorPt,
                        modoNoche = if (recolorearPdf) false else clave.modoNoche,
                    )
                    if (pdfTile != null) {
                        try {
                            if (recolorearPdf) {
                                org.jetbrains.skia.Paint().use { pFiltro ->
                                    pFiltro.colorFilter = RenderizadorFondoSkia.crearFiltroRecoloracionPdfNoche()
                                    canvas.drawImage(pdfTile, 0f, 0f, pFiltro)
                                }
                            } else {
                                canvas.drawImage(pdfTile, 0f, 0f)
                            }
                            fondoPdfDibujado = true
                        } finally {
                            pdfTile.close()
                        }
                    }
                }
            }

            canvas.save()
            canvas.scale(pxPorPt, pxPorPt)
            canvas.translate(-leftPt, -topPt)

            when (val f = pagina.fondo) {
                is FondoPagina.Solido -> if (clave.ocultarFondo) {
                    org.jetbrains.skia.Paint().use { p ->
                        p.color = colorPapelVisual
                        canvas.drawRect(Rect.makeLTRB(leftPt, topPt, rightPt, bottomPt), p)
                    }
                } else {
                    RenderizadorFondoSkia.dibujarFondoSolido(
                        canvas = canvas,
                        pagina = pagina,
                        fondo = f,
                        regionPt = region,
                        pxPorPt = pxPorPt,
                        modoNoche = clave.modoNoche,
                        pintarRellenoPapel = true,
                    )
                }
                else -> if (!fondoPdfDibujado) {
                    org.jetbrains.skia.Paint().use { p ->
                        p.color = colorPapelVisual
                        canvas.drawRect(Rect.makeLTRB(leftPt, topPt, rightPt, bottomPt), p)
                    }
                }
            }

            val recolorear = if (clave.ocultarFondo) {
                clave.modoNoche
            } else {
                RenderizadorFondoSkia.debeRecolorearTintaOscura(pagina.fondo, clave.modoNoche, clave.recolorearPdfNoche)
            }
            val capasVisibles = BooleanArray(pagina.capas.size) { idx -> pagina.capas[idx].visible }
            val regionExp = RectanguloPt(region.left - 8f, region.top - 8f, region.right + 8f, region.bottom + 8f)
            val elementosVisibles = indiceEspacial
                .obtenerPagina(clave.paginaIndice)
                ?.consultarRect(regionExp, capasVisibles = capasVisibles)
                ?: emptyList()

            for (el in elementosVisibles) {
                MotorTrazoSkia.dibujarElemento(
                    canvas = canvas,
                    elemento = el,
                    pxPorPt = pxPorPt,
                    modoNoche = clave.modoNoche,
                    recolorearTintaOscura = recolorear,
                    colorPapelVisualArgb = colorPapelVisual,
                )
            }

            canvas.restore()
            surface.makeImageSnapshot()
        } finally {
            surface.close()
        }
    }

    /** Invalida únicamente las teselas que intersectan [regionPt] en [paginaIndice] (edición ultra rápida). */
    fun invalidarRegion(paginaIndice: Int, regionPt: RectanguloPt) {
        versionesPagina.compute(paginaIndice) { _, v -> (v ?: 0) + 1 }
        val expandir = RectanguloPt(regionPt.left - 6f, regionPt.top - 6f, regionPt.right + 6f, regionPt.bottom + 6f)
        synchronized(lru) {
            val it = lru.entries.iterator()
            while (it.hasNext()) {
                val (k, img) = it.next()
                if (k.paginaIndice != paginaIndice) continue
                val tamPt = TAMANO_TESELA_PX / escalaParaBucket(k.zoomBucket)
                val tileRect = RectanguloPt(
                    k.tileX * tamPt,
                    k.tileY * tamPt,
                    (k.tileX + 1) * tamPt,
                    (k.tileY + 1) * tamPt,
                )
                if (tileRect.intersecta(expandir)) {
                    try {
                        img.close()
                    } catch (_: Throwable) {
                    }
                    it.remove()
                }
            }
        }
    }

    fun invalidarPagina(paginaIndice: Int) {
        versionesPagina.compute(paginaIndice) { _, v -> (v ?: 0) + 1 }
        synchronized(lru) {
            val it = lru.entries.iterator()
            while (it.hasNext()) {
                val (k, img) = it.next()
                if (k.paginaIndice == paginaIndice) {
                    try {
                        img.close()
                    } catch (_: Throwable) {
                    }
                    it.remove()
                }
            }
        }
    }

    fun limpiar() {
        versionesPagina.keys.forEach { k -> versionesPagina[k] = (versionesPagina[k] ?: 0) + 1 }
        synchronized(lru) {
            lru.values.forEach {
                try {
                    it.close()
                } catch (_: Throwable) {
                }
            }
            lru.clear()
        }
    }

    fun totalEnCache(): Int = synchronized(lru) { lru.size }

    fun liberar() {
        scope.cancel()
        limpiar()
    }

    companion object {
        const val TAMANO_TESELA_PX = 512

        fun rangoTeselasVisibles(
            pagina: Pagina,
            visLeftPt: Float,
            visTopPt: Float,
            visRightPt: Float,
            visBottomPt: Float,
            pxPorPtBucket: Float,
        ): IntArray {
            val tamPt = TAMANO_TESELA_PX / pxPorPtBucket
            val tx0 = max(0, floor(visLeftPt / tamPt).toInt())
            val ty0 = max(0, floor(visTopPt / tamPt).toInt())
            val tx1 = min(max(0, ceil(pagina.width / tamPt).toInt() - 1), floor(visRightPt / tamPt).toInt())
            val ty1 = min(max(0, ceil(pagina.height / tamPt).toInt() - 1), floor(visBottomPt / tamPt).toInt())
            return intArrayOf(tx0, ty0, tx1, ty1)
        }
    }
}
