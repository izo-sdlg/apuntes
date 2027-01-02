package com.conexion.apuntes.ui.editor

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.conexion.apuntes.Drive
import com.conexion.apuntes.Envio
import com.conexion.apuntes.datos.EstadoSync
import com.conexion.apuntes.datos.GestorMaterias
import com.conexion.apuntes.datos.RegistroCuaderno
import com.conexion.apuntes.datos.RepositorioApuntes
import com.conexion.apuntes.datos.ResultadoCompilacionCuaderno
import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.EfectoComando
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EscritorJournalDebounced
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.ExportadorPdf
import com.conexion.apuntes.documento.ExtractorTextoPdf
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.OperacionJournal
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.RenderizadorLatex
import com.conexion.apuntes.motor.AccionBotonLapiz
import com.conexion.apuntes.motor.AccionOrdenZ
import com.conexion.apuntes.motor.ConfiguracionTrazoActivo
import com.conexion.apuntes.motor.ControladorAudioAndroid
import com.conexion.apuntes.motor.RelojAudioSincronizado
import com.conexion.apuntes.motor.CurvaPresion
import com.conexion.apuntes.motor.DURACION_LASER_MS
import com.conexion.apuntes.motor.EstadoEspacioVerticalVivo
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.motor.ItemSeleccionado
import com.conexion.apuntes.motor.LoteBorradoFinalizado
import com.conexion.apuntes.motor.ModoForma
import com.conexion.apuntes.motor.ModoSeleccion
import com.conexion.apuntes.motor.MotorEspacioVertical
import com.conexion.apuntes.motor.MotorFormas
import com.conexion.apuntes.motor.MotorSeleccion
import com.conexion.apuntes.motor.NivelEstabilizador
import com.conexion.apuntes.motor.PerfilHonorChoicePencil
import com.conexion.apuntes.motor.ResultadoAutoForma
import com.conexion.apuntes.motor.SeleccionActiva
import com.conexion.apuntes.motor.TipoFormaReconocida
import com.conexion.apuntes.ui.sync.TransferenciaViewModel
import com.conexion.apuntes.ui.tema.ColoresMaterias
import com.conexion.apuntes.ui.tema.ColoresPapelCalmo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class HerramientaEditor {
    NINGUNA,
    PEN,
    HIGHLIGHTER,
    ERASER,
    LASSO,
    SHAPES,
    TEXTO,
    VSPACE,
    INSERT,
    LASER,
    PLAY_AUDIO,
}

enum class PopoverEditor {
    NINGUNO,
    TABS,
    LAYERS,
    AUDIOS,
    SYNC,
    PEN,
    HIGHLIGHTER,
    ERASER,
    LASSO,
    RULES,
    SHAPES,
    INSERT,
}

enum class ModoBorrador(val etiqueta: String) {
    DELETE_STROKE("Trazo"),
    STANDARD("Segmento"),
    WHITEOUT("Corrector"),
}

enum class InstrumentoActivo(val etiqueta: String) {
    NINGUNO(""),
    REGLA("Regla"),
    ESCUADRA("Escuadra"),
    COMPAS("Compás"),
}

enum class ModoPosicionBarra {
    COLAPSADA,
    FLOTANTE_EN_PUNTA,
    INFERIOR_CENTRADA,
    FIJA_ARRIBA,
}

enum class EstadoIndicadorSync {
    AL_DIA,
    SINCRONIZANDO,
    PENDIENTE,
}

enum class PaletaBoligrafo(val etiqueta: String) {
    XOURNAL("Xournal"),
    XOURNALPP("Xournal++"),
    LIBRE("Libre"),
}

data class PestanaDocumentoUi(
    val docId: String,
    val titulo: String,
    val materiaCorta: String,
    val color: Color,
    val paginaActual: Int,
    val paginas: Int,
    val formatoCorto: String,
    val tipoPapel: String,
    val rutaPreview: String,
    val modificadoMs: Long = 0L,
)

data class CapaEditorUi(
    val indice: Int,
    val nombre: String,
    val visible: Boolean,
    val esActiva: Boolean,
    val elementos: Int,
)

/** Estado observable de grabación y reproducción de audio sincronizado (`F5.3` / `F5.A4`). */
data class EstadoAudioEditorUi(
    val grabando: Boolean = false,
    val grabacionPausada: Boolean = false,
    val archivoGrabando: String? = null,
    val tiempoGrabacionMs: Long = 0L,
    val reproduciendo: Boolean = false,
    val archivoReproduciendo: String? = null,
    val posicionReproduccionMs: Long = 0L,
    val duracionReproduccionMs: Long = 0L,
    val clips: List<ClipAudioCuadernoUi> = emptyList(),
    val mostrarListaClips: Boolean = false,
)

data class EstadoEditorUi(
    val docActivoId: String = "",
    val documento: Documento? = null,
    val archivoXopp: File? = null,
    val versionDocumentoCargado: Long = 0L,
    val pestanasAbiertas: List<PestanaDocumentoUi> = emptyList(),
    val documentosParaAbrir: List<PestanaDocumentoUi> = emptyList(),
    val mostrarListaAbrirOtro: Boolean = false,
    val paginaActual: Int = 1,
    val totalPaginas: Int = 1,
    val zoomActual: Float = 1f,
    // Herramientas y popovers
    val herramientaActiva: HerramientaEditor = HerramientaEditor.PEN,
    val popoverAbierto: PopoverEditor = PopoverEditor.NINGUNO,
    val grosorBoligrafoPt: Float = ConstantesXopp.GROSOR_FINO_PT,
    val estiloLineaBoligrafo: EstiloLinea = EstiloLinea.PLAIN,
    val presionHabilitada: Boolean = true,
    val rellenoAlpha: Int? = null,
    val paletaBoligrafoActiva: PaletaBoligrafo = PaletaBoligrafo.XOURNAL,
    val grosorResaltadorPt: Float = 12.00f,
    val opacidadResaltador: Int = 118,
    val colorResaltadorRgb: Int = 0xFFE16B,
    val rellenoResaltadorAlpha: Int? = null,
    val modoBorrador: ModoBorrador = ModoBorrador.DELETE_STROKE,
    val grosorBorradorPt: Float = 19.84f,
    val modoSeleccion: ModoSeleccionUi = ModoSeleccionUi.LAZO,
    val seleccionMulticapa: Boolean = false,
    val instrumentoActivo: InstrumentoActivo = InstrumentoActivo.NINGUNO,
    val imanCuadricula: Boolean = false,
    val imanAngulos: Boolean = true,
    val formaActiva: ModoForma = ModoForma.EJES_XY,
    val rellenoFormaActivo: Boolean = false,
    val nodosSplinePendientes: Int = 0,
    val nivelEstabilizador: NivelEstabilizador = NivelEstabilizador.OFF,
    // Selección avanzada, texto `<text>`, texto PDF y espacio vertical (`F4.3`–`F4.6`)
    val seleccionActiva: SeleccionActiva? = null,
    val tienePortapapelesVectorial: Boolean = false,
    val edicionTexto: EstadoEdicionTexto? = null,
    val seleccionTextoPdf: SeleccionTextoPdfActiva? = null,
    val soloCapaActivaVSpace: Boolean = false,
    // Fase 5: LaTeX offline `<teximage>`, puntero láser, modo presentación y audio sincronizado (`F5.1`–`F5.3`)
    val edicionLatex: EstadoEdicionLatex? = null,
    val modoLaser: ModoLaser = ModoLaser.PLUMA,
    val modoPresentacion: Boolean = false,
    val audio: EstadoAudioEditorUi = EstadoAudioEditorUi(),
    // Capas avanzadas y páginas (`F4.5` / `F4.6`)
    val ocultarFondo: Boolean = false,
    val recolorearPdfNoche: Boolean = true,
    val modoDisposicionPaginas: ModoDisposicionPaginas = ModoDisposicionPaginas.UNA_COLUMNA,
    val mostrarPanelPaginas: Boolean = false,
    // Color activo (índice en los 4 rápidos o color libre ARGB)
    val indiceColorRapido: Int = 0,
    val colorPersonalizadoArgb: Int? = null,
    // Barra flotante / Pin / Halo
    val barraFijada: Boolean = false,
    val modoPosicionBarra: ModoPosicionBarra = ModoPosicionBarra.COLAPSADA,
    val barraInvocacionXPx: Float = 0f,
    val barraInvocacionYPx: Float = 0f,
    val haloPuntaQuieta: EstadoHaloPuntaQuieta = EstadoHaloPuntaQuieta.OCULTO,
    // Capas
    val capasPagina: List<CapaEditorUi> = emptyList(),
    val capaActivaIndice: Int = 0,
    val descripcionFondoPagina: String = "graph",
    // Undo / Redo
    val puedeDeshacer: Boolean = false,
    val puedeRehacer: Boolean = false,
    // Sync
    val estadoSync: EstadoIndicadorSync = EstadoIndicadorSync.AL_DIA,
    val etiquetaEstadoSync: String = "Al día",
    val cambiosLocalesSinSync: Boolean = false,
    val resumenPcPrincipal: String = "PC principal · Sin configurar",
    val resumenPcSecundaria: String? = null,
    val resumenDrive: String = "Google Drive · Sin conectar",
    // Preferencias de entrada y páginas
    val umbralPuntaQuietaMs: Long = 460L,
    val touchDrawing: Boolean = false,
    val autoAgregarPaginaFinal: Boolean = true,
    val curvaPresionActiva: CurvaPresion = PerfilHonorChoicePencil.curvaPorDefectoDispositivoActual(),
    val accionBotonLapiz: AccionBotonLapiz = AccionBotonLapiz.ALTERNAR_BORRADOR,
    // Hoja de gestión y configuración de página (`F3.6`)
    val mostrarHojaPagina: Boolean = false,
    // Imagen actualmente seleccionada para mover / redimensionar (`F3.6`)
    val imagenSeleccionadaId: Long? = null,
    // Aviso discreto transitorio
    val avisoTransitorio: String? = null,
) {
    val barraVisible: Boolean
        get() = barraFijada || modoPosicionBarra != ModoPosicionBarra.COLAPSADA

    val pestanaActiva: PestanaDocumentoUi?
        get() = pestanasAbiertas.firstOrNull { it.docId == docActivoId } ?: pestanasAbiertas.firstOrNull()

    fun colorActivo(colores: ColoresPapelCalmo): Color {
        if (herramientaActiva == HerramientaEditor.HIGHLIGHTER) {
            return Color(0xFF000000.toInt() or (colorResaltadorRgb and 0x00FFFFFF))
        }
        val custom = colorPersonalizadoArgb
        if (custom != null) return Color(custom)
        return colores.coloresRapidos.getOrElse(indiceColorRapido) { colores.coloresRapidos.first() }
    }

    /** Color real de fondo de la página actual para el borrador modo `whiteout` (corrector). */
    fun colorPapelParaWhiteout(): Int {
        val pag = documento?.paginas?.getOrNull((paginaActual - 1).coerceAtLeast(0))
        return when (val f = pag?.fondo) {
            is FondoPagina.Solido -> f.colorArgb
            else -> ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB
        }
    }

    fun aConfiguracionTrazo(colores: ColoresPapelCalmo): ConfiguracionTrazoActivo {
        val colorVisual = colorActivo(colores)
        return when (herramientaActiva) {
            HerramientaEditor.HIGHLIGHTER -> ConfiguracionTrazoActivo(
                tool = HerramientaTrazo.HIGHLIGHTER,
                colorArgb = (opacidadResaltador.coerceIn(30, 220) shl 24) or (colorResaltadorRgb and 0x00FFFFFF),
                anchoBasePt = grosorResaltadorPt,
                estiloLinea = EstiloLinea.PLAIN,
                rellenoAlpha = rellenoResaltadorAlpha,
                curvaPresion = CurvaPresion.SIN_PRESION,
                capaActiva = capaActivaIndice,
            )

            HerramientaEditor.ERASER -> ConfiguracionTrazoActivo(
                tool = HerramientaTrazo.ERASER,
                colorArgb = colorPapelParaWhiteout(),
                anchoBasePt = grosorBorradorPt,
                estiloLinea = EstiloLinea.PLAIN,
                curvaPresion = CurvaPresion.SIN_PRESION,
                capaActiva = capaActivaIndice,
            )

            else -> {
                // En Noche Mate, la tinta primaria #0 se guarda como negro real en .xopp (recolor visual en pantalla)
                val colorGuardar = if (colorPersonalizadoArgb == null && indiceColorRapido == 0) {
                    if (colores.esOscuro) ConstantesXopp.COLOR_TINTA_NEGRA_ARGB else colorVisual.toArgb()
                } else {
                    colorVisual.toArgb()
                }
                ConfiguracionTrazoActivo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = colorGuardar,
                    anchoBasePt = grosorBoligrafoPt,
                    estiloLinea = estiloLineaBoligrafo,
                    rellenoAlpha = rellenoAlpha,
                    curvaPresion = if (presionHabilitada) curvaPresionActiva else CurvaPresion.SIN_PRESION,
                    capaActiva = capaActivaIndice,
                    nivelEstabilizador = NivelEstabilizador.OFF,
                )
            }
        }
    }
}

