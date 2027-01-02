package com.conexion.apuntes.desktop.editor

import androidx.compose.ui.geometry.Rect
import com.conexion.apuntes.desktop.audio.ControladorAudioDesktop
import com.conexion.apuntes.desktop.audio.EstadoReproduccionAudioDesktop
import com.conexion.apuntes.desktop.datos.ResultadoGuardadoDrive
import com.conexion.apuntes.desktop.datos.VigilanteDrive
import com.conexion.apuntes.desktop.documento.ExportadorPdfDesktop
import com.conexion.apuntes.desktop.documento.RenderizadorPdfDesktop
import com.conexion.apuntes.desktop.documento.RenderizadorPreviewDesktop
import com.conexion.apuntes.desktop.entrada.CallbacksEntradaWindows
import com.conexion.apuntes.desktop.entrada.ConfigBotonesLapiz
import com.conexion.apuntes.desktop.entrada.EventoPunteroWin
import com.conexion.apuntes.desktop.entrada.GestorEntradaWindows
import com.conexion.apuntes.desktop.lienzo.CacheTeselasSkia
import com.conexion.apuntes.desktop.lienzo.CamaraLienzoDesktop
import com.conexion.apuntes.desktop.lienzo.EstadoCursorLienzo
import com.conexion.apuntes.desktop.lienzo.InstrumentoGeometrico
import com.conexion.apuntes.desktop.lienzo.LayoutDocumentoDesktop
import com.conexion.apuntes.desktop.lienzo.MotorInstrumentosDesktop
import com.conexion.apuntes.desktop.lienzo.PlantillaFondoPreset
import com.conexion.apuntes.desktop.lienzo.RenderizadorFondoSkia
import com.conexion.apuntes.desktop.lienzo.TrazoHumedoActivo
import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.DominioRecurso
import com.conexion.apuntes.documento.EfectoComando
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EscritorJournalDebounced
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.JournalAutoguardado
import com.conexion.apuntes.documento.OperacionJournal
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.motor.AccionOrdenZ
import com.conexion.apuntes.motor.CurvaPresionLapiz
import com.conexion.apuntes.motor.ElementoConPosicion
import com.conexion.apuntes.motor.EstadoEspacioVerticalVivo
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.motor.IndiceEspacialDocumento
import com.conexion.apuntes.motor.ItemSeleccionado
import com.conexion.apuntes.motor.ModoForma
import com.conexion.apuntes.motor.ModoSeleccion
import com.conexion.apuntes.motor.MotorEspacioVertical
import com.conexion.apuntes.motor.MotorFormas
import com.conexion.apuntes.motor.MotorSeleccion
import com.conexion.apuntes.motor.SeleccionActiva
import com.conexion.apuntes.motor.SesionBorrado
import com.conexion.apuntes.motor.TipoFormaReconocida
import com.conexion.apuntes.motor.UtilAudioXopp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ZonaManijaImagen {
    NINGUNA,
    CUERPO,
    ESQUINA_NO,
    ESQUINA_NE,
    ESQUINA_SO,
    ESQUINA_SE,
}

/** Estado de una imagen seleccionada para mover, redimensionar con manijas o eliminar. */
data class EstadoImagenSeleccionada(
    val paginaIndice: Int,
    val capaIndice: Int,
    val elementoId: Long,
    val leftPt: Float,
    val topPt: Float,
    val rightPt: Float,
    val bottomPt: Float,
) {
    val anchoPt: Float get() = rightPt - leftPt
    val altoPt: Float get() = bottomPt - topPt
}

enum class ModoBorradorDesktop {
    DELETE_STROKE,
    STANDARD,
    WHITEOUT,
}

enum class HerramientaEditorDesktop(val etiqueta: String) {
    NINGUNA("Sin herramienta"),
    BOLIGRAFO("Bolígrafo"),
    RESALTADOR("Resaltador"),
    BORRADOR("Borrador"),
    SELECCION("Selección"),
    FORMAS("Formas"),
    ESPACIO_VERTICAL("Espacio vertical"),
    TEXTO("Texto"),
    LASER("Puntero láser"),
    MANO("Mano"),
}

enum class PopoverEditorDesktop {
    NINGUNO,
    DOCUMENTOS,
    CAPAS,
    AUDIOS,
    BOLIGRAFO,
    RESALTADOR,
    BORRADOR,
    SELECCION,
    REGLAS,
    FORMAS,
    PAGINAS,
    INSERTAR,
}

/** Pestaña abierta en memoria dentro del Editor Windows. */
class PestanaDocumentoDesktop(
    val documento: Documento,
    var archivoDestino: File? = null,
    var archivoBgPdf: File? = null,
    var carpetaSugeridaGuardar: File? = null,
    var sha256Base: String? = null,
    val historial: HistorialComandos = HistorialComandos(capacidadMaxima = 150),
    val indiceEspacial: IndiceEspacialDocumento = IndiceEspacialDocumento(),
    var layout: LayoutDocumentoDesktop = LayoutDocumentoDesktop.construir(documento),
    val camara: CamaraLienzoDesktop = CamaraLienzoDesktop(),
    var capaActiva: Int = 0,
    var paginaActual: Int = 0,
    var cambiosSinGuardar: Boolean = false,
    var camaraInicializada: Boolean = false,
) {
    init {
        indiceEspacial.reconstruir(documento)
    }

    fun reconstruirLayout() {
        layout = LayoutDocumentoDesktop.construir(documento)
        paginaActual = paginaActual.coerceIn(0, max(0, documento.cantidadPaginas - 1))
        val pag = documento.paginas.getOrNull(paginaActual)
        if (pag != null) {
            capaActiva = capaActiva.coerceIn(0, max(0, pag.capas.size - 1))
        }
    }
}

data class ResumenPestanaUi(
    val docId: String,
    val titulo: String,
    val materiaCorta: String,
    val paginaActual: Int,
    val totalPaginas: Int,
    val cambiosSinGuardar: Boolean,
    val rutaArchivo: String?,
    val previewPng: ByteArray?,
    val esPdf: Boolean = false,
)

data class EstadoEditorDesktopUi(
    val tituloActivo: String = "Sin título",
    val materiaActiva: String = "General",
    val rutaArchivoActivo: String? = null,
    val esDocumentoPdfActivo: Boolean = false,
    val paginaActual: Int = 0,
    val totalPaginas: Int = 1,
    val zoomPorcentaje: Int = 120,
    val puedeDeshacer: Boolean = false,
    val puedeRehacer: Boolean = false,
    val cambiosSinGuardar: Boolean = false,
    val mensajeEstado: String? = null,
    val herramienta: HerramientaEditorDesktop = HerramientaEditorDesktop.BOLIGRAFO,
    val grosorBoligrafoPt: Float = ConstantesXopp.GROSOR_FINO_PT,
    val estiloLineaBoligrafo: EstiloLinea = EstiloLinea.PLAIN,
    val colorBoligrafoArgb: Int = 0xFF1D1F24.toInt(),
    val usarPresionBoligrafo: Boolean = true,
    val grosorResaltadorPt: Float = 12.0f,
    val colorResaltadorArgb: Int = 0x7FF6D365,
    val modoBorrador: ModoBorradorDesktop = ModoBorradorDesktop.DELETE_STROKE,
    val grosorBorradorPt: Float = 19.84f,
    val barraVisible: Boolean = true,
    val barraFijada: Boolean = false,
    val barraPosicionXPx: Float? = null,
    val barraPosicionYPx: Float? = null,
    val popoverAbierto: PopoverEditorDesktop = PopoverEditorDesktop.NINGUNO,
    val haloPuntaQuieta: EstadoHaloPuntaQuieta = EstadoHaloPuntaQuieta.OCULTO,
    val capaActiva: Int = 0,
    val capasPaginaActual: List<Pair<String, Boolean>> = listOf("Capa 1" to true),
    val pestanas: List<ResumenPestanaUi> = emptyList(),
    val docIdActivo: String = "",
    val autoAnadirPagina: Boolean = true,
    val plantillaEstiloActual: EstiloFondoSolido = EstiloFondoSolido.GRAPH,
    val plantillaConfigActual: String? = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
    val colorPapelActualArgb: Int = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
    val umbralPuntaQuietaMs: Long = 460L,
    val espacioPanActivo: Boolean = false,
    val imagenSeleccionada: EstadoImagenSeleccionada? = null,
    val instrumentoActivo: InstrumentoGeometrico = InstrumentoGeometrico.NINGUNO,
    val imanCuadricula: Boolean = false,
    val imanAngulos: Boolean = true,
    val modoForma: ModoForma = ModoForma.RECTA,
    val rellenoFormaActivo: Boolean = false,
    val nodosSplinePendientes: Int = 0,
    val modoSeleccion: ModoSeleccion = ModoSeleccion.LAZO,
    val seleccionMulticapa: Boolean = false,
    val seleccionActiva: SeleccionActiva? = null,
    val tienePortapapelesVectorial: Boolean = false,
    val edicionTexto: EstadoEdicionTexto? = null,
    val ocultarFondo: Boolean = false,
    val recolorearPdfNoche: Boolean = true,
    val configBotones: ConfigBotonesLapiz = ConfigBotonesLapiz(),
    val audio: EstadoAudioDesktopUi = EstadoAudioDesktopUi(),
)

/**
 * Controlador principal del Editor MVP Windows (`W3.3` + `W3.4`):
 * - Integra `nucleo/` (`Documento`, `CodecXopp`, `HistorialComandos`, `IndiceEspacialDocumento`,
 *   `MotorBorrador`, `JournalAutoguardado`, `EscritorJournalDebounced`, `CurvaPresionLapiz`).
 * - Integra `CacheTeselasSkia` + `RenderizadorPreviewDesktop` + `GestorEntradaWindows`.
 * - Gestiona múltiples cuadernos abiertos, guardado atómico `.xopp` v4 + `<preview>` PNG y
 *   recuperación automática de `journal.bin` ante cierre abrupto.
 */
