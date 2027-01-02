package com.conexion.apuntes.motor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.VelocityTracker
import android.view.View
import android.widget.FrameLayout
import android.widget.OverScroller
import androidx.annotation.RequiresApi
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import androidx.input.motionprediction.MotionEventPredictor
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloExtremo
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.ui.editor.ArrastreSeleccionVivo
import com.conexion.apuntes.ui.editor.MarcadorAudioEnHoja
import com.conexion.apuntes.ui.editor.ModoDisposicionPaginas
import com.conexion.apuntes.ui.editor.ModoLaser
import com.conexion.apuntes.ui.editor.ModoSeleccionUi
import com.conexion.apuntes.ui.editor.OverlaysAvanzadosLienzo
import com.conexion.apuntes.ui.editor.ZonaManijaSeleccion
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Posición geométrica exacta de una página dentro del espacio continuo del documento (en `pt`).
 */
data class MarcoPaginaPt(
    val indice: Int,
    val leftPt: Float,
    val topPt: Float,
    val widthPt: Float,
    val heightPt: Float,
) {
    val rightPt: Float get() = leftPt + widthPt
    val bottomPt: Float get() = topPt + heightPt
    val centroYPt: Float get() = topPt + heightPt * 0.5f
}

/**
 * Disposición multipágina en coordenadas PostScript exactas (`pt`).
 * Soporta páginas de distintos tamaños en un mismo cuaderno (`A1`–`A5`, `Carta`, `Legal`,
 * personalizado en `mm`/`cm`/`pt`, Vertical u Horizontal) centradas sobre el eje vertical.
 *
 * Lógica pura sin dependencias Android para pruebas unitarias JVM.
 */
class LayoutDocumento(
    val marcos: List<MarcoPaginaPt>,
    val anchoMaximoPt: Float,
    val altoTotalPt: Float,
    val espaciadoPaginasPt: Float = ESPACIADO_PAGINAS_PT,
) {
    fun paginaEnPuntoDoc(docXPt: Float, docYPt: Float, margenToleranciaPt: Float = 24f): PosicionEnPagina? {
        if (marcos.isEmpty()) return null
        // 1. Coincidencia exacta dentro del rectángulo de la página
        for (m in marcos) {
            if (docXPt in m.leftPt..m.rightPt && docYPt in m.topPt..m.bottomPt) {
                return PosicionEnPagina(
                    paginaIndice = m.indice,
                    xPt = docXPt - m.leftPt,
                    yPt = docYPt - m.topPt,
                )
            }
        }
        // 2. Coincidencia con tolerancia cerca del borde (al iniciar trazo junto al filo de la hoja)
        for (m in marcos) {
            if (
                docXPt in (m.leftPt - margenToleranciaPt)..(m.rightPt + margenToleranciaPt) &&
                docYPt in (m.topPt - margenToleranciaPt)..(m.bottomPt + margenToleranciaPt)
            ) {
                return PosicionEnPagina(
                    paginaIndice = m.indice,
                    xPt = (docXPt - m.leftPt).coerceIn(0f, m.widthPt),
                    yPt = (docYPt - m.topPt).coerceIn(0f, m.heightPt),
                )
            }
        }
        return null
    }

    /** Devuelve el índice 0-based de la página cuyo centro está más cerca de [centroDocYPt]. */
    fun paginaMasCercanaA(centroDocYPt: Float): Int {
        if (marcos.isEmpty()) return 0
        var mejorIdx = 0
        var mejorDist = Float.POSITIVE_INFINITY
        for (m in marcos) {
            val d = abs(m.centroYPt - centroDocYPt)
            if (d < mejorDist) {
                mejorDist = d
                mejorIdx = m.indice
            }
        }
        return mejorIdx
    }

    /** Devuelve el índice 0-based de la página cuyo centro está más cerca de `(centroDocXPt, centroDocYPt)`. */
    fun paginaMasCercanaAPunto(centroDocXPt: Float, centroDocYPt: Float): Int {
        if (marcos.isEmpty()) return 0
        var mejorIdx = 0
        var mejorDist = Float.POSITIVE_INFINITY
        for (m in marcos) {
            val cx = m.leftPt + m.widthPt * 0.5f
            val cy = m.centroYPt
            val d = hypot(cx - centroDocXPt, cy - centroDocYPt)
            if (d < mejorDist) {
                mejorDist = d
                mejorIdx = m.indice
            }
        }
        return mejorIdx
    }

    companion object {
        const val ESPACIADO_PAGINAS_PT = 24f

        val VACIO = LayoutDocumento(emptyList(), 595.27559f, 841.88976f)

        fun calcular(
            paginas: List<Pagina>,
            espaciadoPt: Float = ESPACIADO_PAGINAS_PT,
            modoDisposicion: ModoDisposicionPaginas = ModoDisposicionPaginas.UNA_COLUMNA,
        ): LayoutDocumento {
            if (paginas.isEmpty()) return VACIO
            val marcos = ArrayList<MarcoPaginaPt>(paginas.size)

            when (modoDisposicion) {
                ModoDisposicionPaginas.UNA_COLUMNA -> {
                    var maxAncho = 1f
                    for (p in paginas) {
                        if (p.width > maxAncho) maxAncho = p.width
                    }
                    var y = 0f
                    for (i in paginas.indices) {
                        val p = paginas[i]
                        val left = (maxAncho - p.width) * 0.5f
                        marcos.add(MarcoPaginaPt(i, left, y, p.width, p.height))
                        y += p.height
                        if (i < paginas.lastIndex) y += espaciadoPt
                    }
                    return LayoutDocumento(marcos, maxAncho, max(1f, y), espaciadoPt)
                }

                ModoDisposicionPaginas.HORIZONTAL -> {
                    var maxAlto = 1f
                    for (p in paginas) {
                        if (p.height > maxAlto) maxAlto = p.height
                    }
                    var x = 0f
                    for (i in paginas.indices) {
                        val p = paginas[i]
                        val top = (maxAlto - p.height) * 0.5f
                        marcos.add(MarcoPaginaPt(i, x, top, p.width, p.height))
                        x += p.width
                        if (i < paginas.lastIndex) x += espaciadoPt
                    }
                    return LayoutDocumento(marcos, max(1f, x), maxAlto, espaciadoPt)
                }

                ModoDisposicionPaginas.DOBLE_HOJA,
                ModoDisposicionPaginas.REJILLA,
                -> {
                    val cols = if (modoDisposicion == ModoDisposicionPaginas.DOBLE_HOJA) {
                        2
                    } else {
                        ceil(sqrt(paginas.size.toDouble())).toInt().coerceIn(2, 4)
                    }
                    val numFilas = (paginas.size + cols - 1) / cols
                    val anchosCol = FloatArray(cols) { 0f }
                    val altosFila = FloatArray(numFilas) { 0f }
                    for (i in paginas.indices) {
                        val col = i % cols
                        val fila = i / cols
                        val p = paginas[i]
                        if (p.width > anchosCol[col]) anchosCol[col] = p.width
                        if (p.height > altosFila[fila]) altosFila[fila] = p.height
                    }
                    val xCol = FloatArray(cols)
                    var curX = 0f
                    for (c in 0 until cols) {
                        xCol[c] = curX
                        curX += anchosCol[c]
                        if (c < cols - 1) curX += espaciadoPt
                    }
                    val anchoTotal = max(1f, curX)

                    val yFila = FloatArray(numFilas)
                    var curY = 0f
                    for (r in 0 until numFilas) {
                        yFila[r] = curY
                        curY += altosFila[r]
                        if (r < numFilas - 1) curY += espaciadoPt
                    }
                    val altoTotal = max(1f, curY)

                    for (i in paginas.indices) {
                        val col = i % cols
                        val fila = i / cols
                        val p = paginas[i]
                        val left = xCol[col] + (anchosCol[col] - p.width) * 0.5f
                        val top = yFila[fila] + (altosFila[fila] - p.height) * 0.5f
                        marcos.add(MarcoPaginaPt(i, left, top, p.width, p.height))
                    }
                    return LayoutDocumento(marcos, anchoTotal, altoTotal, espaciadoPt)
                }
            }
        }
    }
}

data class PosicionEnPagina(
    val paginaIndice: Int,
    val xPt: Float,
    val yPt: Float,
)

/**
 * Estado de cámara del lienzo (`zoom`, desplazamiento y límites), 100% puro Kotlin para pruebas JVM.
 */
data class EstadoCamaraLienzo(
    val zoom: Float = 1f,
    val scrollX: Float = 0f,
    val scrollY: Float = 0f,
    val pxPorPtBase: Float = 3.46f,
) {
    val pxPorPt: Float get() = zoom * pxPorPtBase

    fun pantallaADocPt(sx: Float, sy: Float): Pair<Float, Float> {
        val escala = pxPorPt.coerceAtLeast(1e-4f)
        return ((sx + scrollX) / escala) to ((sy + scrollY) / escala)
    }

    fun docPtAPantalla(dxPt: Float, dyPt: Float): Pair<Float, Float> {
        val escala = pxPorPt
        return (dxPt * escala - scrollX) to (dyPt * escala - scrollY)
    }

    companion object {
        const val ZOOM_MIN = 1.20f
        const val ZOOM_MAX = 10.0f

        /**
         * Calcula el zoom y encuadre inicial óptimo para cualquier tamaño de hoja (`A1`–`A5`,
         * `Carta`, `Legal` o personalizado) respetando los márgenes de reposo «Papel Calmo».
         */
        fun calcularEncuadreInicial(
            layout: LayoutDocumento,
            viewportAnchoPx: Int,
            viewportAltoPx: Int,
            pxPorPtBase: Float,
            margenSuperiorPx: Float,
            margenInferiorPx: Float,
            margenHorizontalPx: Float,
        ): EstadoCamaraLienzo {
            val primera = layout.marcos.firstOrNull() ?: return EstadoCamaraLienzo(pxPorPtBase = pxPorPtBase)
            val dispW = max(64f, viewportAnchoPx - margenHorizontalPx * 2f)
            val dispH = max(64f, viewportAltoPx - margenSuperiorPx - margenInferiorPx)

            val escalaFitAncho = dispW / max(1f, primera.widthPt)
            val escalaFitAlto = dispH / max(1f, primera.heightPt)
            val pxPorPtObjetivo = if (primera.widthPt > primera.heightPt) {
                min(escalaFitAncho, min(escalaFitAlto, pxPorPtBase))
            } else {
                min(escalaFitAncho, pxPorPtBase)
            }
            val zoomInicial = (pxPorPtObjetivo / max(1e-3f, pxPorPtBase)).coerceIn(ZOOM_MIN, ZOOM_MAX)
            val escala = zoomInicial * pxPorPtBase

            val docAnchoPx = layout.anchoMaximoPt * escala
            val scrollX = (docAnchoPx - viewportAnchoPx) * 0.5f

            val hojaAltoPx = primera.heightPt * escala
            val scrollY = if (layout.marcos.size == 1 && hojaAltoPx <= dispH) {
                // Centrar verticalmente una hoja única que cabe por completo dentro del área útil
                val topObjetivo = margenSuperiorPx + (dispH - hojaAltoPx) * 0.5f
                primera.topPt * escala - topObjetivo
            } else {
                // Empezar exactamente debajo del margen superior de reposo Papel Calmo (56dp / 112dp)
                primera.topPt * escala - margenSuperiorPx
            }

            return EstadoCamaraLienzo(
                zoom = zoomInicial,
                scrollX = scrollX,
                scrollY = scrollY,
                pxPorPtBase = pxPorPtBase,
            )
        }

        /** Acota `scrollX` y `scrollY` manteniendo la hoja centrada cuando cabe en el viewport. */
        fun acotar(
            camara: EstadoCamaraLienzo,
            layout: LayoutDocumento,
            viewportAnchoPx: Int,
            viewportAltoPx: Int,
            margenSuperiorPx: Float,
            margenInferiorPx: Float,
            margenHorizontalPx: Float,
        ): EstadoCamaraLienzo {
            if (viewportAnchoPx <= 0 || viewportAltoPx <= 0) return camara
            val zoomSeguro = camara.zoom.coerceIn(ZOOM_MIN, ZOOM_MAX)
            val escala = zoomSeguro * camara.pxPorPtBase

            val docWpx = layout.anchoMaximoPt * escala
            val docHpx = layout.altoTotalPt * escala

            val minScrollX: Float
            val maxScrollX: Float
            if (docWpx + margenHorizontalPx * 2f <= viewportAnchoPx) {
                val centrado = (docWpx - viewportAnchoPx) * 0.5f
                minScrollX = centrado
                maxScrollX = centrado
            } else {
                minScrollX = -margenHorizontalPx
                maxScrollX = docWpx - viewportAnchoPx + margenHorizontalPx
            }

            val dispH = viewportAltoPx - margenSuperiorPx - margenInferiorPx
            val minScrollY: Float
            val maxScrollY: Float
            if (docHpx <= dispH) {
                val centradoY = (docHpx - dispH) * 0.5f - margenSuperiorPx
                minScrollY = centradoY
                maxScrollY = centradoY
            } else {
                minScrollY = -margenSuperiorPx
                maxScrollY = docHpx - viewportAltoPx + margenInferiorPx
            }

            return camara.copy(
                zoom = zoomSeguro,
                scrollX = camara.scrollX.coerceIn(min(minScrollX, maxScrollX), max(minScrollX, maxScrollX)),
                scrollY = camara.scrollY.coerceIn(min(minScrollY, maxScrollY), max(minScrollY, maxScrollY)),
            )
        }

        /**
         * Reajusta cámara limpiamente tras un cambio de viewport (p. ej. rotación Horizontal ↔ Vertical
         * en la Honor Pad 9 `2560×1600 ↔ 1600×2560`): si el usuario estaba en el encuadre ajustado
         * o la hoja cabía antes en el ancho y ahora se desborda, re-encuadra al nuevo ancho preservando
         * la altura vertical de lectura; si tenía zoom manual profundo, preserva el centro visible.
         */
        fun reajustarTrasCambioViewport(
            camaraActual: EstadoCamaraLienzo,
            layout: LayoutDocumento,
            anchoAnteriorPx: Int,
            altoAnteriorPx: Int,
            anchoNuevoPx: Int,
            altoNuevoPx: Int,
            margenSuperiorPx: Float,
            margenInferiorPx: Float,
            margenHorizontalPx: Float,
        ): EstadoCamaraLienzo {
            if (anchoAnteriorPx <= 0 || altoAnteriorPx <= 0 || anchoNuevoPx <= 0 || altoNuevoPx <= 0) {
                return acotar(
                    camara = camaraActual,
                    layout = layout,
                    viewportAnchoPx = anchoNuevoPx,
                    viewportAltoPx = altoNuevoPx,
                    margenSuperiorPx = margenSuperiorPx,
                    margenInferiorPx = margenInferiorPx,
                    margenHorizontalPx = margenHorizontalPx,
                )
            }

            val encuadreAnterior = calcularEncuadreInicial(
                layout = layout,
                viewportAnchoPx = anchoAnteriorPx,
                viewportAltoPx = altoAnteriorPx,
                pxPorPtBase = camaraActual.pxPorPtBase,
                margenSuperiorPx = margenSuperiorPx,
                margenInferiorPx = margenInferiorPx,
                margenHorizontalPx = margenHorizontalPx,
            )
            val encuadreNuevo = calcularEncuadreInicial(
                layout = layout,
                viewportAnchoPx = anchoNuevoPx,
                viewportAltoPx = altoNuevoPx,
                pxPorPtBase = camaraActual.pxPorPtBase,
                margenSuperiorPx = margenSuperiorPx,
                margenInferiorPx = margenInferiorPx,
                margenHorizontalPx = margenHorizontalPx,
            )

            val escalaAnterior = camaraActual.pxPorPt
            val docAnchoPxActual = layout.anchoMaximoPt * escalaAnterior
            val estabaEnFit = abs(camaraActual.zoom - encuadreAnterior.zoom) <=
                max(0.02f, encuadreAnterior.zoom * 0.12f)
            val cabiaAntesYDesbordaAhora =
                docAnchoPxActual <= anchoAnteriorPx + 1f &&
                    docAnchoPxActual > anchoNuevoPx - margenHorizontalPx * 2f + 1f

            return if (estabaEnFit || cabiaAntesYDesbordaAhora) {
                val (_, topDocY) = camaraActual.pantallaADocPt(anchoAnteriorPx * 0.5f, margenSuperiorPx)
                val nuevaEscala = encuadreNuevo.pxPorPt
                val docAnchoNuevoPx = layout.anchoMaximoPt * nuevaEscala
                val candidato = camaraActual.copy(
                    zoom = encuadreNuevo.zoom,
                    scrollX = (docAnchoNuevoPx - anchoNuevoPx) * 0.5f,
                    scrollY = topDocY * nuevaEscala - margenSuperiorPx,
                )
                acotar(
                    camara = candidato,
                    layout = layout,
                    viewportAnchoPx = anchoNuevoPx,
                    viewportAltoPx = altoNuevoPx,
                    margenSuperiorPx = margenSuperiorPx,
                    margenInferiorPx = margenInferiorPx,
                    margenHorizontalPx = margenHorizontalPx,
                )
            } else {
                val (centroDocX, centroDocY) = camaraActual.pantallaADocPt(
                    anchoAnteriorPx * 0.5f,
                    altoAnteriorPx * 0.5f,
                )
                val candidato = camaraActual.copy(
                    scrollX = centroDocX * escalaAnterior - anchoNuevoPx * 0.5f,
                    scrollY = centroDocY * escalaAnterior - altoNuevoPx * 0.5f,
                )
                acotar(
                    camara = candidato,
                    layout = layout,
                    viewportAnchoPx = anchoNuevoPx,
                    viewportAltoPx = altoNuevoPx,
                    margenSuperiorPx = margenSuperiorPx,
                    margenInferiorPx = margenInferiorPx,
                    margenHorizontalPx = margenHorizontalPx,
                )
            }
        }

        /** Aplica zoom continuo alrededor del punto focal de pantalla `(focoX, focoY)`. */
        fun aplicarZoomEnFoco(
            camara: EstadoCamaraLienzo,
            nuevoZoom: Float,
            focoX: Float,
            focoY: Float,
            layout: LayoutDocumento,
            viewportAnchoPx: Int,
            viewportAltoPx: Int,
            margenSuperiorPx: Float,
            margenInferiorPx: Float,
            margenHorizontalPx: Float,
        ): EstadoCamaraLienzo {
            val clamped = nuevoZoom.coerceIn(ZOOM_MIN, ZOOM_MAX)
            val (mundoX, mundoY) = camara.pantallaADocPt(focoX, focoY)
            val nuevaEscala = clamped * camara.pxPorPtBase
            val candidato = camara.copy(
                zoom = clamped,
                scrollX = mundoX * nuevaEscala - focoX,
                scrollY = mundoY * nuevaEscala - focoY,
            )
            return acotar(
                camara = candidato,
                layout = layout,
                viewportAnchoPx = viewportAnchoPx,
                viewportAltoPx = viewportAltoPx,
                margenSuperiorPx = margenSuperiorPx,
                margenInferiorPx = margenInferiorPx,
                margenHorizontalPx = margenHorizontalPx,
            )
        }
    }
}

