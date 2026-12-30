package com.conexion.apuntes.desktop.biblioteca

import androidx.compose.ui.graphics.Color
import com.conexion.apuntes.datos.GestorMateriasPuro
import com.conexion.apuntes.datos.MateriaGuardada
import com.conexion.apuntes.datos.ResultadoEdicionMateria
import com.conexion.apuntes.desktop.datos.ArchivadorBandejas
import com.conexion.apuntes.desktop.datos.BaseDatosDesktop
import com.conexion.apuntes.desktop.datos.ConfigConexionDesktop
import com.conexion.apuntes.desktop.datos.ConfigToml
import com.conexion.apuntes.desktop.datos.CriterioOrdenBiblioteca
import com.conexion.apuntes.desktop.datos.EventoDrive
import com.conexion.apuntes.desktop.datos.NotaIndexada
import com.conexion.apuntes.desktop.datos.VigilanteDrive
import com.conexion.apuntes.desktop.documento.RenderizadorPdfDesktop
import com.conexion.apuntes.desktop.documento.RenderizadorPreviewDesktop
import com.conexion.apuntes.desktop.entrada.PuenteWinInk
import com.conexion.apuntes.desktop.red.EstadoPortapapelesUi
import com.conexion.apuntes.desktop.red.PortapapelesWindows
import com.conexion.apuntes.desktop.red.ServidorLocalDesktop
import com.conexion.apuntes.desktop.tema.ColoresMaterias
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.DominioRecurso
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Materia visible en la barra lateral de la Biblioteca «Papel Calmo» Windows. */
data class MateriaDesktopUi(
    val id: String,
    val nombre: String,
    val corto: String,
    val cortoVisible: String,
    val color: Color,
    val colorPersonalizadoArgb: Int?,
    val conteo: Int,
    val editable: Boolean,
)

enum class EstadoSyncTarjeta {
    SINCRONIZADO,
    LOCAL,
    PENDIENTE,
}

/** Tarjeta de apunte (`3:2`) en el grid de la Biblioteca «Papel Calmo» Windows. */
data class CuadernoDesktopUi(
    val id: Long,
    val docId: String,
    val ruta: String,
    val archivo: File,
    val titulo: String,
    val materia: String,
    val materiaCortaVisible: String,
    val colorMateria: Color,
    val formato: String,
    val esPdfSolo: Boolean,
    val tienePdfFondo: Boolean,
    val paginas: Int,
    val estiloPapel: String,
    val rutaPreview: String,
    val bytes: Long,
    val modificadoMs: Long,
    val fechaTexto: String,
    val estadoTexto: String,
    val estadoTipo: EstadoSyncTarjeta,
    val extractoBusqueda: String = "",
)

data class EstadoBibliotecaDesktopUi(
    val materias: List<MateriaDesktopUi> = emptyList(),
    val cuadernos: List<CuadernoDesktopUi> = emptyList(),
    val materiaSeleccionada: String = TODAS,
    val consultaBusqueda: String = "",
    val orden: CriterioOrdenBiblioteca = CriterioOrdenBiblioteca.RECIENTES,
    val driveDetectado: Boolean = false,
    val rutaRaiz: String = "",
    val rutaClases: String = "",
    val archivar: Boolean = true,
    val puertoServidor: Int = 8787,
    val servidorActivo: Boolean = false,
    val ipLocal: String = "",
    val claveServidor: String = "",
    val errorServidor: String? = null,
    val portapapelesHabilitado: Boolean = true,
    val portapapelesEstado: EstadoPortapapelesUi = EstadoPortapapelesUi(),
    val escaneando: Boolean = false,
    val totalNotas: Int = 0,
    val mensajeEstado: String? = null,
) {
    companion object {
        const val TODAS = "Todas"
        const val SIN_CLASIFICAR = "Sin clasificar"
    }
}

/**
 * ViewModel de la Biblioteca «Papel Calmo» en Windows (`W4.4`):
 * - Conecta [ConfigToml] (`conexion.toml`), [BaseDatosDesktop] (SQLite + FTS5 local fuera de Drive),
 *   [VigilanteDrive] (`WatchService` + guardado atómico SHA-256) y [GestorMateriasPuro] (`nucleo/`).
 * - Indexa automáticamente `.xopp` y `.pdf` de `<Drive>\Mi unidad\Apuntes\Clases\` (o carpeta local),
 *   soporta búsqueda instantánea sin tildes (`Ctrl+F`), ordenación, gestión completa de materias,
 *   creación de cuadernos, importación de PDFs y operaciones seguras sobre archivos.
 */
