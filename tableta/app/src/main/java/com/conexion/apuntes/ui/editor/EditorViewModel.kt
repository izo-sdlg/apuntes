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
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.OperacionJournal
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.motor.ConfiguracionTrazoActivo
import com.conexion.apuntes.motor.AccionBotonLapiz
import com.conexion.apuntes.motor.CurvaPresion
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.motor.LoteBorradoFinalizado
import com.conexion.apuntes.motor.PerfilHonorChoicePencil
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
import kotlin.math.max
import kotlin.math.min

enum class HerramientaEditor {
    PEN,
    HIGHLIGHTER,
    ERASER,
    LASSO,
    SHAPES,
    VSPACE,
    INSERT,
}

enum class PopoverEditor {
    NINGUNO,
    TABS,
    LAYERS,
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

enum class ModoSeleccion(val etiqueta: String) {
    LAZO("Lazo"),
    RECTANGULO("Rectángulo"),
    OBJETO("Objeto"),
    MULTICAPA("Multicapa"),
    TEXTO_PDF("Texto PDF"),
}

enum class InstrumentoActivo(val etiqueta: String) {
    NINGUNO(""),
    REGLA("Regla"),
    ESCUADRA("Escuadra"),
    COMPAS("Compás"),
}

enum class FormaGeometrica(val etiqueta: String) {
    RECTA("Recta"),
    FLECHA("Flecha"),
    DOBLE_FLECHA("Doble flecha"),
    RECTANGULO("Rectángulo"),
    ELIPSE("Elipse"),
    EJES_XY("Ejes X/Y"),
    SPLINE("Spline"),
    AUTO_FORMAS("Auto-formas"),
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
    val modoSeleccion: ModoSeleccion = ModoSeleccion.LAZO,
    val instrumentoActivo: InstrumentoActivo = InstrumentoActivo.NINGUNO,
    val imanCuadricula: Boolean = false,
    val imanAngulos: Boolean = true,
    val formaActiva: FormaGeometrica = FormaGeometrica.EJES_XY,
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

    private val _ui = MutableStateFlow(EstadoEditorUi())
    val ui: StateFlow<EstadoEditorUi> = _ui.asStateFlow()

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

    init {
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
                accionBotonLapiz = accionBoton,
                resumenPcPrincipal = pc1Txt,
                resumenPcSecundaria = pc2Txt,
                resumenDrive = driveTxt,
                estadoSync = indSync,
                etiquetaEstadoSync = etiqSync,
            )
        }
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
                        HerramientaEditor.PEN -> "Bolígrafo"
                        HerramientaEditor.HIGHLIGHTER -> "Resaltador"
                        HerramientaEditor.LASSO -> "Selección"
                        HerramientaEditor.SHAPES -> "Formas"
                        HerramientaEditor.VSPACE -> "Espacio vertical"
                        HerramientaEditor.INSERT -> "Insertar"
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

    // --- Selección de herramientas y propiedades ---

    fun seleccionarHerramienta(herramienta: HerramientaEditor) {
        if (herramienta != HerramientaEditor.ERASER) {
            herramientaAntesDeBorrador = herramienta
        }
        _ui.update { st ->
            val popoverHerramienta = when (herramienta) {
                HerramientaEditor.PEN -> PopoverEditor.PEN
                HerramientaEditor.HIGHLIGHTER -> PopoverEditor.HIGHLIGHTER
                HerramientaEditor.ERASER -> PopoverEditor.ERASER
                HerramientaEditor.LASSO -> PopoverEditor.LASSO
                HerramientaEditor.SHAPES -> PopoverEditor.SHAPES
                HerramientaEditor.INSERT -> PopoverEditor.INSERT
                HerramientaEditor.VSPACE -> PopoverEditor.NINGUNO
            }

            val nuevoPopover = if (st.herramientaActiva == herramienta && popoverHerramienta != PopoverEditor.NINGUNO) {
                if (st.popoverAbierto == popoverHerramienta) PopoverEditor.NINGUNO else popoverHerramienta
            } else if (herramienta == HerramientaEditor.SHAPES || herramienta == HerramientaEditor.INSERT) {
                popoverHerramienta
            } else {
                PopoverEditor.NINGUNO
            }

            st.copy(
                herramientaActiva = herramienta,
                popoverAbierto = nuevoPopover,
            )
        }
    }

    fun seleccionarColorRapido(indice: Int) {
        _ui.update { st ->
            st.copy(
                indiceColorRapido = indice.coerceIn(0, 3),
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

    fun seleccionarModoSeleccion(modo: ModoSeleccion) {
        _ui.update {
            it.copy(
                modoSeleccion = modo,
                herramientaActiva = HerramientaEditor.LASSO,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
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

    fun alternarImanCuadricula() {
        _ui.update { it.copy(imanCuadricula = !it.imanCuadricula) }
    }

    fun alternarImanAngulos() {
        _ui.update { it.copy(imanAngulos = !it.imanAngulos) }
    }

    fun seleccionarForma(forma: FormaGeometrica) {
        _ui.update {
            it.copy(
                formaActiva = forma,
                herramientaActiva = HerramientaEditor.SHAPES,
                popoverAbierto = PopoverEditor.NINGUNO,
            )
        }
    }

    fun notificarAccionInsertar(etiqueta: String) {
        cerrarPopovers()
        mostrarAvisoTemporal("$etiqueta disponible en la siguiente subfase del editor")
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
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        val nuevoIdx = pagina.capas.size
        val nombre = "Capa ${nuevoIdx + 1}"

        val efecto = hist.ejecutar(
            doc,
            ComandoDocumento.AgregarCapa(pagIdx, nuevoIdx, nombre, true),
        )
        aplicarEfectoPostComando(doc, efecto, hist, nuevaCapaActiva = nuevoIdx)
    }

    fun alternarVisibilidadCapa(indice: Int) {
        val doc = _ui.value.documento ?: return
        val pagIdx = (_ui.value.paginaActual - 1).coerceIn(0, doc.paginas.lastIndex)
        val pagina = doc.paginas[pagIdx]
        val capa = pagina.capas.getOrNull(indice) ?: return
        capa.visible = !capa.visible
        doc.modificadoUtc = System.currentTimeMillis()
        onRefrescarPaginaLienzo?.invoke(pagIdx)

        val idDoc = doc.docId
        val nombre = capa.nombre
        val visible = capa.visible
        persistirOperacionesJournal(
            idDoc,
            listOf(OperacionJournal.ActualizarCapa(pagIdx, indice, nombre, visible)),
        )

        _ui.update {
            it.copy(capasPagina = construirCapasUi(pagina, it.capaActivaIndice))
        }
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

        hist.registrarAplicado(
            ComandoDocumento.AgregarElemento(
                paginaIndice = paginaIndice,
                capaIndice = capaIndice,
                elemento = trazo,
            )
        )
        persistirOperacionesJournal(
            doc.docId,
            listOf(OperacionJournal.AgregarElemento(paginaIndice, capaIndice, trazo)),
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
        val efecto = hist.deshacer(doc) ?: return
        aplicarEfectoPostComando(doc, efecto, hist)
    }

    fun rehacer() {
        val doc = _ui.value.documento ?: return
        val hist = historialActual() ?: return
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
        const val UMBRAL_AUTO_PAGINA_FINAL = 0.70f
        private const val MAX_LADO_IMAGEN_PX = 2400
        private const val UMBRAL_COMPACTACION_SESION_LARGA = 200
        private const val INACTIVIDAD_COMPACTACION_MS = 3_500L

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