/**
 * ViewModel central del Editor «Papel Calmo» (`F3.4` + `F3.5`):
 * - Multipestañas con miniaturas reales e historial `HistorialComandos` (150 pasos) independiente por documento.
 * - Bolígrafo (`xournal.gpl`, `xournalpp.gpl`, selector libre, 5 grosores, 4 estilos, presión y relleno).
 * - Resaltador (5 grosores, opacidad, colores clásicos, `Multiply` / Noche Mate).
 * - Borrador 3 modos (`deleteStroke`, `standard` splitting, `whiteout`) con Undo/Redo atómico.
 */
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Context get() = getApplication<Application>().applicationContext
    val repositorio = RepositorioApuntes(app)
    val escritorJournal = EscritorJournalDebounced(repositorio.journal)
    val controladorAudio = ControladorAudioAndroid(app)
    private var jobTickerAudio: Job? = null

    private val _ui = MutableStateFlow(EstadoEditorUi())
    val ui: StateFlow<EstadoEditorUi> = _ui.asStateFlow()

    private val _overlays = MutableStateFlow(OverlaysAvanzadosLienzo())
    val overlays: StateFlow<OverlaysAvanzadosLienzo> = _overlays.asStateFlow()

    // --- Estado interno interactivo de Fase 4 (Formas, Selección, Espacio Vertical, Texto PDF) ---
    private val portapapelesVectorial = ArrayList<ElementoPagina>()
    private var ultimoPuntoSobrePapelPt: Triple<Int, Float, Float>? = null

    private var formaArrastrePaginaIdx = -1
    private var formaInicioXPt = 0f
    private var formaInicioYPt = 0f
    private var splinePaginaIdx = -1
    private val nodosSplineActivos = ArrayList<Pair<Float, Float>>()

    private var gestoSelPaginaIdx = -1
    private var gestoSelPts = ArrayList<Float>()
    private var gestoSelInicioXPt = 0f
    private var gestoSelInicioYPt = 0f
    private var selZonaArrastre = ZonaManijaSeleccion.NINGUNA
    private var selInicioXPt = 0f
    private var selInicioYPt = 0f
    private var selAnguloInicioRad = 0.0
    private var selCajaInicialPt: RectanguloPt? = null
    private var selCajaActualVivaPt: RectanguloPt? = null
    private var selAntesPorCapa: Map<Int, List<ElementoPagina>>? = null
    private var selElementosBasePorId: Map<Long, ElementoPagina>? = null
    private var selElementosBaseEnOrden: List<ElementoPagina>? = null
    private var selUltimosTransformadosPorId: Map<Long, ElementoPagina>? = null
    private var selHuboCambioArrastre = false
    private var puntoAnclaAudioPt: Triple<Int, Float, Float>? = null

    private var vspacePaginaIdx = -1
    private var vspaceYCortePt = 0f
    private var vspaceInicioYPt = 0f

    private var ultimoLayoutPaginas: ((paginaIdx: Int) -> com.conexion.apuntes.motor.MarcoPaginaPt?)? = null
    var onConsultarDocPtDesdePantalla: ((sx: Float, sy: Float) -> Triple<Int, Float, Float>?)? = null
    var onConsultarEscalaPxPorPt: (() -> Float)? = null
    var onConsultarPaginaPtDesdePantalla: ((sx: Float, sy: Float) -> com.conexion.apuntes.motor.PosicionEnPagina?)? = null
    var onConsultarIndicePagina: ((paginaIdx: Int) -> com.conexion.apuntes.motor.IndiceEspacialPagina?)? = null
    var onCambiarDisposicionLienzo: ((ModoDisposicionPaginas) -> Unit)? = null
    var onIrAPaginaLienzo: ((Int) -> Unit)? = null
    var onCopiarTextoSistema: ((String) -> Unit)? = null

    private val historialesPorDoc = HashMap<String, HistorialComandos>()
    private val paginaCompiladaPorDoc = HashMap<String, Int>()
    private val compilacionesActivas = ConcurrentHashMap<String, Future<*>>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val compiladorExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Apuntes-CompiladorDoc").apply { isDaemon = true }
    }
    private var jobCompactacionLarga: Job? = null
    private var versionCarga = 0L
    private var herramientaAntesDeBorrador: HerramientaEditor = HerramientaEditor.PEN

    /** Callbacks hacia el `VistaLienzo` activo para sincronizar deshacer/rehacer, borrador, páginas e imágenes. */
    var onRefrescarRegionLienzo: ((paginaIndice: Int, region: RectanguloPt) -> Unit)? = null
    var onRefrescarPaginaLienzo: ((paginaIndice: Int) -> Unit)? = null
    var onReindexarPaginaLienzo: ((paginaIndice: Int) -> Unit)? = null
    var onReconstruirLayoutLienzo: ((paginaModificada: Int?, irAPagina: Int?) -> Unit)? = null
    var onSeleccionarImagenLienzo: ((paginaIndice: Int, capaIndice: Int, imagenId: Long) -> Unit)? = null
    var onDeseleccionarImagenLienzo: (() -> Unit)? = null
    var onOcultarElementosEnTeselas: ((paginaIndice: Int, ids: Set<Long>, regionInicialPt: RectanguloPt?) -> Unit)? = null
    var onActualizarArrastreSeleccionLienzo: ((ArrastreSeleccionVivo?) -> Unit)? = null
    var onIrAPuntoEnPaginaLienzo: ((paginaIndice: Int, xPt: Float, yPt: Float) -> Unit)? = null

    init {
        controladorAudio.alTerminarReproduccion = {
            mainHandler.post {
                _ui.update { st ->
                    st.copy(
                        audio = st.audio.copy(
                            reproduciendo = false,
                            posicionReproduccionMs = st.audio.duracionReproduccionMs,
                        ),
                    )
                }
                _overlays.update { it.copy(audioReproduciendoActivo = false) }
            }
        }
        refrescarPreferenciasYSync()
    }

    private fun historialActual(): HistorialComandos? {
        val id = _ui.value.docActivoId
        if (id.isBlank()) return null
        return historialesPorDoc.getOrPut(id) { HistorialComandos() }
    }

    fun refrescarPreferenciasYSync() {
        val prefs = Envio.prefs(app)
        val holdMs = prefs.getInt(TransferenciaViewModel.PREF_PUNTA_QUIETA_MS, 460).toLong()
        val touchDraw = prefs.getBoolean(TransferenciaViewModel.PREF_TOUCH_DRAWING, false)
        val autoAppend = prefs.getBoolean(PREF_AUTO_AGREGAR_PAGINA_FINAL, true)
        val recolorearPdfNoche = prefs.getBoolean(PREF_RECOLOREAR_PDF_NOCHE, true)
        val accionBoton = AccionBotonLapiz.desdeCodigo(
            prefs.getString(TransferenciaViewModel.PREF_ACCION_BOTON_LAPIZ, AccionBotonLapiz.ALTERNAR_BORRADOR.codigo),
        )
        val pc1 = Envio.direccion(app, Envio.PC1)
        val pc2 = Envio.direccion(app, Envio.PC2)
        val driveOk = Drive.autorizado(app)
        val pendientes = Envio.pendientes(app)
        val pendPc1 = Envio.pendientesPorDestino(app, Envio.PC1)
        val pendPc2 = Envio.pendientesPorDestino(app, Envio.PC2)
        val pendDrive = Envio.pendientesPorDestino(app, Envio.DRIVE)
        val hayDestinos = pc1.isNotBlank() || pc2.isNotBlank() || driveOk

        val pc1Txt = when {
            pc1.isBlank() -> "PC principal · Sin configurar"
            pendPc1 > 0 -> "PC principal · En cola ($pendPc1)"
            else -> "PC principal · .xopp + PDF ✓"
        }
        val pc2Txt = when {
            pc2.isBlank() -> null
            pendPc2 > 0 -> "PC secundaria · En cola ($pendPc2)"
            else -> "PC secundaria · .xopp + PDF ✓"
        }
        val driveTxt = when {
            !driveOk -> "Google Drive · Sin conectar"
            pendDrive > 0 -> "Google Drive · En cola ($pendDrive)"
            else -> "Google Drive · PATCH ✓"
        }

        _ui.update { st ->
            val (indSync, etiqSync) = when {
                st.estadoSync == EstadoIndicadorSync.SINCRONIZANDO ->
                    EstadoIndicadorSync.SINCRONIZANDO to "Sincronizando…"
                pendientes > 0 ->
                    EstadoIndicadorSync.PENDIENTE to "En cola"
                hayDestinos && st.cambiosLocalesSinSync ->
                    EstadoIndicadorSync.PENDIENTE to "Sin enviar"
                else ->
                    EstadoIndicadorSync.AL_DIA to "Al día"
            }
            st.copy(
                umbralPuntaQuietaMs = holdMs,
                touchDrawing = touchDraw,
                autoAgregarPaginaFinal = autoAppend,
                recolorearPdfNoche = recolorearPdfNoche,
                accionBotonLapiz = accionBoton,
                resumenPcPrincipal = pc1Txt,
                resumenPcSecundaria = pc2Txt,
                resumenDrive = driveTxt,
                estadoSync = indSync,
                etiquetaEstadoSync = etiqSync,
            )
        }
        _overlays.update { it.copy(recolorearPdfNoche = recolorearPdfNoche) }
    }

    /** Cierra en el Editor cualquier pestaña abierta cuyos cuadernos fueron eliminados (local o Drive). */
    fun cerrarPestanasSiExisten(docIds: Set<String>) {
        if (docIds.isEmpty()) return
        for (id in docIds) {
            escritorJournal.cerrarSesion(id)
            historialesPorDoc.remove(id)
            paginaCompiladaPorDoc.remove(id)
        }
        _ui.update { st ->
            val restantes = st.pestanasAbiertas.filterNot { it.docId in docIds }
            val eraActivo = st.docActivoId in docIds
            st.copy(
                pestanasAbiertas = restantes,
                docActivoId = if (eraActivo) restantes.firstOrNull()?.docId.orEmpty() else st.docActivoId,
                documento = if (eraActivo) null else st.documento,
                archivoXopp = if (eraActivo) null else st.archivoXopp,
            )
        }
    }

    /** Abre un cuaderno (agregándolo a pestañas abiertas si no estaba) y carga `.xopp` + `journal.bin`. */
    fun abrirDocumento(docId: String) {
        if (docId.isBlank()) return

        // Antes de cambiar de pestaña, vaciar journal y compilar el documento anterior en segundo plano
        val actualAntes = _ui.value
        val docAnterior = actualAntes.documento
        if (docAnterior != null && docAnterior.docId != docId) {
            if (controladorAudio.reloj.grabando) detenerGrabacionAudio()
            if (controladorAudio.estadoReproduccion().archivo != null) detenerReproduccionAudio()
            limpiarPuntosLaserExpirados(forzarTodo = true)
            escritorJournal.vaciarSincrono(docAnterior.docId, forzarDisco = false)
            if (
                escritorJournal.requiereCompilacion(docAnterior.docId) ||
                paginaCompiladaPorDoc[docAnterior.docId] != actualAntes.paginaActual
            ) {
                compilarDocumentoEnSegundoPlano(
                    doc = docAnterior,
                    paginaActual = actualAntes.paginaActual,
                    forzar = false,
                )
            }
        }

        refrescarPreferenciasYSync()

        viewModelScope.launch {
            val carga = withContext(Dispatchers.IO) {
                esperarCompilacionSiActiva(docId)
                escritorJournal.vaciarSincrono(docId, forzarDisco = false)

                val locales = repositorio.listarLocales()
                val reg = locales.firstOrNull { it.docId == docId } ?: repositorio.obtenerLocal(docId)
                val rutas = repositorio.journal.rutas(docId)
                val tituloDef = reg?.titulo ?: "Sin título"
                val matDef = reg?.materiaCorta?.ifBlank { "General" } ?: "General"

                val base = if (rutas.archivoXopp.isFile) {
                    try {
                        CodecXopp.leerArchivo(
                            archivo = rutas.archivoXopp,
                            docId = docId,
                            tituloPorDefecto = tituloDef,
                            materiaCorta = matDef,
                        )
                    } catch (_: Exception) {
                        Documento(docId = docId, titulo = tituloDef, materiaCorta = matDef)
                    }
                } else {
                    Documento(docId = docId, titulo = tituloDef, materiaCorta = matDef)
                }
                val resRec = repositorio.journal.recuperar(docId, base, repararEnSitio = true)
                val recuperado = resRec.documento ?: base
                if (resRec.registrosAplicados > 0) {
                    escritorJournal.marcarRecuperadoDesdeJournal(docId)
                }
                val cambiosSinSync = (resRec.registrosAplicados > 0) ||
                    (reg != null && reg.estadoSync != EstadoSync.SINCRONIZADO)
                DatosCargaDoc(
                    documento = recuperado,
                    archivoXopp = rutas.archivoXopp,
                    todosLocales = locales,
                    cambiosSinSync = cambiosSinSync,
                )
            }

            val doc = carga.documento
            val xopp = carga.archivoXopp
            val todosLocales = carga.todosLocales

            versionCarga++
            val actual = _ui.value
            val pestanasActualizadas = actualizarListaPestanas(
                existentes = actual.pestanasAbiertas,
                todosLocales = todosLocales,
                docAbierto = doc,
            )
            val idsAbiertos = pestanasActualizadas.map { it.docId }.toSet()
            val cerrados = todosLocales
                .filter { it.docId !in idsAbiertos }
                .take(4)
                .map { registroAPestana(it) }

            val totalPags = doc.cantidadPaginas.coerceAtLeast(1)
            val pagIni = pestanasActualizadas.firstOrNull { it.docId == docId }
                ?.paginaActual?.coerceIn(1, totalPags) ?: 1
            paginaCompiladaPorDoc[docId] = pagIni

            val hist = historialesPorDoc.getOrPut(docId) { HistorialComandos() }
            // Al recargar desde disco/journal tras cerrar pestaña, limpiar referencias a instancias previas
            if (actual.docActivoId != docId) {
                hist.limpiar()
            }

            val paginaObj = doc.paginas.getOrNull(pagIni - 1)
            val capaActiva = (paginaObj?.capas?.lastIndex ?: 0).coerceAtLeast(0)

            _ui.update {
                it.copy(
                    docActivoId = docId,
                    documento = doc,
                    archivoXopp = xopp,
                    versionDocumentoCargado = versionCarga,
                    pestanasAbiertas = pestanasActualizadas,
                    documentosParaAbrir = cerrados,
                    mostrarListaAbrirOtro = false,
                    popoverAbierto = PopoverEditor.NINGUNO,
                    paginaActual = pagIni,
                    totalPaginas = totalPags,
                    capaActivaIndice = capaActiva,
                    capasPagina = construirCapasUi(paginaObj, capaActiva),
                    descripcionFondoPagina = descripcionFondoDe(paginaObj?.fondo),
                    puedeDeshacer = hist.puedeDeshacer,
                    puedeRehacer = hist.puedeRehacer,
                    cambiosLocalesSinSync = carga.cambiosSinSync,
                )
            }
            refrescarAudiosDelDocumento(doc)
            refrescarPreferenciasYSync()

            // Verificar en segundo plano si Drive tiene una versión más reciente (editada en PC/Laptop)
            // para evitar sobrescribir trazos nuevos al empezar a escribir en la tablet.
            if (!carga.cambiosSinSync && Drive.tieneAccesoLecturaClases(app)) {
                val versionAlAbrir = versionCarga
                viewModelScope.launch(Dispatchers.IO) {
                    val actualizado = try {
                        repositorio.sincronizarCuadernoDesdeDriveSiMasReciente(docId)
                    } catch (_: Throwable) {
                        false
                    }
                    if (!actualizado) return@launch
                    val sigueMismoDocSinEditar = _ui.value.docActivoId == docId &&
                        _ui.value.versionDocumentoCargado == versionAlAbrir &&
                        !escritorJournal.requiereCompilacion(docId) &&
                        (historialesPorDoc[docId]?.cantidadUndo ?: 0) == 0
                    if (!sigueMismoDocSinEditar) return@launch

                    val rutasAct = repositorio.journal.rutas(docId)
                    if (!rutasAct.archivoXopp.isFile) return@launch
                    val docNuevo = try {
                        CodecXopp.leerArchivo(
                            archivo = rutasAct.archivoXopp,
                            docId = docId,
                            tituloPorDefecto = doc.titulo,
                            materiaCorta = doc.materiaCorta,
                        )
                    } catch (_: Throwable) {
                        return@launch
                    }
                    withContext(Dispatchers.Main) {
                        if (_ui.value.docActivoId != docId ||
                            escritorJournal.requiereCompilacion(docId) ||
                            (historialesPorDoc[docId]?.cantidadUndo ?: 0) > 0
                        ) {
                            return@withContext
                        }
                        versionCarga++
                        val totalNuevas = docNuevo.cantidadPaginas.coerceAtLeast(1)
                        val pagActualSegura = _ui.value.paginaActual.coerceIn(1, totalNuevas)
                        val pagObj = docNuevo.paginas.getOrNull(pagActualSegura - 1)
                        val capaSegura = (pagObj?.capas?.lastIndex ?: 0).coerceAtLeast(0)
                        _ui.update { st ->
                            st.copy(
                                documento = docNuevo,
                                archivoXopp = rutasAct.archivoXopp,
                                versionDocumentoCargado = versionCarga,
                                paginaActual = pagActualSegura,
                                totalPaginas = totalNuevas,
                                capaActivaIndice = capaSegura,
                                capasPagina = construirCapasUi(pagObj, capaSegura),
                                descripcionFondoPagina = descripcionFondoDe(pagObj?.fondo),
                                avisoTransitorio = "Actualizado desde Drive",
                            )
                        }
                        refrescarAudiosDelDocumento(docNuevo)
                    }
                }
            }
        }
    }

    private data class DatosCargaDoc(
        val documento: Documento,
        val archivoXopp: File,
        val todosLocales: List<RegistroCuaderno>,
        val cambiosSinSync: Boolean,
    )

    fun alternarDocumentoSiguiente() {
        val tabs = _ui.value.pestanasAbiertas
        if (tabs.size <= 1) return
        val idx = tabs.indexOfFirst { it.docId == _ui.value.docActivoId }.coerceAtLeast(0)
        val siguiente = tabs[(idx + 1) % tabs.size]
        abrirDocumento(siguiente.docId)
    }

    fun cerrarPestana(docId: String) {
        val actual = _ui.value
        if (actual.pestanasAbiertas.size <= 1) return
        val restantes = actual.pestanasAbiertas.filter { it.docId != docId }
        if (restantes.isEmpty()) return

        if (actual.docActivoId == docId && actual.documento != null) {
            escritorJournal.vaciarSincrono(docId, forzarDisco = false)
            if (escritorJournal.requiereCompilacion(docId)) {
                compilarDocumentoEnSegundoPlano(
                    doc = actual.documento,
                    paginaActual = actual.paginaActual,
                    forzar = false,
                )
            } else {
                escritorJournal.cerrarSesion(docId)
            }
        } else {
            escritorJournal.cerrarSesion(docId)
        }

        historialesPorDoc.remove(docId)
        paginaCompiladaPorDoc.remove(docId)

        _ui.update { it.copy(pestanasAbiertas = restantes) }
        if (actual.docActivoId == docId) {
            abrirDocumento(restantes.first().docId)
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                val locales = repositorio.listarLocales()
                val ids = restantes.map { it.docId }.toSet()
                val cerrados = locales.filter { it.docId !in ids }.take(4).map { registroAPestana(it) }
                _ui.update { it.copy(documentosParaAbrir = cerrados) }
            }
        }
    }

    fun alCambiarCamara(paginaUnoBased: Int, totalPaginas: Int, zoom: Float) {
        val actual = _ui.value
        val doc = actual.documento
        val cambioPagina = paginaUnoBased != actual.paginaActual
        val paginaObj = doc?.paginas?.getOrNull(paginaUnoBased - 1)
        val nuevaCapaActiva = if (cambioPagina && paginaObj != null) {
            actual.capaActivaIndice.coerceIn(0, (paginaObj.capas.lastIndex).coerceAtLeast(0))
        } else {
            actual.capaActivaIndice
        }

        _ui.update { st ->
            st.copy(
                paginaActual = paginaUnoBased,
                totalPaginas = totalPaginas,
                zoomActual = zoom,
                capaActivaIndice = nuevaCapaActiva,
                capasPagina = if (cambioPagina) construirCapasUi(paginaObj, nuevaCapaActiva) else st.capasPagina,
                descripcionFondoPagina = if (cambioPagina) descripcionFondoDe(paginaObj?.fondo) else st.descripcionFondoPagina,
                pestanasAbiertas = if (cambioPagina) {
                    st.pestanasAbiertas.map { tab ->
                        if (tab.docId == st.docActivoId) tab.copy(paginaActual = paginaUnoBased, paginas = totalPaginas) else tab
                    }
                } else {
                    st.pestanasAbiertas
                },
            )
        }
    }

    // --- Popovers, Isla, Barra Flotante y Pin ---

    fun alternarPopover(popover: PopoverEditor) {
        _ui.update { st ->
            val nuevo = if (st.popoverAbierto == popover) PopoverEditor.NINGUNO else popover
            st.copy(
                popoverAbierto = nuevo,
                mostrarListaAbrirOtro = if (nuevo == PopoverEditor.TABS) false else st.mostrarListaAbrirOtro,
            )
        }
    }

    fun cerrarPopovers() {
        _ui.update { it.copy(popoverAbierto = PopoverEditor.NINGUNO, mostrarListaAbrirOtro = false) }
    }

    /** Renombra el cuaderno abierto actual directamente desde la Isla del Editor (`F3.A4`). */
    fun renombrarDocumentoActual(nuevoTitulo: String, onRenombrado: () -> Unit = {}) {
        val limpio = nuevoTitulo.trim()
        val st = _ui.value
        val doc = st.documento ?: return
        if (limpio.isEmpty() || limpio == doc.titulo) return

        doc.titulo = limpio
        doc.modificadoUtc = System.currentTimeMillis()
        _ui.update { actual ->
            actual.copy(
                pestanasAbiertas = actual.pestanasAbiertas.map { tab ->
                    if (tab.docId == doc.docId) tab.copy(titulo = limpio) else tab
                },
                cambiosLocalesSinSync = true,
            )
        }

        val docId = doc.docId
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repositorio.renombrarCuaderno(docId, limpio)
            }
            mostrarAvisoTemporal("Título actualizado")
            onRenombrado()
        }
    }

    fun mostrarAbrirOtroEnMenu(mostrar: Boolean) {
        _ui.update { it.copy(mostrarListaAbrirOtro = mostrar) }
    }

    fun alTocarPapelConLapiz() {
        _ui.update { st ->
            st.copy(
                popoverAbierto = PopoverEditor.NINGUNO,
                mostrarListaAbrirOtro = false,
                modoPosicionBarra = if (st.barraFijada) ModoPosicionBarra.FIJA_ARRIBA else ModoPosicionBarra.COLAPSADA,
            )
        }
    }

    fun alCambiarHalo(halo: EstadoHaloPuntaQuieta) {
        _ui.update { it.copy(haloPuntaQuieta = halo) }
    }

    fun invocarBarraEnPunto(xPx: Float, yPx: Float) {
        _ui.update { st ->
            if (st.barraFijada) return@update st
            st.copy(
                modoPosicionBarra = ModoPosicionBarra.FLOTANTE_EN_PUNTA,
                barraInvocacionXPx = xPx,
                barraInvocacionYPx = yPx,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
    }

    fun alternarMicroPildoraInferior() {
        _ui.update { st ->
            val siguiente = if (st.modoPosicionBarra == ModoPosicionBarra.INFERIOR_CENTRADA) {
                ModoPosicionBarra.COLAPSADA
            } else {
                ModoPosicionBarra.INFERIOR_CENTRADA
            }
            st.copy(
                barraFijada = false,
                modoPosicionBarra = siguiente,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
    }

    fun alternarPinBarra() {
        _ui.update { st ->
            val fijar = !st.barraFijada
            st.copy(
                barraFijada = fijar,
                modoPosicionBarra = if (fijar) ModoPosicionBarra.FIJA_ARRIBA else ModoPosicionBarra.COLAPSADA,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
    }

    /** Adapta dinámicamente la curva de presión al lápiz físico detectado (Honor Choice Pencil o universal). */
    fun alDetectarDispositivoLapiz(nombreDispositivo: String) {
        val curva = PerfilHonorChoicePencil.curvaParaDispositivo(
            nombreDispositivoStylus = nombreDispositivo,
            fabricante = android.os.Build.MANUFACTURER,
            modelo = android.os.Build.MODEL,
        )
        if (_ui.value.curvaPresionActiva != curva) {
            _ui.update { it.copy(curvaPresionActiva = curva) }
        }
    }

    /** Ejecuta la acción configurada al hacer doble toque / pulsar el botón físico del lápiz (`F3.1`). */
    fun alPulsarBotonFisicoLapiz() {
        val st = _ui.value
        when (st.accionBotonLapiz) {
            AccionBotonLapiz.ALTERNAR_BORRADOR -> {
                if (st.herramientaActiva == HerramientaEditor.ERASER) {
                    val volver = herramientaAntesDeBorrador.takeUnless { it == HerramientaEditor.ERASER }
                        ?: HerramientaEditor.PEN
                    _ui.update {
                        it.copy(
                            herramientaActiva = volver,
                            popoverAbierto = PopoverEditor.NINGUNO,
                        )
                    }
                    val etiqueta = when (volver) {
                        HerramientaEditor.NINGUNA -> "Navegar"
                        HerramientaEditor.PEN -> "Bolígrafo"
                        HerramientaEditor.HIGHLIGHTER -> "Resaltador"
                        HerramientaEditor.LASSO -> "Selección"
                        HerramientaEditor.SHAPES -> "Formas"
                        HerramientaEditor.TEXTO -> "Texto"
                        HerramientaEditor.VSPACE -> "Espacio vertical"
                        HerramientaEditor.INSERT -> "Insertar"
                        HerramientaEditor.LASER -> "Puntero láser"
                        HerramientaEditor.PLAY_AUDIO -> "Reproducir audio"
                        HerramientaEditor.ERASER -> "Bolígrafo"
                    }
                    mostrarAvisoTemporal(etiqueta)
                } else {
                    herramientaAntesDeBorrador = st.herramientaActiva
                    _ui.update {
                        it.copy(
                            herramientaActiva = HerramientaEditor.ERASER,
                            popoverAbierto = PopoverEditor.NINGUNO,
                        )
                    }
                    mostrarAvisoTemporal("Borrador")
                }
            }
            AccionBotonLapiz.INVOCAR_BARRA -> alternarMicroPildoraInferior()
            AccionBotonLapiz.DESHACER -> deshacer()
            AccionBotonLapiz.DESACTIVADO -> Unit
        }
    }

    // --- Selección de herramientas y propiedades (deselección W6.A1) ---

    /**
     * Acción 1:1 del botón **Reglas** en la barra flotante (`F5.A1`):
     * - Si hay una Regla/Escuadra/Compás activa y el popover ya está abierto (2.º toque),
     *   cierra el popover y quita el instrumento directamente sin entrar a pulsar «Quitar».
     * - En cualquier otro caso, alterna la visibilidad del popover de Reglas.
     */
    fun alPulsarBotonReglas() {
        _ui.update { st ->
            val (nuevoInst, nuevoPop) = resolverSiguienteEstadoReglas(st.instrumentoActivo, st.popoverAbierto)
            st.copy(
                instrumentoActivo = nuevoInst,
                popoverAbierto = nuevoPop,
            )
        }
    }

    fun seleccionarHerramienta(herramienta: HerramientaEditor) {
        if (herramienta != HerramientaEditor.ERASER && herramienta != HerramientaEditor.NINGUNA) {
            herramientaAntesDeBorrador = herramienta
        }
        val stActual = _ui.value
        val popoverHerramienta = when (herramienta) {
            HerramientaEditor.NINGUNA -> PopoverEditor.NINGUNO
            HerramientaEditor.PEN -> PopoverEditor.PEN
            HerramientaEditor.HIGHLIGHTER -> PopoverEditor.HIGHLIGHTER
            HerramientaEditor.ERASER -> PopoverEditor.ERASER
            HerramientaEditor.LASSO -> PopoverEditor.LASSO
            HerramientaEditor.SHAPES -> PopoverEditor.SHAPES
            HerramientaEditor.TEXTO -> PopoverEditor.NINGUNO
            HerramientaEditor.INSERT -> PopoverEditor.INSERT
            HerramientaEditor.VSPACE -> PopoverEditor.NINGUNO
            HerramientaEditor.LASER -> PopoverEditor.NINGUNO
            HerramientaEditor.PLAY_AUDIO -> PopoverEditor.NINGUNO
        }

        if (herramienta == HerramientaEditor.LASSO && stActual.herramientaActiva != HerramientaEditor.LASSO) {
            deseleccionarTextoPdf()
        }
        if (herramienta != HerramientaEditor.SHAPES) {
            cancelarSplineActivo()
        }
        if (herramienta != HerramientaEditor.LASSO && stActual.seleccionActiva != null && herramienta != HerramientaEditor.NINGUNA) {
            deseleccionarSeleccionActiva()
        }

        // Regla W6.A1 / F5.A1 (1:1 Windows):
        // - Herramientas sin popover (TEXTO, VSPACE, LASER, PLAY_AUDIO): 2.º toque deselecciona -> NINGUNA.
        // - Herramientas con popover (PEN, HIGHLIGHTER, ERASER, LASSO, SHAPES): 2.º toque abre popover;
        //   siguiente toque con popover abierto deselecciona -> NINGUNA.
        if (herramienta == HerramientaEditor.NINGUNA) {
            cancelarEdicionTexto()
            deseleccionarSeleccionActiva()
            _ui.update { it.copy(herramientaActiva = HerramientaEditor.NINGUNA, popoverAbierto = PopoverEditor.NINGUNO) }
            return
        }
        if (herramienta == HerramientaEditor.INSERT) {
            val esHerramientaInsertar = stActual.herramientaActiva in setOf(
                HerramientaEditor.TEXTO,
                HerramientaEditor.LASER,
                HerramientaEditor.PLAY_AUDIO,
            )
            if (esHerramientaInsertar && stActual.popoverAbierto == PopoverEditor.INSERT) {
                cancelarEdicionTexto()
                _ui.update { it.copy(herramientaActiva = HerramientaEditor.NINGUNA, popoverAbierto = PopoverEditor.NINGUNO) }
                return
            }
            alternarPopover(PopoverEditor.INSERT)
            return
        }
        if (stActual.herramientaActiva == herramienta) {
            if (popoverHerramienta == PopoverEditor.NINGUNO || stActual.popoverAbierto == popoverHerramienta) {
                cancelarEdicionTexto()
                _ui.update { it.copy(herramientaActiva = HerramientaEditor.NINGUNA, popoverAbierto = PopoverEditor.NINGUNO) }
            } else {
                _ui.update { it.copy(popoverAbierto = popoverHerramienta) }
            }
            return
        }
        _ui.update {
            it.copy(
                herramientaActiva = herramienta,
                popoverAbierto = if (herramienta == HerramientaEditor.SHAPES) popoverHerramienta else PopoverEditor.NINGUNO,
            )
        }
    }

    fun seleccionarColorRapido(indice: Int, colores: ColoresPapelCalmo? = null) {
        val idxSeguro = indice.coerceIn(0, 3)
        val sel = _ui.value.seleccionActiva
        val edTxt = _ui.value.edicionTexto
        if (sel != null && !sel.estaVacia && colores != null) {
            val c = colores.coloresRapidos.getOrElse(idxSeguro) { colores.coloresRapidos.first() }
            val argb = if (idxSeguro == 0 && colores.esOscuro) ConstantesXopp.COLOR_TINTA_NEGRA_ARGB else c.toArgb()
            recolorearSeleccionActiva(argb)
            _ui.update { it.copy(indiceColorRapido = idxSeguro, colorPersonalizadoArgb = null) }
            return
        }
        if (edTxt != null && colores != null) {
            val c = colores.coloresRapidos.getOrElse(idxSeguro) { colores.coloresRapidos.first() }
            val argb = if (idxSeguro == 0 && colores.esOscuro) ConstantesXopp.COLOR_TINTA_NEGRA_ARGB else c.toArgb()
            _ui.update { it.copy(indiceColorRapido = idxSeguro, colorPersonalizadoArgb = null, edicionTexto = edTxt.copy(colorArgb = argb)) }
            return
        }
        _ui.update { st ->
            st.copy(
                indiceColorRapido = idxSeguro,
                colorPersonalizadoArgb = null,
                herramientaActiva = if (st.herramientaActiva == HerramientaEditor.ERASER) {
                    HerramientaEditor.PEN
                } else {
                    st.herramientaActiva
                },
            )
        }
    }

    fun seleccionarColorLibre(argb: Int) {
        val sel = _ui.value.seleccionActiva
        val edTxt = _ui.value.edicionTexto
        if (sel != null && !sel.estaVacia) {
            recolorearSeleccionActiva(argb)
            _ui.update { it.copy(colorPersonalizadoArgb = argb) }
            return
        }
        if (edTxt != null) {
            _ui.update { it.copy(colorPersonalizadoArgb = argb, edicionTexto = edTxt.copy(colorArgb = argb)) }
            return
        }
        _ui.update { st ->
            st.copy(
                colorPersonalizadoArgb = argb,
                herramientaActiva = if (st.herramientaActiva == HerramientaEditor.ERASER) {
                    HerramientaEditor.PEN
                } else {
                    st.herramientaActiva
                },
            )
        }
    }

    fun establecerNivelEstabilizador(@Suppress("UNUSED_PARAMETER") nivel: NivelEstabilizador) {
        // F5.A2: estabilizador retirado del popover; se mantiene siempre en OFF
        if (_ui.value.nivelEstabilizador != NivelEstabilizador.OFF) {
            _ui.update { it.copy(nivelEstabilizador = NivelEstabilizador.OFF) }
        }
    }

    fun seleccionarPaletaBoligrafo(paleta: PaletaBoligrafo) {
        _ui.update { it.copy(paletaBoligrafoActiva = paleta) }
    }

    fun establecerGrosorBoligrafo(grosorPt: Float) {
        _ui.update {
            it.copy(
                grosorBoligrafoPt = grosorPt,
                herramientaActiva = HerramientaEditor.PEN,
            )
        }
    }

    fun establecerEstiloLinea(estilo: EstiloLinea) {
        _ui.update { it.copy(estiloLineaBoligrafo = estilo) }
    }

    fun alternarPresion() {
        _ui.update { it.copy(presionHabilitada = !it.presionHabilitada) }
    }

    fun alternarRelleno() {
        _ui.update { st ->
            st.copy(rellenoAlpha = if (st.rellenoAlpha == null) 96 else null)
        }
    }

    fun establecerRellenoAlpha(alpha: Int?) {
        _ui.update { it.copy(rellenoAlpha = alpha?.coerceIn(16, 255)) }
    }

    fun establecerGrosorResaltador(grosorPt: Float) {
        _ui.update { it.copy(grosorResaltadorPt = grosorPt, herramientaActiva = HerramientaEditor.HIGHLIGHTER) }
    }

    fun establecerOpacidadResaltador(alpha: Int) {
        _ui.update { it.copy(opacidadResaltador = alpha.coerceIn(40, 200)) }
    }

    fun seleccionarColorResaltador(rgb: Int) {
        _ui.update {
            it.copy(
                colorResaltadorRgb = rgb and 0x00FFFFFF,
                herramientaActiva = HerramientaEditor.HIGHLIGHTER,
            )
        }
    }

    fun alternarRellenoResaltador() {
        _ui.update { st ->
            st.copy(rellenoResaltadorAlpha = if (st.rellenoResaltadorAlpha == null) 90 else null)
        }
    }

    fun seleccionarModoBorrador(modo: ModoBorrador) {
        _ui.update {
            it.copy(
                modoBorrador = modo,
                herramientaActiva = HerramientaEditor.ERASER,
            )
        }
    }

    fun establecerGrosorBorrador(grosorPt: Float) {
        _ui.update {
            it.copy(
                grosorBorradorPt = grosorPt,
                herramientaActiva = HerramientaEditor.ERASER,
            )
        }
    }

    fun seleccionarModoSeleccion(modo: ModoSeleccionUi) {
        if (modo != ModoSeleccionUi.TEXTO_PDF) deseleccionarTextoPdf()
        _ui.update {
            it.copy(
                modoSeleccion = modo,
                herramientaActiva = HerramientaEditor.LASSO,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
    }

    fun alternarSeleccionMulticapa() {
        _ui.update { it.copy(seleccionMulticapa = !it.seleccionMulticapa) }
    }

    fun alternarSoloCapaActivaVSpace() {
        _ui.update { it.copy(soloCapaActivaVSpace = !it.soloCapaActivaVSpace) }
    }

    fun seleccionarInstrumento(inst: InstrumentoActivo) {
        _ui.update { st ->
            val siguiente = if (st.instrumentoActivo == inst) InstrumentoActivo.NINGUNO else inst
            st.copy(
                instrumentoActivo = siguiente,
                popoverAbierto = PopoverEditor.NINGUNO,
                modoPosicionBarra = if (siguiente != InstrumentoActivo.NINGUNO && !st.barraFijada) {
                    ModoPosicionBarra.COLAPSADA
                } else {
                    st.modoPosicionBarra
                },
            )
        }
    }

    /** Sincroniza el cierre directo de Regla / Escuadra / Compás al tocar su manija `×` sobre el lienzo. */
    fun alQuitarInstrumentoDesdeLienzo() {
        if (_ui.value.instrumentoActivo != InstrumentoActivo.NINGUNO) {
            _ui.update { it.copy(instrumentoActivo = InstrumentoActivo.NINGUNO) }
        }
    }

    fun alternarImanCuadricula() {
        _ui.update { it.copy(imanCuadricula = !it.imanCuadricula) }
    }

    fun alternarImanAngulos() {
        _ui.update { it.copy(imanAngulos = !it.imanAngulos) }
    }

    fun seleccionarForma(forma: ModoForma) {
        if (forma != ModoForma.SPLINE) cancelarSplineActivo()
        deseleccionarSeleccionActiva()
        deseleccionarImagen()
        _ui.update {
            it.copy(
                formaActiva = forma,
                herramientaActiva = HerramientaEditor.SHAPES,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
    }

    fun alternarRellenoForma() {
        _ui.update { it.copy(rellenoFormaActivo = !it.rellenoFormaActivo) }
    }

    fun notificarAccionInsertar(etiqueta: String) {
        cerrarPopovers()
        when (etiqueta) {
            "Fórmula LaTeX (Σ)" -> iniciarFormulaLatexEnPaginaActual()
            "Puntero láser" -> activarPunteroLaser()
            "Modo presentación" -> alternarModoPresentacion(true)
            "Audio sincronizado" -> activarModoPlayAudio()
            else -> mostrarAvisoTemporal(etiqueta)
        }
    }

    // --- Fórmula LaTeX offline `<teximage>` (`F5.1`, 100% compatible con Xournal++ 1.3.8) ---

    fun iniciarFormulaLatexEnPaginaActual() {
        val st = _ui.value
        val doc = st.documento ?: return
        val pagIdx = (st.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pag = doc.paginas[pagIdx]
        if (pag.capas.isEmpty()) pag.asegurarCapaActiva()
        val capaIdx = st.capaActivaIndice.coerceIn(0, pag.capas.lastIndex)
        val ptr = ultimoPuntoSobrePapelPt
        val xPt = if (ptr != null && ptr.first == pagIdx) ptr.second.coerceIn(24f, pag.width - 140f) else pag.width * 0.22f
        val yPt = if (ptr != null && ptr.first == pagIdx) ptr.third.coerceIn(24f, pag.height - 80f) else pag.height * 0.28f
        cerrarPopovers()
        deseleccionarSeleccionActiva()
        _ui.update {
            it.copy(
                edicionLatex = EstadoEdicionLatex(
                    paginaIndice = pagIdx,
                    capaIndice = capaIdx,
                    xPt = xPt,
                    yPt = yPt,
                    latex = "",
                    tamanoBasePt = 16f,
                ),
            )
        }
    }

    fun editarLatexDeSeleccionActiva(): Boolean {
        val sel = _ui.value.seleccionActiva ?: return false
        if (sel.items.size != 1) return false
        val item = sel.items[0]
        val doc = _ui.value.documento ?: return false
        val el = doc.paginas.getOrNull(sel.paginaIndice)?.capas?.getOrNull(item.capaIndice)
            ?.elementos?.firstOrNull { it.id == item.elementoId } as? ElementoPagina.TexImage ?: return false
        deseleccionarSeleccionActiva()
        _ui.update {
            it.copy(
                edicionLatex = EstadoEdicionLatex(
                    paginaIndice = sel.paginaIndice,
                    capaIndice = item.capaIndice,
                    xPt = el.left,
                    yPt = el.top,
                    latex = el.latexText,
                    tamanoBasePt = 16f,
                    elementoOriginalId = el.id,
                    rectOriginalPt = el.boundingBox(),
                ),
            )
        }
        return true
    }

    fun actualizarBorradorLatex(transformar: (EstadoEdicionLatex) -> EstadoEdicionLatex) {
        _ui.update { st ->
            val actual = st.edicionLatex ?: return@update st
            st.copy(edicionLatex = transformar(actual))
        }
    }

    fun cancelarEdicionLatex() {
        _ui.update { it.copy(edicionLatex = null) }
    }

    fun confirmarEdicionLatex() {
        val ed = _ui.value.edicionLatex ?: return
        val doc = _ui.value.documento ?: run {
            _ui.update { it.copy(edicionLatex = null) }
            return
        }
        val hist = historialActual() ?: run {
            _ui.update { it.copy(edicionLatex = null) }
            return
        }
        val latex = ed.latex.trim()
        if (latex.isEmpty()) {
            _ui.update { it.copy(edicionLatex = null) }
            return
        }
        val pagina = doc.paginas.getOrNull(ed.paginaIndice) ?: run {
            _ui.update { it.copy(edicionLatex = null) }
            return
        }
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = ed.capaIndice.coerceIn(0, pagina.capas.lastIndex)

        val render = RenderizadorLatex.renderizar(
            latex = latex,
            tamanoPt = ed.tamanoBasePt,
            colorTintaArgb = RenderizadorLatex.COLOR_TINTA_XOPP_ARGB,
        )
        try {
            val w = render.anchoPt.coerceIn(12f, (pagina.width - 24f).coerceAtLeast(12f))
            val h = render.altoPt.coerceIn(12f, (pagina.height - 24f).coerceAtLeast(12f))
            val left = ed.xPt.coerceIn(12f, (pagina.width - w - 12f).coerceAtLeast(12f))
            val top = ed.yPt.coerceIn(12f, (pagina.height - h - 12f).coerceAtLeast(12f))
            val origId = ed.elementoOriginalId
            val orig = if (origId != null) {
                pagina.capas.getOrNull(capaIdx)?.elementos?.firstOrNull { it.id == origId } as? ElementoPagina.TexImage
            } else {
                null
            }
            val cmd = if (orig != null) {
                val nuevo = ElementoPagina.TexImage(
                    left = left,
                    top = top,
                    right = left + w,
                    bottom = top + h,
                    latexText = latex,
                    previewBytes = render.pngBytes,
                    id = orig.id,
                )
                ComandoDocumento.ReemplazarElemento(ed.paginaIndice, capaIdx, orig, nuevo)
            } else {
                val nuevo = ElementoPagina.TexImage(
                    left = left,
                    top = top,
                    right = left + w,
                    bottom = top + h,
                    latexText = latex,
                    previewBytes = render.pngBytes,
                )
                ComandoDocumento.AgregarElemento(ed.paginaIndice, capaIdx, nuevo)
            }
            val efecto = hist.ejecutar(doc, cmd)
            _ui.update { it.copy(edicionLatex = null) }
            aplicarEfectoPostComando(doc, efecto, hist)
            mostrarAvisoTemporal(if (orig != null) "Fórmula actualizada" else "Fórmula LaTeX añadida")
        } finally {
            render.bitmap.recycle()
        }
    }

    // --- Puntero láser efímero y Modo Presentación (`F5.2`) ---

    fun activarPunteroLaser(modo: ModoLaser = _ui.value.modoLaser) {
        cerrarPopovers()
        deseleccionarSeleccionActiva()
        cancelarSplineActivo()
        _ui.update {
            it.copy(
                herramientaActiva = HerramientaEditor.LASER,
                modoLaser = modo,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
        mostrarAvisoTemporal("Puntero láser (${modo.etiqueta})")
    }

    fun cambiarModoLaser(modo: ModoLaser) {
        _ui.update { it.copy(modoLaser = modo, herramientaActiva = HerramientaEditor.LASER) }
    }

    fun agregarPuntoLaser(paginaIndice: Int, xPt: Float, yPt: Float) {
        val ahora = SystemClock.uptimeMillis()
        val corte = ahora - (DURACION_LASER_MS + 100L)
        val modo = _ui.value.modoLaser
        _overlays.update { ov ->
            val filtrados = ArrayList<PuntoLaser>(ov.puntosLaser.size + 1)
            for (p in ov.puntosLaser) {
                if (p.tiempoMs >= corte) filtrados.add(p)
            }
            filtrados.add(PuntoLaser(paginaIndice, xPt, yPt, ahora, modo))
            if (filtrados.size > 240) {
                filtrados.subList(0, filtrados.size - 240).clear()
            }
            ov.copy(puntosLaser = filtrados)
        }
    }

    fun limpiarPuntosLaserExpirados(forzarTodo: Boolean = false) {
        if (forzarTodo) {
            if (_overlays.value.puntosLaser.isNotEmpty()) {
                _overlays.update { it.copy(puntosLaser = emptyList()) }
            }
            return
        }
        val corte = SystemClock.uptimeMillis() - (DURACION_LASER_MS + 100L)
        _overlays.update { ov ->
            if (ov.puntosLaser.isEmpty()) return@update ov
            val filtrados = ov.puntosLaser.filter { it.tiempoMs >= corte }
            if (filtrados.size == ov.puntosLaser.size) ov else ov.copy(puntosLaser = filtrados)
        }
    }

    fun alternarModoPresentacion(activar: Boolean? = null) {
        val nuevo = activar ?: !_ui.value.modoPresentacion
        cerrarPopovers()
        if (nuevo) {
            deseleccionarSeleccionActiva()
            cancelarSplineActivo()
        }
        _ui.update {
            it.copy(
                modoPresentacion = nuevo,
                herramientaActiva = if (nuevo) HerramientaEditor.LASER else it.herramientaActiva,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
        mostrarAvisoTemporal(if (nuevo) "Modo presentación" else "Edición restaurada")
    }

    // --- Grabación y reproducción directa de audio sobre la hoja (`F5.3` / `F5.A4`, `.m4a` + `fn`/`ts`) ---

    fun activarModoPlayAudio() {
        cerrarPopovers()
        deseleccionarSeleccionActiva()
        refrescarAudiosDelDocumento()
        _ui.update {
            it.copy(
                herramientaActiva = HerramientaEditor.PLAY_AUDIO,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
        val nClips = _ui.value.audio.clips.size
        val msg = if (nClips > 0) {
            "Toca una ficha de audio, Clips ($nClips) o ● Grabar"
        } else {
            "Toca la hoja para ubicar el audio o pulsa ● Grabar"
        }
        mostrarAvisoTemporal(msg)
    }

    fun alternarListaClipsAudio() {
        refrescarAudiosDelDocumento()
        _ui.update { st ->
            st.copy(audio = st.audio.copy(mostrarListaClips = !st.audio.mostrarListaClips))
        }
    }

    fun cerrarListaClipsAudio() {
        if (_ui.value.audio.mostrarListaClips) {
            _ui.update { st -> st.copy(audio = st.audio.copy(mostrarListaClips = false)) }
        }
    }

    /** Escanea los `.m4a` del cuaderno y los marcadores en el documento para reflejarlos en la hoja y la píldora (`F5.A4`). */
    fun refrescarAudiosDelDocumento(docParam: Documento? = _ui.value.documento) {
        val doc = docParam ?: return
        val docId = doc.docId
        if (docId.isBlank()) return
        val rutas = repositorio.journal.rutas(docId)
        val archivos = RelojAudioSincronizado.listarArchivosAudioEnDirectorio(rutas.directorio)
        val duracionPorArchivo = HashMap<String, Long>(archivos.size)
        for (f in archivos) {
            duracionPorArchivo[f.name] = controladorAudio.obtenerDuracionMs(f)
        }

        val marcadoresCrudos = RelojAudioSincronizado.extraerMarcadoresDeDocumento(doc)
        val indicePorArchivo = LinkedHashMap<String, Int>()
        archivos.forEachIndexed { idx, f -> indicePorArchivo[f.name] = idx + 1 }
        marcadoresCrudos.forEach { m ->
            if (m.archivo !in indicePorArchivo) {
                indicePorArchivo[m.archivo] = indicePorArchivo.size + 1
            }
        }

        val paginaPorArchivo = HashMap<String, Int>()
        val marcadoresUi = marcadoresCrudos.map { m ->
            paginaPorArchivo.putIfAbsent(m.archivo, m.paginaIndice)
            val dur = duracionPorArchivo[m.archivo] ?: 0L
            val num = indicePorArchivo[m.archivo] ?: 1
            val nombreBase = RelojAudioSincronizado.etiquetaLegibleArchivo(m.archivo, num)
            val etiq = if (dur > 0L) {
                "$nombreBase · ${formatearDuracionCortaAudio(dur)}"
            } else {
                nombreBase
            }
            MarcadorAudioEnHoja(
                paginaIndice = m.paginaIndice,
                capaIndice = m.capaIndice,
                elementoId = m.elementoId,
                xPt = m.xPt,
                yPt = m.yPt,
                archivo = m.archivo,
                tsMs = m.tsMs,
                duracionMs = dur,
                etiqueta = etiq,
            )
        }

        val clipsUi = archivos.mapIndexed { idx, f ->
            ClipAudioCuadernoUi(
                archivo = f.name,
                etiqueta = RelojAudioSincronizado.etiquetaLegibleArchivo(f.name, idx + 1),
                duracionMs = duracionPorArchivo[f.name] ?: 0L,
                paginaIndice = paginaPorArchivo[f.name],
                tieneMarcadorEnHoja = f.name in paginaPorArchivo,
            )
        }

        val rep = controladorAudio.estadoReproduccion()
        _ui.update { st ->
            st.copy(
                audio = st.audio.copy(
                    clips = clipsUi,
                    mostrarListaClips = if (clipsUi.isEmpty()) false else st.audio.mostrarListaClips,
                ),
            )
        }
        _overlays.update { ov ->
            ov.copy(
                marcadoresAudio = marcadoresUi,
                archivoAudioReproduciendo = rep.archivo,
                audioReproduciendoActivo = rep.reproduciendo,
            )
        }
    }

    private fun formatearDuracionCortaAudio(ms: Long): String {
        val seg = (ms / 1000L).coerceAtLeast(0L)
        return String.format(java.util.Locale.US, "%d:%02d", seg / 60L, seg % 60L)
    }

    private fun asegurarTickerAudio() {
        if (jobTickerAudio?.isActive == true) return
        jobTickerAudio = viewModelScope.launch {
            while (true) {
                delay(250L)
                val reloj = controladorAudio.reloj
                val rep = controladorAudio.estadoReproduccion()
                val activo = reloj.grabando || rep.archivo != null
                _ui.update { st ->
                    st.copy(
                        audio = st.audio.copy(
                            grabando = reloj.grabando,
                            grabacionPausada = reloj.pausado,
                            archivoGrabando = reloj.archivoActual,
                            tiempoGrabacionMs = reloj.transcurridoMs(),
                            reproduciendo = rep.reproduciendo,
                            archivoReproduciendo = rep.archivo,
                            posicionReproduccionMs = rep.posicionMs,
                            duracionReproduccionMs = rep.duracionMs,
                        ),
                    )
                }
                _overlays.update { ov ->
                    ov.copy(
                        archivoAudioReproduciendo = rep.archivo,
                        audioReproduciendoActivo = rep.reproduciendo,
                    )
                }
                if (!activo) break
            }
        }
    }

    fun iniciarGrabacionAudio(): Boolean {
        val st = _ui.value
        val doc = st.documento ?: return false
        val docId = st.docActivoId
        if (docId.isBlank()) return false
        val rutas = repositorio.journal.rutas(docId)
        val nombre = "audio_${System.currentTimeMillis()}.m4a"
        val ok = controladorAudio.iniciarGrabacion(rutas.directorio, nombre)
        if (ok) {
            // Colocar inmediatamente la ficha/marcador visible en el punto elegido de la hoja (`F5.A4`)
            colocarMarcadorAudioEnHoja(doc, nombre)
            _ui.update { actual ->
                actual.copy(
                    audio = actual.audio.copy(
                        grabando = true,
                        grabacionPausada = false,
                        archivoGrabando = nombre,
                        tiempoGrabacionMs = 0L,
                        mostrarListaClips = false,
                    ),
                )
            }
            refrescarAudiosDelDocumento(doc)
            asegurarTickerAudio()
            mostrarAvisoTemporal("Grabando audio sobre la hoja")
        } else {
            mostrarAvisoTemporal("No se pudo iniciar la grabación de audio")
        }
        return ok
    }

    private fun colocarMarcadorAudioEnHoja(doc: Documento, nombreArchivo: String) {
        val hist = historialActual() ?: return
        val st = _ui.value
        val pagActualIdx = (st.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val ancla = puntoAnclaAudioPt ?: ultimoPuntoSobrePapelPt?.takeIf { it.first == pagActualIdx }
        val pagIdx = (ancla?.first ?: pagActualIdx).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas.getOrNull(pagIdx) ?: return
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = st.capaActivaIndice.coerceIn(0, pagina.capas.lastIndex)

        val existentesEnPag = _overlays.value.marcadoresAudio.count { it.paginaIndice == pagIdx }
        val xPt = (ancla?.second ?: 56f).coerceIn(24f, (pagina.width - 140f).coerceAtLeast(24f))
        val yPt = (ancla?.third ?: (76f + existentesEnPag * 54f)).coerceIn(32f, (pagina.height - 44f).coerceAtLeast(32f))
        puntoAnclaAudioPt = null

        val trazoAncla = RelojAudioSincronizado.crearTrazoAnclaAudio(
            xPt = xPt,
            yPt = yPt,
            nombreArchivo = nombreArchivo,
            tsMs = 0L,
        )
        val efecto = hist.ejecutar(doc, ComandoDocumento.AgregarElemento(pagIdx, capaIdx, trazoAncla))
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    fun pausarOReanudarGrabacionAudio() {
        if (!controladorAudio.reloj.grabando) return
        if (controladorAudio.pausarOReanudarGrabacion()) {
            _ui.update { st ->
                st.copy(
                    audio = st.audio.copy(
                        grabacionPausada = controladorAudio.reloj.pausado,
                        tiempoGrabacionMs = controladorAudio.reloj.transcurridoMs(),
                    ),
                )
            }
        }
    }

    fun detenerGrabacionAudio() {
        val archivo = controladorAudio.detenerGrabacion()
        _ui.update { st ->
            st.copy(
                audio = st.audio.copy(
                    grabando = false,
                    grabacionPausada = false,
                    archivoGrabando = null,
                    tiempoGrabacionMs = 0L,
                ),
            )
        }
        refrescarAudiosDelDocumento()
        if (archivo != null) {
            mostrarAvisoTemporal("Audio guardado en la hoja")
        }
    }

    /**
     * Toque sobre la hoja en modo Audio (`F5.A4`):
     * 1. Si toca un trazo etiquetado con audio, reproduce desde su timestamp exacto.
     * 2. Si toca espacio libre de la hoja, fija el punto exacto donde se colocará el próximo audio.
     */
    fun alTocarHojaEnModoAudio(paginaIndice: Int, xPt: Float, yPt: Float): Boolean {
        val doc = _ui.value.documento ?: return false
        val pagina = doc.paginas.getOrNull(paginaIndice) ?: return false
        for (cIdx in pagina.capas.indices.reversed()) {
            val capa = pagina.capas[cIdx]
            if (!capa.visible) continue
            val match = capa.elementos.lastOrNull { el ->
                el is ElementoPagina.Trazo &&
                    !el.audioFn.isNullOrBlank() &&
                    el.boundingBox().expandido(12f).contiene(xPt, yPt)
            } as? ElementoPagina.Trazo
            if (match != null) {
                return reproducirOPausarAudioArchivo(match.audioFn!!, match.audioTs ?: 0L)
            }
        }
        puntoAnclaAudioPt = Triple(paginaIndice, xPt, yPt)
        mostrarAvisoTemporal("Ubicación elegida · Pulsa ● Grabar")
        return true
    }

    /** Reproducción / pausa en 1 toque al pulsar una ficha de audio visible sobre la hoja (`F5.A4`). */
    fun alTocarMarcadorAudio(marcador: MarcadorAudioEnHoja): Boolean =
        reproducirOPausarAudioArchivo(marcador.archivo, marcador.tsMs)

    fun reproducirAudioDeSeleccionActiva(): Boolean {
        val sel = _ui.value.seleccionActiva ?: return false
        if (sel.items.size != 1) return false
        val item = sel.items[0]
        val doc = _ui.value.documento ?: return false
        val trazo = doc.paginas.getOrNull(sel.paginaIndice)?.capas?.getOrNull(item.capaIndice)
            ?.elementos?.firstOrNull { it.id == item.elementoId } as? ElementoPagina.Trazo ?: return false
        val fn = trazo.audioFn?.takeIf { it.isNotBlank() } ?: return false
        return reproducirOPausarAudioArchivo(fn, trazo.audioTs ?: 0L)
    }

    /**
     * Navega desde el Índice de Audios a la página y posición exacta de [nombreArchivo] y activa
     * un parpadeo luminoso sutil sobre su ficha para ubicarla y darle Play desde la hoja (`F5.A12`).
     */
    fun irAMarcadorAudio(nombreArchivo: String): Boolean {
        cerrarPopovers()
        val m = _overlays.value.marcadoresAudio.firstOrNull {
            it.archivo.equals(nombreArchivo, ignoreCase = true)
        }
        if (m == null) {
            return reproducirOPausarAudioArchivo(nombreArchivo)
        }
        onIrAPuntoEnPaginaLienzo?.invoke(m.paginaIndice, m.xPt, m.yPt)
        _overlays.update {
            it.copy(
                resalteAudioArchivo = m.archivo,
                resalteAudioElementoId = m.elementoId,
                resalteAudioInicioMs = SystemClock.uptimeMillis(),
            )
        }
        return true
    }

    fun limpiarResalteAudio() {
        if (_overlays.value.resalteAudioArchivo != null) {
            _overlays.update {
                it.copy(
                    resalteAudioArchivo = null,
                    resalteAudioElementoId = null,
                    resalteAudioInicioMs = 0L,
                )
            }
        }
    }

    /** Reproduce o alterna pausa/reanudación directa de un archivo `.m4a` del cuaderno (`F5.A4`). */
    fun reproducirOPausarAudioArchivo(nombreArchivo: String, tsMs: Long = 0L): Boolean {
        if (_overlays.value.resalteAudioArchivo.equals(nombreArchivo, ignoreCase = true)) {
            limpiarResalteAudio()
        }
        val repActual = controladorAudio.estadoReproduccion()
        if (repActual.archivo == nombreArchivo && tsMs == 0L) {
            pausarOReanudarReproduccionAudio()
            return true
        }
        val docId = _ui.value.docActivoId
        val rutas = if (docId.isNotBlank()) repositorio.journal.rutas(docId) else null
        val ok = controladorAudio.reproducirDesde(
            directorioCuaderno = rutas?.directorio,
            carpetaXoppFallback = rutas?.archivoXopp?.parentFile,
            nombreArchivo = nombreArchivo,
            tsMs = tsMs,
        )
        if (ok) {
            val rep = controladorAudio.estadoReproduccion()
            _ui.update { st ->
                st.copy(
                    audio = st.audio.copy(
                        reproduciendo = rep.reproduciendo,
                        archivoReproduciendo = rep.archivo,
                        posicionReproduccionMs = rep.posicionMs,
                        duracionReproduccionMs = rep.duracionMs,
                        mostrarListaClips = false,
                    ),
                )
            }
            _overlays.update { ov ->
                ov.copy(
                    archivoAudioReproduciendo = rep.archivo,
                    audioReproduciendoActivo = rep.reproduciendo,
                )
            }
            asegurarTickerAudio()
        } else {
            mostrarAvisoTemporal("Archivo de audio no encontrado")
        }
        return ok
    }

    fun eliminarClipAudio(nombreArchivo: String) {
        if (controladorAudio.estadoReproduccion().archivo == nombreArchivo) {
            detenerReproduccionAudio()
        }
        val docId = _ui.value.docActivoId
        if (docId.isNotBlank()) {
            val rutas = repositorio.journal.rutas(docId)
            File(rutas.directorio, nombreArchivo).delete()
        }
        val doc = _ui.value.documento
        val hist = historialActual()
        if (doc != null && hist != null) {
            for (pIdx in doc.paginas.indices) {
                val pag = doc.paginas[pIdx]
                val antesPorCapa = LinkedHashMap<Int, List<ElementoPagina>>()
                val despuesPorCapa = LinkedHashMap<Int, List<ElementoPagina>>()
                var region: RectanguloPt? = null
                for (cIdx in pag.capas.indices) {
                    val capa = pag.capas[cIdx]
                    val aEliminar = capa.elementos.filter { el ->
                        el is ElementoPagina.Trazo &&
                            RelojAudioSincronizado.esTrazoAnclaAudio(el) &&
                            el.audioFn == nombreArchivo
                    }
                    if (aEliminar.isNotEmpty()) {
                        antesPorCapa[cIdx] = capa.elementos.map { it.copiarProfundo() }
                        val idsElim = aEliminar.map { it.id }.toSet()
                        despuesPorCapa[cIdx] = capa.elementos.filter { it.id !in idsElim }.map { it.copiarProfundo() }
                        aEliminar.forEach { region = unirRectsNulable(region, it.boundingBox()) }
                    }
                }
                if (antesPorCapa.isNotEmpty()) {
                    val efecto = hist.ejecutar(
                        doc,
                        ComandoDocumento.ModificarMultiplesCapas(pIdx, antesPorCapa, despuesPorCapa, region),
                    )
                    aplicarEfectoPostComando(doc, efecto, hist)
                }
            }
        }
        refrescarAudiosDelDocumento()
        mostrarAvisoTemporal("Audio eliminado")
    }

    fun pausarOReanudarReproduccionAudio() {
        if (controladorAudio.pausarOReanudarReproduccion()) {
            val rep = controladorAudio.estadoReproduccion()
            _ui.update { st ->
                st.copy(
                    audio = st.audio.copy(
                        reproduciendo = rep.reproduciendo,
                        posicionReproduccionMs = rep.posicionMs,
                    ),
                )
            }
            _overlays.update { ov ->
                ov.copy(
                    archivoAudioReproduciendo = rep.archivo,
                    audioReproduciendoActivo = rep.reproduciendo,
                )
            }
        }
    }

    fun detenerReproduccionAudio() {
        controladorAudio.detenerReproduccion()
        _ui.update { st ->
            st.copy(
                audio = st.audio.copy(
                    reproduciendo = false,
                    archivoReproduciendo = null,
                    posicionReproduccionMs = 0L,
                    duracionReproduccionMs = 0L,
                ),
            )
        }
        _overlays.update { ov ->
            ov.copy(
                archivoAudioReproduciendo = null,
                audioReproduciendoActivo = false,
            )
        }
    }

    // --- Formas, Spline y Auto-formas (`F4.2`, reutiliza `MotorFormas` de `nucleo/`) ---

    fun iniciarGestoForma(paginaIndice: Int, xPt: Float, yPt: Float, colores: ColoresPapelCalmo) {
        val st = _ui.value
        if (st.formaActiva == ModoForma.SPLINE) {
            if (splinePaginaIdx != paginaIndice && nodosSplineActivos.isNotEmpty()) {
                nodosSplineActivos.clear()
            }
            splinePaginaIdx = paginaIndice
            val pt = MotorFormas.ajustarPunto(xPt, yPt, st.imanCuadricula)
            nodosSplineActivos.add(pt)
            actualizarVistaPreviaSpline(colores)
            return
        }
        formaArrastrePaginaIdx = paginaIndice
        formaInicioXPt = xPt
        formaInicioYPt = yPt
        actualizarVistaPreviaForma(paginaIndice, xPt, yPt, colores)
    }

    fun moverGestoForma(xPt: Float, yPt: Float, colores: ColoresPapelCalmo) {
        if (formaArrastrePaginaIdx < 0) return
        actualizarVistaPreviaForma(formaArrastrePaginaIdx, xPt, yPt, colores)
    }

    fun finalizarGestoForma(xPt: Float, yPt: Float, colores: ColoresPapelCalmo) {
        val pagIdx = formaArrastrePaginaIdx
        formaArrastrePaginaIdx = -1
        if (pagIdx < 0) return
        val st = _ui.value
        val cfg = st.aConfiguracionTrazo(colores)
        val trazos = MotorFormas.generarTrazosForma(
            modo = st.formaActiva,
            x0Pt = formaInicioXPt,
            y0Pt = formaInicioYPt,
            x1Pt = xPt,
            y1Pt = yPt,
            tool = HerramientaTrazo.PEN,
            colorArgb = cfg.colorArgb,
            anchoBasePt = cfg.anchoBasePt,
            estiloLinea = cfg.estiloLinea,
            rellenoAlpha = if (st.rellenoFormaActivo) 64 else null,
            imanCuadricula = st.imanCuadricula,
            imanAngulos = st.imanAngulos,
        )
        _overlays.update { it.copy(formaViva = null) }
        if (trazos.isNotEmpty()) {
            insertarTrazosAtomicos(pagIdx, trazos)
        }
    }

    fun cancelarGestoForma() {
        formaArrastrePaginaIdx = -1
        if (_overlays.value.formaViva != null && _overlays.value.formaViva?.modo != ModoForma.SPLINE) {
            _overlays.update { it.copy(formaViva = null) }
        }
    }

    private fun actualizarVistaPreviaForma(pagIdx: Int, xPt: Float, yPt: Float, colores: ColoresPapelCalmo) {
        val st = _ui.value
        val cfg = st.aConfiguracionTrazo(colores)
        val trazos = MotorFormas.generarTrazosForma(
            modo = st.formaActiva,
            x0Pt = formaInicioXPt,
            y0Pt = formaInicioYPt,
            x1Pt = xPt,
            y1Pt = yPt,
            tool = HerramientaTrazo.PEN,
            colorArgb = cfg.colorArgb,
            anchoBasePt = cfg.anchoBasePt,
            estiloLinea = cfg.estiloLinea,
            rellenoAlpha = if (st.rellenoFormaActivo) 64 else null,
            imanCuadricula = st.imanCuadricula,
            imanAngulos = st.imanAngulos,
        )
        _overlays.update { it.copy(formaViva = VistaPreviaFormaViva(pagIdx, st.formaActiva, trazos)) }
    }

    private fun actualizarVistaPreviaSpline(colores: ColoresPapelCalmo) {
        val st = _ui.value
        val cfg = st.aConfiguracionTrazo(colores)
        val trazo = MotorFormas.generarSpline(
            nodosPt = nodosSplineActivos,
            tool = HerramientaTrazo.PEN,
            colorArgb = cfg.colorArgb,
            anchoBasePt = cfg.anchoBasePt,
            estiloLinea = cfg.estiloLinea,
            rellenoAlpha = if (st.rellenoFormaActivo) 64 else null,
        )
        _overlays.update {
            it.copy(
                formaViva = VistaPreviaFormaViva(
                    paginaIndice = splinePaginaIdx,
                    modo = ModoForma.SPLINE,
                    trazos = if (trazo != null) listOf(trazo) else emptyList(),
                    nodosSplinePt = nodosSplineActivos.toList(),
                ),
            )
        }
        _ui.update { it.copy(nodosSplinePendientes = nodosSplineActivos.size) }
    }

    fun confirmarSplineActivo(colores: ColoresPapelCalmo) {
        if (nodosSplineActivos.size < 2) {
            cancelarSplineActivo()
            return
        }
        val st = _ui.value
        val cfg = st.aConfiguracionTrazo(colores)
        val trazo = MotorFormas.generarSpline(
            nodosPt = nodosSplineActivos,
            tool = HerramientaTrazo.PEN,
            colorArgb = cfg.colorArgb,
            anchoBasePt = cfg.anchoBasePt,
            estiloLinea = cfg.estiloLinea,
            rellenoAlpha = if (st.rellenoFormaActivo) 64 else null,
        )
        val pagIdx = splinePaginaIdx
        nodosSplineActivos.clear()
        _overlays.update { it.copy(formaViva = null) }
        _ui.update { it.copy(nodosSplinePendientes = 0) }
        if (trazo != null) {
            insertarTrazosAtomicos(pagIdx, listOf(trazo))
            mostrarAvisoTemporal("Curva Spline añadida")
        }
    }

    fun cancelarSplineActivo() {
        if (nodosSplineActivos.isEmpty() && _overlays.value.formaViva?.modo != ModoForma.SPLINE) return
        nodosSplineActivos.clear()
        if (_overlays.value.formaViva?.modo == ModoForma.SPLINE) {
            _overlays.update { it.copy(formaViva = null) }
        }
        _ui.update { it.copy(nodosSplinePendientes = 0) }
    }

    fun aplicarAutoFormaDesdeLienzo(paginaIndice: Int, capaIndice: Int, resultado: ResultadoAutoForma) {
        if (resultado.tipo == TipoFormaReconocida.NINGUNA || resultado.trazos.isEmpty()) return
        insertarTrazosAtomicos(paginaIndice, resultado.trazos, capaForzada = capaIndice)
        val nombre = when (resultado.tipo) {
            TipoFormaReconocida.RECTA -> "Recta"
            TipoFormaReconocida.RECTANGULO -> "Rectángulo"
            TipoFormaReconocida.TRIANGULO -> "Triángulo"
            TipoFormaReconocida.ELIPSE -> "Elipse"
            TipoFormaReconocida.FLECHA -> "Flecha"
            TipoFormaReconocida.NINGUNA -> "Forma"
        }
        mostrarAvisoTemporal("Auto-forma: $nombre")
    }

    private fun insertarTrazosAtomicos(
        paginaIndice: Int,
        trazos: List<ElementoPagina.Trazo>,
        capaForzada: Int? = null,
    ) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(paginaIndice) ?: return
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = (capaForzada ?: _ui.value.capaActivaIndice).coerceIn(0, pagina.capas.lastIndex)
        val trazosFinales = if (controladorAudio.reloj.grabando) {
            trazos.map { controladorAudio.reloj.etiquetarTrazo(it) }
        } else {
            trazos
        }
        val cmd = if (trazosFinales.size == 1) {
            ComandoDocumento.AgregarElemento(paginaIndice, capaIdx, trazosFinales[0])
        } else {
            val capa = pagina.capas[capaIdx]
            val antes = capa.elementos.map { it.copiarProfundo() }
            val despues = ArrayList<ElementoPagina>(antes.size + trazosFinales.size).apply {
                addAll(antes)
                addAll(trazosFinales)
            }
            var region: RectanguloPt? = null
            for (t in trazosFinales) region = unirRectsNulable(region, t.boundingBox())
            ComandoDocumento.ModificarMultiplesCapas(
                paginaIndice = paginaIndice,
                antesPorCapa = mapOf(capaIdx to antes),
                despuesPorCapa = mapOf(capaIdx to despues),
                regionSuciaPt = region,
            )
        }
        val efecto = hist.ejecutar(doc, cmd)
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    // --- Selección Avanzada (`F4.3`, reutiliza `MotorSeleccion` de `nucleo/`) ---

    fun registrarPuntoSobrePapel(paginaIndice: Int, xPt: Float, yPt: Float) {
        ultimoPuntoSobrePapelPt = Triple(paginaIndice, xPt, yPt)
    }

    fun hitTestSeleccionActiva(
        paginaIndice: Int,
        xPt: Float,
        yPt: Float,
        escalaPxPorPt: Float,
        densidad: Float = app.resources.displayMetrics.density,
    ): ZonaManijaSeleccion {
        val sel = _ui.value.seleccionActiva ?: return ZonaManijaSeleccion.NINGUNA
        if (sel.paginaIndice != paginaIndice || sel.estaVacia) return ZonaManijaSeleccion.NINGUNA
        val cajaEfectiva = selCajaActualVivaPt ?: sel.cajaPt
        return calcularZonaSeleccion(
            cajaPt = cajaEfectiva,
            xPt = xPt,
            yPt = yPt,
            escalaPxPorPt = escalaPxPorPt,
            densidad = densidad,
        )
    }

    fun iniciarArrastreSeleccion(
        paginaIndice: Int,
        xPt: Float,
        yPt: Float,
        zona: ZonaManijaSeleccion,
    ): Boolean {
        val sel = _ui.value.seleccionActiva ?: return false
        val doc = _ui.value.documento ?: return false
        val pagina = doc.paginas.getOrNull(sel.paginaIndice) ?: return false
        if (sel.paginaIndice != paginaIndice || zona == ZonaManijaSeleccion.NINGUNA) return false

        selZonaArrastre = zona
        selInicioXPt = xPt
        selInicioYPt = yPt
        selCajaInicialPt = sel.cajaPt
        selCajaActualVivaPt = sel.cajaPt
        val cx = (sel.cajaPt.left + sel.cajaPt.right) * 0.5f
        val cy = (sel.cajaPt.top + sel.cajaPt.bottom) * 0.5f
        selAnguloInicioRad = atan2((yPt - cy).toDouble(), (xPt - cx).toDouble())
        selHuboCambioArrastre = false

        val capasInvolucradas = sel.items.mapTo(HashSet()) { it.capaIndice }
        val antes = LinkedHashMap<Int, List<ElementoPagina>>()
        val baseIds = HashMap<Long, ElementoPagina>()
        val baseEnOrden = ArrayList<ElementoPagina>(sel.items.size)
        val idsSel = sel.idsSet
        for (cIdx in pagina.capas.indices) {
            if (cIdx !in capasInvolucradas) continue
            val capa = pagina.capas[cIdx]
            val copias = capa.elementos.map { it.copiarProfundo() }
            antes[cIdx] = copias
            for (el in copias) {
                if (el.id in idsSel) {
                    baseIds[el.id] = el
                    baseEnOrden.add(el)
                }
            }
        }
        selAntesPorCapa = antes
        selElementosBasePorId = baseIds
        selElementosBaseEnOrden = baseEnOrden
        selUltimosTransformadosPorId = null

        // F5.A3: ocultar los estáticos en CacheTeselas 1 sola vez y renderizar en overlay 120 Hz
        val arrastreInicial = ArrastreSeleccionVivo(
            paginaIndice = sel.paginaIndice,
            idsOcultos = idsSel,
            elementosVivos = baseEnOrden,
            cajaActualPt = sel.cajaPt,
        )
        onActualizarArrastreSeleccionLienzo?.invoke(arrastreInicial)
        onOcultarElementosEnTeselas?.invoke(sel.paginaIndice, idsSel, sel.cajaPt)
        return true
    }

    fun moverArrastreSeleccion(xPt: Float, yPt: Float) {
        val sel = _ui.value.seleccionActiva ?: return
        val cajaIni = selCajaInicialPt ?: return
        val baseOrden = selElementosBaseEnOrden ?: return
        if (selZonaArrastre == ZonaManijaSeleccion.NINGUNA) return

        val dxPt = xPt - selInicioXPt
        val dyPt = yPt - selInicioYPt
        val wIni = cajaIni.ancho.coerceAtLeast(8f)
        val hIni = cajaIni.alto.coerceAtLeast(8f)
        val imanGrid = _ui.value.imanCuadricula
        val imanAng = _ui.value.imanAngulos

        val transformar: (ElementoPagina) -> ElementoPagina = when (selZonaArrastre) {
            ZonaManijaSeleccion.CUERPO -> { el ->
                val dx = if (imanGrid) MotorFormas.ajustarACuadricula(dxPt) else dxPt
                val dy = if (imanGrid) MotorFormas.ajustarACuadricula(dyPt) else dyPt
                MotorSeleccion.trasladarElemento(el, dx, dy)
            }
            ZonaManijaSeleccion.ESQUINA_SE -> { el ->
                val sx = ((xPt - cajaIni.left) / wIni).coerceIn(0.12f, 8f)
                val sy = ((yPt - cajaIni.top) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.left, cajaIni.top, sx, sy)
            }
            ZonaManijaSeleccion.ESQUINA_SO -> { el ->
                val sx = ((cajaIni.right - xPt) / wIni).coerceIn(0.12f, 8f)
                val sy = ((yPt - cajaIni.top) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.right, cajaIni.top, sx, sy)
            }
            ZonaManijaSeleccion.ESQUINA_NE -> { el ->
                val sx = ((xPt - cajaIni.left) / wIni).coerceIn(0.12f, 8f)
                val sy = ((cajaIni.bottom - yPt) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.left, cajaIni.bottom, sx, sy)
            }
            ZonaManijaSeleccion.ESQUINA_NO -> { el ->
                val sx = ((cajaIni.right - xPt) / wIni).coerceIn(0.12f, 8f)
                val sy = ((cajaIni.bottom - yPt) / hIni).coerceIn(0.12f, 8f)
                MotorSeleccion.escalarElemento(el, cajaIni.right, cajaIni.bottom, sx, sy)
            }
            ZonaManijaSeleccion.ROTAR -> {
                val cx = (cajaIni.left + cajaIni.right) * 0.5f
                val cy = (cajaIni.top + cajaIni.bottom) * 0.5f
                val angActual = atan2((yPt - cy).toDouble(), (xPt - cx).toDouble())
                var deltaDeg = Math.toDegrees(angActual - selAnguloInicioRad).toFloat()
                if (imanAng) {
                    val mult = (deltaDeg / 15f).roundToInt() * 15f
                    if (abs(deltaDeg - mult) <= 4.5f) deltaDeg = mult
                }
                val deltaRad = Math.toRadians(deltaDeg.toDouble())
                val fnRotar: (ElementoPagina) -> ElementoPagina = { el ->
                    MotorSeleccion.rotarElemento(el, cx, cy, deltaRad)
                }
                fnRotar
            }
            ZonaManijaSeleccion.NINGUNA -> return
        }

        // F5.A3: 0 mutaciones al Documento, 0 reindexados y 0 invalidaciones de CacheTeselas en ACTION_MOVE
        val transformados = ArrayList<ElementoPagina>(baseOrden.size)
        val mapaTrans = HashMap<Long, ElementoPagina>(baseOrden.size)
        var nuevaCaja: RectanguloPt? = null
        for (base in baseOrden) {
            val nuevo = transformar(base)
            transformados.add(nuevo)
            mapaTrans[nuevo.id] = nuevo
            nuevaCaja = unirRectsNulable(nuevaCaja, nuevo.boundingBox())
        }
        val cajaFinal = nuevaCaja ?: cajaIni
        selUltimosTransformadosPorId = mapaTrans
        selCajaActualVivaPt = cajaFinal
        selHuboCambioArrastre = true

        onActualizarArrastreSeleccionLienzo?.invoke(
            ArrastreSeleccionVivo(
                paginaIndice = sel.paginaIndice,
                idsOcultos = sel.idsSet,
                elementosVivos = transformados,
                cajaActualPt = cajaFinal,
            ),
        )
    }

    fun finalizarArrastreSeleccion() {
        val antes = selAntesPorCapa
        val sel = _ui.value.seleccionActiva
        val cajaIni = selCajaInicialPt
        val transformados = selUltimosTransformadosPorId
        selZonaArrastre = ZonaManijaSeleccion.NINGUNA
        selAntesPorCapa = null
        selElementosBasePorId = null
        selElementosBaseEnOrden = null
        selUltimosTransformadosPorId = null
        selCajaInicialPt = null
        selCajaActualVivaPt = null

        // Limpiar overlay 120 Hz y restaurar visibilidad en CacheTeselas
        onActualizarArrastreSeleccionLienzo?.invoke(null)
        onOcultarElementosEnTeselas?.invoke(-1, emptySet(), null)

        if (!selHuboCambioArrastre || antes == null || sel == null || transformados == null) {
            selHuboCambioArrastre = false
            if (sel != null && cajaIni != null) {
                onRefrescarRegionLienzo?.invoke(sel.paginaIndice, cajaIni.expandido(10f))
            }
            return
        }
        selHuboCambioArrastre = false

        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(sel.paginaIndice) ?: return

        // Consolidar 1 sola vez al soltar el lápiz/dedo (`F5.A3`)
        var regionSucia: RectanguloPt? = cajaIni ?: sel.cajaPt
        for (capaIdx in antes.keys) {
            val capa = pagina.capas.getOrNull(capaIdx) ?: continue
            for (i in capa.elementos.indices) {
                val actual = capa.elementos[i]
                val nuevo = transformados[actual.id] ?: continue
                regionSucia = unirRectsNulable(regionSucia, actual.boundingBox())
                regionSucia = unirRectsNulable(regionSucia, nuevo.boundingBox())
                capa.elementos[i] = nuevo
            }
        }

        val nuevaSel = MotorSeleccion.recalcularCaja(pagina, sel)
        val despues = LinkedHashMap<Int, List<ElementoPagina>>()
        val ops = ArrayList<OperacionJournal>(antes.size)
        for (capaIdx in antes.keys) {
            val elems = pagina.capas.getOrNull(capaIdx)?.elementos?.map { it.copiarProfundo() } ?: continue
            despues[capaIdx] = elems
            ops.add(OperacionJournal.ReemplazarCapa(sel.paginaIndice, capaIdx, elems))
        }
        val regionUnion = (regionSucia ?: nuevaSel?.cajaPt ?: sel.cajaPt).expandido(10f)
        hist.registrarAplicado(
            ComandoDocumento.ModificarMultiplesCapas(
                paginaIndice = sel.paginaIndice,
                antesPorCapa = antes,
                despuesPorCapa = despues,
                regionSuciaPt = regionUnion,
            ),
        )
        doc.modificadoUtc = System.currentTimeMillis()
        persistirOperacionesJournal(doc.docId, ops)

        onReindexarPaginaLienzo?.invoke(sel.paginaIndice)
        onRefrescarRegionLienzo?.invoke(sel.paginaIndice, regionUnion)
        _ui.update { it.copy(seleccionActiva = nuevaSel) }
        _overlays.update { it.copy(seleccionActiva = nuevaSel, arrastreSeleccion = null) }
        refrescarEstadoHistorialYCapas(doc, hist)
        refrescarAudiosDelDocumento(doc)
    }

    private fun limpiarEstadoArrastreSeleccionSiActivo() {
        val sel = _ui.value.seleccionActiva
        val cajaIni = selCajaInicialPt
        val estabaOculto = selZonaArrastre != ZonaManijaSeleccion.NINGUNA
        selZonaArrastre = ZonaManijaSeleccion.NINGUNA
        selAntesPorCapa = null
        selElementosBasePorId = null
        selElementosBaseEnOrden = null
        selUltimosTransformadosPorId = null
        selCajaInicialPt = null
        selCajaActualVivaPt = null
        selHuboCambioArrastre = false
        if (estabaOculto) {
            onActualizarArrastreSeleccionLienzo?.invoke(null)
            onOcultarElementosEnTeselas?.invoke(-1, emptySet(), null)
            if (sel != null && cajaIni != null) {
                onRefrescarRegionLienzo?.invoke(sel.paginaIndice, cajaIni.expandido(10f))
            }
        }
    }

    fun iniciarCapturaSeleccion(paginaIndice: Int, xPt: Float, yPt: Float) {
        val modo = _ui.value.modoSeleccion
        gestoSelPaginaIdx = paginaIndice
        gestoSelInicioXPt = xPt
        gestoSelInicioYPt = yPt
        gestoSelPts.clear()
        if (modo == ModoSeleccionUi.LAZO) {
            gestoSelPts.add(xPt)
            gestoSelPts.add(yPt)
            _overlays.update { it.copy(gestoSeleccion = GestoSeleccionVivo(paginaIndice, modo, gestoSelPts.toFloatArray())) }
        } else if (modo == ModoSeleccionUi.RECTANGULO || modo == ModoSeleccionUi.TEXTO_PDF) {
            val rect = RectanguloPt(xPt, yPt, xPt, yPt)
            _overlays.update { it.copy(gestoSeleccion = GestoSeleccionVivo(paginaIndice, modo, rectPt = rect)) }
        }
    }

    fun moverCapturaSeleccion(xPt: Float, yPt: Float) {
        val pagIdx = gestoSelPaginaIdx
        if (pagIdx < 0) return
        val modo = _ui.value.modoSeleccion
        if (modo == ModoSeleccionUi.LAZO) {
            val n = gestoSelPts.size
            if (n < 2 || hypot(xPt - gestoSelPts[n - 2], yPt - gestoSelPts[n - 1]) >= 2.5f) {
                gestoSelPts.add(xPt)
                gestoSelPts.add(yPt)
                _overlays.update { it.copy(gestoSeleccion = GestoSeleccionVivo(pagIdx, modo, gestoSelPts.toFloatArray())) }
            }
        } else if (modo == ModoSeleccionUi.RECTANGULO || modo == ModoSeleccionUi.TEXTO_PDF) {
            val rect = RectanguloPt(
                min(gestoSelInicioXPt, xPt),
                min(gestoSelInicioYPt, yPt),
                max(gestoSelInicioXPt, xPt),
                max(gestoSelInicioYPt, yPt),
            )
            _overlays.update { it.copy(gestoSeleccion = GestoSeleccionVivo(pagIdx, modo, rectPt = rect)) }
        }
    }

    fun finalizarCapturaSeleccion(xPt: Float, yPt: Float) {
        val pagIdx = gestoSelPaginaIdx
        gestoSelPaginaIdx = -1
        val modo = _ui.value.modoSeleccion
        val poligono = if (modo == ModoSeleccionUi.LAZO) gestoSelPts.toFloatArray() else FloatArray(0)
        gestoSelPts.clear()
        _overlays.update { it.copy(gestoSeleccion = null) }
        if (pagIdx < 0) return

        val doc = _ui.value.documento ?: return
        val pagina = doc.paginas.getOrNull(pagIdx) ?: return
        val indicePag = onConsultarIndicePagina?.invoke(pagIdx)
        val st = _ui.value

        if (modo == ModoSeleccionUi.TEXTO_PDF) {
            val dist = hypot(xPt - gestoSelInicioXPt, yPt - gestoSelInicioYPt)
            val rect = RectanguloPt(
                min(gestoSelInicioXPt, xPt),
                min(gestoSelInicioYPt, yPt),
                max(gestoSelInicioXPt, xPt),
                max(gestoSelInicioYPt, yPt),
            )
            seleccionarTextoPdfEn(pagIdx, gestoSelInicioXPt, gestoSelInicioYPt, xPt, yPt, if (dist > 14f) rect else null)
            return
        }

        val nuevaSel = when (modo) {
            ModoSeleccionUi.LAZO -> MotorSeleccion.seleccionarPorLazo(
                pagina = pagina,
                paginaIndice = pagIdx,
                indicePagina = indicePag,
                poligonoPt = poligono,
                capaActiva = st.capaActivaIndice,
                multicapa = st.seleccionMulticapa,
            )
            ModoSeleccionUi.RECTANGULO -> MotorSeleccion.seleccionarPorRectangulo(
                pagina = pagina,
                paginaIndice = pagIdx,
                indicePagina = indicePag,
                rectPt = RectanguloPt(
                    min(gestoSelInicioXPt, xPt),
                    min(gestoSelInicioYPt, yPt),
                    max(gestoSelInicioXPt, xPt),
                    max(gestoSelInicioYPt, yPt),
                ),
                capaActiva = st.capaActivaIndice,
                multicapa = st.seleccionMulticapa,
            )
            ModoSeleccionUi.OBJETO -> MotorSeleccion.seleccionarObjetoEnPunto(
                pagina = pagina,
                paginaIndice = pagIdx,
                xPt = xPt,
                yPt = yPt,
                toleranciaPt = 10f,
                capaActiva = st.capaActivaIndice,
                multicapa = st.seleccionMulticapa,
            )
            ModoSeleccionUi.TEXTO_PDF -> null
        }

        _ui.update { it.copy(seleccionActiva = nuevaSel) }
        _overlays.update { it.copy(seleccionActiva = nuevaSel) }
    }

    fun cancelarCapturaOGestoPendiente() {
        cancelarGestoForma()
        limpiarEstadoArrastreSeleccionSiActivo()
        gestoSelPaginaIdx = -1
        gestoSelPts.clear()
        vspacePaginaIdx = -1
        _overlays.update {
            it.copy(
                gestoSeleccion = null,
                espacioVertical = null,
                arrastreSeleccion = null,
            )
        }
    }

    fun deseleccionarSeleccionActiva() {
        limpiarEstadoArrastreSeleccionSiActivo()
        if (_ui.value.seleccionActiva != null || _overlays.value.seleccionActiva != null) {
            _ui.update { it.copy(seleccionActiva = null) }
            _overlays.update { it.copy(seleccionActiva = null, arrastreSeleccion = null) }
        }
    }

    fun recolorearSeleccionActiva(nuevoColorArgb: Int) {
        val sel = _ui.value.seleccionActiva ?: return
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(sel.paginaIndice) ?: return
        val cmd = MotorSeleccion.construirComandoTransformar(pagina, sel) { el ->
            MotorSeleccion.recolorearElemento(el, nuevoColorArgb)
        } ?: return
        val efecto = hist.ejecutar(doc, cmd)
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    fun eliminarSeleccionActiva() {
        val sel = _ui.value.seleccionActiva ?: return
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(sel.paginaIndice) ?: return
        val cmd = MotorSeleccion.construirComandoEliminar(pagina, sel) ?: return
        deseleccionarSeleccionActiva()
        val efecto = hist.ejecutar(doc, cmd)
        aplicarEfectoPostComando(doc, efecto, hist)
        mostrarAvisoTemporal("Selección eliminada")
    }

    fun copiarSeleccionActiva(): Boolean {
        val sel = _ui.value.seleccionActiva ?: return false
        val doc = _ui.value.documento ?: return false
        val pagina = doc.paginas.getOrNull(sel.paginaIndice) ?: return false
        val copiados = ArrayList<ElementoPagina>(sel.items.size)
        for (item in sel.items) {
            val el = pagina.capas.getOrNull(item.capaIndice)?.elementos?.firstOrNull { it.id == item.elementoId }
            if (el != null) copiados.add(el.copiarProfundo())
        }
        if (copiados.isEmpty()) return false
        portapapelesVectorial.clear()
        portapapelesVectorial.addAll(copiados)
        _ui.update { it.copy(tienePortapapelesVectorial = true) }
        mostrarAvisoTemporal("${copiados.size} elemento(s) copiado(s)")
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

    fun pegarPortapapelesVectorial(offsetPt: Float = 20f, enPuntero: Boolean = true): Boolean {
        if (portapapelesVectorial.isEmpty()) return false
        val doc = _ui.value.documento ?: return false
        val hist = historialActual() ?: return false
        var pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        var dxPt = offsetPt
        var dyPt = offsetPt

        val ptr = if (enPuntero) ultimoPuntoSobrePapelPt else null
        if (ptr != null && ptr.first in doc.paginas.indices) {
            val pagDest = doc.paginas[ptr.first]
            var cajaOrig: RectanguloPt? = null
            for (el in portapapelesVectorial) cajaOrig = unirRectsNulable(cajaOrig, el.boundingBox())
            val cOrig = cajaOrig
            if (cOrig != null && !cOrig.estaVacio) {
                val cxOrig = (cOrig.left + cOrig.right) * 0.5f
                val cyOrig = (cOrig.top + cOrig.bottom) * 0.5f
                val halfW = cOrig.ancho * 0.5f
                val halfH = cOrig.alto * 0.5f
                val targetCx = if (pagDest.width > cOrig.ancho + 8f) {
                    ptr.second.coerceIn(halfW + 4f, pagDest.width - halfW - 4f)
                } else {
                    pagDest.width * 0.5f
                }
                val targetCy = if (pagDest.height > cOrig.alto + 8f) {
                    ptr.third.coerceIn(halfH + 4f, pagDest.height - halfH - 4f)
                } else {
                    pagDest.height * 0.5f
                }
                pagIdx = ptr.first
                dxPt = targetCx - cxOrig
                dyPt = targetCy - cyOrig
            }
        }

        val pagina = doc.paginas.getOrNull(pagIdx) ?: return false
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = _ui.value.capaActivaIndice.coerceIn(0, pagina.capas.lastIndex)
        val clonados = MotorSeleccion.duplicarConNuevosIds(portapapelesVectorial, dxPt, dyPt)
        val capa = pagina.capas[capaIdx]
        val antes = capa.elementos.map { it.copiarProfundo() }
        val despues = ArrayList<ElementoPagina>(antes.size + clonados.size).apply {
            addAll(antes)
            addAll(clonados)
        }
        var region: RectanguloPt? = null
        for (el in clonados) region = unirRectsNulable(region, el.boundingBox())
        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.ModificarMultiplesCapas(
                paginaIndice = pagIdx,
                antesPorCapa = mapOf(capaIdx to antes),
                despuesPorCapa = mapOf(capaIdx to despues),
                regionSuciaPt = region,
            ),
        )
        aplicarEfectoPostComando(doc, efecto, hist)
        val nuevaSel = SeleccionActiva(
            paginaIndice = pagIdx,
            items = clonados.map { ItemSeleccionado(capaIdx, it.id) },
            cajaPt = region ?: RectanguloPt.VACIO,
            multicapa = false,
        )
        _ui.update { it.copy(seleccionActiva = nuevaSel) }
        _overlays.update { it.copy(seleccionActiva = nuevaSel) }
        mostrarAvisoTemporal("${clonados.size} elemento(s) pegado(s)")
        return true
    }

    fun ordenZSeleccionActiva(accion: AccionOrdenZ) {
        val sel = _ui.value.seleccionActiva ?: return
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(sel.paginaIndice) ?: return
        val cmd = MotorSeleccion.construirComandoOrdenZ(pagina, sel, accion) ?: return
        val efecto = hist.ejecutar(doc, cmd)
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    fun moverSeleccionACapa(deltaCapa: Int) {
        val sel = _ui.value.seleccionActiva ?: return
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(sel.paginaIndice) ?: return
        if (pagina.capas.size <= 1) return
        val capaBase = sel.items.firstOrNull()?.capaIndice ?: _ui.value.capaActivaIndice
        val destino = (capaBase + deltaCapa).coerceIn(0, pagina.capas.lastIndex)
        if (destino == capaBase) return
        val par = MotorSeleccion.construirComandoMoverACapa(pagina, sel, destino) ?: return
        val efecto = hist.ejecutar(doc, par.first)
        _ui.update { it.copy(seleccionActiva = par.second) }
        _overlays.update { it.copy(seleccionActiva = par.second) }
        aplicarEfectoPostComando(doc, efecto, hist, nuevaCapaActiva = destino)
        val nom = pagina.capas[destino].nombre?.takeIf { it.isNotBlank() } ?: "Capa ${destino + 1}"
        mostrarAvisoTemporal("Movido a $nom")
    }

    fun editarTextoDeSeleccionActiva(): Boolean {
        val sel = _ui.value.seleccionActiva ?: return false
        if (sel.items.size != 1) return false
        val item = sel.items[0]
        val doc = _ui.value.documento ?: return false
        val el = doc.paginas.getOrNull(sel.paginaIndice)?.capas?.getOrNull(item.capaIndice)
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

    // --- Espacio Vertical (`F4.4`, reutiliza `MotorEspacioVertical` de `nucleo/`) ---

    fun iniciarEspacioVertical(paginaIndice: Int, yPt: Float) {
        vspacePaginaIdx = paginaIndice
        vspaceYCortePt = yPt
        vspaceInicioYPt = yPt
        _overlays.update {
            it.copy(
                espacioVertical = EstadoEspacioVerticalVivo(
                    paginaIndice = paginaIndice,
                    yCortePt = yPt,
                    deltaYPt = 0f,
                    soloCapaActiva = _ui.value.soloCapaActivaVSpace,
                ),
            )
        }
    }

    fun moverEspacioVertical(yPt: Float) {
        val pagIdx = vspacePaginaIdx
        if (pagIdx < 0) return
        val doc = _ui.value.documento ?: return
        val pagina = doc.paginas.getOrNull(pagIdx) ?: return
        val capaFiltro = if (_ui.value.soloCapaActivaVSpace) _ui.value.capaActivaIndice else null
        val delta = MotorEspacioVertical.acotarDeltaY(pagina, vspaceYCortePt, yPt - vspaceInicioYPt, capaFiltro)
        _overlays.update {
            it.copy(
                espacioVertical = EstadoEspacioVerticalVivo(
                    paginaIndice = pagIdx,
                    yCortePt = vspaceYCortePt,
                    deltaYPt = delta,
                    soloCapaActiva = _ui.value.soloCapaActivaVSpace,
                ),
            )
        }
    }

    fun finalizarEspacioVertical(yPt: Float) {
        val pagIdx = vspacePaginaIdx
        vspacePaginaIdx = -1
        _overlays.update { it.copy(espacioVertical = null) }
        if (pagIdx < 0) return
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val capaFiltro = if (_ui.value.soloCapaActivaVSpace) _ui.value.capaActivaIndice else null
        val res = MotorEspacioVertical.construirComando(
            documento = doc,
            paginaIndice = pagIdx,
            yCortePt = vspaceYCortePt,
            deltaSolicitadoPt = yPt - vspaceInicioYPt,
            capaFiltro = capaFiltro,
            empujarDesbordeASiguientePagina = true,
        ) ?: return
        val efecto = hist.ejecutar(doc, res.comando)
        aplicarEfectoPostComando(doc, efecto, hist)
        val msg = if (res.cantidadDesbordadosASiguientePagina > 0) {
            "Espacio vertical · ${res.cantidadDesbordadosASiguientePagina} movido(s) a pág. sig."
        } else {
            "Espacio vertical aplicado"
        }
        mostrarAvisoTemporal(msg)
    }

    // --- Cuadros de texto `<text>` y texto PDF (`F4.6`) ---

    fun iniciarCuadroTextoEnPaginaActual(colores: ColoresPapelCalmo) {
        val st = _ui.value
        val doc = st.documento ?: return
        val pagIdx = (st.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pag = doc.paginas[pagIdx]
        val ptr = ultimoPuntoSobrePapelPt
        val xPt = if (ptr != null && ptr.first == pagIdx) ptr.second.coerceIn(24f, pag.width - 120f) else pag.width * 0.22f
        val yPt = if (ptr != null && ptr.first == pagIdx) ptr.third.coerceIn(24f, pag.height - 60f) else pag.height * 0.24f
        cerrarPopovers()
        abrirOEditarTextoEn(pagIdx, xPt, yPt, colores)
    }

    fun abrirOEditarTextoEn(paginaIndice: Int, xPt: Float, yPt: Float, colores: ColoresPapelCalmo) {
        val doc = _ui.value.documento ?: return
        val pagina = doc.paginas.getOrNull(paginaIndice) ?: return
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaIdx = _ui.value.capaActivaIndice.coerceIn(0, pagina.capas.lastIndex)

        for (cIdx in pagina.capas.indices.reversed()) {
            val capa = pagina.capas[cIdx]
            if (!capa.visible) continue
            val existente = capa.elementos.lastOrNull { el ->
                el is ElementoPagina.Texto && el.boundingBox().expandido(10f).contiene(xPt, yPt)
            } as? ElementoPagina.Texto
            if (existente != null) {
                _ui.update {
                    it.copy(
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

        val color = _ui.value.aConfiguracionTrazo(colores).colorArgb
        _ui.update {
            it.copy(
                edicionTexto = EstadoEdicionTexto(
                    paginaIndice = paginaIndice,
                    capaIndice = capaIdx,
                    xPt = xPt,
                    yPt = yPt,
                    texto = "",
                    tamanoPt = 14f,
                    colorArgb = if (_ui.value.herramientaActiva == HerramientaEditor.HIGHLIGHTER) ConstantesXopp.COLOR_TINTA_NEGRA_ARGB else color,
                    fuente = "Sans",
                    elementoOriginalId = null,
                ),
            )
        }
    }

    fun actualizarBorradorTexto(transform: (EstadoEdicionTexto) -> EstadoEdicionTexto) {
        _ui.update { st -> st.edicionTexto?.let { st.copy(edicionTexto = transform(it)) } ?: st }
    }

    fun confirmarEdicionTexto() {
        val ed = _ui.value.edicionTexto ?: return
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(ed.paginaIndice) ?: return
        val capa = pagina.capas.getOrNull(ed.capaIndice) ?: pagina.asegurarCapaActiva()
        val contenido = ed.texto.trimEnd()
        _ui.update { st ->
            st.copy(
                edicionTexto = null,
                herramientaActiva = if (st.herramientaActiva == HerramientaEditor.TEXTO) HerramientaEditor.NINGUNA else st.herramientaActiva,
            )
        }

        if (ed.elementoOriginalId != null) {
            val idx = capa.elementos.indexOfFirst { it.id == ed.elementoOriginalId }
            val anterior = if (idx >= 0) capa.elementos[idx] else null
            if (anterior is ElementoPagina.Texto) {
                val cmd = if (contenido.isBlank()) {
                    ComandoDocumento.EliminarElemento(ed.paginaIndice, ed.capaIndice, anterior, idx)
                } else {
                    val nuevo = ElementoPagina.Texto(
                        x = ed.xPt,
                        y = ed.yPt,
                        font = ed.fuente,
                        size = ed.tamanoPt.coerceIn(6f, 96f),
                        colorArgb = ed.colorArgb,
                        contenido = contenido,
                        id = anterior.id,
                    )
                    ComandoDocumento.ReemplazarElemento(ed.paginaIndice, ed.capaIndice, anterior, nuevo)
                }
                val efecto = hist.ejecutar(doc, cmd)
                aplicarEfectoPostComando(doc, efecto, hist)
            }
        } else if (contenido.isNotBlank()) {
            val nuevo = ElementoPagina.Texto(
                x = ed.xPt,
                y = ed.yPt,
                font = ed.fuente,
                size = ed.tamanoPt.coerceIn(6f, 96f),
                colorArgb = ed.colorArgb,
                contenido = contenido,
            )
            val efecto = hist.ejecutar(doc, ComandoDocumento.AgregarElemento(ed.paginaIndice, ed.capaIndice, nuevo))
            aplicarEfectoPostComando(doc, efecto, hist)
        }
    }

    fun cancelarEdicionTexto() {
        _ui.update { st ->
            st.copy(
                edicionTexto = null,
                herramientaActiva = if (st.herramientaActiva == HerramientaEditor.TEXTO) HerramientaEditor.NINGUNA else st.herramientaActiva,
            )
        }
    }

    fun archivoPdfActual(): File? {
        val st = _ui.value
        val doc = st.documento ?: return null
        val xopp = st.archivoXopp ?: return null
        val pag = doc.paginas.getOrNull((st.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex))
        val fondoPdf = pag?.fondo as? FondoPagina.Pdf
        if (fondoPdf != null) {
            CodecXopp.resolverArchivoPdfAdjunto(xopp, fondoPdf)?.takeIf { it.isFile }?.let { return it }
        }
        val bg = repositorio.journal.rutas(doc.docId).archivoBgPdf
        return bg.takeIf { it.isFile }
    }

    private fun seleccionarTextoPdfEn(
        paginaIndice: Int,
        iniX: Float,
        iniY: Float,
        finX: Float,
        finY: Float,
        rectOpt: RectanguloPt?,
    ) {
        val doc = _ui.value.documento ?: return
        val pagina = doc.paginas.getOrNull(paginaIndice) ?: return
        val fondoPdf = pagina.fondo as? FondoPagina.Pdf ?: run {
            mostrarAvisoTemporal("Esta página no tiene PDF base")
            return
        }
        val xopp = _ui.value.archivoXopp ?: return
        val pdfFile = CodecXopp.resolverArchivoPdfAdjunto(xopp, fondoPdf)?.takeIf { it.isFile }
            ?: repositorio.journal.rutas(doc.docId).archivoBgPdf.takeIf { it.isFile }
            ?: run {
                mostrarAvisoTemporal("No se encontró el archivo PDF adjunto")
                return
            }

        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                val glifos = ExtractorTextoPdf.extraerGlifosPagina(app, pdfFile, fondoPdf.pageNo, pagina.width, pagina.height)
                if (rectOpt != null) {
                    ExtractorTextoPdf.seleccionarEnRectangulo(glifos, rectOpt)
                } else {
                    ExtractorTextoPdf.seleccionarLineal(glifos, iniX, iniY, finX, finY)
                }
            }
            if (res.texto.isBlank() || res.rectangulosPt.isEmpty()) {
                mostrarAvisoTemporal("Sin texto seleccionable en esa zona")
                deseleccionarTextoPdf()
            } else {
                val sel = SeleccionTextoPdfActiva(paginaIndice, res.texto, res.rectangulosPt)
                _ui.update { it.copy(seleccionTextoPdf = sel) }
                _overlays.update { it.copy(seleccionTextoPdf = sel) }
            }
        }
    }

    fun deseleccionarTextoPdf() {
        if (_ui.value.seleccionTextoPdf != null || _overlays.value.seleccionTextoPdf != null) {
            _ui.update { it.copy(seleccionTextoPdf = null) }
            _overlays.update { it.copy(seleccionTextoPdf = null) }
        }
    }

    fun copiarTextoPdfSeleccionado() {
        val sel = _ui.value.seleccionTextoPdf ?: return
        onCopiarTextoSistema?.invoke(sel.texto)
        mostrarAvisoTemporal("Texto copiado")
    }

    fun resaltarTextoPdfSeleccionado() {
        val sel = _ui.value.seleccionTextoPdf ?: return
        val st = _ui.value
        val colorArgb = (st.opacidadResaltador.coerceIn(40, 200) shl 24) or (st.colorResaltadorRgb and 0x00FFFFFF)
        val trazos = ExtractorTextoPdf.generarTrazosResaltado(sel.rectangulosPt, colorArgb)
        insertarTrazosAtomicos(sel.paginaIndice, trazos)
        deseleccionarTextoPdf()
        mostrarAvisoTemporal("Texto resaltado")
    }

    fun subrayarTextoPdfSeleccionado(colores: ColoresPapelCalmo) {
        val sel = _ui.value.seleccionTextoPdf ?: return
        val colorArgb = _ui.value.aConfiguracionTrazo(colores).colorArgb
        val trazos = ExtractorTextoPdf.generarTrazosSubrayado(sel.rectangulosPt, colorArgb)
        insertarTrazosAtomicos(sel.paginaIndice, trazos)
        deseleccionarTextoPdf()
        mostrarAvisoTemporal("Texto subrayado")
    }

    // --- Capas reales del documento (con Undo/Redo vía HistorialComandos) ---

    fun seleccionarCapa(indice: Int) {
        val doc = _ui.value.documento ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        val seguro = indice.coerceIn(0, pagina.capas.lastIndex)
        _ui.update {
            it.copy(
                capaActivaIndice = seguro,
                capasPagina = construirCapasUi(pagina, seguro),
            )
        }
    }

    fun agregarNuevaCapa() {
        agregarCapaEn(arriba = true)
    }

    fun agregarCapaEn(arriba: Boolean) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        val activa = _ui.value.capaActivaIndice.coerceIn(0, pagina.capas.lastIndex.coerceAtLeast(0))
        val nuevoIdx = if (arriba) (activa + 1).coerceAtMost(pagina.capas.size) else activa
        val nombre = "Capa ${pagina.capas.size + 1}"

        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.AgregarCapa(pagIdx, nuevoIdx, nombre, true),
        )
        aplicarEfectoPostComando(doc, efecto, hist, nuevaCapaActiva = nuevoIdx)
    }

    fun renombrarCapa(indice: Int, nuevoNombre: String) {
        val limpio = nuevoNombre.trim()
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        val capa = pagina.capas.getOrNull(indice) ?: return
        val nomFinal = limpio.ifBlank { "Capa ${indice + 1}" }
        if (nomFinal == capa.nombre) return
        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.ActualizarCapa(pagIdx, indice, capa.nombre, capa.visible, nomFinal, capa.visible),
        )
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    fun fusionarCapaAbajo(indice: Int) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        if (indice <= 0 || indice !in pagina.capas.indices) return
        val superior = pagina.capas[indice].copiarProfundo()
        val inferiorAntes = pagina.capas[indice - 1].elementos.map { it.copiarProfundo() }
        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.FusionarCapaAbajo(pagIdx, indice, superior, inferiorAntes),
        )
        aplicarEfectoPostComando(doc, efecto, hist, nuevaCapaActiva = indice - 1)
    }

    fun eliminarCapa(indice: Int) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        if (pagina.capas.size <= 1 || indice !in pagina.capas.indices) {
            mostrarAvisoTemporal("Debe quedar al menos una capa")
            return
        }
        val copia = pagina.capas[indice].copiarProfundo()
        val efecto = hist.ejecutar(doc, ComandoDocumento.EliminarCapa(pagIdx, indice, copia))
        val nuevaActiva = (indice - 1).coerceAtLeast(0)
        aplicarEfectoPostComando(doc, efecto, hist, nuevaCapaActiva = nuevaActiva)
    }

    fun alternarOcultarFondo() {
        val nuevo = !_ui.value.ocultarFondo
        _ui.update { it.copy(ocultarFondo = nuevo) }
        _overlays.update { it.copy(ocultarFondo = nuevo) }
    }

    fun alternarRecolorearPdfNoche() {
        val nuevo = !_ui.value.recolorearPdfNoche
        Envio.prefs(app).edit().putBoolean(PREF_RECOLOREAR_PDF_NOCHE, nuevo).apply()
        _ui.update { it.copy(recolorearPdfNoche = nuevo) }
        _overlays.update { it.copy(recolorearPdfNoche = nuevo) }
    }

    fun alternarVisibilidadCapa(indice: Int) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        val capa = pagina.capas.getOrNull(indice) ?: return
        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.ActualizarCapa(pagIdx, indice, capa.nombre, capa.visible, capa.nombre, !capa.visible),
        )
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    // --- Panel de páginas, reordenamiento y navegación anotada (`F4.5`) ---

    fun abrirPanelPaginas() {
        _ui.update { it.copy(popoverAbierto = PopoverEditor.NINGUNO, mostrarPanelPaginas = true) }
    }

    fun cerrarPanelPaginas() {
        _ui.update { it.copy(mostrarPanelPaginas = false) }
    }

    fun establecerModoDisposicionPaginas(modo: ModoDisposicionPaginas) {
        _ui.update { it.copy(modoDisposicionPaginas = modo) }
        onCambiarDisposicionLienzo?.invoke(modo)
    }

    fun reordenarPagina(origen: Int, destino: Int) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        if (origen !in doc.paginas.indices) return
        val destVal = destino.coerceIn(0, doc.paginas.lastIndex)
        if (origen == destVal) return
        deseleccionarSeleccionActiva()
        deseleccionarImagen()
        val efecto = hist.ejecutar(doc, ComandoDocumento.ReordenarPagina(origen, destVal))
        aplicarEfectoPostComando(doc, efecto, hist, navegarAPagina = destVal)
    }

    fun irAPaginaAnotada(direccion: Int) {
        val doc = _ui.value.documento ?: return
        val actual = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        var i = actual + direccion
        while (i in doc.paginas.indices) {
            val tieneAnotaciones = doc.paginas[i].capas.any { it.elementos.isNotEmpty() }
            if (tieneAnotaciones) {
                onIrAPaginaLienzo?.invoke(i)
                return
            }
            i += direccion
        }
        mostrarAvisoTemporal(if (direccion > 0) "No hay más páginas anotadas" else "No hay páginas anotadas anteriores")
    }

    // --- Gestión y configuración de páginas (`F3.6`) ---

    fun abrirHojaPagina() {
        _ui.update {
            it.copy(
                popoverAbierto = PopoverEditor.NINGUNO,
                mostrarHojaPagina = true,
            )
        }
    }

    fun cerrarHojaPagina() {
        _ui.update { it.copy(mostrarHojaPagina = false) }
    }

    fun alternarAutoAgregarPaginaFinal() {
        val nuevo = !_ui.value.autoAgregarPaginaFinal
        Envio.prefs(app).edit().putBoolean(PREF_AUTO_AGREGAR_PAGINA_FINAL, nuevo).apply()
        _ui.update { it.copy(autoAgregarPaginaFinal = nuevo) }
    }

    fun agregarPaginaAntes() {
        val doc = _ui.value.documento ?: return
        val idxActual = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        insertarPaginaEn(idxActual, crearPaginaNuevaBasadaEn(doc.paginas[idxActual]), navegarA = idxActual)
    }

    fun agregarPaginaDespues() {
        val doc = _ui.value.documento ?: return
        val idxActual = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val destino = idxActual + 1
        insertarPaginaEn(destino, crearPaginaNuevaBasadaEn(doc.paginas[idxActual]), navegarA = destino)
    }

    fun agregarPaginaAlFinal() {
        val doc = _ui.value.documento ?: return
        val ultima = doc.paginas.lastOrNull()
        val destino = doc.paginas.size
        insertarPaginaEn(destino, crearPaginaNuevaBasadaEn(ultima), navegarA = destino)
    }

    fun duplicarPaginaActual() {
        val doc = _ui.value.documento ?: return
        val idxActual = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val copia = doc.paginas[idxActual].copiarProfundo()
        // Asignar nuevos IDs a todos los elementos copiados para evitar colisiones en IndiceEspacial
        for (capa in copia.capas) {
            for (i in capa.elementos.indices) {
                capa.elementos[i] = clonarElementoConNuevoId(capa.elementos[i])
            }
        }
        val destino = idxActual + 1
        insertarPaginaEn(destino, copia, navegarA = destino)
    }

    fun eliminarPaginaActual() {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        if (doc.paginas.size <= 1) {
            mostrarAvisoTemporal("El cuaderno debe conservar al menos una página")
            return
        }
        val idxActual = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val copia = doc.paginas[idxActual].copiarProfundo()
        deseleccionarImagen()
        val efecto = hist.ejecutar(doc, ComandoDocumento.EliminarPagina(idxActual, copia))
        aplicarEfectoPostComando(doc, efecto, hist, navegarAPagina = efecto.paginaAfectada)
        cerrarHojaPagina()
        mostrarAvisoTemporal("Página eliminada")
    }

    fun actualizarConfiguracionPagina(
        widthPt: Float,
        heightPt: Float,
        fondoNuevo: FondoPagina.Solido,
        aplicarATodas: Boolean,
    ) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val idxActual = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)

        val comando: ComandoDocumento = if (!aplicarATodas) {
            val pag = doc.paginas[idxActual]
            ComandoDocumento.ActualizarPagina(
                indice = idxActual,
                widthAnterior = pag.width,
                heightAnterior = pag.height,
                fondoAnterior = pag.fondo.copiarProfundo(),
                widthNuevo = widthPt,
                heightNuevo = heightPt,
                fondoNuevo = fondoNuevo.copiarProfundo(),
            )
        } else {
            val cambios = doc.paginas.mapIndexedNotNull { i, pag ->
                if (pag.fondo is FondoPagina.Pdf) {
                    null
                } else {
                    ComandoDocumento.ActualizarPagina(
                        indice = i,
                        widthAnterior = pag.width,
                        heightAnterior = pag.height,
                        fondoAnterior = pag.fondo.copiarProfundo(),
                        widthNuevo = widthPt,
                        heightNuevo = heightPt,
                        fondoNuevo = fondoNuevo.copiarProfundo(),
                    )
                }
            }
            if (cambios.isEmpty()) return
            ComandoDocumento.ActualizarMultiplesPaginas(cambios)
        }

        val efecto = hist.ejecutar(doc, comando)
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    private fun insertarPaginaEn(indice: Int, nueva: Pagina, navegarA: Int?) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        deseleccionarImagen()
        val efecto = hist.ejecutar(doc, ComandoDocumento.AgregarPagina(indice, nueva))
        aplicarEfectoPostComando(doc, efecto, hist, navegarAPagina = navegarA)
        cerrarHojaPagina()
    }

    private fun crearPaginaNuevaBasadaEn(referencia: Pagina?): Pagina {
        if (referencia == null) return Pagina()
        val fondoBase = when (val f = referencia.fondo) {
            is FondoPagina.Solido -> f.copiarProfundo()
            is FondoPagina.Pdf -> FondoPagina.Solido(
                estilo = EstiloFondoSolido.GRAPH,
                config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
            )
            else -> FondoPagina.Solido(estilo = EstiloFondoSolido.PLAIN)
        }
        return Pagina(
            width = referencia.width,
            height = referencia.height,
            fondo = fondoBase,
            capas = mutableListOf(Capa()),
        )
    }

    private fun clonarElementoConNuevoId(el: ElementoPagina): ElementoPagina {
        val nuevoId = com.conexion.apuntes.documento.GeneradorIds.siguienteElementoId()
        return when (el) {
            is ElementoPagina.Trazo -> ElementoPagina.Trazo(
                tool = el.tool,
                colorArgb = el.colorArgb,
                anchoBase = el.anchoBase,
                presiones = el.presiones?.copyOf(),
                puntos = el.puntos.copyOf(),
                estiloLinea = el.estiloLinea,
                capStyle = el.capStyle,
                rellenoAlpha = el.rellenoAlpha,
                audioFn = el.audioFn,
                audioTs = el.audioTs,
                patronLineaPersonalizado = el.patronLineaPersonalizado,
                id = nuevoId,
            )
            is ElementoPagina.Imagen -> ElementoPagina.Imagen(
                left = el.left,
                top = el.top,
                right = el.right,
                bottom = el.bottom,
                pngBytes = el.pngBytes.copyOf(),
                id = nuevoId,
            )
            is ElementoPagina.Texto -> el.copy(id = nuevoId)
            is ElementoPagina.TexImage -> ElementoPagina.TexImage(
                left = el.left,
                top = el.top,
                right = el.right,
                bottom = el.bottom,
                latexText = el.latexText,
                previewBytes = el.previewBytes.copyOf(),
                id = nuevoId,
            )
        }
    }

    // --- Inserción, movimiento y redimensionamiento de imágenes `<image>` (`F3.6`) ---

    fun insertarImagenDesdeUri(uri: Uri) {
        val doc = _ui.value.documento ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val capaIdx = _ui.value.capaActivaIndice.coerceIn(0, doc.paginas[pagIdx].capas.lastIndex.coerceAtLeast(0))

        cerrarPopovers()
        viewModelScope.launch {
            val decodificada = withContext(Dispatchers.IO) {
                decodificarUriAPng(app, uri)
            }
            if (decodificada == null) {
                mostrarAvisoTemporal("No se pudo leer la imagen seleccionada")
                return@launch
            }
            val (pngBytes, anchoPx, altoPx) = decodificada
            insertarImagenPng(pagIdx, capaIdx, pngBytes, anchoPx, altoPx)
        }
    }

    fun insertarImagenPng(
        paginaIndice: Int,
        capaIndice: Int,
        pngBytes: ByteArray,
        anchoPx: Int,
        altoPx: Int,
    ) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagina = doc.paginas.getOrNull(paginaIndice) ?: return
        if (pagina.capas.isEmpty()) pagina.asegurarCapaActiva()
        val capaSegura = capaIndice.coerceIn(0, pagina.capas.lastIndex)

        val rect = calcularRectImagenInicialPt(pagina.width, pagina.height, anchoPx, altoPx)
        val imagen = ElementoPagina.Imagen(
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            pngBytes = pngBytes,
        )
        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.AgregarElemento(paginaIndice, capaSegura, imagen),
        )
        aplicarEfectoPostComando(doc, efecto, hist)
        _ui.update { it.copy(imagenSeleccionadaId = imagen.id) }
        onSeleccionarImagenLienzo?.invoke(paginaIndice, capaSegura, imagen.id)
    }

    fun alSeleccionarImagenEnLienzo(imagenId: Long?) {
        _ui.update { it.copy(imagenSeleccionadaId = imagenId) }
    }

    fun deseleccionarImagen() {
        if (_ui.value.imagenSeleccionadaId != null) {
            _ui.update { it.copy(imagenSeleccionadaId = null) }
            onDeseleccionarImagenLienzo?.invoke()
        }
    }

    fun alTransformarImagen(
        paginaIndice: Int,
        capaIndice: Int,
        anterior: ElementoPagina.Imagen,
        nuevo: ElementoPagina.Imagen,
    ) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.ReemplazarElemento(paginaIndice, capaIndice, anterior, nuevo),
        )
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    fun eliminarImagenSeleccionada() {
        val imgId = _ui.value.imagenSeleccionadaId ?: return
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return

        for (pIdx in doc.paginas.indices) {
            val pag = doc.paginas[pIdx]
            for (cIdx in pag.capas.indices) {
                val capa = pag.capas[cIdx]
                val elIdx = capa.elementos.indexOfFirst { it.id == imgId }
                if (elIdx >= 0) {
                    val elem = capa.elementos[elIdx]
                    deseleccionarImagen()
                    val efecto = hist.ejecutar(
                        doc,
                        ComandoDocumento.EliminarElemento(pIdx, cIdx, elem, elIdx),
                    )
                    aplicarEfectoPostComando(doc, efecto, hist)
                    return
                }
            }
        }
    }

    // --- Consolidación de trazos, borrador (3 modos) y Undo/Redo 150 pasos ---

    fun alConsolidarTrazo(paginaIndice: Int, capaIndice: Int, trazo: ElementoPagina.Trazo) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return

        val stAuto = _ui.value
        if (stAuto.herramientaActiva == HerramientaEditor.SHAPES && stAuto.formaActiva == ModoForma.AUTO_FORMAS) {
            val resAuto = MotorFormas.reconocerForma(
                puntosCrudos = trazo.puntos,
                tool = trazo.tool,
                colorArgb = trazo.colorArgb,
                anchoBasePt = trazo.anchoBase,
                estiloLinea = trazo.estiloLinea,
                rellenoAlpha = if (stAuto.rellenoFormaActivo) 64 else trazo.rellenoAlpha,
                imanCuadricula = stAuto.imanCuadricula,
                imanAngulos = stAuto.imanAngulos,
            )
            if (resAuto.tipo != TipoFormaReconocida.NINGUNA && resAuto.trazos.isNotEmpty()) {
                doc.paginas.getOrNull(paginaIndice)?.capas?.getOrNull(capaIndice)?.elementos
                    ?.removeAll { it.id == trazo.id }
                onReindexarPaginaLienzo?.invoke(paginaIndice)
                aplicarAutoFormaDesdeLienzo(paginaIndice, capaIndice, resAuto)
                onRefrescarPaginaLienzo?.invoke(paginaIndice)
                return
            }
        }

        val trazoFinal = if (controladorAudio.reloj.grabando) {
            val etiquetado = controladorAudio.reloj.etiquetarTrazo(trazo)
            val lista = doc.paginas.getOrNull(paginaIndice)?.capas?.getOrNull(capaIndice)?.elementos
            if (lista != null) {
                val idx = lista.indexOfFirst { it.id == trazo.id }
                if (idx >= 0) lista[idx] = etiquetado
            }
            etiquetado
        } else {
            trazo
        }

        hist.registrarAplicado(
            ComandoDocumento.AgregarElemento(
                paginaIndice = paginaIndice,
                capaIndice = capaIndice,
                elemento = trazoFinal,
            )
        )
        persistirOperacionesJournal(
            doc.docId,
            listOf(OperacionJournal.AgregarElemento(paginaIndice, capaIndice, trazoFinal)),
        )

        // emptyLastPageAppend: al escribir en el 30% inferior de la última página, añadir nueva hoja automáticamente
        val st = _ui.value
        val pagina = doc.paginas.getOrNull(paginaIndice)
        if (
            st.autoAgregarPaginaFinal &&
            pagina != null &&
            paginaIndice == doc.paginas.lastIndex &&
            trazo.boundingBox().bottom >= pagina.height * UMBRAL_AUTO_PAGINA_FINAL
        ) {
            val nuevaPag = crearPaginaNuevaBasadaEn(pagina)
            val nuevoIdx = doc.paginas.size
            val efectoPag = hist.ejecutar(doc, ComandoDocumento.AgregarPagina(nuevoIdx, nuevaPag))
            aplicarEfectoPostComando(doc, efectoPag, hist, navegarAPagina = null)
            return
        }

        refrescarEstadoHistorialYCapas(doc, hist)
    }

    /** Registra un barrido atómico de borrador (`deleteStroke` o `standard` splitting) en Undo/Redo y journal. */
    fun alFinalizarBorrado(lote: LoteBorradoFinalizado) {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return

        hist.registrarAplicado(
            ComandoDocumento.ModificarLoteElementos(
                paginaIndice = lote.paginaIndice,
                capaIndice = lote.capaIndice,
                eliminados = lote.eliminados,
                agregados = lote.agregados,
                regionSuciaPt = lote.regionSuciaPt,
            )
        )
        val elementosCapa = doc.paginas.getOrNull(lote.paginaIndice)
            ?.capas?.getOrNull(lote.capaIndice)
            ?.elementos?.toList()
        if (elementosCapa != null) {
            persistirOperacionesJournal(
                doc.docId,
                listOf(OperacionJournal.ReemplazarCapa(lote.paginaIndice, lote.capaIndice, elementosCapa)),
            )
        }
        refrescarEstadoHistorialYCapas(doc, hist)
    }

    fun deshacer() {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        deseleccionarSeleccionActiva()
        val efecto = hist.deshacer(doc) ?: return
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    fun rehacer() {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        deseleccionarSeleccionActiva()
        val efecto = hist.rehacer(doc) ?: return
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    private fun aplicarEfectoPostComando(
        doc: Documento,
        efecto: EfectoComando,
        hist: HistorialComandos,
        nuevaCapaActiva: Int? = null,
        navegarAPagina: Int? = null,
    ) {
        val paginaAfectada = efecto.paginaAfectada
        val regionSucia = efecto.regionSuciaPt
        if (efecto.requiereReconstruirLayout) {
            val pagModificada = if (efecto.requiereInvalidarTodasLasPaginas) null else paginaAfectada
            onReconstruirLayoutLienzo?.invoke(pagModificada, navegarAPagina)
        } else if (paginaAfectada != null) {
            if (efecto.requiereReindexarPagina) {
                onReindexarPaginaLienzo?.invoke(paginaAfectada)
            }
            if (regionSucia != null) {
                onRefrescarRegionLienzo?.invoke(paginaAfectada, regionSucia)
            } else {
                onRefrescarPaginaLienzo?.invoke(paginaAfectada)
            }
        }
        if (efecto.operacionesJournal.isNotEmpty()) {
            persistirOperacionesJournal(doc.docId, efecto.operacionesJournal)
        }
        refrescarEstadoHistorialYCapas(doc, hist, nuevaCapaActiva, navegarAPagina)
        refrescarAudiosDelDocumento(doc)
    }

    private fun persistirOperacionesJournal(docId: String, ops: List<OperacionJournal>) {
        if (ops.isEmpty()) return
        escritorJournal.encolar(docId, ops)
        if (!_ui.value.cambiosLocalesSinSync) {
            _ui.update { it.copy(cambiosLocalesSinSync = true) }
            refrescarPreferenciasYSync()
        }
        if (escritorJournal.operacionesSinCompilar(docId) >= UMBRAL_COMPACTACION_SESION_LARGA) {
            programarCompactacionPorInactividad(docId)
        }
    }

    private fun programarCompactacionPorInactividad(docId: String) {
        jobCompactacionLarga?.cancel()
        jobCompactacionLarga = viewModelScope.launch {
            delay(INACTIVIDAD_COMPACTACION_MS)
            val st = _ui.value
            val doc = st.documento ?: return@launch
            if (doc.docId == docId && escritorJournal.requiereCompilacion(docId)) {
                compilarDocumentoEnSegundoPlano(doc, st.paginaActual, forzar = false)
            }
        }
    }

    /**
     * Ciclo de vida (`ON_PAUSE` / volver a Biblioteca / abrir Transferencia):
     * 1. Vacía de forma síncrona y ultrarrápida (`< 2 ms`) cualquier operación debounced al `journal.bin`.
     * 2. Si hubo ediciones o cambio de página, compila en segundo plano `doc.xopp` + `preview.png` real
     *    y actualiza SQLite + miniaturas sin bloquear la transición de pantalla.
     */
    fun alPausarEditor(onCompilado: (() -> Unit)? = null) {
        jobCompactacionLarga?.cancel()
        val st = _ui.value
        val doc = st.documento
        if (doc == null) {
            onCompilado?.invoke()
            return
        }
        val docId = doc.docId
        escritorJournal.vaciarSincrono(docId, forzarDisco = false)

        val paginaCambio = paginaCompiladaPorDoc[docId] != null &&
            paginaCompiladaPorDoc[docId] != st.paginaActual
        val necesitaCompilar = escritorJournal.requiereCompilacion(docId) || paginaCambio

        if (necesitaCompilar) {
            compilarDocumentoEnSegundoPlano(
                doc = doc,
                paginaActual = st.paginaActual,
                forzar = false,
                onCompilado = onCompilado,
            )
        } else {
            onCompilado?.invoke()
        }
    }

    private fun compilarDocumentoEnSegundoPlano(
        doc: Documento,
        paginaActual: Int,
        forzar: Boolean,
        onCompilado: (() -> Unit)? = null,
    ) {
        val docId = doc.docId
        if (!forzar && !escritorJournal.requiereCompilacion(docId) && paginaCompiladaPorDoc[docId] == paginaActual) {
            onCompilado?.invoke()
            return
        }
        val snapshot = doc.copiarSnapshotLigero()
        val genSnapshot = escritorJournal.generacionActual(docId)
        paginaCompiladaPorDoc[docId] = paginaActual

        val futuro = compiladorExecutor.submit {
            val resultado = try {
                repositorio.compilarCuadernoDesdeSnapshot(
                    snapshotDocumento = snapshot,
                    paginaActual = paginaActual,
                    escritorJournal = escritorJournal,
                    generacionSnapshot = genSnapshot,
                    marcarLocalSiEstabaSincronizado = true,
                )
            } catch (_: Throwable) {
                null
            }
            mainHandler.post {
                if (resultado != null) {
                    aplicarResultadoCompilacionEnUi(resultado)
                }
                onCompilado?.invoke()
            }
        }
        compilacionesActivas[docId] = futuro
    }

    private fun aplicarResultadoCompilacionEnUi(res: ResultadoCompilacionCuaderno) {
        val nuevaRutaPreview = res.archivoPreview?.absolutePath
        _ui.update { st ->
            st.copy(
                pestanasAbiertas = st.pestanasAbiertas.map { tab ->
                    if (tab.docId == res.docId) {
                        tab.copy(
                            paginas = res.paginas,
                            tipoPapel = res.estiloPapel,
                            formatoCorto = if (res.tienePdfFondo) "PDF" else ".xopp",
                            rutaPreview = nuevaRutaPreview?.takeIf { it.isNotBlank() } ?: tab.rutaPreview,
                            modificadoMs = res.modificadoMs,
                        )
                    } else {
                        tab
                    }
                },
            )
        }
    }

    private fun esperarCompilacionSiActiva(docId: String) {
        val futuro = compilacionesActivas[docId] ?: return
        if (futuro.isDone) {
            compilacionesActivas.remove(docId, futuro)
            return
        }
        try {
            futuro.get(5_000L, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
        } finally {
            compilacionesActivas.remove(docId, futuro)
        }
    }

    override fun onCleared() {
        jobTickerAudio?.cancel()
        controladorAudio.close()
        jobCompactacionLarga?.cancel()
        escritorJournal.vaciarTodosSincrono(forzarDisco = false)
        val st = _ui.value
        val doc = st.documento
        if (doc != null && escritorJournal.requiereCompilacion(doc.docId)) {
            val snapshot = doc.copiarSnapshotLigero()
            val genSnapshot = escritorJournal.generacionActual(doc.docId)
            val pagActual = st.paginaActual
            compiladorExecutor.execute {
                try {
                    repositorio.compilarCuadernoDesdeSnapshot(
                        snapshotDocumento = snapshot,
                        paginaActual = pagActual,
                        escritorJournal = escritorJournal,
                        generacionSnapshot = genSnapshot,
                        marcarLocalSiEstabaSincronizado = true,
                    )
                } catch (_: Throwable) {
                } finally {
                    escritorJournal.close()
                }
            }
        } else {
            compiladorExecutor.execute { escritorJournal.close() }
        }
        compiladorExecutor.shutdown()
        super.onCleared()
    }

    private fun refrescarEstadoHistorialYCapas(
        doc: Documento,
        hist: HistorialComandos,
        capaForzada: Int? = null,
        paginaForzadaCeroBased: Int? = null,
    ) {
        _ui.update { st ->
            val total = doc.cantidadPaginas.coerceAtLeast(1)
            val pagUnoBased = if (paginaForzadaCeroBased != null) {
                (paginaForzadaCeroBased + 1).coerceIn(1, total)
            } else {
                st.paginaActual.coerceIn(1, total)
            }
            val pagIdx = (pagUnoBased - 1).coerceIn(0, doc.paginas.lastIndex)
            val pagina = doc.paginas.getOrNull(pagIdx)
            val maxCapa = (pagina?.capas?.lastIndex ?: 0).coerceAtLeast(0)
            val capaAct = (capaForzada ?: st.capaActivaIndice).coerceIn(0, maxCapa)
            st.copy(
                totalPaginas = total,
                paginaActual = pagUnoBased,
                capaActivaIndice = capaAct,
                capasPagina = construirCapasUi(pagina, capaAct),
                descripcionFondoPagina = descripcionFondoDe(pagina?.fondo),
                puedeDeshacer = hist.puedeDeshacer,
                puedeRehacer = hist.puedeRehacer,
                pestanasAbiertas = st.pestanasAbiertas.map { tab ->
                    if (tab.docId == st.docActivoId) tab.copy(paginaActual = pagUnoBased, paginas = total) else tab
                },
            )
        }
    }

    // --- Sincronización 1-toque desde el popover derecho (`F3.8`) ---

    fun sincronizarDocumentoActual() {
        val stActual = _ui.value
        val doc = stActual.documento ?: return
        if (stActual.estadoSync == EstadoIndicadorSync.SINCRONIZANDO) return
        // Finalizar grabación en curso antes de sincronizar para que el .m4a quede cerrado y completo (`F5.A11`)
        if (controladorAudio.reloj.grabando) {
            detenerGrabacionAudio()
        }

        val docId = doc.docId
        val pagActual = stActual.paginaActual
        escritorJournal.vaciarSincrono(docId, forzarDisco = false)
        val snapshot = doc.copiarSnapshotLigero()
        val genSnapshot = escritorJournal.generacionActual(docId)
        paginaCompiladaPorDoc[docId] = pagActual

        _ui.update {
            it.copy(
                estadoSync = EstadoIndicadorSync.SINCRONIZANDO,
                etiquetaEstadoSync = "Sincronizando…",
            )
        }

        viewModelScope.launch {
            val resSync = withContext(Dispatchers.IO) {
                val futuro = compiladorExecutor.submit(
                    Callable {
                        try {
                            val hayDestinos = Envio.destinos(app).isNotEmpty()
                            if (!hayDestinos) {
                                val comp = repositorio.compilarCuadernoDesdeSnapshot(
                                    snapshotDocumento = snapshot,
                                    paginaActual = pagActual,
                                    escritorJournal = escritorJournal,
                                    generacionSnapshot = genSnapshot,
                                    marcarLocalSiEstabaSincronizado = false,
                                )
                                val rutas = repositorio.journal.rutas(docId)
                                val archivoPdf = File(rutas.directorio, "doc.pdf")
                                ExportadorPdf.exportarDocumento(
                                    context = app,
                                    documento = snapshot,
                                    salidaPdf = archivoPdf,
                                    archivoBgPdf = rutas.archivoBgPdf.takeIf { it.isFile },
                                    archivoXoppReferencia = rutas.archivoXopp,
                                )
                                ResultadoSyncEditor(
                                    compilado = comp,
                                    mensaje = "Guardado local (.xopp + PDF). Configura PC o Drive en Ajustes.",
                                    todosEntregados = false,
                                )
                            } else {
                                val (comp, envioRes) = repositorio.sincronizarCuadernoDesdeSnapshot(
                                    snapshotDocumento = snapshot,
                                    paginaActual = pagActual,
                                    escritorJournal = escritorJournal,
                                    generacionSnapshot = genSnapshot,
                                )
                                val ok = envioRes.falta.isEmpty() && Envio.pendientesDeDoc(app, docId) == 0
                                ResultadoSyncEditor(
                                    compilado = comp,
                                    mensaje = envioRes.resumen(),
                                    todosEntregados = ok,
                                )
                            }
                        } catch (e: Exception) {
                            ResultadoSyncEditor(
                                compilado = null,
                                mensaje = "Error al sincronizar: ${e.message}",
                                todosEntregados = false,
                            )
                        }
                    },
                )
                compilacionesActivas[docId] = futuro
                try {
                    futuro.get()
                } finally {
                    compilacionesActivas.remove(docId, futuro)
                }
            }

            resSync.compilado?.let { aplicarResultadoCompilacionEnUi(it) }
            val pendientes = withContext(Dispatchers.IO) { Envio.pendientes(app) }
            _ui.update {
                it.copy(
                    estadoSync = if (pendientes > 0 || !resSync.todosEntregados && Envio.destinos(app).isNotEmpty()) {
                        EstadoIndicadorSync.PENDIENTE
                    } else {
                        EstadoIndicadorSync.AL_DIA
                    },
                    cambiosLocalesSinSync = !resSync.todosEntregados && Envio.destinos(app).isNotEmpty(),
                    popoverAbierto = PopoverEditor.NINGUNO,
                )
            }
            refrescarPreferenciasYSync()
            mostrarAvisoTemporal(resSync.mensaje)
        }
    }

    private data class ResultadoSyncEditor(
        val compilado: ResultadoCompilacionCuaderno?,
        val mensaje: String,
        val todosEntregados: Boolean,
    )

    private fun unirRectsNulable(a: RectanguloPt?, b: RectanguloPt): RectanguloPt =
        if (a == null) b else RectanguloPt(
            left = min(a.left, b.left),
            top = min(a.top, b.top),
            right = max(a.right, b.right),
            bottom = max(a.bottom, b.bottom),
        )

    private fun mostrarAvisoTemporal(texto: String) {
        _ui.update { it.copy(avisoTransitorio = texto) }
        viewModelScope.launch {
            delay(2400L)
            _ui.update { st -> if (st.avisoTransitorio == texto) st.copy(avisoTransitorio = null) else st }
        }
    }

    // --- Helpers internos ---

    private fun actualizarListaPestanas(
        existentes: List<PestanaDocumentoUi>,
        todosLocales: List<RegistroCuaderno>,
        docAbierto: Documento,
    ): List<PestanaDocumentoUi> {
        val regMapa = todosLocales.associateBy { it.docId }
        val limpia = existentes.mapNotNull { tab ->
            val reg = regMapa[tab.docId]
            if (reg != null) registroAPestana(reg).copy(paginaActual = tab.paginaActual)
            else if (tab.docId == docAbierto.docId) tab
            else null
        }.toMutableList()

        val regActivo = regMapa[docAbierto.docId]
        val pestanaNueva = if (regActivo != null) {
            registroAPestana(regActivo).copy(paginas = docAbierto.cantidadPaginas.coerceAtLeast(1))
        } else {
            val estilo = when (val f = docAbierto.paginas.firstOrNull()?.fondo) {
                is FondoPagina.Solido -> f.estilo.valorXopp
                is FondoPagina.Pdf -> "pdf"
                else -> "plain"
            }
            PestanaDocumentoUi(
                docId = docAbierto.docId,
                titulo = docAbierto.titulo,
                materiaCorta = ColoresMaterias.etiquetaCorta(docAbierto.materiaCorta, docAbierto.materiaCorta),
                color = ColoresMaterias.colorDe(
                    claveONombre = docAbierto.materiaCorta,
                    colorPersonalizadoArgb = GestorMaterias.colorPersonalizadoDe(
                        app,
                        docAbierto.materiaCorta,
                        docAbierto.materiaCorta,
                    ),
                ),
                paginaActual = 1,
                paginas = docAbierto.cantidadPaginas.coerceAtLeast(1),
                formatoCorto = if (estilo == "pdf") "PDF" else ".xopp",
                tipoPapel = estilo,
                rutaPreview = repositorio.journal.rutas(docAbierto.docId).archivoPreview.absolutePath,
                modificadoMs = docAbierto.modificadoUtc,
            )
        }

        val idx = limpia.indexOfFirst { it.docId == docAbierto.docId }
        if (idx >= 0) {
            limpia[idx] = pestanaNueva.copy(paginaActual = limpia[idx].paginaActual.coerceIn(1, pestanaNueva.paginas))
        } else {
            limpia.add(pestanaNueva)
        }
        return limpia
    }

    private fun registroAPestana(r: RegistroCuaderno): PestanaDocumentoUi = PestanaDocumentoUi(
        docId = r.docId,
        titulo = r.titulo,
        materiaCorta = ColoresMaterias.etiquetaCorta(r.materiaNombre, r.materiaCorta),
        color = ColoresMaterias.colorDe(
            claveONombre = r.materiaCorta.ifBlank { r.materiaNombre },
            colorPersonalizadoArgb = GestorMaterias.colorPersonalizadoDe(app, r.materiaNombre, r.materiaCorta),
        ),
        paginaActual = r.paginaActual.coerceIn(1, r.paginas.coerceAtLeast(1)),
        paginas = r.paginas.coerceAtLeast(1),
        formatoCorto = if (r.tienePdfFondo) "PDF" else ".xopp",
        tipoPapel = r.estiloPapel,
        rutaPreview = r.rutaPreview,
        modificadoMs = r.modificadoMs,
    )

    private fun construirCapasUi(pagina: com.conexion.apuntes.documento.Pagina?, activa: Int): List<CapaEditorUi> {
        if (pagina == null || pagina.capas.isEmpty()) {
            return listOf(CapaEditorUi(0, "Capa 1", true, true, 0))
        }
        return pagina.capas.indices.reversed().map { idx ->
            val capa = pagina.capas[idx]
            CapaEditorUi(
                indice = idx,
                nombre = capa.nombre?.takeIf { it.isNotBlank() } ?: "Capa ${idx + 1}",
                visible = capa.visible,
                esActiva = idx == activa,
                elementos = capa.elementos.size,
            )
        }
    }

    private fun descripcionFondoDe(fondo: FondoPagina?): String = when (fondo) {
        is FondoPagina.Solido -> fondo.estilo.valorXopp
        is FondoPagina.Pdf -> "PDF p.${fondo.pageNo}"
        is FondoPagina.Imagen -> "imagen"
        null -> "graph"
    }

    companion object {
        const val PREF_AUTO_AGREGAR_PAGINA_FINAL = "editor_auto_agregar_pagina_final"
        const val PREF_RECOLOREAR_PDF_NOCHE = "editor_recolorear_pdf_noche"
        const val UMBRAL_AUTO_PAGINA_FINAL = 0.70f
        private const val MAX_LADO_IMAGEN_PX = 2400
        private const val UMBRAL_COMPACTACION_SESION_LARGA = 200
        private const val INACTIVIDAD_COMPACTACION_MS = 3_500L

        /**
         * Lógica pura JVM del botón **Reglas** (`F5.A1`, paridad 1:1 con herramientas y Windows):
         * - Con regla activa y popover abierto (2.º toque) → quita la regla y cierra el popover.
         * - En cualquier otro caso → alterna `PopoverEditor.RULES` conservando el instrumento.
         */
        fun resolverSiguienteEstadoReglas(
            instrumentoActual: InstrumentoActivo,
            popoverActual: PopoverEditor,
        ): Pair<InstrumentoActivo, PopoverEditor> {
            return if (instrumentoActual != InstrumentoActivo.NINGUNO && popoverActual == PopoverEditor.RULES) {
                InstrumentoActivo.NINGUNO to PopoverEditor.NINGUNO
            } else {
                val nuevoPop = if (popoverActual == PopoverEditor.RULES) PopoverEditor.NINGUNO else PopoverEditor.RULES
                instrumentoActual to nuevoPop
            }
        }

        /**
         * Hit-test puro JVM de la caja de selección alineado exactamente en `dp` con `VistaLienzo.kt`
         * (`sT - 26f * densidad` para `ROTAR`, radio de esquinas acotado para cuadros de texto pequeños
         * y prioridad cómoda al interior `CUERPO` para mover con lápiz sin rotar/escalar por error, `F5.A3`).
         */
        fun calcularZonaSeleccion(
            cajaPt: RectanguloPt,
            xPt: Float,
            yPt: Float,
            escalaPxPorPt: Float,
            densidad: Float = 1.8f,
        ): ZonaManijaSeleccion {
            val esc = escalaPxPorPt.coerceAtLeast(0.25f)
            val dens = densidad.coerceAtLeast(0.75f)
            val sL = cajaPt.left * esc
            val sT = cajaPt.top * esc
            val sR = cajaPt.right * esc
            val sB = cajaPt.bottom * esc
            val px = xPt * esc
            val py = yPt * esc
            val anchoPx = (sR - sL).coerceAtLeast(1f)
            val altoPx = (sB - sT).coerceAtLeast(1f)

            // 1. Manija superior circular `↻` (dibujada en `sT - 26dp`): jamás puede invadir el borde/interior
            val rotX = (sL + sR) * 0.5f
            val rotY = sT - 26f * dens
            val radioRotarPx = 18f * dens
            if (py < sT - 4f * dens && hypot(px - rotX, py - rotY) <= radioRotarPx) {
                return ZonaManijaSeleccion.ROTAR
            }

            // 2. En cajas muy estrechas (ej. cuadro de texto de 1 línea), reservar el núcleo interior para mover (`CUERPO`)
            if (min(anchoPx, altoPx) < 34f * dens) {
                val margenX = anchoPx * 0.22f
                val margenY = altoPx * 0.20f
                if (px in (sL + margenX)..(sR - margenX) && py in (sT + margenY)..(sB - margenY)) {
                    return ZonaManijaSeleccion.CUERPO
                }
            }

            // 3. Esquinas de escala (acotadas al tamaño de la caja para no tragarse el centro)
            val radioEsquinaPx = min(16f * dens, max(7f * dens, min(anchoPx, altoPx) * 0.28f))
            if (hypot(px - sL, py - sT) <= radioEsquinaPx) return ZonaManijaSeleccion.ESQUINA_NO
            if (hypot(px - sR, py - sT) <= radioEsquinaPx) return ZonaManijaSeleccion.ESQUINA_NE
            if (hypot(px - sL, py - sB) <= radioEsquinaPx) return ZonaManijaSeleccion.ESQUINA_SO
            if (hypot(px - sR, py - sB) <= radioEsquinaPx) return ZonaManijaSeleccion.ESQUINA_SE

            // 4. Cuerpo interior con ligero acolchado exterior (`8dp`)
            val padPx = 8f * dens
            if (px in (sL - padPx)..(sR + padPx) && py in (sT - padPx)..(sB + padPx)) {
                return ZonaManijaSeleccion.CUERPO
            }
            return ZonaManijaSeleccion.NINGUNA
        }

        /**
         * Calcula un rectángulo centrado sobre la página `(anchoPagPt × altoPagPt)` conservando
         * exactamente la relación de aspecto `(anchoPx / altoPx)` de la imagen.
         */
        fun calcularRectImagenInicialPt(
            anchoPagPt: Float,
            altoPagPt: Float,
            anchoPx: Int,
            altoPx: Int,
        ): RectanguloPt {
            val ratio = (anchoPx.coerceAtLeast(1).toFloat() / altoPx.coerceAtLeast(1).toFloat())
                .coerceIn(0.1f, 10f)
            val maxW = anchoPagPt * 0.58f
            val maxH = altoPagPt * 0.48f
            var w = maxW
            var h = w / ratio
            if (h > maxH) {
                h = maxH
                w = h * ratio
            }
            w = w.coerceIn(36f, anchoPagPt - 24f)
            h = h.coerceIn(36f, altoPagPt - 24f)
            val left = ((anchoPagPt - w) * 0.5f).coerceAtLeast(12f)
            val top = ((altoPagPt - h) * 0.5f).coerceAtLeast(12f)
            return RectanguloPt(left, top, left + w, top + h)
        }

        private fun decodificarUriAPng(context: Context, uri: Uri): Triple<ByteArray, Int, Int>? {
            return try {
                val cr = context.contentResolver
                val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, optsBounds) }
                if (optsBounds.outWidth <= 0 || optsBounds.outHeight <= 0) return null

                var sample = 1
                val maxDim = max(optsBounds.outWidth, optsBounds.outHeight)
                // Solo submuestrear si sigue quedando >= MAX_LADO_IMAGEN_PX (nunca partir a la mitad
                // imágenes de 2401–4799 px antes del reescalado suave filtrado).
                while (maxDim / (sample * 2) >= MAX_LADO_IMAGEN_PX) {
                    sample *= 2
                }
                val optsDecode = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inScaled = false
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                var bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, optsDecode) }
                    ?: return null

                // Aplicar orientación EXIF (fotos de cámara)
                val rotacion = try {
                    cr.openInputStream(uri)?.use { inp ->
                        when (ExifInterface(inp).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                            else -> 0f
                        }
                    } ?: 0f
                } catch (_: Throwable) {
                    0f
                }
                if (rotacion != 0f) {
                    val m = Matrix().apply { postRotate(rotacion) }
                    val rot = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                    if (rot !== bmp) bmp.recycle()
                    bmp = rot
                }

                // Escalar a <= MAX_LADO_IMAGEN_PX si sigue superando el límite
                val mayor = max(bmp.width, bmp.height)
                if (mayor > MAX_LADO_IMAGEN_PX) {
                    val f = MAX_LADO_IMAGEN_PX.toFloat() / mayor.toFloat()
                    val esc = Bitmap.createScaledBitmap(
                        bmp,
                        max(1, (bmp.width * f).toInt()),
                        max(1, (bmp.height * f).toInt()),
                        true,
                    )
                    if (esc !== bmp) bmp.recycle()
                    bmp = esc
                }

                val w = bmp.width
                val h = bmp.height
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                bmp.recycle()
                Triple(out.toByteArray(), w, h)
            } catch (_: Throwable) {
                null
            }
        }

        /** Paleta clásica exacta `xournal.gpl` de Xournal++ 1.3.8 (11 colores). */
        val PALETA_XOURNAL_GPL: List<Int> = listOf(
            0xFF000000.toInt(), // Black
            0xFF008000.toInt(), // Green
            0xFF00C0FF.toInt(), // Light Blue
            0xFF00FF00.toInt(), // Light Green
            0xFF3333CC.toInt(), // Blue
            0xFF808080.toInt(), // Gray
            0xFFFF0000.toInt(), // Red
            0xFFFF00FF.toInt(), // Magenta
            0xFFFF8000.toInt(), // Orange
            0xFFFFFF00.toInt(), // Yellow
            0xFFFFFFFF.toInt(), // White
        )

        /** Paleta moderna exacta `xournalpp.gpl` de Xournal++ 1.3.8 (11 colores). */
        val PALETA_XOURNALPP_GPL: List<Int> = listOf(
            0xFFFFE16B.toInt(), // Yellow
            0xFFFFA154.toInt(), // Orange
            0xFFCD9EF7.toInt(), // Purple
            0xFF9BDB4D.toInt(), // Light Green
            0xFF64BAFF.toInt(), // Light Blue
            0xFF808080.toInt(), // Gray
            0xFF3A9104.toInt(), // Dark Green
            0xFFED5353.toInt(), // Red
            0xFF002E99.toInt(), // Dark Blue
            0xFF000000.toInt(), // Black
            0xFFFFFFFF.toInt(), // White
        )

        /** Colores clásicos para resaltador (RGB 24-bit). */
        val COLORES_RESALTADOR_RGB: List<Int> = listOf(
            0xFFE16B, // Amarillo cálido
            0x9BDB4D, // Verde lima
            0x64BAFF, // Azul cielo
            0xFF8EC5, // Rosa suave
            0xFFA154, // Naranja pastel
        )

        /**
         * Calcula la posición `(leftPx, topPx)` exacta de la barra flotante invocada por «Punta quieta»
         * cumpliendo 1:1 `diseno/ESPECIFICACION_DISENO.md` §2.4 B.5.
         */
        fun calcularPosicionBarraFlotantePx(
            x0Px: Float,
            y0Px: Float,
            anchoPantallaPx: Float,
            altoPantallaPx: Float,
            anchoBarraPx: Float,
            altoBarraPx: Float,
            densidad: Float,
            statusBarPx: Float,
            navBarPx: Float,
        ): Pair<Float, Float> {
            val margenPx = 14f * densidad
            val offsetArribaPx = 22f * densidad
            val offsetAbajoPx = 24f * densidad
            val umbralSuperiorPx = statusBarPx + 136f * densidad
            val techoSeguroPx = statusBarPx + 64f * densidad
            val pisoSeguroPx = (altoPantallaPx - navBarPx - altoBarraPx - 18f * densidad).coerceAtLeast(techoSeguroPx)

            val maxLeft = (anchoPantallaPx - anchoBarraPx - margenPx).coerceAtLeast(margenPx)
            val left = (x0Px - anchoBarraPx * 0.5f).coerceIn(margenPx, maxLeft)

            val arriba = y0Px - altoBarraPx - offsetArribaPx
            val top = if (y0Px < umbralSuperiorPx || arriba < techoSeguroPx) {
                (y0Px + offsetAbajoPx).coerceIn(techoSeguroPx, pisoSeguroPx)
            } else {
                arriba.coerceIn(techoSeguroPx, pisoSeguroPx)
            }
            return left to top
        }
    }
}
