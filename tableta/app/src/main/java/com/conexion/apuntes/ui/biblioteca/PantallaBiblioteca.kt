package com.conexion.apuntes.ui.biblioteca

import android.content.Intent
import android.graphics.BitmapFactory
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.conexion.apuntes.datos.GestorMaterias
import com.conexion.apuntes.datos.NotaRemotaPc
import com.conexion.apuntes.datos.OrigenNotaRemota
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.documento.UnidadMedida
import com.conexion.apuntes.ui.tema.AppleSpringEasing
import com.conexion.apuntes.ui.tema.AtenuadoMiniaturaNoche
import com.conexion.apuntes.ui.tema.ColoresMaterias
import com.conexion.apuntes.ui.tema.ColoresPapelCalmo
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import com.conexion.apuntes.ui.tema.applePressScale
import com.conexion.apuntes.ui.tema.bloomIn
import com.conexion.apuntes.ui.tema.bloomOut
import com.conexion.apuntes.ui.tema.menuIn
import com.conexion.apuntes.ui.tema.menuOut
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private sealed interface ModalBiblioteca {
    data object NuevoCuaderno : ModalBiblioteca
    data object NuevaMateria : ModalBiblioteca
    data class EditarMateria(val materia: MateriaUi) : ModalBiblioteca
    data class EliminarMateria(val materia: MateriaUi) : ModalBiblioteca
    data class OpcionesCuaderno(val cuaderno: CuadernoUi) : ModalBiblioteca
    data class ConfirmarEliminarCuadernos(val cuadernos: List<CuadernoUi>) : ModalBiblioteca
    data class AccionesRemoto(val cuaderno: CuadernoUi, val nota: NotaRemotaPc) : ModalBiblioteca
}

/**
 * Pantalla 2 — «Biblioteca Apuntes» calibrada 1:1 para Honor Pad 9 (`1422 × 889 dp`)
 * con ergonomía inspirada en Honor Notes en lenguaje visual «Papel Calmo»:
 * - Horizontal (`>= 680dp`): sidebar colapsable de `264dp` + cabecera amplia + buscador píldora +
 *   ordenación + grid adaptativo (`4` cols) + botón flotante `+` con burbuja Apple Glass.
 * - Vertical (`889 × 1422 dp`): cabecera compacta + chips de materias + grid adaptativo (`3` cols).
 */
