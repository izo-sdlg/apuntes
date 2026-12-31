package com.conexion.apuntes.motor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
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
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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

    companion object {
        const val ESPACIADO_PAGINAS_PT = 24f

        val VACIO = LayoutDocumento(emptyList(), 595.27559f, 841.88976f)

        fun calcular(paginas: List<Pagina>, espaciadoPt: Float = ESPACIADO_PAGINAS_PT): LayoutDocumento {
            if (paginas.isEmpty()) return VACIO
            var maxAncho = 1f
            for (p in paginas) {
                if (p.width > maxAncho) maxAncho = p.width
            }
            val marcos = ArrayList<MarcoPaginaPt>(paginas.size)
            var y = 0f
            for (i in paginas.indices) {
                val p = paginas[i]
                val left = (maxAncho - p.width) * 0.5f
                marcos.add(
                    MarcoPaginaPt(
                        indice = i,
                        leftPt = left,
                        topPt = y,
                        widthPt = p.width,
                        heightPt = p.height,
                    )
                )
                y += p.height
                if (i < paginas.lastIndex) {
                    y += espaciadoPt
                }
            }
            return LayoutDocumento(
                marcos = marcos,
                anchoMaximoPt = maxAncho,
                altoTotalPt = max(1f, y),
                espaciadoPaginasPt = espaciadoPt,
            )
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
    val indiceEspacial = IndiceEspacialDocumento()
    val cacheTeselas = CacheTeselas(alCompletarTesela = { vistaTeselada.postInvalidateOnAnimation() })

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
                        val recolorearNoche = esModoNoche && (paginaFb?.fondo as? FondoPagina.Solido)?.let {
                            CacheTeselas.esColorBlancoPorDefecto(it.colorArgb)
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
        this.layoutDoc = LayoutDocumento.calcular(documento.paginas)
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
        layoutDoc = LayoutDocumento.calcular(doc.paginas)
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
        camara = acotarCamara(camara.copy(scrollY = marco.topPt * escala - margenSuperiorPx))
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
        val pos = pantallaAPaginaPt(sx, sy) ?: return false
        val pagina = doc.paginas.getOrNull(pos.paginaIndice) ?: return false
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = configuracionTrazo.capaActiva.coerceIn(0, pagina.capas.lastIndex)

        overScroller.forceFinished(true)
        puntoPredichoXPt = null
        puntoPredichoYPt = null

        val cfg = configuracionTrazo
        val builder = ConstructorTrazoHumedo(
            paginaIndice = pos.paginaIndice,
            capaIndice = capaIdx,
            tool = cfg.tool,
            colorArgb = cfg.colorArgb,
            anchoBasePt = cfg.anchoBasePt,
            estiloLinea = cfg.estiloLinea,
            capStyle = cfg.capStyle,
            rellenoAlpha = cfg.rellenoAlpha,
            curvaPresion = cfg.curvaPresion,
        )
        builder.agregarPunto(pos.xPt, pos.yPt, presion)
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
            vistaTeselada.invalidate()
        }
        return true
    }

    fun agregarPuntoTrazoHumedo(sx: Float, sy: Float, presion: Float) {
        val builder = constructorHumedo ?: return
        val marco = layoutDoc.marcos.getOrNull(builder.paginaIndice) ?: return
        val (dx, dy) = camara.pantallaADocPt(sx, sy)
        val xPt = (dx - marco.leftPt).coerceIn(0f, marco.widthPt)
        val yPt = (dy - marco.topPt).coerceIn(0f, marco.heightPt)
        builder.agregarPunto(xPt, yPt, presion)
    }

    fun confirmarLotePuntosHumedo(eventoPredicho: MotionEvent? = null) {
        val builder = constructorHumedo ?: return
        val marco = layoutDoc.marcos.getOrNull(builder.paginaIndice)

        if (eventoPredicho != null && marco != null && eventoPredicho.pointerCount > 0) {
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
        val centroDocY = (height * 0.5f + camara.scrollY) / camara.pxPorPt.coerceAtLeast(1e-4f)
        return layoutDoc.paginaMasCercanaA(centroDocY)
    }

    private fun notificarCambioCamaraSiAplica(forzar: Boolean = false) {
        val total = max(1, layoutDoc.marcos.size)
        val pagina = (paginaActualCeroBased() + 1).coerceIn(1, total)
        if (forzar || pagina != ultimaPaginaReportada || abs(camara.zoom - ultimoZoomReportado) > 0.005f) {
            ultimaPaginaReportada = pagina
            ultimoZoomReportado = camara.zoom
            alCambiarCamara?.invoke(pagina, total, camara.zoom)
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
                val colorFondoBase = when (val f = pagina.fondo) {
                    is FondoPagina.Solido -> CacheTeselas.resolverColorPapelVisual(f.colorArgb, esModoNoche)
                    is FondoPagina.Pdf -> if (esModoNoche) 0xFFFAF8F4.toInt() else Color.WHITE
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
                            val clave = ClaveTesela(marco.indice, nivelZoomIdx, tx, ty, esModoNoche)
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
                            recolorearTintaOscura = esModoNoche && (pagina.fondo as? FondoPagina.Solido)?.let {
                                CacheTeselas.esColorBlancoPorDefecto(it.colorArgb)
                            } == true,
                            colorPapelModoNocheArgb = colorPapelArgb,
                            paintStroke = paintStrokeTemp,
                            paintFill = paintFillTemp,
                            pathTemporal = pathTemp,
                        )
                        canvas.restore()
                        idxPend++
                    }
                }

                // 5. Tinta húmeda (resaltador, estilos discontinuos o respaldo cuando front-buffer no aplica)
                val humedo = constructorHumedo
                if (humedo != null && humedo.paginaIndice == marco.indice && !trazoHumedoUsaFrontBuffer) {
                    val vistaPrevia = humedo.aTrazoVistaPrevia(puntoPredichoXPt, puntoPredichoYPt)
                    if (vistaPrevia != null) {
                        val recolorearNoche = esModoNoche && (pagina.fondo as? FondoPagina.Solido)?.let {
                            CacheTeselas.esColorBlancoPorDefecto(it.colorArgb)
                        } == true
                        canvas.save()
                        canvas.translate(leftPx, topPx)
                        canvas.scale(escala, escala)
                        MotorTrazo.dibujarTrazo(
                            canvas = canvas,
                            trazo = vistaPrevia,
                            pxPorPt = escala,
                            modoNoche = esModoNoche,
                            recolorearTintaOscura = recolorearNoche,
                            colorPapelModoNocheArgb = colorPapelArgb,
                            paintStroke = paintStrokeTemp,
                            paintFill = paintFillTemp,
                            pathTemporal = pathTemp,
                        )
                        canvas.restore()
                    }
                }

                canvas.restore()

                // 6. Borde hairline 0.5dp alrededor de la hoja
                canvas.drawRoundRect(rectHojaPx, radioEsquina, radioEsquina, paintBorde)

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
