package com.conexion.apuntes.ui.biblioteca

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.conexion.apuntes.Drive
import com.conexion.apuntes.Envio
import com.conexion.apuntes.Portapapeles
import com.conexion.apuntes.datos.ActualizadorAndroid
import com.conexion.apuntes.datos.BaseDatosApuntes
import com.conexion.apuntes.datos.EstadoSync
import com.conexion.apuntes.datos.GestorMaterias
import com.conexion.apuntes.datos.ManifiestoActualizaciones
import com.conexion.apuntes.datos.NotaRemotaPc
import com.conexion.apuntes.datos.OrigenNotaRemota
import com.conexion.apuntes.datos.PaqueteActualizacion
import com.conexion.apuntes.datos.RegistroCuaderno
import com.conexion.apuntes.datos.SincronizadorBidireccional
import com.conexion.apuntes.datos.RepositorioApuntes
import com.conexion.apuntes.datos.ResultadoEdicionMateria
import androidx.compose.ui.graphics.toArgb
import com.conexion.apuntes.documento.DimensionesPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.ui.tema.ColoresMaterias
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class TipoMiniatura { CALC, PDF, GRAPH }

enum class TipoEstadoCuaderno { OK, QUEUE, PC, REMOTE }

enum class OrdenBiblioteca(val codigo: String, val etiqueta: String) {
    RECIENTES("recientes", "Recientes"),
    TITULO("titulo", "Título A–Z"),
    PAGINAS("paginas", "Más páginas");

    companion object {
        fun desdeCodigo(codigo: String?): OrdenBiblioteca =
            entries.firstOrNull { it.codigo == codigo } ?: RECIENTES
    }
}

data class MateriaUi(
    val id: String,
    val nombreCompleto: String,
    val cortoVisible: String,
    val codigoCorto: String,
    val color: Color,
    val conteo: Int,
)

data class CuadernoUi(
    val id: String,
    val titulo: String,
    val materiaNombre: String,
    val materiaCortaVisible: String,
    val materiaCodigo: String,
    val color: Color,
    val paginas: Int,
    val paginaActual: Int,
    val formato: String,
    val formatoCorto: String,
    val estadoTexto: String,
    val estadoTipo: TipoEstadoCuaderno,
    val tipoPapel: String,
    val miniatura: TipoMiniatura,
    val actualizado: String,
    val modificadoMs: Long = 0L,
    val rutaPreview: String = "",
    val esRemoto: Boolean = false,
    val notaRemota: NotaRemotaPc? = null,
)

data class EstadoActualizacionAndroidUi(
    val versionActual: String = "",
    val disponible: PaqueteActualizacion? = null,
    val avisoDescartado: Boolean = false,
    val descargando: Boolean = false,
    val progreso: Float = 0f,
    val progresoTexto: String? = null,
    val apkListo: Boolean = false,
    val error: String? = null,
)

data class EstadoBibliotecaUi(
    val materias: List<MateriaUi> = emptyList(),
    val materiaSeleccionada: String = "Todas",
    val consultaBusqueda: String = "",
    val orden: OrdenBiblioteca = OrdenBiblioteca.RECIENTES,
    val cuadernos: List<CuadernoUi> = emptyList(),
    val enLinea: Boolean = true,
    val hostPcConectado: String? = null,
    val portapapelesActivo: Boolean = false,
    val pendientesCola: Int = 0,
    val cargando: Boolean = false,
    val refrescandoRemoto: Boolean = false,
    val mensajeEstado: String? = null,
    val actualizacion: EstadoActualizacionAndroidUi = EstadoActualizacionAndroidUi(),
)

class BibliotecaViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Context get() = getApplication<Application>().applicationContext
    val repositorio = RepositorioApuntes(app)
    private val sincronizador = SincronizadorBidireccional(app, repositorio)

    private val _ui = MutableStateFlow(EstadoBibliotecaUi())
    val ui: StateFlow<EstadoBibliotecaUi> = _ui.asStateFlow()

    /** Callback opcional para cerrar en el Editor las pestañas de cuadernos eliminados (local o Drive). */
    var onCuadernosEliminados: ((Set<String>) -> Unit)? = null

    @Volatile
    private var materiasBase: List<Pair<String, String>> = emptyList()
    @Volatile
    private var cacheNotasRemotasPc: List<NotaRemotaPc> = emptyList()
    @Volatile
    private var cacheNotasDrive: List<NotaRemotaPc> = emptyList()
    @Volatile
    private var hostPcActual: String? = null

    private var jobConsultaLocal: Job? = null
    private var jobRefrescoRemoto: Job? = null
    private var jobPreviewsDrive: Job? = null
    private val secuenciaLocal = AtomicLong(0L)
    private val secuenciaRemoto = AtomicLong(0L)

    private val observadorCola = Runnable {
        _ui.update { it.copy(pendientesCola = Envio.pendientes(app)) }
        lanzarConsultaLocal(inmediata = true)
    }

    init {
        val ordenGuardado = OrdenBiblioteca.desdeCodigo(
            Envio.prefs(app).getString(PREF_ORDEN_BIBLIOTECA, OrdenBiblioteca.RECIENTES.codigo),
        )
        val verInstalada = ActualizadorAndroid.versionInstalada(app).versionName
        _ui.update {
            it.copy(
                orden = ordenGuardado,
                actualizacion = it.actualizacion.copy(versionActual = verInstalada),
            )
        }
        Envio.registrarObservadorCola(observadorCola)
        recargar()
    }

    override fun onCleared() {
        Envio.quitarObservadorCola(observadorCola)
        jobConsultaLocal?.cancel()
        jobRefrescoRemoto?.cancel()
        jobPreviewsDrive?.cancel()
        super.onCleared()
    }

    fun recargar() {
        val papelActivo = Portapapeles.activo(app)
        val pendientes = Envio.pendientes(app)
        val tieneDestinos = Envio.destinos(app).isNotEmpty() || Drive.autorizado(app)
        _ui.update {
            it.copy(
                enLinea = tieneDestinos,
                portapapelesActivo = papelActivo,
                pendientesCola = pendientes,
            )
        }

        // 1. Pintado local instantáneo (< 5 ms, sin esperar timeouts de red)
        actualizarMateriasBaseDesde(Envio.materiasEnCache(app))
        lanzarConsultaLocal(inmediata = true)

        // 2. Refresco único en segundo plano (Google Drive Apuntes/Clases + PC Wi-Fi opcional)
        lanzarRefrescoRemoto(vaciarColaPrimero = pendientes > 0)
    }

    /**
     * Acción manual del botón de refresco en Biblioteca: vacía cualquier entrega pendiente
     * (`Envio.enviarPendientes`) y vuelve a consultar `Apuntes/Clases/` en Google Drive y PC `:8787`.
     */
    fun refrescarAhora() {
        lanzarRefrescoRemoto(vaciarColaPrimero = true)
    }

    /** Refresco silencioso periódico (cada ~20 s en Biblioteca) para detectar apuntes nuevos de la PC. */
    fun refrescarRemotoSilencioso() {
        if (_ui.value.refrescandoRemoto) return
        if (!Drive.tieneAccesoLecturaClases(app) &&
            Envio.direccion(app, Envio.PC1).isBlank() &&
            Envio.direccion(app, Envio.PC2).isBlank()
        ) {
            return
        }
        lanzarRefrescoRemoto(vaciarColaPrimero = Envio.pendientes(app) > 0)
    }

    private fun lanzarRefrescoRemoto(vaciarColaPrimero: Boolean) {
        val miSeqRemoto = secuenciaRemoto.incrementAndGet()
        jobRefrescoRemoto?.cancel()
        jobRefrescoRemoto = viewModelScope.launch(Dispatchers.IO) {
            _ui.update { it.copy(refrescandoRemoto = true) }
            try {
                if (vaciarColaPrimero && Envio.pendientes(app) > 0 && Envio.destinos(app).isNotEmpty()) {
                    Envio.enviarPendientes(app)
                    if (!isActive || secuenciaRemoto.get() != miSeqRemoto) return@launch
                    publicarEstadoLocalConCaches()
                }

                // 2a. Materias compartidas (`Apuntes/materias.json`), actualizaciones (`Apuntes/app/actualizaciones.json`)
                //     y apuntes archivados (`Apuntes/Clases/`) en Google Drive
                if (repositorio.migrarCuadernosDeMateriasOcultas() > 0) {
                    publicarEstadoLocalConCaches()
                }
                if (Drive.tieneAccesoLecturaClases(app)) {
                    val cambioMaterias = repositorio.sincronizarMateriasConDrive(materiasBase)
                    if (cambioMaterias) {
                        actualizarMateriasBaseDesde(Envio.materiasEnCache(app))
                    }
                    val pkgAct = ActualizadorAndroid.buscarActualizacion(app)
                    _ui.update { st ->
                        val mismo = st.actualizacion.disponible?.versionCode == pkgAct?.versionCode
                        val listo = pkgAct != null && ActualizadorAndroid.apkVerificadoEnCache(app, pkgAct) != null
                        st.copy(
                            actualizacion = st.actualizacion.copy(
                                disponible = pkgAct,
                                avisoDescartado = if (mismo) st.actualizacion.avisoDescartado else false,
                                apkListo = listo,
                            ),
                        )
                    }
                }
                val notasDrive = if (Drive.tieneAccesoLecturaClases(app)) {
                    repositorio.consultarNotasDrive()
                } else {
                    emptyList()
                }
                if (!isActive || secuenciaRemoto.get() != miSeqRemoto) return@launch
                if (notasDrive != null) {
                    val eliminadosDesdeDrive = repositorio.sincronizarBajasDesdeDrive(notasDrive)
                    if (eliminadosDesdeDrive.isNotEmpty()) {
                        onCuadernosEliminados?.invoke(eliminadosDesdeDrive.toSet())
                    }
                    val resDrive = sincronizador.sincronizarConDrive(notasDrive)
                    if (!isActive || secuenciaRemoto.get() != miSeqRemoto) return@launch
                    cacheNotasDrive = notasDrive
                    publicarEstadoLocalConCaches()
                    if (resDrive.descargados > 0 || resDrive.conflictosResguardados > 0 || eliminadosDesdeDrive.isNotEmpty()) {
                        val textoMsg = buildList {
                            if (resDrive.descargados > 0) {
                                add(if (resDrive.descargados == 1) "1 actualizado" else "${resDrive.descargados} actualizados")
                            }
                            if (resDrive.conflictosResguardados > 0) {
                                add(if (resDrive.conflictosResguardados == 1) "1 conflicto resguardado" else "${resDrive.conflictosResguardados} conflictos resguardados")
                            }
                            if (eliminadosDesdeDrive.isNotEmpty()) {
                                add(if (eliminadosDesdeDrive.size == 1) "1 eliminado" else "${eliminadosDesdeDrive.size} eliminados")
                            }
                        }.joinToString(" · ") + " desde Drive."
                        _ui.update { it.copy(mensajeEstado = textoMsg) }
                    }
                    lanzarDescargaPreviewsDrive(notasDrive)
                }

                // 2b. Servidor local PC (:8787) solo si hay alguna PC configurada
                val hayPcs = Envio.direccion(app, Envio.PC1).isNotBlank() ||
                    Envio.direccion(app, Envio.PC2).isNotBlank()
                if (hayPcs) {
                    val remotoTodos = repositorio.consultarNotasRemotas(consulta = "", materiaNombre = "")
                    if (!isActive || secuenciaRemoto.get() != miSeqRemoto) return@launch
                    hostPcActual = remotoTodos.hostConectado
                    cacheNotasRemotasPc = if (remotoTodos.hostConectado != null) {
                        remotoTodos.notas
                    } else {
                        emptyList()
                    }
                    val hostPc = remotoTodos.hostConectado
                    if (hostPc != null) {
                        actualizarMateriasBaseDesde(Envio.materias(app))
                        val resLan = sincronizador.sincronizarConPcLan(hostPc)
                        if (resLan.descargados > 0 || resLan.conflictosResguardados > 0) {
                            _ui.update { it.copy(mensajeEstado = resLan.resumen()) }
                        }
                    }
                    if (!isActive || secuenciaRemoto.get() != miSeqRemoto) return@launch
                    publicarEstadoLocalConCaches()
                } else {
                    hostPcActual = null
                    cacheNotasRemotasPc = emptyList()
                }
            } finally {
                if (secuenciaRemoto.get() == miSeqRemoto) {
                    _ui.update { it.copy(refrescandoRemoto = false) }
                }
            }
        }
    }

    private fun actualizarMateriasBaseDesde(listaReal: List<Array<String>>) {
        materiasBase = listaReal.mapNotNull { par ->
            val nombre = par.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val codigo = par.getOrNull(1)?.takeIf { it.isNotBlank() } ?: nombre
            nombre to codigo
        }
    }

    fun agregarMateria(nombre: String, color: Color) {
        val guardada = GestorMaterias.agregarMateria(app, nombre, color.toArgb())
        if (guardada == null) {
            _ui.update { it.copy(mensajeEstado = "Introduce un nombre válido para la materia.") }
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            actualizarMateriasBaseDesde(Envio.materiasEnCache(app))
            repositorio.publicarMateriasEnDrive(materiasBase)
            publicarEstadoLocalConCaches()
            _ui.update { it.copy(mensajeEstado = "Materia «${guardada.nombre}» añadida.") }
        }
    }

    fun editarMateria(
        materia: MateriaUi,
        nuevoNombre: String,
        nuevoColor: Color,
        onResultado: (error: String?) -> Unit = {},
    ) {
        if (materia.id == "Todas") {
            onResultado("Esta categoría no se puede editar.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val resultado = GestorMaterias.editarMateria(
                context = app,
                nombreAnterior = materia.nombreCompleto,
                cortoAnterior = materia.codigoCorto,
                nuevoNombreRaw = nuevoNombre,
                nuevoColorArgb = nuevoColor.toArgb(),
                materiasAdicionales = materiasBase,
            )
            when (resultado) {
                is ResultadoEdicionMateria.Error -> {
                    withContext(Dispatchers.Main) {
                        onResultado(resultado.mensaje)
                    }
                }

                is ResultadoEdicionMateria.Exito -> {
                    var reasignados = 0
                    val cambioMetadatos = resultado.cambioNombre ||
                        resultado.materia.nombre != materia.nombreCompleto ||
                        resultado.materia.corto != materia.codigoCorto
                    if (cambioMetadatos) {
                        val todosLocales = repositorio.listarLocales()
                        val kNombre = GestorMaterias.normalizarClave(materia.nombreCompleto)
                        val kCodigo = GestorMaterias.normalizarClave(materia.codigoCorto)
                        for (reg in todosLocales) {
                            val rN = GestorMaterias.normalizarClave(reg.materiaNombre)
                            val rC = GestorMaterias.normalizarClave(reg.materiaCorta)
                            val coincide = (kNombre.isNotEmpty() && (rN == kNombre || rC == kNombre)) ||
                                (kCodigo.isNotEmpty() && (rC == kCodigo || rN == kCodigo))
                            if (coincide) {
                                repositorio.cambiarMateriaCuaderno(
                                    docId = reg.docId,
                                    materiaCorta = resultado.materia.corto,
                                    materiaNombre = resultado.materia.nombre,
                                )
                                reasignados++
                            }
                        }
                    }

                    actualizarMateriasBaseDesde(Envio.materiasEnCache(app))
                    repositorio.publicarMateriasEnDrive(materiasBase)

                    val seleccionActual = _ui.value.materiaSeleccionada
                    val nuevaSeleccion = if (
                        seleccionActual == materia.id ||
                        GestorMaterias.normalizarClave(seleccionActual) ==
                        GestorMaterias.normalizarClave(materia.nombreCompleto)
                    ) {
                        resultado.materia.nombre
                    } else {
                        seleccionActual
                    }
                    _ui.update { it.copy(materiaSeleccionada = nuevaSeleccion) }
                    publicarEstadoLocalConCaches()

                    val etiquetaFinal = ColoresMaterias.etiquetaCorta(
                        resultado.materia.nombre,
                        resultado.materia.corto,
                    )
                    val aviso = when {
                        resultado.cambioNombre && reasignados > 0 ->
                            "Materia actualizada a «$etiquetaFinal» ($reasignados cuaderno(s) reasignados)."
                        resultado.cambioNombre ->
                            "Materia renombrada a «$etiquetaFinal»."
                        else ->
                            "Color de «$etiquetaFinal» actualizado."
                    }
                    _ui.update { it.copy(mensajeEstado = aviso) }
                    withContext(Dispatchers.Main) {
                        onResultado(null)
                    }
                }
            }
        }
    }

    fun eliminarMateria(materia: MateriaUi) {
        if (materia.id == "Todas") return
        viewModelScope.launch(Dispatchers.IO) {
            // Reasignar los cuadernos locales de esa materia a «Sin clasificar» sin borrar ningún apunte
            val todosLocales = repositorio.listarLocales()
            val kNombre = GestorMaterias.normalizarClave(materia.nombreCompleto)
            val kCodigo = GestorMaterias.normalizarClave(materia.codigoCorto)
            var movidos = 0
            for (reg in todosLocales) {
                val rN = GestorMaterias.normalizarClave(reg.materiaNombre)
                val rC = GestorMaterias.normalizarClave(reg.materiaCorta)
                val coincide = (kNombre.isNotEmpty() && (rN == kNombre || rC == kNombre)) ||
                    (kCodigo.isNotEmpty() && (rC == kCodigo || rN == kCodigo))
                if (coincide) {
                    repositorio.cambiarMateriaCuaderno(
                        docId = reg.docId,
                        materiaCorta = "",
                        materiaNombre = "Sin clasificar",
                    )
                    movidos++
                }
            }

            GestorMaterias.eliminarMateria(app, materia.nombreCompleto, materia.codigoCorto)
            actualizarMateriasBaseDesde(Envio.materiasEnCache(app))
            repositorio.publicarMateriasEnDrive(materiasBase)

            val nuevaSeleccion = if (_ui.value.materiaSeleccionada == materia.id) {
                "Todas"
            } else {
                _ui.value.materiaSeleccionada
            }
            _ui.update { it.copy(materiaSeleccionada = nuevaSeleccion) }
            publicarEstadoLocalConCaches()
            val aviso = if (movidos > 0) {
                "Materia «${materia.cortoVisible}» eliminada ($movidos cuaderno(s) siguen en «Todas»)."
            } else {
                "Materia «${materia.cortoVisible}» eliminada."
            }
            _ui.update { it.copy(mensajeEstado = aviso) }
        }
    }

    fun seleccionarMateria(idMateria: String) {
        _ui.update { it.copy(materiaSeleccionada = idMateria) }
        lanzarConsultaLocal(inmediata = true)
    }

    fun actualizarBusqueda(texto: String) {
        _ui.update { it.copy(consultaBusqueda = texto) }
        lanzarConsultaLocal(inmediata = texto.isBlank())
    }

    fun cambiarOrden(nuevoOrden: OrdenBiblioteca) {
        Envio.prefs(app).edit().putString(PREF_ORDEN_BIBLIOTECA, nuevoOrden.codigo).apply()
        _ui.update { st ->
            st.copy(
                orden = nuevoOrden,
                cuadernos = ordenarCuadernos(st.cuadernos, nuevoOrden),
            )
        }
    }

    fun limpiarMensaje() {
        _ui.update { it.copy(mensajeEstado = null) }
    }

    fun descartarAvisoActualizacion() {
        _ui.update { st ->
            st.copy(actualizacion = st.actualizacion.copy(avisoDescartado = true))
        }
    }

    /**
     * Descarga el `.apk` desde `Apuntes/app/` en Google Drive, verifica `SHA-256` y lanza
     * el instalador nativo del sistema (o el ajuste único de «Instalar apps desconocidas» en API 26+).
     */
    fun descargarEInstalarActualizacion(onLanzarIntent: (Intent) -> Unit) {
        val pkg = _ui.value.actualizacion.disponible ?: return
        if (_ui.value.actualizacion.descargando) return

        viewModelScope.launch {
            _ui.update { st ->
                st.copy(
                    actualizacion = st.actualizacion.copy(
                        descargando = true,
                        avisoDescartado = false,
                        progreso = 0f,
                        progresoTexto = "Preparando descarga de v${pkg.versionName}…",
                        error = null,
                    ),
                )
            }
            try {
                val apk = withContext(Dispatchers.IO) {
                    ActualizadorAndroid.descargarYVerificarApk(app, pkg) { pct, msg ->
                        _ui.update { st ->
                            st.copy(
                                actualizacion = st.actualizacion.copy(
                                    progreso = pct,
                                    progresoTexto = msg,
                                ),
                            )
                        }
                    }
                }
                val requierePermiso = ActualizadorAndroid.necesitaPermisoFuentesDesconocidas(app)
                _ui.update { st ->
                    st.copy(
                        actualizacion = st.actualizacion.copy(
                            descargando = false,
                            progreso = 1f,
                            progresoTexto = if (requierePermiso) {
                                "Activa «Permitir desde esta fuente» y toca «Instalar»"
                            } else {
                                null
                            },
                            apkListo = true,
                            error = null,
                        ),
                        mensajeEstado = if (requierePermiso) {
                            "Activa «Permitir desde esta fuente» para Apuntes, vuelve atrás y toca «Instalar»."
                        } else {
                            st.mensajeEstado
                        },
                    )
                }
                val intent = if (requierePermiso) {
                    ActualizadorAndroid.crearIntentPermisoFuentesDesconocidas(app)
                } else {
                    ActualizadorAndroid.crearIntentInstalarApk(app, apk)
                }
                onLanzarIntent(intent)
            } catch (e: Exception) {
                val msg = e.message ?: "No se pudo descargar la actualización."
                _ui.update { st ->
                    st.copy(
                        actualizacion = st.actualizacion.copy(
                            descargando = false,
                            progresoTexto = null,
                            error = msg,
                        ),
                        mensajeEstado = msg,
                    )
                }
            }
        }
    }

    fun cuadernoPorId(id: String): CuadernoUi {
        val existente = _ui.value.cuadernos.firstOrNull { it.id == id }
        if (existente != null) return existente
        val reg = repositorio.obtenerLocal(id)
        if (reg != null) return registroAUi(reg)
        return CuadernoUi(
            id = id,
            titulo = "Sin título",
            materiaNombre = "General",
            materiaCortaVisible = "General",
            materiaCodigo = "general",
            color = ColoresMaterias.Todas,
            paginas = 1,
            paginaActual = 1,
            formato = ".xopp + PDF",
            formatoCorto = ".xopp",
            estadoTexto = "Local",
            estadoTipo = TipoEstadoCuaderno.OK,
            tipoPapel = "graph",
            miniatura = TipoMiniatura.CALC,
            actualizado = "Ahora",
        )
    }

    fun crearCuaderno(
        titulo: String,
        materia: MateriaUi?,
        dimensiones: DimensionesPagina,
        estiloPapel: EstiloFondoSolido,
        configPapel: String? = null,
        onCreado: (String) -> Unit,
    ) {
        val (matNombre, matCodigo) = resolverMateriaDestino(materia)
        viewModelScope.launch {
            _ui.update { it.copy(cargando = true, mensajeEstado = null) }
            try {
                val creado = withContext(Dispatchers.IO) {
                    repositorio.crearCuaderno(
                        titulo = titulo,
                        materiaCorta = matCodigo,
                        materiaNombre = matNombre,
                        dimensiones = dimensiones,
                        estiloPapel = estiloPapel,
                        configPapel = configPapel,
                    )
                }
                withContext(Dispatchers.IO) {
                    publicarEstadoLocalConCaches()
                }
                _ui.update { it.copy(cargando = false) }
                onCreado(creado.docId)
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        cargando = false,
                        mensajeEstado = "No se pudo crear el cuaderno: ${e.message}",
                    )
                }
            }
        }
    }

    fun importarPdfDesdeUri(
        uri: Uri,
        tituloOpcional: String?,
        materia: MateriaUi?,
        onImportado: (String) -> Unit,
    ) {
        val (matNombre, matCodigo) = resolverMateriaDestino(materia)
        viewModelScope.launch {
            _ui.update { it.copy(cargando = true, mensajeEstado = "Importando PDF…") }
            try {
                val creado = withContext(Dispatchers.IO) {
                    repositorio.importarPdfDesdeUri(
                        uri = uri,
                        tituloOpcional = tituloOpcional,
                        materiaCorta = matCodigo,
                        materiaNombre = matNombre,
                    )
                }
                withContext(Dispatchers.IO) {
                    publicarEstadoLocalConCaches()
                }
                _ui.update { it.copy(cargando = false, mensajeEstado = null) }
                onImportado(creado.docId)
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        cargando = false,
                        mensajeEstado = "Error al importar PDF: ${e.message}",
                    )
                }
            }
        }
    }

    fun renombrarCuaderno(docId: String, nuevoTitulo: String) {
        val limpio = nuevoTitulo.trim()
        if (limpio.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            repositorio.renombrarCuaderno(docId, limpio)
            publicarEstadoLocalConCaches()
        }
    }

    fun cambiarMateriaCuaderno(docId: String, materia: MateriaUi) {
        viewModelScope.launch(Dispatchers.IO) {
            repositorio.cambiarMateriaCuaderno(
                docId = docId,
                materiaCorta = materia.codigoCorto.ifBlank { materia.nombreCompleto.lowercase(Locale.ROOT) },
                materiaNombre = materia.nombreCompleto,
            )
            publicarEstadoLocalConCaches()
        }
    }

    fun eliminarCuaderno(docId: String) {
        val item = _ui.value.cuadernos.firstOrNull { it.id == docId }
        if (item != null) {
            eliminarCuadernos(listOf(item))
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            repositorio.eliminarCuadernoConDrive(docId, cacheNotasDrive)
            onCuadernosEliminados?.invoke(setOf(docId))
            publicarEstadoLocalConCaches()
        }
    }

    /** Elimina 1 o varios cuadernos (locales y/o en Google Drive) propagando la baja a PC y Laptop. */
    fun eliminarCuadernos(cuadernos: List<CuadernoUi>) {
        if (cuadernos.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val idsLocalesBorrados = LinkedHashSet<String>()
            val idsDriveBorrados = LinkedHashSet<String>()
            var borrados = 0

            for (c in cuadernos) {
                if (c.esRemoto && c.notaRemota != null) {
                    if (repositorio.eliminarNotaRemotaDrive(c.notaRemota)) {
                        idsDriveBorrados.add(c.notaRemota.driveFileId)
                        borrados++
                    }
                } else {
                    repositorio.eliminarCuadernoConDrive(c.id, cacheNotasDrive)
                    idsLocalesBorrados.add(c.id)
                    borrados++
                }
            }

            if (idsDriveBorrados.isNotEmpty() || idsLocalesBorrados.isNotEmpty()) {
                val titulosBorrados = cuadernos.map {
                    com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.normalizarTituloNota(it.titulo)
                }.filter { it.isNotEmpty() }.toSet()
                cacheNotasDrive = cacheNotasDrive.filterNot { n ->
                    n.driveFileId in idsDriveBorrados ||
                        (n.docIdRemoto.isNotBlank() && n.docIdRemoto in idsLocalesBorrados) ||
                        com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.normalizarTituloNota(n.titulo) in titulosBorrados
                }
            }
            if (idsLocalesBorrados.isNotEmpty()) {
                onCuadernosEliminados?.invoke(idsLocalesBorrados)
            }
            publicarEstadoLocalConCaches()
            val msg = when {
                borrados == 0 -> "No se pudo eliminar el apunte."
                borrados == 1 -> "Eliminado «${cuadernos.first().titulo}»."
                else -> "$borrados apuntes eliminados."
            }
            _ui.update { it.copy(mensajeEstado = msg) }
        }
    }

    fun sincronizarCuaderno(docId: String) {
        viewModelScope.launch {
            _ui.update { it.copy(cargando = true, mensajeEstado = "Sincronizando cuaderno (.xopp + PDF)…") }
            try {
                val res = withContext(Dispatchers.IO) {
                    repositorio.sincronizarCuaderno(docId)
                }
                withContext(Dispatchers.IO) {
                    publicarEstadoLocalConCaches()
                }
                _ui.update {
                    it.copy(
                        cargando = false,
                        pendientesCola = Envio.pendientes(app),
                        mensajeEstado = res.resumen(),
                    )
                }
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        cargando = false,
                        mensajeEstado = "No se pudo sincronizar: ${e.message}",
                    )
                }
            }
        }
    }

    fun importarNotaRemota(
        nota: NotaRemotaPc,
        onImportado: (String) -> Unit,
    ) {
        val codigo = codigoParaMateriaNombre(nota.materia)
        val origenTxt = if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE) "Google Drive" else "PC"
        viewModelScope.launch {
            _ui.update { it.copy(cargando = true, mensajeEstado = "Descargando desde $origenTxt…") }
            try {
                val creado = withContext(Dispatchers.IO) {
                    repositorio.importarNotaRemotaParaAnotar(
                        nota = nota,
                        materiaCorta = codigo,
                        materiaNombre = nota.materia,
                    )
                }
                withContext(Dispatchers.IO) {
                    publicarEstadoLocalConCaches()
                }
                _ui.update { it.copy(cargando = false, mensajeEstado = null) }
                onImportado(creado.docId)
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        cargando = false,
                        mensajeEstado = e.message ?: "No se pudo importar desde $origenTxt",
                    )
                }
            }
        }
    }

    fun descargarNotaRemotaParaAbrir(
        nota: NotaRemotaPc,
        onDescargado: (File) -> Unit,
    ) {
        val origenTxt = if (nota.origen == OrigenNotaRemota.GOOGLE_DRIVE) "Google Drive" else "PC"
        viewModelScope.launch {
            _ui.update { it.copy(cargando = true, mensajeEstado = "Descargando desde $origenTxt…") }
            try {
                val archivo = withContext(Dispatchers.IO) {
                    repositorio.descargarArchivoRemoto(nota)
                }
                _ui.update { it.copy(cargando = false, mensajeEstado = null) }
                onDescargado(archivo)
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        cargando = false,
                        mensajeEstado = "No se pudo descargar desde $origenTxt: ${e.message}",
                    )
                }
            }
        }
    }

    /** Descarga y cachea en segundo plano las miniaturas reales de las tarjetas `En Drive`. */
    private fun lanzarDescargaPreviewsDrive(notasDrive: List<NotaRemotaPc>) {
        val pendientes = notasDrive.filter { repositorio.rutaPreviewDriveCacheada(it).isBlank() }
        if (pendientes.isEmpty()) return
        jobPreviewsDrive?.cancel()
        jobPreviewsDrive = viewModelScope.launch(Dispatchers.IO) {
            var nuevas = 0
            for (nota in pendientes) {
                if (!isActive) return@launch
                val ruta = repositorio.asegurarPreviewDrive(nota)
                if (!ruta.isNullOrBlank()) {
                    nuevas++
                    if (nuevas % 2 == 0) {
                        publicarEstadoLocalConCaches()
                    }
                }
            }
            if (isActive && nuevas > 0) {
                publicarEstadoLocalConCaches()
            }
        }
    }

    private fun lanzarConsultaLocal(inmediata: Boolean) {
        val miSeq = secuenciaLocal.incrementAndGet()
        jobConsultaLocal?.cancel()
        jobConsultaLocal = viewModelScope.launch(Dispatchers.IO) {
            if (!inmediata) delay(120L)
            if (!isActive || secuenciaLocal.get() != miSeq) return@launch
            publicarEstadoLocalConCaches(seqEsperada = miSeq)
        }
    }

    /**
     * Consulta local instantánea en SQLite + filtrado en memoria de las notas remotas en caché
     * (Google Drive `Apuntes/Clases/` y PC Wi-Fi `:8787`), validando que el filtro activo no haya
     * cambiado antes de escribir en `_ui` (cero parpadeos ni resultados obsoletos).
     */
    private fun publicarEstadoLocalConCaches(seqEsperada: Long? = null) {
        val estadoActual = _ui.value
        val consulta = estadoActual.consultaBusqueda
        val materiaSeleccionada = estadoActual.materiaSeleccionada

        val todosLocales = repositorio.listarLocales()
        val remotasVisiblesTodas = combinarYFiltrarRemotas(
            locales = todosLocales,
            remotasDrive = cacheNotasDrive,
            remotasPc = cacheNotasRemotasPc,
            consulta = "",
            materiaFiltro = "Todas",
        )
        val materiasUi = construirMateriasUi(todosLocales, remotasVisiblesTodas)
        val materiaEfectiva = if (materiasUi.any { it.id == materiaSeleccionada }) {
            materiaSeleccionada
        } else {
            "Todas"
        }

        val filtradosLocales = repositorio.buscarLocales(
            consulta = consulta,
            materiaFiltro = materiaEfectiva,
        )
        val remotasVisiblesFiltradas = combinarYFiltrarRemotas(
            locales = todosLocales,
            remotasDrive = cacheNotasDrive,
            remotasPc = cacheNotasRemotasPc,
            consulta = consulta,
            materiaFiltro = materiaEfectiva,
        )

        val uiLocales = filtradosLocales.map { registroAUi(it) }
        val uiRemotas = remotasVisiblesFiltradas.map { notaRemotaAUi(it) }
        val combinados = ordenarCuadernos(uiLocales + uiRemotas, _ui.value.orden)
        val conectado = hostPcActual != null ||
            Envio.destinos(app).isNotEmpty() ||
            Drive.autorizado(app)
        val pendientesAhora = Envio.pendientes(app)

        if (seqEsperada != null && secuenciaLocal.get() != seqEsperada) return

        _ui.update { vigente ->
            if (vigente.consultaBusqueda != consulta || vigente.materiaSeleccionada != materiaSeleccionada) {
                return@update vigente
            }
            vigente.copy(
                materias = materiasUi,
                materiaSeleccionada = materiaEfectiva,
                cuadernos = combinados,
                enLinea = conectado,
                hostPcConectado = hostPcActual,
                pendientesCola = pendientesAhora,
            )
        }
    }

    private fun construirMateriasUi(
        todosLocales: List<RegistroCuaderno>,
        todasRemotas: List<NotaRemotaPc>,
    ): List<MateriaUi> {
        val total = todosLocales.size + todasRemotas.size
        val ocultasRaw = GestorMaterias.leerOcultas(app)
        val ocultasExpand = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive
            .expandirOcultasConAliases(ocultasRaw)
        val clavesLocalesExplicitas = GestorMaterias.leerLocales(app)
            .map { GestorMaterias.normalizarClave(it.nombre) }
            .filter { it.isNotEmpty() && it !in ocultasRaw }
            .toSet()
        val conocidas = LinkedHashMap<String, String>()
        val clavesConocidas = HashSet<String>()
        fun registrarConocida(nombre: String, codigo: String) {
            val kNombre = GestorMaterias.normalizarClave(nombre)
            val kCanon = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.claveCanonicaMateria(nombre)
            val kCodigo = GestorMaterias.normalizarClave(codigo)
            val kVisible = GestorMaterias.normalizarClave(ColoresMaterias.etiquetaCorta(nombre, codigo))
            val esLocalExplicita = kNombre in clavesLocalesExplicitas
            val bloqueada = if (esLocalExplicita) {
                kNombre in ocultasRaw
            } else {
                kNombre in ocultasExpand || kCanon in ocultasExpand || kCodigo in ocultasExpand
            }
            if (kNombre.isEmpty() || bloqueada) return
            if (kCanon in clavesConocidas || (kVisible.isNotEmpty() && kVisible in clavesConocidas)) return
            conocidas[nombre] = codigo
            clavesConocidas.add(kNombre)
            clavesConocidas.add(kCanon)
            if (kCodigo.isNotEmpty()) clavesConocidas.add(kCodigo)
            if (kVisible.isNotEmpty()) clavesConocidas.add(kVisible)
        }
        for ((nombre, codigo) in materiasBase) {
            registrarConocida(nombre, codigo)
        }
        // Incluir cualquier materia presente en registros locales/remotos que no haya sido ocultada ni sea «Sin clasificar»
        for (r in todosLocales) {
            if (
                r.materiaNombre.isNotBlank() &&
                !GestorMaterias.esNombreReservado(r.materiaNombre) &&
                !GestorMaterias.estaOculta(app, r.materiaNombre, r.materiaCorta)
            ) {
                registrarConocida(r.materiaNombre, r.materiaCorta.ifBlank { r.materiaNombre })
            }
        }
        for (n in todasRemotas) {
            val esColisionDrive = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive
                .esNombreColisionDrive(n.materia)
            val kCanon = com.conexion.apuntes.datos.ManifiestoSincronizacionDrive
                .claveCanonicaMateria(n.materia)
            if (
                !esColisionDrive &&
                n.materia.isNotBlank() &&
                !GestorMaterias.esNombreReservado(n.materia) &&
                GestorMaterias.normalizarClave(n.materia) !in ocultasExpand &&
                kCanon !in ocultasExpand
            ) {
                registrarConocida(n.materia, n.materia)
            }
        }

        return buildList {
            add(
                MateriaUi(
                    id = "Todas",
                    nombreCompleto = "Todas",
                    cortoVisible = "Todas",
                    codigoCorto = "",
                    color = ColoresMaterias.Todas,
                    conteo = total,
                ),
            )
            for ((nombre, codigo) in conocidas) {
                val kNombre = GestorMaterias.normalizarClave(nombre)
                val kCodigo = GestorMaterias.normalizarClave(codigo)
                val cLoc = todosLocales.count {
                    GestorMaterias.normalizarClave(it.materiaNombre) == kNombre ||
                        (kCodigo.isNotEmpty() && GestorMaterias.normalizarClave(it.materiaCorta) == kCodigo)
                }
                val cRem = todasRemotas.count {
                    val km = GestorMaterias.normalizarClave(it.materia)
                    km == kNombre || (kCodigo.isNotEmpty() && km == kCodigo)
                }
                val colorCustom = GestorMaterias.colorPersonalizadoDe(app, nombre, codigo)
                add(
                    MateriaUi(
                        id = nombre,
                        nombreCompleto = nombre,
                        cortoVisible = ColoresMaterias.etiquetaCorta(nombre, codigo),
                        codigoCorto = codigo,
                        color = ColoresMaterias.colorDe(codigo.ifBlank { nombre }, colorCustom),
                        conteo = cLoc + cRem,
                    ),
                )
            }
        }
    }

    internal fun resolverMateriaDestino(materia: MateriaUi?): Pair<String, String> =
        resolverMateriaDestinoPura(
            materiaExplicita = materia,
            materiaSeleccionadaId = _ui.value.materiaSeleccionada,
            materiasDisponibles = _ui.value.materias,
        )

    private fun codigoParaMateriaNombre(materiaNombre: String): String {
        return materiasBase.firstOrNull { it.first.equals(materiaNombre, ignoreCase = true) }?.second
            ?: materiaNombre.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "").ifBlank { "general" }
    }

    private fun registroAUi(r: RegistroCuaderno): CuadernoUi {
        val destinosPendientes = Envio.destinosPendientesDeDoc(app, r.docId)
        val tieneDriveId = r.driveXoppId.isNotBlank() ||
            r.drivePdfId.isNotBlank() ||
            Drive.fileIdGuardado(app, r.docId, Envio.ROL_XOPP).isNotBlank() ||
            Drive.fileIdGuardado(app, r.docId, Envio.ROL_PDF).isNotBlank()
        val (estadoTxt, estadoTipo) = resolverEstadoSyncUi(
            estadoSyncBd = r.estadoSync,
            destinosPendientes = destinosPendientes,
            tieneIdEnDrive = tieneDriveId,
        )
        val miniatura = when {
            r.tienePdfFondo -> TipoMiniatura.PDF
            r.estiloPapel == "dotted" || r.estiloPapel == "isodotted" -> TipoMiniatura.GRAPH
            else -> TipoMiniatura.CALC
        }
        val esOcultaOColision = GestorMaterias.estaOculta(app, r.materiaNombre, r.materiaCorta) ||
            com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.esNombreColisionDrive(r.materiaNombre) ||
            com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.esNombreColisionDrive(r.materiaCorta)
        val matNombreVisible = if (esOcultaOColision || r.materiaNombre.isBlank()) "Sin clasificar" else r.materiaNombre
        val matCodigoVisible = if (esOcultaOColision) "" else r.materiaCorta
        val colorCustom = if (esOcultaOColision) null else GestorMaterias.colorPersonalizadoDe(app, matNombreVisible, matCodigoVisible)
        return CuadernoUi(
            id = r.docId,
            titulo = r.titulo,
            materiaNombre = matNombreVisible,
            materiaCortaVisible = if (esOcultaOColision) "Sin clasificar" else ColoresMaterias.etiquetaCorta(matNombreVisible, matCodigoVisible),
            materiaCodigo = matCodigoVisible,
            color = if (esOcultaOColision || matNombreVisible.equals("Sin clasificar", ignoreCase = true)) {
                ColoresMaterias.Todas
            } else {
                ColoresMaterias.colorDe(matCodigoVisible.ifBlank { matNombreVisible }, colorCustom)
            },
            paginas = r.paginas.coerceAtLeast(1),
            paginaActual = r.paginaActual.coerceIn(1, r.paginas.coerceAtLeast(1)),
            formato = r.formato,
            formatoCorto = if (r.tienePdfFondo) "PDF" else ".xopp",
            estadoTexto = estadoTxt,
            estadoTipo = estadoTipo,
            tipoPapel = r.estiloPapel,
            miniatura = miniatura,
            actualizado = formatearFechaRelativa(r.modificadoMs),
            modificadoMs = r.modificadoMs,
            rutaPreview = r.rutaPreview,
            esRemoto = false,
            notaRemota = null,
        )
    }

    private fun notaRemotaAUi(n: NotaRemotaPc): CuadernoUi {
        val codigo = codigoParaMateriaNombre(n.materia)
        val tipo = n.tipo.lowercase(Locale.ROOT)
        val miniatura = when (tipo) {
            "pdf" -> TipoMiniatura.PDF
            else -> TipoMiniatura.CALC
        }
        val esOcultaOColision = GestorMaterias.estaOculta(app, n.materia, codigo) ||
            com.conexion.apuntes.datos.ManifiestoSincronizacionDrive.esNombreColisionDrive(n.materia)
        val matVisible = if (esOcultaOColision || n.materia.isBlank()) "Sin clasificar" else n.materia
        val codVisible = if (esOcultaOColision) "" else codigo
        val colorCustom = if (esOcultaOColision) null else GestorMaterias.colorPersonalizadoDe(app, matVisible, codVisible)
        val esDrive = n.origen == OrigenNotaRemota.GOOGLE_DRIVE
        val idUi = if (esDrive) "drv_${n.driveFileId}" else "pc_${n.idPc}"
        val formatoCorto = when {
            esDrive && tipo == "xopp" -> ".xopp"
            esDrive && tipo == "pdf" -> "PDF"
            esDrive -> "Drive"
            else -> "PC"
        }
        val formatoLargo = when {
            esDrive && tipo == "xopp" -> ".xopp (Drive)"
            esDrive && tipo == "pdf" -> "PDF (Drive)"
            esDrive -> "En Drive"
            else -> "Solo en PC"
        }
        return CuadernoUi(
            id = idUi,
            titulo = limpiarPrefijoFechaArchivo(n.titulo),
            materiaNombre = matVisible,
            materiaCortaVisible = if (esOcultaOColision) "Sin clasificar" else ColoresMaterias.etiquetaCorta(matVisible, codVisible),
            materiaCodigo = codVisible,
            color = if (esOcultaOColision || matVisible.equals("Sin clasificar", ignoreCase = true)) {
                ColoresMaterias.Todas
            } else {
                ColoresMaterias.colorDe(codVisible.ifBlank { matVisible }, colorCustom)
            },
            paginas = 1,
            paginaActual = 1,
            formato = formatoLargo,
            formatoCorto = formatoCorto,
            estadoTexto = if (esDrive) "En Drive" else "En PC (Wi-Fi)",
            estadoTipo = TipoEstadoCuaderno.REMOTE,
            tipoPapel = if (tipo == "pdf") "pdf" else "plain",
            miniatura = miniatura,
            actualizado = n.fecha.take(10),
            modificadoMs = 0L,
            rutaPreview = if (esDrive) repositorio.rutaPreviewDriveCacheada(n) else "",
            esRemoto = true,
            notaRemota = n,
        )
    }

    companion object {
        const val PREF_ORDEN_BIBLIOTECA = "biblioteca_orden"

        /**
         * Resuelve `(materiaNombre, materiaCodigo)` al crear o importar un cuaderno.
         * Si el usuario eliminó todas las materias, cae de forma segura en `Sin clasificar` (`""`)
         * y jamás resucita materias de fábrica eliminadas como `Cálculo II` / `calc` (`F5.A6`).
         */
        fun resolverMateriaDestinoPura(
            materiaExplicita: MateriaUi?,
            materiaSeleccionadaId: String,
            materiasDisponibles: List<MateriaUi>,
        ): Pair<String, String> {
            if (materiaExplicita != null && materiaExplicita.id != "Todas") {
                return materiaExplicita.nombreCompleto to materiaExplicita.codigoCorto.ifBlank {
                    materiaExplicita.nombreCompleto.lowercase(Locale.ROOT)
                }
            }
            val encontrada = materiasDisponibles.firstOrNull { it.id == materiaSeleccionadaId && it.id != "Todas" }
                ?: materiasDisponibles.firstOrNull { it.id != "Todas" }
            return if (encontrada != null) {
                encontrada.nombreCompleto to encontrada.codigoCorto.ifBlank {
                    encontrada.nombreCompleto.lowercase(Locale.ROOT)
                }
            } else {
                "Sin clasificar" to ""
            }
        }

        /**
         * Resuelve la etiqueta y tipo visual del estado de sincronización a partir del estado en BD,
         * los destinos realmente pendientes en `files/cola/` y si el cuaderno ya tiene copia en Drive.
         */
        fun resolverEstadoSyncUi(
            estadoSyncBd: String,
            destinosPendientes: Set<String>,
            tieneIdEnDrive: Boolean,
        ): Pair<String, TipoEstadoCuaderno> {
            return when {
                Envio.DRIVE in destinosPendientes ->
                    "En cola Drive" to TipoEstadoCuaderno.QUEUE
                estadoSyncBd == EstadoSync.SINCRONIZADO ->
                    "Sincronizado" to TipoEstadoCuaderno.OK
                destinosPendientes.isNotEmpty() -> {
                    if (tieneIdEnDrive) {
                        "Sincronizado" to TipoEstadoCuaderno.OK
                    } else {
                        "En cola PC" to TipoEstadoCuaderno.QUEUE
                    }
                }
                estadoSyncBd == EstadoSync.EDITADO_PC ->
                    "Editado en PC" to TipoEstadoCuaderno.PC
                estadoSyncBd == EstadoSync.EN_COLA -> {
                    // Cola ya vacía: evitar mostrar "En cola Drive" obsoleto.
                    if (tieneIdEnDrive) {
                        "Sincronizado" to TipoEstadoCuaderno.OK
                    } else {
                        "Local" to TipoEstadoCuaderno.OK
                    }
                }
                else ->
                    "Local" to TipoEstadoCuaderno.OK
            }
        }

        /**
         * Combina notas remotas de Google Drive (`Apuntes/Clases/`) y PC Wi-Fi (`:8787`),
         * eliminando duplicados contra el catálogo local y entre ambas fuentes, y aplicando el
         * filtro vigente de materia y búsqueda sin acentos.
         */
        fun combinarYFiltrarRemotas(
            locales: List<RegistroCuaderno>,
            remotasDrive: List<NotaRemotaPc>,
            remotasPc: List<NotaRemotaPc>,
            consulta: String,
            materiaFiltro: String,
        ): List<NotaRemotaPc> {
            val docIdsLocales = locales.mapNotNull { it.docId.takeIf(String::isNotBlank) }.toSet()
            val hashesLocales = locales.mapNotNull { it.hashLocal.takeIf(String::isNotBlank) }.toSet()
            val driveIdsLocales = buildSet {
                for (r in locales) {
                    if (r.driveXoppId.isNotBlank()) add(r.driveXoppId)
                    if (r.drivePdfId.isNotBlank()) add(r.drivePdfId)
                }
            }
            val paresLocales = buildSet {
                for (r in locales) {
                    val t = BaseDatosApuntes.normalizarSinAcentos(limpiarPrefijoFechaArchivo(r.titulo))
                    if (t.isBlank()) continue
                    val mNombre = BaseDatosApuntes.normalizarSinAcentos(r.materiaNombre)
                    val mCorta = BaseDatosApuntes.normalizarSinAcentos(r.materiaCorta)
                    if (mNombre.isNotBlank()) add("$mNombre|$t")
                    if (mCorta.isNotBlank()) add("$mCorta|$t")
                }
            }

            val vistas = LinkedHashSet<String>()
            val dedup = ArrayList<NotaRemotaPc>()
            // Priorizar Google Drive (disponible en cualquier red) y completar con PC Wi-Fi si falta.
            for (n in remotasDrive + remotasPc) {
                if (n.docIdRemoto.isNotBlank() && n.docIdRemoto in docIdsLocales) continue
                if (n.huella.isNotBlank() && n.huella in hashesLocales) continue
                if (n.driveFileId.isNotBlank() && n.driveFileId in driveIdsLocales) continue

                val tituloNorm = BaseDatosApuntes.normalizarSinAcentos(limpiarPrefijoFechaArchivo(n.titulo))
                val clavePar = "${BaseDatosApuntes.normalizarSinAcentos(n.materia)}|$tituloNorm"
                if (clavePar in paresLocales) continue
                if (!vistas.add(clavePar)) continue
                dedup.add(n)
            }

            val matFiltroNorm = BaseDatosApuntes.normalizarSinAcentos(materiaFiltro)
            val filtrarMateria = matFiltroNorm.isNotEmpty() && matFiltroNorm != "todas"
            val tokens = BaseDatosApuntes.normalizarSinAcentos(consulta)
                .split(' ')
                .filter { it.isNotEmpty() }

            return dedup.filter { n ->
                if (filtrarMateria) {
                    val matNota = BaseDatosApuntes.normalizarSinAcentos(n.materia)
                    if (matNota != matFiltroNorm) return@filter false
                }
                if (tokens.isNotEmpty()) {
                    val pajar = BaseDatosApuntes.normalizarSinAcentos(
                        "${n.titulo} ${n.materia} ${n.etiquetas.joinToString(" ")}",
                    )
                    if (!tokens.all { tok -> pajar.contains(tok) }) return@filter false
                }
                true
            }
        }

        /** Quita el prefijo de fecha `YYYY-MM-DD_` que agrega `ArchivadorBandejas` en Windows. */
        fun limpiarPrefijoFechaArchivo(titulo: String): String {
            val limpio = titulo.trim().replace(Regex("^\\d{4}-\\d{2}-\\d{2}[ _-]+"), "").trim()
            return limpio.ifBlank { titulo.trim() }
        }

        fun ordenarCuadernos(lista: List<CuadernoUi>, orden: OrdenBiblioteca): List<CuadernoUi> {
            val collator = Collator.getInstance(Locale.forLanguageTag("es")).apply {
                strength = Collator.PRIMARY
            }
            return when (orden) {
                OrdenBiblioteca.RECIENTES -> lista.sortedWith(
                    compareBy<CuadernoUi> { it.esRemoto }
                        .thenByDescending { it.modificadoMs }
                        .thenComparator { a, b -> collator.compare(a.titulo, b.titulo) },
                )
                OrdenBiblioteca.TITULO -> lista.sortedWith(
                    Comparator<CuadernoUi> { a, b -> collator.compare(a.titulo, b.titulo) }
                        .thenByDescending { it.modificadoMs },
                )
                OrdenBiblioteca.PAGINAS -> lista.sortedWith(
                    compareBy<CuadernoUi> { it.esRemoto }
                        .thenByDescending { it.paginas }
                        .thenByDescending { it.modificadoMs },
                )
            }
        }

        fun formatearFechaRelativa(ms: Long, ahoraMs: Long = System.currentTimeMillis()): String {
            if (ms <= 0L) return ""
            val diff = (ahoraMs - ms).coerceAtLeast(0L)
            val min = diff / 60_000L
            val horas = diff / 3_600_000L
            val dias = diff / 86_400_000L
            return when {
                min < 1L -> "Ahora"
                min < 60L -> "Hace $min min"
                horas < 24L -> "Hace $horas h"
                dias == 1L -> "Ayer"
                dias < 7L -> "Hace $dias días"
                else -> SimpleDateFormat("d MMM", Locale.forLanguageTag("es")).format(Date(ms)).lowercase(Locale.forLanguageTag("es"))
            }
        }
    }
}