@Composable
fun PantallaBiblioteca(
    viewModel: BibliotecaViewModel,
    onAbrirCuaderno: (String) -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val contexto = LocalContext.current
    val estado by viewModel.ui.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val hazeState = rememberHazeState()

    var modalActivo by remember { mutableStateOf<ModalBiblioteca?>(null) }
    var menuMasAbierto by remember { mutableStateOf(false) }
    var menuOrdenAbierto by remember { mutableStateOf(false) }
    var sidebarColapsada by remember { mutableStateOf(false) }
    var editandoMaterias by remember { mutableStateOf(false) }
    var modoSeleccion by remember { mutableStateOf(false) }
    var seleccionadosIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var materiaParaImportPdf by remember { mutableStateOf<MateriaUi?>(null) }
    var tituloParaImportPdf by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(estado.cuadernos) {
        if (modoSeleccion) {
            val vigentes = estado.cuadernos.map { it.id }.toSet()
            val filtrados = seleccionadosIds.intersect(vigentes)
            if (filtrados != seleccionadosIds) seleccionadosIds = filtrados
            if (estado.cuadernos.isEmpty()) {
                modoSeleccion = false
                seleccionadosIds = emptySet()
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = modoSeleccion) {
        modoSeleccion = false
        seleccionadosIds = emptySet()
    }

    val selectorPdf = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            modalActivo = null
            menuMasAbierto = false
            viewModel.importarPdfDesdeUri(
                uri = uri,
                tituloOpcional = tituloParaImportPdf,
                materia = materiaParaImportPdf,
                onImportado = onAbrirCuaderno,
            )
        }
    }

    fun lanzarImportarPdfRapido() {
        menuMasAbierto = false
        tituloParaImportPdf = null
        materiaParaImportPdf = estado.materias.firstOrNull {
            it.id == estado.materiaSeleccionada && it.id != "Todas"
        }
        selectorPdf.launch(arrayOf("application/pdf"))
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.recargar()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000L)
            viewModel.refrescarRemotoSilencioso()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
        ) {
            val esHorizontal = maxWidth >= maxHeight && maxWidth >= 680.dp

            if (esHorizontal) {
                Row(modifier = Modifier.fillMaxSize()) {
                    AnimatedVisibility(
                        visible = !sidebarColapsada,
                        enter = expandHorizontally(animationSpec = tween(200, easing = AppleSpringEasing)) + fadeIn(tween(150)),
                        exit = shrinkHorizontally(animationSpec = tween(180, easing = AppleSpringEasing)) + fadeOut(tween(120)),
                    ) {
                        SidebarBiblioteca(
                            estado = estado,
                            editandoMaterias = editandoMaterias,
                            onAlternarEditarMaterias = { editandoMaterias = !editandoMaterias },
                            onSeleccionarMateria = {
                                menuMasAbierto = false
                                menuOrdenAbierto = false
                                viewModel.seleccionarMateria(it)
                            },
                            onNuevaMateria = {
                                menuMasAbierto = false
                                menuOrdenAbierto = false
                                editandoMaterias = false
                                modalActivo = ModalBiblioteca.NuevaMateria
                            },
                            onSolicitarEditarMateria = { mat ->
                                if (mat.id != "Todas") {
                                    menuMasAbierto = false
                                    menuOrdenAbierto = false
                                    modalActivo = ModalBiblioteca.EditarMateria(mat)
                                }
                            },
                            onSolicitarEliminarMateria = { mat ->
                                if (mat.id != "Todas") {
                                    menuMasAbierto = false
                                    menuOrdenAbierto = false
                                    modalActivo = ModalBiblioteca.EliminarMateria(mat)
                                }
                            },
                            onColapsarSidebar = {
                                editandoMaterias = false
                                sidebarColapsada = true
                            },
                            onAbrirTransferencia = onAbrirTransferencia,
                        )
                    }
                    AreaPrincipalBiblioteca(
                        estado = estado,
                        esHorizontal = true,
                        mostrarBotonAbrirSidebar = sidebarColapsada,
                        modoSeleccion = modoSeleccion,
                        seleccionadosIds = seleccionadosIds,
                        onAlternarModoSeleccion = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            modoSeleccion = !modoSeleccion
                            if (!modoSeleccion) seleccionadosIds = emptySet()
                        },
                        onAlternarSeleccionCuaderno = { id ->
                            seleccionadosIds = if (id in seleccionadosIds) seleccionadosIds - id else seleccionadosIds + id
                        },
                        onSeleccionarTodos = {
                            val todos = estado.cuadernos.map { it.id }.toSet()
                            seleccionadosIds = if (seleccionadosIds.size == todos.size) emptySet() else todos
                        },
                        onSolicitarEliminarSeleccionados = {
                            val lista = estado.cuadernos.filter { it.id in seleccionadosIds }
                            if (lista.isNotEmpty()) {
                                modalActivo = ModalBiblioteca.ConfirmarEliminarCuadernos(lista)
                            }
                        },
                        onSolicitarEliminarCuaderno = { cuaderno ->
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            modalActivo = ModalBiblioteca.ConfirmarEliminarCuadernos(listOf(cuaderno))
                        },
                        onAbrirSidebar = { sidebarColapsada = false },
                        onAbrirMenuOrden = {
                            menuMasAbierto = false
                            menuOrdenAbierto = !menuOrdenAbierto
                        },
                        onRefrescarRemoto = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            viewModel.refrescarAhora()
                        },
                        onAbrirTransferencia = onAbrirTransferencia,
                        onBusqueda = { viewModel.actualizarBusqueda(it) },
                        onAbrirCuaderno = { cuaderno ->
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            if (cuaderno.esRemoto && cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            } else {
                                onAbrirCuaderno(cuaderno.id)
                            }
                        },
                        onOpcionesCuaderno = { cuaderno ->
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            if (!cuaderno.esRemoto) {
                                modalActivo = ModalBiblioteca.OpcionesCuaderno(cuaderno)
                            } else if (cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            }
                        },
                        onNuevoCuaderno = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            modalActivo = ModalBiblioteca.NuevoCuaderno
                        },
                        onCerrarMensaje = { viewModel.limpiarMensaje() },
                        onInstalarActualizacion = {
                            viewModel.descargarEInstalarActualizacion { intent ->
                                try {
                                    contexto.startActivity(intent)
                                } catch (_: Exception) {
                                }
                            }
                        },
                        onDescartarActualizacion = { viewModel.descartarAvisoActualizacion() },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    CabeceraCompactaVertical(
                        estado = estado,
                        onSeleccionarMateria = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            viewModel.seleccionarMateria(it)
                        },
                        onNuevaMateria = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            modalActivo = ModalBiblioteca.NuevaMateria
                        },
                        onSolicitarEditarMateria = { mat ->
                            if (mat.id != "Todas") {
                                menuMasAbierto = false
                                menuOrdenAbierto = false
                                modalActivo = ModalBiblioteca.EditarMateria(mat)
                            }
                        },
                        onAbrirTransferencia = onAbrirTransferencia,
                    )
                    AreaPrincipalBiblioteca(
                        estado = estado,
                        esHorizontal = false,
                        mostrarBotonAbrirSidebar = false,
                        modoSeleccion = modoSeleccion,
                        seleccionadosIds = seleccionadosIds,
                        onAlternarModoSeleccion = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            modoSeleccion = !modoSeleccion
                            if (!modoSeleccion) seleccionadosIds = emptySet()
                        },
                        onAlternarSeleccionCuaderno = { id ->
                            seleccionadosIds = if (id in seleccionadosIds) seleccionadosIds - id else seleccionadosIds + id
                        },
                        onSeleccionarTodos = {
                            val todos = estado.cuadernos.map { it.id }.toSet()
                            seleccionadosIds = if (seleccionadosIds.size == todos.size) emptySet() else todos
                        },
                        onSolicitarEliminarSeleccionados = {
                            val lista = estado.cuadernos.filter { it.id in seleccionadosIds }
                            if (lista.isNotEmpty()) {
                                modalActivo = ModalBiblioteca.ConfirmarEliminarCuadernos(lista)
                            }
                        },
                        onSolicitarEliminarCuaderno = { cuaderno ->
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            modalActivo = ModalBiblioteca.ConfirmarEliminarCuadernos(listOf(cuaderno))
                        },
                        onAbrirSidebar = {},
                        onAbrirMenuOrden = {
                            menuMasAbierto = false
                            menuOrdenAbierto = !menuOrdenAbierto
                        },
                        onRefrescarRemoto = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            viewModel.refrescarAhora()
                        },
                        onAbrirTransferencia = onAbrirTransferencia,
                        onBusqueda = { viewModel.actualizarBusqueda(it) },
                        onAbrirCuaderno = { cuaderno ->
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            if (cuaderno.esRemoto && cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            } else {
                                onAbrirCuaderno(cuaderno.id)
                            }
                        },
                        onOpcionesCuaderno = { cuaderno ->
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            if (!cuaderno.esRemoto) {
                                modalActivo = ModalBiblioteca.OpcionesCuaderno(cuaderno)
                            } else if (cuaderno.notaRemota != null) {
                                modalActivo = ModalBiblioteca.AccionesRemoto(cuaderno, cuaderno.notaRemota)
                            }
                        },
                        onNuevoCuaderno = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                            modalActivo = ModalBiblioteca.NuevoCuaderno
                        },
                        onCerrarMensaje = { viewModel.limpiarMensaje() },
                        onInstalarActualizacion = {
                            viewModel.descargarEInstalarActualizacion { intent ->
                                try {
                                    contexto.startActivity(intent)
                                } catch (_: Exception) {
                                }
                            }
                        },
                        onDescartarActualizacion = { viewModel.descartarAvisoActualizacion() },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }

        // Scrim transparente cuando está abierto el menú de ordenación o la burbuja '+'
        if (menuMasAbierto || menuOrdenAbierto) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (menuMasAbierto) {
                            Color.Black.copy(alpha = if (c.esOscuro) 0.28f else 0.10f)
                        } else {
                            Color.Transparent
                        },
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            menuMasAbierto = false
                            menuOrdenAbierto = false
                        },
                    ),
            )
        }

        // Popover Apple Glass de Ordenación (arriba a la derecha)
        AnimatedVisibility(
            visible = menuOrdenAbierto,
            enter = menuIn(170, TransformOrigin(1f, 0f)),
            exit = menuOut(120, TransformOrigin(1f, 0f)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 66.dp, end = 24.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(204.dp)
                    .appleGlass(hazeState, RoundedCornerShape(20.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                TextoCalmo(
                    texto = "ORDENAR POR",
                    estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
                OrdenBiblioteca.entries.forEach { opcion ->
                    val activo = estado.orden == opcion
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (activo) c.accentSoft else Color.Transparent)
                            .clickable {
                                viewModel.cambiarOrden(opcion)
                                menuOrdenAbierto = false
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextoCalmo(
                            texto = opcion.etiqueta,
                            estilo = TipografiaPapelCalmo.cuerpo12(
                                color = if (activo) c.accent else c.ink,
                                peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                        if (activo) {
                            IconoCalmo(IconosPapelCalmo.Check, tint = c.accent, tamano = 15.dp)
                        }
                    }
                }
            }
        }

        // Burbuja Apple Glass del botón flotante '+' (estilo Honor Notes en Papel Calmo)
        AnimatedVisibility(
            visible = menuMasAbierto,
            enter = bloomIn(190),
            exit = bloomOut(140),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 92.dp),
        ) {
            Row(
                modifier = Modifier
                    .appleGlass(hazeState, RoundedCornerShape(20.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotonBurbujaRapida(
                    icono = IconosPapelCalmo.Pen,
                    tintIcono = c.accent,
                    fondoIcono = c.accentSoft,
                    etiqueta = "Nuevo cuaderno",
                    onClick = {
                        menuMasAbierto = false
                        modalActivo = ModalBiblioteca.NuevoCuaderno
                    },
                )
                Box(modifier = Modifier.width(1.dp).height(52.dp).background(c.border))
                BotonBurbujaRapida(
                    icono = IconosPapelCalmo.FilePdf,
                    tintIcono = Color(0xFFE07A38),
                    fondoIcono = Color(0x26E07A38),
                    etiqueta = "Importar PDF",
                    onClick = { lanzarImportarPdfRapido() },
                )
            }
        }

        // Botón flotante circular '+' (56dp, abajo a la derecha)
        val rotacionMas by animateFloatAsState(
            targetValue = if (menuMasAbierto) 45f else 0f,
            animationSpec = tween(durationMillis = 190, easing = AppleSpringEasing),
            label = "rotacionFabMas",
        )
        val interMas = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 24.dp)
                .size(56.dp)
                .applePressScale(interMas)
                .shadow(
                    elevation = 14.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = c.accent.copy(alpha = 0.45f),
                    spotColor = c.accent.copy(alpha = 0.45f),
                )
                .clip(CircleShape)
                .background(c.accent)
                .clickable(
                    interactionSource = interMas,
                    indication = null,
                    onClick = {
                        menuOrdenAbierto = false
                        menuMasAbierto = !menuMasAbierto
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            IconoCalmo(
                icono = IconosPapelCalmo.Plus,
                tint = Color.White,
                tamano = 22.dp,
                modifier = Modifier.graphicsLayer { rotationZ = rotacionMas },
            )
        }

        // Capa de modales Apple Glass (26dp blur real, RoundedCornerShape(20.dp))
        AnimatedVisibility(
            visible = modalActivo != null,
            enter = menuIn(),
            exit = menuOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (c.esOscuro) 0.48f else 0.24f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { modalActivo = null },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when (val m = modalActivo) {
                    ModalBiblioteca.NuevoCuaderno -> ModalNuevoCuaderno(
                        hazeState = hazeState,
                        materias = estado.materias.filter { it.id != "Todas" },
                        materiaInicialId = estado.materiaSeleccionada,
                        onCrear = { titulo, materia, dimensiones, estilo ->
                            modalActivo = null
                            viewModel.crearCuaderno(
                                titulo = titulo,
                                materia = materia,
                                dimensiones = dimensiones,
                                estiloPapel = estilo,
                                onCreado = onAbrirCuaderno,
                            )
                        },
                        onImportarPdf = { titulo, materia ->
                            tituloParaImportPdf = titulo.trim().takeIf { it.isNotEmpty() }
                            materiaParaImportPdf = materia
                            selectorPdf.launch(arrayOf("application/pdf"))
                        },
                        onCerrar = { modalActivo = null },
                    )

                    ModalBiblioteca.NuevaMateria -> ModalNuevaMateria(
                        hazeState = hazeState,
                        onAgregar = { nombre, color ->
                            modalActivo = null
                            viewModel.agregarMateria(nombre, color)
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBiblioteca.EditarMateria -> ModalEditarMateria(
                        hazeState = hazeState,
                        materia = m.materia,
                        onGuardar = { nuevoNombre, nuevoColor, onResultado ->
                            viewModel.editarMateria(
                                materia = m.materia,
                                nuevoNombre = nuevoNombre,
                                nuevoColor = nuevoColor,
                            ) { err ->
                                if (err == null) {
                                    modalActivo = null
                                }
                                onResultado(err)
                            }
                        },
                        onEliminar = {
                            modalActivo = null
                            viewModel.eliminarMateria(m.materia)
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBiblioteca.EliminarMateria -> ModalEliminarMateria(
                        hazeState = hazeState,
                        materia = m.materia,
                        onConfirmar = {
                            modalActivo = null
                            viewModel.eliminarMateria(m.materia)
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBiblioteca.OpcionesCuaderno -> ModalOpcionesCuaderno(
                        hazeState = hazeState,
                        cuaderno = m.cuaderno,
                        materias = estado.materias.filter { it.id != "Todas" },
                        onRenombrar = { nuevoTitulo ->
                            viewModel.renombrarCuaderno(m.cuaderno.id, nuevoTitulo)
                            modalActivo = null
                        },
                        onCambiarMateria = { nuevaMat ->
                            viewModel.cambiarMateriaCuaderno(m.cuaderno.id, nuevaMat)
                            modalActivo = null
                        },
                        onSincronizar = {
                            modalActivo = null
                            viewModel.sincronizarCuaderno(m.cuaderno.id)
                        },
                        onEliminar = {
                            viewModel.eliminarCuaderno(m.cuaderno.id)
                            modalActivo = null
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBiblioteca.ConfirmarEliminarCuadernos -> ModalConfirmarEliminarCuadernos(
                        hazeState = hazeState,
                        cuadernos = m.cuadernos,
                        onConfirmar = {
                            viewModel.eliminarCuadernos(m.cuadernos)
                            modalActivo = null
                            if (modoSeleccion) {
                                modoSeleccion = false
                                seleccionadosIds = emptySet()
                            }
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBiblioteca.AccionesRemoto -> ModalAccionesRemotoPc(
                        hazeState = hazeState,
                        nota = m.nota,
                        onImportarParaAnotar = {
                            modalActivo = null
                            viewModel.importarNotaRemota(m.nota, onImportado = onAbrirCuaderno)
                        },
                        onDescargarYAbrir = {
                            modalActivo = null
                            viewModel.descargarNotaRemotaParaAbrir(m.nota) { archivo ->
                                abrirArchivoExterno(contexto, archivo)
                            }
                        },
                        onCerrar = { modalActivo = null },
                    )

                    null -> Unit
                }
            }
        }
    }
}

private fun abrirArchivoExterno(contexto: android.content.Context, archivo: File) {
    try {
        val uri = FileProvider.getUriForFile(
            contexto,
            "${contexto.packageName}.archivos",
            archivo,
        )
        val ext = archivo.extension.lowercase(Locale.ROOT)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (ext == "pdf") "application/pdf" else "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        contexto.startActivity(Intent.createChooser(intent, archivo.name))
    } catch (_: Exception) {
        // Sin visor externo instalado para ese tipo
    }
}

@Composable
private fun BotonBurbujaRapida(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    tintIcono: Color,
    fondoIcono: Color,
    etiqueta: String,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val inter = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .width(126.dp)
            .applePressScale(inter)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = inter,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(fondoIcono),
            contentAlignment = Alignment.Center,
        ) {
            IconoCalmo(icono, tint = tintIcono, tamano = 19.dp)
        }
        TextoCalmo(
            texto = etiqueta,
            estilo = TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium),
            maxLines = 1,
        )
    }
}

@Composable
private fun SidebarBiblioteca(
    estado: EstadoBibliotecaUi,
    editandoMaterias: Boolean,
    onAlternarEditarMaterias: () -> Unit,
    onSeleccionarMateria: (String) -> Unit,
    onNuevaMateria: () -> Unit,
    onSolicitarEditarMateria: (MateriaUi) -> Unit,
    onSolicitarEliminarMateria: (MateriaUi) -> Unit,
    onColapsarSidebar: () -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccionSync = remember { MutableInteractionSource() }
    val interColapsar = remember { MutableInteractionSource() }
    val interNuevaMat = remember { MutableInteractionSource() }

    Row(modifier = Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(264.dp)
                .fillMaxHeight()
                .background(c.sidebar)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .applePressScale(interColapsar)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = interColapsar,
                                    indication = null,
                                    onClick = onColapsarSidebar,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Sidebar, tint = c.muted, tamano = 18.dp)
                        }
                        TextoCalmo("Apuntes", TipografiaPapelCalmo.tituloSeccion18(c.ink))
                    }
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (estado.enLinea) c.verdeOk else c.naranjaCola),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 6.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextoCalmo(
                            texto = "MATERIAS",
                            estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                        )
                        if (estado.materias.size > 1) {
                            TextoCalmo(
                                texto = if (editandoMaterias) "Listo" else "Editar",
                                estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(onClick = onAlternarEditarMaterias)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        items(estado.materias, key = { it.id }) { materia ->
                            val activa = estado.materiaSeleccionada == materia.id
                            FilaMateriaSidebar(
                                materia = materia,
                                activa = activa,
                                editando = editandoMaterias && materia.id != "Todas",
                                onClick = { onSeleccionarMateria(materia.id) },
                                onLongClick = { onSolicitarEditarMateria(materia) },
                                onEditarClick = { onSolicitarEditarMateria(materia) },
                                onEliminarClick = { onSolicitarEliminarMateria(materia) },
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    // Botón limpio «+ Nueva materia» (inspirado en Honor Notes, estética Papel Calmo)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .applePressScale(interNuevaMat)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(
                                interactionSource = interNuevaMat,
                                indication = null,
                                onClick = onNuevaMateria,
                            )
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        IconoCalmo(IconosPapelCalmo.Plus, tint = c.accent, tamano = 15.dp)
                        TextoCalmo(
                            texto = "Nueva materia",
                            estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .applePressScale(interaccionSync)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .clickable(
                        interactionSource = interaccionSync,
                        indication = null,
                        onClick = onAbrirTransferencia,
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconoCalmo(IconosPapelCalmo.Pc, tint = c.ink, tamano = 17.dp)
                        TextoCalmo(
                            texto = "PC + Drive",
                            estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                    TextoCalmo(
                        texto = if (estado.hostPcConectado != null) {
                            "Online"
                        } else if (estado.enLinea) {
                            "Listo"
                        } else {
                            "Local"
                        },
                        estilo = TipografiaPapelCalmo.badge10(
                            if (estado.enLinea) c.verdeOk else c.muted,
                        ),
                    )
                }
                TextoCalmo(
                    texto = when {
                        estado.pendientesCola > 0 -> "${estado.pendientesCola} pendiente(s) en cola"
                        estado.portapapelesActivo -> "Portapapeles activo"
                        else -> "Portapapeles en pausa"
                    },
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                    maxLines = 1,
                )
            }
        }

        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(c.border))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilaMateriaSidebar(
    materia: MateriaUi,
    activa: Boolean,
    editando: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onEditarClick: () -> Unit,
    onEliminarClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (activa) c.accentSoft else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = if (materia.id != "Todas") onLongClick else null,
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(materia.color),
            )
            TextoCalmo(
                texto = materia.cortoVisible,
                estilo = TipografiaPapelCalmo.cuerpo12(
                    color = if (activa) c.accent else c.ink,
                    peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (editando) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val interEdit = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .applePressScale(interEdit)
                        .clip(CircleShape)
                        .background(c.accentSoft)
                        .clickable(
                            interactionSource = interEdit,
                            indication = null,
                            onClick = onEditarClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Edit, tint = c.accent, tamano = 13.dp)
                }
                val interDel = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .applePressScale(interDel)
                        .clip(CircleShape)
                        .background(c.peligroSuave)
                        .clickable(
                            interactionSource = interDel,
                            indication = null,
                            onClick = onEliminarClick,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Close, tint = c.peligro, tamano = 12.dp)
                }
            }
        } else {
            TextoCalmo(
                texto = materia.conteo.toString(),
                estilo = TipografiaPapelCalmo.subtitulo11(
                    color = (if (activa) c.accent else c.ink).copy(alpha = 0.65f),
                ),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CabeceraCompactaVertical(
    estado: EstadoBibliotecaUi,
    onSeleccionarMateria: (String) -> Unit,
    onNuevaMateria: () -> Unit,
    onSolicitarEditarMateria: (MateriaUi) -> Unit,
    onAbrirTransferencia: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.sidebar)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                TextoCalmo("Apuntes", TipografiaPapelCalmo.tituloSeccion18(c.ink))
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (estado.enLinea) c.verdeOk else c.naranjaCola),
                )
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.card)
                    .border(1.dp, c.border, CircleShape)
                    .clickable(onClick = onAbrirTransferencia)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.Pc, tint = c.ink, tamano = 15.dp)
                TextoCalmo(
                    texto = "PC + Drive",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium),
                )
                TextoCalmo(
                    texto = if (estado.hostPcConectado != null) "Online" else if (estado.enLinea) "Listo" else "Local",
                    estilo = TipografiaPapelCalmo.badge10(
                        if (estado.enLinea) c.verdeOk else c.muted,
                    ),
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(estado.materias, key = { it.id }) { materia ->
                val activa = estado.materiaSeleccionada == materia.id
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (activa) c.accentSoft else c.card)
                        .border(
                            1.dp,
                            if (activa) Color.Transparent else c.border,
                            CircleShape,
                        )
                        .combinedClickable(
                            onClick = { onSeleccionarMateria(materia.id) },
                            onLongClick = if (materia.id != "Todas") {
                                { onSolicitarEditarMateria(materia) }
                            } else {
                                null
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(materia.color),
                    )
                    TextoCalmo(
                        texto = materia.cortoVisible,
                        estilo = TipografiaPapelCalmo.cuerpo12(
                            color = if (activa) c.accent else c.ink,
                            peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        maxLines = 1,
                    )
                }
            }

            item(key = "__nueva_materia__") {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.accentSoft)
                        .clickable(onClick = onNuevaMateria)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconoCalmo(IconosPapelCalmo.Plus, tint = c.accent, tamano = 14.dp)
                    TextoCalmo(
                        texto = "Materia",
                        estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium),
                        maxLines = 1,
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

@Composable
private fun AreaPrincipalBiblioteca(
    estado: EstadoBibliotecaUi,
    esHorizontal: Boolean,
    mostrarBotonAbrirSidebar: Boolean,
    modoSeleccion: Boolean,
    seleccionadosIds: Set<String>,
    onAlternarModoSeleccion: () -> Unit,
    onAlternarSeleccionCuaderno: (String) -> Unit,
    onSeleccionarTodos: () -> Unit,
    onSolicitarEliminarSeleccionados: () -> Unit,
    onSolicitarEliminarCuaderno: (CuadernoUi) -> Unit,
    onAbrirSidebar: () -> Unit,
    onAbrirMenuOrden: () -> Unit,
    onRefrescarRemoto: () -> Unit,
    onAbrirTransferencia: () -> Unit,
    onBusqueda: (String) -> Unit,
    onAbrirCuaderno: (CuadernoUi) -> Unit,
    onOpcionesCuaderno: (CuadernoUi) -> Unit,
    onNuevoCuaderno: () -> Unit,
    onCerrarMensaje: () -> Unit,
    onInstalarActualizacion: () -> Unit,
    onDescartarActualizacion: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val interOrden = remember { MutableInteractionSource() }
    val interSidebar = remember { MutableInteractionSource() }
    val conteo = estado.cuadernos.size
    val textoConteo = if (conteo == 1) "1 apunte" else "$conteo apuntes"

    Column(
        modifier = modifier
            .background(c.desk)
            .then(if (esHorizontal) Modifier.statusBarsPadding() else Modifier)
            .navigationBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Fila de título grande (estilo Honor Notes / Apple Notes) + controles silenciosos
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (mostrarBotonAbrirSidebar) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .applePressScale(interSidebar)
                                .clip(CircleShape)
                                .background(c.card)
                                .border(1.dp, c.border, CircleShape)
                                .clickable(
                                    interactionSource = interSidebar,
                                    indication = null,
                                    onClick = onAbrirSidebar,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Sidebar, tint = c.ink, tamano = 18.dp)
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        TextoCalmo(
                            texto = if (estado.materiaSeleccionada == "Todas") {
                                "Recientes y Cuadernos"
                            } else {
                                estado.materiaSeleccionada
                            },
                            estilo = TipografiaPapelCalmo.tituloPantalla26(c.ink),
                            maxLines = 1,
                        )
                        TextoCalmo(
                            texto = textoConteo,
                            estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (modoSeleccion) {
                        val todosMarcados = estado.cuadernos.isNotEmpty() && seleccionadosIds.size == estado.cuadernos.size
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(c.card)
                                .border(1.dp, c.border, CircleShape)
                                .clickable(onClick = onSeleccionarTodos)
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextoCalmo(
                                texto = if (todosMarcados) "Ninguno" else "Todo",
                                estilo = TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium),
                            )
                        }
                        val haySel = seleccionadosIds.isNotEmpty()
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(if (haySel) c.peligro else c.peligroSuave)
                                .clickable(enabled = haySel, onClick = onSolicitarEliminarSeleccionados)
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconoCalmo(
                                IconosPapelCalmo.Trash,
                                tint = if (haySel) Color.White else c.peligro.copy(alpha = 0.55f),
                                tamano = 15.dp,
                            )
                            TextoCalmo(
                                texto = if (haySel) "Eliminar (${seleccionadosIds.size})" else "Eliminar",
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    if (haySel) Color.White else c.peligro.copy(alpha = 0.55f),
                                    FontWeight.SemiBold,
                                ),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(c.accentSoft)
                                .clickable(onClick = onAlternarModoSeleccion)
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextoCalmo("Listo", TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.SemiBold))
                        }
                    } else {
                        if (estado.cuadernos.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .background(c.card)
                                    .border(1.dp, c.border, CircleShape)
                                    .clickable(onClick = onAlternarModoSeleccion)
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                IconoCalmo(IconosPapelCalmo.Check, tint = c.muted, tamano = 14.dp)
                                TextoCalmo("Seleccionar", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
                            }
                        }

                        val interRefrescar = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .applePressScale(interRefrescar)
                                .clip(CircleShape)
                                .background(if (estado.refrescandoRemoto) c.accentSoft else c.card)
                                .border(1.dp, if (estado.refrescandoRemoto) c.accent.copy(alpha = 0.4f) else c.border, CircleShape)
                                .clickable(
                                    interactionSource = interRefrescar,
                                    indication = null,
                                    onClick = onRefrescarRemoto,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(
                                IconosPapelCalmo.Sync,
                                tint = if (estado.refrescandoRemoto) c.accent else c.muted,
                                tamano = 16.dp,
                            )
                        }

                        if (mostrarBotonAbrirSidebar) {
                            Row(
                                modifier = Modifier
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .background(c.card)
                                    .border(1.dp, c.border, CircleShape)
                                    .clickable(onClick = onAbrirTransferencia)
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                IconoCalmo(IconosPapelCalmo.Pc, tint = c.ink, tamano = 16.dp)
                                TextoCalmo("PC + Drive", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
                            }
                        }

                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .applePressScale(interOrden)
                                .clip(CircleShape)
                                .background(c.card)
                                .border(1.dp, c.border, CircleShape)
                                .clickable(
                                    interactionSource = interOrden,
                                    indication = null,
                                    onClick = onAbrirMenuOrden,
                                )
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            IconoCalmo(IconosPapelCalmo.Sort, tint = c.muted, tamano = 16.dp)
                            TextoCalmo(
                                texto = estado.orden.etiqueta,
                                estilo = TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Buscador ancho tipo píldora debajo del título (ergonomía Honor Notes)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(c.card)
                    .border(1.dp, c.border, CircleShape)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.Search, tint = c.muted, tamano = 17.dp)
                Box(modifier = Modifier.weight(1f)) {
                    if (estado.consultaBusqueda.isEmpty()) {
                        TextoCalmo(
                            "Buscar apuntes por título o materia…",
                            TipografiaPapelCalmo.cuerpo12(c.muted),
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = estado.consultaBusqueda,
                        onValueChange = onBusqueda,
                        singleLine = true,
                        textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                        cursorBrush = SolidColor(c.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (estado.consultaBusqueda.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { onBusqueda("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
                    }
                }
            }
        }

        val actUi = estado.actualizacion
        val pkgAct = actUi.disponible
        if (pkgAct != null && (!actUi.avisoDescartado || actUi.descargando)) {
            val tamanoTxt = com.conexion.apuntes.datos.ManifiestoActualizaciones.formatearTamanoMb(pkgAct.bytes)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.accentSoft)
                    .border(1.dp, c.accent.copy(alpha = 0.32f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(c.accent),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val tituloAct = buildString {
                                append("Actualización v${pkgAct.versionName} disponible")
                                if (tamanoTxt.isNotBlank()) append(" · $tamanoTxt")
                            }
                            TextoCalmo(
                                texto = tituloAct,
                                estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                                maxLines = 1,
                            )
                            val detalleAct = actUi.progresoTexto
                                ?: actUi.error
                                ?: pkgAct.notas.takeIf { it.isNotBlank() }
                            if (!detalleAct.isNullOrBlank()) {
                                TextoCalmo(
                                    texto = detalleAct,
                                    estilo = TipografiaPapelCalmo.subtitulo11(
                                        if (actUi.error != null) c.peligro else c.muted,
                                    ),
                                    maxLines = 2,
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (actUi.descargando) c.accent.copy(alpha = 0.55f) else c.accent)
                                .clickable(enabled = !actUi.descargando, onClick = onInstalarActualizacion)
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            TextoCalmo(
                                texto = when {
                                    actUi.descargando -> "Descargando…"
                                    actUi.apkListo -> "Instalar"
                                    else -> "Actualizar"
                                },
                                estilo = TipografiaPapelCalmo.subtitulo11(Color.White, FontWeight.SemiBold),
                            )
                        }
                        if (!actUi.descargando) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onDescartarActualizacion),
                                contentAlignment = Alignment.Center,
                            ) {
                                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 12.dp)
                            }
                        }
                    }
                }
                if (actUi.descargando) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(c.border),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(actUi.progreso.coerceIn(0.05f, 1f))
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(c.accent),
                        )
                    }
                }
            }
        }

        val mensaje = estado.mensajeEstado
        if (!mensaje.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo(
                    texto = mensaje,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink),
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCerrarMensaje),
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 12.dp)
                }
            }
        }

        if (estado.cuadernos.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextoCalmo(
                        texto = if (estado.consultaBusqueda.isNotBlank()) {
                            "Sin apuntes para «${estado.consultaBusqueda.trim()}»."
                        } else {
                            "Todavía no hay cuadernos aquí."
                        },
                        estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
                    )
                    if (estado.consultaBusqueda.isBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(c.accentSoft)
                                .clickable(onClick = onNuevoCuaderno)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            IconoCalmo(IconosPapelCalmo.Plus, tint = c.accent, tamano = 16.dp)
                            TextoCalmo(
                                texto = "Crear primer cuaderno",
                                estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium),
                            )
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 250.dp),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(estado.cuadernos, key = { it.id }) { cuaderno ->
                    val seleccionado = cuaderno.id in seleccionadosIds
                    TarjetaCuaderno(
                        cuaderno = cuaderno,
                        modoSeleccion = modoSeleccion,
                        seleccionado = seleccionado,
                        onClick = {
                            if (modoSeleccion) onAlternarSeleccionCuaderno(cuaderno.id) else onAbrirCuaderno(cuaderno)
                        },
                        onOpcionesClick = { onOpcionesCuaderno(cuaderno) },
                        onEliminarClick = { onSolicitarEliminarCuaderno(cuaderno) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TarjetaCuaderno(
    cuaderno: CuadernoUi,
    modoSeleccion: Boolean,
    seleccionado: Boolean,
    onClick: () -> Unit,
    onOpcionesClick: () -> Unit,
    onEliminarClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val interaccion = remember { MutableInteractionSource() }
    val interOpciones = remember { MutableInteractionSource() }
    val interEliminar = remember { MutableInteractionSource() }

    var previewBitmap by remember(cuaderno.rutaPreview, cuaderno.modificadoMs) {
        mutableStateOf<ImageBitmap?>(null)
    }
    LaunchedEffect(cuaderno.rutaPreview, cuaderno.modificadoMs) {
        previewBitmap = if (cuaderno.rutaPreview.isNotBlank()) {
            withContext(Dispatchers.IO) {
                try {
                    val f = File(cuaderno.rutaPreview)
                    if (f.isFile) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
                } catch (_: Exception) {
                    null
                }
            }
        } else {
            null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .applePressScale(interaccion)
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(
                width = if (seleccionado) 2.dp else 1.dp,
                color = if (seleccionado) c.accent else c.border,
                shape = RoundedCornerShape(16.dp),
            )
            .combinedClickable(
                interactionSource = interaccion,
                indication = null,
                onClick = onClick,
                onLongClick = if (modoSeleccion) null else onOpcionesClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 2f)
                .background(c.paper),
        ) {
            val bmp = previewBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = cuaderno.titulo,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    alpha = AtenuadoMiniaturaNoche.alfaImagen(c.esOscuro),
                    modifier = Modifier.fillMaxSize(),
                )
                if (c.esOscuro) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(AtenuadoMiniaturaNoche.colorVelo(true)),
                    )
                }
            } else {
                MiniaturaVectorial(
                    tipo = cuaderno.miniatura,
                    colores = c,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (c.esOscuro) 0.78f else 1f),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 10.dp, start = 10.dp)
                    .clip(CircleShape)
                    .background(c.card.copy(alpha = 0.92f))
                    .border(1.dp, c.border, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                TextoCalmo(
                    texto = cuaderno.formato,
                    estilo = TipografiaPapelCalmo.badge10(c.ink),
                    maxLines = 1,
                )
            }
            // Esquina superior derecha: checkbox en modo selección, o botones directos `✎` + `🗑` en 1 toque
            val puedeEliminar = !cuaderno.esRemoto || cuaderno.notaRemota?.origen == OrigenNotaRemota.GOOGLE_DRIVE
            if (modoSeleccion) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (seleccionado) c.accent else c.card.copy(alpha = 0.92f))
                        .border(1.5.dp, if (seleccionado) c.accent else c.muted.copy(alpha = 0.55f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (seleccionado) {
                        IconoCalmo(IconosPapelCalmo.Check, tint = Color.White, tamano = 14.dp)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!cuaderno.esRemoto) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .applePressScale(interOpciones)
                                .clip(CircleShape)
                                .background(c.card.copy(alpha = 0.90f))
                                .border(1.dp, c.border, CircleShape)
                                .clickable(
                                    interactionSource = interOpciones,
                                    indication = null,
                                    onClick = onOpcionesClick,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Edit, tint = c.muted, tamano = 14.dp)
                        }
                    }
                    if (puedeEliminar) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .applePressScale(interEliminar)
                                .clip(CircleShape)
                                .background(c.card.copy(alpha = 0.90f))
                                .border(1.dp, c.border, CircleShape)
                                .clickable(
                                    interactionSource = interEliminar,
                                    indication = null,
                                    onClick = onEliminarClick,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Trash, tint = c.peligro, tamano = 14.dp)
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextoCalmo(
                    texto = cuaderno.titulo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(cuaderno.color),
                    )
                    val sufijoPag = if (cuaderno.esRemoto && cuaderno.notaRemota != null) {
                        "${cuaderno.notaRemota.kb} KB"
                    } else {
                        "${cuaderno.paginas} p."
                    }
                    TextoCalmo(
                        texto = "${cuaderno.materiaCortaVisible} · $sufijoPag",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BadgeEstadoCuaderno(
                    texto = cuaderno.estadoTexto,
                    tipo = cuaderno.estadoTipo,
                )
                TextoCalmo(
                    texto = cuaderno.actualizado,
                    estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Normal),
                    maxLines = 1,
                )
            }
        }
    }
}

