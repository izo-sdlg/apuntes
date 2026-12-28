package com.conexion.apuntes.ui.biblioteca

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.conexion.apuntes.Drive
import com.conexion.apuntes.Envio
import com.conexion.apuntes.Portapapeles
import com.conexion.apuntes.datos.EstadoSync
import com.conexion.apuntes.datos.GestorMaterias
import com.conexion.apuntes.datos.NotaRemotaPc
import com.conexion.apuntes.datos.RegistroCuaderno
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val mensajeEstado: String? = null,
)

class BibliotecaViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Context get() = getApplication<Application>().applicationContext
    val repositorio = RepositorioApuntes(app)

    private val _ui = MutableStateFlow(EstadoBibliotecaUi())
    val ui: StateFlow<EstadoBibliotecaUi> = _ui.asStateFlow()

    private var materiasBase: List<Pair<String, String>> = emptyList()
    private var jobBusqueda: Job? = null

    init {
        val ordenGuardado = OrdenBiblioteca.desdeCodigo(
            Envio.prefs(app).getString(PREF_ORDEN_BIBLIOTECA, OrdenBiblioteca.RECIENTES.codigo),
        )
        _ui.update { it.copy(orden = ordenGuardado) }
        recargar()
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

        viewModelScope.launch(Dispatchers.IO) {
            // 1. Pintado instantáneo desde caché + materias locales (0 ms de espera de red)
            actualizarMateriasBaseDesde(Envio.materiasEnCache(app))
            ejecutarConsulta(
                consulta = _ui.value.consultaBusqueda,
                materiaSeleccionada = _ui.value.materiaSeleccionada,
                consultarRemoto = false,
            )
            // 2. Refresco opcional con PC en segundo plano (respeta locales y ocultas)
            actualizarMateriasBaseDesde(Envio.materias(app))
            ejecutarConsulta(
                consulta = _ui.value.consultaBusqueda,
                materiaSeleccionada = _ui.value.materiaSeleccionada,
                consultarRemoto = true,
            )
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
            ejecutarConsulta(
                consulta = _ui.value.consultaBusqueda,
                materiaSeleccionada = _ui.value.materiaSeleccionada,
                consultarRemoto = false,
            )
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

                    ejecutarConsulta(
                        consulta = _ui.value.consultaBusqueda,
                        materiaSeleccionada = nuevaSeleccion,
                        consultarRemoto = false,
                    )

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

            val nuevaSeleccion = if (_ui.value.materiaSeleccionada == materia.id) {
                "Todas"
            } else {
                _ui.value.materiaSeleccionada
            }
            _ui.update { it.copy(materiaSeleccionada = nuevaSeleccion) }
            ejecutarConsulta(
                consulta = _ui.value.consultaBusqueda,
                materiaSeleccionada = nuevaSeleccion,
                consultarRemoto = false,
            )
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
        lanzarBusqueda(inmediata = true)
    }

    fun actualizarBusqueda(texto: String) {
        _ui.update { it.copy(consultaBusqueda = texto) }
        lanzarBusqueda(inmediata = texto.isBlank())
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
                    ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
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
                    ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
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
            ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
        }
    }

    fun cambiarMateriaCuaderno(docId: String, materia: MateriaUi) {
        viewModelScope.launch(Dispatchers.IO) {
            repositorio.cambiarMateriaCuaderno(
                docId = docId,
                materiaCorta = materia.codigoCorto.ifBlank { materia.nombreCompleto.lowercase(Locale.ROOT) },
                materiaNombre = materia.nombreCompleto,
            )
            ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
        }
    }

    fun eliminarCuaderno(docId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repositorio.eliminarCuaderno(docId)
            ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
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
                    ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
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
        viewModelScope.launch {
            _ui.update { it.copy(cargando = true, mensajeEstado = "Descargando de PC…") }
            try {
                val creado = withContext(Dispatchers.IO) {
                    repositorio.importarNotaRemotaParaAnotar(
                        nota = nota,
                        materiaCorta = codigo,
                        materiaNombre = nota.materia,
                    )
                }
                withContext(Dispatchers.IO) {
                    ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
                }
                _ui.update { it.copy(cargando = false, mensajeEstado = null) }
                onImportado(creado.docId)
            } catch (e: Exception) {
                _ui.update {
                    it.copy(
                        cargando = false,
                        mensajeEstado = e.message ?: "No se pudo importar desde la PC",
                    )
                }
            }
        }
    }

    fun descargarNotaRemotaParaAbrir(
        nota: NotaRemotaPc,
        onDescargado: (File) -> Unit,
    ) {
        viewModelScope.launch {
            _ui.update { it.copy(cargando = true, mensajeEstado = "Descargando desde PC…") }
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
                        mensajeEstado = "No se pudo descargar de PC: ${e.message}",
                    )
                }
            }
        }
    }

    private fun lanzarBusqueda(inmediata: Boolean) {
        jobBusqueda?.cancel()
        jobBusqueda = viewModelScope.launch(Dispatchers.IO) {
            if (!inmediata) delay(120L)
            ejecutarConsulta(_ui.value.consultaBusqueda, _ui.value.materiaSeleccionada)
        }
    }

    private fun ejecutarConsulta(
        consulta: String,
        materiaSeleccionada: String,
        consultarRemoto: Boolean = true,
    ) {
        // 1. Resultados locales instantáneos desde SQLite + FTS5
        val todosLocales = repositorio.listarLocales()
        val filtradosLocales = repositorio.buscarLocales(
            consulta = consulta,
            materiaFiltro = materiaSeleccionada,
        )
        val hashesLocales = todosLocales.mapNotNull { it.hashLocal.takeIf(String::isNotBlank) }.toSet()

        // 2. Consulta remota opcional a la PC (GET /api/buscar)
        val remotoTodos = if (consultarRemoto) {
            repositorio.consultarNotasRemotas(consulta = "", materiaNombre = "")
        } else {
            com.conexion.apuntes.datos.ResultadoRemotoPc(hostConectado = _ui.value.hostPcConectado, notas = emptyList())
        }
        val remotoFiltrado = if (!consultarRemoto) {
            remotoTodos
        } else if (consulta.isBlank() && materiaSeleccionada == "Todas") {
            remotoTodos
        } else {
            repositorio.consultarNotasRemotas(
                consulta = consulta,
                materiaNombre = if (materiaSeleccionada == "Todas") "" else materiaSeleccionada,
            )
        }

        val remotasVisiblesTodas = remotoTodos.notas.filter { it.huella.isBlank() || it.huella !in hashesLocales }
        val remotasVisiblesFiltradas = remotoFiltrado.notas.filter { it.huella.isBlank() || it.huella !in hashesLocales }

        val uiLocales = filtradosLocales.map { registroAUi(it) }
        val uiRemotas = remotasVisiblesFiltradas.map { notaRemotaAUi(it) }
        val combinados = ordenarCuadernos(uiLocales + uiRemotas, _ui.value.orden)

        val materiasUi = construirMateriasUi(todosLocales, remotasVisiblesTodas)
        val conectado = remotoTodos.hostConectado != null ||
            Envio.destinos(app).isNotEmpty() ||
            Drive.autorizado(app)

        _ui.update {
            it.copy(
                materias = materiasUi,
                cuadernos = combinados,
                enLinea = conectado,
                hostPcConectado = remotoTodos.hostConectado,
            )
        }
    }

    private fun construirMateriasUi(
        todosLocales: List<RegistroCuaderno>,
        todasRemotas: List<NotaRemotaPc>,
    ): List<MateriaUi> {
        val total = todosLocales.size + todasRemotas.size
        val ocultas = GestorMaterias.leerOcultas(app)
        val conocidas = LinkedHashMap<String, String>()
        for ((nombre, codigo) in materiasBase) {
            conocidas[nombre] = codigo
        }
        // Incluir cualquier materia presente en registros locales/remotos que no haya sido ocultada ni sea «Sin clasificar»
        for (r in todosLocales) {
            if (
                r.materiaNombre.isNotBlank() &&
                !GestorMaterias.esNombreReservado(r.materiaNombre) &&
                !conocidas.containsKey(r.materiaNombre) &&
                !GestorMaterias.estaOculta(app, r.materiaNombre, r.materiaCorta)
            ) {
                conocidas[r.materiaNombre] = r.materiaCorta.ifBlank { r.materiaNombre }
            }
        }
        for (n in todasRemotas) {
            if (
                n.materia.isNotBlank() &&
                !GestorMaterias.esNombreReservado(n.materia) &&
                !conocidas.containsKey(n.materia) &&
                GestorMaterias.normalizarClave(n.materia) !in ocultas
            ) {
                conocidas[n.materia] = n.materia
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
                val cLoc = todosLocales.count {
                    it.materiaNombre.equals(nombre, ignoreCase = true) ||
                        (codigo.isNotBlank() && it.materiaCorta.equals(codigo, ignoreCase = true))
                }
                val cRem = todasRemotas.count { it.materia.equals(nombre, ignoreCase = true) }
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

    private fun resolverMateriaDestino(materia: MateriaUi?): Pair<String, String> {
        if (materia != null && materia.id != "Todas") {
            return materia.nombreCompleto to materia.codigoCorto.ifBlank {
                materia.nombreCompleto.lowercase(Locale.ROOT)
            }
        }
        val sel = _ui.value.materiaSeleccionada
        val encontrada = _ui.value.materias.firstOrNull { it.id == sel && it.id != "Todas" }
            ?: _ui.value.materias.firstOrNull { it.id != "Todas" }
        return if (encontrada != null) {
            encontrada.nombreCompleto to encontrada.codigoCorto.ifBlank {
                encontrada.nombreCompleto.lowercase(Locale.ROOT)
            }
        } else {
            "Cálculo II" to "calc"
        }
    }

    private fun codigoParaMateriaNombre(materiaNombre: String): String {
        return materiasBase.firstOrNull { it.first.equals(materiaNombre, ignoreCase = true) }?.second
            ?: materiaNombre.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "").ifBlank { "general" }
    }

    private fun registroAUi(r: RegistroCuaderno): CuadernoUi {
        val (estadoTxt, estadoTipo) = when (r.estadoSync) {
            EstadoSync.SINCRONIZADO -> "Sincronizado" to TipoEstadoCuaderno.OK
            EstadoSync.EN_COLA -> "En cola Drive" to TipoEstadoCuaderno.QUEUE
            EstadoSync.EDITADO_PC -> "Editado en PC" to TipoEstadoCuaderno.PC
            else -> "Local" to TipoEstadoCuaderno.OK
        }
        val miniatura = when {
            r.tienePdfFondo -> TipoMiniatura.PDF
            r.estiloPapel == "dotted" || r.estiloPapel == "isodotted" -> TipoMiniatura.GRAPH
            else -> TipoMiniatura.CALC
        }
        val colorCustom = GestorMaterias.colorPersonalizadoDe(app, r.materiaNombre, r.materiaCorta)
        return CuadernoUi(
            id = r.docId,
            titulo = r.titulo,
            materiaNombre = r.materiaNombre,
            materiaCortaVisible = ColoresMaterias.etiquetaCorta(r.materiaNombre, r.materiaCorta),
            materiaCodigo = r.materiaCorta,
            color = ColoresMaterias.colorDe(r.materiaCorta.ifBlank { r.materiaNombre }, colorCustom),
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
        val colorCustom = GestorMaterias.colorPersonalizadoDe(app, n.materia, codigo)
        return CuadernoUi(
            id = "pc_${n.idPc}",
            titulo = n.titulo,
            materiaNombre = n.materia,
            materiaCortaVisible = ColoresMaterias.etiquetaCorta(n.materia, codigo),
            materiaCodigo = codigo,
            color = ColoresMaterias.colorDe(codigo.ifBlank { n.materia }, colorCustom),
            paginas = 1,
            paginaActual = 1,
            formato = "Solo en PC",
            formatoCorto = "PC",
            estadoTexto = "En PC (Wi-Fi)",
            estadoTipo = TipoEstadoCuaderno.REMOTE,
            tipoPapel = if (tipo == "pdf") "pdf" else "plain",
            miniatura = miniatura,
            actualizado = n.fecha.take(10),
            modificadoMs = 0L,
            rutaPreview = "",
            esRemoto = true,
            notaRemota = n,
        )
    }

    companion object {
        const val PREF_ORDEN_BIBLIOTECA = "biblioteca_orden"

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
