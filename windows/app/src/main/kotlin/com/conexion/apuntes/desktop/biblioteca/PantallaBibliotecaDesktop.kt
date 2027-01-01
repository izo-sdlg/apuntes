package com.conexion.apuntes.desktop.biblioteca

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
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.ScrollableState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.datos.GestorMateriasPuro
import com.conexion.apuntes.desktop.datos.CriterioOrdenBiblioteca
import com.conexion.apuntes.desktop.tema.AppleSpringEasing
import com.conexion.apuntes.desktop.tema.AtenuadoMiniaturaNoche
import com.conexion.apuntes.desktop.tema.ColoresMaterias
import com.conexion.apuntes.desktop.tema.ColoresPapelCalmo
import com.conexion.apuntes.desktop.tema.IconoCalmo
import com.conexion.apuntes.desktop.tema.IconosPapelCalmo
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.desktop.tema.TextoCalmo
import com.conexion.apuntes.desktop.tema.TipografiaPapelCalmo
import com.conexion.apuntes.desktop.tema.appleGlass
import com.conexion.apuntes.desktop.tema.applePressScale
import com.conexion.apuntes.desktop.tema.menuIn
import com.conexion.apuntes.desktop.tema.menuOut
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

private sealed class ModalBibliotecaDesktop {
    data object NuevoCuaderno : ModalBibliotecaDesktop()
    data object NuevaMateria : ModalBibliotecaDesktop()
    data class EditarMateria(val materia: MateriaDesktopUi) : ModalBibliotecaDesktop()
    data class EliminarMateria(val materia: MateriaDesktopUi) : ModalBibliotecaDesktop()
    data class OpcionesCuaderno(val cuaderno: CuadernoDesktopUi) : ModalBibliotecaDesktop()
    data class ConfirmarEliminarCuadernos(val cuadernos: List<CuadernoDesktopUi>) : ModalBibliotecaDesktop()
    data object InfoDrive : ModalBibliotecaDesktop()
}

private data class PlantillaOpcionModal(
    val etiqueta: String,
    val estilo: EstiloFondoSolido,
    val config: String?,
)

private val PLANTILLAS_MODAL = listOf(
    PlantillaOpcionModal("Cuadrícula 5mm", EstiloFondoSolido.GRAPH, ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5),
    PlantillaOpcionModal("Rayado", EstiloFondoSolido.RULED, null),
    PlantillaOpcionModal("Puntos", EstiloFondoSolido.DOTTED, null),
    PlantillaOpcionModal("Blanco", EstiloFondoSolido.PLAIN, null),
)

/**
 * Pantalla Biblioteca «Papel Calmo» 1:1 para Windows Desktop (`W4.4`):
 * - Fiel 1:1 a `diseno/ESPECIFICACION_DISENO.md` §3, `diseno/maqueta_papel_calmo.html` y Android.
 * - CERO widgets Material 3; 100% Compose Foundation + Apple Glass (`26dp` blur Skiko) + tokens Papel Calmo.
 * - Sidebar colapsable de materias con edición completa (`GestorMateriasPuro`), buscador instantáneo FTS5 (`Ctrl+F`),
 *   selector `Ordenar`, grid adaptativo `3:2` con miniaturas reales atenuadas en *Noche Mate*, FAB `+` (`Nuevo cuaderno` /
 *   `Importar PDF`) y navegación fluida hacia el Editor GPU Skia.
 */