/** Configuración de herramienta activa en el lienzo. */
data class ConfiguracionTrazoActivo(
    val tool: HerramientaTrazo = HerramientaTrazo.PEN,
    val colorArgb: Int = 0xFF1D1F24.toInt(),
    val anchoBasePt: Float = ConstantesXopp.GROSOR_FINO_PT,
    val estiloLinea: EstiloLinea = EstiloLinea.PLAIN,
    val capStyle: EstiloExtremo = EstiloExtremo.ROUND,
    val rellenoAlpha: Int? = null,
    val curvaPresion: CurvaPresion = CurvaPresion.POR_DEFECTO,
    val capaActiva: Int = 0,
    val nivelEstabilizador: NivelEstabilizador = NivelEstabilizador.OFF,
)

/** Telemetría ligera de rendimiento en vivo (útil para validación a 120 Hz). */
data class EstadisticasLienzo(
    val fpsEstimado: Float = 0f,
    val frameMsPromedio: Float = 0f,
    val zoomActual: Float = 1f,
    val paginaActualUnoBased: Int = 1,
    val totalPaginas: Int = 1,
    val totalTrazosDocumento: Int = 0,
    val frontBufferActivo: Boolean = false,
)

/**
 * Motor de Lienzo 120 Hz («Papel Calmo»):
 * - **Capa 1 (`VistaHojaTeselada`):** hardware-accelerated `View` dentro del árbol de Compose
 *   (compatible 100% con el blur real de `26dp` de `Haze`) que renderiza páginas reales en `pt`
 *   mediante teselas `512×512 px` cacheadas ([CacheTeselas]) e índice espacial `32×32 pt`
 *   ([IndiceEspacialDocumento]).
 * - **Capa 2 (Tinta Húmeda de Baja Latencia):** `CanvasFrontBufferedRenderer` (API 29+) sobre
 *   `SurfaceView` translúcido + `MotionEventPredictor` + `requestUnbufferedDispatch` leyendo
 *   todos los puntos históricos (`0 until event.historySize`), con transición sin parpadeo al
 *   consolidar el trazo en la tesela seca.
 */
