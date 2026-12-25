package com.conexion.apuntes.ui.biblioteca

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.conexion.apuntes.Drive
import com.conexion.apuntes.Envio
import com.conexion.apuntes.Portapapeles
import com.conexion.apuntes.ui.tema.ColoresMaterias
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TipoMiniatura { CALC, PDF, GRAPH }

enum class TipoEstadoCuaderno { OK, QUEUE, PC, REMOTE }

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
)

data class EstadoBibliotecaUi(
    val materias: List<MateriaUi> = emptyList(),
    val materiaSeleccionada: String = "Todas",
    val consultaBusqueda: String = "",
    val cuadernos: List<CuadernoUi> = emptyList(),
    val enLinea: Boolean = true,
    val portapapelesActivo: Boolean = false,
    val pendientesCola: Int = 0,
) {
    val cuadernosFiltrados: List<CuadernoUi>
        get() {
            val q = consultaBusqueda.trim().lowercase()
            return cuadernos.filter { nb ->
                val okMateria = materiaSeleccionada == "Todas" ||
                    nb.materiaNombre.equals(materiaSeleccionada, ignoreCase = true) ||
                    nb.materiaCodigo.equals(materiaSeleccionada, ignoreCase = true)
                val okBusqueda = q.isEmpty() ||
                    nb.titulo.lowercase().contains(q) ||
                    nb.materiaNombre.lowercase().contains(q) ||
                    nb.materiaCortaVisible.lowercase().contains(q)
                okMateria && okBusqueda
            }
        }
}

class BibliotecaViewModel(application: Application) : AndroidViewModel(application) {

    private val app: Context get() = getApplication<Application>().applicationContext

    private val _ui = MutableStateFlow(EstadoBibliotecaUi(cuadernos = cuadernosDemostracion()))
    val ui: StateFlow<EstadoBibliotecaUi> = _ui.asStateFlow()

