package com.conexion.apuntes.motor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.LruCache
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import java.io.Closeable
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Clave única de una tesela de `512 × 512 px` dentro del caché LRU.
 */
data class ClaveTesela(
    val paginaIndice: Int,
    val nivelZoomIdx: Int,
    val tileX: Int,
    val tileY: Int,
    val modoNoche: Boolean,
)

/**
 * Resultado cacheado de una tesela vectorial / PDF.
 * Cuando se invalida parcialmente una región de la página, la tesela anterior se marca
 * [obsoleta] en lugar de borrarse al instante para dibujar sin parpadeo mientras el hilo
 * de fondo termina el nuevo bitmap.
 */
class TeselaRenderizada(
    val clave: ClaveTesela,
    val bitmap: Bitmap,
    val pxPorPt: Float,
    val generacionBase: Long,
    @Volatile var obsoleta: Boolean = false,
)

/**
 * Resultado de consulta de respaldo para dibujar durante zoom continuo sin huecos blancos:
 * una tesela de otro nivel de zoom ya cacheada con su rectángulo fuente en píxeles.
 */
data class RespaldoTesela(
    val bitmap: Bitmap,
    val srcRectPx: Rect,
)

/**
 * Rango inclusivo de índices `(tileX, tileY)` que cubre una región en píxeles o `pt`.
 */
data class RangoTeselas(
    val minTileX: Int,
    val maxTileX: Int,
    val minTileY: Int,
    val maxTileY: Int,
) {
    val vacio: Boolean get() = maxTileX < minTileX || maxTileY < minTileY
}

/**
 * Geometría pura de discretización de zoom y teselas `512 × 512 px` (100% testeable en JVM).
 */
object GeometriaTeselas {
    const val TAMANO_TESELA_PX = 512

    /**
     * Escalera geométrica de resoluciones (`px / pt`, paso ~√2) cubriendo desde vista general
     * de hoja `A1` a `0.15x` hasta escritura ultra fina a `10x` en Honor Pad 9 (`249 dpi`).
     */
    val NIVELES_PX_POR_PT: FloatArray = floatArrayOf(
        0.25f,
        0.35f,
        0.50f,
        0.71f,
        1.00f,
        1.41f,
        2.00f,
        2.83f,
        4.00f,
        5.66f,
        8.00f,
        11.31f,
        16.00f,
        22.63f,
        32.00f,
        45.25f,
    )

    /** Elige el índice de nivel discreto que evita reescalado borroso (`upscale <= 1.09x`). */
    fun indiceNivelZoom(pxPorPt: Float): Int {
        val objetivo = pxPorPt.coerceIn(NIVELES_PX_POR_PT.first(), NIVELES_PX_POR_PT.last())
        for (i in NIVELES_PX_POR_PT.indices) {
            if (NIVELES_PX_POR_PT[i] >= objetivo * 0.92f) {
                return i
            }
        }
        return NIVELES_PX_POR_PT.lastIndex
    }

    fun pxPorPtDeNivel(nivelIdx: Int): Float =
        NIVELES_PX_POR_PT[nivelIdx.coerceIn(0, NIVELES_PX_POR_PT.lastIndex)]

    /** Cantidad de teselas en X e Y necesarias para cubrir una página a [pxPorPt]. */
    fun dimensionesGrillaPagina(anchoPaginaPt: Float, altoPaginaPt: Float, pxPorPt: Float): Pair<Int, Int> {
        val anchoPx = max(1, ceil((anchoPaginaPt * pxPorPt).toDouble()).toInt())
        val altoPx = max(1, ceil((altoPaginaPt * pxPorPt).toDouble()).toInt())
        val cols = max(1, (anchoPx + TAMANO_TESELA_PX - 1) / TAMANO_TESELA_PX)
        val filas = max(1, (altoPx + TAMANO_TESELA_PX - 1) / TAMANO_TESELA_PX)
        return cols to filas
    }

    /** Rectángulo en coordenadas `pt` de la página cubierto por la tesela `(tileX, tileY)`. */
    fun rectPtDeTesela(tileX: Int, tileY: Int, pxPorPt: Float): RectanguloPt {
        val tilePt = TAMANO_TESELA_PX / pxPorPt
        val left = tileX * tilePt
        val top = tileY * tilePt
        return RectanguloPt(left, top, left + tilePt, top + tilePt)
    }