@Composable
fun PantallaBibliotecaDesktop(
    vm: BibliotecaDesktopViewModel,
    esOscuro: Boolean,
    tituloCuadernoEnEditor: String?,
    searchFocusRequester: FocusRequester,
    tickAbrirNuevoCuaderno: Int,
    controladorScrollTactil: ControladorScrollTactilBiblioteca,
    onAlternarTema: () -> Unit,
    onAbrirCuaderno: (CuadernoDesktopUi) -> Unit,
    onAbrirArchivoCreado: (File) -> Unit,
    onSolicitarImportarPdf: (materiaDestino: String, tituloOpcional: String?) -> Unit,
    onVolverAlEditor: () -> Unit,
) {
    val estado by vm.ui.collectAsState()
    val c = LocalPapelCalmo.current
    val hazeState = remember { HazeState() }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val sidebarListState = rememberLazyListState()
    val chipsListState = rememberLazyListState()

    var sidebarVisible by remember { mutableStateOf(true) }
    var editandoMaterias by remember { mutableStateOf(false) }
    var modoSeleccion by remember { mutableStateOf(false) }
    var seleccionadosIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var menuOrdenAbierto by remember { mutableStateOf(false) }
    var menuMasAbierto by remember { mutableStateOf(false) }
    var modalActivo by remember { mutableStateOf<ModalBibliotecaDesktop?>(null) }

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

    LaunchedEffect(tickAbrirNuevoCuaderno) {
        if (tickAbrirNuevoCuaderno > 0) {
            menuOrdenAbierto = false
            menuMasAbierto = false
            modalActivo = ModalBibliotecaDesktop.NuevoCuaderno
        }
    }

    LaunchedEffect(density.density) {
        controladorScrollTactil.actualizarDensidad(density.density)
    }

    LaunchedEffect(modalActivo, menuOrdenAbierto, menuMasAbierto) {
        controladorScrollTactil.bloqueadoPorOverlay =
            modalActivo != null || menuOrdenAbierto || menuMasAbierto
    }

    DisposableEffect(controladorScrollTactil, gridState, sidebarListState, chipsListState) {
        controladorScrollTactil.onDesplazarGridVertical = { delta -> gridState.dispatchRawDelta(delta) }
        controladorScrollTactil.onDesplazarSidebarVertical = { delta -> sidebarListState.dispatchRawDelta(delta) }
        controladorScrollTactil.onDesplazarChipsHorizontal = { delta -> chipsListState.dispatchRawDelta(delta) }
        onDispose {
            controladorScrollTactil.limpiarZonasYCallbacks()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk)
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && ev.key == Key.Escape) {
                    when {
                        modalActivo != null -> {
                            modalActivo = null; true
                        }
                        modoSeleccion -> {
                            modoSeleccion = false
                            seleccionadosIds = emptySet()
                            true
                        }
                        menuOrdenAbierto -> {
                            menuOrdenAbierto = false; true
                        }
                        menuMasAbierto -> {
                            menuMasAbierto = false; true
                        }
                        estado.consultaBusqueda.isNotEmpty() -> {
                            vm.actualizarBusqueda(""); true
                        }
                        else -> false
                    }
                } else false
            },
    ) {
        val esAnchoEscritorio = maxWidth >= 820.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState),
        ) {
            if (esAnchoEscritorio) {
                Row(modifier = Modifier.fillMaxSize()) {
                    AnimatedVisibility(
                        visible = sidebarVisible,
                        enter = fadeIn(tween(180, easing = AppleSpringEasing)) +
                            expandHorizontally(tween(220, easing = AppleSpringEasing)),
                        exit = fadeOut(tween(150, easing = AppleSpringEasing)) +
                            shrinkHorizontally(tween(200, easing = AppleSpringEasing)),
                    ) {
                        SidebarBibliotecaDesktop(
                            estado = estado,
                            listState = sidebarListState,
                            controladorScrollTactil = controladorScrollTactil,
                            scope = scope,
                            editandoMaterias = editandoMaterias,
                            onAlternarEditarMaterias = { editandoMaterias = !editandoMaterias },
                            onSeleccionarMateria = {
                                if (!controladorScrollTactil.debeSuprimirClic()) vm.seleccionarMateria(it)
                            },
                            onNuevaMateria = {
                                menuOrdenAbierto = false
                                menuMasAbierto = false
                                modalActivo = ModalBibliotecaDesktop.NuevaMateria
                            },
                            onSolicitarEditarMateria = { mat ->
                                if (mat.editable && !controladorScrollTactil.debeSuprimirClic()) {
                                    modalActivo = ModalBibliotecaDesktop.EditarMateria(mat)
                                }
                            },
                            onSolicitarEliminarMateria = { mat ->
                                if (mat.editable && !controladorScrollTactil.debeSuprimirClic()) {
                                    modalActivo = ModalBibliotecaDesktop.EliminarMateria(mat)
                                }
                            },
                            onColapsarSidebar = { sidebarVisible = false },
                            onAbrirInfoDrive = { modalActivo = ModalBibliotecaDesktop.InfoDrive },
                        )
                    }

                    AreaPrincipalBibliotecaDesktop(
                        estado = estado,
                        gridState = gridState,
                        controladorScrollTactil = controladorScrollTactil,
                        scope = scope,
                        esOscuro = esOscuro,
                        mostrarBotonAbrirSidebar = !sidebarVisible,
                        tituloCuadernoEnEditor = tituloCuadernoEnEditor,
                        searchFocusRequester = searchFocusRequester,
                        modoSeleccion = modoSeleccion,
                        seleccionadosIds = seleccionadosIds,
                        onAlternarModoSeleccion = {
                            menuOrdenAbierto = false
                            menuMasAbierto = false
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
                                modalActivo = ModalBibliotecaDesktop.ConfirmarEliminarCuadernos(lista)
                            }
                        },
                        onSolicitarEliminarCuaderno = { cuaderno ->
                            if (!controladorScrollTactil.debeSuprimirClic()) {
                                modalActivo = ModalBibliotecaDesktop.ConfirmarEliminarCuadernos(listOf(cuaderno))
                            }
                        },
                        onAbrirSidebar = { sidebarVisible = true },
                        onAlternarTema = onAlternarTema,
                        onReescanear = vm::reescanearAhora,
                        onAbrirMenuOrden = {
                            menuMasAbierto = false
                            menuOrdenAbierto = !menuOrdenAbierto
                        },
                        onAbrirInfoDrive = { modalActivo = ModalBibliotecaDesktop.InfoDrive },
                        onVolverAlEditor = onVolverAlEditor,
                        onBusqueda = vm::actualizarBusqueda,
                        onAbrirCuaderno = { cuaderno ->
                            if (!controladorScrollTactil.debeSuprimirClic()) onAbrirCuaderno(cuaderno)
                        },
                        onOpcionesCuaderno = { cuaderno ->
                            if (!controladorScrollTactil.debeSuprimirClic()) {
                                modalActivo = ModalBibliotecaDesktop.OpcionesCuaderno(cuaderno)
                            }
                        },
                        onNuevoCuaderno = { modalActivo = ModalBibliotecaDesktop.NuevoCuaderno },
                        onImportarPdf = { onSolicitarImportarPdf(estado.materiaSeleccionada, null) },
                        onCerrarMensaje = vm::limpiarMensaje,
                        onInstalarActualizacion = vm::instalarActualizacionDisponible,
                        onDescartarActualizacion = vm::descartarAvisoActualizacion,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    CabeceraCompactaDesktop(
                        estado = estado,
                        chipsListState = chipsListState,
                        controladorScrollTactil = controladorScrollTactil,
                        scope = scope,
                        onSeleccionarMateria = {
                            if (!controladorScrollTactil.debeSuprimirClic()) vm.seleccionarMateria(it)
                        },
                        onNuevaMateria = { modalActivo = ModalBibliotecaDesktop.NuevaMateria },
                        onSolicitarEditarMateria = { mat ->
                            if (mat.editable && !controladorScrollTactil.debeSuprimirClic()) {
                                modalActivo = ModalBibliotecaDesktop.EditarMateria(mat)
                            }
                        },
                        onAbrirInfoDrive = { modalActivo = ModalBibliotecaDesktop.InfoDrive },
                    )
                    AreaPrincipalBibliotecaDesktop(
                        estado = estado,
                        gridState = gridState,
                        controladorScrollTactil = controladorScrollTactil,
                        scope = scope,
                        esOscuro = esOscuro,
                        mostrarBotonAbrirSidebar = false,
                        tituloCuadernoEnEditor = tituloCuadernoEnEditor,
                        searchFocusRequester = searchFocusRequester,
                        modoSeleccion = modoSeleccion,
                        seleccionadosIds = seleccionadosIds,
                        onAlternarModoSeleccion = {
                            menuOrdenAbierto = false
                            menuMasAbierto = false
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
                                modalActivo = ModalBibliotecaDesktop.ConfirmarEliminarCuadernos(lista)
                            }
                        },
                        onSolicitarEliminarCuaderno = { cuaderno ->
                            if (!controladorScrollTactil.debeSuprimirClic()) {
                                modalActivo = ModalBibliotecaDesktop.ConfirmarEliminarCuadernos(listOf(cuaderno))
                            }
                        },
                        onAbrirSidebar = {},
                        onAlternarTema = onAlternarTema,
                        onReescanear = vm::reescanearAhora,
                        onAbrirMenuOrden = {
                            menuMasAbierto = false
                            menuOrdenAbierto = !menuOrdenAbierto
                        },
                        onAbrirInfoDrive = { modalActivo = ModalBibliotecaDesktop.InfoDrive },
                        onVolverAlEditor = onVolverAlEditor,
                        onBusqueda = vm::actualizarBusqueda,
                        onAbrirCuaderno = { cuaderno ->
                            if (!controladorScrollTactil.debeSuprimirClic()) onAbrirCuaderno(cuaderno)
                        },
                        onOpcionesCuaderno = { cuaderno ->
                            if (!controladorScrollTactil.debeSuprimirClic()) {
                                modalActivo = ModalBibliotecaDesktop.OpcionesCuaderno(cuaderno)
                            }
                        },
                        onNuevoCuaderno = { modalActivo = ModalBibliotecaDesktop.NuevoCuaderno },
                        onImportarPdf = { onSolicitarImportarPdf(estado.materiaSeleccionada, null) },
                        onCerrarMensaje = vm::limpiarMensaje,
                        onInstalarActualizacion = vm::instalarActualizacionDisponible,
                        onDescartarActualizacion = vm::descartarAvisoActualizacion,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }

        // Scrim silencioso para cerrar popovers flotantes al tocar fuera
        if (menuOrdenAbierto || menuMasAbierto) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            menuOrdenAbierto = false
                            menuMasAbierto = false
                        },
                    ),
            )
        }

        // Popover Apple Glass de Ordenar (`Recientes`, `Título A–Z`, `Más páginas`)
        AnimatedVisibility(
            visible = menuOrdenAbierto,
            enter = menuIn(transformOrigin = TransformOrigin(1f, 0f)),
            exit = menuOut(transformOrigin = TransformOrigin(1f, 0f)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 66.dp, end = 68.dp),
        ) {
            Column(
                modifier = Modifier
                    .width(210.dp)
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(18.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TextoCalmo(
                    texto = "ORDENAR POR",
                    estilo = TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
                CriterioOrdenBiblioteca.entries.forEach { criterio ->
                    val activo = estado.orden == criterio
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (activo) c.accentSoft else Color.Transparent)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable {
                                vm.cambiarOrden(criterio)
                                menuOrdenAbierto = false
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextoCalmo(
                            texto = criterio.etiqueta,
                            estilo = TipografiaPapelCalmo.cuerpo12(
                                if (activo) c.accent else c.ink,
                                if (activo) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                        )
                        if (activo) {
                            IconoCalmo(IconosPapelCalmo.Check, tint = c.accent, tamano = 15.dp)
                        }
                    }
                }
            }
        }

        // Burbuja Apple Glass sobre el FAB '+' (`Nuevo cuaderno` / `Importar PDF`)
        AnimatedVisibility(
            visible = menuMasAbierto,
            enter = menuIn(transformOrigin = TransformOrigin(1f, 1f)),
            exit = menuOut(transformOrigin = TransformOrigin(1f, 1f)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 92.dp),
        ) {
            Row(
                modifier = Modifier
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BotonBurbujaRapidaDesktop(
                    icono = IconosPapelCalmo.Pen,
                    tintIcono = c.accent,
                    fondoIcono = c.accentSoft,
                    etiqueta = "Nuevo cuaderno",
                    onClick = {
                        menuMasAbierto = false
                        modalActivo = ModalBibliotecaDesktop.NuevoCuaderno
                    },
                )
                Box(modifier = Modifier.width(1.dp).height(52.dp).background(c.border))
                BotonBurbujaRapidaDesktop(
                    icono = IconosPapelCalmo.FilePdf,
                    tintIcono = Color(0xFFE07A38),
                    fondoIcono = Color(0x26E07A38),
                    etiqueta = "Importar PDF",
                    onClick = {
                        menuMasAbierto = false
                        onSolicitarImportarPdf(estado.materiaSeleccionada, null)
                    },
                )
            }
        }

        // Botón flotante circular '+' (`56dp`, abajo a la derecha, rota 45° al abrir)
        val rotacionMas by animateFloatAsState(
            targetValue = if (menuMasAbierto) 45f else 0f,
            animationSpec = tween(durationMillis = 190, easing = AppleSpringEasing),
            label = "rotacionFabMasDesktop",
        )
        val interMas = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 24.dp)
                .size(56.dp)
                .onGloballyPositioned { controladorScrollTactil.actualizarZonaExcluida("fab_mas", it.boundsInWindow()) }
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
                .pointerHoverIcon(PointerIcon.Hand)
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

        // Capa de modales Apple Glass (`26dp` blur, `RoundedCornerShape(20.dp)`)
        AnimatedVisibility(
            visible = modalActivo != null,
            enter = menuIn(transformOrigin = TransformOrigin(0.5f, 0.5f)),
            exit = menuOut(transformOrigin = TransformOrigin(0.5f, 0.5f)),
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
                    ModalBibliotecaDesktop.NuevoCuaderno -> ModalNuevoCuadernoDesktop(
                        hazeState = hazeState,
                        materias = estado.materias.filter { it.id != EstadoBibliotecaDesktopUi.TODAS },
                        materiaInicialId = estado.materiaSeleccionada,
                        onCrear = { titulo, materia, plantilla, preset, orientacion ->
                            modalActivo = null
                            val creado = vm.crearCuaderno(
                                tituloRaw = titulo,
                                materiaRaw = materia,
                                estilo = plantilla.estilo,
                                configFondo = plantilla.config,
                                preset = preset,
                                orientacion = orientacion,
                            )
                            if (creado != null) {
                                onAbrirArchivoCreado(creado)
                            }
                        },
                        onImportarPdf = { titulo, materia ->
                            modalActivo = null
                            onSolicitarImportarPdf(materia, titulo.trim().takeIf { it.isNotEmpty() })
                        },
                        onCerrar = { modalActivo = null },
                    )

                    ModalBibliotecaDesktop.NuevaMateria -> ModalNuevaMateriaDesktop(
                        hazeState = hazeState,
                        onAgregar = { nombre, color ->
                            val err = vm.crearMateria(nombre, color.toArgb())
                            if (err == null) modalActivo = null
                            err
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBibliotecaDesktop.EditarMateria -> ModalEditarMateriaDesktop(
                        hazeState = hazeState,
                        materia = m.materia,
                        onGuardar = { nuevoNombre, nuevoColorArgb ->
                            val err = vm.editarMateria(m.materia, nuevoNombre, nuevoColorArgb)
                            if (err == null) modalActivo = null
                            err
                        },
                        onEliminar = {
                            vm.eliminarMateria(m.materia)
                            modalActivo = null
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBibliotecaDesktop.EliminarMateria -> ModalEliminarMateriaDesktop(
                        hazeState = hazeState,
                        materia = m.materia,
                        onConfirmar = {
                            vm.eliminarMateria(m.materia)
                            modalActivo = null
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBibliotecaDesktop.OpcionesCuaderno -> ModalOpcionesCuadernoDesktop(
                        hazeState = hazeState,
                        cuaderno = m.cuaderno,
                        materias = estado.materias.filter { it.id != EstadoBibliotecaDesktopUi.TODAS },
                        onAbrirEditor = {
                            modalActivo = null
                            onAbrirCuaderno(m.cuaderno)
                        },
                        onRenombrar = { nuevoTitulo ->
                            val err = vm.renombrarCuaderno(m.cuaderno, nuevoTitulo)
                            if (err == null) modalActivo = null
                            err
                        },
                        onCambiarMateria = { nuevaMat ->
                            val err = vm.moverCuadernoAMateria(m.cuaderno, nuevaMat)
                            if (err == null) modalActivo = null
                            err
                        },
                        onAbrirEnExplorador = {
                            vm.abrirCarpetaEnExplorador(m.cuaderno.archivo)
                            modalActivo = null
                        },
                        onEliminar = {
                            vm.eliminarCuaderno(m.cuaderno)
                            modalActivo = null
                        },
                        onCerrar = { modalActivo = null },
                    )

                    is ModalBibliotecaDesktop.ConfirmarEliminarCuadernos -> ModalConfirmarEliminarCuadernosDesktop(
                        hazeState = hazeState,
                        cuadernos = m.cuadernos,
                        onConfirmar = {
                            vm.eliminarCuadernos(m.cuadernos)
                            modalActivo = null
                            if (modoSeleccion) {
                                modoSeleccion = false
                                seleccionadosIds = emptySet()
                            }
                        },
                        onCerrar = { modalActivo = null },
                    )

                    ModalBibliotecaDesktop.InfoDrive -> ModalInfoDriveDesktop(
                        hazeState = hazeState,
                        estado = estado,
                        rutaBdLocal = vm.baseDatos.archivoBd.absolutePath,
                        onCambiarRolArchivar = vm::cambiarRolArchivar,
                        onBuscarActualizaciones = vm::buscarActualizacionesAhora,
                        onInstalarActualizacion = vm::instalarActualizacionDisponible,
                        onCopiarDireccion = vm::copiarDireccionServidor,
                        onCopiarClave = vm::copiarClaveServidor,
                        onAbrirCarpetaDrive = {
                            vm.abrirCarpetaEnExplorador(File(estado.rutaClases))
                            modalActivo = null
                        },
                        onReescanear = {
                            vm.reescanearAhora()
                            modalActivo = null
                        },
                        onCerrar = { modalActivo = null },
                    )

                    null -> Unit
                }
            }
        }
    }
}

// =============================================================================
// SIDEBAR COLAPSABLE Y CABECERA COMPACTA
// =============================================================================

@Composable
private fun SidebarBibliotecaDesktop(
    estado: EstadoBibliotecaDesktopUi,
    listState: LazyListState,
    controladorScrollTactil: ControladorScrollTactilBiblioteca,
    scope: CoroutineScope,
    editandoMaterias: Boolean,
    onAlternarEditarMaterias: () -> Unit,
    onSeleccionarMateria: (String) -> Unit,
    onNuevaMateria: () -> Unit,
    onSolicitarEditarMateria: (MateriaDesktopUi) -> Unit,
    onSolicitarEliminarMateria: (MateriaDesktopUi) -> Unit,
    onColapsarSidebar: () -> Unit,
    onAbrirInfoDrive: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val density = LocalDensity.current
    val interSync = remember { MutableInteractionSource() }
    val interColapsar = remember { MutableInteractionSource() }
    val interNuevaMat = remember { MutableInteractionSource() }

    DisposableEffect(controladorScrollTactil) {
        onDispose {
            controladorScrollTactil.actualizarZonaSidebar(null)
            controladorScrollTactil.actualizarZonaExcluida("scrollbar_sidebar", null)
        }
    }

    Row(modifier = Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width(264.dp)
                .fillMaxHeight()
                .background(c.sidebar)
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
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
                                .pointerHoverIcon(PointerIcon.Hand)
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
                            .background(if (estado.driveDetectado) c.verdeOk else c.naranjaCola),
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
                        if (estado.materias.any { it.editable }) {
                            TextoCalmo(
                                texto = if (editandoMaterias) "Listo" else "Editar",
                                estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onAlternarEditarMaterias)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    val mostrarScrollbarSidebar = listState.canScrollForward || listState.canScrollBackward
                    Box(modifier = Modifier.weight(1f, fill = false).fillMaxWidth()) {
                        LazyColumn(
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = if (mostrarScrollbarSidebar) 10.dp else 0.dp)
                                .onGloballyPositioned { coords ->
                                    val b = coords.boundsInWindow()
                                    val margenPx = if (mostrarScrollbarSidebar) with(density) { 12.dp.toPx() } else 0f
                                    controladorScrollTactil.actualizarZonaSidebar(
                                        Rect(b.left, b.top, (b.right - margenPx).coerceAtLeast(b.left), b.bottom),
                                    )
                                }
                                .arrastreDesplazamientoBiblioteca(
                                    scrollState = listState,
                                    horizontal = false,
                                    controladorTactil = controladorScrollTactil,
                                    scope = scope,
                                ),
                        ) {
                            items(estado.materias, key = { it.id }) { materia ->
                                val activa = estado.materiaSeleccionada.equals(materia.id, ignoreCase = true)
                                FilaMateriaSidebarDesktop(
                                    materia = materia,
                                    activa = activa,
                                    editando = editandoMaterias && materia.editable,
                                    onClick = { onSeleccionarMateria(materia.id) },
                                    onLongClick = { onSolicitarEditarMateria(materia) },
                                    onEditarClick = { onSolicitarEditarMateria(materia) },
                                    onEliminarClick = { onSolicitarEliminarMateria(materia) },
                                )
                            }
                        }
                        if (mostrarScrollbarSidebar) {
                            VerticalScrollbar(
                                adapter = rememberScrollbarAdapter(listState),
                                style = ScrollbarStyle(
                                    minimalHeight = 32.dp,
                                    thickness = 6.dp,
                                    shape = RoundedCornerShape(3.dp),
                                    hoverDurationMillis = 180,
                                    unhoverColor = c.ink.copy(alpha = if (c.esOscuro) 0.22f else 0.16f),
                                    hoverColor = c.ink.copy(alpha = if (c.esOscuro) 0.44f else 0.36f),
                                ),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .onGloballyPositioned {
                                        controladorScrollTactil.actualizarZonaExcluida("scrollbar_sidebar", it.boundsInWindow())
                                    },
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .applePressScale(interNuevaMat)
                            .clip(RoundedCornerShape(12.dp))
                            .pointerHoverIcon(PointerIcon.Hand)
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

            // Tarjeta fija inferior «PC + Drive» (1:1 con especificación Papel Calmo — solo sincronización)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .applePressScale(interSync)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.card)
                    .border(1.dp, c.border, RoundedCornerShape(14.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(
                        interactionSource = interSync,
                        indication = null,
                        onClick = onAbrirInfoDrive,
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
                        IconoCalmo(IconosPapelCalmo.Cloud, tint = c.ink, tamano = 17.dp)
                        TextoCalmo(
                            texto = "PC + Drive",
                            estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                            maxLines = 1,
                        )
                    }
                    val dispAct = estado.actualizacion.disponible
                    val conflictoArch = estado.conflictoArchivadorEquipo
                    val badgeTxt = when {
                        conflictoArch != null -> "Pausado"
                        dispAct != null -> "↑ v${dispAct.versionName}"
                        estado.driveDetectado -> "Drive OK"
                        estado.servidorActivo -> "Wi-Fi OK"
                        else -> "Local"
                    }
                    val badgeColor = when {
                        conflictoArch != null -> c.naranjaCola
                        dispAct != null -> c.accent
                        estado.driveDetectado || estado.servidorActivo -> c.verdeOk
                        else -> c.muted
                    }
                    TextoCalmo(
                        texto = badgeTxt,
                        estilo = TipografiaPapelCalmo.badge10(badgeColor, FontWeight.SemiBold),
                    )
                }

                val rolTexto = when {
                    estado.conflictoArchivadorEquipo != null -> "Otro archivador activo"
                    estado.archivar -> "Archivador"
                    else -> "Lector/Editor"
                }
                val verInst = estado.actualizacion.versionActual
                val subtituloSync = when {
                    estado.driveDetectado && estado.servidorActivo -> "$rolTexto · v$verInst · :${estado.puertoServidor}"
                    estado.driveDetectado -> "$rolTexto · v$verInst"
                    estado.servidorActivo -> "Wi-Fi · v$verInst · :${estado.puertoServidor}"
                    else -> "Local · v$verInst"
                }
                TextoCalmo(
                    texto = subtituloSync,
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
private fun FilaMateriaSidebarDesktop(
    materia: MateriaDesktopUi,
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
            .pointerHoverIcon(PointerIcon.Hand)
            .combinedClickable(
                onClick = onClick,
                onLongClick = if (materia.editable) onLongClick else null,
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
                        .clickable(interactionSource = interEdit, indication = null, onClick = onEditarClick),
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
                        .clickable(interactionSource = interDel, indication = null, onClick = onEliminarClick),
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
private fun CabeceraCompactaDesktop(
    estado: EstadoBibliotecaDesktopUi,
    chipsListState: LazyListState,
    controladorScrollTactil: ControladorScrollTactilBiblioteca,
    scope: CoroutineScope,
    onSeleccionarMateria: (String) -> Unit,
    onNuevaMateria: () -> Unit,
    onSolicitarEditarMateria: (MateriaDesktopUi) -> Unit,
    onAbrirInfoDrive: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    DisposableEffect(controladorScrollTactil) {
        onDispose { controladorScrollTactil.actualizarZonaChipsHorizontal(null) }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.sidebar),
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
                        .background(if (estado.driveDetectado) c.verdeOk else c.naranjaCola),
                )
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.card)
                    .border(1.dp, c.border, CircleShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onAbrirInfoDrive)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.Cloud, tint = c.ink, tamano = 15.dp)
                TextoCalmo("PC + Drive", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
                TextoCalmo(
                    texto = if (estado.driveDetectado) "Drive OK" else "Local",
                    estilo = TipografiaPapelCalmo.badge10(if (estado.driveDetectado) c.verdeOk else c.muted),
                )
            }
        }

        LazyRow(
            state = chipsListState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { controladorScrollTactil.actualizarZonaChipsHorizontal(it.boundsInWindow()) }
                .arrastreDesplazamientoBiblioteca(
                    scrollState = chipsListState,
                    horizontal = true,
                    controladorTactil = controladorScrollTactil,
                    scope = scope,
                ),
        ) {
            items(estado.materias, key = { it.id }) { materia ->
                val activa = estado.materiaSeleccionada.equals(materia.id, ignoreCase = true)
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (activa) c.accentSoft else c.card)
                        .border(1.dp, if (activa) Color.Transparent else c.border, CircleShape)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .combinedClickable(
                            onClick = { onSeleccionarMateria(materia.id) },
                            onLongClick = if (materia.editable) ({ onSolicitarEditarMateria(materia) }) else null,
                        )
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(materia.color))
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
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onNuevaMateria)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconoCalmo(IconosPapelCalmo.Plus, tint = c.accent, tamano = 14.dp)
                    TextoCalmo("Materia", TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium))
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
    }
}

// =============================================================================
// ÁREA PRINCIPAL: CABECERA, BUSCADOR FTS5 (CTRL+F) Y GRID 3:2
// =============================================================================

@Composable
private fun AreaPrincipalBibliotecaDesktop(
    estado: EstadoBibliotecaDesktopUi,
    gridState: LazyGridState,
    controladorScrollTactil: ControladorScrollTactilBiblioteca,
    scope: CoroutineScope,
    esOscuro: Boolean,
    mostrarBotonAbrirSidebar: Boolean,
    tituloCuadernoEnEditor: String?,
    searchFocusRequester: FocusRequester,
    modoSeleccion: Boolean,
    seleccionadosIds: Set<Long>,
    onAlternarModoSeleccion: () -> Unit,
    onAlternarSeleccionCuaderno: (Long) -> Unit,
    onSeleccionarTodos: () -> Unit,
    onSolicitarEliminarSeleccionados: () -> Unit,
    onSolicitarEliminarCuaderno: (CuadernoDesktopUi) -> Unit,
    onAbrirSidebar: () -> Unit,
    onAlternarTema: () -> Unit,
    onReescanear: () -> Unit,
    onAbrirMenuOrden: () -> Unit,
    onAbrirInfoDrive: () -> Unit,
    onVolverAlEditor: () -> Unit,
    onBusqueda: (String) -> Unit,
    onAbrirCuaderno: (CuadernoDesktopUi) -> Unit,
    onOpcionesCuaderno: (CuadernoDesktopUi) -> Unit,
    onNuevoCuaderno: () -> Unit,
    onImportarPdf: () -> Unit,
    onCerrarMensaje: () -> Unit,
    onInstalarActualizacion: () -> Unit,
    onDescartarActualizacion: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val interOrden = remember { MutableInteractionSource() }
    val interSidebar = remember { MutableInteractionSource() }
    val interTema = remember { MutableInteractionSource() }
    val interSync = remember { MutableInteractionSource() }
    val conteo = estado.cuadernos.size
    val textoConteo = buildString {
        append(if (conteo == 1) "1 apunte" else "$conteo apuntes")
        if (estado.escaneando) append(" · actualizando…")
    }

    Column(modifier = modifier.background(c.desk)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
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
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(interactionSource = interSidebar, indication = null, onClick = onAbrirSidebar),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Sidebar, tint = c.ink, tamano = 18.dp)
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        TextoCalmo(
                            texto = if (estado.materiaSeleccionada == EstadoBibliotecaDesktopUi.TODAS) {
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
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onSeleccionarTodos)
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextoCalmo(
                                texto = if (todosMarcados) "Ninguno" else "Seleccionar todo",
                                estilo = TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium),
                            )
                        }
                        val haySel = seleccionadosIds.isNotEmpty()
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(if (haySel) c.peligro else c.peligroSuave)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(enabled = haySel, onClick = onSolicitarEliminarSeleccionados)
                                .padding(horizontal = 14.dp),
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
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onAlternarModoSeleccion)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextoCalmo("Listo", TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.SemiBold))
                        }
                    } else {
                        if (!tituloCuadernoEnEditor.isNullOrBlank()) {
                            Row(
                                modifier = Modifier
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .background(c.accentSoft)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onVolverAlEditor)
                                    .padding(horizontal = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                IconoCalmo(IconosPapelCalmo.Pen, tint = c.accent, tamano = 14.dp)
                                TextoCalmo(
                                    texto = tituloCuadernoEnEditor,
                                    estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.SemiBold),
                                    modifier = Modifier.widthIn(max = 160.dp),
                                    maxLines = 1,
                                )
                            }
                        }

                        if (estado.cuadernos.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .background(c.card)
                                    .border(1.dp, c.border, CircleShape)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onAlternarModoSeleccion)
                                    .padding(horizontal = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                IconoCalmo(IconosPapelCalmo.Check, tint = c.muted, tamano = 14.dp)
                                TextoCalmo("Seleccionar", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
                            }
                        }

                        if (mostrarBotonAbrirSidebar) {
                            Row(
                                modifier = Modifier
                                    .height(38.dp)
                                    .clip(CircleShape)
                                    .background(c.card)
                                    .border(1.dp, c.border, CircleShape)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onAbrirInfoDrive)
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                IconoCalmo(IconosPapelCalmo.Cloud, tint = c.ink, tamano = 16.dp)
                                TextoCalmo("PC + Drive", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
                            }
                        }

                        // Botón de reescaneo instantáneo de Drive
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .applePressScale(interSync)
                                .clip(CircleShape)
                                .background(c.card)
                                .border(1.dp, c.border, CircleShape)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(interactionSource = interSync, indication = null, onClick = onReescanear),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Sync, tint = c.muted, tamano = 16.dp)
                        }

                        // Selector Ordenar
                        Row(
                            modifier = Modifier
                                .height(38.dp)
                                .applePressScale(interOrden)
                                .clip(CircleShape)
                                .background(c.card)
                                .border(1.dp, c.border, CircleShape)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(interactionSource = interOrden, indication = null, onClick = onAbrirMenuOrden)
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

                        // Selector Día (Papel Cálido) ↔ Noche Mate
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .applePressScale(interTema)
                                .clip(CircleShape)
                                .background(c.card)
                                .border(1.dp, c.border, CircleShape)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(interactionSource = interTema, indication = null, onClick = onAlternarTema),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(
                                icono = if (esOscuro) IconosPapelCalmo.Moon else IconosPapelCalmo.Sun,
                                tint = c.accent,
                                tamano = 16.dp,
                            )
                        }
                    }
                }
            }

            // Buscador ancho tipo píldora FTS5 instantáneo (`Ctrl+F`)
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
                            "Buscar apuntes por título o materia… (Ctrl+F)",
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester),
                    )
                }
                if (estado.consultaBusqueda.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .pointerHoverIcon(PointerIcon.Hand)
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
        if (pkgAct != null && (!actUi.avisoDescartado || actUi.enCurso)) {
            val tamanoTxt = com.conexion.apuntes.datos.ManifiestoActualizaciones.formatearTamanoMb(pkgAct.bytes)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.accentSoft)
                    .border(1.dp, c.accent.copy(alpha = 0.32f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                                maxLines = 1,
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
                            .background(if (actUi.enCurso) c.accent.copy(alpha = 0.55f) else c.accent)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = !actUi.enCurso, onClick = onInstalarActualizacion)
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        TextoCalmo(
                            texto = if (actUi.enCurso) "Actualizando…" else "Actualizar",
                            estilo = TipografiaPapelCalmo.subtitulo11(Color.White, FontWeight.SemiBold),
                        )
                    }
                    if (!actUi.enCurso) {
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onDescartarActualizacion),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 12.dp)
                        }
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
                        .pointerHoverIcon(PointerIcon.Hand)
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
                        } else if (estado.escaneando) {
                            "Escaneando apuntes en Drive…"
                        } else {
                            "Todavía no hay cuadernos aquí. Arrastra un .xopp o .pdf, o crea uno nuevo."
                        },
                        estilo = TipografiaPapelCalmo.cuerpo12(c.muted),
                    )
                    if (estado.consultaBusqueda.isBlank() && !estado.escaneando) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(c.accentSoft)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onNuevoCuaderno)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IconoCalmo(IconosPapelCalmo.Plus, tint = c.accent, tamano = 16.dp)
                                TextoCalmo(
                                    texto = "Crear cuaderno",
                                    estilo = TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.Medium),
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(c.card)
                                    .border(1.dp, c.border, CircleShape)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(onClick = onImportarPdf)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IconoCalmo(IconosPapelCalmo.FilePdf, tint = Color(0xFFE07A38), tamano = 16.dp)
                                TextoCalmo(
                                    texto = "Importar PDF",
                                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val density = LocalDensity.current
            DisposableEffect(controladorScrollTactil) {
                onDispose {
                    controladorScrollTactil.actualizarZonaGrid(null)
                    controladorScrollTactil.actualizarZonaExcluida("scrollbar_grid", null)
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 250.dp),
                    contentPadding = PaddingValues(start = 24.dp, end = 28.dp, top = 4.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { coords ->
                            val b = coords.boundsInWindow()
                            val margenScrollbarPx = with(density) { 24.dp.toPx() }
                            controladorScrollTactil.actualizarZonaGrid(
                                Rect(b.left, b.top, (b.right - margenScrollbarPx).coerceAtLeast(b.left), b.bottom),
                            )
                        }
                        .arrastreDesplazamientoBiblioteca(
                            scrollState = gridState,
                            horizontal = false,
                            controladorTactil = controladorScrollTactil,
                            scope = scope,
                        ),
                ) {
                    items(estado.cuadernos, key = { it.id }) { cuaderno ->
                        val seleccionado = cuaderno.id in seleccionadosIds
                        TarjetaCuadernoDesktop(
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
                VerticalScrollbar(
                    adapter = rememberScrollbarAdapter(gridState),
                    style = ScrollbarStyle(
                        minimalHeight = 40.dp,
                        thickness = 7.dp,
                        shape = RoundedCornerShape(4.dp),
                        hoverDurationMillis = 180,
                        unhoverColor = c.ink.copy(alpha = if (c.esOscuro) 0.24f else 0.18f),
                        hoverColor = c.ink.copy(alpha = if (c.esOscuro) 0.46f else 0.38f),
                    ),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(top = 4.dp, bottom = 88.dp, end = 5.dp)
                        .onGloballyPositioned {
                            controladorScrollTactil.actualizarZonaExcluida("scrollbar_grid", it.boundsInWindow())
                        },
                )
            }
        }
    }
}

/**
 * Interceptor `PointerEventPass.Initial` para desplazamiento táctil/arrastre directo sobre
 * `LazyVerticalGrid`, sidebar `LazyColumn` y chips `LazyRow` en Windows Desktop (`W4.A3`):
 * - Al superar `8 dp` de arrastre (o cuando `ControladorScrollTactilBiblioteca` ya está
 *   desplazando vía `PT_TOUCH` nativo), consume `Move` y `Release` en `Initial` para cancelar
 *   inmediatamente `combinedClickable` (`onClick`/`onLongClick`) y el botón `✎` de las tarjetas.
 * - Si Windows promovió el toque a `PointerType.Mouse` (sin delta nativo `PT_TOUCH` reciente),
 *   aplica `dispatchRawDelta` e inercia suave exponencial al soltar, evitando doble scroll.
 */
private fun Modifier.arrastreDesplazamientoBiblioteca(
    scrollState: ScrollableState,
    horizontal: Boolean,
    controladorTactil: ControladorScrollTactilBiblioteca,
    scope: CoroutineScope,
): Modifier = pointerInput(scrollState, horizontal, controladorTactil) {
    val slopPx = ControladorScrollTactilBiblioteca.UMBRAL_ARRASTRE_DP.dp.toPx()
    var jobInercia: Job? = null

    awaitPointerEventScope {
        var punteroId: PointerId? = null
        var origenPos = Offset.Zero
        var prevPos = Offset.Zero
        var prevTiempoMs = 0L
        var arrastrando = false
        var velocidadPxPorSeg = 0f

        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)

            // Si PT_TOUCH nativo ya está arrastrando, consumir eventos AWT sintetizados para cancelar clics sin doble scroll
            if (controladorTactil.estaArrastrandoNativo()) {
                ev.changes.forEach { ch ->
                    if (ch.pressed || ch.changedToUpIgnoreConsumed()) {
                        ch.consume()
                    }
                }
                if (arrastrando) {
                    controladorTactil.marcarFinArrastreCompose()
                }
                arrastrando = false
                punteroId = null
                velocidadPxPorSeg = 0f
                continue
            }

            when (ev.type) {
                PointerEventType.Press -> {
                    jobInercia?.cancel()
                    jobInercia = null
                    if (ev.buttons.isSecondaryPressed || ev.buttons.isTertiaryPressed) continue
                    val ch = ev.changes.firstOrNull { it.pressed } ?: continue
                    punteroId = ch.id
                    origenPos = ch.position
                    prevPos = ch.position
                    prevTiempoMs = ch.uptimeMillis
                    arrastrando = false
                    velocidadPxPorSeg = 0f
                }

                PointerEventType.Move -> {
                    val idActivo = punteroId ?: continue
                    val ch = ev.changes.firstOrNull { it.id == idActivo } ?: continue
                    if (!ch.pressed) {
                        if (arrastrando) controladorTactil.marcarFinArrastreCompose()
                        punteroId = null
                        arrastrando = false
                        velocidadPxPorSeg = 0f
                        continue
                    }

                    val dxTotal = ch.position.x - origenPos.x
                    val dyTotal = ch.position.y - origenPos.y
                    val distTotal = hypot(dxTotal, dyTotal)
                    val eraArrastrando = arrastrando

                    if (!arrastrando && distTotal >= slopPx) {
                        arrastrando = true
                        controladorTactil.marcarInicioArrastreCompose()
                    }

                    if (arrastrando) {
                        // Consumir en Initial -> cancela Press/Click/LongClick en TarjetaCuadernoDesktop
                        ch.consume()
                        val deltaEje = if (!eraArrastrando) {
                            if (horizontal) -(ch.position.x - origenPos.x) else -(ch.position.y - origenPos.y)
                        } else {
                            if (horizontal) -(ch.position.x - prevPos.x) else -(ch.position.y - prevPos.y)
                        }
                        if (!controladorTactil.tuvoScrollNativoReciente() && abs(deltaEje) > 0.05f) {
                            scrollState.dispatchRawDelta(deltaEje)
                            val dtMs = (ch.uptimeMillis - prevTiempoMs).coerceAtLeast(1L)
                            val dtS = dtMs / 1000f
                            if (dtS in 0.002f..0.09f) {
                                val paso = if (horizontal) -(ch.position.x - prevPos.x) else -(ch.position.y - prevPos.y)
                                val v = (paso / dtS).coerceIn(-4200f, 4200f)
                                velocidadPxPorSeg = velocidadPxPorSeg * 0.4f + v * 0.6f
                            }
                        }
                    }

                    prevPos = ch.position
                    prevTiempoMs = ch.uptimeMillis
                }

                PointerEventType.Release -> {
                    val idActivo = punteroId
                    val ch = if (idActivo != null) {
                        ev.changes.firstOrNull { it.id == idActivo }
                    } else {
                        ev.changes.firstOrNull()
                    }
                    val distAlSoltar = if (ch != null && idActivo != null) {
                        hypot(ch.position.x - origenPos.x, ch.position.y - origenPos.y)
                    } else {
                        0f
                    }
                    val debeCancelarClic = arrastrando || distAlSoltar >= slopPx || controladorTactil.debeSuprimirClic()

                    if (debeCancelarClic) {
                        ev.changes.forEach { it.consume() }
                    }
                    if (arrastrando) {
                        controladorTactil.marcarFinArrastreCompose()
                        val velInicial = velocidadPxPorSeg
                        if (!controladorTactil.tuvoScrollNativoReciente() && abs(velInicial) > 95f) {
                            jobInercia?.cancel()
                            jobInercia = scope.launch {
                                var v = velInicial
                                var prevNs = withFrameNanos { it }
                                while (abs(v) > 28f) {
                                    val nowNs = withFrameNanos { it }
                                    val dt = ((nowNs - prevNs).coerceIn(1_000_000L, 50_000_000L) / 1_000_000_000.0).toFloat()
                                    prevNs = nowNs
                                    val consumido = scrollState.dispatchRawDelta(v * dt)
                                    if (abs(consumido) < 0.05f) break
                                    v *= exp((-6.5f * dt).toDouble()).toFloat()
                                }
                            }
                        }
                    }
                    if (ch == null || !ch.pressed) {
                        punteroId = null
                        arrastrando = false
                        velocidadPxPorSeg = 0f
                    }
                }

                PointerEventType.Scroll -> {
                    jobInercia?.cancel()
                    jobInercia = null
                }

                else -> Unit
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TarjetaCuadernoDesktop(
    cuaderno: CuadernoDesktopUi,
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
                    if (f.isFile && f.length() > 0L) {
                        val img = SkiaImage.makeFromEncoded(f.readBytes())
                        try {
                            img.toComposeImageBitmap()
                        } finally {
                            img.close()
                        }
                    } else null
                } catch (_: Throwable) {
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
            .pointerHoverIcon(PointerIcon.Hand)
            .pointerInput(cuaderno.id, modoSeleccion) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed && !modoSeleccion) {
                            ev.changes.forEach { it.consume() }
                            onOpcionesClick()
                        }
                    }
                }
            }
            .combinedClickable(
                interactionSource = interaccion,
                indication = null,
                onClick = onClick,
                onLongClick = if (modoSeleccion) null else onOpcionesClick,
            ),
    ) {
        // Miniatura 3:2 (atenuada en Noche Mate para cero fatiga visual)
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
                MiniaturaVectorialDesktop(
                    estiloPapel = cuaderno.estiloPapel,
                    colores = c,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (c.esOscuro) 0.78f else 1f),
                )
            }

            // Píldora de formato arriba-izquierda (`.xopp`, `PDF anotado`, `PDF`)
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

            // Esquina superior derecha: checkbox en modo selección, o botones directos `✎` + `🗑` en 1 clic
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
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .applePressScale(interOpciones)
                            .clip(CircleShape)
                            .background(c.card.copy(alpha = 0.90f))
                            .border(1.dp, c.border, CircleShape)
                            .clickable(interactionSource = interOpciones, indication = null, onClick = onOpcionesClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconoCalmo(IconosPapelCalmo.Edit, tint = c.muted, tamano = 14.dp)
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .applePressScale(interEliminar)
                            .clip(CircleShape)
                            .background(c.card.copy(alpha = 0.90f))
                            .border(1.dp, c.border, CircleShape)
                            .clickable(interactionSource = interEliminar, indication = null, onClick = onEliminarClick),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconoCalmo(IconosPapelCalmo.Trash, tint = c.peligro, tamano = 14.dp)
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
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
                            .background(cuaderno.colorMateria),
                    )
                    val sufijoPag = if (cuaderno.paginas == 1) "1 p." else "${cuaderno.paginas} p."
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
                BadgeEstadoTarjeta(texto = cuaderno.estadoTexto, tipo = cuaderno.estadoTipo)
                TextoCalmo(
                    texto = cuaderno.fechaTexto,
                    estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Normal),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BadgeEstadoTarjeta(texto: String, tipo: EstadoSyncTarjeta) {
    val c = LocalPapelCalmo.current
    val (bg, fg) = when (tipo) {
        EstadoSyncTarjeta.SINCRONIZADO -> c.verdeFondo to c.verdeOk
        EstadoSyncTarjeta.PENDIENTE -> c.naranjaFondo to c.naranjaCola
        EstadoSyncTarjeta.LOCAL -> c.rowHover to c.muted
    }
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.badge10(fg, FontWeight.Medium), maxLines = 1)
    }
}