// =============================================================================
// MODALES PAPEL CALMO (Apple Glass 26dp blur · RoundedCornerShape(20.dp))
// =============================================================================

@Composable
private fun ModalNuevaMateria(
    hazeState: HazeState,
    onAgregar: (String, Color) -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var nombre by remember { mutableStateOf("") }
    var colorSel by remember { mutableStateOf(ColoresMaterias.PaletaCreacion.first()) }
    var errorNombre by remember { mutableStateOf<String?>(null) }

    fun enviar() {
        val limpio = GestorMaterias.limpiarNombreMateria(nombre)
        if (GestorMaterias.esNombreReservado(limpio)) {
            errorNombre = "Escribe un nombre válido (ej. Física II, Base de Datos…)"
            return
        }
        onAgregar(limpio, colorSel)
    }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 430.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Nueva materia", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 14.dp)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TextoCalmo("Nombre", TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.paperAlt)
                    .border(1.dp, c.border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 13.dp, vertical = 10.dp),
            ) {
                if (nombre.isEmpty()) {
                    TextoCalmo("Ej. Física II, Base de Datos…", TipografiaPapelCalmo.cuerpo12(c.muted))
                }
                BasicTextField(
                    value = nombre,
                    onValueChange = {
                        nombre = it
                        errorNombre = null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { enviar() }),
                    textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!errorNombre.isNullOrBlank()) {
                TextoCalmo(errorNombre!!, TipografiaPapelCalmo.subtitulo11(c.peligro))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextoCalmo("COLOR", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ColoresMaterias.PaletaCreacion.forEach { tono ->
                    val act = colorSel == tono
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .then(if (act) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { colorSel = tono },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(tono),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonModalCalmo(
                texto = "Cancelar",
                fondo = c.rowHover,
                textoColor = c.muted,
                onClick = onCerrar,
            )
            Spacer(Modifier.width(8.dp))
            BotonModalCalmo(
                texto = "Añadir materia",
                fondo = c.accent,
                textoColor = Color.White,
                peso = FontWeight.Medium,
                onClick = { enviar() },
            )
        }
    }
}

@Composable
private fun ModalEditarMateria(
    hazeState: HazeState,
    materia: MateriaUi,
    onGuardar: (String, Color, (String?) -> Unit) -> Unit,
    onEliminar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var nombre by remember(materia.id) { mutableStateOf(materia.nombreCompleto) }
    var colorSel by remember(materia.id) {
        mutableStateOf(
            ColoresMaterias.PaletaCreacion.firstOrNull { it.toArgb() == materia.color.toArgb() }
                ?: materia.color,
        )
    }
    var errorNombre by remember(materia.id) { mutableStateOf<String?>(null) }
    var guardando by remember(materia.id) { mutableStateOf(false) }
    var confirmarEliminacion by remember(materia.id) { mutableStateOf(false) }

    fun enviar() {
        if (guardando) return
        val limpio = GestorMaterias.limpiarNombreMateria(nombre)
        if (GestorMaterias.esNombreReservado(limpio)) {
            errorNombre = "Escribe un nombre válido (no vacío ni «Todas» / «Sin clasificar»)."
            return
        }
        guardando = true
        errorNombre = null
        onGuardar(limpio, colorSel) { err ->
            guardando = false
            if (!err.isNullOrBlank()) {
                errorNombre = err
            }
        }
    }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 430.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Editar materia", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 14.dp)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TextoCalmo("Nombre", TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.paperAlt)
                    .border(
                        1.dp,
                        if (!errorNombre.isNullOrBlank()) c.peligro.copy(alpha = 0.6f) else c.border,
                        RoundedCornerShape(12.dp),
                    )
                    .padding(horizontal = 13.dp, vertical = 10.dp),
            ) {
                if (nombre.isEmpty()) {
                    TextoCalmo("Nombre de la materia…", TipografiaPapelCalmo.cuerpo12(c.muted))
                }
                BasicTextField(
                    value = nombre,
                    onValueChange = {
                        nombre = it
                        errorNombre = null
                    },
                    singleLine = true,
                    enabled = !guardando,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { enviar() }),
                    textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                    cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!errorNombre.isNullOrBlank()) {
                TextoCalmo(errorNombre!!, TipografiaPapelCalmo.subtitulo11(c.peligro))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextoCalmo("COLOR", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ColoresMaterias.PaletaCreacion.forEach { tono ->
                    val act = colorSel.toArgb() == tono.toArgb()
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .then(if (act) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { colorSel = tono },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(tono),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonModalCalmo(
                texto = "Cancelar",
                fondo = c.rowHover,
                textoColor = c.muted,
                onClick = onCerrar,
            )
            Spacer(Modifier.width(8.dp))
            BotonModalCalmo(
                texto = if (guardando) "Guardando…" else "Guardar cambios",
                fondo = c.accent,
                textoColor = Color.White,
                peso = FontWeight.Medium,
                onClick = { enviar() },
            )
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        if (!confirmarEliminacion) {
            BotonModalCalmo(
                texto = "Eliminar materia",
                fondo = c.peligroSuave,
                textoColor = c.peligro,
                peso = FontWeight.Medium,
                onClick = { confirmarEliminacion = true },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.paperAlt)
                    .border(1.dp, c.peligro.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val detalle = if (materia.conteo > 0) {
                    "Esta materia tiene ${materia.conteo} apunte(s). Tus cuadernos NO se borrarán: pasarán a «Sin clasificar» y seguirán visibles en «Todas»."
                } else {
                    "Se quitará esta materia de tu lista. Ningún cuaderno se borrará y podrás volver a añadirla cuando quieras."
                }
                TextoCalmo(detalle, TipografiaPapelCalmo.subtitulo11(c.muted))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotonModalCalmo(
                        texto = "Volver",
                        fondo = c.rowHover,
                        textoColor = c.ink,
                        onClick = { confirmarEliminacion = false },
                    )
                    Spacer(Modifier.width(8.dp))
                    BotonModalCalmo(
                        texto = "Confirmar eliminación",
                        fondo = c.peligro,
                        textoColor = Color.White,
                        peso = FontWeight.Medium,
                        onClick = onEliminar,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModalEliminarMateria(
    hazeState: HazeState,
    materia: MateriaUi,
    onConfirmar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 430.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Eliminar materia", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 14.dp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(materia.color))
                TextoCalmo(
                    texto = materia.nombreCompleto,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
                )
            }
            val detalle = if (materia.conteo > 0) {
                "Esta materia tiene ${materia.conteo} apunte(s). Tus cuadernos NO se borrarán: seguirán visibles en «Todas» para abrirlos o moverlos cuando quieras."
            } else {
                "Se quitará esta materia de tu lista. Podrás volver a añadirla cuando quieras."
            }
            TextoCalmo(detalle, TipografiaPapelCalmo.subtitulo11(c.muted))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonModalCalmo(
                texto = "Cancelar",
                fondo = c.rowHover,
                textoColor = c.ink,
                onClick = onCerrar,
            )
            Spacer(Modifier.width(8.dp))
            BotonModalCalmo(
                texto = "Eliminar materia",
                fondo = c.peligro,
                textoColor = Color.White,
                peso = FontWeight.Medium,
                onClick = onConfirmar,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModalNuevoCuaderno(
    hazeState: HazeState,
    materias: List<MateriaUi>,
    materiaInicialId: String,
    onCrear: (String, MateriaUi?, com.conexion.apuntes.documento.DimensionesPagina, EstiloFondoSolido) -> Unit,
    onImportarPdf: (String, MateriaUi?) -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var titulo by remember { mutableStateOf("") }
    var materiaSel by remember(materias, materiaInicialId) {
        mutableStateOf(
            materias.firstOrNull { it.id == materiaInicialId } ?: materias.firstOrNull()
        )
    }
    var presetSel by remember { mutableStateOf<TamanoHojaPreset?>(TamanoHojaPreset.A4) }
    var orientacion by remember { mutableStateOf(OrientacionPagina.VERTICAL) }
    var anchoCustom by remember { mutableStateOf("210") }
    var altoCustom by remember { mutableStateOf("297") }
    var unidadCustom by remember { mutableStateOf(UnidadMedida.MM) }
    var estiloPapel by remember { mutableStateOf(EstiloFondoSolido.GRAPH) }
    var errorDim by remember { mutableStateOf<String?>(null) }

    val plantillas = remember {
        listOf(
            EstiloFondoSolido.GRAPH,
            EstiloFondoSolido.LINED,
            EstiloFondoSolido.RULED,
            EstiloFondoSolido.DOTTED,
            EstiloFondoSolido.PLAIN,
            EstiloFondoSolido.ISODOTTED,
            EstiloFondoSolido.ISOGRAPH,
            EstiloFondoSolido.STAVES,
        )
    }

    Column(
        modifier = Modifier
            .padding(20.dp)
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Nuevo cuaderno", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        // Título
        CampoBibliotecaCalmo(
            etiqueta = "Título",
            valor = titulo,
            placeholder = "Ej. Integrales impropias",
            onCambio = { titulo = it },
        )

        // Materia
        if (materias.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo("MATERIA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    materias.forEach { mat ->
                        val act = materiaSel?.id == mat.id
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (act) c.accentSoft else c.paperAlt)
                                .border(
                                    1.dp,
                                    if (act) c.accent.copy(alpha = 0.45f) else c.border,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { materiaSel = mat }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(mat.color))
                            TextoCalmo(
                                texto = mat.cortoVisible,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (act) c.accent else c.ink,
                                    peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }
        }

        // Tamaño de hoja (A1..A5, Carta, Legal, Personalizado) + Orientación
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("TAMAÑO DE HOJA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.rowHover)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    OrientacionPagina.entries.forEach { ori ->
                        val act = orientacion == ori
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (act) c.card else Color.Transparent)
                                .clickable { orientacion = ori }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            TextoCalmo(
                                texto = ori.etiqueta,
                                estilo = TipografiaPapelCalmo.badge10(
                                    color = if (act) c.ink else c.muted,
                                    peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TamanoHojaPreset.entries.forEach { preset ->
                    val act = presetSel == preset
                    ChipOpcionCalmo(
                        texto = preset.etiquetaCorta,
                        activo = act,
                        onClick = {
                            presetSel = preset
                            errorDim = null
                        },
                    )
                }
                ChipOpcionCalmo(
                    texto = "Personalizado",
                    activo = presetSel == null,
                    onClick = {
                        presetSel = null
                        errorDim = null
                    },
                )
            }

            if (presetSel == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    CampoBibliotecaCalmo(
                        etiqueta = "Ancho (${unidadCustom.etiqueta})",
                        valor = anchoCustom,
                        placeholder = "210",
                        numerico = true,
                        onCambio = {
                            anchoCustom = it
                            errorDim = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                    CampoBibliotecaCalmo(
                        etiqueta = "Alto (${unidadCustom.etiqueta})",
                        valor = altoCustom,
                        placeholder = "297",
                        numerico = true,
                        onCambio = {
                            altoCustom = it
                            errorDim = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.rowHover)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        UnidadMedida.entries.forEach { u ->
                            val act = unidadCustom == u
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(if (act) c.card else Color.Transparent)
                                    .clickable {
                                        unidadCustom = u
                                        errorDim = null
                                    }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                            ) {
                                TextoCalmo(
                                    texto = u.etiqueta,
                                    estilo = TipografiaPapelCalmo.badge10(
                                        color = if (act) c.ink else c.muted,
                                        peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            if (!errorDim.isNullOrBlank()) {
                TextoCalmo(errorDim!!, TipografiaPapelCalmo.subtitulo11(c.peligro))
            }
        }

        // Plantilla inicial
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TextoCalmo("PLANTILLA INICIAL", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                plantillas.forEach { est ->
                    ChipOpcionCalmo(
                        texto = est.nombreUi,
                        activo = estiloPapel == est,
                        onClick = { estiloPapel = est },
                    )
                }
            }
        }

        // Botones de acción
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonModalCalmo(
                texto = "Importar PDF",
                fondo = c.paperAlt,
                textoColor = c.ink,
                onClick = { onImportarPdf(titulo, materiaSel) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonModalCalmo(
                    texto = "Cancelar",
                    fondo = c.rowHover,
                    textoColor = c.muted,
                    onClick = onCerrar,
                )
                BotonModalCalmo(
                    texto = "Crear cuaderno",
                    fondo = c.accent,
                    textoColor = Color.White,
                    peso = FontWeight.Medium,
                    onClick = {
                        val dim = if (presetSel != null) {
                            presetSel!!.dimensiones(orientacion)
                        } else {
                            val w = anchoCustom.replace(',', '.').toFloatOrNull()
                            val h = altoCustom.replace(',', '.').toFloatOrNull()
                            if (w == null || h == null || w <= 0f || h <= 0f) {
                                errorDim = "Introduce ancho y alto válidos mayores que 0"
                                return@BotonModalCalmo
                            }
                            try {
                                TamanoHojaPreset.personalizado(w, h, unidadCustom, orientacion)
                            } catch (e: IllegalArgumentException) {
                                errorDim = e.message ?: "Tamaño fuera de rango"
                                return@BotonModalCalmo
                            }
                        }
                        onCrear(titulo, materiaSel, dim, estiloPapel)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModalOpcionesCuaderno(
    hazeState: HazeState,
    cuaderno: CuadernoUi,
    materias: List<MateriaUi>,
    onRenombrar: (String) -> Unit,
    onCambiarMateria: (MateriaUi) -> Unit,
    onSincronizar: () -> Unit,
    onEliminar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var tituloEditado by remember(cuaderno.id) { mutableStateOf(cuaderno.titulo) }
    var confirmarBorrado by remember(cuaderno.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Opciones del cuaderno", TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            CampoBibliotecaCalmo(
                etiqueta = "Renombrar",
                valor = tituloEditado,
                placeholder = "Título del cuaderno",
                onCambio = { tituloEditado = it },
                modifier = Modifier.weight(1f),
            )
            BotonModalCalmo(
                texto = "Guardar",
                fondo = c.accentSoft,
                textoColor = c.accent,
                peso = FontWeight.Medium,
                onClick = { onRenombrar(tituloEditado) },
            )
        }

        if (materias.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo("MOVER A MATERIA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    materias.forEach { mat ->
                        val act = cuaderno.materiaNombre.equals(mat.nombreCompleto, ignoreCase = true) ||
                            cuaderno.materiaCodigo.equals(mat.codigoCorto, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (act) c.accentSoft else c.paperAlt)
                                .border(
                                    1.dp,
                                    if (act) c.accent.copy(alpha = 0.45f) else c.border,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { onCambiarMateria(mat) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(mat.color))
                            TextoCalmo(
                                texto = mat.cortoVisible,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (act) c.accent else c.ink,
                                    peso = if (act) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        BotonModalCalmo(
            texto = "Sincronizar ahora (.xopp + PDF)",
            fondo = c.accent,
            textoColor = Color.White,
            peso = FontWeight.Medium,
            onClick = onSincronizar,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!confirmarBorrado) {
                BotonModalCalmo(
                    texto = "Eliminar cuaderno",
                    fondo = c.peligroSuave,
                    textoColor = c.peligro,
                    peso = FontWeight.Medium,
                    onClick = { confirmarBorrado = true },
                )
            } else {
                BotonModalCalmo(
                    texto = "Confirmar eliminación",
                    fondo = c.peligro,
                    textoColor = Color.White,
                    peso = FontWeight.Medium,
                    onClick = onEliminar,
                )
            }
            BotonModalCalmo(
                texto = "Cerrar",
                fondo = c.rowHover,
                textoColor = c.ink,
                onClick = onCerrar,
            )
        }
    }
}

@Composable
private fun ModalConfirmarEliminarCuadernos(
    hazeState: HazeState,
    cuadernos: List<CuadernoUi>,
    onConfirmar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val n = cuadernos.size
    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo(
                texto = if (n == 1) "Eliminar apunte" else "Eliminar $n apuntes",
                estilo = TipografiaPapelCalmo.titulo14(c.ink),
            )
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }
        TextoCalmo(
            texto = if (n == 1) {
                "¿Eliminar «${cuadernos.first().titulo}»? Se eliminará de la tableta y de Google Drive para sincronizarlo con tus PCs."
            } else {
                "¿Eliminar los $n apuntes seleccionados? Se eliminarán de la tableta y de Google Drive para sincronizarlo con tus PCs."
            },
            estilo = TipografiaPapelCalmo.cuerpo12(c.ink),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonModalCalmo(
                texto = "Cancelar",
                fondo = c.rowHover,
                textoColor = c.ink,
                onClick = onCerrar,
            )
            Spacer(Modifier.width(8.dp))
            BotonModalCalmo(
                texto = if (n == 1) "Eliminar" else "Eliminar ($n)",
                fondo = c.peligro,
                textoColor = Color.White,
                peso = FontWeight.SemiBold,
                onClick = onConfirmar,
            )
        }
    }
}

@Composable
private fun ModalAccionesRemotoPc(
    hazeState: HazeState,
    nota: NotaRemotaPc,
    onImportarParaAnotar: () -> Unit,
    onDescargarYAbrir: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .appleGlass(hazeState, RoundedCornerShape(20.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val esDrive = nota.origen == OrigenNotaRemota.GOOGLE_DRIVE
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo(
                texto = if (esDrive) "Apunte en Google Drive" else "Apunte en PC (Wi-Fi)",
                estilo = TipografiaPapelCalmo.titulo14(c.ink),
            )
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 13.dp)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextoCalmo(nota.titulo, TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold), maxLines = 2)
            TextoCalmo(
                texto = "${nota.materia} · ${nota.tipo.uppercase(Locale.ROOT)} · ${nota.kb} KB · ${nota.fecha.take(10)}",
                estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
            )
            TextoCalmo(
                texto = if (esDrive) "Origen: Google Drive · ${nota.ruta}" else "Servidor: ${nota.hostPc}",
                estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Normal),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BotonModalCalmo(
                texto = "Descargar y abrir",
                fondo = c.paperAlt,
                textoColor = c.ink,
                onClick = onDescargarYAbrir,
                modifier = Modifier.weight(1f),
            )
            BotonModalCalmo(
                texto = "Importar para anotar",
                fondo = c.accent,
                textoColor = Color.White,
                peso = FontWeight.Medium,
                onClick = onImportarParaAnotar,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ChipOpcionCalmo(
    texto: String,
    activo: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (activo) c.accentSoft else c.paperAlt)
            .border(
                1.dp,
                if (activo) c.accent.copy(alpha = 0.45f) else c.border,
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        TextoCalmo(
            texto = texto,
            estilo = TipografiaPapelCalmo.subtitulo11(
                color = if (activo) c.accent else c.ink,
                peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

@Composable
private fun CampoBibliotecaCalmo(
    etiqueta: String,
    valor: String,
    placeholder: String,
    onCambio: (String) -> Unit,
    numerico: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            if (valor.isEmpty()) {
                TextoCalmo(placeholder, TipografiaPapelCalmo.cuerpo12(c.muted))
            }
            BasicTextField(
                value = valor,
                onValueChange = onCambio,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numerico) KeyboardType.Decimal else KeyboardType.Text,
                ),
                textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BotonModalCalmo(
    texto: String,
    fondo: Color,
    textoColor: Color,
    peso: FontWeight = FontWeight.Normal,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val inter = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .applePressScale(inter)
            .clip(RoundedCornerShape(12.dp))
            .background(fondo)
            .clickable(interactionSource = inter, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.cuerpo12(textoColor, peso), maxLines = 1)
    }
}

@Composable
private fun BadgeEstadoCuaderno(
    texto: String,
    tipo: TipoEstadoCuaderno,
) {
    val c = LocalPapelCalmo.current
    val (prefijo, bg, fg) = when (tipo) {
        TipoEstadoCuaderno.OK -> Triple("✓", c.verdeFondo, c.verdeOk)
        TipoEstadoCuaderno.QUEUE -> Triple("↻", c.naranjaFondo, c.naranjaCola)
        TipoEstadoCuaderno.PC -> Triple("↓", c.accentSoft, c.accent)
        TipoEstadoCuaderno.REMOTE -> Triple("☁", c.paperAlt, c.muted)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        TextoCalmo(
            texto = "$prefijo $texto",
            estilo = TipografiaPapelCalmo.badge10(fg),
            maxLines = 1,
        )
    }
}

/**
 * Miniatura vectorial fiel 1:1 a `renderThumbSvg` de diseno/maqueta_papel_calmo.html
 * (viewBox 180×120 escalado exactamente al contenedor 3:2) usada como respaldo.
 */
@Composable
private fun MiniaturaVectorial(
    tipo: TipoMiniatura,
    colores: ColoresPapelCalmo,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 180f
        val sy = size.height / 120f
        fun px(x: Float, y: Float) = Offset(x * sx, y * sy)

        drawRect(color = colores.paper)

        when (tipo) {
            TipoMiniatura.PDF -> {
                drawRoundRect(
                    color = colores.ink.copy(alpha = 0.7f),
                    topLeft = px(14f, 14f),
                    size = Size(110f * sx, 7f * sy),
                    cornerRadius = CornerRadius(3f * sx, 3f * sy),
                )
                drawRoundRect(
                    color = colores.muted.copy(alpha = 0.5f),
                    topLeft = px(14f, 27f),
                    size = Size(80f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = Color(0xFFF6D365).copy(alpha = 0.45f),
                    topLeft = px(14f, 42f),
                    size = Size(152f * sx, 10f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = colores.ink.copy(alpha = 0.65f),
                    topLeft = px(14f, 45f),
                    size = Size(140f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
                drawRoundRect(
                    color = colores.paperAlt,
                    topLeft = px(14f, 60f),
                    size = Size(95f * sx, 36f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                )
                drawRoundRect(
                    color = colores.grid,
                    topLeft = px(14f, 60f),
                    size = Size(95f * sx, 36f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                    style = Stroke(width = 1f * sx),
                )
                val curva = Path().apply {
                    moveTo(116f * sx, 70f * sy)
                    quadraticTo(138f * sx, 72f * sy, 122f * sx, 86f * sy)
                }
                drawPath(
                    path = curva,
                    color = Color(0xFFC93B3B),
                    style = Stroke(width = 2f * sx, cap = StrokeCap.Round),
                )
                drawRoundRect(
                    color = Color(0xFFC93B3B).copy(alpha = 0.8f),
                    topLeft = px(128f, 84f),
                    size = Size(38f * sx, 4f * sy),
                    cornerRadius = CornerRadius(2f * sx, 2f * sy),
                )
            }

            TipoMiniatura.GRAPH -> {
                drawLine(colores.ink, px(61f, 42f), px(109f, 37f), strokeWidth = 1.6f * sx)
                drawLine(colores.ink, px(58f, 51f), px(88f, 79f), strokeWidth = 1.6f * sx)
                drawLine(
                    color = colores.ink,
                    start = px(113f, 44f),
                    end = px(99f, 78f),
                    strokeWidth = 1.6f * sx,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f * sx, 3f * sx)),
                )
                listOf(px(52f, 44f), px(118f, 36f), px(94f, 86f)).forEach { centro ->
                    drawCircle(
                        color = colores.accent,
                        radius = 9f * sx,
                        center = centro,
                        style = Stroke(width = 2f * sx),
                    )
                }
            }

            TipoMiniatura.CALC -> {
                for (i in 1..5) {
                    val y = 20f * i * sy
                    drawLine(colores.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.8f * sx)
                }
                for (i in 1..7) {
                    val x = 22f * i * sx
                    drawLine(colores.grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.8f * sx)
                }
                drawRoundRect(
                    color = Color(0xFFF6D365).copy(alpha = 0.45f),
                    topLeft = px(14f, 14f),
                    size = Size(76f * sx, 8f * sy),
                    cornerRadius = CornerRadius(3f * sx, 3f * sy),
                )
                val trazo1 = Path().apply {
                    moveTo(16f * sx, 46f * sy)
                    quadraticTo(42f * sx, 38f * sy, 72f * sx, 48f * sy)
                    quadraticTo(102f * sx, 58f * sy, 122f * sx, 44f * sy)
                }
                drawPath(
                    path = trazo1,
                    color = colores.ink,
                    style = Stroke(width = 1.8f * sx, cap = StrokeCap.Round),
                )
                val trazo2 = Path().apply {
                    moveTo(16f * sx, 66f * sy)
                    quadraticTo(50f * sx, 60f * sy, 88f * sx, 68f * sy)
                }
                drawPath(
                    path = trazo2,
                    color = colores.accent,
                    style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round),
                )
                drawRoundRect(
                    color = colores.accentSoft,
                    topLeft = px(108f, 64f),
                    size = Size(56f * sx, 38f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                )
                drawRoundRect(
                    color = colores.accent,
                    topLeft = px(108f, 64f),
                    size = Size(56f * sx, 38f * sy),
                    cornerRadius = CornerRadius(4f * sx, 4f * sy),
                    style = Stroke(width = 1.2f * sx),
                )
                val curvaCaja = Path().apply {
                    moveTo(116f * sx, 94f * sy)
                    quadraticTo(130f * sx, 68f * sy, 156f * sx, 90f * sy)
                }
                drawPath(
                    path = curvaCaja,
                    color = colores.accent,
                    style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round),
                )
            }
        }
    }
}