class EditorDesktopViewModel(
    private val directorioDatosApp: File = directorioDatosPorDefecto(),
    private val onSolicitarRepintado: () -> Unit = {},
    private val relojMonotonicoMs: () -> Long = { System.nanoTime() / 1_000_000L },
) : CallbacksEntradaWindows {

    val journal: JournalAutoguardado = JournalAutoguardado.desdeFilesDir(directorioDatosApp)
    val escritorJournal: EscritorJournalDebounced = EscritorJournalDebounced(journal)
    private val stagingLocal: VigilanteDrive = VigilanteDrive(
        raizClases = File(directorioDatosApp, "Notas"),
        directorioStaging = VigilanteDrive.directorioStagingPorDefecto(directorioDatosApp),
    )
    @Volatile
    private var vigilanteDriveActivo: VigilanteDrive? = null

    fun vincularVigilanteDrive(vigilante: VigilanteDrive?) {
        vigilanteDriveActivo = vigilante
    }
    private val _versionRender = MutableStateFlow(0L)
    /** Contador observable thread-safe leído dentro de `Canvas { }` para garantizar redibujado GPU inmediato. */
    val versionRender: StateFlow<Long> = _versionRender.asStateFlow()

    val cacheTeselas: CacheTeselasSkia = CacheTeselasSkia(maxTeselas = 96, onTeselaLista = { solicitarRepintado() })
    val motorInstrumentos: MotorInstrumentosDesktop = MotorInstrumentosDesktop()
    val gestorEntrada: GestorEntradaWindows = GestorEntradaWindows(this)
    val controladorAudio: ControladorAudioDesktop = ControladorAudioDesktop { stAudio ->
        actualizarEstadoReproduccionAudio(stAudio)
    }

    @Volatile
    var marcadoresAudioActivos: List<MarcadorAudioEnHojaDesktop> = emptyList()
        private set

    private val _ui = MutableStateFlow(EstadoEditorDesktopUi())
    val ui: StateFlow<EstadoEditorDesktopUi> = _ui.asStateFlow()

    val pestanasAbiertas: MutableList<PestanaDocumentoDesktop> = ArrayList()
    var indicePestanaActiva: Int = 0
        private set

    val pestanaActiva: PestanaDocumentoDesktop
        get() = pestanasAbiertas[indicePestanaActiva.coerceIn(0, max(0, pestanasAbiertas.lastIndex))]

    @Volatile
    var trazoHumedo: TrazoHumedoActivo? = null
        private set

    @Volatile
    var cursorLienzo: EstadoCursorLienzo = EstadoCursorLienzo()
        private set

    @Volatile
    var imagenSeleccionada: EstadoImagenSeleccionada? = null
        private set

    @Volatile
    var seleccionActiva: SeleccionActiva? = null
        private set

    @Volatile
    var vistaPreviaForma: VistaPreviaFormaViva? = null
        private set

    @Volatile
    var gestoSeleccionVivo: GestoSeleccionVivo? = null
        private set

    @Volatile
    var espacioVerticalVivo: EstadoEspacioVerticalVivo? = null
        private set

    @Volatile
    var ocultarFondo: Boolean = false
        private set

    @Volatile
    var recolorearPdfNoche: Boolean = true
        private set

    @Volatile
    var editandoNombreCapa: Boolean = false

    private val puntosLaserLock = Any()
    private val puntosLaserActivos = ArrayList<PuntoLaser>(64)

    @Volatile
    private var resalteAudioArchivo: String? = null
    @Volatile
    private var resalteAudioElementoId: Long? = null
    @Volatile
    private var resalteAudioInicioMs: Long = 0L

    fun obtenerOverlaysAvanzados(): OverlaysAvanzadosLienzo {
        val ptsLaser = synchronized(puntosLaserLock) {
            if (puntosLaserActivos.isEmpty()) emptyList() else ArrayList(puntosLaserActivos)
        }
        val audioSt = _ui.value.audio
        val ahora = ahoraMonotonicoMs()
        val archResalte = resalteAudioArchivo
        val intensidadResalte = if (archResalte != null) {
            UtilAudioXopp.intensidadPulsoResalte(ahora - resalteAudioInicioMs)
        } else {
            0f
        }
        return OverlaysAvanzadosLienzo(
            formaViva = vistaPreviaForma,
            gestoSeleccion = gestoSeleccionVivo,
            seleccionActiva = seleccionActiva,
            espacioVertical = espacioVerticalVivo,
            puntosLaser = ptsLaser,
            ahoraLaserMs = ahora,
            marcadoresAudio = marcadoresAudioActivos,
            archivoAudioReproduciendo = audioSt.archivoReproduciendo,
            audioReproduciendoActivo = audioSt.reproduciendo,
            resalteAudioArchivo = if (intensidadResalte > 0.005f) archResalte else null,
            resalteAudioElementoId = if (intensidadResalte > 0.005f) resalteAudioElementoId else null,
            resalteAudioIntensidad = intensidadResalte,
            ocultarFondo = ocultarFondo,
            recolorearPdfNoche = recolorearPdfNoche,
        )
    }

    /** Mantiene sincronizados el puntero láser (`fadeOut = 550 ms`) y el parpadeo sutil de audio (`F5.A12`). */
    fun avanzarEfectosLaser(ahoraMs: Long) {
        val habiaLaser = synchronized(puntosLaserLock) {
            if (puntosLaserActivos.isEmpty()) {
                false
            } else {
                puntosLaserActivos.removeAll { (ahoraMs - it.tiempoMs) > DURACION_LASER_MS }
                true
            }
        }
        var habiaResalteAudio = false
        if (resalteAudioArchivo != null) {
            habiaResalteAudio = true
            val transcurrido = ahoraMs - resalteAudioInicioMs
            if (transcurrido < 0L || transcurrido >= UtilAudioXopp.DURACION_RESALTE_AUDIO_MS) {
                resalteAudioArchivo = null
                resalteAudioElementoId = null
            }
        }
        if (habiaLaser || habiaResalteAudio) solicitarRepintado()
    }

    @Volatile
    var modoNoche: Boolean = false
        private set

    @Volatile
    var modoTablet2en1: Boolean = false
        private set

    @Volatile
    var viewportAnchoPx: Float = 1280f
        private set

    @Volatile
    var viewportAltoPx: Float = 820f
        private set

    @Volatile
    var escalaDpiActual: Float = 1.0f
        private set

    fun solicitarRepintado() {
        _versionRender.update { it + 1L }
        onSolicitarRepintado()
    }

    /** Reloj monotónico unificado con `EventoPunteroWin.tiempoMs` (`GetTickCount64` en Windows). */
    fun ahoraMonotonicoMs(): Long = relojMonotonicoMs()

    fun actualizarEspacioPan(pulsado: Boolean) {
        gestorEntrada.espacioPanPulsado = pulsado
        if (_ui.value.espacioPanActivo != pulsado) {
            _ui.update { it.copy(espacioPanActivo = pulsado) }
        }
    }

    /** Evita interceptar teclas simples (`1/2/3/E/H/Space`) cuando el usuario escribe en menús o cuadros de texto. */
    fun puedeUsarAtajosTeclaSimple(): Boolean =
        _ui.value.popoverAbierto != PopoverEditorDesktop.DOCUMENTOS &&
            _ui.value.edicionTexto == null &&
            !editandoNombreCapa

    private var sesionBorradoActiva: SesionBorrado? = null
    private var ultimaPresionSuavizada: Float = 0.5f
    private var anchoInicioTrazoGuiadoPt: Float = ConstantesXopp.GROSOR_FINO_PT
    private val zonasUiFlotantes = ConcurrentHashMap<String, Rect>()

    // Estado de arrastre/redimensionado en vivo de la imagen seleccionada
    @Volatile
    private var rotacionPendiente: Boolean = false
    private var imagenAntesArrastre: ElementoPagina.Imagen? = null
    private var zonaArrastreImagen: ZonaManijaImagen = ZonaManijaImagen.NINGUNA
    private var inicioArrastreDocXPt: Float = 0f
    private var inicioArrastreDocYPt: Float = 0f
    private var rectInicialImagenPt: com.conexion.apuntes.documento.RectanguloPt? = null
    private var proporcionImagenArrastre: Float = 1f
    private var huboCambioArrastreImagen: Boolean = false

    // Estado de herramientas avanzadas (`W6.1`: Formas, Spline, Selección, Espacio vertical)
    private var formaPaginaIndice: Int = 0
    private var formaIniXPt: Float = 0f
    private var formaIniYPt: Float = 0f
    private val nodosSplineActivos = ArrayList<Pair<Float, Float>>()
    private var splinePaginaIndice: Int = 0
    // Toques diferidos hasta soltar para permitir «Punta quieta» (mantener presionado -> barra flotante)
    private var splineNodoProvisional: Triple<Int, Float, Float>? = null
    private var textoToqueProvisional: Triple<Int, Float, Float>? = null
    private var objetoToqueProvisional: Triple<Int, Float, Float>? = null
    private var toqueNeutroPuntaQuieta: Boolean = false

    // Última posición física del puntero sobre el papel (para pegar con Ctrl+V justo donde apunta el cursor)
    @Volatile
    private var ultimoPunteroSobrePapelPx: Pair<Float, Float>? = null

    private var lazoPuntosPt = ArrayList<Float>(128)
    private var selRectIniXPt: Float = 0f
    private var selRectIniYPt: Float = 0f
    private var selGestoPaginaIndice: Int = 0
    private val portapapelesVectorial = ArrayList<ElementoPagina>()

    // Estado de manipulación directa de seleccionActiva (mover, escalar 4 esquinas, rotar ↻)
    private var zonaArrastreSeleccion: ZonaManijaSeleccion = ZonaManijaSeleccion.NINGUNA
    private var selInicioDocXPt: Float = 0f
    private var selInicioDocYPt: Float = 0f
    private var selCajaInicialPt: RectanguloPt? = null
    private var selAntesPorCapa: Map<Int, List<ElementoPagina>>? = null
    private var selElementosBasePorId: Map<Long, ElementoPagina>? = null
    private var selAnguloInicioRad: Double = 0.0
    private var selHuboCambioArrastre: Boolean = false

    fun marcarRotacionPendiente() {
        rotacionPendiente = true
    }

    /** Aplica preferencias cargadas al iniciar la app (barra fijada, «Punta quieta» y modo noche PDF). */
    fun aplicarPreferenciasIniciales(
        barraFijada: Boolean,
        umbralPuntaQuietaMs: Long,
        recolorearPdfNoche: Boolean = true,
    ) {
        gestorEntrada.barraFijada = barraFijada
        gestorEntrada.umbralPuntaQuietaMs = umbralPuntaQuietaMs
        this.recolorearPdfNoche = recolorearPdfNoche
        _ui.update {
            it.copy(
                barraFijada = barraFijada,
                umbralPuntaQuietaMs = gestorEntrada.umbralPuntaQuietaMs,
                recolorearPdfNoche = recolorearPdfNoche,
            )
        }
    }

    init {
        gestorEntrada.barraFijada = _ui.value.barraFijada
        val recuperado = intentarRecuperarUltimoCuaderno()
        if (recuperado != null) {
            pestanasAbiertas.add(recuperado)
        } else {
            val nuevo = crearDocumentoInicial()
            journal.inicializarConSnapshot(nuevo)
            pestanasAbiertas.add(PestanaDocumentoDesktop(documento = nuevo))
        }
        sincronizarUi("Autoguardado incremental activo")
    }

    // --- Sincronización de viewport, modo y hit-testing UI ---

    fun actualizarViewport(anchoPx: Float, altoPx: Float, escalaDpi: Float) {
        val anchoAnterior = viewportAnchoPx
        val altoAnterior = viewportAltoPx
        val cambioTamano = kotlin.math.abs(anchoPx - anchoAnterior) > 2f || kotlin.math.abs(altoPx - altoAnterior) > 2f
        viewportAnchoPx = anchoPx.coerceAtLeast(320f)
        viewportAltoPx = altoPx.coerceAtLeast(320f)
        escalaDpiActual = escalaDpi.coerceIn(0.75f, 4f)
        gestorEntrada.actualizarDensidad(escalaDpiActual)

        val p = pestanaActiva
        p.camara.escalaBasePxPorPt = (escalaDpiActual * 96f) / 72f
        sincronizarMargenSuperiorCamaras(ajustarOffsetSiEnTope = false)

        if (!p.camaraInicializada) {
            encajarAnchoActual()
            return
        }

        if (cambioTamano) {
            // Detectar cambio de orientación (Horizontal <-> Vertical en la 2-en-1) o rotación explícita
            val cambioOrientacion = anchoAnterior > 320f && altoAnterior > 320f &&
                ((anchoAnterior > altoAnterior) != (viewportAnchoPx > viewportAltoPx))
            val (_, centroDocYAntes) = p.camara.pantallaADocPt(anchoAnterior * 0.5f, altoAnterior * 0.5f)
            val docW = p.layout.anchoMaxPt * p.camara.pxPorPt

            if (cambioOrientacion || rotacionPendiente) {
                rotacionPendiente = false
                // Reencuadrar y centrar limpiamente en ambos sentidos (H->V y V->H) preservando la altura de lectura
                val margenH = if (modoTablet2en1) 24f else 64f
                val anchoDisp = (viewportAnchoPx - margenH * 2f).coerceAtLeast(160f)
                val nuevoZoom = (anchoDisp / (p.layout.anchoMaxPt * p.camara.escalaBasePxPorPt))
                    .coerceIn(CamaraLienzoDesktop.ZOOM_MIN, CamaraLienzoDesktop.ZOOM_MAX)
                p.camara.zoom = nuevoZoom
                p.camara.centrarHorizontal(p.layout, viewportAnchoPx)
                p.camara.offsetYPx = viewportAltoPx * 0.5f - centroDocYAntes * p.camara.pxPorPt
                p.camara.acotarScroll(p.layout, viewportAnchoPx, viewportAltoPx)
                actualizarPaginaVisibleActual()
                _ui.update { it.copy(zoomPorcentaje = (p.camara.zoom * 100f).roundToInt()) }
            } else if (docW <= viewportAnchoPx) {
                p.camara.centrarHorizontal(p.layout, viewportAnchoPx)
                p.camara.offsetYPx = viewportAltoPx * 0.5f - centroDocYAntes * p.camara.pxPorPt
                p.camara.acotarScroll(p.layout, viewportAnchoPx, viewportAltoPx)
            } else if (anchoPx < anchoAnterior && p.camara.zoom <= 1.85f) {
                val margenH = if (modoTablet2en1) 28f else 64f
                val anchoDisp = (viewportAnchoPx - margenH * 2f).coerceAtLeast(160f)
                val nuevoZoom = (anchoDisp / (p.layout.anchoMaxPt * p.camara.escalaBasePxPorPt))
                    .coerceIn(CamaraLienzoDesktop.ZOOM_MIN, CamaraLienzoDesktop.ZOOM_MAX)
                p.camara.zoom = nuevoZoom
                p.camara.centrarHorizontal(p.layout, viewportAnchoPx)
                p.camara.offsetYPx = viewportAltoPx * 0.5f - centroDocYAntes * p.camara.pxPorPt
                p.camara.acotarScroll(p.layout, viewportAnchoPx, viewportAltoPx)
                _ui.update { it.copy(zoomPorcentaje = (p.camara.zoom * 100f).roundToInt()) }
            } else {
                p.camara.acotarScroll(p.layout, viewportAnchoPx, viewportAltoPx)
            }
            solicitarRepintado()
        }
    }

    fun aplicarModoDispositivo(esTablet2en1: Boolean) {
        if (modoTablet2en1 == esTablet2en1) return
        modoTablet2en1 = esTablet2en1
        gestorEntrada.modoTablet2en1 = esTablet2en1
        // Mantener la barra desfijada por defecto para que «Punta quieta» funcione en PC y 2-en-1;
        // al pasar a Tablet 2-en-1 desde barra fijada, se desfija para liberar toda la pantalla.
        if (esTablet2en1 && _ui.value.barraFijada) {
            gestorEntrada.barraFijada = false
            _ui.update {
                it.copy(
                    barraFijada = false,
                    barraVisible = true,
                    barraPosicionXPx = null,
                    barraPosicionYPx = null,
                )
            }
            sincronizarMargenSuperiorCamaras(ajustarOffsetSiEnTope = true)
        }
        solicitarRepintado()
    }

    fun actualizarModoNoche(oscuro: Boolean) {
        if (modoNoche == oscuro) return
        modoNoche = oscuro
        cacheTeselas.limpiar()
        solicitarRepintado()
    }

    fun registrarZonaUi(id: String, rect: Rect?) {
        if (rect == null || rect.width <= 0f || rect.height <= 0f) {
            zonasUiFlotantes.remove(id)
        } else {
            zonasUiFlotantes[id] = rect
        }
    }

    override fun estaSobreUiFlotante(xPx: Float, yPx: Float): Boolean {
        for (rect in zonasUiFlotantes.values) {
            if (xPx >= rect.left && xPx <= rect.right && yPx >= rect.top && yPx <= rect.bottom) {
                return true
            }
        }
        return false
    }

    fun procesarEventosWinInk(eventos: List<EventoPunteroWin>, ahoraMs: Long, dtSeg: Float) {
        if (eventos.isNotEmpty()) {
            gestorEntrada.procesarLote(eventos, ahoraMs)
        }
        gestorEntrada.avanzarFrame(ahoraMs, dtSeg)
        avanzarEfectosLaser(ahoraMs)
    }

    // --- CallbacksEntradaWindows (trazo húmedo, borrador 3 modos, paneo, zoom, punta quieta) ---

    override fun alTocarPapelConLapiz() {
        val st = _ui.value
        val cerrarPopover = st.popoverAbierto != PopoverEditorDesktop.NINGUNO
        val colapsarBarra = !st.barraFijada && st.barraVisible
        if (cerrarPopover || colapsarBarra) {
            _ui.update {
                it.copy(
                    popoverAbierto = PopoverEditorDesktop.NINGUNO,
                    barraVisible = if (colapsarBarra) false else it.barraVisible,
                )
            }
        }
    }

    override fun alTocarPapelConDedo() {
        if (_ui.value.popoverAbierto != PopoverEditorDesktop.NINGUNO) {
            _ui.update { it.copy(popoverAbierto = PopoverEditorDesktop.NINGUNO) }
        }
    }

    override fun alIniciarTrazo(xPx: Float, yPx: Float, presion: Float, borradorRapido: Boolean): Boolean {
        val p = pestanaActiva
        val (docXRaw, docYRaw) = p.camara.pantallaADocPt(xPx, yPx)

        val st = _ui.value
        val usarBorrador = borradorRapido || st.herramienta == HerramientaEditorDesktop.BORRADOR

        // Si había un cuadro de texto inline abierto y el usuario toca el papel, confirmarlo y salir
        if (st.edicionTexto != null) {
            confirmarEdicionTexto()
            toqueNeutroPuntaQuieta = true
            return true
        }

        // --- 0. Ficha/píldora de audio clicable en 1 toque con lápiz (1:1 con mouse y Android, `F5.A11`) ---
        if (!usarBorrador && intentarTocarMarcadorAudio(xPx, yPx)) {
            toqueNeutroPuntaQuieta = false
            return false
        }
        // Estado neutro (sin herramienta activa): permitir «Punta quieta» sin manchar la hoja
        if (!usarBorrador && st.herramienta == HerramientaEditorDesktop.NINGUNA) {
            toqueNeutroPuntaQuieta = true
            return true
        }

        // --- 1. Puntero láser (capa efímera, nunca muta Documento) ---
        if (!usarBorrador && st.herramienta == HerramientaEditorDesktop.LASER) {
            val locLaser = p.layout.localizarPagina(docXRaw, docYRaw) ?: return false
            synchronized(puntosLaserLock) {
                puntosLaserActivos.add(PuntoLaser(locLaser.first, locLaser.second, locLaser.third, ahoraMonotonicoMs()))
            }
            solicitarRepintado()
            return true
        }

        // --- 2. Cuadro de texto (<text>) diferido hasta soltar para permitir «Punta quieta» ---
        if (!usarBorrador && st.herramienta == HerramientaEditorDesktop.TEXTO) {
            val locTxt = p.layout.localizarPagina(docXRaw, docYRaw) ?: return false
            textoToqueProvisional = locTxt
            return true
        }

        // --- 3. Espacio vertical (verticalSpace) ---
        if (!usarBorrador && st.herramienta == HerramientaEditorDesktop.ESPACIO_VERTICAL) {
            deseleccionarTodo()
            val locVs = p.layout.localizarPagina(docXRaw, docYRaw) ?: return false
            p.paginaActual = locVs.first
            espacioVerticalVivo = EstadoEspacioVerticalVivo(
                paginaIndice = locVs.first,
                yCortePt = locVs.third,
                deltaYPt = 0f,
                soloCapaActiva = false,
            )
            solicitarRepintado()
            return true
        }

        // --- 4. Selección avanzada (Lazo / Rectángulo / Objeto) ---
        if (!usarBorrador && st.herramienta == HerramientaEditorDesktop.SELECCION) {
            deseleccionarTodo()
            val locSel = p.layout.localizarPagina(docXRaw, docYRaw) ?: return false
            val (pagIdx, xPt, yPt) = locSel
            p.paginaActual = pagIdx
            selGestoPaginaIndice = pagIdx
            when (st.modoSeleccion) {
                ModoSeleccion.OBJETO -> {
                    objetoToqueProvisional = Triple(pagIdx, xPt, yPt)
                    return true
                }
                ModoSeleccion.LAZO -> {
                    lazoPuntosPt = ArrayList<Float>(128).apply { add(xPt); add(yPt) }
                    gestoSeleccionVivo = GestoSeleccionVivo(pagIdx, ModoSeleccion.LAZO, poligonoPt = floatArrayOf(xPt, yPt))
                    solicitarRepintado()
                    return true
                }
                ModoSeleccion.RECTANGULO -> {
                    selRectIniXPt = xPt
                    selRectIniYPt = yPt
                    gestoSeleccionVivo = GestoSeleccionVivo(
                        paginaIndice = pagIdx,
                        modo = ModoSeleccion.RECTANGULO,
                        rectPt = RectanguloPt(xPt, yPt, xPt, yPt),
                    )
                    solicitarRepintado()
                    return true
                }
            }
        }

        // --- 5. Formas geométricas (Recta, Flecha, Doble flecha, Rectángulo, Elipse, Ejes X/Y, Spline) ---
        if (!usarBorrador && st.herramienta == HerramientaEditorDesktop.FORMAS && st.modoForma != ModoForma.AUTO_FORMAS) {
            deseleccionarTodo()
            val locF = p.layout.localizarPagina(docXRaw, docYRaw) ?: return false
            val (pagIdx, xPt, yPt) = locF
            p.paginaActual = pagIdx

            if (st.modoForma == ModoForma.SPLINE) {
                val (nx, ny) = MotorFormas.ajustarPunto(xPt, yPt, st.imanCuadricula)
                splineNodoProvisional = Triple(pagIdx, nx, ny)
                return true
            }

            formaPaginaIndice = pagIdx
            formaIniXPt = xPt
            formaIniYPt = yPt
            vistaPreviaForma = VistaPreviaFormaViva(pagIdx, st.modoForma, emptyList())
            solicitarRepintado()
            return true
        }

        val (docX, docY) = if (!usarBorrador) {
            val guiado = motorInstrumentos.iniciarTrazoGuiado(docXRaw, docYRaw, p.camara.pxPorPt)
            guiado.docXPt to guiado.docYPt
        } else {
            motorInstrumentos.limpiarTrazoGuiado()
            docXRaw to docYRaw
        }

        val loc = p.layout.localizarPagina(docX, docY) ?: p.layout.localizarPagina(docXRaw, docYRaw) ?: run {
            motorInstrumentos.limpiarTrazoGuiado()
            return false
        }
        val (pagIdx, xPt, yPt) = loc
        p.paginaActual = pagIdx

        if (usarBorrador && st.modoBorrador != ModoBorradorDesktop.WHITEOUT) {
            val pagina = p.documento.paginas.getOrNull(pagIdx) ?: return false
            val indicePag = p.indiceEspacial.obtenerPagina(pagIdx) ?: return false
            val capaIdx = p.capaActiva.coerceIn(0, max(0, pagina.capas.lastIndex))
            val radioPt = (st.grosorBorradorPt * 0.5f).coerceAtLeast(3f)
            val sesion = SesionBorrado(
                paginaIndice = pagIdx,
                capaIndice = capaIdx,
                modoStandardSplit = (st.modoBorrador == ModoBorradorDesktop.STANDARD),
                radioPt = radioPt,
                pagina = pagina,
                indicePagina = indicePag,
            )
            sesionBorradoActiva = sesion
            val cambio = sesion.borrarHasta(xPt, yPt)
            val regSucia = cambio.regionSuciaPt
            if (cambio.huboCambios && regSucia != null) {
                cacheTeselas.invalidarRegion(pagIdx, regSucia)
            }
            solicitarRepintado()
            return true
        }

        val perfil = if (modoTablet2en1) CurvaPresionLapiz.PERFIL_2EN1 else CurvaPresionLapiz.PERFIL_TABLETA_GRAFICA
        ultimaPresionSuavizada = presion

        val (toolXopp, colorArgb, anchoBase, estilo, usarPresion) = when {
            usarBorrador -> Quintuple(
                HerramientaTrazo.ERASER,
                ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                st.grosorBorradorPt,
                EstiloLinea.PLAIN,
                false,
            )
            st.herramienta == HerramientaEditorDesktop.RESALTADOR -> Quintuple(
                HerramientaTrazo.HIGHLIGHTER,
                st.colorResaltadorArgb,
                st.grosorResaltadorPt,
                EstiloLinea.PLAIN,
                false,
            )
            else -> Quintuple(
                HerramientaTrazo.PEN,
                st.colorBoligrafoArgb,
                st.grosorBoligrafoPt,
                st.estiloLineaBoligrafo,
                st.usarPresionBoligrafo && st.herramienta != HerramientaEditorDesktop.FORMAS,
            )
        }

        val anchoInicial = perfil.calcularAnchoPt(anchoBase, presion, usarPresion)
        anchoInicioTrazoGuiadoPt = anchoInicial
        val humedo = TrazoHumedoActivo(
            paginaIndice = pagIdx,
            tool = toolXopp,
            colorArgb = colorArgb,
            anchoBasePt = anchoBase,
            estiloLinea = estilo,
            usarPresion = usarPresion && !motorInstrumentos.esTrazoLineaRectaGuiada,
        )
        humedo.agregarPunto(xPt, yPt, anchoInicial)
        trazoHumedo = humedo
        solicitarRepintado()
        return true
    }

    override fun alMoverTrazo(xPx: Float, yPx: Float, presion: Float) {
        val p = pestanaActiva
        val st = _ui.value

        // 1. Puntero láser
        if (st.herramienta == HerramientaEditorDesktop.LASER && sesionBorradoActiva == null && trazoHumedo == null) {
            val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
            val locL = p.layout.localizarPagina(docX, docY)
            if (locL != null) {
                synchronized(puntosLaserLock) {
                    puntosLaserActivos.add(PuntoLaser(locL.first, locL.second, locL.third, ahoraMonotonicoMs()))
                }
                solicitarRepintado()
            }
            return
        }

        // 2. Espacio vertical en vivo
        val vspace = espacioVerticalVivo
        if (vspace != null) {
            val marco = p.layout.marcos.getOrNull(vspace.paginaIndice) ?: return
            val pagina = p.documento.paginas.getOrNull(vspace.paginaIndice) ?: return
            val (_, docY) = p.camara.pantallaADocPt(xPx, yPx)
            val yActual = docY - marco.topPt
            val deltaAcotado = MotorEspacioVertical.acotarDeltaY(
                pagina = pagina,
                yCortePt = vspace.yCortePt,
                deltaSolicitadoPt = yActual - vspace.yCortePt,
                capaFiltro = if (vspace.soloCapaActiva) p.capaActiva else null,
            )
            espacioVerticalVivo = vspace.copy(deltaYPt = deltaAcotado)
            solicitarRepintado()
            return
        }

        // 3. Gesto de selección en vivo (Lazo / Rectángulo)
        val gestoSel = gestoSeleccionVivo
        if (gestoSel != null) {
            val marco = p.layout.marcos.getOrNull(selGestoPaginaIndice) ?: return
            val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
            val xPt = (docX - marco.leftPt).coerceIn(0f, marco.widthPt)
            val yPt = (docY - marco.topPt).coerceIn(0f, marco.heightPt)
            when (gestoSel.modo) {
                ModoSeleccion.LAZO -> {
                    val n = lazoPuntosPt.size
                    val agregar = n < 2 || kotlin.math.hypot(xPt - lazoPuntosPt[n - 2], yPt - lazoPuntosPt[n - 1]) >= 3f
                    if (agregar) {
                        lazoPuntosPt.add(xPt)
                        lazoPuntosPt.add(yPt)
                        gestoSeleccionVivo = gestoSel.copy(poligonoPt = lazoPuntosPt.toFloatArray())
                        solicitarRepintado()
                    }
                }
                ModoSeleccion.RECTANGULO -> {
                    gestoSeleccionVivo = gestoSel.copy(
                        rectPt = RectanguloPt(
                            min(selRectIniXPt, xPt),
                            min(selRectIniYPt, yPt),
                            max(selRectIniXPt, xPt),
                            max(selRectIniYPt, yPt),
                        ),
                    )
                    solicitarRepintado()
                }
                ModoSeleccion.OBJETO -> Unit
            }
            return
        }

        // 4. Vista previa de forma geométrica en vivo
        val prevForma = vistaPreviaForma
        if (prevForma != null && prevForma.modo != ModoForma.SPLINE) {
            val marco = p.layout.marcos.getOrNull(formaPaginaIndice) ?: return
            val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
            val xPt = (docX - marco.leftPt).coerceIn(0f, marco.widthPt)
            val yPt = (docY - marco.topPt).coerceIn(0f, marco.heightPt)
            val relleno = if (st.rellenoFormaActivo) 64 else null
            val trazos = MotorFormas.generarTrazosForma(
                modo = prevForma.modo,
                x0Pt = formaIniXPt,
                y0Pt = formaIniYPt,
                x1Pt = xPt,
                y1Pt = yPt,
                tool = HerramientaTrazo.PEN,
                colorArgb = st.colorBoligrafoArgb,
                anchoBasePt = st.grosorBoligrafoPt,
                estiloLinea = st.estiloLineaBoligrafo,
                rellenoAlpha = relleno,
                imanCuadricula = st.imanCuadricula,
                imanAngulos = st.imanAngulos,
                restringirProporcion = false,
            )
            vistaPreviaForma = prevForma.copy(trazos = trazos)
            solicitarRepintado()
            return
        }

        val sesion = sesionBorradoActiva
        if (sesion != null) {
            val marco = p.layout.marcos.getOrNull(sesion.paginaIndice) ?: return
            val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
            val xPt = (docX - marco.leftPt).coerceIn(0f, marco.widthPt)
            val yPt = (docY - marco.topPt).coerceIn(0f, marco.heightPt)
            val cambio = sesion.borrarHasta(xPt, yPt)
            val regSucia = cambio.regionSuciaPt
            if (cambio.huboCambios && regSucia != null) {
                cacheTeselas.invalidarRegion(sesion.paginaIndice, regSucia)
                solicitarRepintado()
            }
            return
        }

        val humedo = trazoHumedo ?: return
        val marco = p.layout.marcos.getOrNull(humedo.paginaIndice) ?: return
        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)

        val perfil = if (modoTablet2en1) CurvaPresionLapiz.PERFIL_2EN1 else CurvaPresionLapiz.PERFIL_TABLETA_GRAFICA
        ultimaPresionSuavizada = perfil.suavizar(ultimaPresionSuavizada, presion)
        val anchoPt = perfil.calcularAnchoPt(humedo.anchoBasePt, ultimaPresionSuavizada, humedo.usarPresion)

        val puntosGuiados = motorInstrumentos.avanzarTrazoGuiado(docX, docY)
        if (motorInstrumentos.esTrazoLineaRectaGuiada && puntosGuiados.isNotEmpty()) {
            val (iniDocX, iniDocY) = motorInstrumentos.inicioLineaRectaDocPt()
            val (finDocX, finDocY) = puntosGuiados.last()
            val x0 = (iniDocX - marco.leftPt).coerceIn(0f, marco.widthPt)
            val y0 = (iniDocY - marco.topPt).coerceIn(0f, marco.heightPt)
            val x1 = (finDocX - marco.leftPt).coerceIn(0f, marco.widthPt)
            val y1 = (finDocY - marco.topPt).coerceIn(0f, marco.heightPt)
            humedo.fijarLineaRecta(x0, y0, anchoInicioTrazoGuiadoPt, x1, y1, anchoPt)
        } else {
            for ((gx, gy) in puntosGuiados) {
                val xPt = (gx - marco.leftPt).coerceIn(0f, marco.widthPt)
                val yPt = (gy - marco.topPt).coerceIn(0f, marco.heightPt)
                humedo.agregarPunto(xPt, yPt, anchoPt)
            }
        }
        solicitarRepintado()
    }

    override fun alFinalizarTrazo() {
        motorInstrumentos.limpiarTrazoGuiado()
        val p = pestanaActiva
        val st = _ui.value

        // 0. Toques diferidos (estado neutro, Texto, Spline y Selección Objeto)
        if (toqueNeutroPuntaQuieta) {
            toqueNeutroPuntaQuieta = false
            return
        }
        val toqueTexto = textoToqueProvisional
        if (toqueTexto != null) {
            textoToqueProvisional = null
            abrirOEditarTextoEn(toqueTexto.first, toqueTexto.second, toqueTexto.third)
            return
        }
        val toqueObj = objetoToqueProvisional
        if (toqueObj != null) {
            objetoToqueProvisional = null
            val (pagIdx, xPt, yPt) = toqueObj
            val pagina = p.documento.paginas.getOrNull(pagIdx) ?: return
            val tolPt = (10f / p.camara.pxPorPt.coerceIn(0.5f, 6f)).coerceIn(4f, 16f)
            val encontrada = MotorSeleccion.seleccionarObjetoEnPunto(
                pagina = pagina,
                paginaIndice = pagIdx,
                xPt = xPt,
                yPt = yPt,
                toleranciaPt = tolPt,
                capaActiva = p.capaActiva,
                multicapa = st.seleccionMulticapa,
            )
            seleccionActiva = encontrada
            _ui.update { it.copy(seleccionActiva = encontrada) }
            if (encontrada != null) {
                sincronizarUi("${encontrada.cantidad} elemento seleccionado")
            }
            solicitarRepintado()
            return
        }
        val nodoSpline = splineNodoProvisional
        if (nodoSpline != null) {
            splineNodoProvisional = null
            val (pagIdx, nx, ny) = nodoSpline
            if (nodosSplineActivos.isNotEmpty() && splinePaginaIndice != pagIdx) {
                confirmarSplineActivo()
            }
            splinePaginaIndice = pagIdx
            val ult = nodosSplineActivos.lastOrNull()
            if (ult != null && nodosSplineActivos.size >= 2 && kotlin.math.hypot(nx - ult.first, ny - ult.second) < 10f) {
                confirmarSplineActivo()
                return
            }
            nodosSplineActivos.add(nx to ny)
            actualizarVistaPreviaSpline()
            return
        }

        // 1. Consolidar Espacio Vertical
        val vspace = espacioVerticalVivo
        if (vspace != null) {
            espacioVerticalVivo = null
            val res = MotorEspacioVertical.construirComando(
                documento = p.documento,
                paginaIndice = vspace.paginaIndice,
                yCortePt = vspace.yCortePt,
                deltaSolicitadoPt = vspace.deltaYPt,
                capaFiltro = if (vspace.soloCapaActiva) p.capaActiva else null,
                empujarDesbordeASiguientePagina = true,
            )
            if (res != null) {
                ejecutarComando(res.comando)
                val msgDesborde = if (res.cantidadDesbordadosASiguientePagina > 0) {
                    " · ${res.cantidadDesbordadosASiguientePagina} movido(s) a pág. siguiente"
                } else ""
                sincronizarUi("Espacio vertical (${res.cantidadElementosMovidos} elem.$msgDesborde)")
            } else {
                solicitarRepintado()
            }
            return
        }

        // 2. Finalizar gesto de selección (Lazo / Rectángulo)
        val gestoSel = gestoSeleccionVivo
        if (gestoSel != null) {
            gestoSeleccionVivo = null
            val pagina = p.documento.paginas.getOrNull(gestoSel.paginaIndice)
            val idxPag = p.indiceEspacial.obtenerPagina(gestoSel.paginaIndice)
            val resultado = if (pagina != null) {
                when (gestoSel.modo) {
                    ModoSeleccion.LAZO -> MotorSeleccion.seleccionarPorLazo(
                        pagina = pagina,
                        paginaIndice = gestoSel.paginaIndice,
                        indicePagina = idxPag,
                        poligonoPt = gestoSel.poligonoPt,
                        capaActiva = p.capaActiva,
                        multicapa = st.seleccionMulticapa,
                    )
                    ModoSeleccion.RECTANGULO -> gestoSel.rectPt?.let { rect ->
                        MotorSeleccion.seleccionarPorRectangulo(
                            pagina = pagina,
                            paginaIndice = gestoSel.paginaIndice,
                            indicePagina = idxPag,
                            rectPt = rect,
                            capaActiva = p.capaActiva,
                            multicapa = st.seleccionMulticapa,
                        )
                    }
                    ModoSeleccion.OBJETO -> null
                }
            } else null
            lazoPuntosPt.clear()
            seleccionActiva = resultado
            _ui.update { it.copy(seleccionActiva = resultado) }
            if (resultado != null) {
                sincronizarUi("${resultado.cantidad} elemento(s) seleccionado(s)")
            }
            solicitarRepintado()
            return
        }

        // 3. Consolidar Forma geométrica (arrastre)
        val prevForma = vistaPreviaForma
        if (prevForma != null && prevForma.modo != ModoForma.SPLINE) {
            vistaPreviaForma = null
            if (prevForma.trazos.isNotEmpty()) {
                insertarTrazosAtomicos(prevForma.paginaIndice, prevForma.trazos, "Forma ${prevForma.modo.etiqueta}")
            } else {
                solicitarRepintado()
            }
            return
        }

        val sesion = sesionBorradoActiva
        if (sesion != null) {
            sesionBorradoActiva = null
            val lote = sesion.finalizar()
            if (lote != null) {
                val cmd = ComandoDocumento.ModificarLoteElementos(
                    paginaIndice = lote.paginaIndice,
                    capaIndice = lote.capaIndice,
                    eliminados = lote.eliminados,
                    agregados = lote.agregados,
                    regionSuciaPt = lote.regionSuciaPt,
                )
                // Los cambios ya están aplicados en memoria por SesionBorrado -> registrar directamente
                val opJournal = OperacionJournal.ReemplazarCapa(
                    paginaIndice = lote.paginaIndice,
                    capaIndice = lote.capaIndice,
                    elementos = p.documento.paginas[lote.paginaIndice].capas[lote.capaIndice].elementos.toList(),
                )
                p.historial.registrarAplicado(cmd)
                p.cambiosSinGuardar = true
                escritorJournal.encolar(p.documento.docId, opJournal)
                cacheTeselas.invalidarRegion(lote.paginaIndice, lote.regionSuciaPt)
                sincronizarUi()
            }
            solicitarRepintado()
            return
        }

        val humedo = trazoHumedo ?: return
        trazoHumedo = null
        val trazo = humedo.consolidar() ?: run {
            solicitarRepintado()
            return
        }

        // Auto-formas: si la herramienta activa es FORMAS en modo AUTO_FORMAS, reconocer geometría pura
        if (st.herramienta == HerramientaEditorDesktop.FORMAS && st.modoForma == ModoForma.AUTO_FORMAS) {
            val rec = MotorFormas.reconocerForma(
                puntosCrudos = trazo.puntos,
                tool = trazo.tool,
                colorArgb = trazo.colorArgb,
                anchoBasePt = trazo.anchoBase,
                estiloLinea = trazo.estiloLinea,
                rellenoAlpha = if (st.rellenoFormaActivo) 64 else null,
                imanCuadricula = st.imanCuadricula,
                imanAngulos = st.imanAngulos,
            )
            if (rec.tipo != TipoFormaReconocida.NINGUNA && rec.trazos.isNotEmpty()) {
                insertarTrazosAtomicos(humedo.paginaIndice, rec.trazos, "Auto-forma: ${rec.tipo.name.lowercase()}")
                return
            }
        }

        val capaIdx = p.capaActiva.coerceIn(0, max(0, p.documento.paginas[humedo.paginaIndice].capas.lastIndex))
        ejecutarComando(
            ComandoDocumento.AgregarElemento(
                paginaIndice = humedo.paginaIndice,
                capaIndice = capaIdx,
                elemento = trazo,
            ),
        )

        // Auto-añadir página nueva si el usuario escribe en el 18% inferior de la última página
        if (_ui.value.autoAnadirPagina && humedo.paginaIndice == p.documento.cantidadPaginas - 1) {
            val pag = p.documento.paginas[humedo.paginaIndice]
            if (trazo.boundingBox().bottom > pag.height * 0.84f) {
                agregarPagina(alFinal = true, navegar = false)
            }
        }
    }

    override fun alCancelarTrazo() {
        motorInstrumentos.limpiarTrazoGuiado()
        toqueNeutroPuntaQuieta = false
        textoToqueProvisional = null
        objetoToqueProvisional = null
        splineNodoProvisional = null
        trazoHumedo = null
        sesionBorradoActiva = null
        if (vistaPreviaForma?.modo != ModoForma.SPLINE) vistaPreviaForma = null
        gestoSeleccionVivo = null
        lazoPuntosPt.clear()
        espacioVerticalVivo = null
        solicitarRepintado()
    }

    // --- Instrumentos geométricos directos (Regla, Escuadra, Compás) ---

    fun seleccionarInstrumento(instrumento: InstrumentoGeometrico) {
        val p = pestanaActiva
        val (cxDoc, cyDoc) = p.camara.pantallaADocPt(viewportAnchoPx * 0.5f, viewportAltoPx * 0.48f)
        motorInstrumentos.seleccionarInstrumento(instrumento, cxDoc, cyDoc)
        val activo = motorInstrumentos.instrumentoActivo
        _ui.update { st ->
            st.copy(
                instrumentoActivo = activo,
                popoverAbierto = PopoverEditorDesktop.NINGUNO,
                barraVisible = if (activo != InstrumentoGeometrico.NINGUNO && !st.barraFijada) false else st.barraVisible,
            )
        }
        solicitarRepintado()
    }

    fun alternarImanCuadricula() {
        motorInstrumentos.imanCuadricula = !motorInstrumentos.imanCuadricula
        _ui.update { it.copy(imanCuadricula = motorInstrumentos.imanCuadricula) }
    }

    fun alternarImanAngulos() {
        motorInstrumentos.imanAngulos = !motorInstrumentos.imanAngulos
        _ui.update { it.copy(imanAngulos = motorInstrumentos.imanAngulos) }
    }

    override fun alIniciarInteraccionInstrumento(xPx: Float, yPx: Float): Boolean {
        if (motorInstrumentos.instrumentoActivo == InstrumentoGeometrico.NINGUNO) return false
        val p = pestanaActiva
        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
        val consumido = motorInstrumentos.iniciarInteraccion(docX, docY, p.camara.pxPorPt)
        if (consumido) {
            if (_ui.value.instrumentoActivo != motorInstrumentos.instrumentoActivo) {
                _ui.update { it.copy(instrumentoActivo = motorInstrumentos.instrumentoActivo) }
            }
            solicitarRepintado()
        }
        return consumido
    }

    override fun alMoverInteraccionInstrumento(xPx: Float, yPx: Float) {
        val p = pestanaActiva
        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
        if (motorInstrumentos.moverInteraccion(docX, docY)) {
            solicitarRepintado()
        }
    }

    override fun alFinalizarInteraccionInstrumento() {
        motorInstrumentos.finalizarInteraccion()
        solicitarRepintado()
    }

    override fun alActualizarHover(visible: Boolean, xPx: Float, yPx: Float, borradorRapido: Boolean) {
        val st = _ui.value
        val sobreUi = estaSobreUiFlotante(xPx, yPx)
        if (visible && !sobreUi) {
            ultimoPunteroSobrePapelPx = xPx to yPx
        }
        val esBorrador = borradorRapido || st.herramienta == HerramientaEditorDesktop.BORRADOR
        val ocultarCursorAnillo = !esBorrador && st.herramienta == HerramientaEditorDesktop.NINGUNA
        val diametroPt = when {
            esBorrador -> st.grosorBorradorPt
            st.herramienta == HerramientaEditorDesktop.RESALTADOR -> st.grosorResaltadorPt
            else -> st.grosorBoligrafoPt
        }
        val radioPx = (diametroPt * 0.5f * pestanaActiva.camara.pxPorPt).coerceIn(3f, 64f)
        cursorLienzo = EstadoCursorLienzo(
            visible = visible && !ocultarCursorAnillo && !sobreUi,
            xPx = xPx,
            yPx = yPx,
            radioPx = radioPx,
            esBorrador = esBorrador,
            modoTablet2en1 = modoTablet2en1,
        )
        solicitarRepintado()
    }

    override fun alPanear(dxPx: Float, dyPx: Float) {
        val p = pestanaActiva
        p.camara.desplazar(dxPx, dyPx, p.layout, viewportAnchoPx, viewportAltoPx)
        actualizarPaginaVisibleActual()
        solicitarRepintado()
    }

    fun irAProgresoScrollVertical(progreso: Float) {
        val p = pestanaActiva
        p.camara.fijarProgresoScrollVertical(progreso, p.layout, viewportAltoPx)
        actualizarPaginaVisibleActual()
        solicitarRepintado()
    }

    fun irAProgresoScrollHorizontal(progreso: Float) {
        val p = pestanaActiva
        p.camara.fijarProgresoScrollHorizontal(progreso, p.layout, viewportAnchoPx)
        solicitarRepintado()
    }

    fun irAPagina(indice: Int) {
        val p = pestanaActiva
        val destino = indice.coerceIn(0, max(0, p.documento.cantidadPaginas - 1))
        p.paginaActual = destino
        p.camara.irAPagina(destino, p.layout, viewportAnchoPx, viewportAltoPx)
        sincronizarUi()
        solicitarRepintado()
    }

    fun irAPaginaAnterior() = irAPagina(pestanaActiva.paginaActual - 1)
    fun irAPaginaSiguiente() = irAPagina(pestanaActiva.paginaActual + 1)

    fun cambiarUmbralPuntaQuietaMs(ms: Long) {
        gestorEntrada.umbralPuntaQuietaMs = ms
        _ui.update { it.copy(umbralPuntaQuietaMs = gestorEntrada.umbralPuntaQuietaMs) }
    }

    override fun alZoomEnFoco(factor: Float, focoXPx: Float, focoYPx: Float) {
        val p = pestanaActiva
        p.camara.aplicarZoomEnFoco(factor, focoXPx, focoYPx, p.layout, viewportAnchoPx, viewportAltoPx)
        actualizarPaginaVisibleActual()
        _ui.update { it.copy(zoomPorcentaje = (p.camara.zoom * 100f).roundToInt()) }
        solicitarRepintado()
    }

    override fun alCambiarHaloPuntaQuieta(halo: EstadoHaloPuntaQuieta) {
        _ui.update { it.copy(haloPuntaQuieta = halo) }
    }

    override fun alInvocarBarraFlotante(xPx: Float, yPx: Float) {
        _ui.update {
            it.copy(
                barraVisible = true,
                barraFijada = false,
                barraPosicionXPx = xPx,
                barraPosicionYPx = yPx,
                popoverAbierto = PopoverEditorDesktop.NINGUNO,
            )
        }
    }

    override fun alDeshacer() {
        deseleccionarTodo()
        cancelarSplineActivo()
        cancelarEdicionTexto()
        val p = pestanaActiva
        val efecto = p.historial.deshacer(p.documento) ?: return
        aplicarEfecto(p, efecto)
    }

    override fun alRehacer() {
        deseleccionarTodo()
        cancelarSplineActivo()
        cancelarEdicionTexto()
        val p = pestanaActiva
        val efecto = p.historial.rehacer(p.documento) ?: return
        aplicarEfecto(p, efecto)
    }

    fun deseleccionarTodo() {
        deseleccionarImagen()
        deseleccionarSeleccionActiva()
    }

    fun deseleccionarSeleccionActiva() {
        if (seleccionActiva == null && selAntesPorCapa == null) return
        if (selAntesPorCapa != null) {
            finalizarInteraccionSeleccion()
        }
        seleccionActiva = null
        _ui.update { it.copy(seleccionActiva = null) }
        solicitarRepintado()
    }

    // --- Selección, movimiento, redimensionado y borrado directo de imágenes ---

    fun seleccionarImagen(paginaIndice: Int, capaIndice: Int, img: ElementoPagina.Imagen) {
        val sel = EstadoImagenSeleccionada(
            paginaIndice = paginaIndice,
            capaIndice = capaIndice,
            elementoId = img.id,
            leftPt = img.left,
            topPt = img.top,
            rightPt = img.right,
            bottomPt = img.bottom,
        )
        imagenSeleccionada = sel
        _ui.update { it.copy(imagenSeleccionada = sel) }
        solicitarRepintado()
    }

    fun deseleccionarImagen() {
        if (imagenSeleccionada == null && imagenAntesArrastre == null) return
        if (imagenAntesArrastre != null) {
            alFinalizarInteraccionImagen()
        }
        imagenSeleccionada = null
        _ui.update { it.copy(imagenSeleccionada = null) }
        solicitarRepintado()
    }

    /** Busca una imagen visible en `(xPx, yPx)` (de arriba a abajo en orden Z) y la selecciona. */
    fun intentarSeleccionarImagenEn(xPx: Float, yPx: Float): Boolean {
        val p = pestanaActiva
        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
        val loc = p.layout.localizarPagina(docX, docY) ?: return false
        val (pagIdx, xPt, yPt) = loc
        val pagina = p.documento.paginas.getOrNull(pagIdx) ?: return false

        for (capaIdx in pagina.capas.indices.reversed()) {
            val capa = pagina.capas[capaIdx]
            if (!capa.visible) continue
            for (elIdx in capa.elementos.indices.reversed()) {
                val el = capa.elementos[elIdx]
                if (el is ElementoPagina.Imagen && xPt in el.left..el.right && yPt in el.top..el.bottom) {
                    seleccionarImagen(pagIdx, capaIdx, el)
                    return true
                }
            }
        }
        return false
    }

    fun hitTestImagenSeleccionada(xPx: Float, yPx: Float): ZonaManijaImagen {
        val sel = imagenSeleccionada ?: return ZonaManijaImagen.NINGUNA
        val p = pestanaActiva
        val marco = p.layout.marcos.getOrNull(sel.paginaIndice) ?: return ZonaManijaImagen.NINGUNA
        val (sxL, syT) = p.camara.docPtAPantalla(marco.leftPt + sel.leftPt, marco.topPt + sel.topPt)
        val (sxR, syB) = p.camara.docPtAPantalla(marco.leftPt + sel.rightPt, marco.topPt + sel.bottomPt)
        val radioHandle = 20f * escalaDpiActual

        if (kotlin.math.hypot(xPx - sxL, yPx - syT) <= radioHandle) return ZonaManijaImagen.ESQUINA_NO
        if (kotlin.math.hypot(xPx - sxR, yPx - syT) <= radioHandle) return ZonaManijaImagen.ESQUINA_NE
        if (kotlin.math.hypot(xPx - sxL, yPx - syB) <= radioHandle) return ZonaManijaImagen.ESQUINA_SO
        if (kotlin.math.hypot(xPx - sxR, yPx - syB) <= radioHandle) return ZonaManijaImagen.ESQUINA_SE

        val pad = 6f * escalaDpiActual
        if (xPx in (sxL - pad)..(sxR + pad) && yPx in (syT - pad)..(syB + pad)) {
            return ZonaManijaImagen.CUERPO
        }
        return ZonaManijaImagen.NINGUNA
    }

    override fun alIniciarInteraccionImagen(xPx: Float, yPx: Float): Boolean {
        if (seleccionActiva != null) {
            if (iniciarInteraccionSeleccion(xPx, yPx)) return true
            deseleccionarSeleccionActiva()
            return false
        }
        val sel = imagenSeleccionada ?: return false
        val zona = hitTestImagenSeleccionada(xPx, yPx)
        if (zona == ZonaManijaImagen.NINGUNA) {
            deseleccionarImagen()
            return false
        }
        val p = pestanaActiva
        val capa = p.documento.paginas.getOrNull(sel.paginaIndice)?.capas?.getOrNull(sel.capaIndice)
            ?: run {
                deseleccionarImagen()
                return false
            }
        val actual = capa.elementos.firstOrNull { it.id == sel.elementoId } as? ElementoPagina.Imagen
            ?: run {
                deseleccionarImagen()
                return false
            }

        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
        imagenAntesArrastre = actual.copiarProfundo()
        zonaArrastreImagen = zona
        inicioArrastreDocXPt = docX
        inicioArrastreDocYPt = docY
        rectInicialImagenPt = com.conexion.apuntes.documento.RectanguloPt(actual.left, actual.top, actual.right, actual.bottom)
        val anchoAct = (actual.right - actual.left).coerceAtLeast(1f)
        val altoAct = (actual.bottom - actual.top).coerceAtLeast(1f)
        proporcionImagenArrastre = (anchoAct / altoAct).coerceIn(0.08f, 12f)
        huboCambioArrastreImagen = false
        return true
    }

    override fun alMoverInteraccionImagen(xPx: Float, yPx: Float) {
        if (zonaArrastreSeleccion != ZonaManijaSeleccion.NINGUNA) {
            moverInteraccionSeleccion(xPx, yPx)
            return
        }
        val sel = imagenSeleccionada ?: return
        val rectIni = rectInicialImagenPt ?: return
        val p = pestanaActiva
        val marco = p.layout.marcos.getOrNull(sel.paginaIndice) ?: return
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        val capa = pagina.capas.getOrNull(sel.capaIndice) ?: return
        val idxEl = capa.elementos.indexOfFirst { it.id == sel.elementoId }
        if (idxEl < 0) return
        val actual = capa.elementos[idxEl] as? ElementoPagina.Imagen ?: return

        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)
        val dxPt = docX - inicioArrastreDocXPt
        val dyPt = docY - inicioArrastreDocYPt
        val xLocal = (docX - marco.leftPt).coerceIn(0f, pagina.width)
        val yLocal = (docY - marco.topPt).coerceIn(0f, pagina.height)

        var nuevoL: Float
        var nuevoT: Float
        var nuevoR: Float
        var nuevoB: Float
        val minTam = 36f

        when (zonaArrastreImagen) {
            ZonaManijaImagen.CUERPO -> {
                val w = rectIni.ancho
                val h = rectIni.alto
                nuevoL = (rectIni.left + dxPt).coerceIn(0f, max(0f, pagina.width - w))
                nuevoT = (rectIni.top + dyPt).coerceIn(0f, max(0f, pagina.height - h))
                nuevoR = nuevoL + w
                nuevoB = nuevoT + h
            }
            ZonaManijaImagen.ESQUINA_SE -> {
                val maxW = max(minTam, pagina.width - rectIni.left)
                val maxH = max(minTam, pagina.height - rectIni.top)
                val candW = (xLocal - rectIni.left).coerceIn(minTam, maxW)
                val candH = (yLocal - rectIni.top).coerceIn(minTam, maxH)
                val wPorH = candH * proporcionImagenArrastre
                val wFinal = min(maxW, max(minTam, min(maxH * proporcionImagenArrastre, if (kotlin.math.abs(dxPt) >= kotlin.math.abs(dyPt)) candW else wPorH)))
                val hFinal = (wFinal / proporcionImagenArrastre).coerceIn(minTam, maxH)
                nuevoL = rectIni.left
                nuevoT = rectIni.top
                nuevoR = nuevoL + wFinal
                nuevoB = nuevoT + hFinal
            }
            ZonaManijaImagen.ESQUINA_SO -> {
                val maxW = max(minTam, rectIni.right)
                val maxH = max(minTam, pagina.height - rectIni.top)
                val candW = (rectIni.right - xLocal).coerceIn(minTam, maxW)
                val candH = (yLocal - rectIni.top).coerceIn(minTam, maxH)
                val wPorH = candH * proporcionImagenArrastre
                val wFinal = min(maxW, max(minTam, min(maxH * proporcionImagenArrastre, if (kotlin.math.abs(dxPt) >= kotlin.math.abs(dyPt)) candW else wPorH)))
                val hFinal = (wFinal / proporcionImagenArrastre).coerceIn(minTam, maxH)
                nuevoR = rectIni.right
                nuevoT = rectIni.top
                nuevoL = nuevoR - wFinal
                nuevoB = nuevoT + hFinal
            }
            ZonaManijaImagen.ESQUINA_NE -> {
                val maxW = max(minTam, pagina.width - rectIni.left)
                val maxH = max(minTam, rectIni.bottom)
                val candW = (xLocal - rectIni.left).coerceIn(minTam, maxW)
                val candH = (rectIni.bottom - yLocal).coerceIn(minTam, maxH)
                val wPorH = candH * proporcionImagenArrastre
                val wFinal = min(maxW, max(minTam, min(maxH * proporcionImagenArrastre, if (kotlin.math.abs(dxPt) >= kotlin.math.abs(dyPt)) candW else wPorH)))
                val hFinal = (wFinal / proporcionImagenArrastre).coerceIn(minTam, maxH)
                nuevoL = rectIni.left
                nuevoB = rectIni.bottom
                nuevoR = nuevoL + wFinal
                nuevoT = nuevoB - hFinal
            }
            ZonaManijaImagen.ESQUINA_NO -> {
                val maxW = max(minTam, rectIni.right)
                val maxH = max(minTam, rectIni.bottom)
                val candW = (rectIni.right - xLocal).coerceIn(minTam, maxW)
                val candH = (rectIni.bottom - yLocal).coerceIn(minTam, maxH)
                val wPorH = candH * proporcionImagenArrastre
                val wFinal = min(maxW, max(minTam, min(maxH * proporcionImagenArrastre, if (kotlin.math.abs(dxPt) >= kotlin.math.abs(dyPt)) candW else wPorH)))
                val hFinal = (wFinal / proporcionImagenArrastre).coerceIn(minTam, maxH)
                nuevoR = rectIni.right
                nuevoB = rectIni.bottom
                nuevoL = nuevoR - wFinal
                nuevoT = nuevoB - hFinal
            }
            ZonaManijaImagen.NINGUNA -> return
        }

        val regionAntes = actual.boundingBox()
        val actualizada = ElementoPagina.Imagen(
            left = nuevoL,
            top = nuevoT,
            right = nuevoR,
            bottom = nuevoB,
            pngBytes = actual.pngBytes,
            id = actual.id,
        )
        capa.elementos[idxEl] = actualizada
        p.indiceEspacial.reconstruirPagina(sel.paginaIndice, pagina)
        val regionDespues = actualizada.boundingBox()
        cacheTeselas.invalidarRegion(sel.paginaIndice, unirRects(regionAntes, regionDespues))

        val nuevaSel = sel.copy(leftPt = nuevoL, topPt = nuevoT, rightPt = nuevoR, bottomPt = nuevoB)
        imagenSeleccionada = nuevaSel
        huboCambioArrastreImagen = true
        _ui.update { it.copy(imagenSeleccionada = nuevaSel) }
        solicitarRepintado()
    }

    override fun alFinalizarInteraccionImagen() {
        if (zonaArrastreSeleccion != ZonaManijaSeleccion.NINGUNA || selAntesPorCapa != null) {
            finalizarInteraccionSeleccion()
            return
        }
        val antes = imagenAntesArrastre ?: return
        val sel = imagenSeleccionada
        imagenAntesArrastre = null
        zonaArrastreImagen = ZonaManijaImagen.NINGUNA
        rectInicialImagenPt = null

        if (!huboCambioArrastreImagen || sel == null) {
            huboCambioArrastreImagen = false
            return
        }
        huboCambioArrastreImagen = false

        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        val capa = pagina.capas.getOrNull(sel.capaIndice) ?: return
        val idxEl = capa.elementos.indexOfFirst { it.id == sel.elementoId }
        if (idxEl < 0) return
        val despues = capa.elementos[idxEl] as? ElementoPagina.Imagen ?: return
        val regionUnion = unirRects(antes.boundingBox(), despues.boundingBox())

        val cmd = ComandoDocumento.ModificarLoteElementos(
            paginaIndice = sel.paginaIndice,
            capaIndice = sel.capaIndice,
            eliminados = listOf(ElementoConPosicion(idxEl, antes)),
            agregados = listOf(ElementoConPosicion(idxEl, despues)),
            regionSuciaPt = regionUnion,
        )
        p.historial.registrarAplicado(cmd)
        p.cambiosSinGuardar = true
        p.documento.modificadoUtc = System.currentTimeMillis()
        escritorJournal.encolar(
            p.documento.docId,
            OperacionJournal.ReemplazarCapa(sel.paginaIndice, sel.capaIndice, capa.elementos.toList()),
        )
        cacheTeselas.invalidarRegion(sel.paginaIndice, regionUnion)
        sincronizarUi("Imagen ajustada")
        solicitarRepintado()
    }

    fun eliminarImagenSeleccionada() {
        val sel = imagenSeleccionada ?: return
        val p = pestanaActiva
        val capa = p.documento.paginas.getOrNull(sel.paginaIndice)?.capas?.getOrNull(sel.capaIndice) ?: run {
            deseleccionarImagen()
            return
        }
        val idxEl = capa.elementos.indexOfFirst { it.id == sel.elementoId }
        if (idxEl < 0) {
            deseleccionarImagen()
            return
        }
        val actual = capa.elementos[idxEl] as? ElementoPagina.Imagen ?: run {
            deseleccionarImagen()
            return
        }
        imagenSeleccionada = null
        imagenAntesArrastre = null
        _ui.update { it.copy(imagenSeleccionada = null) }
        ejecutarComando(
            ComandoDocumento.EliminarElemento(
                paginaIndice = sel.paginaIndice,
                capaIndice = sel.capaIndice,
                elemento = actual,
                indiceOriginal = idxEl,
            ),
        )
        sincronizarUi("Imagen eliminada")
    }

    private fun unirRectsNulable(a: RectanguloPt?, b: RectanguloPt): RectanguloPt =
        if (a == null) b else unirRects(a, b)

    private fun unirRects(
        a: com.conexion.apuntes.documento.RectanguloPt,
        b: com.conexion.apuntes.documento.RectanguloPt,
    ): com.conexion.apuntes.documento.RectanguloPt = com.conexion.apuntes.documento.RectanguloPt(
        left = min(a.left, b.left),
        top = min(a.top, b.top),
        right = max(a.right, b.right),
        bottom = max(a.bottom, b.bottom),
    )

    override fun alTapSimpleDedo(xPx: Float, yPx: Float) {
        if (seleccionActiva != null) {
            if (hitTestSeleccionActiva(xPx, yPx) == ZonaManijaSeleccion.NINGUNA) {
                deseleccionarSeleccionActiva()
            }
            return
        }
        if (intentarTocarMarcadorAudio(xPx, yPx)) {
            return
        }
        if (!intentarSeleccionarImagenEn(xPx, yPx) && imagenSeleccionada != null) {
            deseleccionarImagen()
        }
    }

    // --- Selección Avanzada (`MotorSeleccion` en `nucleo/`): mover, escalar, rotar, recolorear, copiar/pegar, Z y capas ---

    fun hitTestSeleccionActiva(xPx: Float, yPx: Float): ZonaManijaSeleccion {
        val sel = seleccionActiva ?: return ZonaManijaSeleccion.NINGUNA
        val p = pestanaActiva
        val marco = p.layout.marcos.getOrNull(sel.paginaIndice) ?: return ZonaManijaSeleccion.NINGUNA
        val caja = sel.cajaPt
        val (sxL, syT) = p.camara.docPtAPantalla(marco.leftPt + caja.left, marco.topPt + caja.top)
        val (sxR, syB) = p.camara.docPtAPantalla(marco.leftPt + caja.right, marco.topPt + caja.bottom)
        val radioHandle = 18f * escalaDpiActual

        // Manija superior circular de rotación `↻` (`26dp` encima del borde superior)
        val rotX = (sxL + sxR) * 0.5f
        val rotY = syT - 26f * escalaDpiActual
        if (kotlin.math.hypot(xPx - rotX, yPx - rotY) <= radioHandle) return ZonaManijaSeleccion.ROTAR

        if (kotlin.math.hypot(xPx - sxL, yPx - syT) <= radioHandle) return ZonaManijaSeleccion.ESQUINA_NO
        if (kotlin.math.hypot(xPx - sxR, yPx - syT) <= radioHandle) return ZonaManijaSeleccion.ESQUINA_NE
        if (kotlin.math.hypot(xPx - sxL, yPx - syB) <= radioHandle) return ZonaManijaSeleccion.ESQUINA_SO
        if (kotlin.math.hypot(xPx - sxR, yPx - syB) <= radioHandle) return ZonaManijaSeleccion.ESQUINA_SE

        val pad = 8f * escalaDpiActual
        if (xPx in (sxL - pad)..(sxR + pad) && yPx in (syT - pad)..(syB + pad)) {
            return ZonaManijaSeleccion.CUERPO
        }
        return ZonaManijaSeleccion.NINGUNA
    }

    private fun iniciarInteraccionSeleccion(xPx: Float, yPx: Float): Boolean {
        val sel = seleccionActiva ?: return false
        val zona = hitTestSeleccionActiva(xPx, yPx)
        if (zona == ZonaManijaSeleccion.NINGUNA) return false

        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return false
        val marco = p.layout.marcos.getOrNull(sel.paginaIndice) ?: return false
        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)

        val antesPorCapa = LinkedHashMap<Int, List<ElementoPagina>>()
        val basePorId = HashMap<Long, ElementoPagina>(sel.items.size)
        val porCapa = sel.items.groupBy({ it.capaIndice }, { it.elementoId })
        for ((capaIdx, ids) in porCapa) {
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            val idSet = ids.toHashSet()
            antesPorCapa[capaIdx] = capa.elementos.map { it.copiarProfundo() }
            for (el in capa.elementos) {
                if (el.id in idSet) basePorId[el.id] = el.copiarProfundo()
            }
        }
        if (basePorId.isEmpty()) return false

        zonaArrastreSeleccion = zona
        selInicioDocXPt = docX
        selInicioDocYPt = docY
        selCajaInicialPt = sel.cajaPt
        selAntesPorCapa = antesPorCapa
        selElementosBasePorId = basePorId
        selHuboCambioArrastre = false

        val cxDoc = marco.leftPt + (sel.cajaPt.left + sel.cajaPt.right) * 0.5f
        val cyDoc = marco.topPt + (sel.cajaPt.top + sel.cajaPt.bottom) * 0.5f
        selAnguloInicioRad = kotlin.math.atan2((docY - cyDoc).toDouble(), (docX - cxDoc).toDouble())
        return true
    }

    private fun moverInteraccionSeleccion(xPx: Float, yPx: Float) {
        val sel = seleccionActiva ?: return
        val cajaIni = selCajaInicialPt ?: return
        val basePorId = selElementosBasePorId ?: return
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        val marco = p.layout.marcos.getOrNull(sel.paginaIndice) ?: return
        val (docX, docY) = p.camara.pantallaADocPt(xPx, yPx)

        val dxPt = docX - selInicioDocXPt
        val dyPt = docY - selInicioDocYPt
        val xLocal = docX - marco.leftPt
        val yLocal = docY - marco.topPt
        val wIni = cajaIni.ancho.coerceAtLeast(8f)
        val hIni = cajaIni.alto.coerceAtLeast(8f)

        val transformar: (ElementoPagina) -> ElementoPagina = when (zonaArrastreSeleccion) {
            ZonaManijaSeleccion.CUERPO -> { el ->
                val dx = if (_ui.value.imanCuadricula) MotorFormas.ajustarACuadricula(dxPt) else dxPt
                val dy = if (_ui.value.imanCuadricula) MotorFormas.ajustarACuadricula(dyPt) else dyPt
                MotorSeleccion.trasladarElemento(el, dx, dy)
            }
            ZonaManijaSeleccion.ESQUINA_SE -> { el ->
                val sx = ((xLocal - cajaIni.left) / wIni).coerceIn(0.12f, 8f)
                val sy = ((yLocal - cajaIni.top) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.left, cajaIni.top, sx, sy)
            }
            ZonaManijaSeleccion.ESQUINA_SO -> { el ->
                val sx = ((cajaIni.right - xLocal) / wIni).coerceIn(0.12f, 8f)
                val sy = ((yLocal - cajaIni.top) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.right, cajaIni.top, sx, sy)
            }
            ZonaManijaSeleccion.ESQUINA_NE -> { el ->
                val sx = ((xLocal - cajaIni.left) / wIni).coerceIn(0.12f, 8f)
                val sy = ((cajaIni.bottom - yLocal) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.left, cajaIni.bottom, sx, sy)
            }
            ZonaManijaSeleccion.ESQUINA_NO -> { el ->
                val sx = ((cajaIni.right - xLocal) / wIni).coerceIn(0.12f, 8f)
                val sy = ((cajaIni.bottom - yLocal) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.right, cajaIni.bottom, sx, sy)
            }
            ZonaManijaSeleccion.ROTAR -> {
                val cxLocal = (cajaIni.left + cajaIni.right) * 0.5f
                val cyLocal = (cajaIni.top + cajaIni.bottom) * 0.5f
                val angActual = kotlin.math.atan2((yLocal - cyLocal).toDouble(), (xLocal - cxLocal).toDouble())
                var deltaDeg = Math.toDegrees(angActual - selAnguloInicioRad).toFloat()
                if (_ui.value.imanAngulos) {
                    val mult = (deltaDeg / 15f).roundToInt() * 15f
                    if (kotlin.math.abs(deltaDeg - mult) <= 4.5f) deltaDeg = mult
                }
                val deltaRad = Math.toRadians(deltaDeg.toDouble())
                val fnRotar: (ElementoPagina) -> ElementoPagina = { el ->
                    MotorSeleccion.rotarElemento(el, cxLocal, cyLocal, deltaRad)
                }
                fnRotar
            }
            ZonaManijaSeleccion.NINGUNA -> return
        }

        var regionSucia: RectanguloPt? = sel.cajaPt
        val porCapa = sel.items.groupBy({ it.capaIndice }, { it.elementoId })
        for ((capaIdx, ids) in porCapa) {
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            val idSet = ids.toHashSet()
            for (i in capa.elementos.indices) {
                val elActual = capa.elementos[i]
                if (elActual.id in idSet) {
                    val base = basePorId[elActual.id] ?: continue
                    val nuevo = transformar(base)
                    regionSucia = unirRectsNulable(regionSucia, elActual.boundingBox())
                    regionSucia = unirRectsNulable(regionSucia, nuevo.boundingBox())
                    capa.elementos[i] = nuevo
                }
            }
        }

        p.indiceEspacial.reconstruirPagina(sel.paginaIndice, pagina)
        regionSucia?.let { cacheTeselas.invalidarRegion(sel.paginaIndice, it) }
        val nuevaSel = MotorSeleccion.recalcularCaja(pagina, sel)
        seleccionActiva = nuevaSel
        selHuboCambioArrastre = true
        _ui.update { it.copy(seleccionActiva = nuevaSel) }
        solicitarRepintado()
    }

    private fun finalizarInteraccionSeleccion() {
        val antes = selAntesPorCapa
        val sel = seleccionActiva
        val cajaIni = selCajaInicialPt
        zonaArrastreSeleccion = ZonaManijaSeleccion.NINGUNA
        selAntesPorCapa = null
        selElementosBasePorId = null
        selCajaInicialPt = null

        if (!selHuboCambioArrastre || antes == null || sel == null) {
            selHuboCambioArrastre = false
            return
        }
        selHuboCambioArrastre = false

        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        val despues = LinkedHashMap<Int, List<ElementoPagina>>()
        val ops = ArrayList<OperacionJournal>(antes.size)
        for (capaIdx in antes.keys) {
            val elems = pagina.capas.getOrNull(capaIdx)?.elementos?.map { it.copiarProfundo() } ?: continue
            despues[capaIdx] = elems
            ops.add(OperacionJournal.ReemplazarCapa(sel.paginaIndice, capaIdx, elems))
        }
        val regionUnion = if (cajaIni != null) unirRects(cajaIni, sel.cajaPt) else sel.cajaPt
        val cmd = ComandoDocumento.ModificarMultiplesCapas(
            paginaIndice = sel.paginaIndice,
            antesPorCapa = antes,
            despuesPorCapa = despues,
            regionSuciaPt = regionUnion,
        )
        p.historial.registrarAplicado(cmd)
        p.cambiosSinGuardar = true
        p.documento.modificadoUtc = System.currentTimeMillis()
        escritorJournal.encolar(p.documento.docId, ops)
        cacheTeselas.invalidarRegion(sel.paginaIndice, regionUnion)
        sincronizarUi("Selección transformada")
        solicitarRepintado()
    }

    fun seleccionarModoSeleccion(modo: ModoSeleccion) {
        _ui.update { it.copy(modoSeleccion = modo, herramienta = HerramientaEditorDesktop.SELECCION, popoverAbierto = PopoverEditorDesktop.NINGUNO) }
        gestorEntrada.herramientaManoActiva = false
    }

    fun alternarSeleccionMulticapa() {
        _ui.update { it.copy(seleccionMulticapa = !it.seleccionMulticapa) }
    }

    fun recolorearSeleccionActiva(nuevoColorArgb: Int) {
        val sel = seleccionActiva ?: return
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        val cmd = MotorSeleccion.construirComandoTransformar(pagina, sel) { el ->
            MotorSeleccion.recolorearElemento(el, nuevoColorArgb)
        } ?: return
        ejecutarComando(cmd)
        sincronizarUi("Color actualizado en selección")
    }

    fun eliminarSeleccionActiva() {
        val sel = seleccionActiva ?: return
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        val cmd = MotorSeleccion.construirComandoEliminar(pagina, sel) ?: return
        seleccionActiva = null
        _ui.update { it.copy(seleccionActiva = null) }
        ejecutarComando(cmd)
        sincronizarUi("Selección eliminada")
    }

    fun copiarSeleccionActiva(): Boolean {
        val sel = seleccionActiva ?: return false
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return false
        val copiados = ArrayList<ElementoPagina>(sel.items.size)
        for (item in sel.items) {
            val el = pagina.capas.getOrNull(item.capaIndice)?.elementos?.firstOrNull { it.id == item.elementoId }
            if (el != null) copiados.add(el.copiarProfundo())
        }
        if (copiados.isEmpty()) return false
        portapapelesVectorial.clear()
        portapapelesVectorial.addAll(copiados)
        _ui.update { it.copy(tienePortapapelesVectorial = true) }
        sincronizarUi("${copiados.size} elemento(s) copiado(s)")
        return true
    }

    fun cortarSeleccionActiva(): Boolean {
        if (!copiarSeleccionActiva()) return false
        eliminarSeleccionActiva()
        return true
    }

    fun duplicarSeleccionActiva() {
        if (!copiarSeleccionActiva()) return
        pegarPortapapelesVectorial(offsetPt = 20f, enPuntero = false)
    }

    /**
     * Pega los elementos del portapapeles vectorial. Cuando [enPuntero] es `true` y existe una
     * posición reciente del puntero sobre alguna página del documento, centra la copia exactamente
     * donde está el puntero (incluso si se cambió de página); en caso contrario aplica [offsetPt].
     */
    fun pegarPortapapelesVectorial(offsetPt: Float = 20f, enPuntero: Boolean = true): Boolean {
        if (portapapelesVectorial.isEmpty()) return false
        val p = pestanaActiva
        var pagIdx = p.paginaActual
        var dxPt = offsetPt
        var dyPt = offsetPt

        val punteroPx = if (enPuntero) ultimoPunteroSobrePapelPx else null
        if (punteroPx != null) {
            val (docX, docY) = p.camara.pantallaADocPt(punteroPx.first, punteroPx.second)
            val loc = p.layout.localizarPagina(docX, docY, margenToleranciaPt = 16f)
            if (loc != null) {
                val pagDestino = p.documento.paginas.getOrNull(loc.first)
                if (pagDestino != null) {
                    var cajaOrig: RectanguloPt? = null
                    portapapelesVectorial.forEach { cajaOrig = unirRectsNulable(cajaOrig, it.boundingBox()) }
                    val cOrig = cajaOrig
                    if (cOrig != null && !cOrig.estaVacio) {
                        val cxOrig = (cOrig.left + cOrig.right) * 0.5f
                        val cyOrig = (cOrig.top + cOrig.bottom) * 0.5f
                        val halfW = cOrig.ancho * 0.5f
                        val halfH = cOrig.alto * 0.5f
                        val targetCx = if (pagDestino.width > cOrig.ancho + 8f) {
                            loc.second.coerceIn(halfW + 4f, pagDestino.width - halfW - 4f)
                        } else {
                            pagDestino.width * 0.5f
                        }
                        val targetCy = if (pagDestino.height > cOrig.alto + 8f) {
                            loc.third.coerceIn(halfH + 4f, pagDestino.height - halfH - 4f)
                        } else {
                            pagDestino.height * 0.5f
                        }
                        pagIdx = loc.first
                        dxPt = targetCx - cxOrig
                        dyPt = targetCy - cyOrig
                    }
                }
            }
        }

        val pagina = p.documento.paginas.getOrNull(pagIdx) ?: return false
        p.paginaActual = pagIdx
        val capaIdx = p.capaActiva.coerceIn(0, max(0, pagina.capas.lastIndex))
        val clonados = MotorSeleccion.duplicarConNuevosIds(portapapelesVectorial, dxPt, dyPt)
        val capa = pagina.capas[capaIdx]
        val antes = capa.elementos.map { it.copiarProfundo() }
        val despues = ArrayList<ElementoPagina>(antes.size + clonados.size).apply {
            addAll(antes)
            addAll(clonados)
        }
        var region: RectanguloPt? = null
        clonados.forEach { region = unirRectsNulable(region, it.boundingBox()) }
        ejecutarComando(
            ComandoDocumento.ModificarMultiplesCapas(
                paginaIndice = pagIdx,
                antesPorCapa = mapOf(capaIdx to antes),
                despuesPorCapa = mapOf(capaIdx to despues),
                regionSuciaPt = region,
            ),
        )
        val nuevaSel = SeleccionActiva(
            paginaIndice = pagIdx,
            items = clonados.map { ItemSeleccionado(capaIdx, it.id) },
            cajaPt = region ?: RectanguloPt.VACIO,
            multicapa = false,
        )
        seleccionActiva = nuevaSel
        _ui.update { it.copy(seleccionActiva = nuevaSel) }
        sincronizarUi("${clonados.size} elemento(s) pegado(s)")
        return true
    }

    /** `Ctrl+V`: si hay elementos copiados en el editor (o herramienta Selección activa), los pega donde está el puntero; si no, pega imagen del sistema. */
    fun pegarVectorialOImagen(): Boolean {
        if (portapapelesVectorial.isNotEmpty() &&
            (_ui.value.herramienta == HerramientaEditorDesktop.SELECCION || seleccionActiva != null || !tieneImagenEnPortapapelesSistema())
        ) {
            return pegarPortapapelesVectorial(enPuntero = true)
        }
        return if (pegarImagenDesdePortapapeles(enPuntero = true)) true else pegarPortapapelesVectorial(enPuntero = true)
    }

    private fun tieneImagenEnPortapapelesSistema(): Boolean = try {
        Toolkit.getDefaultToolkit().systemClipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)
    } catch (_: Throwable) {
        false
    }

    fun ordenZSeleccionActiva(accion: AccionOrdenZ) {
        val sel = seleccionActiva ?: return
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        val cmd = MotorSeleccion.construirComandoOrdenZ(pagina, sel, accion) ?: return
        ejecutarComando(cmd)
        sincronizarUi("Orden Z actualizado")
    }

    fun moverSeleccionACapa(deltaCapa: Int) {
        val sel = seleccionActiva ?: return
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(sel.paginaIndice) ?: return
        if (pagina.capas.size <= 1) return
        val capaBase = sel.items.firstOrNull()?.capaIndice ?: p.capaActiva
        val destino = (capaBase + deltaCapa).coerceIn(0, pagina.capas.lastIndex)
        if (destino == capaBase) return
        val par = MotorSeleccion.construirComandoMoverACapa(pagina, sel, destino) ?: return
        ejecutarComando(par.first)
        seleccionActiva = par.second
        p.capaActiva = destino
        _ui.update { it.copy(seleccionActiva = par.second) }
        sincronizarUi("Movido a ${pagina.capas[destino].nombre ?: "Capa ${destino + 1}"}")
    }

    fun editarTextoDeSeleccionActiva(): Boolean {
        val sel = seleccionActiva ?: return false
        if (sel.items.size != 1) return false
        val item = sel.items[0]
        val p = pestanaActiva
        val el = p.documento.paginas.getOrNull(sel.paginaIndice)?.capas?.getOrNull(item.capaIndice)
            ?.elementos?.firstOrNull { it.id == item.elementoId } as? ElementoPagina.Texto ?: return false
        deseleccionarSeleccionActiva()
        _ui.update {
            it.copy(
                edicionTexto = EstadoEdicionTexto(
                    paginaIndice = sel.paginaIndice,
                    capaIndice = item.capaIndice,
                    xPt = el.x,
                    yPt = el.y,
                    texto = el.contenido,
                    tamanoPt = el.size,
                    colorArgb = el.colorArgb,
                    fuente = el.font,
                    elementoOriginalId = el.id,
                ),
            )
        }
        return true
    }

    // --- Formas y Spline (`MotorFormas` en `nucleo/`) ---

    fun seleccionarModoForma(modo: ModoForma) {
        if (modo != ModoForma.SPLINE) cancelarSplineActivo()
        deseleccionarTodo()
        gestorEntrada.herramientaManoActiva = false
        _ui.update {
            it.copy(
                herramienta = HerramientaEditorDesktop.FORMAS,
                modoForma = modo,
                popoverAbierto = PopoverEditorDesktop.NINGUNO,
                mensajeEstado = if (modo == ModoForma.SPLINE) {
                    "Spline: toca para añadir nodos · Enter o Listo para terminar"
                } else {
                    "Forma: ${modo.etiqueta}"
                },
            )
        }
    }

    fun alternarRellenoForma() {
        _ui.update { it.copy(rellenoFormaActivo = !it.rellenoFormaActivo) }
    }

    private fun actualizarVistaPreviaSpline() {
        val st = _ui.value
        val trazo = MotorFormas.generarSpline(
            nodosPt = nodosSplineActivos,
            tool = HerramientaTrazo.PEN,
            colorArgb = st.colorBoligrafoArgb,
            anchoBasePt = st.grosorBoligrafoPt,
            estiloLinea = st.estiloLineaBoligrafo,
            rellenoAlpha = if (st.rellenoFormaActivo) 64 else null,
        )
        vistaPreviaForma = VistaPreviaFormaViva(
            paginaIndice = splinePaginaIndice,
            modo = ModoForma.SPLINE,
            trazos = if (trazo != null) listOf(trazo) else emptyList(),
            nodosSplinePt = nodosSplineActivos.toList(),
        )
        _ui.update { it.copy(nodosSplinePendientes = nodosSplineActivos.size) }
        solicitarRepintado()
    }

    fun confirmarSplineActivo() {
        if (nodosSplineActivos.size < 2) {
            cancelarSplineActivo()
            return
        }
        val st = _ui.value
        val trazo = MotorFormas.generarSpline(
            nodosPt = nodosSplineActivos,
            tool = HerramientaTrazo.PEN,
            colorArgb = st.colorBoligrafoArgb,
            anchoBasePt = st.grosorBoligrafoPt,
            estiloLinea = st.estiloLineaBoligrafo,
            rellenoAlpha = if (st.rellenoFormaActivo) 64 else null,
        )
        val pagIdx = splinePaginaIndice
        nodosSplineActivos.clear()
        vistaPreviaForma = null
        _ui.update { it.copy(nodosSplinePendientes = 0) }
        if (trazo != null) {
            insertarTrazosAtomicos(pagIdx, listOf(trazo), "Curva Spline añadida")
        } else {
            solicitarRepintado()
        }
    }

    fun cancelarSplineActivo() {
        if (nodosSplineActivos.isEmpty() && vistaPreviaForma?.modo != ModoForma.SPLINE) return
        nodosSplineActivos.clear()
        if (vistaPreviaForma?.modo == ModoForma.SPLINE) vistaPreviaForma = null
        _ui.update { it.copy(nodosSplinePendientes = 0) }
        solicitarRepintado()
    }

    private fun insertarTrazosAtomicos(paginaIndice: Int, trazos: List<ElementoPagina.Trazo>, mensaje: String) {
        if (trazos.isEmpty()) return
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(paginaIndice) ?: return
        val capaIdx = p.capaActiva.coerceIn(0, max(0, pagina.capas.lastIndex))
        if (trazos.size == 1) {
            ejecutarComando(ComandoDocumento.AgregarElemento(paginaIndice, capaIdx, trazos[0]))
        } else {
            val capa = pagina.capas[capaIdx]
            val antes = capa.elementos.map { it.copiarProfundo() }
            val despues = ArrayList<ElementoPagina>(antes.size + trazos.size).apply {
                addAll(antes)
                addAll(trazos)
            }
            var region: RectanguloPt? = null
            trazos.forEach { region = unirRectsNulable(region, it.boundingBox()) }
            ejecutarComando(
                ComandoDocumento.ModificarMultiplesCapas(
                    paginaIndice = paginaIndice,
                    antesPorCapa = mapOf(capaIdx to antes),
                    despuesPorCapa = mapOf(capaIdx to despues),
                    regionSuciaPt = region,
                ),
            )
        }
        sincronizarUi(mensaje)
    }

    // --- Cuadros de texto tipográfico (`<text>`) ---

    fun abrirOEditarTextoEn(paginaIndice: Int, xPt: Float, yPt: Float) {
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(paginaIndice) ?: return
        val capaIdx = p.capaActiva.coerceIn(0, max(0, pagina.capas.lastIndex))

        // Si el usuario tocó sobre un cuadro de texto existente, abrirlo para editar en sitio
        for (cIdx in pagina.capas.indices.reversed()) {
            val capa = pagina.capas[cIdx]
            if (!capa.visible) continue
            val existente = capa.elementos.lastOrNull { el ->
                el is ElementoPagina.Texto && el.boundingBox().expandido(8f).contiene(xPt, yPt)
            } as? ElementoPagina.Texto
            if (existente != null) {
                _ui.update {
                    it.copy(
                        popoverAbierto = PopoverEditorDesktop.NINGUNO,
                        edicionTexto = EstadoEdicionTexto(
                            paginaIndice = paginaIndice,
                            capaIndice = cIdx,
                            xPt = existente.x,
                            yPt = existente.y,
                            texto = existente.contenido,
                            tamanoPt = existente.size,
                            colorArgb = existente.colorArgb,
                            fuente = existente.font,
                            elementoOriginalId = existente.id,
                        ),
                    )
                }
                return
            }
        }

        _ui.update { st ->
            st.copy(
                popoverAbierto = PopoverEditorDesktop.NINGUNO,
                edicionTexto = EstadoEdicionTexto(
                    paginaIndice = paginaIndice,
                    capaIndice = capaIdx,
                    xPt = xPt.coerceIn(16f, (pagina.width - 80f).coerceAtLeast(16f)),
                    yPt = yPt.coerceIn(16f, (pagina.height - 32f).coerceAtLeast(16f)),
                    texto = "",
                    tamanoPt = 14f,
                    colorArgb = st.colorBoligrafoArgb,
                    fuente = "Sans",
                    elementoOriginalId = null,
                ),
            )
        }
    }

    fun abrirEditorTextoEnCentro() {
        val p = pestanaActiva
        val (docX, docY) = p.camara.pantallaADocPt(viewportAnchoPx * 0.5f, viewportAltoPx * 0.42f)
        val loc = p.layout.localizarPagina(docX, docY)
        if (loc != null) {
            abrirOEditarTextoEn(loc.first, loc.second, loc.third)
        } else {
            val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
            abrirOEditarTextoEn(p.paginaActual, pag.width * 0.25f, pag.height * 0.25f)
        }
    }

    fun actualizarEdicionTexto(nuevoTexto: String? = null, nuevoTamanoPt: Float? = null, nuevoColorArgb: Int? = null) {
        _ui.update { st ->
            val ed = st.edicionTexto ?: return@update st
            st.copy(
                edicionTexto = ed.copy(
                    texto = nuevoTexto ?: ed.texto,
                    tamanoPt = nuevoTamanoPt ?: ed.tamanoPt,
                    colorArgb = nuevoColorArgb ?: ed.colorArgb,
                ),
            )
        }
    }

    fun confirmarEdicionTexto() {
        val ed = _ui.value.edicionTexto ?: return
        _ui.update {
            it.copy(
                edicionTexto = null,
                herramienta = if (it.herramienta == HerramientaEditorDesktop.TEXTO) HerramientaEditorDesktop.NINGUNA else it.herramienta,
            )
        }
        val p = pestanaActiva
        val pagina = p.documento.paginas.getOrNull(ed.paginaIndice) ?: return
        val capa = pagina.capas.getOrNull(ed.capaIndice) ?: return
        val textoLimpio = ed.texto.trimEnd()

        if (ed.elementoOriginalId != null) {
            val idxOrig = capa.elementos.indexOfFirst { it.id == ed.elementoOriginalId }
            val orig = capa.elementos.getOrNull(idxOrig) as? ElementoPagina.Texto ?: return
            if (textoLimpio.isBlank()) {
                ejecutarComando(ComandoDocumento.EliminarElemento(ed.paginaIndice, ed.capaIndice, orig, idxOrig))
                sincronizarUi("Texto eliminado")
            } else {
                val actualizado = orig.copy(
                    contenido = textoLimpio,
                    size = ed.tamanoPt,
                    colorArgb = ed.colorArgb,
                    font = ed.fuente,
                )
                ejecutarComando(ComandoDocumento.ReemplazarElemento(ed.paginaIndice, ed.capaIndice, orig, actualizado))
                sincronizarUi("Texto actualizado")
            }
        } else if (textoLimpio.isNotBlank()) {
            val nuevo = ElementoPagina.Texto(
                x = ed.xPt,
                y = ed.yPt,
                font = ed.fuente,
                size = ed.tamanoPt,
                colorArgb = ed.colorArgb,
                contenido = textoLimpio,
            )
            ejecutarComando(ComandoDocumento.AgregarElemento(ed.paginaIndice, ed.capaIndice, nuevo))
            sincronizarUi("Cuadro de texto añadido")
        }
    }

    fun cancelarEdicionTexto() {
        val st = _ui.value
        if (st.edicionTexto == null && st.herramienta != HerramientaEditorDesktop.TEXTO) return
        textoToqueProvisional = null
        _ui.update {
            it.copy(
                edicionTexto = null,
                herramienta = if (it.herramienta == HerramientaEditorDesktop.TEXTO) HerramientaEditorDesktop.NINGUNA else it.herramienta,
            )
        }
    }

    // --- Comandos del Editor ---

    private fun ejecutarComando(comando: ComandoDocumento) {
        val p = pestanaActiva
        val efecto = p.historial.ejecutar(p.documento, comando)
        aplicarEfecto(p, efecto)
    }

    private fun aplicarEfecto(p: PestanaDocumentoDesktop, efecto: EfectoComando) {
        p.cambiosSinGuardar = true
        if (efecto.requiereReconstruirLayout) {
            p.reconstruirLayout()
            p.indiceEspacial.reconstruir(p.documento)
            cacheTeselas.limpiar()
        } else if (efecto.requiereInvalidarTodasLasPaginas) {
            p.indiceEspacial.reconstruir(p.documento)
            cacheTeselas.limpiar()
        } else {
            val pagIdx = efecto.paginaAfectada
            if (pagIdx != null) {
                if (efecto.requiereReindexarPagina) {
                    p.documento.paginas.getOrNull(pagIdx)?.let { pag ->
                        p.indiceEspacial.reconstruirPagina(pagIdx, pag)
                    }
                }
                val reg = efecto.regionSuciaPt
                if (reg != null) {
                    cacheTeselas.invalidarRegion(pagIdx, reg)
                } else {
                    cacheTeselas.invalidarPagina(pagIdx)
                }
            }
        }
        if (efecto.operacionesJournal.isNotEmpty()) {
            escritorJournal.encolar(p.documento.docId, efecto.operacionesJournal)
        }
        sincronizarUi()
        solicitarRepintado()
    }

    // --- Herramientas, estilos y popovers ---

    fun deseleccionarHerramienta() {
        cancelarSplineActivo()
        deseleccionarSeleccionActiva()
        textoToqueProvisional = null
        objetoToqueProvisional = null
        splineNodoProvisional = null
        gestorEntrada.herramientaManoActiva = false
        _ui.update {
            it.copy(
                herramienta = HerramientaEditorDesktop.NINGUNA,
                popoverAbierto = PopoverEditorDesktop.NINGUNO,
                edicionTexto = null,
            )
        }
    }

    fun seleccionarHerramienta(h: HerramientaEditorDesktop) {
        if (h == HerramientaEditorDesktop.NINGUNA) {
            deseleccionarHerramienta()
            return
        }
        val yaActiva = _ui.value.herramienta == h
        val popActual = _ui.value.popoverAbierto
        val popHerramienta = when (h) {
            HerramientaEditorDesktop.BOLIGRAFO -> PopoverEditorDesktop.BOLIGRAFO
            HerramientaEditorDesktop.RESALTADOR -> PopoverEditorDesktop.RESALTADOR
            HerramientaEditorDesktop.BORRADOR -> PopoverEditorDesktop.BORRADOR
            HerramientaEditorDesktop.SELECCION -> PopoverEditorDesktop.SELECCION
            HerramientaEditorDesktop.FORMAS -> PopoverEditorDesktop.FORMAS
            else -> PopoverEditorDesktop.NINGUNO
        }

        // Toggle de deselección:
        // - Herramientas sin popover (Mano, Espacio vertical, Texto, Láser): 2.º clic deselecciona inmediatamente.
        // - Herramientas con popover (Bolígrafo, Resaltador, Borrador, Selección, Formas):
        //   1.º clic sobre activa abre su popover de ajustes; clic con popover abierto deselecciona.
        if (yaActiva && (popHerramienta == PopoverEditorDesktop.NINGUNO || popActual == popHerramienta)) {
            deseleccionarHerramienta()
            return
        }

        if (h != HerramientaEditorDesktop.FORMAS) cancelarSplineActivo()
        if (h != HerramientaEditorDesktop.SELECCION) deseleccionarSeleccionActiva()
        if (h != HerramientaEditorDesktop.TEXTO && _ui.value.edicionTexto != null) {
            cancelarEdicionTexto()
        }

        val abrirAlEntrar = !yaActiva && h == HerramientaEditorDesktop.FORMAS
        gestorEntrada.herramientaManoActiva = (h == HerramientaEditorDesktop.MANO)
        _ui.update {
            it.copy(
                herramienta = h,
                popoverAbierto = when {
                    abrirAlEntrar -> PopoverEditorDesktop.FORMAS
                    yaActiva -> popHerramienta
                    else -> PopoverEditorDesktop.NINGUNO
                },
            )
        }
    }

    fun alternarPopover(pop: PopoverEditorDesktop) {
        val st = _ui.value
        // Paridad F5.A1: 2.º clic en Reglas con popover abierto quita la regla/escuadra/compás activa
        if (pop == PopoverEditorDesktop.REGLAS &&
            st.popoverAbierto == PopoverEditorDesktop.REGLAS &&
            st.instrumentoActivo != InstrumentoGeometrico.NINGUNO
        ) {
            seleccionarInstrumento(InstrumentoGeometrico.NINGUNO)
            return
        }
        _ui.update {
            it.copy(popoverAbierto = if (it.popoverAbierto == pop) PopoverEditorDesktop.NINGUNO else pop)
        }
    }

    fun cerrarPopovers() {
        _ui.update { it.copy(popoverAbierto = PopoverEditorDesktop.NINGUNO) }
    }

    fun alternarFijarBarra() {
        val nueva = !_ui.value.barraFijada
        gestorEntrada.barraFijada = nueva
        _ui.update {
            it.copy(
                barraFijada = nueva,
                barraVisible = true,
                barraPosicionXPx = null,
                barraPosicionYPx = null,
            )
        }
        sincronizarMargenSuperiorCamaras(ajustarOffsetSiEnTope = true)
        solicitarRepintado()
    }

    fun mostrarBarraFlotante() {
        _ui.update { it.copy(barraVisible = true, barraPosicionXPx = null, barraPosicionYPx = null) }
    }

    fun elegirColorRapido(argb: Int) {
        if (seleccionActiva != null) {
            recolorearSeleccionActiva(argb)
            return
        }
        val st = _ui.value
        if (st.edicionTexto != null) {
            actualizarEdicionTexto(nuevoColorArgb = argb)
            return
        }
        if (st.herramienta == HerramientaEditorDesktop.RESALTADOR) {
            val semi = (0x7F shl 24) or (argb and 0x00FFFFFF)
            _ui.update { it.copy(colorResaltadorArgb = semi) }
        } else if (st.herramienta == HerramientaEditorDesktop.FORMAS || st.herramienta == HerramientaEditorDesktop.TEXTO) {
            _ui.update { it.copy(colorBoligrafoArgb = argb) }
        } else {
            _ui.update { it.copy(colorBoligrafoArgb = argb, herramienta = HerramientaEditorDesktop.BOLIGRAFO) }
            gestorEntrada.herramientaManoActiva = false
        }
    }

    fun cambiarGrosorBoligrafo(pt: Float) = _ui.update { it.copy(grosorBoligrafoPt = pt) }
    fun cambiarEstiloLinea(estilo: EstiloLinea) = _ui.update { it.copy(estiloLineaBoligrafo = estilo) }
    fun cambiarUsarPresion(activo: Boolean) = _ui.update { it.copy(usarPresionBoligrafo = activo) }
    fun cambiarGrosorResaltador(pt: Float) = _ui.update { it.copy(grosorResaltadorPt = pt) }
    fun cambiarColorResaltador(argb: Int) = _ui.update { it.copy(colorResaltadorArgb = argb) }
    fun cambiarModoBorrador(modo: ModoBorradorDesktop) = _ui.update { it.copy(modoBorrador = modo) }
    fun cambiarGrosorBorrador(pt: Float) = _ui.update { it.copy(grosorBorradorPt = pt) }
    fun cambiarAutoAnadirPagina(activo: Boolean) = _ui.update { it.copy(autoAnadirPagina = activo) }

    // --- Páginas y Capas ---

    fun agregarPagina(alFinal: Boolean = false, antes: Boolean = false, navegar: Boolean = true) {
        val p = pestanaActiva
        val actual = p.documento.paginas.getOrNull(p.paginaActual) ?: Pagina.crear(TamanoHojaPreset.A4)
        // Si la página actual es PDF, insertar una hoja cuadriculada limpia en vez de duplicar la misma hoja del PDF
        val fondoNueva = if (actual.fondo is FondoPagina.Pdf) {
            FondoPagina.Solido(
                colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                estilo = EstiloFondoSolido.GRAPH,
                config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
            )
        } else {
            actual.fondo.copiarProfundo()
        }
        val nueva = Pagina(width = actual.width, height = actual.height, fondo = fondoNueva)
        val idxDestino = when {
            alFinal -> p.documento.cantidadPaginas
            antes -> p.paginaActual
            else -> p.paginaActual + 1
        }
        ejecutarComando(ComandoDocumento.AgregarPagina(idxDestino, nueva))
        if (navegar) {
            p.paginaActual = idxDestino
            p.camara.irAPagina(idxDestino, p.layout, viewportAnchoPx, viewportAltoPx)
            sincronizarUi("Página ${idxDestino + 1} añadida")
            solicitarRepintado()
        }
    }

    fun duplicarPaginaActual() {
        val p = pestanaActiva
        val actual = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val idxDestino = p.paginaActual + 1
        ejecutarComando(ComandoDocumento.AgregarPagina(idxDestino, actual.copiarProfundo()))
        p.paginaActual = idxDestino
        p.camara.irAPagina(idxDestino, p.layout, viewportAnchoPx, viewportAltoPx)
        sincronizarUi("Página duplicada")
        solicitarRepintado()
    }

    fun eliminarPaginaActual() {
        val p = pestanaActiva
        if (p.documento.cantidadPaginas <= 1) return
        val idx = p.paginaActual
        val pagElim = p.documento.paginas.getOrNull(idx)?.copiarProfundo() ?: return
        ejecutarComando(ComandoDocumento.EliminarPagina(idx, pagElim))
        p.paginaActual = idx.coerceIn(0, p.documento.cantidadPaginas - 1)
        sincronizarUi("Página eliminada")
    }

    fun cambiarPlantillaPaginaActual(preset: PlantillaFondoPreset) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val colorActual = (pag.fondo as? FondoPagina.Solido)?.colorArgb ?: ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB
        val nuevoFondo = FondoPagina.Solido(colorArgb = colorActual, estilo = preset.estilo, config = preset.config)
        ejecutarComando(
            ComandoDocumento.ActualizarPagina(
                indice = p.paginaActual,
                widthAnterior = pag.width,
                heightAnterior = pag.height,
                fondoAnterior = pag.fondo.copiarProfundo(),
                widthNuevo = pag.width,
                heightNuevo = pag.height,
                fondoNuevo = nuevoFondo,
            ),
        )
    }

    fun cambiarColorPapelActual(colorArgb: Int) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val estilo = (pag.fondo as? FondoPagina.Solido)?.estilo ?: EstiloFondoSolido.GRAPH
        val cfg = (pag.fondo as? FondoPagina.Solido)?.config
        ejecutarComando(
            ComandoDocumento.ActualizarPagina(
                indice = p.paginaActual,
                widthAnterior = pag.width,
                heightAnterior = pag.height,
                fondoAnterior = pag.fondo.copiarProfundo(),
                widthNuevo = pag.width,
                heightNuevo = pag.height,
                fondoNuevo = FondoPagina.Solido(colorArgb, estilo, cfg),
            ),
        )
    }

    fun cambiarTamanoPaginaActual(preset: TamanoHojaPreset, orientacion: OrientacionPagina) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val dims = preset.dimensiones(orientacion)
        ejecutarComando(
            ComandoDocumento.ActualizarPagina(
                indice = p.paginaActual,
                widthAnterior = pag.width,
                heightAnterior = pag.height,
                fondoAnterior = pag.fondo.copiarProfundo(),
                widthNuevo = dims.anchoPt,
                heightNuevo = dims.altoPt,
                fondoNuevo = pag.fondo.copiarProfundo(),
            ),
        )
        encajarAnchoActual()
    }

    fun seleccionarCapa(indice: Int) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        p.capaActiva = indice.coerceIn(0, max(0, pag.capas.lastIndex))
        sincronizarUi()
    }

    fun agregarCapa() {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val nuevoIdx = pag.capas.size
        ejecutarComando(ComandoDocumento.AgregarCapa(p.paginaActual, nuevoIdx, "Capa ${nuevoIdx + 1}"))
        p.capaActiva = nuevoIdx
        sincronizarUi()
    }

    fun alternarVisibilidadCapa(indice: Int) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val capa = pag.capas.getOrNull(indice) ?: return
        ejecutarComando(
            ComandoDocumento.ActualizarCapa(
                paginaIndice = p.paginaActual,
                capaIndice = indice,
                nombreAnterior = capa.nombre,
                visibleAnterior = capa.visible,
                nombreNuevo = capa.nombre,
                visibleNuevo = !capa.visible,
            ),
        )
    }

    fun renombrarCapa(indice: Int, nuevoNombre: String) {
        val limpio = nuevoNombre.trim()
        if (limpio.isEmpty()) return
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val capa = pag.capas.getOrNull(indice) ?: return
        if (capa.nombre == limpio) return
        ejecutarComando(
            ComandoDocumento.ActualizarCapa(
                paginaIndice = p.paginaActual,
                capaIndice = indice,
                nombreAnterior = capa.nombre,
                visibleAnterior = capa.visible,
                nombreNuevo = limpio,
                visibleNuevo = capa.visible,
            ),
        )
        sincronizarUi("Capa renombrada")
    }

    fun eliminarCapa(indice: Int) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        if (pag.capas.size <= 1 || indice !in pag.capas.indices) return
        deseleccionarTodo()
        val copia = pag.capas[indice].copiarProfundo()
        ejecutarComando(ComandoDocumento.EliminarCapa(p.paginaActual, indice, copia))
        p.capaActiva = p.capaActiva.coerceIn(0, max(0, pag.capas.lastIndex))
        sincronizarUi("Capa eliminada")
    }

    fun fusionarCapaAbajo(indiceSuperior: Int) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        if (indiceSuperior <= 0 || indiceSuperior !in pag.capas.indices) return
        deseleccionarTodo()
        val superiorCopia = pag.capas[indiceSuperior].copiarProfundo()
        val inferiorAntes = pag.capas[indiceSuperior - 1].elementos.map { it.copiarProfundo() }
        ejecutarComando(
            ComandoDocumento.FusionarCapaAbajo(
                paginaIndice = p.paginaActual,
                capaIndiceSuperior = indiceSuperior,
                capaSuperiorOriginal = superiorCopia,
                elementosInferiorAntes = inferiorAntes,
            ),
        )
        p.capaActiva = (indiceSuperior - 1).coerceIn(0, max(0, pag.capas.lastIndex))
        sincronizarUi("Capa fusionada hacia abajo")
    }

    fun alternarOcultarFondo() {
        ocultarFondo = !ocultarFondo
        _ui.update { it.copy(ocultarFondo = ocultarFondo) }
        cacheTeselas.limpiar()
        solicitarRepintado()
    }

    fun alternarRecolorearPdfNoche() {
        recolorearPdfNoche = !recolorearPdfNoche
        _ui.update { it.copy(recolorearPdfNoche = recolorearPdfNoche) }
        cacheTeselas.limpiar()
        solicitarRepintado()
    }

    // --- Imágenes (Archivo o Portapapeles Ctrl+V) ---

    fun insertarImagenBytes(
        pngBytes: ByteArray,
        anchoImgPx: Int,
        altoImgPx: Int,
        enPuntero: Boolean = false,
    ) {
        val p = pestanaActiva
        val punteroLoc = if (enPuntero) {
            ultimoPunteroSobrePapelPx?.let { (px, py) ->
                val (docX, docY) = p.camara.pantallaADocPt(px, py)
                p.layout.localizarPagina(docX, docY, margenToleranciaPt = 16f)
            }
        } else null
        val pagIdx = punteroLoc?.first ?: p.paginaActual
        val pag = p.documento.paginas.getOrNull(pagIdx) ?: return
        p.paginaActual = pagIdx
        val capaIdx = p.capaActiva.coerceIn(0, max(0, pag.capas.lastIndex))

        val maxW = pag.width * 0.65f
        val maxH = pag.height * 0.55f
        val ratio = min(maxW / max(1, anchoImgPx), maxH / max(1, altoImgPx)).coerceAtMost(1.0f)
        val wPt = max(36f, anchoImgPx * ratio)
        val hPt = max(36f, altoImgPx * ratio)
        val left = if (punteroLoc != null) {
            (punteroLoc.second - wPt * 0.5f).coerceIn(8f, (pag.width - wPt - 8f).coerceAtLeast(8f))
        } else {
            ((pag.width - wPt) * 0.5f).coerceAtLeast(16f)
        }
        val top = if (punteroLoc != null) {
            (punteroLoc.third - hPt * 0.5f).coerceIn(8f, (pag.height - hPt - 8f).coerceAtLeast(8f))
        } else {
            ((pag.height - hPt) * 0.35f).coerceAtLeast(24f)
        }

        val el = ElementoPagina.Imagen(
            left = left,
            top = top,
            right = left + wPt,
            bottom = top + hPt,
            pngBytes = pngBytes,
        )
        ejecutarComando(ComandoDocumento.AgregarElemento(pagIdx, capaIdx, el))
        seleccionarImagen(pagIdx, capaIdx, el)
        sincronizarUi("Imagen insertada — arrastra para mover o redimensionar")
    }

    fun insertarImagenDesdeArchivo(archivo: File) {
        try {
            val img = ImageIO.read(archivo) ?: run {
                sincronizarUi("Formato de imagen no compatible")
                return
            }
            val pngBytes = ByteArrayOutputStream().use { baos ->
                ImageIO.write(img, "png", baos)
                baos.toByteArray()
            }
            insertarImagenBytes(pngBytes, img.width, img.height)
        } catch (t: Throwable) {
            sincronizarUi("Error al insertar imagen: ${t.message}")
        }
    }

    fun pegarImagenDesdePortapapeles(enPuntero: Boolean = false): Boolean {
        return try {
            val cb = Toolkit.getDefaultToolkit().systemClipboard
            if (!cb.isDataFlavorAvailable(DataFlavor.imageFlavor)) {
                sincronizarUi("No hay ninguna imagen en el portapapeles")
                return false
            }
            val awtImg = cb.getData(DataFlavor.imageFlavor) as? Image ?: return false
            val w = awtImg.getWidth(null)
            val h = awtImg.getHeight(null)
            if (w <= 0 || h <= 0) return false
            val bi = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = bi.createGraphics()
            g.drawImage(awtImg, 0, 0, null)
            g.dispose()
            val pngBytes = ByteArrayOutputStream().use { baos ->
                ImageIO.write(bi, "png", baos)
                baos.toByteArray()
            }
            insertarImagenBytes(pngBytes, w, h, enPuntero = enPuntero)
            true
        } catch (t: Throwable) {
            sincronizarUi("Error al pegar imagen: ${t.message}")
            false
        }
    }

    // --- Documentos, Pestañas, Guardar / Abrir `.xopp` v4 (`W3.4`) ---

    fun crearNuevoCuaderno(titulo: String = "Nuevo apunte") {
        val doc = Documento(
            docId = GeneradorIds.generarDocId(),
            titulo = titulo,
            materiaCorta = "General",
            paginas = mutableListOf(
                Pagina.crear(
                    TamanoHojaPreset.A4,
                    OrientacionPagina.VERTICAL,
                    FondoPagina.Solido(
                        colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                        estilo = EstiloFondoSolido.GRAPH,
                        config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
                    ),
                ),
            ),
            creator = "Apuntes-Windows (xopp v4)",
        )
        journal.inicializarConSnapshot(doc)
        val pestana = PestanaDocumentoDesktop(documento = doc)
        pestana.camara.escalaBasePxPorPt = (escalaDpiActual * 96f) / 72f
        pestanasAbiertas.add(pestana)
        indicePestanaActiva = pestanasAbiertas.lastIndex
        cacheTeselas.limpiar()
        encajarAnchoActual()
        sincronizarUi("Nuevo cuaderno creado")
    }

    fun abrirArchivoXopp(archivo: File, materiaDefecto: String? = null) {
        if (!archivo.isFile) return
        // Si ya está abierto en otra pestaña, cambiar a ella
        val yaIdx = pestanasAbiertas.indexOfFirst { it.archivoDestino?.absolutePath.equals(archivo.absolutePath, ignoreCase = true) }
        if (yaIdx >= 0) {
            seleccionarPestana(yaIdx)
            return
        }
        try {
            val docId = GeneradorIds.generarDocId()
            val doc = CodecXopp.leerArchivo(
                archivo = archivo,
                docId = docId,
                materiaCorta = materiaDefecto?.takeIf { it.isNotBlank() } ?: "General",
            )
            if (!materiaDefecto.isNullOrBlank() &&
                (doc.materiaCorta.isBlank() || doc.materiaCorta.equals("General", ignoreCase = true))
            ) {
                doc.materiaCorta = materiaDefecto
            }
            val shaBase = try {
                VigilanteDrive.sha256Archivo(archivo)
            } catch (_: Throwable) {
                null
            }
            val bgPdf = RenderizadorPdfDesktop.resolverPdfBase(doc, archivoXoppReferencia = archivo)
            if (bgPdf != null) {
                val rutas = journal.rutas(docId)
                rutas.asegurarDirectorio()
                copiarArchivoAtomico(bgPdf, rutas.archivoBgPdf)
            }
            val pestana = PestanaDocumentoDesktop(
                documento = doc,
                archivoDestino = archivo,
                archivoBgPdf = bgPdf,
                carpetaSugeridaGuardar = archivo.parentFile,
                sha256Base = shaBase,
            )
            pestana.camara.escalaBasePxPorPt = (escalaDpiActual * 96f) / 72f
            pestanasAbiertas.add(pestana)
            indicePestanaActiva = pestanasAbiertas.lastIndex
            cacheTeselas.limpiar()
            encajarAnchoActual()
            val sufijoPdf = if (bgPdf != null) " · PDF adjunto" else ""
            sincronizarUi("Abierto ${archivo.name} (${doc.cantidadPaginas} pág., ${doc.totalTrazos()} trazos$sufijoPdf)")
        } catch (t: Throwable) {
            sincronizarUi("No se pudo abrir ${archivo.name}: ${t.message}")
        }
    }

    /**
     * Importa un archivo PDF existente para anotarlo sobre fondo vectorial (`doc.xopp.bg.pdf`),
     * 100% compatible con Xournal++ 1.3.8 y Android (`W4.1`).
     */
    fun importarPdfParaAnotar(
        archivoPdf: File,
        materiaCorta: String = "General",
        marcarEditado: Boolean = true,
    ): PestanaDocumentoDesktop? {
        if (!archivoPdf.isFile || archivoPdf.length() == 0L) {
            sincronizarUi("Archivo PDF inválido o vacío")
            return null
        }
        // Si ya tenemos una pestaña abierta para este mismo PDF sin destino distinto, reutilizarla
        val yaIdx = pestanasAbiertas.indexOfFirst { tab ->
            tab.archivoDestino == null &&
                tab.carpetaSugeridaGuardar != null &&
                tab.documento.titulo.equals(archivoPdf.nameWithoutExtension.trim(), ignoreCase = true) &&
                mismoArchivo(tab.carpetaSugeridaGuardar!!, archivoPdf.parentFile ?: File("."))
        }
        if (yaIdx >= 0) {
            seleccionarPestana(yaIdx)
            return pestanaActiva
        }
        return try {
            val resumen = RenderizadorPdfDesktop.inspeccionarPdf(archivoPdf)
            val docId = GeneradorIds.generarDocId()
            val rutas = journal.rutas(docId)
            rutas.asegurarDirectorio()

            copiarArchivoAtomico(archivoPdf, rutas.archivoBgPdf)

            val paginas = resumen.paginas.mapTo(ArrayList(resumen.totalPaginas)) { info ->
                Pagina(
                    width = info.widthPt,
                    height = info.heightPt,
                    fondo = FondoPagina.Pdf(
                        domain = DominioRecurso.ATTACH.valorXopp,
                        filename = CodecXopp.FILENAME_PDF_ATTACH,
                        pageNo = info.pageNo,
                    ),
                )
            }
            val titulo = archivoPdf.nameWithoutExtension
                .removeSuffix(".xopp.bg")
                .removeSuffix(".bg")
                .removeSuffix(".xopp")
                .trim()
                .ifBlank { "PDF anotado" }
            val doc = Documento(
                docId = docId,
                titulo = titulo,
                materiaCorta = materiaCorta,
                paginas = paginas,
                pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
                creator = "Apuntes-Windows (xopp v4)",
            )
            val preview = RenderizadorPreviewDesktop.generarPreviewPng(
                documento = doc,
                archivoBgPdf = rutas.archivoBgPdf,
            )
            if (preview != null) {
                doc.previewPng = preview
                journal.guardarPreviewPng(docId, preview)
            }
            journal.inicializarConSnapshot(doc)
            CodecXopp.escribirArchivo(doc, rutas.archivoXopp)

            deseleccionarImagen()
            val pestana = PestanaDocumentoDesktop(
                documento = doc,
                archivoDestino = null,
                archivoBgPdf = rutas.archivoBgPdf,
                carpetaSugeridaGuardar = archivoPdf.parentFile,
                cambiosSinGuardar = marcarEditado,
            )
            pestana.camara.escalaBasePxPorPt = (escalaDpiActual * 96f) / 72f
            pestanasAbiertas.add(pestana)
            indicePestanaActiva = pestanasAbiertas.lastIndex
            cacheTeselas.limpiar()
            encajarAnchoActual()
            sincronizarUi("PDF abierto: ${archivoPdf.name} (${resumen.totalPaginas} pág.)")
            pestana
        } catch (t: Throwable) {
            sincronizarUi("No se pudo importar PDF: ${t.message}")
            null
        }
    }

    fun guardarCuadernoActual(archivoForzado: File? = null): File? {
        val p = pestanaActiva
        val destino = archivoForzado ?: p.archivoDestino ?: return null
        val destinoXopp = if (destino.name.endsWith(".xopp", ignoreCase = true)) destino else File(destino.parentFile, "${destino.name}.xopp")
        val esMismoDestino = p.archivoDestino != null && mismoArchivo(destinoXopp, p.archivoDestino!!)

        return try {
            val genAntes = escritorJournal.generacionActual(p.documento.docId)
            escritorJournal.vaciarSincrono(p.documento.docId, forzarDisco = true)

            val tienePaginasPdf = p.documento.paginas.any { it.fondo is FondoPagina.Pdf }
            val pdfOrigen = if (tienePaginasPdf) {
                RenderizadorPdfDesktop.resolverPdfBase(p.documento, p.archivoBgPdf, p.archivoDestino)
            } else {
                null
            }
            if (tienePaginasPdf && pdfOrigen != null) {
                p.documento.pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH
                // Normalizar páginas PDF a domain="attach" para portabilidad 100% entre PC, IdeaPad 5, Android y Xournal++
                for (pag in p.documento.paginas) {
                    val f = pag.fondo as? FondoPagina.Pdf ?: continue
                    if (!f.domain.equals(DominioRecurso.ATTACH.valorXopp, ignoreCase = true) ||
                        f.filename != CodecXopp.FILENAME_PDF_ATTACH
                    ) {
                        pag.fondo = f.copy(
                            domain = DominioRecurso.ATTACH.valorXopp,
                            filename = CodecXopp.FILENAME_PDF_ATTACH,
                        )
                    }
                }
                val bgInterno = journal.rutas(p.documento.docId).archivoBgPdf
                if (!mismoArchivo(pdfOrigen, bgInterno)) {
                    journal.rutas(p.documento.docId).asegurarDirectorio()
                    copiarArchivoAtomico(pdfOrigen, bgInterno)
                }
            }

            // Generar <preview> PNG en Skia (con fondo PDF si aplica) antes de serializar .xopp v4
            val preview = RenderizadorPreviewDesktop.generarPreviewPng(
                documento = p.documento,
                archivoBgPdf = pdfOrigen ?: p.archivoBgPdf,
                archivoXoppReferencia = destinoXopp,
            )
            if (preview != null) {
                p.documento.previewPng = preview
                journal.guardarPreviewPng(p.documento.docId, preview)
            }
            p.documento.modificadoUtc = System.currentTimeMillis()

            // Guardado atómico vía staging + fsync + reintento Drive + control optimista SHA-256 (`W4.3`)
            val motorDrive = vigilanteDriveActivo ?: stagingLocal
            val resultado = motorDrive.guardarCuadernoSeguro(
                documento = p.documento,
                destinoXopp = destinoXopp,
                sha256Base = if (esMismoDestino) p.sha256Base else null,
                hayCambiosLocales = p.cambiosSinGuardar,
                archivoBgPdfOrigen = pdfOrigen,
            )

            when (resultado) {
                is ResultadoGuardadoDrive.GuardadoLimpio -> {
                    CodecXopp.escribirArchivo(p.documento, journal.rutas(p.documento.docId).archivoXopp)
                    escritorJournal.confirmarCompilacionHasta(p.documento.docId, genAntes)

                    p.archivoDestino = resultado.archivo
                    p.sha256Base = resultado.nuevoSha256
                    if (resultado.archivoBgPdf != null) {
                        p.archivoBgPdf = resultado.archivoBgPdf
                    }
                    val tituloActual = p.documento.titulo.trim()
                    if (tituloActual.equals("Apunte rápido", ignoreCase = true) ||
                        tituloActual.equals("Nuevo apunte", ignoreCase = true) ||
                        tituloActual.equals("Sin título", ignoreCase = true)
                    ) {
                        p.documento.titulo = resultado.archivo.nameWithoutExtension
                    }
                    p.cambiosSinGuardar = false
                    sincronizarUi("Guardado en ${resultado.archivo.name}")
                    resultado.archivo
                }

                is ResultadoGuardadoDrive.RequiereRecargaRemota -> {
                    recargarPestanaDesdeArchivoRemoto(p, resultado.archivo, resultado.sha256Remoto)
                    resultado.archivo
                }

                is ResultadoGuardadoDrive.GuardadoComoConflicto -> {
                    CodecXopp.escribirArchivo(p.documento, journal.rutas(p.documento.docId).archivoXopp)
                    escritorJournal.confirmarCompilacionHasta(p.documento.docId, genAntes)

                    p.archivoDestino = resultado.archivoConflictoLocal
                    p.sha256Base = resultado.sha256Conflicto
                    if (resultado.archivoBgPdfConflicto != null) {
                        p.archivoBgPdf = resultado.archivoBgPdfConflicto
                    }
                    p.cambiosSinGuardar = false
                    sincronizarUi(resultado.mensaje)
                    resultado.archivoConflictoLocal
                }
            }
        } catch (e: IOException) {
            sincronizarUi("Error al guardar: ${e.message}")
            null
        }
    }

    /**
     * Reacciona a una actualización remota notificada por [VigilanteDrive]:
     * - Si no hay cambios locales sin guardar, recarga limpiamente con aviso «Actualizado desde otro dispositivo».
     * - Si hay cambios locales sin guardar, conserva la edición local intacta y avisa que al guardar se creará copia de conflicto.
     */
    fun manejarCambioRemotoDrive(archivoRemoto: File, sha256Remoto: String): Boolean {
        val tab = pestanasAbiertas.firstOrNull {
            it.archivoDestino != null && mismoArchivo(it.archivoDestino!!, archivoRemoto)
        } ?: return false
        if (sha256Remoto.equals(tab.sha256Base, ignoreCase = true)) return false

        return if (!tab.cambiosSinGuardar) {
            recargarPestanaDesdeArchivoRemoto(tab, archivoRemoto, sha256Remoto)
            true
        } else {
            sincronizarUi("Cambió en otro dispositivo; al guardar se creará copia de conflicto sin sobreescribir")
            false
        }
    }

    private fun recargarPestanaDesdeArchivoRemoto(
        tab: PestanaDocumentoDesktop,
        archivo: File,
        sha256Remoto: String,
    ) {
        try {
            val recargado = CodecXopp.leerArchivo(archivo, docId = tab.documento.docId)
            tab.documento.titulo = recargado.titulo
            tab.documento.materiaCorta = recargado.materiaCorta
            tab.documento.pdfAdjunto = recargado.pdfAdjunto
            tab.documento.previewPng = recargado.previewPng
            tab.documento.modificadoUtc = recargado.modificadoUtc
            tab.documento.paginas.clear()
            tab.documento.paginas.addAll(recargado.paginas)
            tab.archivoBgPdf = RenderizadorPdfDesktop.resolverPdfBase(tab.documento, tab.archivoBgPdf, archivo)
            tab.sha256Base = sha256Remoto
            tab.cambiosSinGuardar = false
            tab.historial.limpiar()
            tab.reconstruirLayout()
            tab.indiceEspacial.reconstruir(tab.documento)
            if (tab === pestanaActiva) {
                deseleccionarImagen()
                cacheTeselas.limpiar()
                solicitarRepintado()
            }
            sincronizarUi("Actualizado desde otro dispositivo")
        } catch (t: Throwable) {
            sincronizarUi("No se pudo recargar versión remota: ${t.message}")
        }
    }

    /**
     * Exporta el cuaderno activo como PDF 100% vectorial mediante Apache PDFBox JVM (`W4.1`):
     * - Si anota un PDF de fondo (`doc.xopp.bg.pdf`), usa `AppendMode.APPEND` preservando 100% el texto seleccionable.
     * - No altera la ruta `.xopp` abierta.
     */
    fun exportarPdfActual(archivoDestino: File): File? {
        val p = pestanaActiva
        val destinoPdf = if (archivoDestino.name.endsWith(".pdf", ignoreCase = true)) {
            archivoDestino
        } else {
            File(archivoDestino.parentFile, "${archivoDestino.name}.pdf")
        }
        return try {
            ExportadorPdfDesktop.exportarDocumento(
                documento = p.documento,
                salidaPdf = destinoPdf,
                archivoBgPdf = p.archivoBgPdf,
                archivoXoppReferencia = p.archivoDestino,
            )
            sincronizarUi("PDF vectorial exportado en ${destinoPdf.name}")
            destinoPdf
        } catch (e: IOException) {
            sincronizarUi("Error al exportar PDF: ${e.message}")
            null
        }
    }

    /**
     * Guarda snapshot interno y sincroniza de forma segura (SHA-256 anti-conflicto) cualquier
     * pestaña vinculada a Drive con cambios pendientes al cerrar la ventana sin perder trazos.
     */
    fun guardarEstadoAlCerrar() {
        controladorAudio.close()
        val motorDrive = vigilanteDriveActivo ?: stagingLocal
        for (p in pestanasAbiertas) {
            try {
                escritorJournal.vaciarSincrono(p.documento.docId, forzarDisco = true)
                val rutas = journal.rutas(p.documento.docId)
                val bgPdf = p.archivoBgPdf
                if (bgPdf != null && bgPdf.isFile && !mismoArchivo(bgPdf, rutas.archivoBgPdf)) {
                    rutas.asegurarDirectorio()
                    copiarArchivoAtomico(bgPdf, rutas.archivoBgPdf)
                }
                val preview = RenderizadorPreviewDesktop.generarPreviewPng(
                    documento = p.documento,
                    archivoBgPdf = p.archivoBgPdf,
                    archivoXoppReferencia = p.archivoDestino,
                )
                if (preview != null) {
                    p.documento.previewPng = preview
                    journal.guardarPreviewPng(p.documento.docId, preview)
                }
                val destinoDrive = p.archivoDestino
                if (destinoDrive != null && p.cambiosSinGuardar) {
                    val tienePdf = p.documento.paginas.any { it.fondo is FondoPagina.Pdf }
                    val pdfOrigen = if (tienePdf) {
                        RenderizadorPdfDesktop.resolverPdfBase(p.documento, p.archivoBgPdf, destinoDrive)
                    } else null
                    motorDrive.guardarCuadernoSeguro(
                        documento = p.documento,
                        destinoXopp = destinoDrive,
                        sha256Base = p.sha256Base,
                        hayCambiosLocales = true,
                        archivoBgPdfOrigen = pdfOrigen,
                    )
                    p.cambiosSinGuardar = false
                }
                CodecXopp.escribirArchivo(p.documento, rutas.archivoXopp)
                val gen = escritorJournal.generacionActual(p.documento.docId)
                escritorJournal.confirmarCompilacionHasta(p.documento.docId, gen)
            } catch (_: Throwable) {
            }
        }
        escritorJournal.close()
        cacheTeselas.liberar()
        RenderizadorPdfDesktop.liberarTodo()
    }

    fun renombrarCuadernoActual(nuevoTitulo: String) {
        val limpio = nuevoTitulo.trim()
        if (limpio.isEmpty()) return
        val p = pestanaActiva
        p.documento.titulo = limpio
        p.cambiosSinGuardar = true
        escritorJournal.encolar(
            p.documento.docId,
            OperacionJournal.ActualizarMetadatos(limpio, p.documento.materiaCorta, p.documento.pdfAdjunto),
        )
        sincronizarUi()
    }

    fun seleccionarPestana(indice: Int) {
        if (indice !in pestanasAbiertas.indices || indice == indicePestanaActiva) return
        deseleccionarTodo()
        cancelarSplineActivo()
        cancelarEdicionTexto()
        indicePestanaActiva = indice
        pestanaActiva.camara.escalaBasePxPorPt = (escalaDpiActual * 96f) / 72f
        pestanaActiva.camara.margenSuperiorReposoPx = calcularMargenSuperiorReposoPx()
        cacheTeselas.limpiar()
        if (!pestanaActiva.camaraInicializada || (pestanaActiva.camara.offsetXPx == 0f && pestanaActiva.camara.offsetYPx == 0f)) {
            encajarAnchoActual()
        } else {
            pestanaActiva.camara.acotarScroll(pestanaActiva.layout, viewportAnchoPx, viewportAltoPx)
        }
        sincronizarUi()
        solicitarRepintado()
    }

    fun alternarUltimaPestana() {
        if (pestanasAbiertas.size <= 1) return
        val siguiente = (indicePestanaActiva + 1) % pestanasAbiertas.size
        seleccionarPestana(siguiente)
    }

    fun cerrarPestana(indice: Int) {
        if (pestanasAbiertas.size <= 1 || indice !in pestanasAbiertas.indices) return
        val cerrada = pestanasAbiertas.removeAt(indice)
        escritorJournal.cerrarSesion(cerrada.documento.docId)
        indicePestanaActiva = indicePestanaActiva.coerceIn(0, pestanasAbiertas.lastIndex)
        cacheTeselas.limpiar()
        sincronizarUi()
        solicitarRepintado()
    }

    /**
     * Cierra cualquier pestaña abierta que corresponda a archivos recién eliminados desde
     * Biblioteca o Drive, evitando botones fantasma en la cabecera.
     *
     * @return `true` si sigue quedando al menos una pestaña real vinculada a archivo/edición,
     *         o `false` si todas las pestañas abiertas fueron eliminadas.
     */
    fun cerrarPestanasDeArchivosEliminados(archivos: Set<File>, docIds: Set<String>): Boolean {
        if (archivos.isEmpty() && docIds.isEmpty()) return pestanasAbiertas.any { it.archivoDestino != null }
        val rutasNorm = archivos.map { f ->
            try {
                f.canonicalPath.lowercase(java.util.Locale.ROOT)
            } catch (_: Throwable) {
                f.absolutePath.lowercase(java.util.Locale.ROOT)
            }
        }.toSet()
        val idsNorm = docIds.map { it.trim().lowercase(java.util.Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()

        val eliminadas = ArrayList<PestanaDocumentoDesktop>()
        val iter = pestanasAbiertas.iterator()
        while (iter.hasNext()) {
            val tab = iter.next()
            val rutaTab = tab.archivoDestino?.let { f ->
                try {
                    f.canonicalPath.lowercase(java.util.Locale.ROOT)
                } catch (_: Throwable) {
                    f.absolutePath.lowercase(java.util.Locale.ROOT)
                }
            }
            val idTab = tab.documento.docId.trim().lowercase(java.util.Locale.ROOT)
            if ((rutaTab != null && rutaTab in rutasNorm) || (idTab.isNotEmpty() && idTab in idsNorm)) {
                eliminadas.add(tab)
                iter.remove()
            }
        }
        if (eliminadas.isEmpty()) {
            return pestanasAbiertas.any { it.archivoDestino != null || it.cambiosSinGuardar }
        }
        for (tab in eliminadas) {
            escritorJournal.cerrarSesion(tab.documento.docId)
            journal.eliminarCuaderno(tab.documento.docId)
        }
        if (pestanasAbiertas.isEmpty()) {
            val nuevoDoc = crearDocumentoInicial()
            journal.inicializarConSnapshot(nuevoDoc)
            pestanasAbiertas.add(PestanaDocumentoDesktop(documento = nuevoDoc))
            indicePestanaActiva = 0
            cacheTeselas.limpiar()
            sincronizarUi()
            solicitarRepintado()
            return false
        }
        indicePestanaActiva = indicePestanaActiva.coerceIn(0, pestanasAbiertas.lastIndex)
        cacheTeselas.limpiar()
        sincronizarUi()
        solicitarRepintado()
        return pestanasAbiertas.any { it.archivoDestino != null || it.cambiosSinGuardar }
    }

    private fun calcularMargenSuperiorReposoPx(): Float {
        val margenDp = if (_ui.value.barraFijada) {
            CamaraLienzoDesktop.MARGEN_SUPERIOR_FIJADA_DP
        } else {
            CamaraLienzoDesktop.MARGEN_SUPERIOR_DESFIJADA_DP
        }
        return margenDp * escalaDpiActual
    }

    private fun sincronizarMargenSuperiorCamaras(ajustarOffsetSiEnTope: Boolean) {
        val nuevoMargen = calcularMargenSuperiorReposoPx()
        for (tab in pestanasAbiertas) {
            val anterior = tab.camara.margenSuperiorReposoPx
            tab.camara.margenSuperiorReposoPx = nuevoMargen
            if (ajustarOffsetSiEnTope && tab.camaraInicializada) {
                val topPrimeraPx = (tab.layout.marcos.firstOrNull()?.topPt ?: 0f) * tab.camara.pxPorPt
                val maxAnterior = anterior - topPrimeraPx
                if (tab.camara.offsetYPx >= maxAnterior - 12f * escalaDpiActual) {
                    tab.camara.offsetYPx += (nuevoMargen - anterior)
                }
                tab.camara.acotarScroll(tab.layout, viewportAnchoPx, viewportAltoPx)
            }
        }
    }

    fun encajarAnchoActual() {
        val p = pestanaActiva
        p.camara.escalaBasePxPorPt = (escalaDpiActual * 96f) / 72f
        val margenH = (if (modoTablet2en1) 24f else 64f) * escalaDpiActual
        val margenTop = calcularMargenSuperiorReposoPx()
        p.camara.margenSuperiorReposoPx = margenTop
        p.camara.encajarAncho(p.layout, viewportAnchoPx, margenH, margenTop)
        p.camaraInicializada = true
        _ui.update { it.copy(zoomPorcentaje = (p.camara.zoom * 100f).roundToInt()) }
        solicitarRepintado()
    }

    fun ajustarZoomRelativo(factor: Float) {
        alZoomEnFoco(factor, viewportAnchoPx * 0.5f, viewportAltoPx * 0.5f)
    }

    private fun actualizarPaginaVisibleActual() {
        val p = pestanaActiva
        val (_, centroDocY) = p.camara.pantallaADocPt(viewportAnchoPx * 0.5f, viewportAltoPx * 0.45f)
        val pag = p.layout.paginaCentral(centroDocY)
        if (pag != p.paginaActual) {
            p.paginaActual = pag
            sincronizarUi()
        }
    }

    private fun sincronizarUi(mensaje: String? = null) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual)
        val capasUi = pag?.capas?.mapIndexed { i, c -> (c.nombre ?: "Capa ${i + 1}") to c.visible }
            ?: listOf("Capa 1" to true)
        val resumenes = pestanasAbiertas.map { tab ->
            ResumenPestanaUi(
                docId = tab.documento.docId,
                titulo = tab.documento.titulo,
                materiaCorta = tab.documento.materiaCorta,
                paginaActual = tab.paginaActual,
                totalPaginas = tab.documento.cantidadPaginas,
                cambiosSinGuardar = tab.cambiosSinGuardar,
                rutaArchivo = tab.archivoDestino?.absolutePath,
                previewPng = tab.documento.previewPng,
                esPdf = tab.documento.paginas.any { pag -> pag.fondo is FondoPagina.Pdf },
            )
        }
        val fondoSol = pag?.fondo as? FondoPagina.Solido
        val esDocPdf = p.documento.paginas.any { it.fondo is FondoPagina.Pdf }
        val (marcadores, clips) = extraerAudiosDePestana(p)
        marcadoresAudioActivos = marcadores
        _ui.update {
            it.copy(
                tituloActivo = p.documento.titulo,
                materiaActiva = p.documento.materiaCorta,
                rutaArchivoActivo = p.archivoDestino?.absolutePath,
                esDocumentoPdfActivo = esDocPdf,
                paginaActual = p.paginaActual,
                totalPaginas = p.documento.cantidadPaginas,
                zoomPorcentaje = (p.camara.zoom * 100f).roundToInt(),
                puedeDeshacer = p.historial.puedeDeshacer,
                puedeRehacer = p.historial.puedeRehacer,
                cambiosSinGuardar = p.cambiosSinGuardar,
                mensajeEstado = mensaje ?: it.mensajeEstado,
                capaActiva = p.capaActiva,
                capasPaginaActual = capasUi,
                pestanas = resumenes,
                docIdActivo = p.documento.docId,
                plantillaEstiloActual = fondoSol?.estilo ?: EstiloFondoSolido.PLAIN,
                plantillaConfigActual = fondoSol?.config,
                colorPapelActualArgb = fondoSol?.colorArgb ?: ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                umbralPuntaQuietaMs = gestorEntrada.umbralPuntaQuietaMs,
                audio = it.audio.copy(
                    clips = clips,
                    mostrarListaClips = if (clips.isEmpty()) false else it.audio.mostrarListaClips,
                ),
            )
        }
    }

    // --- Audio sincronizado en Windows (`F5.A10` / `F5.A11`, compatible 1:1 con Android y Xournal++ 1.3.8) ---

    private fun carpetaAudiosDePestana(p: PestanaDocumentoDesktop): File? {
        p.archivoDestino?.parentFile?.takeIf { it.isDirectory }?.let { return it }
        return journal.rutas(p.documento.docId).directorio.takeIf { it.isDirectory }
    }

    private fun resolverArchivoAudioDePestana(p: PestanaDocumentoDesktop, nombreArchivo: String): File? {
        val carpeta = carpetaAudiosDePestana(p)
        return UtilAudioXopp.resolverArchivoAudioEnCarpeta(carpeta, nombreArchivo)
            ?: UtilAudioXopp.buscarArchivoAudioEnArbol(vigilanteDriveActivo?.raizClases, nombreArchivo)
    }

    /** Refresca en vivo la disponibilidad en disco de clips `.m4a` al llegar desde Drive o el archivador (`F5.A11`). */
    fun refrescarAudiosActivos() {
        val p = pestanasAbiertas.getOrNull(indicePestanaActiva) ?: return
        val (marcadores, clips) = extraerAudiosDePestana(p)
        if (marcadores != marcadoresAudioActivos || clips != _ui.value.audio.clips) {
            marcadoresAudioActivos = marcadores
            _ui.update { st ->
                st.copy(
                    audio = st.audio.copy(
                        clips = clips,
                        mostrarListaClips = if (clips.isEmpty()) false else st.audio.mostrarListaClips,
                    ),
                )
            }
            solicitarRepintado()
        }
    }

    private fun extraerAudiosDePestana(
        p: PestanaDocumentoDesktop,
    ): Pair<List<MarcadorAudioEnHojaDesktop>, List<ClipAudioDesktopUi>> {
        val marcadoresCrudos = UtilAudioXopp.extraerMarcadoresDeDocumento(p.documento)
        val archivosEnDoc = UtilAudioXopp.archivosAudioReferenciados(p.documento)
        if (marcadoresCrudos.isEmpty() && archivosEnDoc.isEmpty()) {
            return emptyList<MarcadorAudioEnHojaDesktop>() to emptyList()
        }

        val indicePorArchivo = LinkedHashMap<String, Int>()
        archivosEnDoc.forEachIndexed { idx, nombre -> indicePorArchivo[nombre] = idx + 1 }
        marcadoresCrudos.forEach { m ->
            if (m.archivo !in indicePorArchivo) {
                indicePorArchivo[m.archivo] = indicePorArchivo.size + 1
            }
        }

        val disponibilidadPorArchivo = HashMap<String, Boolean>()
        for (nombre in indicePorArchivo.keys) {
            disponibilidadPorArchivo[nombre] = resolverArchivoAudioDePestana(p, nombre) != null
        }

        val paginaPorArchivo = HashMap<String, Int>()
        val marcadoresUi = marcadoresCrudos.map { m ->
            paginaPorArchivo.putIfAbsent(m.archivo, m.paginaIndice)
            val num = indicePorArchivo[m.archivo] ?: 1
            val disponible = disponibilidadPorArchivo[m.archivo] ?: false
            val baseNombre = UtilAudioXopp.etiquetaLegibleArchivo(m.archivo, num)
            val etiq = if (m.tsMs > 0L) "$baseNombre · ${UtilAudioXopp.formatearTiempoMs(m.tsMs)}" else baseNombre
            MarcadorAudioEnHojaDesktop(
                paginaIndice = m.paginaIndice,
                capaIndice = m.capaIndice,
                elementoId = m.elementoId,
                xPt = m.xPt,
                yPt = m.yPt,
                archivo = m.archivo,
                tsMs = m.tsMs,
                etiqueta = etiq,
                disponibleEnDisco = disponible,
            )
        }

        val clipsUi = indicePorArchivo.entries.map { (archivo, num) ->
            ClipAudioDesktopUi(
                archivo = archivo,
                etiqueta = UtilAudioXopp.etiquetaLegibleArchivo(archivo, num),
                paginaIndice = paginaPorArchivo[archivo],
                disponibleEnDisco = disponibilidadPorArchivo[archivo] ?: false,
            )
        }
        return marcadoresUi to clipsUi
    }

    /** Busca si `(xPx, yPx)` golpea una ficha de audio visible sobre el lienzo GPU. */
    fun buscarMarcadorAudioEnPantalla(xPx: Float, yPx: Float): MarcadorAudioEnHojaDesktop? {
        val marcadores = marcadoresAudioActivos
        if (marcadores.isEmpty()) return null
        val p = pestanaActiva
        val dens = escalaDpiActual.coerceIn(0.75f, 4f)
        val altoPillPx = 42f * dens
        val anchoMinPx = 128f * dens
        val padHitPx = 8f * dens
        for (i in marcadores.indices.reversed()) {
            val m = marcadores[i]
            val marco = p.layout.marcos.getOrNull(m.paginaIndice) ?: continue
            val (axBase, ayBase) = p.camara.docPtAPantalla(marco.leftPt + m.xPt, marco.topPt + m.yPt)
            val etiq = m.etiqueta.ifBlank { "Audio" }
            val anchoEstPx = max(anchoMinPx, (54f + etiq.length * 8.4f) * dens)
            val left = axBase - 6f * dens
            val top = ayBase - altoPillPx * 0.5f
            if (xPx in (left - padHitPx)..(left + anchoEstPx + padHitPx) &&
                yPx in (top - padHitPx)..(top + altoPillPx + padHitPx)
            ) {
                return m
            }
        }
        return null
    }

    fun intentarTocarMarcadorAudio(xPx: Float, yPx: Float): Boolean {
        val m = buscarMarcadorAudioEnPantalla(xPx, yPx) ?: return false
        reproducirOPausarAudio(m.archivo, m.tsMs)
        return true
    }

    /**
     * Navega desde el Índice de Audios a la página y ubicación exacta donde está anclado [nombreArchivo]
     * y activa un parpadeo luminoso sutil sobre esa ficha para verla y darle Play desde la hoja (`F5.A12`).
     */
    fun irAMarcadorAudio(nombreArchivo: String): Boolean {
        refrescarAudiosActivos()
        cerrarPopovers()
        val m = marcadoresAudioActivos.firstOrNull { it.archivo.equals(nombreArchivo, ignoreCase = true) }
        if (m == null) {
            return reproducirOPausarAudio(nombreArchivo)
        }
        val p = pestanaActiva
        val marco = p.layout.marcos.getOrNull(m.paginaIndice)
        if (marco != null) {
            p.paginaActual = m.paginaIndice
            val pxPorPt = p.camara.pxPorPt
            val docXPt = marco.leftPt + m.xPt + 48f
            val docYPt = marco.topPt + m.yPt
            p.camara.offsetYPx = viewportAltoPx * 0.45f - docYPt * pxPorPt
            val docAnchoPx = p.layout.anchoMaxPt * pxPorPt
            if (docAnchoPx > viewportAnchoPx) {
                p.camara.offsetXPx = viewportAnchoPx * 0.5f - docXPt * pxPorPt
            } else {
                p.camara.centrarHorizontal(p.layout, viewportAnchoPx)
            }
            p.camara.acotarScroll(p.layout, viewportAnchoPx, viewportAltoPx)
            actualizarPaginaVisibleActual()
        }
        resalteAudioArchivo = m.archivo
        resalteAudioElementoId = m.elementoId
        resalteAudioInicioMs = ahoraMonotonicoMs()
        sincronizarUi()
        solicitarRepintado()
        return true
    }

    fun reproducirOPausarAudio(nombreArchivo: String, tsMs: Long = 0L): Boolean {
        refrescarAudiosActivos()
        if (resalteAudioArchivo.equals(nombreArchivo, ignoreCase = true)) {
            resalteAudioArchivo = null
            resalteAudioElementoId = null
        }
        val actual = controladorAudio.estado()
        if (actual.archivo.equals(nombreArchivo, ignoreCase = true) && tsMs == 0L) {
            return pausarOReanudarAudio()
        }
        val carpeta = carpetaAudiosDePestana(pestanaActiva)
        val ok = controladorAudio.reproducirDesde(
            carpetaXopp = carpeta,
            nombreArchivo = nombreArchivo,
            tsMs = tsMs,
            carpetaRespaldoArbol = vigilanteDriveActivo?.raizClases,
        )
        if (ok) {
            _ui.update { st ->
                st.copy(
                    mensajeEstado = null,
                    audio = st.audio.copy(
                        archivoReproduciendo = nombreArchivo,
                        reproduciendo = true,
                        posicionMs = tsMs,
                        mostrarListaClips = false,
                    ),
                )
            }
            solicitarRepintado()
        } else {
            sincronizarUi("Audio aún sincronizando en Drive ($nombreArchivo)")
        }
        return ok
    }

    fun pausarOReanudarAudio(): Boolean {
        val ok = controladorAudio.pausarOReanudar()
        if (ok) solicitarRepintado()
        return ok
    }

    fun detenerAudio() {
        controladorAudio.detener()
        _ui.update { st ->
            st.copy(
                audio = st.audio.copy(
                    archivoReproduciendo = null,
                    reproduciendo = false,
                    posicionMs = 0L,
                    duracionMs = 0L,
                ),
            )
        }
        solicitarRepintado()
    }

    fun alternarListaClipsAudio() {
        sincronizarUi()
        _ui.update { st ->
            st.copy(audio = st.audio.copy(mostrarListaClips = !st.audio.mostrarListaClips))
        }
    }

    fun cerrarListaClipsAudio() {
        if (_ui.value.audio.mostrarListaClips) {
            _ui.update { st -> st.copy(audio = st.audio.copy(mostrarListaClips = false)) }
        }
    }

    private fun actualizarEstadoReproduccionAudio(stAudio: EstadoReproduccionAudioDesktop) {
        _ui.update { st ->
            st.copy(
                mensajeEstado = stAudio.ultimoError?.let { "Audio: $it" } ?: st.mensajeEstado,
                audio = st.audio.copy(
                    archivoReproduciendo = stAudio.archivo,
                    reproduciendo = stAudio.reproduciendo,
                    posicionMs = stAudio.posicionMs,
                    duracionMs = stAudio.duracionMs,
                ),
            )
        }
        solicitarRepintado()
    }

    private fun intentarRecuperarUltimoCuaderno(): PestanaDocumentoDesktop? {
        val raiz = File(directorioDatosApp, "cuadernos")
        if (!raiz.isDirectory) return null
        val masReciente = raiz.listFiles()
            ?.filter { it.isDirectory && (File(it, "journal.bin").isFile || File(it, "doc.xopp").isFile) }
            ?.maxByOrNull { dir ->
                max(File(dir, "journal.bin").lastModified(), File(dir, "doc.xopp").lastModified())
            } ?: return null

        val docId = masReciente.name
        val archivoXopp = File(masReciente, "doc.xopp")
        val base = if (archivoXopp.isFile) {
            try {
                CodecXopp.leerArchivo(archivoXopp, docId = docId)
            } catch (_: Throwable) {
                null
            }
        } else null

        val rec = try {
            journal.recuperar(docId, base)
        } catch (_: Throwable) {
            null
        }
        val doc = rec?.documento ?: base ?: return null
        if (rec != null && rec.registrosAplicados > 0) {
            escritorJournal.marcarRecuperadoDesdeJournal(docId)
        }
        val bgPdfInterno = journal.rutas(docId).archivoBgPdf.takeIf { it.isFile && it.length() > 0L }
        return PestanaDocumentoDesktop(
            documento = doc,
            archivoBgPdf = bgPdfInterno,
            cambiosSinGuardar = (rec?.registrosAplicados ?: 0) > 0,
        )
    }

    private fun mismoArchivo(a: File, b: File): Boolean = try {
        a.canonicalFile == b.canonicalFile
    } catch (_: Throwable) {
        a.absolutePath.equals(b.absolutePath, ignoreCase = true)
    }

    @Throws(IOException::class)
    private fun copiarArchivoAtomico(origen: File, destino: File) {
        if (mismoArchivo(origen, destino)) return
        destino.parentFile?.mkdirs()
        val tmp = File(destino.parentFile ?: File("."), "${destino.name}.tmp")
        try {
            origen.copyTo(tmp, overwrite = true)
            RenderizadorPdfDesktop.cerrarArchivo(destino)
            try {
                Files.move(
                    tmp.toPath(),
                    destino.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Throwable) {
                Files.move(tmp.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (t: Throwable) {
            tmp.delete()
            if (t is IOException) throw t
            throw IOException("No se pudo copiar ${origen.name}: ${t.message}", t)
        }
    }

    private fun crearDocumentoInicial(): Documento = Documento(
        docId = GeneradorIds.generarDocId(),
        titulo = "Apunte rápido",
        materiaCorta = "calc",
        paginas = mutableListOf(
            Pagina.crear(
                TamanoHojaPreset.A4,
                OrientacionPagina.VERTICAL,
                FondoPagina.Solido(
                    colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                    estilo = EstiloFondoSolido.GRAPH,
                    config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
                ),
            ),
        ),
        creator = "Apuntes-Windows (xopp v4)",
    )

    private data class Quintuple<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    companion object {
        const val DURACION_LASER_MS = 550L

        fun directorioDatosPorDefecto(): File {
            val localAppData = System.getenv("LOCALAPPDATA")
            return if (!localAppData.isNullOrBlank()) {
                File(localAppData, "Apuntes")
            } else {
                File(System.getProperty("user.home"), ".apuntes-windows")
            }
        }

        /** Paleta clásica 11 colores compatible 1:1 con Xournal++ / Android. */
        val PALETA_BOLIGRAFO_11: List<Int> = listOf(
            0xFF1D1F24.toInt(), // Carbón
            0xFF007AFF.toInt(), // Azul Apple
            0xFFD9383A.toInt(), // Rojo
            0xFF2A8C55.toInt(), // Verde
            0xFF7D63D9.toInt(), // Violeta
            0xFFE07A38.toInt(), // Naranja
            0xFF00A8C6.toInt(), // Cian
            0xFFC8567D.toInt(), // Magenta
            0xFF7B5E42.toInt(), // Café
            0xFF73767C.toInt(), // Gris
            0xFF3333CC.toInt(), // Azul Xournal
        )

        val PALETA_RESALTADOR_6: List<Int> = listOf(
            0x7FF6D365, // Amarillo cálido
            0x7F7CE0A3, // Verde menta
            0x7F74C0FC, // Azul cielo
            0x7FFFA8C5, // Rosa suave
            0x7FFFB074, // Durazno
            0x7FC8A8FF, // Lavanda
        )
    }
}