@Composable
private fun MiniaturaVectorialDesktop(
    estiloPapel: String,
    colores: ColoresPapelCalmo,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        drawRect(color = colores.paper)
        val step = 16.dp.toPx()
        when (estiloPapel.lowercase()) {
            "graph" -> {
                var x = step
                while (x < size.width) {
                    drawLine(colores.grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.8f)
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(colores.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.8f)
                    y += step
                }
            }
            "ruled", "lined" -> {
                if (estiloPapel.equals("lined", ignoreCase = true)) {
                    val mx = size.width * 0.16f
                    drawLine(colores.margin, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 1f)
                }
                var y = step * 1.2f
                while (y < size.height) {
                    drawLine(colores.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.9f)
                    y += step
                }
            }
            "dotted" -> {
                var y = step
                while (y < size.height) {
                    var x = step
                    while (x < size.width) {
                        drawCircle(colores.grid, radius = 1.2f, center = Offset(x, y))
                        x += step
                    }
                    y += step
                }
            }
            "pdf" -> {
                val padX = size.width * 0.14f
                var y = size.height * 0.24f
                val widths = floatArrayOf(0.55f, 0.72f, 0.68f, 0.60f, 0.45f)
                for (wFrac in widths) {
                    drawLine(
                        color = colores.muted.copy(alpha = 0.26f),
                        start = Offset(padX, y),
                        end = Offset(padX + size.width * wFrac, y),
                        strokeWidth = 3f,
                    )
                    y += 14.dp.toPx()
                }
            }
        }
    }
}