class BibliotecaDesktopViewModel(
    val directorioDatosApp: File,
    val archivoConfig: File = ConfigToml.localizarArchivoConfig(directorioDatosApp),
    unidadesWindows: List<File> = ConfigToml.unidadesWindows(),
    debounceDriveMs: Long = VigilanteDrive.DEBOUNCE_DEFECTO_MS,
    intervaloReconciliacionDriveMs: Long = 3_500L,
    iniciarVigilanteAlCrear: Boolean = true,
    puenteWinInk: PuenteWinInk? = null,
    iniciarServiciosRedAlCrear: Boolean = false,
    private val onArchivoRemotoActualizado: (File, String) -> Unit = { _, _ -> },
) : Closeable {

    private val lock = ReentrantLock()
    private val executorIo = Executors.newSingleThreadExecutor { r ->
        Thread(r, "apuntes-biblioteca-io").apply { isDaemon = true }
    }

    var config: ConfigConexionDesktop
        private set

    val baseDatos: BaseDatosDesktop
    val vigilanteDrive: VigilanteDrive
    val archivadorBandejas: ArchivadorBandejas
    var portapapelesWindows: PortapapelesWindows? = null
        private set
    var servidorLocal: ServidorLocalDesktop? = null
        private set

    private var materiasLocales: MutableList<MateriaGuardada> = ArrayList()
    private var materiasOcultas: MutableSet<String> = LinkedHashSet()
    private var materiasCortas: MutableMap<String, String> = LinkedHashMap()

    private val _ui = MutableStateFlow(EstadoBibliotecaDesktopUi())
    val ui: StateFlow<EstadoBibliotecaDesktopUi> = _ui.asStateFlow()

    init {
        config = ConfigToml.cargar(archivoConfig, directorioDatosApp, unidadesWindows)
        config.prepararDirectorios()

        if (iniciarServiciosRedAlCrear) {
            val (cfgConClave, _) = ConfigToml.asegurarClave(config, archivoConfig)
            config = cfgConClave
        }

        materiasLocales = config.aMateriasGuardadas().toMutableList()
        materiasOcultas = config.materiasOcultas.toMutableSet()
        materiasCortas = LinkedHashMap(config.materiasCortas)

        baseDatos = BaseDatosDesktop(config.baseDatosLocal)
        vigilanteDrive = VigilanteDrive(
            raizClases = config.apuntes,
            directorioStaging = VigilanteDrive.directorioStagingPorDefecto(directorioDatosApp),
            baseDatos = baseDatos,
            debounceMs = debounceDriveMs,
            intervaloReescaneoFallbackMs = intervaloReconciliacionDriveMs,
            onEvento = { evento -> manejarEventoDrive(evento) },
        )
        archivadorBandejas = ArchivadorBandejas(
            proveedorConfig = { config },
            baseDatos = baseDatos,
            onArchivadoCompletado = { resumen ->
                if (resumen.huboCambios) {
                    refrescar()
                }
            },
        )

        if (iniciarServiciosRedAlCrear) {
            if (config.archivar) {
                archivadorBandejas.iniciar()
            }
            if (config.portapapelesActivo && puenteWinInk != null) {
                val papel = PortapapelesWindows(
                    puenteWinInk = puenteWinInk,
                    limiteBytesTexto = config.portapapelesLimiteKb * 1024,
                    onCambioEstado = { actualizarEstadoRedUi() },
                )
                papel.iniciar()
                portapapelesWindows = papel
            }
            val srv = ServidorLocalDesktop(
                proveedorConfig = { config },
                baseDatos = baseDatos,
                portapapeles = portapapelesWindows,
                puertoSolicitado = config.puerto,
                onArchivoSubido = {
                    archivadorBandejas.solicitarArchivadoPronto()
                },
            )
            srv.iniciar()
            servidorLocal = srv
        }

        val srvActual = servidorLocal
        val ip = if (srvActual != null) ServidorLocalDesktop.ipLocal() else ""
        _ui.update {
            it.copy(
                driveDetectado = config.driveDetectado,
                rutaRaiz = config.raiz.absolutePath,
                rutaClases = config.apuntes.absolutePath,
                archivar = config.archivar,
                puertoServidor = if (srvActual != null && srvActual.puertoActivo > 0) srvActual.puertoActivo else config.puerto,
                servidorActivo = srvActual?.activo == true,
                ipLocal = ip,
                claveServidor = config.clave,
                errorServidor = srvActual?.ultimoErrorInicio,
                portapapelesHabilitado = config.portapapelesActivo,
                portapapelesEstado = portapapelesWindows?.estado?.value ?: EstadoPortapapelesUi(),
                escaneando = iniciarVigilanteAlCrear,
            )
        }

        // Cargar inmediatamente lo ya indexado en SQLite local para 0 latencia al abrir
        refrescar()

        if (iniciarVigilanteAlCrear) {
            vigilanteDrive.iniciar(escanearAlInicio = true)
        }
    }

    private fun actualizarEstadoRedUi() {
        val srv = servidorLocal
        val estPapel = portapapelesWindows?.estado?.value ?: EstadoPortapapelesUi()
        _ui.update {
            it.copy(
                servidorActivo = srv?.activo == true,
                puertoServidor = if (srv != null && srv.puertoActivo > 0) srv.puertoActivo else config.puerto,
                errorServidor = srv?.ultimoErrorInicio,
                portapapelesEstado = estPapel,
            )
        }
    }

    /** Alterna pausa/reanudación del portapapeles compartido (seguro antes de copiar contraseñas). */
    fun alternarPausaPortapapeles() {
        val papel = portapapelesWindows ?: return
        val quedoActivo = papel.alternarPausa()
        actualizarEstadoRedUi()
        _ui.update {
            it.copy(
                mensajeEstado = if (quedoActivo) {
                    "Portapapeles compartido reanudado"
                } else {
                    "Portapapeles en pausa (las copias no saldrán por Wi-Fi)"
                },
            )
        }
    }

    /** Copia la dirección `ip:puerto` al portapapeles local sin difundirla por Wi-Fi. */
    fun copiarDireccionServidor() {
        val est = _ui.value
        val host = est.ipLocal.ifBlank { ServidorLocalDesktop.ipLocal() }
        val texto = "$host:${est.puertoServidor}"
        copiarLocalSinCompartir(texto)
        _ui.update { it.copy(mensajeEstado = "Dirección copiada: $texto") }
    }

    /** Copia la clave de conexión al portapapeles local sin difundirla por Wi-Fi. */
    fun copiarClaveServidor() {
        val clave = config.clave
        if (clave.isBlank()) return
        copiarLocalSinCompartir(clave)
        _ui.update { it.copy(mensajeEstado = "Clave copiada localmente (no compartida por Wi-Fi)") }
    }

    private fun copiarLocalSinCompartir(texto: String) {
        val papel = portapapelesWindows
        if (papel != null && papel.copiarTextoLocalSinCompartir(texto)) return
        try {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(texto), null)
        } catch (_: Throwable) {
        }
    }

    private fun manejarEventoDrive(evento: EventoDrive) {
        when (evento) {
            is EventoDrive.EscaneoInicialCompletado -> {
                _ui.update { it.copy(escaneando = false) }
                refrescar()
            }
            is EventoDrive.ArchivoActualizado -> {
                refrescar()
                onArchivoRemotoActualizado(evento.archivo, evento.sha256)
            }
            is EventoDrive.ArchivoEliminado -> {
                refrescar()
            }
            is EventoDrive.ErrorVigilancia -> {
                _ui.update { it.copy(escaneando = false, mensajeEstado = evento.mensaje) }
            }
        }
    }

    // --- Filtros, búsqueda FTS5 y orden ---

    fun seleccionarMateria(materiaId: String) {
        _ui.update { it.copy(materiaSeleccionada = materiaId) }
        refrescar()
    }

    fun actualizarBusqueda(consulta: String) {
        _ui.update { it.copy(consultaBusqueda = consulta) }
        refrescar()
    }

    fun cambiarOrden(orden: CriterioOrdenBiblioteca) {
        _ui.update { it.copy(orden = orden) }
        refrescar()
    }

    fun limpiarMensaje() {
        _ui.update { it.copy(mensajeEstado = null) }
    }

    fun reescanearAhora() {
        _ui.update { it.copy(escaneando = true, mensajeEstado = "Actualizando biblioteca…") }
        executorIo.submit {
            try {
                if (config.archivar) {
                    archivadorBandejas.archivarAhora(esperaMs = 0L)
                }
                val n = vigilanteDrive.escanearEIndexarTodo()
                _ui.update {
                    it.copy(
                        escaneando = false,
                        mensajeEstado = if (n == 1) "Biblioteca al día (1 apunte)" else "Biblioteca al día ($n apuntes)",
                    )
                }
                refrescar()
            } catch (t: Throwable) {
                _ui.update { it.copy(escaneando = false, mensajeEstado = "Error al reescanear: ${t.message}") }
            }
        }
    }

    /** Recalcula el listado de materias y tarjetas filtradas/ordenadas desde SQLite + FTS5 local. */
    fun refrescar() = lock.withLock {
        val estadoActual = _ui.value
        val todasNotas = baseDatos.todas(CriterioOrdenBiblioteca.RECIENTES)
        val conteoPorClave = LinkedHashMap<String, Int>()
        val nombrePorClave = LinkedHashMap<String, String>()

        for (n in todasNotas) {
            val mat = n.materia.trim().ifBlank { EstadoBibliotecaDesktopUi.SIN_CLASIFICAR }
            val k = GestorMateriasPuro.normalizarClave(mat)
            conteoPorClave[k] = (conteoPorClave[k] ?: 0) + 1
            nombrePorClave.putIfAbsent(k, mat)
        }

        // Base de materias: carpetas reales en `Clases/` + materias presentes en SQLite + alias de `conexion.toml`
        val basePares = ArrayList<Pair<String, String>>()
        config.apuntes.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") && !it.name.startsWith("_") }
            ?.forEach { dir ->
                val nom = dir.name.trim()
                if (!GestorMateriasPuro.esNombreReservado(nom)) {
                    basePares.add(nom to nom)
                }
            }
        for ((_, nombreMat) in nombrePorClave) {
            if (!GestorMateriasPuro.esNombreReservado(nombreMat)) {
                basePares.add(nombreMat to nombreMat)
            }
        }

        val combinadas = GestorMateriasPuro.combinar(
            base = basePares,
            locales = materiasLocales,
            ocultas = materiasOcultas,
        )

        val materiasUi = ArrayList<MateriaDesktopUi>(combinadas.size + 2)
        val mapaColorPorClave = HashMap<String, Color>()
        val mapaCortoPorClave = HashMap<String, String>()

        materiasUi.add(
            MateriaDesktopUi(
                id = EstadoBibliotecaDesktopUi.TODAS,
                nombre = EstadoBibliotecaDesktopUi.TODAS,
                corto = "todas",
                cortoVisible = "Todas",
                color = ColoresMaterias.Todas,
                colorPersonalizadoArgb = null,
                conteo = todasNotas.size,
                editable = false,
            ),
        )

        for (m in combinadas) {
            val k = GestorMateriasPuro.normalizarClave(m.nombre)
            val color = ColoresMaterias.colorDe(m.nombre, m.colorArgb)
            val cortoVisible = resolverEtiquetaCorta(m.nombre, m.corto)
            mapaColorPorClave[k] = color
            mapaCortoPorClave[k] = cortoVisible
            materiasUi.add(
                MateriaDesktopUi(
                    id = m.nombre,
                    nombre = m.nombre,
                    corto = m.corto,
                    cortoVisible = cortoVisible,
                    color = color,
                    colorPersonalizadoArgb = m.colorArgb,
                    conteo = conteoPorClave[k] ?: 0,
                    editable = true,
                ),
            )
        }

        val kSinClasificar = GestorMateriasPuro.normalizarClave(EstadoBibliotecaDesktopUi.SIN_CLASIFICAR)
        val conteoSinClasificar = conteoPorClave[kSinClasificar] ?: 0
        if (conteoSinClasificar > 0) {
            materiasUi.add(
                MateriaDesktopUi(
                    id = EstadoBibliotecaDesktopUi.SIN_CLASIFICAR,
                    nombre = EstadoBibliotecaDesktopUi.SIN_CLASIFICAR,
                    corto = EstadoBibliotecaDesktopUi.SIN_CLASIFICAR,
                    cortoVisible = EstadoBibliotecaDesktopUi.SIN_CLASIFICAR,
                    color = ColoresMaterias.Todas,
                    colorPersonalizadoArgb = null,
                    conteo = conteoSinClasificar,
                    editable = false,
                ),
            )
        }

        // Asegurar que materiaSeleccionada siga existiendo
        val selValida = if (materiasUi.any { it.id.equals(estadoActual.materiaSeleccionada, ignoreCase = true) }) {
            materiasUi.first { it.id.equals(estadoActual.materiaSeleccionada, ignoreCase = true) }.id
        } else {
            EstadoBibliotecaDesktopUi.TODAS
        }

        val notasFiltradas = baseDatos.buscar(
            consulta = estadoActual.consultaBusqueda,
            materia = selValida,
            orden = estadoActual.orden,
            limite = 400,
        )

        val tarjetas = notasFiltradas.map { nota ->
            mapearTarjeta(nota, mapaColorPorClave, mapaCortoPorClave)
        }

        _ui.update {
            it.copy(
                materias = materiasUi,
                cuadernos = tarjetas,
                materiaSeleccionada = selValida,
                totalNotas = todasNotas.size,
                driveDetectado = config.driveDetectado,
                rutaRaiz = config.raiz.absolutePath,
                rutaClases = config.apuntes.absolutePath,
                archivar = config.archivar,
            )
        }
    }

    private fun mapearTarjeta(
        nota: NotaIndexada,
        mapaColor: Map<String, Color>,
        mapaCorto: Map<String, String>,
    ): CuadernoDesktopUi {
        val mat = nota.materia.trim().ifBlank { EstadoBibliotecaDesktopUi.SIN_CLASIFICAR }
        val kMat = GestorMateriasPuro.normalizarClave(mat)
        val colorMat = mapaColor[kMat] ?: ColoresMaterias.colorDe(mat)
        val cortoMat = mapaCorto[kMat] ?: resolverEtiquetaCorta(mat, mat)

        val esPdfSolo = nota.tipo.equals("pdf", ignoreCase = true) && nota.rutaXopp.isBlank()
        val formato = when {
            esPdfSolo -> "PDF"
            nota.tienePdfFondo -> "PDF anotado"
            else -> ".xopp"
        }

        val archivo = File(nota.rutaXopp.ifBlank { nota.ruta })
        val (estadoTxt, estadoTipo) = when {
            nota.estadoSync.equals("conflicto", ignoreCase = true) -> "Conflicto" to EstadoSyncTarjeta.PENDIENTE
            config.driveDetectado -> "✓ Drive" to EstadoSyncTarjeta.SINCRONIZADO
            else -> "Local" to EstadoSyncTarjeta.LOCAL
        }

        return CuadernoDesktopUi(
            id = nota.id,
            docId = nota.docId,
            ruta = archivo.absolutePath,
            archivo = archivo,
            titulo = VigilanteDrive.limpiarPrefijoFechaArchivo(nota.titulo.ifBlank { archivo.nameWithoutExtension }),
            materia = mat,
            materiaCortaVisible = cortoMat,
            colorMateria = colorMat,
            formato = formato,
            esPdfSolo = esPdfSolo,
            tienePdfFondo = nota.tienePdfFondo,
            paginas = nota.paginas.coerceAtLeast(1),
            estiloPapel = nota.estiloPapel.ifBlank { if (esPdfSolo) "pdf" else "graph" },
            rutaPreview = nota.rutaPreview,
            bytes = nota.bytes,
            modificadoMs = nota.modificadoMs,
            fechaTexto = formatearFechaRelativa(nota.modificadoMs),
            estadoTexto = estadoTxt,
            estadoTipo = estadoTipo,
            extractoBusqueda = nota.extracto,
        )
    }

    // --- Creación de cuadernos e importación de PDF en Drive / Biblioteca ---

    /**
     * Crea un cuaderno `.xopp` v4 nuevo en `Clases/<Materia>/<YYYY-MM>/<titulo>.xopp` mediante
     * escritura atómica de [VigilanteDrive], genera `<preview>` PNG y actualiza SQLite.
     */
    fun crearCuaderno(
        tituloRaw: String,
        materiaRaw: String,
        estilo: EstiloFondoSolido = EstiloFondoSolido.GRAPH,
        configFondo: String? = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
        preset: TamanoHojaPreset = TamanoHojaPreset.A4,
        orientacion: OrientacionPagina = OrientacionPagina.VERTICAL,
    ): File? = lock.withLock {
        val tituloLimpio = limpiarNombreArchivo(tituloRaw).ifBlank { "Nuevo apunte" }
        val materiaFinal = if (materiaRaw.isBlank() || materiaRaw.equals(EstadoBibliotecaDesktopUi.TODAS, ignoreCase = true)) {
            EstadoBibliotecaDesktopUi.SIN_CLASIFICAR
        } else {
            GestorMateriasPuro.limpiarNombreMateria(materiaRaw).ifBlank { EstadoBibliotecaDesktopUi.SIN_CLASIFICAR }
        }

        val carpetaMes = carpetaDestinoMateriaMes(materiaFinal)
        carpetaMes.mkdirs()
        val destinoXopp = resolverArchivoUnico(carpetaMes, tituloLimpio, ".xopp")

        val fondo = FondoPagina.Solido(
            colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
            estilo = estilo,
            config = configFondo,
        )
        val doc = Documento(
            docId = GeneradorIds.generarDocId(),
            titulo = tituloLimpio,
            materiaCorta = materiaFinal,
            paginas = mutableListOf(Pagina.crear(preset, orientacion, fondo)),
            creator = "Apuntes-Windows (xopp v4)",
        )
        doc.previewPng = RenderizadorPreviewDesktop.generarPreviewPng(doc, anchoMaxPx = 380)

        return try {
            vigilanteDrive.guardarCuadernoSeguro(
                documento = doc,
                destinoXopp = destinoXopp,
                sha256Base = null,
                hayCambiosLocales = true,
            )
            refrescar()
            _ui.update { it.copy(mensajeEstado = "Cuaderno creado: ${destinoXopp.name}") }
            destinoXopp
        } catch (t: Throwable) {
            _ui.update { it.copy(mensajeEstado = "No se pudo crear el cuaderno: ${t.message}") }
            null
        }
    }

    /**
     * Importa un PDF externo a `Clases/<Materia>/<YYYY-MM>/<titulo>.xopp` + `.xopp.bg.pdf`
     * listo para anotar y sincronizar entre Windows, IdeaPad 5, Android y Xournal++.
     */
    fun importarPdfEnBiblioteca(
        archivoPdf: File,
        materiaRaw: String = _ui.value.materiaSeleccionada,
        tituloOpcional: String? = null,
    ): File? = lock.withLock {
        if (!archivoPdf.isFile || archivoPdf.length() <= 0L) {
            _ui.update { it.copy(mensajeEstado = "El archivo PDF no es válido o está vacío.") }
            return null
        }
        return try {
            val resumen = RenderizadorPdfDesktop.inspeccionarPdf(archivoPdf)
            val tituloLimpio = limpiarNombreArchivo(
                tituloOpcional?.takeIf { it.isNotBlank() } ?: archivoPdf.nameWithoutExtension,
            ).ifBlank { "PDF anotado" }
            val materiaFinal = if (materiaRaw.isBlank() || materiaRaw.equals(EstadoBibliotecaDesktopUi.TODAS, ignoreCase = true)) {
                EstadoBibliotecaDesktopUi.SIN_CLASIFICAR
            } else {
                GestorMateriasPuro.limpiarNombreMateria(materiaRaw).ifBlank { EstadoBibliotecaDesktopUi.SIN_CLASIFICAR }
            }

            val carpetaMes = carpetaDestinoMateriaMes(materiaFinal)
            carpetaMes.mkdirs()
            val destinoXopp = resolverArchivoUnico(carpetaMes, tituloLimpio, ".xopp")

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
            val doc = Documento(
                docId = GeneradorIds.generarDocId(),
                titulo = tituloLimpio,
                materiaCorta = materiaFinal,
                paginas = paginas,
                pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
                creator = "Apuntes-Windows (xopp v4)",
            )
            doc.previewPng = RenderizadorPreviewDesktop.generarPreviewPng(
                documento = doc,
                anchoMaxPx = 380,
                archivoBgPdf = archivoPdf,
            )

            vigilanteDrive.guardarCuadernoSeguro(
                documento = doc,
                destinoXopp = destinoXopp,
                sha256Base = null,
                hayCambiosLocales = true,
                archivoBgPdfOrigen = archivoPdf,
            )
            refrescar()
            _ui.update { it.copy(mensajeEstado = "PDF importado en $materiaFinal (${resumen.totalPaginas} pág.)") }
            destinoXopp
        } catch (t: Throwable) {
            _ui.update { it.copy(mensajeEstado = "No se pudo importar PDF: ${t.message}") }
            null
        }
    }

    // --- Gestión de cuadernos (Renombrar / Mover materia / Eliminar / Explorador) ---

    fun renombrarCuaderno(cuaderno: CuadernoDesktopUi, nuevoTituloRaw: String): String? = lock.withLock {
        val nuevoTitulo = limpiarNombreArchivo(nuevoTituloRaw)
        if (nuevoTitulo.isEmpty()) return "Escribe un título válido."

        val actual = cuaderno.archivo
        if (!actual.isFile) return "El archivo ya no existe en disco."

        val ext = if (actual.extension.isNotBlank()) ".${actual.extension}" else ".xopp"
        val destino = if (actual.nameWithoutExtension.equals(nuevoTitulo, ignoreCase = true)) {
            actual
        } else {
            resolverArchivoUnico(actual.parentFile ?: config.apuntes, nuevoTitulo, ext)
        }

        return try {
            val sidecarViejo = archivoSidecarBgPdf(actual)
            val sidecarNuevo = archivoSidecarBgPdf(destino)
            if (sidecarViejo != null) RenderizadorPdfDesktop.cerrarArchivo(sidecarViejo)
            if (cuaderno.esPdfSolo) RenderizadorPdfDesktop.cerrarArchivo(actual)

            if (actual.absolutePath != destino.absolutePath) {
                moverArchivoSeguro(actual, destino)
                if (sidecarViejo != null && sidecarViejo.isFile && sidecarNuevo != null) {
                    moverArchivoSeguro(sidecarViejo, sidecarNuevo)
                }
            }

            // Actualizar primero la fila existente en SQLite para conservar `id`/`doc_id` sin duplicar `ruta`
            baseDatos.renombrarNota(
                id = cuaderno.id,
                nuevoTitulo = nuevoTitulo,
                nuevaRuta = destino.absolutePath,
                nuevaRutaXopp = if (destino.name.endsWith(".xopp", ignoreCase = true)) destino.absolutePath else "",
            )

            // Si es `.xopp`, actualizar también `<title>` interno para mantener coherencia en Xournal++ y Android
            if (destino.name.endsWith(".xopp", ignoreCase = true)) {
                try {
                    val doc = CodecXopp.leerArchivo(destino, docId = cuaderno.docId.ifBlank { GeneradorIds.generarDocId() })
                    doc.titulo = nuevoTitulo
                    doc.modificadoUtc = System.currentTimeMillis()
                    vigilanteDrive.guardarCuadernoSeguro(
                        documento = doc,
                        destinoXopp = destino,
                        sha256Base = null,
                        hayCambiosLocales = true,
                    )
                } catch (_: Throwable) {
                }
            }

            vigilanteDrive.indexarArchivoEnBd(destino)
            refrescar()
            _ui.update { it.copy(mensajeEstado = "Renombrado a «$nuevoTitulo»") }
            null
        } catch (t: Throwable) {
            "No se pudo renombrar: ${t.message}"
        }
    }

    fun moverCuadernoAMateria(cuaderno: CuadernoDesktopUi, nuevaMateriaRaw: String): String? = lock.withLock {
        val nuevaMateria = GestorMateriasPuro.limpiarNombreMateria(nuevaMateriaRaw)
            .ifBlank { EstadoBibliotecaDesktopUi.SIN_CLASIFICAR }
        val actual = cuaderno.archivo
        if (!actual.isFile) return "El archivo ya no existe en disco."

        val subMes = actual.parentFile?.name?.takeIf { REGEX_MES.matches(it) } ?: mesActual()
        val carpetaDestino = File(File(config.apuntes, nuevaMateria), subMes)
        carpetaDestino.mkdirs()

        val ext = if (actual.extension.isNotBlank()) ".${actual.extension}" else ".xopp"
        val destino = resolverArchivoUnico(carpetaDestino, actual.nameWithoutExtension, ext)

        return try {
            val sidecarViejo = archivoSidecarBgPdf(actual)
            val sidecarNuevo = archivoSidecarBgPdf(destino)
            if (sidecarViejo != null) RenderizadorPdfDesktop.cerrarArchivo(sidecarViejo)
            if (cuaderno.esPdfSolo) RenderizadorPdfDesktop.cerrarArchivo(actual)

            moverArchivoSeguro(actual, destino)
            if (sidecarViejo != null && sidecarViejo.isFile && sidecarNuevo != null) {
                moverArchivoSeguro(sidecarViejo, sidecarNuevo)
            }

            baseDatos.moverNotaAMateria(
                id = cuaderno.id,
                nuevaMateria = nuevaMateria,
                nuevaRuta = destino.absolutePath,
                nuevaRutaXopp = if (destino.name.endsWith(".xopp", ignoreCase = true)) destino.absolutePath else "",
            )
            vigilanteDrive.indexarArchivoEnBd(destino)
            refrescar()
            _ui.update { it.copy(mensajeEstado = "Movido a $nuevaMateria") }
            null
        } catch (t: Throwable) {
            "No se pudo mover: ${t.message}"
        }
    }

    fun eliminarCuaderno(cuaderno: CuadernoDesktopUi): Boolean = lock.withLock {
        return try {
            val archivo = cuaderno.archivo
            val sidecar = archivoSidecarBgPdf(archivo)
            if (sidecar != null) {
                RenderizadorPdfDesktop.cerrarArchivo(sidecar)
                if (sidecar.isFile) sidecar.delete()
            }
            if (cuaderno.esPdfSolo) {
                RenderizadorPdfDesktop.cerrarArchivo(archivo)
            }
            if (archivo.isFile) {
                archivo.delete()
            }
            baseDatos.eliminarPorId(cuaderno.id)
            refrescar()
            _ui.update { it.copy(mensajeEstado = "Eliminado «${cuaderno.titulo}»") }
            true
        } catch (t: Throwable) {
            _ui.update { it.copy(mensajeEstado = "No se pudo eliminar: ${t.message}") }
            false
        }
    }

    fun abrirCarpetaEnExplorador(archivo: File) {
        try {
            val os = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
            if (os.contains("win")) {
                if (archivo.exists()) {
                    ProcessBuilder("explorer.exe", "/select,${archivo.absolutePath}").start()
                } else {
                    val dir = archivo.parentFile?.takeIf { it.isDirectory } ?: config.apuntes
                    ProcessBuilder("explorer.exe", dir.absolutePath).start()
                }
            } else if (Desktop.isDesktopSupported()) {
                val dir = if (archivo.isDirectory) archivo else (archivo.parentFile ?: config.apuntes)
                Desktop.getDesktop().open(dir)
            }
        } catch (t: Throwable) {
            _ui.update { it.copy(mensajeEstado = "No se pudo abrir la carpeta: ${t.message}") }
        }
    }

    // --- Gestión de materias con GestorMateriasPuro (nucleo/) + persistencia en conexion.toml ---

    fun crearMateria(nombreRaw: String, colorArgb: Int): String? = lock.withLock {
        val nombre = GestorMateriasPuro.limpiarNombreMateria(nombreRaw)
        if (GestorMateriasPuro.esNombreReservado(nombre)) {
            return "Escribe un nombre válido (no puede estar vacío ni ser «Todas» o «Sin clasificar»)."
        }
        val clave = GestorMateriasPuro.normalizarClave(nombre)
        val yaExiste = _ui.value.materias.any {
            it.editable && (GestorMateriasPuro.normalizarClave(it.nombre) == clave ||
                GestorMateriasPuro.normalizarClave(it.corto) == clave)
        }
        if (yaExiste) {
            return "Ya existe una materia llamada «$nombre»."
        }

        materiasOcultas.remove(clave)
        materiasLocales.removeAll { GestorMateriasPuro.normalizarClave(it.nombre) == clave }
        materiasLocales.add(MateriaGuardada(nombre = nombre, corto = nombre, colorArgb = colorArgb))

        File(config.apuntes, nombre).mkdirs()
        persistirMateriasEnToml()
        refrescar()
        _ui.update { it.copy(mensajeEstado = "Materia «$nombre» añadida") }
        null
    }

    fun editarMateria(
        materia: MateriaDesktopUi,
        nuevoNombreRaw: String,
        nuevoColorArgb: Int?,
    ): String? = lock.withLock {
        val basePares = construirBaseMaterias()
        val resultado = GestorMateriasPuro.aplicarEdicion(
            base = basePares,
            locales = materiasLocales,
            ocultas = materiasOcultas,
            nombreAnterior = materia.nombre,
            cortoAnterior = materia.corto,
            nuevoNombreRaw = nuevoNombreRaw,
            nuevoColorArgb = nuevoColorArgb,
        )
        return when (resultado) {
            is ResultadoEdicionMateria.Error -> resultado.mensaje
            is ResultadoEdicionMateria.Exito -> {
                materiasLocales = resultado.localesActualizadas.toMutableList()
                materiasOcultas = resultado.ocultasActualizadas.toMutableSet()

                if (resultado.cambioNombre) {
                    val dirViejo = File(config.apuntes, materia.nombre)
                    val dirNuevo = File(config.apuntes, resultado.materia.nombre)
                    if (dirViejo.isDirectory && !mismoArchivo(dirViejo, dirNuevo)) {
                        fusionarOMoverDirectorio(dirViejo, dirNuevo)
                    }
                    // Tras mover carpetas en disco, actualizar rutas y materia en SQLite
                    baseDatos.renombrarMateriaEnNotas(materia.nombre, resultado.materia.nombre)
                    vigilanteDrive.escanearEIndexarTodo()

                    val cortoPrev = materiasCortas.remove(materia.nombre)
                    if (cortoPrev != null && cortoPrev.equals(materia.cortoVisible, ignoreCase = true) &&
                        !resultado.materia.nombre.equals(materia.nombre, ignoreCase = true)
                    ) {
                        // Solo conservar etiqueta corta personalizada si el usuario no cambió radicalmente el nombre
                    }
                    if (_ui.value.materiaSeleccionada.equals(materia.nombre, ignoreCase = true)) {
                        _ui.update { it.copy(materiaSeleccionada = resultado.materia.nombre) }
                    }
                }

                persistirMateriasEnToml()
                refrescar()
                _ui.update { it.copy(mensajeEstado = "Materia actualizada: ${resultado.materia.nombre}") }
                null
            }
        }
    }

    /**
     * Eliminación segura de una materia: los apuntes nunca se borran, se reasignan a `Sin clasificar`.
     */
    fun eliminarMateria(materia: MateriaDesktopUi): Boolean = lock.withLock {
        if (!materia.editable || GestorMateriasPuro.esNombreReservado(materia.nombre)) return false

        val dirMateria = File(config.apuntes, materia.nombre)
        val dirSinClasificar = File(config.apuntes, EstadoBibliotecaDesktopUi.SIN_CLASIFICAR)
        if (dirMateria.isDirectory) {
            fusionarOMoverDirectorio(dirMateria, dirSinClasificar)
        }

        baseDatos.reasignarMateriaEliminada(materia.nombre, EstadoBibliotecaDesktopUi.SIN_CLASIFICAR)
        vigilanteDrive.escanearEIndexarTodo()

        val kNombre = GestorMateriasPuro.normalizarClave(materia.nombre)
        val kCorto = GestorMateriasPuro.normalizarClave(materia.corto)
        if (kNombre.isNotEmpty()) materiasOcultas.add(kNombre)
        if (kCorto.isNotEmpty()) materiasOcultas.add(kCorto)
        materiasLocales.removeAll {
            GestorMateriasPuro.normalizarClave(it.nombre) == kNombre ||
                (kCorto.isNotEmpty() && GestorMateriasPuro.normalizarClave(it.corto) == kCorto)
        }
        materiasCortas.remove(materia.nombre)

        persistirMateriasEnToml()
        if (_ui.value.materiaSeleccionada.equals(materia.nombre, ignoreCase = true)) {
            _ui.update { it.copy(materiaSeleccionada = EstadoBibliotecaDesktopUi.TODAS) }
        }
        refrescar()
        _ui.update {
            it.copy(mensajeEstado = "Materia «${materia.nombre}» eliminada (apuntes movidos a Sin clasificar)")
        }
        true
    }

    private fun construirBaseMaterias(): List<Pair<String, String>> {
        val base = ArrayList<Pair<String, String>>()
        config.apuntes.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") && !it.name.startsWith("_") }
            ?.forEach { dir ->
                val nom = dir.name.trim()
                if (!GestorMateriasPuro.esNombreReservado(nom)) {
                    base.add(nom to nom)
                }
            }
        for ((mat, _) in baseDatos.materiasConConteo()) {
            if (!GestorMateriasPuro.esNombreReservado(mat)) {
                base.add(mat to mat)
            }
        }
        return base
    }

    private fun persistirMateriasEnToml() {
        try {
            val combinadas = GestorMateriasPuro.combinar(
                base = construirBaseMaterias(),
                locales = materiasLocales,
                ocultas = materiasOcultas,
            )
            ConfigToml.guardarMaterias(
                archivoToml = archivoConfig,
                materias = combinadas,
                ocultas = materiasOcultas,
                materiasCortasExtra = materiasCortas,
            )
        } catch (t: Throwable) {
            _ui.update { it.copy(mensajeEstado = "No se pudo guardar conexion.toml: ${t.message}") }
        }
    }

    private fun resolverEtiquetaCorta(nombre: String, corto: String): String {
        val k = GestorMateriasPuro.normalizarClave(nombre)
        val desdeToml = materiasCortas[nombre]
            ?: materiasCortas.entries.firstOrNull { GestorMateriasPuro.normalizarClave(it.key) == k }?.value
        if (!desdeToml.isNullOrBlank()) return desdeToml
        return ColoresMaterias.etiquetaCorta(nombre, corto)
    }

    private fun carpetaDestinoMateriaMes(materia: String): File =
        File(File(config.apuntes, materia), mesActual())

    private fun fusionarOMoverDirectorio(origen: File, destino: File) {
        if (!origen.isDirectory) return
        if (!destino.exists()) {
            try {
                destino.parentFile?.mkdirs()
                Files.move(origen.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
                return
            } catch (_: Throwable) {
            }
        }
        destino.mkdirs()
        origen.listFiles()?.forEach { hijo ->
            if (hijo.isDirectory) {
                fusionarOMoverDirectorio(hijo, File(destino, hijo.name))
            } else if (hijo.isFile) {
                val ext = if (hijo.extension.isNotBlank()) ".${hijo.extension}" else ""
                val destArchivo = resolverArchivoUnico(destino, hijo.nameWithoutExtension, ext)
                try {
                    RenderizadorPdfDesktop.cerrarArchivo(hijo)
                    moverArchivoSeguro(hijo, destArchivo)
                } catch (_: Throwable) {
                }
            }
        }
        if (origen.listFiles().isNullOrEmpty()) {
            origen.delete()
        }
    }

    override fun close() {
        servidorLocal?.close()
        servidorLocal = null
        archivadorBandejas.close()
        portapapelesWindows?.close()
        portapapelesWindows = null
        vigilanteDrive.close()
        executorIo.shutdownNow()
        baseDatos.close()
    }

    companion object {
        private val REGEX_MES = Regex("^\\d{4}-\\d{2}$")
        private val FMT_MES = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT)
        private val FMT_HORA = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
        private val FMT_DIA_MES = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("es"))
        private val FMT_DIA_MES_ANO = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("es"))

        private fun mesActual(): String = FMT_MES.format(LocalDate.now())

        internal fun formatearFechaRelativa(modificadoMs: Long): String {
            if (modificadoMs <= 0L) return ""
            val zona = ZoneId.systemDefault()
            val zdt = Instant.ofEpochMilli(modificadoMs).atZone(zona)
            val fecha = zdt.toLocalDate()
            val hoy = LocalDate.now(zona)
            return when {
                fecha == hoy -> "Hoy · ${FMT_HORA.format(zdt)}"
                fecha == hoy.minusDays(1) -> "Ayer"
                fecha.year == hoy.year -> FMT_DIA_MES.format(fecha).replace(".", "")
                else -> FMT_DIA_MES_ANO.format(fecha).replace(".", "")
            }
        }

        private fun limpiarNombreArchivo(raw: String): String =
            raw.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1F]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim(' ', '.')
                .take(90)
                .trim()

        private fun resolverArchivoUnico(carpeta: File, base: String, extensionConPunto: String): File {
            var cand = File(carpeta, "$base$extensionConPunto")
            var n = 2
            while (cand.exists()) {
                cand = File(carpeta, "$base-$n$extensionConPunto")
                n++
            }
            return cand
        }

        private fun archivoSidecarBgPdf(archivo: File): File? {
            if (!archivo.name.endsWith(".xopp", ignoreCase = true)) return null
            return File(archivo.parentFile ?: File("."), "${archivo.name}.${CodecXopp.FILENAME_PDF_ATTACH}")
        }

        @Throws(IOException::class)
        private fun moverArchivoSeguro(origen: File, destino: File) {
            destino.parentFile?.mkdirs()
            try {
                Files.move(origen.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (_: Throwable) {
                origen.copyTo(destino, overwrite = true)
                origen.delete()
            }
        }

        private fun mismoArchivo(a: File, b: File): Boolean = try {
            a.canonicalPath.equals(b.canonicalPath, ignoreCase = true)
        } catch (_: Throwable) {
            a.absolutePath.equals(b.absolutePath, ignoreCase = true)
        }
    }
}