class VistaLienzo @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    // --- Estado del documento y motor ---
    private var documento: Documento? = null
    private var archivoXopp: File? = null
    private var layoutDoc: LayoutDocumento = LayoutDocumento.VACIO
    private var modoDisposicionPaginas: ModoDisposicionPaginas = ModoDisposicionPaginas.UNA_COLUMNA
    var overlaysAvanzados: OverlaysAvanzadosLienzo = OverlaysAvanzadosLienzo()
        set(value) {
            val cambioFondo =
                field.ocultarFondo != value.ocultarFondo ||
                    field.recolorearPdfNoche != value.recolorearPdfNoche
            field = value
            if (cambioFondo) {
                vistaTeselada.invalidate()
            } else {
                vistaTeselada.postInvalidateOnAnimation()
            }
        }
    val indiceEspacial = IndiceEspacialDocumento()
    val cacheTeselas = CacheTeselas(alCompletarTesela = { vistaTeselada.postInvalidateOnAnimation() })
    val motorInstrumentos = MotorInstrumentos()
    private val renderizadorInstrumentos = RenderizadorInstrumentos()

    private val pxPorPtFisico: Float = calcularPxPorPtBase(context)
    private var camara = EstadoCamaraLienzo(pxPorPtBase = pxPorPtFisico)
    private var encuadreInicialPendiente = true
    private var paginaInicialPendiente = 0

    // --- Tema Papel Calmo ---
    private var esModoNoche = false
    private var colorDeskArgb = 0xFFEBE8E1.toInt()
    private var colorPapelArgb = 0xFFFAF8F4.toInt()
    private var colorBordeArgb = 0x171D1F24
    private var colorSombraArgb = 0x1A1E1B16

    // Márgenes de reposo Papel Calmo (2.1 de ESPECIFICACION_DISENO.md)
    private var margenSuperiorPx: Float = dpAPx(56f)
    private var margenInferiorPx: Float = dpAPx(18f)
    private var margenHorizontalPx: Float = dpAPx(20f)
    private val radioHojaBasePx: Float = dpAPx(16f)

    // --- Herramienta y trazo húmedo ---
    var configuracionTrazo: ConfiguracionTrazoActivo = ConfiguracionTrazoActivo()
    var permitirDibujoConDedo: Boolean = false
    var usarFrontBufferEnApi29: Boolean = true

    /** Delegados enchufables para `F3.3` (`GestorEntradaStylus`). */
    var delegadoEntrada: ((MotionEvent) -> Boolean)? = null
    var delegadoHover: ((MotionEvent) -> Unit)? = null

    fun conectarGestorEntrada(gestor: GestorEntradaStylus?) {
        delegadoEntrada = gestor?.let { g -> { ev -> g.procesarTouchEvent(ev) } }
        delegadoHover = gestor?.let { g -> { ev -> g.procesarHover(ev) } }
    }

    /** Callbacks hacia ViewModel / UI del Editor. */
    var alCambiarCamara: ((paginaActualUnoBased: Int, totalPaginas: Int, zoom: Float) -> Unit)? = null
    var alConsolidarTrazo: ((paginaIndice: Int, capaIndice: Int, trazo: ElementoPagina.Trazo) -> Unit)? = null
    var alTransformarImagen: ((
        paginaIndice: Int,
        capaIndice: Int,
        anterior: ElementoPagina.Imagen,
        nuevo: ElementoPagina.Imagen,
    ) -> Unit)? = null
    var alCambiarImagenSeleccionada: ((Long?) -> Unit)? = null
    var alCambiarInstrumentoActivo: ((InstrumentoGeometrico) -> Unit)? = null
    var alCambiarScrollEstado: ((
        fracY: Float,
        thumbY: Float,
        fracX: Float,
        thumbX: Float,
    ) -> Unit)? = null
    /** Callbacks para manipulación directa (1 dedo) de la caja de selección activa (`F4.3`). */
    var alHitTestSeleccionActiva: ((sx: Float, sy: Float) -> ZonaManijaSeleccion)? = null
    var alIniciarArrastreSeleccion: ((sx: Float, sy: Float, zona: ZonaManijaSeleccion) -> Boolean)? = null
    var alMoverArrastreSeleccion: ((sx: Float, sy: Float) -> Unit)? = null
    var alFinalizarArrastreSeleccion: (() -> Unit)? = null
    var alExpirarPuntosLaser: (() -> Unit)? = null
    var alExpirarResalteAudio: (() -> Unit)? = null

    /**
     * Arrastre de selección en vivo a 120 Hz (`F5.A3`): se asigna directamente desde el hilo UI
     * sin pasar por recomposición Compose ni invalidar `CacheTeselas` durante `ACTION_MOVE`.
     */
    var arrastreSeleccionVivo: ArrastreSeleccionVivo? = null
        set(value) {
            if (field !== value) {
                field = value
                vistaTeselada.postInvalidateOnAnimation()
            }
        }

    private data class EstadoImagenActiva(
        val paginaIndice: Int,
        val capaIndice: Int,
        var elementoOriginal: ElementoPagina.Imagen,
        var rectActualPt: RectanguloPt,
        val bitmap: Bitmap?,
        var arrastrando: Boolean = false,
        var manija: TransformadorImagen.ManijaImagen = TransformadorImagen.ManijaImagen.NINGUNA,
        var origenDragXPt: Float = 0f,
        var origenDragYPt: Float = 0f,
        var rectAlIniciarDrag: RectanguloPt = rectActualPt,
    )

    private var imagenActiva: EstadoImagenActiva? = null

    private data class TrazoPendienteTesela(
        val paginaIndice: Int,
        val trazo: ElementoPagina.Trazo,
        val generacionObjetivo: Long,
    )

    private val trazosPendientesDeTesela = ArrayList<TrazoPendienteTesela>()
    private var constructorHumedo: ConstructorTrazoHumedo? = null
    private var trazoHumedoUsaFrontBuffer: Boolean = false
    private var frontBufferPendienteLimpiar: Boolean = false
    private var puntoPredichoXPt: Float? = null
    private var puntoPredichoYPt: Float? = null

    // --- Sesión de borrador activo (`deleteStroke` / `standard`) y cursor visual ---
    private var sesionBorradoActiva: SesionBorrado? = null
    private var cursorBorradorActivo = false
    private var cursorBorradorXPx = 0f
    private var cursorBorradorYPx = 0f
    private var cursorBorradorRadioPx = 0f

    // --- Entrada táctil integrada (paneo + pellizco 2 dedos + OverScroller) ---
    private val overScroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private var predictor: MotionEventPredictor? = null

    private enum class ModoInteraccion { NINGUNO, DIBUJAR, PAN, PELLIZCO }
    private var modoInteraccion = ModoInteraccion.NINGUNO
    private var punteroPrincipalId = MotionEvent.INVALID_POINTER_ID
    private var ultimoX = 0f
    private var ultimoY = 0f
    private var distanciaPellizcoPrevia = 0f
    private var focoPellizcoPrevioX = 0f
    private var focoPellizcoPrevioY = 0f

    // --- Telemetría de frames ---
    private var ultimoFrameNs = 0L
    private var frameMsSuavizado = 8.33f
    private var ultimaPaginaReportada = -1
    private var ultimoZoomReportado = -1f

    // --- Subvistas (Capa 1 teselada + Capa 2 front-buffer) ---
    private val vistaTeselada: VistaHojaTeselada = VistaHojaTeselada(context)
    private var superficieHumeda: SurfaceView? = null
    private var frontBufferedRenderer: CanvasFrontBufferedRenderer<List<SegmentoHumedo>>? = null

    init {
        setWillNotDraw(true)
        motorInstrumentos.ajustarACuadriculaDocPt = { dx, dy -> ajustarDocPtACuadriculaPagina(dx, dy) }
        addView(
            vistaTeselada,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            superficieHumeda = SurfaceView(context).apply {
                setZOrderOnTop(true)
                holder.setFormat(PixelFormat.TRANSLUCENT)
                isFocusable = false
                isClickable = false
            }
            addView(
                superficieHumeda,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
            )
        }
        predictor = try {
            MotionEventPredictor.newInstance(this)
        } catch (_: Throwable) {
            null
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && usarFrontBufferEnApi29) {
            inicializarFrontBufferApi29()
        }
    }

    override fun onDetachedFromWindow() {
        liberarFrontBuffer()
        overScroller.forceFinished(true)
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    fun liberarRecursos() {
        liberarFrontBuffer()
        cacheTeselas.close()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun inicializarFrontBufferApi29() {
        val sv = superficieHumeda ?: return
        if (frontBufferedRenderer != null) return
        try {
            frontBufferedRenderer = CanvasFrontBufferedRenderer(
                sv,
                object : CanvasFrontBufferedRenderer.Callback<List<SegmentoHumedo>> {
                    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    private val path = Path()

                    override fun onDrawFrontBufferedLayer(
                        canvas: Canvas,
                        bufferWidth: Int,
                        bufferHeight: Int,
                        param: List<SegmentoHumedo>,
                    ) {
                        if (param.isEmpty()) return
                        val primero = param.first()
                        val marco = layoutDoc.marcos.getOrNull(primero.paginaIndice) ?: return
                        val escala = camara.pxPorPt
                        val leftPx = marco.leftPt * escala - camara.scrollX
                        val topPx = marco.topPt * escala - camara.scrollY
                        val rightPx = marco.rightPt * escala - camara.scrollX
                        val bottomPx = marco.bottomPt * escala - camara.scrollY

                        val paginaFb = documento?.paginas?.getOrNull(primero.paginaIndice)
                        val recolorearNoche = paginaFb?.fondo?.let { fondo ->
                            RenderizadorFondo.debeRecolorearTintaOscura(
                                fondo = fondo,
                                modoNoche = esModoNoche,
                                recolorearPdfNoche = overlaysAvanzados.recolorearPdfNoche,
                                ocultarFondo = overlaysAvanzados.ocultarFondo,
                            )
                        } == true

                        canvas.save()
                        canvas.clipRect(leftPx, topPx, rightPx, bottomPx)
                        canvas.translate(leftPx, topPx)
                        canvas.scale(escala, escala)

                        for (seg in param) {
                            val colorVisual = if (recolorearNoche && seg.tool == HerramientaTrazo.PEN) {
                                val r = (seg.colorArgb ushr 16) and 0xFF
                                val g = (seg.colorArgb ushr 8) and 0xFF
                                val b = seg.colorArgb and 0xFF
                                if (0.299f * r + 0.587f * g + 0.114f * b < 48f) {
                                    ((seg.colorArgb ushr 24) shl 24) or 0xEAE8E3
                                } else {
                                    seg.colorArgb
                                }
                            } else {
                                seg.colorArgb
                            }
                            if (seg.esPrimerPunto) {
                                paint.reset()
                                paint.isAntiAlias = true
                                paint.style = Paint.Style.FILL
                                paint.color = colorVisual
                                canvas.drawCircle(seg.x0Pt, seg.y0Pt, max(0.15f, seg.w0Pt * 0.5f), paint)
                            } else {
                                MotorTrazo.dibujarSegmentoCapsula(
                                    canvas = canvas,
                                    x0 = seg.x0Pt,
                                    y0 = seg.y0Pt,
                                    w0 = seg.w0Pt,
                                    x1 = seg.x1Pt,
                                    y1 = seg.y1Pt,
                                    w1 = seg.w1Pt,
                                    colorArgb = colorVisual,
                                    paintFill = paint,
                                    pathTemporal = path,
                                )
                            }
                        }
                        canvas.restore()
                    }

                    override fun onDrawMultiBufferedLayer(
                        canvas: Canvas,
                        bufferWidth: Int,
                        bufferHeight: Int,
                        params: Collection<List<SegmentoHumedo>>,
                    ) {
                        // La tinta seca se dibuja en `VistaHojaTeselada` + `CacheTeselas`
                        // para que el blur real de 26dp de Haze capture el documento completo.
                    }
                },
            )
        } catch (_: Throwable) {
            frontBufferedRenderer = null
        }
    }

    private fun liberarFrontBuffer() {
        try {
            frontBufferedRenderer?.release(true)
        } catch (_: Throwable) {
        }
        frontBufferedRenderer = null
    }

    // --- API pública de documento, tema y navegación ---

    fun cargarDocumento(
        documento: Documento,
        archivoXopp: File? = null,
        conservarVista: Boolean = false,
        paginaInicialCeroBased: Int = 0,
    ) {
        cancelarTrazoHumedo()
        cancelarBorrado()
        deseleccionarImagen(notificar = false)
        overScroller.forceFinished(true)
        trazosPendientesDeTesela.clear()

        this.documento = documento
        this.archivoXopp = archivoXopp
        this.layoutDoc = LayoutDocumento.calcular(documento.paginas, modoDisposicion = modoDisposicionPaginas)
        indiceEspacial.reconstruir(documento)
        cacheTeselas.configurarDocumento(documento, indiceEspacial, archivoXopp)

        if (!conservarVista) {
            encuadreInicialPendiente = true
            paginaInicialPendiente = paginaInicialCeroBased.coerceIn(0, (documento.cantidadPaginas - 1).coerceAtLeast(0))
            if (width > 0 && height > 0) {
                aplicarEncuadreInicial()
            }
        } else {
            camara = acotarCamara(camara)
            notificarCambioCamaraSiAplica(forzar = true)
        }
        vistaTeselada.invalidate()
    }

    fun documentoActual(): Documento? = documento
    fun layoutActual(): LayoutDocumento = layoutDoc
    fun camaraActual(): EstadoCamaraLienzo = camara

    fun actualizarTema(
        esOscuro: Boolean,
        colorDeskArgb: Int,
        colorPapelArgb: Int,
        colorBordeArgb: Int,
        colorSombraArgb: Int,
    ) {
        val cambioModo = this.esModoNoche != esOscuro
        this.esModoNoche = esOscuro
        this.colorDeskArgb = colorDeskArgb
        this.colorPapelArgb = colorPapelArgb
        this.colorBordeArgb = colorBordeArgb
        this.colorSombraArgb = colorSombraArgb
        if (cambioModo) {
            vistaTeselada.invalidate()
        } else {
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    fun actualizarMargenesReposoPx(
        superiorPx: Float = this.margenSuperiorPx,
        inferiorPx: Float = this.margenInferiorPx,
        horizontalPx: Float = this.margenHorizontalPx,
    ) {
        if (
            abs(superiorPx - margenSuperiorPx) < 0.5f &&
            abs(inferiorPx - margenInferiorPx) < 0.5f &&
            abs(horizontalPx - margenHorizontalPx) < 0.5f
        ) return
        margenSuperiorPx = superiorPx
        margenInferiorPx = inferiorPx
        margenHorizontalPx = horizontalPx
        camara = acotarCamara(camara)
        vistaTeselada.postInvalidateOnAnimation()
    }

    /** Notifica al caché que una región en `pt` cambió (p. ej. tras borrar, deshacer o editar). */
    fun notificarRegionModificada(paginaIndice: Int, regionPt: RectanguloPt) {
        cacheTeselas.invalidarRegion(paginaIndice, regionPt)
        vistaTeselada.postInvalidateOnAnimation()
    }

    /** Reconstruye layout e índice tras añadir, borrar o cambiar tamaño/fondo de páginas. */
    fun notificarDocumentoCambiado(paginaModificada: Int? = null) {
        val doc = documento ?: return
        layoutDoc = LayoutDocumento.calcular(doc.paginas, modoDisposicion = modoDisposicionPaginas)
        if (paginaModificada != null && paginaModificada in doc.paginas.indices) {
            indiceEspacial.reconstruirPagina(paginaModificada, doc.paginas[paginaModificada])
            cacheTeselas.invalidarPagina(paginaModificada)
        } else {
            indiceEspacial.reconstruir(doc)
            cacheTeselas.invalidarTodo()
        }
        camara = acotarCamara(camara)
        notificarCambioCamaraSiAplica(forzar = true)
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun establecerModoDisposicion(modo: ModoDisposicionPaginas) {
        if (modoDisposicionPaginas == modo) return
        modoDisposicionPaginas = modo
        val doc = documento ?: return
        val pagActual = paginaActualCeroBased()
        layoutDoc = LayoutDocumento.calcular(doc.paginas, modoDisposicion = modo)
        if (width > 0 && height > 0) {
            encajarAnchoActual()
            irAPagina(pagActual)
        } else {
            camara = acotarCamara(camara)
            notificarCambioCamaraSiAplica(forzar = true)
            vistaTeselada.invalidate()
        }
    }

    fun encajarAnchoActual() {
        if (width <= 0 || height <= 0) return
        overScroller.forceFinished(true)
        camara = EstadoCamaraLienzo.calcularEncuadreInicial(
            layout = layoutDoc,
            viewportAnchoPx = width,
            viewportAltoPx = height,
            pxPorPtBase = pxPorPtFisico,
            margenSuperiorPx = margenSuperiorPx,
            margenInferiorPx = margenInferiorPx,
            margenHorizontalPx = margenHorizontalPx,
        )
        notificarCambioCamaraSiAplica(forzar = true)
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun irAProgresoScrollVertical(fraccion: Float) {
        if (height <= 0) return
        overScroller.forceFinished(true)
        val dispH = height - margenSuperiorPx - margenInferiorPx
        val docHpx = layoutDoc.altoTotalPt * camara.pxPorPt
        val maxScroll = max(0f, docHpx - dispH)
        val scrollY = (-margenSuperiorPx) + maxScroll * fraccion.coerceIn(0f, 1f)
        camara = acotarCamara(camara.copy(scrollY = scrollY))
        notificarCambioCamaraSiAplica()
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun irAProgresoScrollHorizontal(fraccion: Float) {
        if (width <= 0) return
        overScroller.forceFinished(true)
        val docWpx = layoutDoc.anchoMaximoPt * camara.pxPorPt
        val minS = -margenHorizontalPx
        val maxS = max(minS, docWpx - width + margenHorizontalPx)
        val scrollX = minS + (maxS - minS) * fraccion.coerceIn(0f, 1f)
        camara = acotarCamara(camara.copy(scrollX = scrollX))
        notificarCambioCamaraSiAplica()
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun desplazar(dxPx: Float, dyPx: Float) {
        overScroller.forceFinished(true)
        camara = acotarCamara(camara.copy(scrollX = camara.scrollX - dxPx, scrollY = camara.scrollY - dyPx))
        notificarCambioCamaraSiAplica()
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun aplicarFling(velocidadXPx: Float, velocidadYPx: Float) {
        if (width <= 0 || height <= 0) return
        val escala = camara.pxPorPt
        val docWpx = layoutDoc.anchoMaximoPt * escala
        val docHpx = layoutDoc.altoTotalPt * escala

        val minX = if (docWpx + margenHorizontalPx * 2f <= width) {
            ((docWpx - width) * 0.5f).roundToInt()
        } else {
            (-margenHorizontalPx).roundToInt()
        }
        val maxX = if (docWpx + margenHorizontalPx * 2f <= width) {
            minX
        } else {
            (docWpx - width + margenHorizontalPx).roundToInt()
        }

        val dispH = height - margenSuperiorPx - margenInferiorPx
        val minY = if (docHpx <= dispH) {
            ((docHpx - dispH) * 0.5f - margenSuperiorPx).roundToInt()
        } else {
            (-margenSuperiorPx).roundToInt()
        }
        val maxY = if (docHpx <= dispH) {
            minY
        } else {
            (docHpx - height + margenInferiorPx).roundToInt()
        }

        overScroller.forceFinished(true)
        overScroller.fling(
            camara.scrollX.roundToInt(),
            camara.scrollY.roundToInt(),
            (-velocidadXPx).roundToInt(),
            (-velocidadYPx).roundToInt(),
            min(minX, maxX),
            max(minX, maxX),
            min(minY, maxY),
            max(minY, maxY),
        )
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun aplicarZoom(factor: Float, focoX: Float = width * 0.5f, focoY: Float = height * 0.5f) {
        establecerZoom(camara.zoom * factor, focoX, focoY)
    }

    fun establecerZoom(nuevoZoom: Float, focoX: Float = width * 0.5f, focoY: Float = height * 0.5f) {
        overScroller.forceFinished(true)
        camara = EstadoCamaraLienzo.aplicarZoomEnFoco(
            camara = camara,
            nuevoZoom = nuevoZoom,
            focoX = focoX,
            focoY = focoY,
            layout = layoutDoc,
            viewportAnchoPx = width,
            viewportAltoPx = height,
            margenSuperiorPx = margenSuperiorPx,
            margenInferiorPx = margenInferiorPx,
            margenHorizontalPx = margenHorizontalPx,
        )
        notificarCambioCamaraSiAplica()
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun irAPagina(paginaIndice: Int) {
        val marco = layoutDoc.marcos.getOrNull(paginaIndice) ?: return
        overScroller.forceFinished(true)
        val escala = camara.pxPorPt
        val candidato = if (modoDisposicionPaginas == ModoDisposicionPaginas.HORIZONTAL) {
            camara.copy(
                scrollX = marco.leftPt * escala - margenHorizontalPx,
                scrollY = marco.topPt * escala - margenSuperiorPx,
            )
        } else {
            camara.copy(scrollY = marco.topPt * escala - margenSuperiorPx)
        }
        camara = acotarCamara(candidato)
        notificarCambioCamaraSiAplica(forzar = true)
        vistaTeselada.postInvalidateOnAnimation()
    }

    /**
     * Centra la cámara exactamente sobre `(xPt, yPt)` de [paginaIndice] (usado por el Índice de
     * Audios `F5.A12` para llevar al usuario a la ficha sobre la hoja y mostrar el parpadeo sutil).
     */
    fun irAPuntoEnPagina(paginaIndice: Int, xPt: Float, yPt: Float) {
        val marco = layoutDoc.marcos.getOrNull(paginaIndice) ?: return
        overScroller.forceFinished(true)
        val escala = camara.pxPorPt
        val docXPt = marco.leftPt + xPt + 48f
        val docYPt = marco.topPt + yPt
        val targetScrollY = docYPt * escala - height * 0.45f
        val docAnchoPx = layoutDoc.anchoMaximoPt * escala
        val targetScrollX = if (docAnchoPx + margenHorizontalPx * 2f > width) {
            docXPt * escala - width * 0.5f
        } else {
            camara.scrollX
        }
        camara = acotarCamara(camara.copy(scrollX = targetScrollX, scrollY = targetScrollY))
        notificarCambioCamaraSiAplica(forzar = true)
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun pantallaAPaginaPt(sx: Float, sy: Float): PosicionEnPagina? {
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        return layoutDoc.paginaEnPuntoDoc(dx, dy)
    }

    fun estadisticasRendimiento(): EstadisticasLienzo {
        val totalPags = max(1, layoutDoc.marcos.size)
        val pagActual = (paginaActualCeroBased() + 1).coerceIn(1, totalPags)
        val fps = if (frameMsSuavizado > 0.1f) (1000f / frameMsSuavizado).coerceAtMost(120f) else 0f
        return EstadisticasLienzo(
            fpsEstimado = fps,
            frameMsPromedio = frameMsSuavizado,
            zoomActual = camara.zoom,
            paginaActualUnoBased = pagActual,
            totalPaginas = totalPags,
            totalTrazosDocumento = documento?.totalTrazos() ?: 0,
            frontBufferActivo = frontBufferedRenderer?.isValid() == true,
        )
    }

    /** Limpia cualquier trazo pendiente de transición de tesela (útil tras Undo o borrado). */
    fun limpiarPendientesDeTesela(paginaIndice: Int? = null) {
        if (paginaIndice == null) {
            trazosPendientesDeTesela.clear()
        } else {
            trazosPendientesDeTesela.removeAll { it.paginaIndice == paginaIndice }
        }
    }

    // --- Instrumentos geométricos directos (`F4.1`: Regla, Escuadra, Compás + 2 dedos) ---

    fun tieneInstrumentoActivo(): Boolean =
        motorInstrumentos.instrumentoActivo != InstrumentoGeometrico.NINGUNO

    fun establecerInstrumento(instrumento: InstrumentoGeometrico) {
        if (motorInstrumentos.instrumentoActivo == instrumento) return
        val escala = camara.pxPorPt.coerceAtLeast(0.25f)
        val (cxDoc, cyDoc) = if (width > 0 && height > 0) {
            camara.pantallaADocPt(width * 0.5f, height * 0.48f)
        } else {
            297.6f to 320f
        }
        val anchoVisPt = if (width > 0) width / escala else null
        val altoVisPt = if (height > 0) height / escala else null
        motorInstrumentos.seleccionarInstrumento(
            instrumento = instrumento,
            centroDocXPt = cxDoc,
            centroDocYPt = cyDoc,
            anchoVisiblePt = anchoVisPt,
            altoVisiblePt = altoVisPt,
            alternarSiMismo = false,
        )
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun establecerImanesInstrumentos(imanCuadricula: Boolean, imanAngulos: Boolean) {
        motorInstrumentos.imanCuadricula = imanCuadricula
        motorInstrumentos.imanAngulos = imanAngulos
    }

    fun iniciarInteraccionInstrumento(sx: Float, sy: Float): Boolean {
        if (!tieneInstrumentoActivo()) return false
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        val antes = motorInstrumentos.instrumentoActivo
        val consumido = motorInstrumentos.iniciarInteraccion(
            docXPt = dx,
            docYPt = dy,
            pxPorPt = camara.pxPorPt,
            densidad = resources.displayMetrics.density,
        )
        if (consumido) {
            overScroller.forceFinished(true)
            if (motorInstrumentos.instrumentoActivo != antes) {
                alCambiarInstrumentoActivo?.invoke(motorInstrumentos.instrumentoActivo)
            }
            vistaTeselada.invalidate()
        }
        return consumido
    }

    fun moverInteraccionInstrumento(sx: Float, sy: Float) {
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        if (motorInstrumentos.moverInteraccion(dx, dy)) {
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    fun finalizarInteraccionInstrumento() {
        motorInstrumentos.finalizarInteraccion()
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun dosDedosSobreInstrumento(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        if (!tieneInstrumentoActivo()) return false
        val (dx1, dy1) = camara.pantallaADocPt(x1, y1)
        val (dx2, dy2) = camara.pantallaADocPt(x2, y2)
        return motorInstrumentos.dosDedosSobreInstrumento(
            docX1Pt = dx1,
            docY1Pt = dy1,
            docX2Pt = dx2,
            docY2Pt = dy2,
            pxPorPt = camara.pxPorPt,
            densidad = resources.displayMetrics.density,
        )
    }

    fun iniciarMultitouchInstrumento(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        if (!tieneInstrumentoActivo()) return false
        val (dx1, dy1) = camara.pantallaADocPt(x1, y1)
        val (dx2, dy2) = camara.pantallaADocPt(x2, y2)
        overScroller.forceFinished(true)
        return motorInstrumentos.iniciarMultitouch(dx1, dy1, dx2, dy2)
    }

    fun moverMultitouchInstrumento(x1: Float, y1: Float, x2: Float, y2: Float) {
        val (dx1, dy1) = camara.pantallaADocPt(x1, y1)
        val (dx2, dy2) = camara.pantallaADocPt(x2, y2)
        if (
            motorInstrumentos.moverMultitouch(
                docX1Pt = dx1,
                docY1Pt = dy1,
                docX2Pt = dx2,
                docY2Pt = dy2,
                pxPorPt = camara.pxPorPt,
                densidad = resources.displayMetrics.density,
            )
        ) {
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    fun finalizarMultitouchInstrumento() {
        motorInstrumentos.finalizarMultitouch()
        vistaTeselada.postInvalidateOnAnimation()
    }

    private fun ajustarDocPtACuadriculaPagina(docXPt: Float, docYPt: Float): Pair<Float, Float> {
        val pos = layoutDoc.paginaEnPuntoDoc(docXPt, docYPt, margenToleranciaPt = 200f)
        val marco = pos?.let { layoutDoc.marcos.getOrNull(it.paginaIndice) }
        val fondo = pos?.let { documento?.paginas?.getOrNull(it.paginaIndice)?.fondo as? FondoPagina.Solido }
        val paso = fondo?.parametrosConfig()?.get("r1")?.toFloatOrNull()?.takeIf { it > 2f }
            ?: RenderizadorFondo.PASO_CUADRICULA_PT
        return if (marco != null) {
            val lx = round((docXPt - marco.leftPt) / paso) * paso
            val ly = round((docYPt - marco.topPt) / paso) * paso
            (marco.leftPt + lx) to (marco.topPt + ly)
        } else {
            (round(docXPt / paso) * paso) to (round(docYPt / paso) * paso)
        }
    }

    // --- Selección, movimiento y redimensionamiento directo de imágenes `<image>` (`F3.6`) ---

    fun tieneImagenSeleccionada(): Boolean = imagenActiva != null

    fun seleccionarImagenPorId(paginaIndice: Int, capaIndice: Int, imagenId: Long): Boolean {
        val doc = documento ?: return false
        val pag = doc.paginas.getOrNull(paginaIndice) ?: return false
        val capa = pag.capas.getOrNull(capaIndice) ?: return false
        val img = capa.elementos.firstOrNull { it.id == imagenId } as? ElementoPagina.Imagen ?: return false
        val bmp = if (img.pngBytes.isNotEmpty()) {
            BitmapFactory.decodeByteArray(img.pngBytes, 0, img.pngBytes.size)
        } else {
            null
        }
        imagenActiva = EstadoImagenActiva(
            paginaIndice = paginaIndice,
            capaIndice = capaIndice,
            elementoOriginal = img,
            rectActualPt = img.boundingBox(),
            bitmap = bmp,
        )
        alCambiarImagenSeleccionada?.invoke(img.id)
        vistaTeselada.invalidate()
        return true
    }

    fun seleccionarImagenEnPunto(sx: Float, sy: Float): Boolean {
        val doc = documento ?: return false
        val pos = pantallaAPaginaPt(sx, sy) ?: return false
        val pag = doc.paginas.getOrNull(pos.paginaIndice) ?: return false
        for (cIdx in pag.capas.indices.reversed()) {
            val capa = pag.capas[cIdx]
            if (!capa.visible) continue
            for (elIdx in capa.elementos.indices.reversed()) {
                val el = capa.elementos[elIdx] as? ElementoPagina.Imagen ?: continue
                if (pos.xPt in el.left..el.right && pos.yPt in el.top..el.bottom) {
                    return seleccionarImagenPorId(pos.paginaIndice, cIdx, el.id)
                }
            }
        }
        return false
    }

    fun deseleccionarImagen(notificar: Boolean = true) {
        val previa = imagenActiva
        imagenActiva = null
        if (previa != null) {
            if (notificar) alCambiarImagenSeleccionada?.invoke(null)
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    /**
     * Si hay una imagen seleccionada y `(sx, sy)` toca su cuerpo o alguna de sus 4 manijas de esquina,
     * inicia arrastre/redimensionamiento en vivo y devuelve `true`. Si toca fuera, deselecciona y devuelve `false`.
     */
    fun iniciarInteraccionImagen(sx: Float, sy: Float): Boolean {
        val activa = imagenActiva ?: return false
        val marco = layoutDoc.marcos.getOrNull(activa.paginaIndice) ?: run {
            deseleccionarImagen()
            return false
        }
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        val xPt = dx - marco.leftPt
        val yPt = dy - marco.topPt
        val toleranciaPt = max(14f, dpAPx(22f) / camara.pxPorPt.coerceAtLeast(0.25f))
        val manija = TransformadorImagen.hitTestManija(xPt, yPt, activa.rectActualPt, toleranciaPt)
        if (manija == TransformadorImagen.ManijaImagen.NINGUNA) {
            deseleccionarImagen()
            return false
        }
        overScroller.forceFinished(true)
        activa.arrastrando = true
        activa.manija = manija
        activa.origenDragXPt = xPt
        activa.origenDragYPt = yPt
        activa.rectAlIniciarDrag = activa.rectActualPt
        vistaTeselada.invalidate()
        return true
    }

    fun moverInteraccionImagen(sx: Float, sy: Float) {
        val activa = imagenActiva ?: return
        if (!activa.arrastrando) return
        val marco = layoutDoc.marcos.getOrNull(activa.paginaIndice) ?: return
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        val xPt = dx - marco.leftPt
        val yPt = dy - marco.topPt
        activa.rectActualPt = TransformadorImagen.aplicarArrastre(
            rectInicial = activa.rectAlIniciarDrag,
            manija = activa.manija,
            dxPt = xPt - activa.origenDragXPt,
            dyPt = yPt - activa.origenDragYPt,
            anchoPagPt = marco.widthPt,
            altoPagPt = marco.heightPt,
            mantenerAspecto = true,
        )
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun finalizarInteraccionImagen() {
        val activa = imagenActiva ?: return
        if (!activa.arrastrando) return
        activa.arrastrando = false
        val orig = activa.elementoOriginal
        val r = activa.rectActualPt
        val cambio =
            abs(orig.left - r.left) > 0.5f ||
            abs(orig.top - r.top) > 0.5f ||
            abs(orig.right - r.right) > 0.5f ||
            abs(orig.bottom - r.bottom) > 0.5f
        if (cambio) {
            val nuevo = ElementoPagina.Imagen(
                left = r.left,
                top = r.top,
                right = r.right,
                bottom = r.bottom,
                pngBytes = orig.pngBytes,
                id = orig.id,
            )
            activa.elementoOriginal = nuevo
            alTransformarImagen?.invoke(activa.paginaIndice, activa.capaIndice, orig, nuevo)
        }
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun cancelarInteraccionImagen() {
        val activa = imagenActiva ?: return
        if (activa.arrastrando) {
            activa.arrastrando = false
            activa.rectActualPt = activa.rectAlIniciarDrag
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    // --- API de borrador en vivo (`deleteStroke` y `standard` splitting) ---

    fun iniciarBorrado(
        sx: Float,
        sy: Float,
        modoStandardSplit: Boolean,
        radioPt: Float,
    ): Boolean {
        val doc = documento ?: return false
        val pos = pantallaAPaginaPt(sx, sy) ?: return false
        val pagina = doc.paginas.getOrNull(pos.paginaIndice) ?: return false
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = configuracionTrazo.capaActiva.coerceIn(0, pagina.capas.lastIndex)

        overScroller.forceFinished(true)
        val sesion = SesionBorrado(
            paginaIndice = pos.paginaIndice,
            capaIndice = capaIdx,
            modoStandardSplit = modoStandardSplit,
            radioPt = radioPt.coerceAtLeast(1f),
            pagina = pagina,
            indicePagina = indiceEspacial.obtenerPagina(pos.paginaIndice),
        )
        sesionBorradoActiva = sesion
        cursorBorradorActivo = true
        cursorBorradorXPx = sx
        cursorBorradorYPx = sy
        cursorBorradorRadioPx = max(6f, radioPt * camara.pxPorPt)

        val cambio = sesion.borrarHasta(pos.xPt, pos.yPt)
        val regionSucia = cambio.regionSuciaPt
        if (cambio.huboCambios && regionSucia != null) {
            trazosPendientesDeTesela.removeAll { it.paginaIndice == sesion.paginaIndice }
            doc.modificadoUtc = System.currentTimeMillis()
            cacheTeselas.invalidarRegion(sesion.paginaIndice, regionSucia)
        }
        vistaTeselada.invalidate()
        return true
    }

    fun moverBorrado(sx: Float, sy: Float) {
        val sesion = sesionBorradoActiva ?: return
        cursorBorradorActivo = true
        cursorBorradorXPx = sx
        cursorBorradorYPx = sy
        cursorBorradorRadioPx = max(6f, sesion.radioPt * camara.pxPorPt)

        val marco = layoutDoc.marcos.getOrNull(sesion.paginaIndice) ?: return
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        val xPt = (dx - marco.leftPt).coerceIn(0f, marco.widthPt)
        val yPt = (dy - marco.topPt).coerceIn(0f, marco.heightPt)

        val cambio = sesion.borrarHasta(xPt, yPt)
        val regionSucia = cambio.regionSuciaPt
        if (cambio.huboCambios && regionSucia != null) {
            trazosPendientesDeTesela.removeAll { it.paginaIndice == sesion.paginaIndice }
            documento?.modificadoUtc = System.currentTimeMillis()
            cacheTeselas.invalidarRegion(sesion.paginaIndice, regionSucia)
        }
        vistaTeselada.postInvalidateOnAnimation()
    }

    fun finalizarBorrado(): LoteBorradoFinalizado? {
        val sesion = sesionBorradoActiva
        sesionBorradoActiva = null
        cursorBorradorActivo = false
        vistaTeselada.postInvalidateOnAnimation()
        return sesion?.finalizar()
    }

    fun cancelarBorrado() {
        sesionBorradoActiva = null
        if (cursorBorradorActivo) {
            cursorBorradorActivo = false
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    // --- API de tinta húmeda (usada internamente y por `F3.3` GestorEntradaStylus) ---

    fun iniciarTrazoHumedo(sx: Float, sy: Float, presion: Float): Boolean {
        val doc = documento ?: return false
        val cfg = configuracionTrazo
        val (docXRaw, docYRaw) = camara.pantallaADocPt(sx, sy)
        val puedeGuiar = (cfg.tool == HerramientaTrazo.PEN || cfg.tool == HerramientaTrazo.HIGHLIGHTER) &&
            tieneInstrumentoActivo()

        val (docX, docY) = if (puedeGuiar) {
            val imantado = motorInstrumentos.iniciarTrazoGuiado(
                docXPt = docXRaw,
                docYPt = docYRaw,
                pxPorPt = camara.pxPorPt,
                densidad = resources.displayMetrics.density,
            )
            imantado.docXPt to imantado.docYPt
        } else {
            motorInstrumentos.limpiarTrazoGuiado()
            docXRaw to docYRaw
        }

        val pos = layoutDoc.paginaEnPuntoDoc(docX, docY)
            ?: layoutDoc.paginaEnPuntoDoc(docXRaw, docYRaw)
            ?: run {
                motorInstrumentos.limpiarTrazoGuiado()
                return false
            }
        val pagina = doc.paginas.getOrNull(pos.paginaIndice) ?: run {
            motorInstrumentos.limpiarTrazoGuiado()
            return false
        }
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = cfg.capaActiva.coerceIn(0, pagina.capas.lastIndex)

        overScroller.forceFinished(true)
        puntoPredichoXPt = null
        puntoPredichoYPt = null

        val esGuiado = motorInstrumentos.modoTrazoGuiado != ModoImanTrazo.NINGUNO
        val builder = ConstructorTrazoHumedo(
            paginaIndice = pos.paginaIndice,
            capaIndice = capaIdx,
            tool = cfg.tool,
            colorArgb = cfg.colorArgb,
            anchoBasePt = cfg.anchoBasePt,
            estiloLinea = cfg.estiloLinea,
            capStyle = cfg.capStyle,
            rellenoAlpha = cfg.rellenoAlpha,
            curvaPresion = if (esGuiado) CurvaPresion.SIN_PRESION else cfg.curvaPresion,
            nivelEstabilizador = if (esGuiado) NivelEstabilizador.OFF else cfg.nivelEstabilizador,
        )
        if (esGuiado) {
            builder.agregarPuntoExacto(pos.xPt, pos.yPt)
        } else {
            builder.agregarPunto(pos.xPt, pos.yPt, presion)
        }
        constructorHumedo = builder

        val esDiscontinuo = cfg.estiloLinea != EstiloLinea.PLAIN
        val alphaColor = (cfg.colorArgb ushr 24) and 0xFF
        val fb = frontBufferedRenderer
        trazoHumedoUsaFrontBuffer =
            usarFrontBufferEnApi29 &&
            fb != null &&
            fb.isValid() &&
            cfg.tool == HerramientaTrazo.PEN &&
            !esDiscontinuo &&
            !esGuiado &&
            cfg.rellenoAlpha == null &&
            alphaColor >= 250

        if (trazoHumedoUsaFrontBuffer) {
            if (frontBufferPendienteLimpiar) {
                frontBufferPendienteLimpiar = false
                try {
                    fb?.cancel()
                } catch (_: Throwable) {
                }
            }
            val segs = builder.consumirSegmentosNuevos()
            if (segs.isNotEmpty()) {
                fb?.renderFrontBufferedLayer(segs)
            }
        } else {
            if (frontBufferPendienteLimpiar) {
                frontBufferPendienteLimpiar = false
                try {
                    fb?.cancel()
                } catch (_: Throwable) {
                }
            }
            vistaTeselada.invalidate()
        }
        return true
    }

    fun agregarPuntoTrazoHumedo(sx: Float, sy: Float, presion: Float) {
        val builder = constructorHumedo ?: return
        val marco = layoutDoc.marcos.getOrNull(builder.paginaIndice) ?: return
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        if (motorInstrumentos.modoTrazoGuiado != ModoImanTrazo.NINGUNO) {
            val puntosGuiados = motorInstrumentos.avanzarTrazoGuiado(
                docXPt = dx,
                docYPt = dy,
                pxPorPt = camara.pxPorPt,
                densidad = resources.displayMetrics.density,
            )
            if (motorInstrumentos.esTrazoLineaRectaGuiada) {
                if (puntosGuiados.isNotEmpty()) {
                    val (iniDocX, iniDocY) = motorInstrumentos.inicioLineaRectaDocPt()
                    val (finDocX, finDocY) = puntosGuiados.last()
                    val x0 = (iniDocX - marco.leftPt).coerceIn(0f, marco.widthPt)
                    val y0 = (iniDocY - marco.topPt).coerceIn(0f, marco.heightPt)
                    val x1 = (finDocX - marco.leftPt).coerceIn(0f, marco.widthPt)
                    val y1 = (finDocY - marco.topPt).coerceIn(0f, marco.heightPt)
                    builder.fijarLineaRecta(x0, y0, x1, y1)
                }
            } else {
                for ((gx, gy) in puntosGuiados) {
                    val xPt = (gx - marco.leftPt).coerceIn(0f, marco.widthPt)
                    val yPt = (gy - marco.topPt).coerceIn(0f, marco.heightPt)
                    builder.agregarPuntoExacto(xPt, yPt)
                }
            }
            return
        }
        val xPt = (dx - marco.leftPt).coerceIn(0f, marco.widthPt)
        val yPt = (dy - marco.topPt).coerceIn(0f, marco.heightPt)
        builder.agregarPunto(xPt, yPt, presion)
    }

    fun confirmarLotePuntosHumedo(eventoPredicho: MotionEvent? = null) {
        val builder = constructorHumedo ?: return
        val marco = layoutDoc.marcos.getOrNull(builder.paginaIndice)
        val esGuiado = motorInstrumentos.modoTrazoGuiado != ModoImanTrazo.NINGUNO

        if (!esGuiado && eventoPredicho != null && marco != null && eventoPredicho.pointerCount > 0) {
            val (pdx, pdy) = camara.pantallaADocPt(eventoPredicho.x, eventoPredicho.y)
            puntoPredichoXPt = (pdx - marco.leftPt).coerceIn(0f, marco.widthPt)
            puntoPredichoYPt = (pdy - marco.topPt).coerceIn(0f, marco.heightPt)
        } else {
            puntoPredichoXPt = null
            puntoPredichoYPt = null
        }

        if (trazoHumedoUsaFrontBuffer) {
            val segs = builder.consumirSegmentosNuevos()
            if (segs.isNotEmpty()) {
                frontBufferedRenderer?.renderFrontBufferedLayer(segs)
            }
        } else {
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    /**
     * Descarta inmediatamente el trazo tentativo del front-buffer y del lienzo sin dejar
     * mancha en la hoja (esencial para el gesto «Punta quieta» de `F3.3`).
     */
    fun cancelarTrazoHumedo() {
        val usabaFb = trazoHumedoUsaFrontBuffer
        constructorHumedo = null
        trazoHumedoUsaFrontBuffer = false
        puntoPredichoXPt = null
        puntoPredichoYPt = null
        motorInstrumentos.limpiarTrazoGuiado()
        if (usabaFb) {
            try {
                frontBufferedRenderer?.cancel()
            } catch (_: Throwable) {
            }
        }
        vistaTeselada.postInvalidateOnAnimation()
    }

    /**
     * Consolida el trazo húmedo en `ModeloDocumento`, actualiza `IndiceEspacialDocumento`
     * e invalida únicamente las teselas intersectadas por su `boundingBox`, manteniendo
     * transición 100% sin parpadeo hasta que las nuevas teselas secas queden listas.
     */
    fun finalizarTrazoHumedo(): Pair<Int, ElementoPagina.Trazo>? {
        val builder = constructorHumedo ?: return null
        val usabaFb = trazoHumedoUsaFrontBuffer
        constructorHumedo = null
        trazoHumedoUsaFrontBuffer = false
        puntoPredichoXPt = null
        puntoPredichoYPt = null
        motorInstrumentos.limpiarTrazoGuiado()

        val trazo = builder.consolidar()
        val doc = documento
        if (trazo == null || doc == null) {
            if (usabaFb) {
                try {
                    frontBufferedRenderer?.cancel()
                } catch (_: Throwable) {
                }
            }
            vistaTeselada.postInvalidateOnAnimation()
            return null
        }

        val pagina = doc.paginas.getOrNull(builder.paginaIndice) ?: return null
        val capa = pagina.capas.getOrNull(builder.capaIndice) ?: pagina.asegurarCapaActiva()
        capa.elementos.add(trazo)
        doc.modificadoUtc = System.currentTimeMillis()
        indiceEspacial.agregarElemento(builder.paginaIndice, builder.capaIndice, trazo)

        val nuevaGen = cacheTeselas.invalidarRegion(builder.paginaIndice, trazo.boundingBox())
        trazosPendientesDeTesela.add(
            TrazoPendienteTesela(
                paginaIndice = builder.paginaIndice,
                trazo = trazo,
                generacionObjetivo = nuevaGen,
            )
        )
        if (trazosPendientesDeTesela.size > 64) {
            trazosPendientesDeTesela.removeAt(0)
        }

        vistaTeselada.invalidate()
        if (usabaFb) {
            frontBufferPendienteLimpiar = true
            // Limpiar el front-buffer en el siguiente vsync justo cuando VistaHojaTeselada ya
            // dibujó el trazo consolidado -> transición 100% libre de parpadeo.
            vistaTeselada.postOnAnimation {
                if (constructorHumedo == null && frontBufferPendienteLimpiar) {
                    frontBufferPendienteLimpiar = false
                    try {
                        frontBufferedRenderer?.cancel()
                    } catch (_: Throwable) {
                    }
                }
            }
        }

        alConsolidarTrazo?.invoke(builder.paginaIndice, builder.capaIndice, trazo)
        return builder.paginaIndice to trazo
    }

    /**
     * Convierte el trazo húmedo en curso a una forma geométrica perfecta mediante `MotorFormas.reconocerForma`
     * (`F4.2` Hold-to-Shape). Devuelve los trazos reconocidos o `null` si no encajó en ninguna forma.
     */
    fun convertirTrazoHumedoEnAutoForma(
        imanCuadricula: Boolean,
        imanAngulos: Boolean,
        rellenoAlpha: Int? = null,
    ): ResultadoAutoForma? {
        val builder = constructorHumedo ?: return null
        if (builder.numPuntos < 3) return null
        val crudos = builder.puntosCrudos()
        val cfg = configuracionTrazo
        val res = MotorFormas.reconocerForma(
            puntosCrudos = crudos,
            tool = cfg.tool,
            colorArgb = cfg.colorArgb,
            anchoBasePt = cfg.anchoBasePt,
            estiloLinea = cfg.estiloLinea,
            rellenoAlpha = rellenoAlpha ?: cfg.rellenoAlpha,
            imanCuadricula = imanCuadricula,
            imanAngulos = imanAngulos,
        )
        if (res.tipo == TipoFormaReconocida.NINGUNA || res.trazos.isEmpty()) return null
        cancelarTrazoHumedo()
        return res
    }

    fun paginaIndiceDeTrazoHumedo(): Int? = constructorHumedo?.paginaIndice
    fun capaIndiceDeTrazoHumedo(): Int? = constructorHumedo?.capaIndice

    /** Consulta rápida para `GestorEntradaStylus`: determina si `(sx, sy)` toca la selección activa. */
    fun tieneSeleccionActiva(): Boolean =
        overlaysAvanzados.seleccionActiva?.let { !it.estaVacia } == true

    fun hitTestSeleccionActiva(sx: Float, sy: Float): ZonaManijaSeleccion =
        alHitTestSeleccionActiva?.invoke(sx, sy) ?: ZonaManijaSeleccion.NINGUNA

    fun iniciarArrastreSeleccion(sx: Float, sy: Float, zona: ZonaManijaSeleccion): Boolean =
        alIniciarArrastreSeleccion?.invoke(sx, sy, zona) == true

    fun moverArrastreSeleccion(sx: Float, sy: Float) {
        alMoverArrastreSeleccion?.invoke(sx, sy)
    }

    fun finalizarArrastreSeleccion() {
        alFinalizarArrastreSeleccion?.invoke()
    }

    /** Densidad de pantalla actual (`dp` -> `px`, 1.8 en Honor Pad 9) para hit-test 1:1 (`F5.A3`). */
    fun densidadPantalla(): Float = resources.displayMetrics.density

    /**
     * Oculta temporalmente los elementos seleccionados de `CacheTeselas` durante el arrastre en vivo
     * a 120 Hz (`F5.A3`) e invalida únicamente su caja inicial una sola vez.
     */
    fun establecerElementosOcultosEnTeselas(
        paginaIndice: Int,
        ids: Set<Long>,
        regionInicialPt: RectanguloPt?,
    ) {
        val cambio = cacheTeselas.paginaElementosOcultos != paginaIndice ||
            cacheTeselas.idsElementosOcultos != ids
        cacheTeselas.paginaElementosOcultos = paginaIndice
        cacheTeselas.idsElementosOcultos = ids
        if (cambio && paginaIndice >= 0 && regionInicialPt != null) {
            cacheTeselas.invalidarRegion(paginaIndice, regionInicialPt.expandido(10f))
            vistaTeselada.postInvalidateOnAnimation()
        }
    }

    /**
     * Comprueba si `(sx, sy)` en coordenadas de pantalla toca alguna ficha/marcador de audio
     * visible sobre la hoja (`F5.A4` / `F5.A9`).
     */
    fun buscarMarcadorAudioEnPantalla(sx: Float, sy: Float): MarcadorAudioEnHoja? {
        val marcadores = overlaysAvanzados.marcadoresAudio
        if (marcadores.isEmpty()) return null
        val escala = camara.pxPorPt
        val dens = resources.displayMetrics.density
        val altoPillPx = 42f * dens
        val anchoMinPx = 128f * dens
        val padHitPx = 10f * dens
        for (i in marcadores.indices.reversed()) {
            val m = marcadores[i]
            val marco = layoutDoc.marcos.getOrNull(m.paginaIndice) ?: continue
            val ax = (marco.leftPt + m.xPt) * escala - camara.scrollX
            val ay = (marco.topPt + m.yPt) * escala - camara.scrollY
            val etiq = m.etiqueta.ifBlank { "Audio" }
            val anchoEstPx = max(anchoMinPx, (54f + etiq.length * 8.6f) * dens)
            val left = ax - 6f * dens
            val top = ay - altoPillPx * 0.5f
            if (sx in (left - padHitPx)..(left + anchoEstPx + padHitPx) &&
                sy in (top - padHitPx)..(top + altoPillPx + padHitPx)
            ) {
                return m
            }
        }
        return null
    }

    // --- Layout y gestión de eventos ---

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        if (encuadreInicialPendiente && documento != null) {
            aplicarEncuadreInicial()
        } else if (oldw > 0 && oldh > 0 && (w != oldw || h != oldh)) {
            camara = EstadoCamaraLienzo.reajustarTrasCambioViewport(
                camaraActual = camara,
                layout = layoutDoc,
                anchoAnteriorPx = oldw,
                altoAnteriorPx = oldh,
                anchoNuevoPx = w,
                altoNuevoPx = h,
                margenSuperiorPx = margenSuperiorPx,
                margenInferiorPx = margenInferiorPx,
                margenHorizontalPx = margenHorizontalPx,
            )
            notificarCambioCamaraSiAplica(forzar = true)
            vistaTeselada.invalidate()
        } else {
            camara = acotarCamara(camara)
            notificarCambioCamaraSiAplica()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        delegadoEntrada?.let { delegado ->
            return delegado(event)
        }
        return procesarEntradaPorDefecto(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        delegadoHover?.invoke(event)
        if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
            val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (vScroll != 0f) {
                val ctrl = (event.metaState and android.view.KeyEvent.META_CTRL_ON) != 0
                if (ctrl) {
                    aplicarZoom(if (vScroll > 0f) 1.15f else 1f / 1.15f, event.x, event.y)
                } else {
                    desplazar(0f, vScroll * dpAPx(72f))
                }
                return true
            }
        }
        return super.onGenericMotionEvent(event)
    }

    /**
     * Enrutamiento integrado de `F3.2` (antes de que `F3.3` conecte `GestorEntradaStylus`):
     * - `TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER` (o dedo si `permitirDibujoConDedo == true`):
     *   trazo de baja latencia con puntos históricos + `MotionEventPredictor`.
     * - `TOOL_TYPE_FINGER`: 1 dedo = paneo + fling `OverScroller`; 2 dedos = pellizco continuo
     *   `0.15x`–`10x` centrado en el punto medio.
     */
    private fun procesarEntradaPorDefecto(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val tool = event.getToolType(event.actionIndex)
        val esLapiz = tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                overScroller.forceFinished(true)
                punteroPrincipalId = event.getPointerId(0)
                ultimoX = event.x
                ultimoY = event.y

                if (esLapiz || permitirDibujoConDedo) {
                    requestUnbufferedDispatch(event)
                    predictor?.record(event)
                    if (iniciarTrazoHumedo(event.x, event.y, event.pressure)) {
                        modoInteraccion = ModoInteraccion.DIBUJAR
                        return true
                    }
                }

                modoInteraccion = ModoInteraccion.PAN
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Si se apoya un segundo dedo, cambiar de inmediato a pellizco (descartando trazo accidental)
                if (modoInteraccion == ModoInteraccion.DIBUJAR && !esLapiz) {
                    cancelarTrazoHumedo()
                }
                if (event.pointerCount >= 2 && modoInteraccion != ModoInteraccion.DIBUJAR) {
                    modoInteraccion = ModoInteraccion.PELLIZCO
                    velocityTracker?.recycle()
                    velocityTracker = null
                    distanciaPellizcoPrevia = distanciaEntreDosDedos(event)
                    focoPellizcoPrevioX = (event.getX(0) + event.getX(1)) * 0.5f
                    focoPellizcoPrevioY = (event.getY(0) + event.getY(1)) * 0.5f
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                when (modoInteraccion) {
                    ModoInteraccion.DIBUJAR -> {
                        predictor?.record(event)
                        val idx = event.findPointerIndex(punteroPrincipalId)
                        if (idx >= 0) {
                            for (h in 0 until event.historySize) {
                                agregarPuntoTrazoHumedo(
                                    event.getHistoricalX(idx, h),
                                    event.getHistoricalY(idx, h),
                                    event.getHistoricalPressure(idx, h),
                                )
                            }
                            agregarPuntoTrazoHumedo(event.getX(idx), event.getY(idx), event.getPressure(idx))
                            val pred = try {
                                predictor?.predict()
                            } catch (_: Throwable) {
                                null
                            }
                            confirmarLotePuntosHumedo(pred)
                            pred?.recycle()
                        }
                        return true
                    }

                    ModoInteraccion.PELLIZCO -> {
                        if (event.pointerCount >= 2) {
                            val dist = distanciaEntreDosDedos(event)
                            val focoX = (event.getX(0) + event.getX(1)) * 0.5f
                            val focoY = (event.getY(0) + event.getY(1)) * 0.5f
                            val dx = focoX - focoPellizcoPrevioX
                            val dy = focoY - focoPellizcoPrevioY

                            camara = acotarCamara(camara.copy(scrollX = camara.scrollX - dx, scrollY = camara.scrollY - dy))
                            if (distanciaPellizcoPrevia > 10f && dist > 10f) {
                                val factor = (dist / distanciaPellizcoPrevia).coerceIn(0.5f, 2.0f)
                                aplicarZoom(factor, focoX, focoY)
                            } else {
                                vistaTeselada.postInvalidateOnAnimation()
                            }
                            distanciaPellizcoPrevia = dist
                            focoPellizcoPrevioX = focoX
                            focoPellizcoPrevioY = focoY
                        }
                        return true
                    }

                    ModoInteraccion.PAN -> {
                        val idx = event.findPointerIndex(punteroPrincipalId)
                        if (idx >= 0) {
                            velocityTracker?.addMovement(event)
                            val x = event.getX(idx)
                            val y = event.getY(idx)
                            desplazar(x - ultimoX, y - ultimoY)
                            ultimoX = x
                            ultimoY = y
                        }
                        return true
                    }

                    ModoInteraccion.NINGUNO -> return false
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (modoInteraccion == ModoInteraccion.PELLIZCO) {
                    val levantado = event.actionIndex
                    val restante = if (levantado == 0) 1 else 0
                    if (restante < event.pointerCount) {
                        punteroPrincipalId = event.getPointerId(restante)
                        ultimoX = event.getX(restante)
                        ultimoY = event.getY(restante)
                        modoInteraccion = ModoInteraccion.PAN
                        velocityTracker?.recycle()
                        velocityTracker = VelocityTracker.obtain()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                when (modoInteraccion) {
                    ModoInteraccion.DIBUJAR -> {
                        val idx = event.findPointerIndex(punteroPrincipalId)
                        if (idx >= 0) {
                            agregarPuntoTrazoHumedo(event.getX(idx), event.getY(idx), event.getPressure(idx))
                        }
                        finalizarTrazoHumedo()
                    }
                    ModoInteraccion.PAN -> {
                        velocityTracker?.let { vt ->
                            vt.addMovement(event)
                            vt.computeCurrentVelocity(1000)
                            val vx = vt.xVelocity
                            val vy = vt.yVelocity
                            if (hypot(vx, vy) > 160f) {
                                aplicarFling(vx, vy)
                            }
                        }
                    }
                    else -> Unit
                }
                limpiarEstadoInteraccion()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (modoInteraccion == ModoInteraccion.DIBUJAR) {
                    cancelarTrazoHumedo()
                }
                limpiarEstadoInteraccion()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun limpiarEstadoInteraccion() {
        modoInteraccion = ModoInteraccion.NINGUNO
        punteroPrincipalId = MotionEvent.INVALID_POINTER_ID
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun distanciaEntreDosDedos(event: MotionEvent): Float =
        hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))

    private fun aplicarEncuadreInicial() {
        encuadreInicialPendiente = false
        camara = EstadoCamaraLienzo.calcularEncuadreInicial(
            layout = layoutDoc,
            viewportAnchoPx = width,
            viewportAltoPx = height,
            pxPorPtBase = pxPorPtFisico,
            margenSuperiorPx = margenSuperiorPx,
            margenInferiorPx = margenInferiorPx,
            margenHorizontalPx = margenHorizontalPx,
        )
        if (paginaInicialPendiente > 0) {
            val marco = layoutDoc.marcos.getOrNull(paginaInicialPendiente)
            if (marco != null) {
                camara = acotarCamara(camara.copy(scrollY = marco.topPt * camara.pxPorPt - margenSuperiorPx))
            }
            paginaInicialPendiente = 0
        }
        if (tieneInstrumentoActivo() && width > 0 && height > 0) {
            val escala = camara.pxPorPt.coerceAtLeast(0.25f)
            val (cxDoc, cyDoc) = camara.pantallaADocPt(width * 0.5f, height * 0.48f)
            motorInstrumentos.recentrarSiActivo(cxDoc, cyDoc, width / escala, height / escala)
        }
        notificarCambioCamaraSiAplica(forzar = true)
    }

    private fun acotarCamara(candidata: EstadoCamaraLienzo): EstadoCamaraLienzo =
        EstadoCamaraLienzo.acotar(
            camara = candidata,
            layout = layoutDoc,
            viewportAnchoPx = width,
            viewportAltoPx = height,
            margenSuperiorPx = margenSuperiorPx,
            margenInferiorPx = margenInferiorPx,
            margenHorizontalPx = margenHorizontalPx,
        )

    private fun paginaActualCeroBased(): Int {
        val (centroDocX, centroDocY) = camara.pantallaADocPt(width * 0.5f, height * 0.5f)
        return if (modoDisposicionPaginas == ModoDisposicionPaginas.UNA_COLUMNA) {
            layoutDoc.paginaMasCercanaA(centroDocY)
        } else {
            layoutDoc.paginaMasCercanaAPunto(centroDocX, centroDocY)
        }
    }

    private fun notificarCambioCamaraSiAplica(forzar: Boolean = false) {
        val total = max(1, layoutDoc.marcos.size)
        val pagina = (paginaActualCeroBased() + 1).coerceIn(1, total)
        if (forzar || pagina != ultimaPaginaReportada || abs(camara.zoom - ultimoZoomReportado) > 0.005f) {
            ultimaPaginaReportada = pagina
            ultimoZoomReportado = camara.zoom
            alCambiarCamara?.invoke(pagina, total, camara.zoom)
        }
        alCambiarScrollEstado?.let { cb ->
            if (width > 0 && height > 0) {
                val escala = camara.pxPorPt
                val dispH = max(1f, height - margenSuperiorPx - margenInferiorPx)
                val docHpx = layoutDoc.altoTotalPt * escala
                val maxScrollY = max(0f, docHpx - dispH)
                val thumbY = if (docHpx <= dispH + 2f) 1f else (dispH / docHpx).coerceIn(0.08f, 1f)
                val fracY = if (maxScrollY <= 1f) 0f else ((camara.scrollY + margenSuperiorPx) / maxScrollY).coerceIn(0f, 1f)

                val docWpx = layoutDoc.anchoMaximoPt * escala
                val minSX = -margenHorizontalPx
                val maxSX = max(minSX, docWpx - width + margenHorizontalPx)
                val rangeX = maxSX - minSX
                val thumbX = if (docWpx + margenHorizontalPx * 2f <= width + 2f) 1f else (width / docWpx).coerceIn(0.08f, 1f)
                val fracX = if (rangeX <= 1f) 0f else ((camara.scrollX - minSX) / rangeX).coerceIn(0f, 1f)
                cb(fracY, thumbY, fracX, thumbX)
            }
        }
    }

    private fun dpAPx(dp: Float): Float = dp * resources.displayMetrics.density

    private fun calcularPxPorPtBase(context: Context): Float {
        val dm = context.resources.displayMetrics
        val dpi = if (dm.xdpi in 96f..640f) dm.xdpi else dm.density * 160f
        return (dpi / 72f).coerceIn(1.25f, 8.0f)
    }

    // --- Capa 1: Vista hardware-accelerated teselada (capturada 100% por Haze 26dp) ---

    private inner class VistaHojaTeselada(context: Context) : View(context) {
        private val paintSombra = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paintPapel = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paintBorde = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val paintTile = Paint(Paint.FILTER_BITMAP_FLAG)
        private val paintTextoTemp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paintStrokeTemp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val paintFillTemp = Paint(Paint.ANTI_ALIAS_FLAG)
        private val pathClip = Path()
        private val pathTemp = Path()
        private val rectHojaPx = RectF()
        private val rectTileDstPx = RectF()

        override fun computeScroll() {
            if (overScroller.computeScrollOffset()) {
                camara = acotarCamara(
                    camara.copy(
                        scrollX = overScroller.currX.toFloat(),
                        scrollY = overScroller.currY.toFloat(),
                    )
                )
                notificarCambioCamaraSiAplica()
                postInvalidateOnAnimation()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            registrarFrame()

            // Fondo de escritorio Papel Calmo (`desk`)
            canvas.drawColor(colorDeskArgb)

            val doc = documento ?: return
            if (layoutDoc.marcos.isEmpty() || width <= 0 || height <= 0) return

            val escala = camara.pxPorPt
            val nivelZoomIdx = GeometriaTeselas.indiceNivelZoom(escala)
            val pxPorPtNivel = GeometriaTeselas.pxPorPtDeNivel(nivelZoomIdx)
            val tamTilePxNivel = GeometriaTeselas.TAMANO_TESELA_PX
            val tilePt = tamTilePxNivel / pxPorPtNivel
            val densidad = resources.displayMetrics.density
            val ahoraLaserMs = SystemClock.uptimeMillis()
            var hayLaserVivo = false
            val resalteGlobalAudio = if (overlaysAvanzados.resalteAudioArchivo != null) {
                com.conexion.apuntes.motor.UtilAudioXopp.intensidadPulsoResalte(
                    ahoraLaserMs - overlaysAvanzados.resalteAudioInicioMs,
                )
            } else {
                0f
            }
            val hayResalteAudioVivo = overlaysAvanzados.resalteAudioArchivo != null &&
                (ahoraLaserMs - overlaysAvanzados.resalteAudioInicioMs) in 0L until com.conexion.apuntes.motor.UtilAudioXopp.DURACION_RESALTE_AUDIO_MS

            paintBorde.color = colorBordeArgb
            paintBorde.strokeWidth = max(1f, 0.5f * densidad)

            for (marco in layoutDoc.marcos) {
                val leftPx = marco.leftPt * escala - camara.scrollX
                val topPx = marco.topPt * escala - camara.scrollY
                val rightPx = marco.rightPt * escala - camara.scrollX
                val bottomPx = marco.bottomPt * escala - camara.scrollY

                // Culling vertical/horizontal: omitir páginas completamente fuera de pantalla
                if (bottomPx < -40f || topPx > height + 40f || rightPx < -40f || leftPx > width + 40f) {
                    continue
                }

                rectHojaPx.set(leftPx, topPx, rightPx, bottomPx)
                val radioEsquina = min(radioHojaBasePx, min(rectHojaPx.width(), rectHojaPx.height()) * 0.12f)

                // 1. Sombra ambiental suave Papel Calmo
                dibujarSombraPapel(canvas, rectHojaPx, radioEsquina, densidad)

                // 2. Superficie base de la hoja recortada con esquinas 16dp
                val pagina = doc.paginas.getOrNull(marco.indice) ?: continue
                val ov = overlaysAvanzados
                val recolorearTintaPagina = RenderizadorFondo.debeRecolorearTintaOscura(
                    fondo = pagina.fondo,
                    modoNoche = esModoNoche,
                    recolorearPdfNoche = ov.recolorearPdfNoche,
                    ocultarFondo = ov.ocultarFondo,
                )
                val colorFondoBase = when (val f = pagina.fondo) {
                    is FondoPagina.Solido -> CacheTeselas.resolverColorPapelVisual(f.colorArgb, esModoNoche)
                    is FondoPagina.Pdf -> when {
                        ov.ocultarFondo -> if (esModoNoche) RenderizadorFondo.COLOR_PAPEL_NOCHE_ARGB else RenderizadorFondo.COLOR_PAPEL_CALIDO_ARGB
                        esModoNoche && ov.recolorearPdfNoche -> RenderizadorFondo.COLOR_PAPEL_NOCHE_ARGB
                        esModoNoche -> RenderizadorFondo.COLOR_PAPEL_BLANCO_PDF_ARGB
                        else -> Color.WHITE
                    }
                    is FondoPagina.Imagen -> colorPapelArgb
                }
                paintPapel.color = colorFondoBase

                pathClip.reset()
                pathClip.addRoundRect(rectHojaPx, radioEsquina, radioEsquina, Path.Direction.CW)

                canvas.save()
                canvas.clipPath(pathClip)
                canvas.drawRect(rectHojaPx, paintPapel)

                // 3. Teselas visibles de esta página (512×512 px a nivelZoomIdx)
                val visLeftPt = max(0f, (0f - leftPx) / escala)
                val visTopPt = max(0f, (0f - topPx) / escala)
                val visRightPt = min(marco.widthPt, (width - leftPx) / escala)
                val visBottomPt = min(marco.heightPt, (height - topPx) / escala)

                var minGeneracionVisible = Long.MAX_VALUE
                var hayTeselaFaltante = false

                if (visRightPt > visLeftPt && visBottomPt > visTopPt) {
                    val rango = GeometriaTeselas.rangoTeselasParaRegionPt(
                        anchoPaginaPt = marco.widthPt,
                        altoPaginaPt = marco.heightPt,
                        pxPorPt = pxPorPtNivel,
                        regionPt = RectanguloPt(visLeftPt, visTopPt, visRightPt, visBottomPt),
                    )
                    for (ty in rango.minTileY..rango.maxTileY) {
                        for (tx in rango.minTileX..rango.maxTileX) {
                            val clave = ClaveTesela(
                                paginaIndice = marco.indice,
                                nivelZoomIdx = nivelZoomIdx,
                                tileX = tx,
                                tileY = ty,
                                modoNoche = esModoNoche,
                                recolorearPdfNoche = ov.recolorearPdfNoche,
                                ocultarFondo = ov.ocultarFondo,
                            )
                            val tesela = cacheTeselas.obtenerOSolicitar(clave)

                            val tLeftPt = tx * tilePt
                            val tTopPt = ty * tilePt

                            if (tesela != null) {
                                val tAnchoPt = tesela.bitmap.width / tesela.pxPorPt
                                val tAltoPt = tesela.bitmap.height / tesela.pxPorPt
                                rectTileDstPx.set(
                                    leftPx + tLeftPt * escala,
                                    topPx + tTopPt * escala,
                                    leftPx + (tLeftPt + tAnchoPt) * escala,
                                    topPx + (tTopPt + tAltoPt) * escala,
                                )
                                canvas.drawBitmap(tesela.bitmap, null, rectTileDstPx, paintTile)
                                if (tesela.generacionBase < minGeneracionVisible) {
                                    minGeneracionVisible = tesela.generacionBase
                                }
                                if (tesela.obsoleta) {
                                    hayTeselaFaltante = true
                                }
                            } else {
                                hayTeselaFaltante = true
                                minGeneracionVisible = 0L
                                val respaldo = cacheTeselas.buscarRespaldo(clave)
                                if (respaldo != null) {
                                    val tRightPt = min(marco.widthPt, tLeftPt + tilePt)
                                    val tBottomPt = min(marco.heightPt, tTopPt + tilePt)
                                    rectTileDstPx.set(
                                        leftPx + tLeftPt * escala,
                                        topPx + tTopPt * escala,
                                        leftPx + tRightPt * escala,
                                        topPx + tBottomPt * escala,
                                    )
                                    canvas.drawBitmap(respaldo.bitmap, respaldo.srcRectPx, rectTileDstPx, paintTile)
                                }
                            }
                        }
                    }
                }

                // 4. Transición cero-parpadeo para trazos recién consolidados mientras se actualizan teselas
                if (trazosPendientesDeTesela.isNotEmpty()) {
                    var idxPend = 0
                    while (idxPend < trazosPendientesDeTesela.size) {
                        val pend = trazosPendientesDeTesela[idxPend]
                        if (pend.paginaIndice != marco.indice) {
                            idxPend++
                            continue
                        }
                        if (!hayTeselaFaltante && minGeneracionVisible >= pend.generacionObjetivo) {
                            trazosPendientesDeTesela.removeAt(idxPend)
                            continue
                        }
                        canvas.save()
                        canvas.translate(leftPx, topPx)
                        canvas.scale(escala, escala)
                        MotorTrazo.dibujarTrazo(
                            canvas = canvas,
                            trazo = pend.trazo,
                            pxPorPt = escala,
                            modoNoche = esModoNoche,
                            recolorearTintaOscura = recolorearTintaPagina,
                            colorPapelModoNocheArgb = colorPapelArgb,
                            paintStroke = paintStrokeTemp,
                            paintFill = paintFillTemp,
                            pathTemporal = pathTemp,
                        )
                        canvas.restore()
                        idxPend++
                    }
                }

                // 4b. Elementos seleccionados durante arrastre/escala/rotación en vivo a 120 Hz (`F5.A3`)
                val arrastreVivo = arrastreSeleccionVivo ?: ov.arrastreSeleccion
                if (arrastreVivo != null && arrastreVivo.paginaIndice == marco.indice && arrastreVivo.elementosVivos.isNotEmpty()) {
                    canvas.save()
                    canvas.translate(leftPx, topPx)
                    canvas.scale(escala, escala)
                    for (el in arrastreVivo.elementosVivos) {
                        when (el) {
                            is ElementoPagina.Trazo -> {
                                MotorTrazo.dibujarTrazo(
                                    canvas = canvas,
                                    trazo = el,
                                    pxPorPt = escala,
                                    modoNoche = esModoNoche,
                                    recolorearTintaOscura = recolorearTintaPagina,
                                    colorPapelModoNocheArgb = colorPapelArgb,
                                    paintStroke = paintStrokeTemp,
                                    paintFill = paintFillTemp,
                                    pathTemporal = pathTemp,
                                )
                            }
                            is ElementoPagina.Texto -> {
                                cacheTeselas.dibujarTextoElemento(
                                    canvas = canvas,
                                    texto = el,
                                    paintTexto = paintTextoTemp,
                                    recolorearOscuro = recolorearTintaPagina,
                                )
                            }
                            is ElementoPagina.Imagen -> {
                                val imgBmp = cacheTeselas.obtenerBitmapElemento(el.id, el.pngBytes)
                                if (imgBmp != null) {
                                    rectTileDstPx.set(el.left, el.top, el.right, el.bottom)
                                    canvas.drawBitmap(imgBmp, null, rectTileDstPx, paintTile)
                                }
                            }
                            is ElementoPagina.TexImage -> {
                                val claveTex = el.id * 31L + el.previewBytes.contentHashCode().toLong()
                                val texBmp = cacheTeselas.obtenerBitmapElemento(claveTex, el.previewBytes)
                                if (texBmp != null) {
                                    rectTileDstPx.set(el.left, el.top, el.right, el.bottom)
                                    if (recolorearTintaPagina) {
                                        paintTile.colorFilter = CacheTeselas.FILTRO_TEXIMAGE_NOCHE
                                        canvas.drawBitmap(texBmp, null, rectTileDstPx, paintTile)
                                        paintTile.colorFilter = null
                                    } else {
                                        canvas.drawBitmap(texBmp, null, rectTileDstPx, paintTile)
                                    }
                                }
                            }
                        }
                    }
                    canvas.restore()
                }

                // 5. Tinta húmeda (resaltador, estilos discontinuos o respaldo cuando front-buffer no aplica)
                val humedo = constructorHumedo
                if (humedo != null && humedo.paginaIndice == marco.indice && !trazoHumedoUsaFrontBuffer) {
                    val vistaPrevia = humedo.aTrazoVistaPrevia(puntoPredichoXPt, puntoPredichoYPt)
                    if (vistaPrevia != null) {
                        canvas.save()
                        canvas.translate(leftPx, topPx)
                        canvas.scale(escala, escala)
                        MotorTrazo.dibujarTrazo(
                            canvas = canvas,
                            trazo = vistaPrevia,
                            pxPorPt = escala,
                            modoNoche = esModoNoche,
                            recolorearTintaOscura = recolorearTintaPagina,
                            colorPapelModoNocheArgb = colorPapelArgb,
                            paintStroke = paintStrokeTemp,
                            paintFill = paintFillTemp,
                            pathTemporal = pathTemp,
                        )
                        canvas.restore()
                    }
                }

                // 5b. Vista previa de Formas geométricas y nodos Spline (`F4.2`)
                val formaViva = ov.formaViva
                if (formaViva != null && formaViva.paginaIndice == marco.indice) {
                    canvas.save()
                    canvas.translate(leftPx, topPx)
                    canvas.scale(escala, escala)
                    for (tr in formaViva.trazos) {
                        MotorTrazo.dibujarTrazo(
                            canvas = canvas,
                            trazo = tr,
                            pxPorPt = escala,
                            modoNoche = esModoNoche,
                            recolorearTintaOscura = recolorearTintaPagina,
                            colorPapelModoNocheArgb = colorPapelArgb,
                            paintStroke = paintStrokeTemp,
                            paintFill = paintFillTemp,
                            pathTemporal = pathTemp,
                        )
                    }
                    if (formaViva.nodosSplinePt.isNotEmpty()) {
                        val accentArgb = if (esModoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                        val fillNodo = if (esModoNoche) 0xFF212328.toInt() else 0xFFFCFBF8.toInt()
                        val rNodo = (4.8f * densidad / escala).coerceIn(2.4f, 9f)
                        paintFillTemp.reset()
                        paintFillTemp.isAntiAlias = true
                        paintFillTemp.style = Paint.Style.FILL
                        paintFillTemp.color = fillNodo
                        paintStrokeTemp.reset()
                        paintStrokeTemp.isAntiAlias = true
                        paintStrokeTemp.style = Paint.Style.STROKE
                        paintStrokeTemp.strokeWidth = (1.6f * densidad / escala).coerceIn(0.9f, 3.2f)
                        paintStrokeTemp.color = accentArgb
                        for ((nx, ny) in formaViva.nodosSplinePt) {
                            canvas.drawCircle(nx, ny, rNodo, paintFillTemp)
                            canvas.drawCircle(nx, ny, rNodo, paintStrokeTemp)
                        }
                    }
                    canvas.restore()
                }

                // 5c. Rectángulos resaltados de selección de texto PDF (`F4.6`)
                val selTxtPdf = ov.seleccionTextoPdf
                if (selTxtPdf != null && selTxtPdf.paginaIndice == marco.indice) {
                    paintFillTemp.reset()
                    paintFillTemp.isAntiAlias = true
                    paintFillTemp.style = Paint.Style.FILL
                    paintFillTemp.color = if (esModoNoche) 0x455AA9FF else 0x38007AFF
                    for (r in selTxtPdf.rectangulosPt) {
                        canvas.drawRect(
                            leftPx + r.left * escala,
                            topPx + r.top * escala,
                            leftPx + r.right * escala,
                            topPx + r.bottom * escala,
                            paintFillTemp,
                        )
                    }
                }

                // 5d. Guía interactiva de Espacio Vertical (`F4.4`: banda + corte + píldora cm)
                val vspace = ov.espacioVertical
                if (vspace != null && vspace.paginaIndice == marco.indice) {
                    val yCortePx = topPx + vspace.yCortePt * escala
                    val yActualPx = topPx + vspace.yActualPt * escala
                    val accentArgb = if (esModoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                    val bandaArgb = if (esModoNoche) 0x265AA9FF else 0x1A007AFF
                    paintFillTemp.reset()
                    paintFillTemp.style = Paint.Style.FILL
                    paintFillTemp.color = bandaArgb
                    canvas.drawRect(leftPx, min(yCortePx, yActualPx), rightPx, max(yCortePx, yActualPx), paintFillTemp)

                    paintStrokeTemp.reset()
                    paintStrokeTemp.isAntiAlias = true
                    paintStrokeTemp.style = Paint.Style.STROKE
                    paintStrokeTemp.strokeWidth = 1.6f * densidad
                    paintStrokeTemp.color = accentArgb
                    paintStrokeTemp.pathEffect = DashPathEffect(floatArrayOf(7f * densidad, 4f * densidad), 0f)
                    canvas.drawLine(leftPx, yCortePx, rightPx, yCortePx, paintStrokeTemp)
                    paintStrokeTemp.pathEffect = null
                    paintStrokeTemp.strokeWidth = 2.0f * densidad
                    canvas.drawLine(leftPx, yActualPx, rightPx, yActualPx, paintStrokeTemp)

                    val signo = if (vspace.deltaCm >= 0f) "+" else "−"
                    val textoCm = String.format(Locale.US, "%s%.1f cm", signo, abs(vspace.deltaCm))
                    val cxPill = (leftPx + rightPx) * 0.5f
                    val cyPill = yActualPx - 18f * densidad
                    val pillW = 68f * densidad
                    val pillH = 22f * densidad
                    paintFillTemp.color = accentArgb
                    canvas.drawRoundRect(
                        cxPill - pillW * 0.5f,
                        cyPill - pillH * 0.5f,
                        cxPill + pillW * 0.5f,
                        cyPill + pillH * 0.5f,
                        pillH * 0.5f,
                        pillH * 0.5f,
                        paintFillTemp,
                    )
                    paintFillTemp.color = Color.WHITE
                    paintFillTemp.textAlign = Paint.Align.CENTER
                    paintFillTemp.textSize = 11f * densidad
                    paintFillTemp.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    canvas.drawText(textoCm, cxPill, cyPill + 4f * densidad, paintFillTemp)
                    paintFillTemp.textAlign = Paint.Align.LEFT
                    paintFillTemp.typeface = Typeface.DEFAULT
                }

                // 5e. Gesto activo de Lazo / Rectángulo / Texto PDF (`F4.3` / `F4.6`)
                val gestoSel = ov.gestoSeleccion
                if (gestoSel != null && gestoSel.paginaIndice == marco.indice) {
                    val accentArgb = if (esModoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                    val fillArgb = if (esModoNoche) 0x245AA9FF else 0x18007AFF
                    paintFillTemp.reset()
                    paintFillTemp.isAntiAlias = true
                    paintFillTemp.style = Paint.Style.FILL
                    paintFillTemp.color = fillArgb
                    paintStrokeTemp.reset()
                    paintStrokeTemp.isAntiAlias = true
                    paintStrokeTemp.style = Paint.Style.STROKE
                    paintStrokeTemp.strokeWidth = 1.6f * densidad
                    paintStrokeTemp.color = accentArgb
                    paintStrokeTemp.pathEffect = DashPathEffect(floatArrayOf(6f * densidad, 4f * densidad), 0f)
                    if (gestoSel.modo == ModoSeleccionUi.LAZO && gestoSel.poligonoPt.size >= 4) {
                        pathTemp.reset()
                        val pts = gestoSel.poligonoPt
                        pathTemp.moveTo(leftPx + pts[0] * escala, topPx + pts[1] * escala)
                        var i = 2
                        while (i + 1 < pts.size) {
                            pathTemp.lineTo(leftPx + pts[i] * escala, topPx + pts[i + 1] * escala)
                            i += 2
                        }
                        pathTemp.close()
                        canvas.drawPath(pathTemp, paintFillTemp)
                        canvas.drawPath(pathTemp, paintStrokeTemp)
                    } else if (
                        (gestoSel.modo == ModoSeleccionUi.RECTANGULO || gestoSel.modo == ModoSeleccionUi.TEXTO_PDF) &&
                        gestoSel.rectPt != null
                    ) {
                        val r = gestoSel.rectPt
                        val rl = leftPx + r.left * escala
                        val rt = topPx + r.top * escala
                        val rr = leftPx + r.right * escala
                        val rb = topPx + r.bottom * escala
                        canvas.drawRect(rl, rt, rr, rb, paintFillTemp)
                        canvas.drawRect(rl, rt, rr, rb, paintStrokeTemp)
                    }
                    paintStrokeTemp.pathEffect = null
                }

                // 5f. Puntero láser efímero (`F5.2`, fadeOut 550 ms sin mutar Documento)
                val ptsLaser = ov.puntosLaser
                if (ptsLaser.size >= 2) {
                    paintStrokeTemp.reset()
                    paintStrokeTemp.isAntiAlias = true
                    paintStrokeTemp.style = Paint.Style.STROKE
                    paintStrokeTemp.strokeCap = Paint.Cap.ROUND
                    paintStrokeTemp.strokeJoin = Paint.Join.ROUND
                    val durMs = DURACION_LASER_MS.toFloat()
                    for (i in 1 until ptsLaser.size) {
                        val a = ptsLaser[i - 1]
                        val b = ptsLaser[i]
                        if (a.paginaIndice != marco.indice || b.paginaIndice != marco.indice) continue
                        if ((b.tiempoMs - a.tiempoMs) > 120L || a.modo != b.modo) continue
                        val edad = (ahoraLaserMs - b.tiempoMs).coerceAtLeast(0L)
                        val vida = (1f - edad / durMs).coerceIn(0f, 1f)
                        if (vida <= 0.01f) continue
                        hayLaserVivo = true
                        val ax = leftPx + a.xPt * escala
                        val ay = topPx + a.yPt * escala
                        val bx = leftPx + b.xPt * escala
                        val by = topPx + b.yPt * escala
                        if (b.modo == ModoLaser.RESALTADOR) {
                            paintStrokeTemp.strokeWidth = max(4f, 18f * densidad * vida)
                            paintStrokeTemp.color = (((vida * 115f).toInt().coerceIn(0, 255)) shl 24) or 0xFFE600
                            canvas.drawLine(ax, ay, bx, by, paintStrokeTemp)
                        } else {
                            paintStrokeTemp.strokeWidth = max(2f, 9f * densidad * vida)
                            paintStrokeTemp.color = (((vida * 130f).toInt().coerceIn(0, 255)) shl 24) or 0xFF2D3A
                            canvas.drawLine(ax, ay, bx, by, paintStrokeTemp)
                            paintStrokeTemp.strokeWidth = max(1f, 3f * densidad * vida)
                            paintStrokeTemp.color = (((vida * 245f).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF
                            canvas.drawLine(ax, ay, bx, by, paintStrokeTemp)
                        }
                    }
                }

                canvas.restore()

                // 6. Borde hairline 0.5dp alrededor de la hoja
                canvas.drawRoundRect(rectHojaPx, radioEsquina, radioEsquina, paintBorde)

                // 6-audio. Fichas/marcadores de audio cómodos y clicables en 1 toque sobre la hoja (`F5.A4` / `F5.A9`)
                if (ov.marcadoresAudio.isNotEmpty()) {
                    val accentArgb = if (esModoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                    val fondoPillArgb = if (esModoNoche) 0xEB222429.toInt() else 0xF5FCFBF8.toInt()
                    val fondoActivoArgb = if (esModoNoche) 0x385AA9FF else 0x1F007AFF
                    val fondoBadgeIdleArgb = if (esModoNoche) 0x335AA9FF else 0x22007AFF
                    val sombraPillArgb = if (esModoNoche) 0x52000000 else 0x1E1D1F24
                    val textoInkArgb = if (esModoNoche) 0xFFEAE8E3.toInt() else 0xFF1D1F24.toInt()
                    val altoPill = 42f * densidad
                    val radioPill = altoPill * 0.5f
                    val radioBadge = 13.5f * densidad

                    for (m in ov.marcadoresAudio) {
                        if (m.paginaIndice != marco.indice) continue
                        val reproduciendoEste = ov.audioReproduciendoActivo && ov.archivoAudioReproduciendo == m.archivo
                        val esResaltado = resalteGlobalAudio > 0.005f &&
                            (
                                (ov.resalteAudioElementoId != null && ov.resalteAudioElementoId == m.elementoId) ||
                                    (ov.resalteAudioElementoId == null && ov.resalteAudioArchivo.equals(m.archivo, ignoreCase = true))
                                )
                        val pulso = if (esResaltado) resalteGlobalAudio else 0f
                        val textoPill = m.etiqueta.ifBlank { "Audio" }

                        paintTextoTemp.reset()
                        paintTextoTemp.isAntiAlias = true
                        paintTextoTemp.textSize = 14.5f * densidad
                        paintTextoTemp.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                        val anchoTexto = paintTextoTemp.measureText(textoPill)
                        val anchoPill = max(128f * densidad, anchoTexto + 54f * densidad)

                        val ax = leftPx + m.xPt * escala - 6f * densidad
                        val ay = topPx + m.yPt * escala - altoPill * 0.5f

                        // Halo sutil pulsante al ubicar desde el Índice de Audios (`F5.A12`)
                        if (pulso > 0.005f) {
                            val exp = (2f + 7f * pulso) * densidad
                            rectTileDstPx.set(ax - exp, ay - exp, ax + anchoPill + exp, ay + altoPill + exp)
                            paintStrokeTemp.reset()
                            paintStrokeTemp.isAntiAlias = true
                            paintStrokeTemp.style = Paint.Style.STROKE
                            paintStrokeTemp.strokeWidth = 2.4f * densidad
                            val alphaHalo = ((pulso * 0.55f) * 255f).toInt().coerceIn(0, 255)
                            paintStrokeTemp.color = (alphaHalo shl 24) or (accentArgb and 0x00FFFFFF)
                            canvas.drawRoundRect(rectTileDstPx, radioPill + exp, radioPill + exp, paintStrokeTemp)
                        }

                        // Sombra suave Papel Calmo
                        rectTileDstPx.set(ax, ay + 2f * densidad, ax + anchoPill, ay + altoPill + 2f * densidad)
                        paintFillTemp.reset()
                        paintFillTemp.isAntiAlias = true
                        paintFillTemp.style = Paint.Style.FILL
                        paintFillTemp.color = sombraPillArgb
                        canvas.drawRoundRect(rectTileDstPx, radioPill, radioPill, paintFillTemp)

                        // Cuerpo de la cápsula
                        rectTileDstPx.set(ax, ay, ax + anchoPill, ay + altoPill)
                        paintFillTemp.color = fondoPillArgb
                        canvas.drawRoundRect(rectTileDstPx, radioPill, radioPill, paintFillTemp)
                        if (reproduciendoEste) {
                            paintFillTemp.color = fondoActivoArgb
                            canvas.drawRoundRect(rectTileDstPx, radioPill, radioPill, paintFillTemp)
                        } else if (pulso > 0.005f) {
                            val alphaTint = ((pulso * 0.22f) * 255f).toInt().coerceIn(0, 255)
                            paintFillTemp.color = (alphaTint shl 24) or (accentArgb and 0x00FFFFFF)
                            canvas.drawRoundRect(rectTileDstPx, radioPill, radioPill, paintFillTemp)
                        }

                        paintStrokeTemp.reset()
                        paintStrokeTemp.isAntiAlias = true
                        paintStrokeTemp.style = Paint.Style.STROKE
                        paintStrokeTemp.strokeWidth = (1.4f + 0.9f * pulso) * densidad
                        paintStrokeTemp.color = if (reproduciendoEste || pulso > 0.15f) accentArgb else (accentArgb and 0x00FFFFFF) or 0x7A000000
                        canvas.drawRoundRect(rectTileDstPx, radioPill, radioPill, paintStrokeTemp)

                        // Círculo izquierdo de reproducción/pausa con icono vectorial nítido
                        val badgeCx = rectTileDstPx.left + 7.5f * densidad + radioBadge
                        val badgeCy = rectTileDstPx.centerY()
                        paintFillTemp.color = if (reproduciendoEste) accentArgb else fondoBadgeIdleArgb
                        canvas.drawCircle(badgeCx, badgeCy, radioBadge, paintFillTemp)

                        paintFillTemp.color = if (reproduciendoEste) Color.WHITE else accentArgb
                        if (reproduciendoEste) {
                            val barW = 3.2f * densidad
                            val barH = 11f * densidad
                            val gap = 2.4f * densidad
                            canvas.drawRoundRect(
                                badgeCx - gap * 0.5f - barW,
                                badgeCy - barH * 0.5f,
                                badgeCx - gap * 0.5f,
                                badgeCy + barH * 0.5f,
                                1.2f * densidad,
                                1.2f * densidad,
                                paintFillTemp,
                            )
                            canvas.drawRoundRect(
                                badgeCx + gap * 0.5f,
                                badgeCy - barH * 0.5f,
                                badgeCx + gap * 0.5f + barW,
                                badgeCy + barH * 0.5f,
                                1.2f * densidad,
                                1.2f * densidad,
                                paintFillTemp,
                            )
                        } else {
                            pathTemp.reset()
                            val rTri = 5.6f * densidad
                            pathTemp.moveTo(badgeCx - rTri * 0.55f, badgeCy - rTri)
                            pathTemp.lineTo(badgeCx + rTri * 1.05f, badgeCy)
                            pathTemp.lineTo(badgeCx - rTri * 0.55f, badgeCy + rTri)
                            pathTemp.close()
                            canvas.drawPath(pathTemp, paintFillTemp)
                        }

                        paintTextoTemp.color = if (reproduciendoEste) accentArgb else textoInkArgb
                        val fm = paintTextoTemp.fontMetrics
                        val baseY = rectTileDstPx.centerY() - (fm.ascent + fm.descent) * 0.5f
                        canvas.drawText(textoPill, badgeCx + radioBadge + 9f * densidad, baseY, paintTextoTemp)
                    }
                }

                // 6a. Caja de transformación «Papel Calmo» de Selección Avanzada (4 esquinas + manija superior ↻)
                val selAct = ov.seleccionActiva
                val arrastreCaja = arrastreSeleccionVivo ?: ov.arrastreSeleccion
                if (selAct != null && selAct.paginaIndice == marco.indice && !selAct.estaVacia) {
                    val caja = if (arrastreCaja != null && arrastreCaja.paginaIndice == marco.indice) {
                        arrastreCaja.cajaActualPt
                    } else {
                        selAct.cajaPt
                    }
                    val sL = leftPx + caja.left * escala
                    val sT = topPx + caja.top * escala
                    val sR = leftPx + caja.right * escala
                    val sB = topPx + caja.bottom * escala
                    val accentArgb = if (esModoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
                    val fillManija = if (esModoNoche) 0xFF212328.toInt() else 0xFFFCFBF8.toInt()

                    paintStrokeTemp.reset()
                    paintStrokeTemp.isAntiAlias = true
                    paintStrokeTemp.style = Paint.Style.STROKE
                    paintStrokeTemp.strokeWidth = 1.65f * densidad
                    paintStrokeTemp.color = accentArgb
                    paintStrokeTemp.pathEffect = DashPathEffect(floatArrayOf(6f * densidad, 4f * densidad), 0f)
                    canvas.drawRect(sL, sT, sR, sB, paintStrokeTemp)
                    paintStrokeTemp.pathEffect = null

                    val rotX = (sL + sR) * 0.5f
                    val rotY = sT - 26f * densidad
                    val rRot = 10f * densidad
                    paintStrokeTemp.strokeWidth = 1.5f * densidad
                    canvas.drawLine(rotX, sT, rotX, rotY + rRot, paintStrokeTemp)

                    paintFillTemp.reset()
                    paintFillTemp.isAntiAlias = true
                    paintFillTemp.style = Paint.Style.FILL
                    paintFillTemp.color = fillManija
                    paintStrokeTemp.strokeWidth = 1.8f * densidad
                    val rManija = 6f * densidad
                    val esquinas = floatArrayOf(sL, sT, sR, sT, sL, sB, sR, sB)
                    var ei = 0
                    while (ei < esquinas.size) {
                        canvas.drawCircle(esquinas[ei], esquinas[ei + 1], rManija, paintFillTemp)
                        canvas.drawCircle(esquinas[ei], esquinas[ei + 1], rManija, paintStrokeTemp)
                        ei += 2
                    }
                    canvas.drawCircle(rotX, rotY, rRot, paintFillTemp)
                    canvas.drawCircle(rotX, rotY, rRot, paintStrokeTemp)
                    val rArc = 4.5f * densidad
                    canvas.drawArc(
                        rotX - rArc,
                        rotY - rArc,
                        rotX + rArc,
                        rotY + rArc,
                        -55f,
                        275f,
                        false,
                        paintStrokeTemp,
                    )
                }

                // 6b. Marco de transformación Papel Calmo para imagen seleccionada (`F3.6`)
                val imgSel = imagenActiva
                if (imgSel != null && imgSel.paginaIndice == marco.indice) {
                    val rPt = imgSel.rectActualPt
                    val lPx = leftPx + rPt.left * escala
                    val tPx = topPx + rPt.top * escala
                    val rPx = leftPx + rPt.right * escala
                    val bPx = topPx + rPt.bottom * escala

                    if (imgSel.arrastrando && imgSel.bitmap != null) {
                        rectTileDstPx.set(lPx, tPx, rPx, bPx)
                        canvas.drawBitmap(imgSel.bitmap, null, rectTileDstPx, paintTile)
                    }

                    val colorAccent = 0xFF007AFF.toInt()
                    paintStrokeTemp.reset()
                    paintStrokeTemp.isAntiAlias = true
                    paintStrokeTemp.style = Paint.Style.STROKE
                    paintStrokeTemp.strokeWidth = max(1.5f, 1.5f * densidad)
                    paintStrokeTemp.color = colorAccent
                    canvas.drawRect(lPx, tPx, rPx, bPx, paintStrokeTemp)

                    val radioManija = 5.5f * densidad
                    val esquinas = floatArrayOf(lPx, tPx, rPx, tPx, lPx, bPx, rPx, bPx)
                    paintFillTemp.reset()
                    paintFillTemp.isAntiAlias = true
                    paintFillTemp.style = Paint.Style.FILL
                    paintFillTemp.color = Color.WHITE
                    paintStrokeTemp.strokeWidth = max(1.8f, 1.8f * densidad)
                    var ei = 0
                    while (ei < esquinas.size) {
                        canvas.drawCircle(esquinas[ei], esquinas[ei + 1], radioManija, paintFillTemp)
                        canvas.drawCircle(esquinas[ei], esquinas[ei + 1], radioManija, paintStrokeTemp)
                        ei += 2
                    }
                }
            }

            // 6c. Instrumento geométrico directo (`F4.1`: Regla / Escuadra / Compás + píldora en vivo)
            renderizadorInstrumentos.dibujar(
                canvas = canvas,
                motor = motorInstrumentos,
                camara = camara,
                densidad = densidad,
                modoNoche = esModoNoche,
            )

            // 7. Cursor circular minimalista del borrador (`deleteStroke` / `standard`)
            if (cursorBorradorActivo && cursorBorradorRadioPx > 1f) {
                paintFillTemp.reset()
                paintFillTemp.isAntiAlias = true
                paintFillTemp.style = Paint.Style.FILL
                paintFillTemp.color = if (esModoNoche) 0x18FFFFFF else 0x141D1F24
                canvas.drawCircle(cursorBorradorXPx, cursorBorradorYPx, cursorBorradorRadioPx, paintFillTemp)

                paintStrokeTemp.reset()
                paintStrokeTemp.isAntiAlias = true
                paintStrokeTemp.style = Paint.Style.STROKE
                paintStrokeTemp.strokeWidth = max(1.2f, 1.2f * densidad)
                paintStrokeTemp.color = if (esModoNoche) 0x8CEAE8E3.toInt() else 0x7A1D1F24
                canvas.drawCircle(cursorBorradorXPx, cursorBorradorYPx, cursorBorradorRadioPx, paintStrokeTemp)
            }

            if (hayLaserVivo || hayResalteAudioVivo) {
                postInvalidateOnAnimation()
            } else {
                if (overlaysAvanzados.puntosLaser.isNotEmpty()) {
                    post { alExpirarPuntosLaser?.invoke() }
                }
                if (overlaysAvanzados.resalteAudioArchivo != null) {
                    post { alExpirarResalteAudio?.invoke() }
                }
            }
        }

        private fun dibujarSombraPapel(canvas: Canvas, rect: RectF, radio: Float, densidad: Float) {
            val desplazamientoY = if (esModoNoche) 4f * densidad else 2.5f * densidad
            val expansion = if (esModoNoche) 5f * densidad else 3f * densidad
            paintSombra.style = Paint.Style.FILL
            paintSombra.color = colorSombraArgb
            canvas.drawRoundRect(
                rect.left - expansion * 0.4f,
                rect.top + desplazamientoY * 0.4f,
                rect.right + expansion * 0.4f,
                rect.bottom + desplazamientoY + expansion * 0.4f,
                radio + expansion * 0.25f,
                radio + expansion * 0.25f,
                paintSombra,
            )
        }

        private fun registrarFrame() {
            val ahora = SystemClock.elapsedRealtimeNanos()
            if (ultimoFrameNs != 0L) {
                val dtMs = (ahora - ultimoFrameNs) / 1_000_000f
                if (dtMs in 2f..120f) {
                    frameMsSuavizado = frameMsSuavizado * 0.85f + dtMs * 0.15f
                }
            }
            ultimoFrameNs = ahora
        }
    }
}

/**
 * Geometría pura para mover y redimensionar proporcionalmente un `<image>` dentro de una página `pt`.
 * 100% libre de dependencias Android para pruebas unitarias JVM.
 */
object TransformadorImagen {

    const val TAMANO_MINIMO_PT = 24f

    enum class ManijaImagen {
        NINGUNA,
        CUERPO,
        ESQUINA_TL,
        ESQUINA_TR,
        ESQUINA_BL,
        ESQUINA_BR,
    }

    fun hitTestManija(
        xPt: Float,
        yPt: Float,
        rect: RectanguloPt,
        toleranciaManijaPt: Float,
    ): ManijaImagen {
        val tol = max(6f, toleranciaManijaPt)
        if (hypot(xPt - rect.left, yPt - rect.top) <= tol) return ManijaImagen.ESQUINA_TL
        if (hypot(xPt - rect.right, yPt - rect.top) <= tol) return ManijaImagen.ESQUINA_TR
        if (hypot(xPt - rect.left, yPt - rect.bottom) <= tol) return ManijaImagen.ESQUINA_BL
        if (hypot(xPt - rect.right, yPt - rect.bottom) <= tol) return ManijaImagen.ESQUINA_BR
        if (xPt in rect.left..rect.right && yPt in rect.top..rect.bottom) return ManijaImagen.CUERPO
        return ManijaImagen.NINGUNA
    }

    fun aplicarArrastre(
        rectInicial: RectanguloPt,
        manija: ManijaImagen,
        dxPt: Float,
        dyPt: Float,
        anchoPagPt: Float,
        altoPagPt: Float,
        mantenerAspecto: Boolean = true,
    ): RectanguloPt {
        val w0 = (rectInicial.right - rectInicial.left).coerceAtLeast(TAMANO_MINIMO_PT)
        val h0 = (rectInicial.bottom - rectInicial.top).coerceAtLeast(TAMANO_MINIMO_PT)
        val ratio = (w0 / h0).coerceIn(0.05f, 20f)

        if (manija == ManijaImagen.CUERPO) {
            val nuevoL = (rectInicial.left + dxPt).coerceIn(0f, max(0f, anchoPagPt - w0))
            val nuevoT = (rectInicial.top + dyPt).coerceIn(0f, max(0f, altoPagPt - h0))
            return RectanguloPt(nuevoL, nuevoT, nuevoL + w0, nuevoT + h0)
        }

        val (anchorX, anchorY, dirX, dirY) = when (manija) {
            ManijaImagen.ESQUINA_TL -> QuadFloat(rectInicial.right, rectInicial.bottom, -1f, -1f)
            ManijaImagen.ESQUINA_TR -> QuadFloat(rectInicial.left, rectInicial.bottom, 1f, -1f)
            ManijaImagen.ESQUINA_BL -> QuadFloat(rectInicial.right, rectInicial.top, -1f, 1f)
            ManijaImagen.ESQUINA_BR -> QuadFloat(rectInicial.left, rectInicial.top, 1f, 1f)
            else -> return rectInicial
        }

        val movidoX = (if (dirX > 0f) rectInicial.right else rectInicial.left) + dxPt
        val movidoY = (if (dirY > 0f) rectInicial.bottom else rectInicial.top) + dyPt
        var nuevoW = max(TAMANO_MINIMO_PT, (movidoX - anchorX) * dirX)
        var nuevoH = max(TAMANO_MINIMO_PT, (movidoY - anchorY) * dirY)

        if (mantenerAspecto) {
            val escX = nuevoW / w0
            val escY = nuevoH / h0
            val esc = if (abs(escX - 1f) >= abs(escY - 1f)) escX else escY
            nuevoW = max(TAMANO_MINIMO_PT, w0 * esc)
            nuevoH = max(TAMANO_MINIMO_PT, h0 * esc)
        }

        val maxWDisp = if (dirX > 0f) max(TAMANO_MINIMO_PT, anchoPagPt - anchorX) else max(TAMANO_MINIMO_PT, anchorX)
        val maxHDisp = if (dirY > 0f) max(TAMANO_MINIMO_PT, altoPagPt - anchorY) else max(TAMANO_MINIMO_PT, anchorY)

        if (nuevoW > maxWDisp) {
            nuevoW = maxWDisp
            if (mantenerAspecto) nuevoH = (nuevoW / ratio).coerceAtLeast(TAMANO_MINIMO_PT)
        }
        if (nuevoH > maxHDisp) {
            nuevoH = maxHDisp
            if (mantenerAspecto) nuevoW = (nuevoH * ratio).coerceAtLeast(TAMANO_MINIMO_PT)
        }

        val l = if (dirX > 0f) anchorX else anchorX - nuevoW
        val r = if (dirX > 0f) anchorX + nuevoW else anchorX
        val t = if (dirY > 0f) anchorY else anchorY - nuevoH
        val b = if (dirY > 0f) anchorY + nuevoH else anchorY
        return RectanguloPt(l, t, r, b)
    }

    private data class QuadFloat(val a: Float, val b: Float, val c: Float, val d: Float)
}

const val DURACION_LASER_MS = 550L