@Composable
private fun BotonBurbujaRapidaDesktop(
    icono: ImageVector,
    tintIcono: Color,
    fondoIcono: Color,
    etiqueta: String,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val inter = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .width(128.dp)
            .applePressScale(inter)
            .clip(RoundedCornerShape(14.dp))
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = inter, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(fondoIcono),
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

// =============================================================================
// MODALES APPLE GLASS (`26dp` blur, `RoundedCornerShape(20.dp)`)
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModalNuevoCuadernoDesktop(
    hazeState: HazeState,
    materias: List<MateriaDesktopUi>,
    materiaInicialId: String,
    onCrear: (String, String, PlantillaOpcionModal, TamanoHojaPreset, OrientacionPagina) -> Unit,
    onImportarPdf: (String, String) -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var titulo by remember { mutableStateOf("") }
    var materiaSel by remember {
        mutableStateOf(
            if (materiaInicialId != EstadoBibliotecaDesktopUi.TODAS && materias.any { it.id == materiaInicialId }) {
                materiaInicialId
            } else {
                materias.firstOrNull()?.id ?: EstadoBibliotecaDesktopUi.SIN_CLASIFICAR
            },
        )
    }
    var plantillaSel by remember { mutableStateOf(PLANTILLAS_MODAL.first()) }
    var presetSel by remember { mutableStateOf(TamanoHojaPreset.A4) }
    var orientacionSel by remember { mutableStateOf(OrientacionPagina.VERTICAL) }
    val focusReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try {
            focusReq.requestFocus()
        } catch (_: Throwable) {
        }
    }

    fun enviar() {
        onCrear(titulo.trim().ifBlank { "Nuevo apunte" }, materiaSel, plantillaSel, presetSel, orientacionSel)
    }

    ContenedorModalGlass(hazeState = hazeState, titulo = "Nuevo cuaderno", onCerrar = onCerrar) {
        CampoTextoModal(
            etiqueta = "Título",
            valor = titulo,
            placeholder = "Ej. Derivadas parciales · Clase 4",
            onValueChange = { titulo = it },
            onEnter = { enviar() },
            focusRequester = focusReq,
        )

        if (materias.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                TextoCalmo("MATERIA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    materias.forEach { mat ->
                        val activa = materiaSel == mat.id
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (activa) c.accentSoft else c.paperAlt)
                                .border(1.dp, if (activa) c.accent.copy(alpha = 0.45f) else c.border, CircleShape)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { materiaSel = mat.id }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(mat.color))
                            TextoCalmo(
                                texto = mat.cortoVisible,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    if (activa) c.accent else c.ink,
                                    if (activa) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            TextoCalmo("PAPEL", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PLANTILLAS_MODAL.forEach { p ->
                    ChipModal(
                        texto = p.etiqueta,
                        activo = plantillaSel == p,
                        onClick = { plantillaSel = p },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo("TAMAÑO", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "A4" to TamanoHojaPreset.A4,
                        "Carta" to TamanoHojaPreset.CARTA,
                        "Legal" to TamanoHojaPreset.LEGAL,
                    ).forEach { (etiq, pr) ->
                        ChipModal(
                            texto = etiq,
                            activo = presetSel == pr,
                            onClick = { presetSel = pr },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(0.75f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo("ORIENTACIÓN", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChipModal(
                        texto = "Vert.",
                        activo = orientacionSel == OrientacionPagina.VERTICAL,
                        onClick = { orientacionSel = OrientacionPagina.VERTICAL },
                        modifier = Modifier.weight(1f),
                    )
                    ChipModal(
                        texto = "Horiz.",
                        activo = orientacionSel == OrientacionPagina.HORIZONTAL,
                        onClick = { orientacionSel = OrientacionPagina.HORIZONTAL },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0x20E07A38))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable { onImportarPdf(titulo, materiaSel) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconoCalmo(IconosPapelCalmo.FilePdf, tint = Color(0xFFE07A38), tamano = 14.dp)
                TextoCalmo("Importar PDF", TipografiaPapelCalmo.subtitulo11(Color(0xFFE07A38), FontWeight.Medium))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonSecundarioModal("Cancelar", onCerrar)
                BotonPrimarioModal("Crear", onClick = { enviar() })
            }
        }
    }
}

@Composable
private fun ModalNuevaMateriaDesktop(
    hazeState: HazeState,
    onAgregar: (String, Color) -> String?,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var nombre by remember { mutableStateOf("") }
    var colorSel by remember { mutableStateOf(ColoresMaterias.PaletaCreacion.first()) }
    var errorNombre by remember { mutableStateOf<String?>(null) }
    val focusReq = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try {
            focusReq.requestFocus()
        } catch (_: Throwable) {
        }
    }

    fun enviar() {
        val limpio = GestorMateriasPuro.limpiarNombreMateria(nombre)
        if (GestorMateriasPuro.esNombreReservado(limpio)) {
            errorNombre = "Escribe un nombre válido (ej. Física II, Base de Datos…)"
            return
        }
        errorNombre = onAgregar(limpio, colorSel)
    }

    ContenedorModalGlass(hazeState = hazeState, titulo = "Nueva materia", onCerrar = onCerrar) {
        CampoTextoModal(
            etiqueta = "Nombre",
            valor = nombre,
            placeholder = "Ej. Física II, Base de Datos…",
            error = errorNombre,
            onValueChange = {
                nombre = it
                errorNombre = null
            },
            onEnter = { enviar() },
            focusRequester = focusReq,
        )

        SelectorColorMateria(colorSeleccionado = colorSel, onSeleccionar = { colorSel = it })

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonSecundarioModal("Cancelar", onCerrar)
            Spacer(Modifier.width(8.dp))
            BotonPrimarioModal("Añadir", onClick = { enviar() })
        }
    }
}

@Composable
private fun ModalEditarMateriaDesktop(
    hazeState: HazeState,
    materia: MateriaDesktopUi,
    onGuardar: (String, Int?) -> String?,
    onEliminar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var nombre by remember(materia.id) { mutableStateOf(materia.nombre) }
    var colorSel by remember(materia.id) { mutableStateOf(materia.color) }
    var errorNombre by remember { mutableStateOf<String?>(null) }
    var confirmandoEliminar by remember { mutableStateOf(false) }

    fun enviar() {
        errorNombre = onGuardar(nombre, colorSel.toArgb())
    }

    ContenedorModalGlass(hazeState = hazeState, titulo = "Editar materia", onCerrar = onCerrar) {
        CampoTextoModal(
            etiqueta = "Nombre",
            valor = nombre,
            placeholder = "Nombre de la materia",
            error = errorNombre,
            onValueChange = {
                nombre = it
                errorNombre = null
            },
            onEnter = { enviar() },
        )

        SelectorColorMateria(colorSeleccionado = colorSel, onSeleccionar = { colorSel = it })

        if (confirmandoEliminar) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.peligroSuave)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextoCalmo(
                    texto = "¿Eliminar «${materia.nombre}»? Tus apuntes no se borran: pasarán a Sin clasificar.",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.peligro, FontWeight.Medium),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BotonSecundarioModal("No", onClick = { confirmandoEliminar = false })
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(c.peligro)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(onClick = onEliminar)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        TextoCalmo("Eliminar materia", TipografiaPapelCalmo.subtitulo11(Color.White, FontWeight.SemiBold))
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!confirmandoEliminar) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.peligroSuave)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { confirmandoEliminar = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    TextoCalmo("Eliminar", TipografiaPapelCalmo.subtitulo11(c.peligro, FontWeight.Medium))
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonSecundarioModal("Cancelar", onCerrar)
                BotonPrimarioModal("Guardar", onClick = { enviar() })
            }
        }
    }
}

