package com.conexion.apuntes.desktop.biblioteca

import androidx.compose.ui.graphics.Color
import com.conexion.apuntes.datos.GestorMateriasPuro
import com.conexion.apuntes.datos.ManifiestoActualizaciones
import com.conexion.apuntes.datos.ManifiestoEliminadosDrive
import com.conexion.apuntes.datos.ManifiestoMateriasDrive
import com.conexion.apuntes.datos.ManifiestoSincronizacionDrive
import com.conexion.apuntes.datos.MateriaGuardada
import com.conexion.apuntes.datos.PaqueteActualizacion
import com.conexion.apuntes.datos.RegistroBajaNota
import com.conexion.apuntes.datos.ResultadoEdicionMateria
import com.conexion.apuntes.desktop.datos.ActualizadorDesktop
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
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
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

data class EstadoActualizacionDesktopUi(
    val versionActual: String = ActualizadorDesktop.versionActual.versionName,
    val disponible: PaqueteActualizacion? = null,
    val avisoDescartado: Boolean = false,
    val verificando: Boolean = false,
    val enCurso: Boolean = false,
    val progresoTexto: String? = null,
    val error: String? = null,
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
    val rutaBuzonTableta: String? = null,
    val archivar: Boolean = true,
    val conflictoArchivadorEquipo: String? = null,
    val puertoServidor: Int = 8787,
    val servidorActivo: Boolean = false,
    val ipLocal: String = "",
    val claveServidor: String = "",
    val errorServidor: String? = null,
    val escaneando: Boolean = false,
    val totalNotas: Int = 0,
    val mensajeEstado: String? = null,
    val actualizacion: EstadoActualizacionDesktopUi = EstadoActualizacionDesktopUi(),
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
    iniciarServiciosRedAlCrear: Boolean = false,
    private val onArchivoRemotoActualizado: (File, String) -> Unit = { _, _ -> },
    private val onArchivosEliminados: (Set<File>, Set<String>) -> Unit = { _, _ -> },
    private val onAudiosActualizados: () -> Unit = {},
    private val onSolicitarCierreParaActualizar: () -> Unit = {},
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
    var servidorLocal: ServidorLocalDesktop? = null
        private set

    private var materiasLocales: MutableList<MateriaGuardada> = ArrayList()
    private var materiasOcultas: MutableSet<String> = LinkedHashSet()
    private var materiasCortas: MutableMap<String, String> = LinkedHashMap()

    private var ultimoMtimeManifiestoMaterias: Long = 0L
    private var ultimoUtcManifiestoMaterias: Long = 0L
    private var ultimoMtimeManifiestoEliminados: Long = 0L
    private var ultimoMtimeManifiestoActualizacion: Long = 0L
    private var vigilanteManifiestos: ScheduledExecutorService? = null

    private val archivoManifiestoMaterias: File
        get() = File(config.raiz, ManifiestoSincronizacionDrive.ARCHIVO_MATERIAS)

    private val archivoManifiestoEliminados: File
        get() = File(config.raiz, ManifiestoSincronizacionDrive.ARCHIVO_ELIMINADOS)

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
        materiasOcultas = ManifiestoSincronizacionDrive.expandirOcultasConAliases(config.materiasOcultas).toMutableSet()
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
            proveedorMateriasOcultas = { materiasOcultas.toSet() },
            onConflictoArchivador = { equipoPropietario ->
                _ui.update { st ->
                    if (st.conflictoArchivadorEquipo == equipoPropietario) st
                    else st.copy(
                        conflictoArchivadorEquipo = equipoPropietario,
                        mensajeEstado = if (equipoPropietario != null) {
                            "Archivado pausado: «$equipoPropietario» ya es el Archivador en Drive. Cambia este equipo a Lector/Editor en PC + Drive."
                        } else {
                            st.mensajeEstado
                        },
                    )
                }
            },
            onArchivadoCompletado = { resumen ->
                if (resumen.huboCambios) {
                    refrescar()
                    onAudiosActualizados()
                }
            },
        )

        // Sincronizar manifiestos compartidos de Drive (`materias.json`, `eliminados.json`, `actualizaciones.json`) al arrancar
        sincronizarManifiestoMateriasConDrive(publicarSiNoExiste = true)
        sincronizarManifiestoEliminadosConDrive()
        verificarActualizacionSilenciosa(forzar = true)

        if (iniciarServiciosRedAlCrear) {
            if (config.archivar) {
                archivadorBandejas.iniciar()
            }
            val srv = ServidorLocalDesktop(
                proveedorConfig = { config },
                baseDatos = baseDatos,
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
                rutaBuzonTableta = config.buzonTableta?.takeIf { d -> d.isDirectory }?.absolutePath,
                archivar = config.archivar,
                puertoServidor = if (srvActual != null && srvActual.puertoActivo > 0) srvActual.puertoActivo else config.puerto,
                servidorActivo = srvActual?.activo == true,
                ipLocal = ip,
                claveServidor = config.clave,
                errorServidor = srvActual?.ultimoErrorInicio,
                escaneando = iniciarVigilanteAlCrear,
            )
        }

        // Cargar inmediatamente lo ya indexado en SQLite local para 0 latencia al abrir
        refrescar()

        if (iniciarVigilanteAlCrear) {
            vigilanteDrive.iniciar(escanearAlInicio = true)
            val sched = Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "apuntes-drive-manifiestos").apply { isDaemon = true }
            }
            sched.scheduleWithFixedDelay(
                {
                    try {
                        val cambioMat = sincronizarManifiestoMateriasConDrive(publicarSiNoExiste = false)
                        val cambioBajas = sincronizarManifiestoEliminadosConDrive()
                        verificarActualizacionSilenciosa(forzar = false)
                        if (cambioMat || cambioBajas) {
                            refrescar()
                        }
                    } catch (_: Throwable) {
                    }
                },
                4_000L,
                4_000L,
                TimeUnit.MILLISECONDS,
            )
            vigilanteManifiestos = sched
        }
    }

    /** Cambia en vivo el rol `archivar = true/false` (PC principal vs Laptop 2-en-1) desde el modal `PC + Drive`. */
    fun cambiarRolArchivar(nuevoArchivar: Boolean) = lock.withLock {
        if (config.archivar == nuevoArchivar && _ui.value.conflictoArchivadorEquipo == null) return@withLock
        ConfigToml.guardarArchivar(nuevoArchivar, archivoConfig)
        config = config.copy(archivar = nuevoArchivar)
        if (nuevoArchivar) {
            archivadorBandejas.reclamarPropiedadArchivadorAhora()
            if (servidorLocal != null) {
                archivadorBandejas.iniciar()
            }
        } else {
            if (servidorLocal != null) {
                archivadorBandejas.close()
            }
            archivadorBandejas.liberarPropiedadArchivadorSiEsMia()
        }
        _ui.update {
            it.copy(
                archivar = nuevoArchivar,
                conflictoArchivadorEquipo = null,
                mensajeEstado = if (nuevoArchivar) {
                    "Rol cambiado a PC principal (Archivador activado)"
                } else {
                    "Rol cambiado a Laptop / 2-en-1 (solo lectura/edición, sin archivar bandejas)"
                },
            )
        }
    }

    /** Copia la dirección `ip:puerto` al portapapeles de Windows para configurar la tableta. */
    fun copiarDireccionServidor() {
        val est = _ui.value
        val host = est.ipLocal.ifBlank { ServidorLocalDesktop.ipLocal() }
        val texto = "$host:${est.puertoServidor}"
        copiarAlPortapapelesLocal(texto)
        _ui.update { it.copy(mensajeEstado = "Dirección copiada: $texto") }
    }

    /** Copia la clave de conexión al portapapeles de Windows para configurar la tableta. */
    fun copiarClaveServidor() {
        val clave = config.clave
        if (clave.isBlank()) return
        copiarAlPortapapelesLocal(clave)
        _ui.update { it.copy(mensajeEstado = "Clave copiada al portapapeles") }
    }

    private fun copiarAlPortapapelesLocal(texto: String) {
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
                onArchivosEliminados(setOf(evento.archivo), emptySet())
                refrescar()
            }
            is EventoDrive.AudioActualizado -> {
                onAudiosActualizados()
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
                sincronizarManifiestoMateriasConDrive(publicarSiNoExiste = false)
                sincronizarManifiestoEliminadosConDrive()
                verificarActualizacionSilenciosa(forzar = true)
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
        val ocultasExp = ManifiestoSincronizacionDrive.expandirOcultasConAliases(materiasOcultas)
        val conteoPorClave = LinkedHashMap<String, Int>()
        val nombrePorClave = LinkedHashMap<String, String>()

        for (n in todasNotas) {
            val matCruda = n.materia.trim().ifBlank { EstadoBibliotecaDesktopUi.SIN_CLASIFICAR }
            val mat = if (esMateriaOcultaOColision(matCruda, ocultasExp)) {
                EstadoBibliotecaDesktopUi.SIN_CLASIFICAR
            } else {
                matCruda
            }
            val k = ManifiestoSincronizacionDrive.claveCanonicaMateria(mat)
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

        val etiquetasVisiblesVistas = HashSet<String>()
        for (m in combinadas) {
            val k = ManifiestoSincronizacionDrive.claveCanonicaMateria(m.nombre)
            val color = ColoresMaterias.colorDe(m.nombre, m.colorArgb)
            val cortoVisible = resolverEtiquetaCorta(m.nombre, m.corto)
            val kVisible = GestorMateriasPuro.normalizarClave(cortoVisible)
            if (kVisible.isNotEmpty() && !etiquetasVisiblesVistas.add(kVisible)) continue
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

        val notasFiltradas = if (selValida.equals(EstadoBibliotecaDesktopUi.SIN_CLASIFICAR, ignoreCase = true)) {
            baseDatos.buscar(
                consulta = estadoActual.consultaBusqueda,
                materia = EstadoBibliotecaDesktopUi.TODAS,
                orden = estadoActual.orden,
                limite = 400,
            ).filter { n ->
                val m = n.materia.trim()
                m.isBlank() ||
                    m.equals(EstadoBibliotecaDesktopUi.SIN_CLASIFICAR, ignoreCase = true) ||
                    esMateriaOcultaOColision(m, ocultasExp)
            }
        } else {
            baseDatos.buscar(
                consulta = estadoActual.consultaBusqueda,
                materia = selValida,
                orden = estadoActual.orden,
                limite = 400,
            )
        }

        val tarjetasCrudas = notasFiltradas.map { nota ->
            mapearTarjeta(nota, mapaColorPorClave, mapaCortoPorClave)
        }
        // Evitar tarjetas PDF espejo duplicadas cuando ya existe el mismo cuaderno editable `.xopp`
        // (incluso si el .pdf heredado quedó en otra carpeta alias como Arqui vs Arquitectura).
        val clavesXopp = tarjetasCrudas
            .filter { !it.esPdfSolo }
            .map { "${GestorMateriasPuro.normalizarClave(it.titulo)}|${GestorMateriasPuro.normalizarClave(it.materiaCortaVisible)}" }
            .toSet()
        val tarjetas = tarjetasCrudas.filter { t ->
            if (!t.esPdfSolo) return@filter true
            val clave = "${GestorMateriasPuro.normalizarClave(t.titulo)}|${GestorMateriasPuro.normalizarClave(t.materiaCortaVisible)}"
            clave !in clavesXopp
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

    private fun esMateriaOcultaOColision(nombreMateria: String, ocultasExp: Set<String>): Boolean {
        val limpio = nombreMateria.trim()
        if (limpio.isEmpty() || GestorMateriasPuro.esNombreReservado(limpio)) return false
        if (ManifiestoSincronizacionDrive.esNombreColisionDrive(limpio)) return true
        val base = ManifiestoSincronizacionDrive.quitarSufijoColisionDrive(limpio)
        return GestorMateriasPuro.normalizarClave(limpio) in ocultasExp ||
            GestorMateriasPuro.normalizarClave(base) in ocultasExp ||
            ManifiestoSincronizacionDrive.claveCanonicaMateria(base) in ocultasExp
    }

    private fun mapearTarjeta(
        nota: NotaIndexada,
        mapaColor: Map<String, Color>,
        mapaCorto: Map<String, String>,
    ): CuadernoDesktopUi {
        val ocultasExp = ManifiestoSincronizacionDrive.expandirOcultasConAliases(materiasOcultas)
        val matCruda = nota.materia.trim().ifBlank { EstadoBibliotecaDesktopUi.SIN_CLASIFICAR }
        val esOculta = esMateriaOcultaOColision(matCruda, ocultasExp)
        val mat = if (esOculta) EstadoBibliotecaDesktopUi.SIN_CLASIFICAR else matCruda
        val kMat = GestorMateriasPuro.normalizarClave(mat)
        val colorMat = if (esOculta || mat.equals(EstadoBibliotecaDesktopUi.SIN_CLASIFICAR, ignoreCase = true)) {
            ColoresMaterias.Todas
        } else {
            mapaColor[kMat] ?: ColoresMaterias.colorDe(mat)
        }
        val cortoMat = if (esOculta) {
            EstadoBibliotecaDesktopUi.SIN_CLASIFICAR
        } else {
            mapaCorto[kMat] ?: resolverEtiquetaCorta(mat, mat)
        }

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
            val audiosViejos = if (actual.name.endsWith(".xopp", ignoreCase = true)) {
                extraerAudiosDeXopp(actual)
            } else {
                emptyList()
            }
            if (sidecarViejo != null) RenderizadorPdfDesktop.cerrarArchivo(sidecarViejo)
            if (cuaderno.esPdfSolo) RenderizadorPdfDesktop.cerrarArchivo(actual)

            moverArchivoSeguro(actual, destino)
            if (sidecarViejo != null && sidecarViejo.isFile && sidecarNuevo != null) {
                moverArchivoSeguro(sidecarViejo, sidecarNuevo)
            }
            for (audioOrig in audiosViejos) {
                val destAudio = File(carpetaDestino, audioOrig.name)
                if (audioOrig.isFile && !mismoArchivo(audioOrig, destAudio)) {
                    try {
                        moverArchivoSeguro(audioOrig, destAudio)
                    } catch (_: Throwable) {
                    }
                }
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

    fun eliminarCuaderno(cuaderno: CuadernoDesktopUi): Boolean =
        eliminarCuadernos(listOf(cuaderno)) > 0

    /**
     * Elimina 1 o varios cuadernos (`.xopp`, `.xopp.bg.pdf`, `.pdf` espejo hermano y copias en
     * `Apuntes-tableta/`), registra la baja en `Apuntes/eliminados.json` para propagarla a los
     * demás dispositivos y cierra las pestañas abiertas correspondientes en el Editor.
     */
    fun eliminarCuadernos(cuadernos: List<CuadernoDesktopUi>): Int = lock.withLock {
        if (cuadernos.isEmpty()) return@withLock 0
        val ahoraMs = System.currentTimeMillis()
        val bajas = ArrayList<RegistroBajaNota>(cuadernos.size)
        val archivosBorrados = LinkedHashSet<File>()
        val docIdsBorrados = LinkedHashSet<String>()
        var eliminados = 0

        for (cuaderno in cuadernos) {
            try {
                val archivo = cuaderno.archivo
                val audiosNota = if (archivo.name.endsWith(".xopp", ignoreCase = true)) {
                    extraerAudiosDeXopp(archivo)
                } else {
                    emptyList()
                }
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
                for (audioFile in audiosNota) {
                    if (audioFile.isFile) audioFile.delete()
                }
                // Borrar también posible .pdf espejo con el mismo nombre base en la misma carpeta
                if (archivo.name.endsWith(".xopp", ignoreCase = true)) {
                    val pdfHermano = File(archivo.parentFile ?: File("."), "${archivo.nameWithoutExtension}.pdf")
                    if (pdfHermano.isFile) {
                        RenderizadorPdfDesktop.cerrarArchivo(pdfHermano)
                        pdfHermano.delete()
                    }
                }
                limpiarCopiasEnBuzonTableta(cuaderno.docId, cuaderno.titulo, archivo.nameWithoutExtension)

                baseDatos.eliminarPorId(cuaderno.id)
                archivosBorrados.add(archivo)
                if (cuaderno.docId.isNotBlank()) docIdsBorrados.add(cuaderno.docId)
                bajas.add(
                    ManifiestoSincronizacionDrive.crearRegistroBaja(
                        docId = cuaderno.docId,
                        titulo = cuaderno.titulo,
                        nombreArchivo = archivo.name,
                        materia = cuaderno.materia,
                        eliminadoUtc = ahoraMs,
                    ),
                )
                eliminados++
            } catch (_: Throwable) {
            }
        }

        if (bajas.isNotEmpty()) {
            registrarBajasEnDrive(bajas, ahoraMs)
        }
        if (archivosBorrados.isNotEmpty() || docIdsBorrados.isNotEmpty()) {
            onArchivosEliminados(archivosBorrados, docIdsBorrados)
        }
        refrescar()
        val msg = when {
            eliminados == 0 -> "No se pudo eliminar el apunte"
            eliminados == 1 -> "Eliminado «${cuadernos.first().titulo}»"
            else -> "$eliminados apuntes eliminados"
        }
        _ui.update { it.copy(mensajeEstado = msg) }
        eliminados
    }

    private fun extraerAudiosDeXopp(archivoXopp: File): List<File> {
        val dir = archivoXopp.parentFile ?: return emptyList()
        return try {
            val doc = CodecXopp.leerArchivo(archivoXopp)
            com.conexion.apuntes.motor.UtilAudioXopp.archivosAudioReferenciados(doc)
                .mapNotNull { com.conexion.apuntes.motor.UtilAudioXopp.resolverArchivoAudioEnCarpeta(dir, it) }
        } catch (_: Throwable) {
            emptyList()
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

        val equivalentes = ManifiestoSincronizacionDrive.clavesEquivalentesMateria(nombre, nombre)
        materiasOcultas.removeAll(equivalentes)
        materiasLocales.removeAll { GestorMateriasPuro.normalizarClave(it.nombre) in equivalentes }
        materiasLocales.add(MateriaGuardada(nombre = nombre, corto = nombre, colorArgb = colorArgb))

        File(config.apuntes, nombre).mkdirs()
        persistirMateriasEnToml()
        publicarManifiestoMateriasEnDrive()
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
                publicarManifiestoMateriasEnDrive()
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

        val equivalentes = ManifiestoSincronizacionDrive.clavesEquivalentesMateria(materia.nombre, materia.corto)
        val dirSinClasificar = File(config.apuntes, EstadoBibliotecaDesktopUi.SIN_CLASIFICAR)

        // Mover contenido (si existiera) y limpiar tanto la carpeta principal como carpetas alias vacías (ej. `Arqui`)
        config.apuntes.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") && !it.name.startsWith("_") }
            ?.filter { GestorMateriasPuro.normalizarClave(it.name) in equivalentes }
            ?.forEach { dirMatch ->
                fusionarOMoverDirectorio(dirMatch, dirSinClasificar)
                eliminarDirectorioVacioRecursivo(dirMatch)
            }

        baseDatos.reasignarMateriaEliminada(materia.nombre, EstadoBibliotecaDesktopUi.SIN_CLASIFICAR)
        vigilanteDrive.escanearEIndexarTodo()

        materiasOcultas.addAll(equivalentes)
        materiasLocales.removeAll {
            GestorMateriasPuro.normalizarClave(it.nombre) in equivalentes ||
                GestorMateriasPuro.normalizarClave(it.corto) in equivalentes
        }
        materiasCortas.remove(materia.nombre)

        persistirMateriasEnToml()
        publicarManifiestoMateriasEnDrive()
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

    // --- Sincronización compartida en Drive (`Apuntes/materias.json` y `Apuntes/eliminados.json`) ---

    private fun sincronizarManifiestoMateriasConDrive(publicarSiNoExiste: Boolean): Boolean = lock.withLock {
        val archivo = archivoManifiestoMaterias
        if (!archivo.isFile) {
            if (publicarSiNoExiste && (materiasLocales.isNotEmpty() || materiasOcultas.isNotEmpty())) {
                publicarManifiestoMateriasEnDrive()
            }
            limpiarCarpetasMateriasOcultasVacias()
            return@withLock false
        }
        val mtime = archivo.lastModified()
        if (mtime > 0L && mtime == ultimoMtimeManifiestoMaterias) return@withLock false
        val texto = try {
            archivo.readText(Charsets.UTF_8)
        } catch (_: Throwable) {
            return@withLock false
        }
        val remoto = ManifiestoSincronizacionDrive.decodificarMateriasJson(texto) ?: return@withLock false
        ultimoMtimeManifiestoMaterias = mtime
        if (remoto.actualizadoUtc <= ultimoUtcManifiestoMaterias && ultimoUtcManifiestoMaterias > 0L) {
            limpiarCarpetasMateriasOcultasVacias()
            return@withLock false
        }
        ultimoUtcManifiestoMaterias = remoto.actualizadoUtc

        val nuevasOcultas = ManifiestoSincronizacionDrive.expandirOcultasConAliases(remoto.ocultas)
        val nuevasLocales = remoto.materias.toMutableList()
        val nuevasCortas = LinkedHashMap(remoto.cortasPersonalizadas)

        val huboCambio = nuevasOcultas != materiasOcultas ||
            nuevasLocales != materiasLocales ||
            nuevasCortas != materiasCortas

        if (huboCambio) {
            materiasOcultas = nuevasOcultas.toMutableSet()
            materiasLocales = nuevasLocales
            materiasCortas = nuevasCortas
            persistirMateriasEnToml()
        }
        limpiarCarpetasMateriasOcultasVacias()
        huboCambio
    }

    /**
     * Si este equipo es el archivador (`archivar = true`), borra únicamente carpetas **vacías**
     * dentro de `Apuntes/Clases/` que correspondan a materias eliminadas (`materiasOcultas`).
     * Nunca borra una carpeta que todavía contenga archivos.
     */
    private fun limpiarCarpetasMateriasOcultasVacias() {
        if (!config.archivar) return
        val ocultasExp = ManifiestoSincronizacionDrive.expandirOcultasConAliases(materiasOcultas)
        val carpetas = config.apuntes.listFiles() ?: return
        for (dir in carpetas) {
            if (!dir.isDirectory || dir.name.startsWith(".") || dir.name.startsWith("_")) continue
            val nom = dir.name.trim()
            if (GestorMateriasPuro.esNombreReservado(nom)) continue
            val esColisionDrive = ManifiestoSincronizacionDrive.esNombreColisionDrive(nom)
            val nomBase = ManifiestoSincronizacionDrive.quitarSufijoColisionDrive(nom)
            val kNorm = GestorMateriasPuro.normalizarClave(nom)
            val kBase = GestorMateriasPuro.normalizarClave(nomBase)
            val kCanon = ManifiestoSincronizacionDrive.claveCanonicaMateria(nomBase)
            val debeLimpiar = esColisionDrive || kNorm in ocultasExp || kBase in ocultasExp || kCanon in ocultasExp
            if (debeLimpiar && estaDirectorioSinArchivos(dir)) {
                eliminarDirectorioVacioRecursivo(dir)
            }
        }
    }

    private fun estaDirectorioSinArchivos(dir: File): Boolean {
        val hijos = dir.listFiles() ?: return true
        for (h in hijos) {
            if (h.isFile) return false
            if (h.isDirectory && !estaDirectorioSinArchivos(h)) return false
        }
        return true
    }

    private fun publicarManifiestoMateriasEnDrive() {
        try {
            val ahora = System.currentTimeMillis()
            val ocultasExp = ManifiestoSincronizacionDrive.expandirOcultasConAliases(materiasOcultas)
            val combinadas = GestorMateriasPuro.combinar(
                base = construirBaseMaterias(),
                locales = materiasLocales,
                ocultas = ocultasExp,
            )
            val man = ManifiestoMateriasDrive(
                actualizadoUtc = ahora,
                materias = combinadas,
                ocultas = ocultasExp,
                cortasPersonalizadas = LinkedHashMap(materiasCortas),
            )
            escribirArchivoDriveAtomico(archivoManifiestoMaterias, ManifiestoSincronizacionDrive.codificarMateriasJson(man))
            ultimoUtcManifiestoMaterias = ahora
            ultimoMtimeManifiestoMaterias = archivoManifiestoMaterias.lastModified()
            limpiarCarpetasMateriasOcultasVacias()
        } catch (_: Throwable) {
        }
    }

    // --- Auto-actualizador Windows (`Apuntes/app/actualizaciones.json`, F3.A9) ---

    private fun verificarActualizacionSilenciosa(forzar: Boolean) {
        val archivo = ActualizadorDesktop.archivoManifiesto(config.raiz)
        if (!archivo.isFile) {
            if (forzar) {
                _ui.update { st ->
                    st.copy(actualizacion = st.actualizacion.copy(disponible = null, verificando = false))
                }
            }
            return
        }
        val mtime = archivo.lastModified()
        val hayPendienteSinBinario = ActualizadorDesktop.buscarActualizacion(
            carpetaRaizApuntes = config.raiz,
            exigirBinarioEnDrive = false,
            dirDatosApp = directorioDatosApp,
        )
        if (!forzar && mtime > 0L && mtime == ultimoMtimeManifiestoActualizacion &&
            (_ui.value.actualizacion.disponible != null || hayPendienteSinBinario == null)
        ) {
            return
        }

        val paquete = ActualizadorDesktop.buscarActualizacion(
            carpetaRaizApuntes = config.raiz,
            exigirBinarioEnDrive = true,
            dirDatosApp = directorioDatosApp,
        )
        if (paquete != null || hayPendienteSinBinario == null) {
            ultimoMtimeManifiestoActualizacion = mtime
        }
        _ui.update { st ->
            val anterior = st.actualizacion.disponible
            val descartado = if (paquete != null && anterior?.versionCode == paquete.versionCode) {
                st.actualizacion.avisoDescartado
            } else {
                false
            }
            st.copy(
                actualizacion = st.actualizacion.copy(
                    disponible = paquete,
                    avisoDescartado = descartado,
                    verificando = false,
                    error = if (paquete != null) null else st.actualizacion.error,
                ),
            )
        }
    }

    /** Consulta manualmente `Apuntes/app/actualizaciones.json` y muestra resultado al usuario. */
    fun buscarActualizacionesAhora() {
        if (_ui.value.actualizacion.enCurso) return
        _ui.update { st ->
            st.copy(actualizacion = st.actualizacion.copy(verificando = true, error = null))
        }
        executorIo.execute {
            try {
                verificarActualizacionSilenciosa(forzar = true)
                val disp = _ui.value.actualizacion.disponible
                if (disp != null) {
                    _ui.update { st ->
                        st.copy(
                            actualizacion = st.actualizacion.copy(avisoDescartado = false, verificando = false),
                            mensajeEstado = "Actualización v${disp.versionName} disponible.",
                        )
                    }
                } else {
                    val pendienteSync = ActualizadorDesktop.buscarActualizacion(
                        carpetaRaizApuntes = config.raiz,
                        exigirBinarioEnDrive = false,
                        dirDatosApp = directorioDatosApp,
                    )
                    val msg = if (pendienteSync != null) {
                        "v${pendienteSync.versionName} anunciada, pero Google Drive aún está sincronizando ${pendienteSync.archivo}."
                    } else {
                        "Ya tienes la última versión (v${ActualizadorDesktop.versionActual.versionName})."
                    }
                    _ui.update { st ->
                        st.copy(
                            actualizacion = st.actualizacion.copy(verificando = false),
                            mensajeEstado = msg,
                        )
                    }
                }
            } catch (t: Throwable) {
                _ui.update { st ->
                    st.copy(
                        actualizacion = st.actualizacion.copy(
                            verificando = false,
                            error = t.message ?: "No se pudo verificar actualizaciones",
                        ),
                    )
                }
            }
        }
    }

    fun descartarAvisoActualizacion() {
        _ui.update { st ->
            st.copy(actualizacion = st.actualizacion.copy(avisoDescartado = true))
        }
    }

    /** Verifica SHA-256 del paquete en Drive, lanza el actualizador desatendido y cierra esta ventana. */
    fun instalarActualizacionDisponible() {
        val pkg = _ui.value.actualizacion.disponible ?: return
        if (_ui.value.actualizacion.enCurso) return
        _ui.update { st ->
            st.copy(
                actualizacion = st.actualizacion.copy(
                    enCurso = true,
                    avisoDescartado = false,
                    progresoTexto = "Preparando actualización v${pkg.versionName}…",
                    error = null,
                ),
            )
        }
        executorIo.execute {
            try {
                ActualizadorDesktop.prepararYLanzarActualizacion(
                    carpetaRaizApuntes = config.raiz,
                    paquete = pkg,
                    dirDatosApp = directorioDatosApp,
                    onProgreso = { msg ->
                        _ui.update { st ->
                            st.copy(actualizacion = st.actualizacion.copy(progresoTexto = msg))
                        }
                    },
                    onSolicitarCierre = {
                        onSolicitarCierreParaActualizar()
                    },
                )
            } catch (t: Throwable) {
                _ui.update { st ->
                    st.copy(
                        actualizacion = st.actualizacion.copy(
                            enCurso = false,
                            progresoTexto = null,
                            error = t.message ?: "No se pudo iniciar la actualización",
                        ),
                        mensajeEstado = t.message ?: "No se pudo iniciar la actualización",
                    )
                }
            }
        }
    }

    private fun registrarBajasEnDrive(bajasNuevas: List<RegistroBajaNota>, ahoraMs: Long) {
        try {
            val actual = if (archivoManifiestoEliminados.isFile) {
                ManifiestoSincronizacionDrive.decodificarEliminadosJson(
                    archivoManifiestoEliminados.readText(Charsets.UTF_8),
                ) ?: ManifiestoEliminadosDrive()
            } else {
                ManifiestoEliminadosDrive()
            }
            val actualizado = ManifiestoSincronizacionDrive.registrarBajas(actual, bajasNuevas, ahoraMs)
            escribirArchivoDriveAtomico(
                archivoManifiestoEliminados,
                ManifiestoSincronizacionDrive.codificarEliminadosJson(actualizado),
            )
            ultimoMtimeManifiestoEliminados = archivoManifiestoEliminados.lastModified()
        } catch (_: Throwable) {
        }
    }

    /** Aplica bajas registradas en `Apuntes/eliminados.json` (ej. eliminadas en la Tablet o en la otra PC). */
    private fun sincronizarManifiestoEliminadosConDrive(): Boolean = lock.withLock {
        val archivo = archivoManifiestoEliminados
        if (!archivo.isFile) return@withLock false
        val mtime = archivo.lastModified()
        if (mtime > 0L && mtime == ultimoMtimeManifiestoEliminados) return@withLock false
        val texto = try {
            archivo.readText(Charsets.UTF_8)
        } catch (_: Throwable) {
            return@withLock false
        }
        val man = ManifiestoSincronizacionDrive.decodificarEliminadosJson(texto) ?: return@withLock false
        ultimoMtimeManifiestoEliminados = mtime
        if (man.bajas.isEmpty()) return@withLock false

        var huboCambios = false
        val archivosBorrados = LinkedHashSet<File>()
        val docIdsBorrados = LinkedHashSet<String>()
        for (nota in baseDatos.todas(CriterioOrdenBiblioteca.RECIENTES)) {
            val f = File(nota.rutaXopp.ifBlank { nota.ruta })
            val modMs = if (f.isFile) f.lastModified() else nota.modificadoMs
            val baja = ManifiestoSincronizacionDrive.buscarBajaAplicable(
                bajas = man.bajas,
                docId = nota.docId,
                titulo = nota.titulo,
                nombreArchivo = f.name,
                materia = nota.materia,
                modificadoLocalMs = modMs,
            ) ?: continue

            if (f.isFile) {
                val sidecar = archivoSidecarBgPdf(f)
                if (sidecar != null && sidecar.isFile) {
                    RenderizadorPdfDesktop.cerrarArchivo(sidecar)
                    sidecar.delete()
                }
                RenderizadorPdfDesktop.cerrarArchivo(f)
                f.delete()
            }
            limpiarCopiasEnBuzonTableta(nota.docId, nota.titulo, f.nameWithoutExtension)
            baseDatos.eliminarPorId(nota.id)
            archivosBorrados.add(f)
            if (nota.docId.isNotBlank()) docIdsBorrados.add(nota.docId)
            huboCambios = true
        }
        if (archivosBorrados.isNotEmpty() || docIdsBorrados.isNotEmpty()) {
            onArchivosEliminados(archivosBorrados, docIdsBorrados)
        }
        huboCambios
    }

    private fun limpiarCopiasEnBuzonTableta(docId: String, titulo: String, nombreBase: String) {
        val buzon = config.buzonTableta?.takeIf { it.isDirectory } ?: return
        val titNorm = ManifiestoSincronizacionDrive.normalizarTituloNota(titulo)
        val baseNorm = ManifiestoSincronizacionDrive.normalizarTituloNota(nombreBase)
        try {
            buzon.walkTopDown().maxDepth(3).filter { it.isFile }.forEach { f ->
                val fNorm = ManifiestoSincronizacionDrive.normalizarTituloNota(f.name)
                val coincideNombre = (titNorm.isNotEmpty() && fNorm == titNorm) ||
                    (baseNorm.isNotEmpty() && fNorm == baseNorm)
                val coincideMeta = docId.isNotBlank() &&
                    f.name.endsWith(".conexion.json", ignoreCase = true) &&
                    try { f.readText(Charsets.UTF_8).contains(docId, ignoreCase = true) } catch (_: Throwable) { false }
                if (coincideNombre || coincideMeta) {
                    try { f.delete() } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun eliminarDirectorioVacioRecursivo(dir: File) {
        if (!dir.isDirectory) return
        try {
            dir.listFiles()?.forEach { hijo ->
                if (hijo.isDirectory) eliminarDirectorioVacioRecursivo(hijo)
            }
            val hijos = dir.listFiles()
            if (hijos != null && hijos.isEmpty()) {
                dir.delete()
            }
        } catch (_: Throwable) {
        }
    }

    private fun escribirArchivoDriveAtomico(destino: File, contenido: String) {
        destino.parentFile?.mkdirs()
        val tmp = File(destino.parentFile ?: File("."), ".${destino.name}.tmp")
        try {
            tmp.writeText(contenido, Charsets.UTF_8)
            var intento = 0
            while (true) {
                try {
                    Files.move(
                        tmp.toPath(),
                        destino.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                    break
                } catch (_: Throwable) {
                    try {
                        Files.move(tmp.toPath(), destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
                        break
                    } catch (e: Throwable) {
                        intento++
                        if (intento >= 3) {
                            destino.writeText(contenido, Charsets.UTF_8)
                            tmp.delete()
                            break
                        }
                        try { Thread.sleep(120L) } catch (_: InterruptedException) {}
                    }
                }
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    override fun close() {
        vigilanteManifiestos?.shutdownNow()
        vigilanteManifiestos = null
        servidorLocal?.close()
        servidorLocal = null
        archivadorBandejas.close()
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