    init {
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
            val listaReal = Envio.materias(app)
            val cuadernos = _ui.value.cuadernos
            val materiasConstruidas = buildList {
                add(
                    MateriaUi(
                        id = "Todas",
                        nombreCompleto = "Todas",
                        cortoVisible = "Todas",
                        codigoCorto = "",
                        color = ColoresMaterias.Todas,
                        conteo = cuadernos.size,
                    ),
                )
                for (par in listaReal) {
                    val nombre = par.getOrNull(0) ?: continue
                    val codigo = par.getOrNull(1) ?: ""
                    val conteo = cuadernos.count {
                        it.materiaCodigo.equals(codigo, ignoreCase = true) ||
                            it.materiaNombre.equals(nombre, ignoreCase = true)
                    }
                    add(
                        MateriaUi(
                            id = nombre,
                            nombreCompleto = nombre,
                            cortoVisible = ColoresMaterias.etiquetaCorta(nombre, codigo),
                            codigoCorto = codigo,
                            color = ColoresMaterias.colorDe(codigo.ifBlank { nombre }),
                            conteo = conteo,
                        ),
                    )
                }
            }
            _ui.update { it.copy(materias = materiasConstruidas) }
        }
    }

    fun seleccionarMateria(idMateria: String) {
        _ui.update { it.copy(materiaSeleccionada = idMateria) }
    }

    fun actualizarBusqueda(texto: String) {
        _ui.update { it.copy(consultaBusqueda = texto) }
    }

    fun cuadernoPorId(id: String): CuadernoUi =
        _ui.value.cuadernos.firstOrNull { it.id == id } ?: _ui.value.cuadernos.first()

    /**
     * Catálogo visual fiel a diseno/maqueta_papel_calmo.html para verificación 1:1
     * de Fase 1; en Fase 2 (F2.3) se conecta a BaseDatosApuntes (SQLite + FTS5) y
     * al índice remoto `/api/buscar` de la PC.
     */
    private fun cuadernosDemostracion(): List<CuadernoUi> = listOf(
        CuadernoUi(
            id = "calc-1",
            titulo = "Integrales impropias",
            materiaNombre = "Cálculo II",
            materiaCortaVisible = "Cálculo II",
            materiaCodigo = "calc",
            color = Color(0xFF007AFF),
            paginas = 8,
            paginaActual = 3,
            formato = ".xopp + PDF",
            formatoCorto = ".xopp",
            estadoTexto = "Sincronizado",
            estadoTipo = TipoEstadoCuaderno.OK,
            tipoPapel = "graph",
            miniatura = TipoMiniatura.CALC,
            actualizado = "Hace 12 min",
        ),
        CuadernoUi(
            id = "arqui-pdf",
            titulo = "Guía 04 — Pipeline RISC-V",
            materiaNombre = "Arquitectura de Computadores",
            materiaCortaVisible = "Arquitectura",
            materiaCodigo = "arqui",
            color = Color(0xFFE07A38),
            paginas = 14,
            paginaActual = 5,
            formato = "PDF anotado",
            formatoCorto = "PDF",
            estadoTexto = "Sincronizado",
            estadoTipo = TipoEstadoCuaderno.OK,
            tipoPapel = "pdf",
            miniatura = TipoMiniatura.PDF,
            actualizado = "Ayer",
        ),
        CuadernoUi(
            id = "disc-1",
            titulo = "Grafos y árboles generadores",
            materiaNombre = "Estructuras Discretas",
            materiaCortaVisible = "Discretas",
            materiaCodigo = "discretas",
            color = Color(0xFF7D63D9),
            paginas = 5,
            paginaActual = 2,
            formato = ".xopp + PDF",
            formatoCorto = ".xopp",
            estadoTexto = "En cola Drive",
            estadoTipo = TipoEstadoCuaderno.QUEUE,
            tipoPapel = "dotted",
            miniatura = TipoMiniatura.GRAPH,
            actualizado = "Hace 2 días",
        ),
        CuadernoUi(
            id = "est-1",
            titulo = "Distribuciones continuas",
            materiaNombre = "Estadística y Probabilidad",
            materiaCortaVisible = "Estadística",
            materiaCodigo = "estad",
            color = Color(0xFF309C74),
            paginas = 6,
            paginaActual = 1,
            formato = ".xopp + PDF",
            formatoCorto = ".xopp",
            estadoTexto = "Sincronizado",
            estadoTipo = TipoEstadoCuaderno.OK,
            tipoPapel = "lined",
            miniatura = TipoMiniatura.CALC,
            actualizado = "28 nov",
        ),
        CuadernoUi(
            id = "calc-2",
            titulo = "Series de Taylor y convergencia",
            materiaNombre = "Cálculo II",
            materiaCortaVisible = "Cálculo II",
            materiaCodigo = "calc",
            color = Color(0xFF007AFF),
            paginas = 11,
            paginaActual = 4,
            formato = ".xopp + PDF",
            formatoCorto = ".xopp",
            estadoTexto = "Editado en PC",
            estadoTipo = TipoEstadoCuaderno.PC,
            tipoPapel = "graph",
            miniatura = TipoMiniatura.CALC,
            actualizado = "24 nov",
        ),
        CuadernoUi(
            id = "mod-1",
            titulo = "Diagramas de secuencia UML",
            materiaNombre = "Modelamiento e Integración de Sistemas",
            materiaCortaVisible = "Modelado",
            materiaCodigo = "modelado",
            color = Color(0xFFC8567D),
            paginas = 4,
            paginaActual = 1,
            formato = "Solo en PC",
            formatoCorto = "PC",
            estadoTexto = "En PC (Wi-Fi)",
            estadoTipo = TipoEstadoCuaderno.REMOTE,
            tipoPapel = "plain",
            miniatura = TipoMiniatura.CALC,
            actualizado = "19 nov",
        ),
    )
}