    /** Calcula el rango de teselas que intersectan una región [regionPt] dentro de la página. */
    fun rangoTeselasParaRegionPt(
        anchoPaginaPt: Float,
        altoPaginaPt: Float,
        pxPorPt: Float,
        regionPt: RectanguloPt,
    ): RangoTeselas {
        val (cols, filas) = dimensionesGrillaPagina(anchoPaginaPt, altoPaginaPt, pxPorPt)
        val tilePt = TAMANO_TESELA_PX / pxPorPt
        val minX = floor(regionPt.left / tilePt).toInt().coerceIn(0, cols - 1)
        val maxX = floor(regionPt.right / tilePt).toInt().coerceIn(0, cols - 1)
        val minY = floor(regionPt.top / tilePt).toInt().coerceIn(0, filas - 1)
        val maxY = floor(regionPt.bottom / tilePt).toInt().coerceIn(0, filas - 1)
        return RangoTeselas(minX, maxX, minY, maxY)
    }
}

/**
 * Caché LRU de teselas `512 × 512 px` con renderizado asíncrono multi-hilo para
 * fondos vectoriales, PDFs (`PdfRenderer`), imágenes embebidas y tinta seca consultada
 * en `O(1)` desde [IndiceEspacialDocumento].
 */
class CacheTeselas(
    private val alCompletarTesela: () -> Unit,
    memoriaMaximaBytes: Int = calcularPresupuestoMemoriaBytes(),
) : Closeable {

    private val cache = object : LruCache<ClaveTesela, TeselaRenderizada>(memoriaMaximaBytes) {
        override fun sizeOf(key: ClaveTesela, value: TeselaRenderizada): Int =
            value.bitmap.allocationByteCount.coerceAtLeast(1024)
    }

    private val cacheImagenes = object : LruCache<Long, Bitmap>(MEMORIA_CACHE_IMAGENES_BYTES) {
        override fun sizeOf(key: Long, value: Bitmap): Int =
            value.allocationByteCount.coerceAtLeast(1024)
    }

    private val enProceso = ConcurrentHashMap<ClaveTesela, Long>()
    private val generacionesPagina = ConcurrentHashMap<Int, AtomicLong>()
    private val epocaDocumento = AtomicLong(1L)

    @Volatile
    private var documentoActual: Documento? = null

    @Volatile
    private var indiceActual: IndiceEspacialDocumento? = null

    @Volatile
    private var archivoXoppActual: File? = null

    private val pdfLock = Any()
    private var pdfPfd: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private var pdfArchivoAbierto: File? = null

    private val pool: ExecutorService = Executors.newFixedThreadPool(
        max(2, min(4, Runtime.getRuntime().availableProcessors() / 2)),
    ) { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "Apuntes-Teselas").apply { isDaemon = true }
    }

    @Volatile
    private var cerrado = false

    /** Asocia un documento, su índice espacial y la ruta en disco (para resolver PDFs `domain="attach"`). */
    fun configurarDocumento(
        documento: Documento?,
        indice: IndiceEspacialDocumento?,
        archivoXopp: File?,
    ) {
        epocaDocumento.incrementAndGet()
        documentoActual = documento
        indiceActual = indice
        archivoXoppActual = archivoXopp
        enProceso.clear()
        generacionesPagina.clear()
        cache.evictAll()
        cacheImagenes.evictAll()
        cerrarPdf()
    }

    fun generacionDePagina(paginaIndice: Int): Long =
        generacionesPagina.computeIfAbsent(paginaIndice) { AtomicLong(1L) }.get()

    /**
     * Marca únicamente las teselas que intersectan [regionPt] en [paginaIndice] como obsoletas,
     * incrementando la generación de página. Las teselas no tocadas siguen válidas en caché.
     */
    fun invalidarRegion(paginaIndice: Int, regionPt: RectanguloPt): Long {
        val nuevaGen = generacionesPagina.computeIfAbsent(paginaIndice) { AtomicLong(1L) }.incrementAndGet()
        val margen = regionPt.expandido(4f)
        val snapshot = cache.snapshot()
        for ((clave, tesela) in snapshot) {
            if (clave.paginaIndice != paginaIndice) continue
            val rectTesela = GeometriaTeselas.rectPtDeTesela(clave.tileX, clave.tileY, tesela.pxPorPt)
            if (rectTesela.intersecta(margen)) {
                tesela.obsoleta = true
                enProceso.remove(clave)
            }
        }
        return nuevaGen
    }

    /** Invalida todas las teselas de una página (por ej. al cambiar plantilla, tamaño o visibilidad de capa). */
    fun invalidarPagina(paginaIndice: Int): Long {
        val nuevaGen = generacionesPagina.computeIfAbsent(paginaIndice) { AtomicLong(1L) }.incrementAndGet()
        val snapshot = cache.snapshot()
        for ((clave, tesela) in snapshot) {
            if (clave.paginaIndice == paginaIndice) {
                tesela.obsoleta = true
                enProceso.remove(clave)
            }
        }
        return nuevaGen
    }

    /** Invalida todo el caché (ej. cambio de tema o reordenamiento de páginas). */
    fun invalidarTodo() {
        epocaDocumento.incrementAndGet()
        enProceso.clear()
        generacionesPagina.clear()
        cache.evictAll()
    }

    /**
     * Obtiene la tesela desde caché LRU si existe; si no existe o está marcada [obsoleta],
     * programa automáticamente su rasterización en el pool de fondo.
     */
    fun obtenerOSolicitar(clave: ClaveTesela): TeselaRenderizada? {
        val existente = cache.get(clave)
        if (existente != null && !existente.obsoleta) {
            return existente
        }
        solicitarRender(clave)
        return existente
    }

    /**
     * Busca una tesela ya cacheada de un nivel de zoom vecino (más cercano hacia abajo o arriba)
     * para dibujarla escalada de inmediato durante pellizco de zoom sin mostrar parpadeos vacíos.
     */
    fun buscarRespaldo(claveObjetivo: ClaveTesela): RespaldoTesela? {
        val pxObjetivo = GeometriaTeselas.pxPorPtDeNivel(claveObjetivo.nivelZoomIdx)
        val rectObjPt = GeometriaTeselas.rectPtDeTesela(claveObjetivo.tileX, claveObjetivo.tileY, pxObjetivo)
        val centroX = (rectObjPt.left + rectObjPt.right) * 0.5f
        val centroY = (rectObjPt.top + rectObjPt.bottom) * 0.5f

        // Priorizar niveles ligeramente inferiores (cubren toda la tesela objetivo en una sola textura)
        for (delta in 1..4) {
            val nivelMenor = claveObjetivo.nivelZoomIdx - delta
            if (nivelMenor < 0) break
            val pxMenor = GeometriaTeselas.pxPorPtDeNivel(nivelMenor)
            val tilePtMenor = GeometriaTeselas.TAMANO_TESELA_PX / pxMenor
            val tx = floor(centroX / tilePtMenor).toInt().coerceAtLeast(0)
            val ty = floor(centroY / tilePtMenor).toInt().coerceAtLeast(0)
            val claveCand = ClaveTesela(claveObjetivo.paginaIndice, nivelMenor, tx, ty, claveObjetivo.modoNoche)
            val cand = cache.get(claveCand) ?: continue

            val rectCandPt = GeometriaTeselas.rectPtDeTesela(tx, ty, pxMenor)
            if (
                rectObjPt.left >= rectCandPt.left - 0.1f &&
                rectObjPt.right <= rectCandPt.right + 0.1f &&
                rectObjPt.top >= rectCandPt.top - 0.1f &&
                rectObjPt.bottom <= rectCandPt.bottom + 0.1f
            ) {
                val sx0 = ((rectObjPt.left - rectCandPt.left) * pxMenor).roundToInt().coerceIn(0, cand.bitmap.width - 1)
                val sy0 = ((rectObjPt.top - rectCandPt.top) * pxMenor).roundToInt().coerceIn(0, cand.bitmap.height - 1)
                val sx1 = ((rectObjPt.right - rectCandPt.left) * pxMenor).roundToInt().coerceIn(sx0 + 1, cand.bitmap.width)
                val sy1 = ((rectObjPt.bottom - rectCandPt.top) * pxMenor).roundToInt().coerceIn(sy0 + 1, cand.bitmap.height)
                return RespaldoTesela(cand.bitmap, Rect(sx0, sy0, sx1, sy1))
            }
        }
        return null
    }

    private fun solicitarRender(clave: ClaveTesela) {
        if (cerrado) return
        val epoca = epocaDocumento.get()
        val genObjetivo = generacionDePagina(clave.paginaIndice)
        val genEnCurso = enProceso[clave]
        if (genEnCurso != null && genEnCurso >= genObjetivo) return
        enProceso[clave] = genObjetivo

        pool.execute {
            try {
                if (cerrado || epocaDocumento.get() != epoca) return@execute
                val doc = documentoActual ?: return@execute
                val pagina = doc.paginas.getOrNull(clave.paginaIndice) ?: return@execute
                val indice = indiceActual

                val genInicio = generacionDePagina(clave.paginaIndice)
                val bitmap = renderizarTesela(
                    pagina = pagina,
                    indicePagina = indice?.obtenerPagina(clave.paginaIndice),
                    clave = clave,
                )

                if (cerrado || epocaDocumento.get() != epoca) return@execute
                val genActual = generacionDePagina(clave.paginaIndice)
                val tesela = TeselaRenderizada(
                    clave = clave,
                    bitmap = bitmap,
                    pxPorPt = GeometriaTeselas.pxPorPtDeNivel(clave.nivelZoomIdx),
                    generacionBase = genInicio,
                    obsoleta = genActual != genInicio,
                )
                cache.put(clave, tesela)
                alCompletarTesela()
            } catch (_: Throwable) {
                // Evitar derribar el pool si el documento cambió durante la lectura concurrente.
            } finally {
                enProceso.remove(clave, genObjetivo)
            }
        }
    }

    /**
     * Renderiza una tesela de `512 × 512 px` (o recortada al borde de la página) a resolución
     * exacta [pxPorPt], combinando fondo vectorial / PDF y solo los elementos intersectados.
     */
    private fun renderizarTesela(
        pagina: Pagina,
        indicePagina: IndiceEspacialPagina?,
        clave: ClaveTesela,
    ): Bitmap {
        val pxPorPt = GeometriaTeselas.pxPorPtDeNivel(clave.nivelZoomIdx)
        val tamTile = GeometriaTeselas.TAMANO_TESELA_PX
        val pageWpx = max(1, ceil((pagina.width * pxPorPt).toDouble()).toInt())
        val pageHpx = max(1, ceil((pagina.height * pxPorPt).toDouble()).toInt())

        val tileLeftPx = clave.tileX * tamTile
        val tileTopPx = clave.tileY * tamTile
        val anchoBmp = min(tamTile, max(1, pageWpx - tileLeftPx))
        val altoBmp = min(tamTile, max(1, pageHpx - tileTopPx))

        val bmp = Bitmap.createBitmap(anchoBmp, altoBmp, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val tileLeftPt = tileLeftPx / pxPorPt
        val tileTopPt = tileTopPx / pxPorPt
        val tileRightPt = min(pagina.width, (tileLeftPx + anchoBmp) / pxPorPt)
        val tileBottomPt = min(pagina.height, (tileTopPx + altoBmp) / pxPorPt)
        val regionPt = RectanguloPt(tileLeftPt, tileTopPt, tileRightPt, tileBottomPt)

        // 1. Fondo de página (sólido vectorial, PDF nativo a zoom exacto o imagen de fondo)
        val esPapelOscuroVisual = when (val fondo = pagina.fondo) {
            is FondoPagina.Solido -> {
                val colorVisual = resolverColorPapelVisual(fondo.colorArgb, clave.modoNoche)
                canvas.drawColor(colorVisual)
                canvas.save()
                canvas.scale(pxPorPt, pxPorPt)
                canvas.translate(-tileLeftPt, -tileTopPt)
                dibujarPlantillaSolida(
                    canvas = canvas,
                    pagina = pagina,
                    fondo = fondo,
                    regionPt = regionPt,
                    pxPorPt = pxPorPt,
                    modoNoche = clave.modoNoche,
                )
                canvas.restore()
                clave.modoNoche && esColorBlancoPorDefecto(fondo.colorArgb)
            }

            is FondoPagina.Pdf -> {
                canvas.drawColor(if (clave.modoNoche) COLOR_PAPEL_BLANCO_PDF else Color.WHITE)
                dibujarFondoPdfTesela(
                    bmp = bmp,
                    fondo = fondo,
                    pagina = pagina,
                    pxPorPt = pxPorPt,
                    tileLeftPx = tileLeftPx,
                    tileTopPx = tileTopPx,
                )
                false
            }

            is FondoPagina.Imagen -> {
                canvas.drawColor(resolverColorPapelVisual(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB, clave.modoNoche))
                dibujarFondoImagenTesela(
                    canvas = canvas,
                    fondo = fondo,
                    pagina = pagina,
                    pxPorPt = pxPorPt,
                    tileLeftPt = tileLeftPt,
                    tileTopPt = tileTopPt,
                )
                false
            }
        }

        // 2. Elementos visibles de todas las capas que intersectan esta tesela (vía IndiceEspacial O(1))
        val capasVisibles = BooleanArray(pagina.capas.size) { pagina.capas[it].visible }
        val elementos: List<ElementoPagina> = if (indicePagina != null) {
            indicePagina.consultarRect(regionPt, capasVisibles = capasVisibles)
        } else {
            buildList {
                for (capa in pagina.capas) {
                    if (!capa.visible) continue
                    for (el in capa.elementos) {
                        if (el.boundingBox().intersecta(regionPt)) add(el)
                    }
                }
            }
        }

        if (elementos.isNotEmpty()) {
            canvas.save()
            canvas.scale(pxPorPt, pxPorPt)
            canvas.translate(-tileLeftPt, -tileTopPt)

            val paintStroke = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintFill = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintTexto = Paint(Paint.ANTI_ALIAS_FLAG)
            val paintBitmap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val pathTemporal = Path()
            val rectDestino = RectF()

            for (el in elementos) {
                when (el) {
                    is ElementoPagina.Trazo -> {
                        MotorTrazo.dibujarTrazo(
                            canvas = canvas,
                            trazo = el,
                            pxPorPt = pxPorPt,
                            modoNoche = clave.modoNoche,
                            recolorearTintaOscura = esPapelOscuroVisual,
                            paintStroke = paintStroke,
                            paintFill = paintFill,
                            pathTemporal = pathTemporal,
                        )
                    }

                    is ElementoPagina.Imagen -> {
                        val imgBmp = obtenerBitmapElemento(el.id, el.pngBytes)
                        if (imgBmp != null) {
                            rectDestino.set(el.left, el.top, el.right, el.bottom)
                            canvas.drawBitmap(imgBmp, null, rectDestino, paintBitmap)
                        }
                    }

                    is ElementoPagina.TexImage -> {
                        val texBmp = obtenerBitmapElemento(el.id, el.previewBytes)
                        if (texBmp != null) {
                            rectDestino.set(el.left, el.top, el.right, el.bottom)
                            canvas.drawBitmap(texBmp, null, rectDestino, paintBitmap)
                        }
                    }

                    is ElementoPagina.Texto -> {
                        dibujarTextoElemento(
                            canvas = canvas,
                            texto = el,
                            paintTexto = paintTexto,
                            recolorearOscuro = esPapelOscuroVisual,
                        )
                    }
                }
            }
            canvas.restore()
        }

        return bmp
    }

    private fun obtenerBitmapElemento(idElemento: Long, bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        cacheImagenes.get(idElemento)?.let { return it }
        val decodificado = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        cacheImagenes.put(idElemento, decodificado)
        return decodificado
    }

    private fun dibujarTextoElemento(
        canvas: Canvas,
        texto: ElementoPagina.Texto,
        paintTexto: Paint,
        recolorearOscuro: Boolean,
    ) {
        paintTexto.reset()
        paintTexto.isAntiAlias = true
        paintTexto.textSize = texto.size.coerceAtLeast(4f)
        paintTexto.typeface = resolverTypeface(texto.font)

        var color = texto.colorArgb
        if (recolorearOscuro) {
            val r = (color ushr 16) and 0xFF
            val g = (color ushr 8) and 0xFF
            val b = color and 0xFF
            if (0.299f * r + 0.587f * g + 0.114f * b < 48f) {
                val a = (color ushr 24) and 0xFF
                color = (a shl 24) or 0xEAE8E3
            }
        }
        paintTexto.color = color

        val fm = paintTexto.fontMetrics
        var y = texto.y - fm.ascent
        val salto = texto.size * 1.25f
        for (linea in texto.contenido.split('\n')) {
            canvas.drawText(linea, texto.x, y, paintTexto)
            y += salto
        }
    }

    private fun resolverTypeface(fontName: String): Typeface {
        val norm = fontName.lowercase(Locale.ROOT)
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
        return Typeface.create(familia, estilo)
    }

    private fun dibujarFondoPdfTesela(
        bmp: Bitmap,
        fondo: FondoPagina.Pdf,
        pagina: Pagina,
        pxPorPt: Float,
        tileLeftPx: Int,
        tileTopPx: Int,
    ) {
        val xopp = archivoXoppActual ?: return
        val pdfFile = CodecXopp.resolverArchivoPdfAdjunto(xopp, fondo)
            ?.takeIf { it.isFile }
            ?: File(xopp.parentFile ?: File("."), "${xopp.name}.${CodecXopp.FILENAME_PDF_ATTACH}")
                .takeIf { it.isFile }
            ?: return

        synchronized(pdfLock) {
            try {
                if (pdfRenderer == null || pdfArchivoAbierto != pdfFile) {
                    cerrarPdfSinLock()
                    val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                    pdfPfd = pfd
                    pdfRenderer = PdfRenderer(pfd)
                    pdfArchivoAbierto = pdfFile
                }
                val renderer = pdfRenderer ?: return
                val idxPdf = (fondo.pageNo - 1).coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
                if (renderer.pageCount <= 0) return

                renderer.openPage(idxPdf).use { page ->
                    val escalaX = (pagina.width * pxPorPt) / max(1f, page.width.toFloat())
                    val escalaY = (pagina.height * pxPorPt) / max(1f, page.height.toFloat())
                    val matriz = Matrix().apply {
                        postScale(escalaX, escalaY)
                        postTranslate(-tileLeftPx.toFloat(), -tileTopPx.toFloat())
                    }
                    val clip = Rect(0, 0, bmp.width, bmp.height)
                    page.render(bmp, clip, matriz, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            } catch (_: Throwable) {
                // Si el PDF adjunto no es accesible o está dañado, deja la hoja limpia sin crashear.
            }
        }
    }

    private fun dibujarFondoImagenTesela(
        canvas: Canvas,
        fondo: FondoPagina.Imagen,
        pagina: Pagina,
        pxPorPt: Float,
        tileLeftPt: Float,
        tileTopPt: Float,
    ) {
        val xopp = archivoXoppActual ?: return
        val archivo = if (fondo.domain.equals("attach", ignoreCase = true)) {
            File(xopp.parentFile ?: File("."), "${xopp.name}.${fondo.filename}")
        } else {
            val f = File(fondo.filename)
            if (f.isAbsolute) f else File(xopp.parentFile ?: File("."), fondo.filename)
        }
        if (!archivo.isFile) return

        val key = archivo.absolutePath.hashCode().toLong() * -31L - 7L
        val bmp = cacheImagenes.get(key) ?: BitmapFactory.decodeFile(archivo.absolutePath)?.also {
            cacheImagenes.put(key, it)
        } ?: return

        canvas.save()
        canvas.scale(pxPorPt, pxPorPt)
        canvas.translate(-tileLeftPt, -tileTopPt)
        canvas.drawBitmap(
            bmp,
            null,
            RectF(0f, 0f, pagina.width, pagina.height),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
        )
        canvas.restore()
    }

    /**
     * Renderizado vectorial de plantillas de papel 1:1 con `pagetemplates.ini` de Xournal++ 1.3.8
     * (en coordenadas `pt`, recortado al rectángulo [regionPt] de la tesela).
     */
    private fun dibujarPlantillaSolida(
        canvas: Canvas,
        pagina: Pagina,
        fondo: FondoPagina.Solido,
        regionPt: RectanguloPt,
        pxPorPt: Float,
        modoNoche: Boolean,
    ) {
        if (fondo.estilo == EstiloFondoSolido.PLAIN) return
        val params = fondo.parametrosConfig()
        val colorGrid = if (modoNoche && esColorBlancoPorDefecto(fondo.colorArgb)) {
            COLOR_GRID_NOCHE
        } else {
            COLOR_GRID_DIA
        }
        val colorMargen = if (modoNoche && esColorBlancoPorDefecto(fondo.colorArgb)) {
            COLOR_MARGEN_NOCHE
        } else {
            COLOR_MARGEN_DIA
        }

        // Grosor hairline adaptado al zoom para que se vea limpio tanto a 0.25x como a 8x
        val grosorFinoPt = max(0.45f, 1.0f / pxPorPt.coerceAtLeast(0.5f))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorGrid
            strokeWidth = grosorFinoPt
            style = Paint.Style.STROKE
        }

        when (fondo.estilo) {
            EstiloFondoSolido.GRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                val margen = params["m1"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
                val boldCada = params["bli"]?.toIntOrNull()?.takeIf { it > 0 } ?: 0
                val boldFactor = params["blw"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 1.8f

                val leftLim = margen
                val rightLim = pagina.width - margen
                val topLim = margen
                val botLim = pagina.height - margen

                val xIniIdx = max(0, floor((max(regionPt.left, leftLim) - leftLim) / paso).toInt())
                val xFinIdx = ceil((min(regionPt.right, rightLim) - leftLim) / paso).toInt()
                for (i in xIniIdx..xFinIdx) {
                    val x = leftLim + i * paso
                    if (x < leftLim - 0.1f || x > rightLim + 0.1f) continue
                    val esNegrita = boldCada > 0 && i % boldCada == 0
                    paint.strokeWidth = if (esNegrita) grosorFinoPt * (1f + boldFactor * 0.6f) else grosorFinoPt
                    canvas.drawLine(x, max(topLim, regionPt.top), x, min(botLim, regionPt.bottom), paint)
                }

                val yIniIdx = max(0, floor((max(regionPt.top, topLim) - topLim) / paso).toInt())
                val yFinIdx = ceil((min(regionPt.bottom, botLim) - topLim) / paso).toInt()
                for (j in yIniIdx..yFinIdx) {
                    val y = topLim + j * paso
                    if (y < topLim - 0.1f || y > botLim + 0.1f) continue
                    val esNegrita = boldCada > 0 && j % boldCada == 0
                    paint.strokeWidth = if (esNegrita) grosorFinoPt * (1f + boldFactor * 0.6f) else grosorFinoPt
                    canvas.drawLine(max(leftLim, regionPt.left), y, min(rightLim, regionPt.right), y, paint)
                }

                if (margen > 0f && params["rm"] == "1") {
                    paint.strokeWidth = grosorFinoPt * 1.4f
                    canvas.drawRect(leftLim, topLim, rightLim, botLim, paint)
                }
            }

            EstiloFondoSolido.RULED, EstiloFondoSolido.LINED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: PASO_RENGLON_PT
                val encabezado = 72f
                val pie = 24f
                val yIni = max(encabezado, floor((regionPt.top - encabezado) / paso).coerceAtLeast(0f) * paso + encabezado)
                var y = yIni
                while (y <= min(pagina.height - pie, regionPt.bottom + paso)) {
                    if (y >= encabezado - 0.1f) {
                        canvas.drawLine(regionPt.left, y, regionPt.right, y, paint)
                    }
                    y += paso
                }

                if (fondo.estilo == EstiloFondoSolido.LINED) {
                    val m1 = params["m1"]?.toFloatOrNull() ?: 72f
                    val xMargen = if (m1 < 0f) pagina.width + m1 else m1
                    if (xMargen in (regionPt.left - 4f)..(regionPt.right + 4f)) {
                        paint.color = colorMargen
                        paint.strokeWidth = grosorFinoPt * 1.35f
                        canvas.drawLine(xMargen, regionPt.top, xMargen, regionPt.bottom, paint)
                    }
                }
            }

            EstiloFondoSolido.DOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                paint.style = Paint.Style.FILL
                val radio = max(0.65f, 1.25f / pxPorPt.coerceAtLeast(0.75f))
                val ix0 = max(1, floor(regionPt.left / paso).toInt())
                val ix1 = min(floor(pagina.width / paso).toInt(), ceil(regionPt.right / paso).toInt())
                val iy0 = max(1, floor(regionPt.top / paso).toInt())
                val iy1 = min(floor(pagina.height / paso).toInt(), ceil(regionPt.bottom / paso).toInt())
                for (iy in iy0..iy1) {
                    val y = iy * paso
                    for (ix in ix0..ix1) {
                        canvas.drawCircle(ix * paso, y, radio, paint)
                    }
                }
            }

            EstiloFondoSolido.ISODOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                val dy = paso * SQRT3_OVER_2
                paint.style = Paint.Style.FILL
                val radio = max(0.65f, 1.25f / pxPorPt.coerceAtLeast(0.75f))
                val fila0 = max(1, floor(regionPt.top / dy).toInt())
                val fila1 = min(floor(pagina.height / dy).toInt(), ceil(regionPt.bottom / dy).toInt())
                for (fila in fila0..fila1) {
                    val y = fila * dy
                    val despX = if (fila % 2 == 0) 0f else paso * 0.5f
                    val ix0 = max(0, floor((regionPt.left - despX) / paso).toInt())
                    val ix1 = ceil((regionPt.right - despX) / paso).toInt()
                    for (ix in ix0..ix1) {
                        val x = despX + ix * paso
                        if (x in 0f..pagina.width) {
                            canvas.drawCircle(x, y, radio, paint)
                        }
                    }
                }
            }

            EstiloFondoSolido.ISOGRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                val pasoX = paso * SQRT3_OVER_2
                // Líneas verticales
                val ix0 = max(0, floor(regionPt.left / pasoX).toInt())
                val ix1 = ceil(regionPt.right / pasoX).toInt()
                for (ix in ix0..ix1) {
                    val x = ix * pasoX
                    if (x in 0f..pagina.width) {
                        canvas.drawLine(x, regionPt.top, x, regionPt.bottom, paint)
                    }
                }
                // Diagonales a +30° y -30° respecto a la horizontal (tan(30°) = 1 / sqrt(3))
                val pendiente = 1f / SQRT3
                val pasoC = paso
                val minC1 = floor((regionPt.top - regionPt.right * pendiente) / pasoC).toInt() - 1
                val maxC1 = ceil((regionPt.bottom - regionPt.left * pendiente) / pasoC).toInt() + 1
                for (k in minC1..maxC1) {
                    val c = k * pasoC
                    canvas.drawLine(
                        regionPt.left,
                        c + regionPt.left * pendiente,
                        regionPt.right,
                        c + regionPt.right * pendiente,
                        paint,
                    )
                }
                val minC2 = floor((regionPt.top + regionPt.left * pendiente) / pasoC).toInt() - 1
                val maxC2 = ceil((regionPt.bottom + regionPt.right * pendiente) / pasoC).toInt() + 1
                for (k in minC2..maxC2) {
                    val c = k * pasoC
                    canvas.drawLine(
                        regionPt.left,
                        c - regionPt.left * pendiente,
                        regionPt.right,
                        c - regionPt.right * pendiente,
                        paint,
                    )
                }
            }

            EstiloFondoSolido.STAVES -> {
                val margenX = 40f
                val pasoLinea = 7.5f
                val pasoPentagrama = 72f
                val inicioY = 64f
                var base = inicioY
                while (base < pagina.height - 40f) {
                    if (base + 4f * pasoLinea >= regionPt.top && base <= regionPt.bottom) {
                        for (i in 0..4) {
                            val y = base + i * pasoLinea
                            canvas.drawLine(
                                max(margenX, regionPt.left),
                                y,
                                min(pagina.width - margenX, regionPt.right),
                                y,
                                paint,
                            )
                        }
                    }
                    base += pasoPentagrama
                }
            }

            EstiloFondoSolido.PLAIN -> Unit
        }
    }

    private fun cerrarPdf() {
        synchronized(pdfLock) {
            cerrarPdfSinLock()
        }
    }

    private fun cerrarPdfSinLock() {
        try {
            pdfRenderer?.close()
        } catch (_: Throwable) {
        }
        try {
            pdfPfd?.close()
        } catch (_: Throwable) {
        }
        pdfRenderer = null
        pdfPfd = null
        pdfArchivoAbierto = null
    }

    override fun close() {
        cerrado = true
        enProceso.clear()
        pool.shutdownNow()
        cache.evictAll()
        cacheImagenes.evictAll()
        cerrarPdf()
    }

    companion object {
        private const val PASO_CUADRICULA_PT = 14.173228f // 5 mm exactos (Xournal++ 1.3.8)
        private const val PASO_RENGLON_PT = 24.0f
        private val SQRT3 = sqrt(3f)
        private val SQRT3_OVER_2 = SQRT3 * 0.5f

        private const val COLOR_PAPEL_CALIDO = 0xFFFAF8F4.toInt()
        private const val COLOR_PAPEL_NOCHE = 0xFF1B1C20.toInt()
        private const val COLOR_PAPEL_BLANCO_PDF = 0xFFFAF8F4.toInt()
        private const val COLOR_GRID_DIA = 0xFFE4E0D8.toInt()
        private const val COLOR_GRID_NOCHE = 0xFF282B32.toInt()
        private const val COLOR_MARGEN_DIA = 0xFFE5B5B5.toInt()
        private const val COLOR_MARGEN_NOCHE = 0xFF543539.toInt()

        private const val MEMORIA_CACHE_IMAGENES_BYTES = 32 * 1024 * 1024 // 32 MB para imágenes decodificadas

        private fun calcularPresupuestoMemoriaBytes(): Int {
            val maxMem = Runtime.getRuntime().maxMemory().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            return min(96 * 1024 * 1024, max(24 * 1024 * 1024, maxMem / 5))
        }

        internal fun esColorBlancoPorDefecto(argb: Int): Boolean {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            return r >= 248 && g >= 245 && b >= 240
        }

        internal fun resolverColorPapelVisual(colorGuardadoArgb: Int, modoNoche: Boolean): Int {
            return if (esColorBlancoPorDefecto(colorGuardadoArgb)) {
                if (modoNoche) COLOR_PAPEL_NOCHE else COLOR_PAPEL_CALIDO
            } else {
                colorGuardadoArgb
            }
        }
    }
}
