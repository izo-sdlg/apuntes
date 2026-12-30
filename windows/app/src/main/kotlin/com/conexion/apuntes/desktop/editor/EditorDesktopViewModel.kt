package com.conexion.apuntes.desktop.editor

import androidx.compose.ui.geometry.Rect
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
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.motor.CurvaPresionLapiz
import com.conexion.apuntes.motor.ElementoConPosicion
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.motor.IndiceEspacialDocumento
import com.conexion.apuntes.motor.SesionBorrado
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
    BOLIGRAFO("Bolígrafo"),
    RESALTADOR("Resaltador"),
    BORRADOR("Borrador"),
    MANO("Mano"),
}

enum class PopoverEditorDesktop {
    NINGUNO,
    DOCUMENTOS,
    CAPAS,
    BOLIGRAFO,
    RESALTADOR,
    BORRADOR,
    REGLAS,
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
    val configBotones: ConfigBotonesLapiz = ConfigBotonesLapiz(),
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

    /** Evita interceptar teclas simples (`1/2/3/E/H/Space`) cuando el usuario escribe en el menú Documentos. */
    fun puedeUsarAtajosTeclaSimple(): Boolean =
        _ui.value.popoverAbierto != PopoverEditorDesktop.DOCUMENTOS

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

    fun marcarRotacionPendiente() {
        rotacionPendiente = true
    }

    /** Aplica preferencias cargadas al iniciar la app (barra fijada y umbral «Punta quieta»). */
    fun aplicarPreferenciasIniciales(barraFijada: Boolean, umbralPuntaQuietaMs: Long) {
        gestorEntrada.barraFijada = barraFijada
        gestorEntrada.umbralPuntaQuietaMs = umbralPuntaQuietaMs
        _ui.update {
            it.copy(
                barraFijada = barraFijada,
                umbralPuntaQuietaMs = gestorEntrada.umbralPuntaQuietaMs,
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
                st.usarPresionBoligrafo,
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
        trazoHumedo = null
        sesionBorradoActiva = null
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
        val esBorrador = borradorRapido || st.herramienta == HerramientaEditorDesktop.BORRADOR
        val diametroPt = when {
            esBorrador -> st.grosorBorradorPt
            st.herramienta == HerramientaEditorDesktop.RESALTADOR -> st.grosorResaltadorPt
            else -> st.grosorBoligrafoPt
        }
        val radioPx = (diametroPt * 0.5f * pestanaActiva.camara.pxPorPt).coerceIn(3f, 64f)
        cursorLienzo = EstadoCursorLienzo(
            visible = visible && !estaSobreUiFlotante(xPx, yPx),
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
        deseleccionarImagen()
        val p = pestanaActiva
        val efecto = p.historial.deshacer(p.documento) ?: return
        aplicarEfecto(p, efecto)
    }

    override fun alRehacer() {
        deseleccionarImagen()
        val p = pestanaActiva
        val efecto = p.historial.rehacer(p.documento) ?: return
        aplicarEfecto(p, efecto)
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
        if (!intentarSeleccionarImagenEn(xPx, yPx) && imagenSeleccionada != null) {
            deseleccionarImagen()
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

    fun seleccionarHerramienta(h: HerramientaEditorDesktop) {
        val yaActiva = _ui.value.herramienta == h
        val popActual = _ui.value.popoverAbierto
        val popHerramienta = when (h) {
            HerramientaEditorDesktop.BOLIGRAFO -> PopoverEditorDesktop.BOLIGRAFO
            HerramientaEditorDesktop.RESALTADOR -> PopoverEditorDesktop.RESALTADOR
            HerramientaEditorDesktop.BORRADOR -> PopoverEditorDesktop.BORRADOR
            HerramientaEditorDesktop.MANO -> PopoverEditorDesktop.NINGUNO
        }
        gestorEntrada.herramientaManoActiva = (h == HerramientaEditorDesktop.MANO)
        _ui.update {
            it.copy(
                herramienta = h,
                popoverAbierto = if (yaActiva && popActual == popHerramienta) PopoverEditorDesktop.NINGUNO
                else if (yaActiva) popHerramienta
                else PopoverEditorDesktop.NINGUNO,
            )
        }
    }

    fun alternarPopover(pop: PopoverEditorDesktop) {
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
        if (_ui.value.herramienta == HerramientaEditorDesktop.RESALTADOR) {
            val semi = (0x7F shl 24) or (argb and 0x00FFFFFF)
            _ui.update { it.copy(colorResaltadorArgb = semi) }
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
        capa.visible = !capa.visible
        p.documento.modificadoUtc = System.currentTimeMillis()
        p.cambiosSinGuardar = true
        escritorJournal.encolar(
            p.documento.docId,
            OperacionJournal.ActualizarCapa(p.paginaActual, indice, capa.nombre, capa.visible),
        )
        cacheTeselas.invalidarPagina(p.paginaActual)
        sincronizarUi()
        solicitarRepintado()
    }

    // --- Imágenes (Archivo o Portapapeles Ctrl+V) ---

    fun insertarImagenBytes(pngBytes: ByteArray, anchoImgPx: Int, altoImgPx: Int) {
        val p = pestanaActiva
        val pag = p.documento.paginas.getOrNull(p.paginaActual) ?: return
        val maxW = pag.width * 0.65f
        val maxH = pag.height * 0.55f
        val ratio = min(maxW / max(1, anchoImgPx), maxH / max(1, altoImgPx)).coerceAtMost(1.0f)
        val wPt = max(36f, anchoImgPx * ratio)
        val hPt = max(36f, altoImgPx * ratio)
        val left = ((pag.width - wPt) * 0.5f).coerceAtLeast(16f)
        val top = ((pag.height - hPt) * 0.35f).coerceAtLeast(24f)

        val el = ElementoPagina.Imagen(
            left = left,
            top = top,
            right = left + wPt,
            bottom = top + hPt,
            pngBytes = pngBytes,
        )
        ejecutarComando(ComandoDocumento.AgregarElemento(p.paginaActual, p.capaActiva, el))
        seleccionarImagen(p.paginaActual, p.capaActiva, el)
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

    fun pegarImagenDesdePortapapeles(): Boolean {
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
            insertarImagenBytes(pngBytes, w, h)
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
        deseleccionarImagen()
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
            )
        }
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