@Composable
private fun ModalEliminarMateriaDesktop(
    hazeState: HazeState,
    materia: MateriaDesktopUi,
    onConfirmar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    ContenedorModalGlass(hazeState = hazeState, titulo = "Eliminar materia", onCerrar = onCerrar) {
        TextoCalmo(
            texto = "¿Quitar la materia «${materia.nombre}»? Ningún apunte será eliminado: sus archivos pasarán automáticamente a «Sin clasificar».",
            estilo = TipografiaPapelCalmo.cuerpo12(c.ink),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonSecundarioModal("Cancelar", onCerrar)
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.peligro)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onConfirmar)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                TextoCalmo("Eliminar", TipografiaPapelCalmo.subtitulo11(Color.White, FontWeight.SemiBold))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModalOpcionesCuadernoDesktop(
    hazeState: HazeState,
    cuaderno: CuadernoDesktopUi,
    materias: List<MateriaDesktopUi>,
    onAbrirEditor: () -> Unit,
    onRenombrar: (String) -> String?,
    onCambiarMateria: (String) -> String?,
    onAbrirEnExplorador: () -> Unit,
    onEliminar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var titulo by remember(cuaderno.id) { mutableStateOf(cuaderno.titulo) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmandoEliminar by remember { mutableStateOf(false) }

    ContenedorModalGlass(hazeState = hazeState, titulo = "Opciones del apunte", onCerrar = onCerrar) {
        CampoTextoModal(
            etiqueta = "Título",
            valor = titulo,
            placeholder = "Título del apunte",
            error = error,
            onValueChange = {
                titulo = it
                error = null
            },
            onEnter = { error = onRenombrar(titulo) },
        )

        if (materias.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                TextoCalmo("MOVER A MATERIA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    materias.forEach { mat ->
                        val activa = mat.nombre.equals(cuaderno.materia, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (activa) c.accentSoft else c.paperAlt)
                                .border(1.dp, if (activa) c.accent.copy(alpha = 0.45f) else c.border, CircleShape)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable {
                                    if (!activa) error = onCambiarMateria(mat.nombre)
                                }
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(mat.color))
                            TextoCalmo(
                                texto = mat.cortoVisible,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    if (activa) c.accent else c.ink,
                                    if (activa) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.paperAlt)
                    .border(1.dp, c.border, RoundedCornerShape(11.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onAbrirEditor)
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextoCalmo("Abrir en Editor", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(c.paperAlt)
                    .border(1.dp, c.border, RoundedCornerShape(11.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onAbrirEnExplorador)
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextoCalmo("Ver en Explorador", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
            }
        }

        if (confirmandoEliminar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.peligroSuave)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("¿Eliminar del disco?", TipografiaPapelCalmo.subtitulo11(c.peligro, FontWeight.SemiBold))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BotonSecundarioModal("No", onClick = { confirmandoEliminar = false })
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(c.peligro)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(onClick = onEliminar)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        TextoCalmo("Sí, eliminar", TipografiaPapelCalmo.badge10(Color.White, FontWeight.SemiBold))
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!confirmandoEliminar) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.peligroSuave)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable { confirmandoEliminar = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    TextoCalmo("Eliminar", TipografiaPapelCalmo.subtitulo11(c.peligro, FontWeight.Medium))
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonSecundarioModal("Cerrar", onCerrar)
                BotonPrimarioModal("Guardar título", onClick = { error = onRenombrar(titulo) })
            }
        }
    }
}

@Composable
private fun ModalConfirmarEliminarCuadernosDesktop(
    hazeState: HazeState,
    cuadernos: List<CuadernoDesktopUi>,
    onConfirmar: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val n = cuadernos.size
    val tituloModal = if (n == 1) "Eliminar apunte" else "Eliminar $n apuntes"
    val mensaje = if (n == 1) {
        "¿Eliminar «${cuadernos.first().titulo}»? Se eliminará del disco y se propagará la baja a tus demás dispositivos conectados a Google Drive."
    } else {
        "¿Eliminar los $n apuntes seleccionados? Se eliminarán del disco y se propagará la baja a tus demás dispositivos conectados a Google Drive."
    }
    ContenedorModalGlass(hazeState = hazeState, titulo = tituloModal, onCerrar = onCerrar) {
        TextoCalmo(texto = mensaje, estilo = TipografiaPapelCalmo.cuerpo12(c.ink))
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonSecundarioModal("Cancelar", onCerrar)
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.peligro)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onConfirmar)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                TextoCalmo(
                    texto = if (n == 1) "Eliminar" else "Eliminar ($n)",
                    estilo = TipografiaPapelCalmo.subtitulo11(Color.White, FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
private fun ModalInfoDriveDesktop(
    hazeState: HazeState,
    estado: EstadoBibliotecaDesktopUi,
    rutaBdLocal: String,
    onCambiarRolArchivar: (Boolean) -> Unit,
    onBuscarActualizaciones: () -> Unit,
    onInstalarActualizacion: () -> Unit,
    onCopiarDireccion: () -> Unit,
    onCopiarClave: () -> Unit,
    onAbrirCarpetaDrive: () -> Unit,
    onReescanear: () -> Unit,
    onCerrar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    var mostrarClave by remember { mutableStateOf(false) }

    ContenedorModalGlass(hazeState = hazeState, titulo = "Sincronización PC + Drive", onCerrar = onCerrar) {
        // 1. Google Drive (sincronización principal en cualquier red)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("GOOGLE DRIVE (CUALQUIER RED)", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                TextoCalmo(
                    texto = if (estado.driveDetectado) "Conectado" else "Modo local",
                    estilo = TipografiaPapelCalmo.badge10(
                        if (estado.driveDetectado) c.verdeOk else c.naranjaCola,
                        FontWeight.SemiBold,
                    ),
                )
            }
            TextoCalmo(estado.rutaClases, TipografiaPapelCalmo.subtitulo11(c.ink), maxLines = 2)
            val estadoBuzon = if (!estado.rutaBuzonTableta.isNullOrBlank()) {
                "Buzón tableta detectado (Apuntes-tableta)"
            } else {
                "Buzón tableta: se detecta automáticamente al conectar Drive"
            }
            TextoCalmo(estadoBuzon, TipografiaPapelCalmo.badge10(c.muted), maxLines = 1)
            TextoCalmo(
                texto = "Rol de este equipo (dejar solo 1 PC como Archivador):",
                estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Medium),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.rowHover)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val opcionesRol = listOf(
                    true to "PC principal (Archivador)",
                    false to "Laptop / 2-en-1 (Lector/Editor)",
                )
                for ((valor, etiqueta) in opcionesRol) {
                    val activa = estado.archivar == valor
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (activa) c.card else Color.Transparent)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { if (!activa) onCambiarRolArchivar(valor) }
                            .padding(vertical = 7.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        TextoCalmo(
                            texto = etiqueta,
                            estilo = TipografiaPapelCalmo.badge10(
                                color = if (activa) c.ink else c.muted,
                                peso = if (activa) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            val conflictoArchModal = estado.conflictoArchivadorEquipo
            if (!conflictoArchModal.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.naranjaCola.copy(alpha = 0.14f))
                        .border(1.dp, c.naranjaCola.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo(
                        texto = "Archivado pausado: «$conflictoArchModal» ya archiva esta carpeta de Drive.",
                        estilo = TipografiaPapelCalmo.badge10(c.naranjaCola, FontWeight.Medium),
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(c.naranjaCola)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable { onCambiarRolArchivar(false) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        TextoCalmo("Usar Lector", TipografiaPapelCalmo.badge10(Color.White, FontWeight.SemiBold))
                    }
                }
            }
            TextoCalmo(
                texto = "SQLite local: $rutaBdLocal",
                estilo = TipografiaPapelCalmo.badge10(c.muted),
                maxLines = 1,
            )
        }

        // 2. Servidor Local Wi-Fi (:8787, opcional cuando compartan la misma red)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("SERVIDOR LOCAL WI-FI (OPCIONAL)", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                TextoCalmo(
                    texto = when {
                        estado.servidorActivo -> "Escuchando :${estado.puertoServidor}"
                        estado.errorServidor != null -> "Puerto ocupado"
                        else -> "Inactivo"
                    },
                    estilo = TipografiaPapelCalmo.badge10(
                        if (estado.servidorActivo) c.verdeOk else c.naranjaCola,
                        FontWeight.SemiBold,
                    ),
                )
            }
            val dirTexto = if (estado.ipLocal.isNotBlank()) "${estado.ipLocal}:${estado.puertoServidor}" else "localhost:${estado.puertoServidor}"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("Dirección: $dirTexto", TipografiaPapelCalmo.subtitulo11(c.ink))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(c.accentSoft)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(onClick = onCopiarDireccion)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    TextoCalmo("Copiar IP", TipografiaPapelCalmo.badge10(c.accent, FontWeight.Medium))
                }
            }
            if (estado.claveServidor.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val claveVisible = if (mostrarClave) estado.claveServidor else "•••••-•••••"
                    TextoCalmo("Clave: $claveVisible", TipografiaPapelCalmo.subtitulo11(c.ink))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(c.rowHover)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { mostrarClave = !mostrarClave }
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        ) {
                            TextoCalmo(if (mostrarClave) "Ocultar" else "Ver", TipografiaPapelCalmo.badge10(c.muted, FontWeight.Medium))
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(c.accentSoft)
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(onClick = onCopiarClave)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            TextoCalmo("Copiar clave", TipografiaPapelCalmo.badge10(c.accent, FontWeight.Medium))
                        }
                    }
                }
            }
            if (!estado.servidorActivo && !estado.errorServidor.isNullOrBlank()) {
                TextoCalmo(
                    texto = "No se pudo abrir el puerto ${estado.puertoServidor}: ${estado.errorServidor}",
                    estilo = TipografiaPapelCalmo.badge10(c.naranjaCola),
                )
            }
        }

        // 3. Auto-actualizaciones vía Google Drive (`Apuntes/app/actualizaciones.json`)
        val actUi = estado.actualizacion
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextoCalmo("ACTUALIZACIONES", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                TextoCalmo(
                    texto = "Instalada v${actUi.versionActual}",
                    estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Medium),
                )
            }
            val pkg = actUi.disponible
            if (pkg != null) {
                val tamTxt = com.conexion.apuntes.datos.ManifiestoActualizaciones.formatearTamanoMb(pkg.bytes)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextoCalmo(
                            texto = "v${pkg.versionName} disponible" + if (tamTxt.isNotBlank()) " · $tamTxt" else "",
                            estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.SemiBold),
                        )
                        val info = actUi.progresoTexto ?: actUi.error ?: pkg.notas
                        if (info.isNotBlank()) {
                            TextoCalmo(
                                texto = info,
                                estilo = TipografiaPapelCalmo.badge10(if (actUi.error != null) c.peligro else c.muted),
                                maxLines = 2,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (actUi.enCurso) c.accent.copy(alpha = 0.55f) else c.accent)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = !actUi.enCurso, onClick = onInstalarActualizacion)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        TextoCalmo(
                            texto = if (actUi.enCurso) "Actualizando…" else "Actualizar",
                            estilo = TipografiaPapelCalmo.badge10(Color.White, FontWeight.SemiBold),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo(
                        texto = if (actUi.verificando) "Buscando en Drive…" else "Al día (vía Apuntes/app en Drive)",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.ink),
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(c.accentSoft)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = !actUi.verificando, onClick = onBuscarActualizaciones)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        TextoCalmo("Buscar", TipografiaPapelCalmo.badge10(c.accent, FontWeight.Medium))
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotonSecundarioModal("Ver carpeta", onAbrirCarpetaDrive)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonSecundarioModal("Reescanear", onReescanear)
                BotonPrimarioModal("Listo", onCerrar)
            }
        }
    }
}

// =============================================================================
// COMPONENTES REUTILIZABLES DE MODAL PAPEL CALMO
// =============================================================================

@Composable
private fun ContenedorModalGlass(
    hazeState: HazeState,
    titulo: String,
    onCerrar: () -> Unit,
    contenido: @Composable () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 448.dp)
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
            TextoCalmo(titulo, TipografiaPapelCalmo.titulo14(c.ink))
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(onClick = onCerrar),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Close, tint = c.muted, tamano = 14.dp)
            }
        }
        contenido()
    }
}

@Composable
private fun CampoTextoModal(
    etiqueta: String,
    valor: String,
    placeholder: String,
    error: String? = null,
    onValueChange: (String) -> Unit,
    onEnter: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    val c = LocalPapelCalmo.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.paperAlt)
                .border(1.dp, if (error != null) c.peligro else c.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 13.dp, vertical = 10.dp),
        ) {
            if (valor.isEmpty()) {
                TextoCalmo(placeholder, TipografiaPapelCalmo.cuerpo12(c.muted))
            }
            BasicTextField(
                value = valor,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TipografiaPapelCalmo.cuerpo12(c.ink),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown && (ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                            onEnter()
                            true
                        } else false
                    },
            )
        }
        if (!error.isNullOrBlank()) {
            TextoCalmo(error, TipografiaPapelCalmo.subtitulo11(c.peligro))
        }
    }
}

@Composable
private fun SelectorColorMateria(
    colorSeleccionado: Color,
    onSeleccionar: (Color) -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextoCalmo("COLOR", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ColoresMaterias.PaletaCreacion.forEach { tono ->
                val act = colorSeleccionado == tono
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .then(if (act) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionar(tono) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = Modifier.size(22.dp).clip(CircleShape).background(tono))
                }
            }
        }
    }
}

@Composable
private fun ChipModal(
    texto: String,
    activo: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (activo) c.accentSoft else c.paperAlt)
            .border(1.dp, if (activo) c.accent.copy(alpha = 0.45f) else c.border, RoundedCornerShape(10.dp))
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(
            texto = texto,
            estilo = TipografiaPapelCalmo.badge10(
                if (activo) c.accent else c.ink,
                if (activo) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun BotonPrimarioModal(texto: String, onClick: () -> Unit) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(c.accent)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.subtitulo11(Color.White, FontWeight.SemiBold))
    }
}

@Composable
private fun BotonSecundarioModal(texto: String, onClick: () -> Unit) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(c.rowHover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
    }
}
