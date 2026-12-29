package com.conexion.apuntes.desktop.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.conexion.apuntes.desktop.entrada.EstadoModoDispositivo
import com.conexion.apuntes.desktop.entrada.PreferenciaModoDispositivo
import com.conexion.apuntes.desktop.lienzo.LienzoDesktop
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.desktop.tema.TextoCalmo
import com.conexion.apuntes.desktop.tema.TipografiaPapelCalmo
import com.conexion.apuntes.desktop.tema.appleGlass
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/**
 * Pantalla principal del Editor MVP Windows «Papel Calmo» 1:1 (`W3.3` + `W3.4` + `W3.A1`).
 *
 * - Entrada nativa `PT_PEN` / `PT_TOUCH` gestionada a 334–459 Hz vía `apuntes_winink.dll`.
 * - Entrada de ratón/touchpad (`PointerType.Mouse`):
 *   - Rueda vertical / `Shift+rueda` horizontal / `Ctrl+rueda` zoom centrado en cursor.
 *   - Arrastrar con botón central, botón derecho, `Espacio+arrastrar` o herramienta Mano -> paneo libre.
 *   - Arrastrar con botón izquierdo en Modo Escritorio (cuando no hay lápiz activo) -> trazo/borrador.
 */
@Composable
fun PantallaEditorDesktop(
    vm: EditorDesktopViewModel,
    escalaDpi: Float,
    estadoModo: EstadoModoDispositivo,
    esOscuro: Boolean,
    onCambiarModo: (PreferenciaModoDispositivo) -> Unit,
    onAlternarTema: () -> Unit,
    onVolverBiblioteca: () -> Unit,
    onAbrirDialogoXopp: () -> Unit,
    onImportarPdfDialogo: () -> Unit,
    onGuardarDialogoXopp: (forzarDialogo: Boolean) -> Unit,
    onExportarPdfDialogo: () -> Unit,
    onInsertarImagenDialogo: () -> Unit,
    onAbrirDiagnostico: () -> Unit,
) {
    val ui by vm.ui.collectAsState()
    val versionRenderState = vm.versionRender.collectAsState()
    val c = LocalPapelCalmo.current
    val hazeState = remember { HazeState() }
    val pestana = vm.pestanaActiva
    var mouseArrastrandoPanUi by remember { mutableStateOf(false) }
    val mostrarCursorMano = ui.herramienta == HerramientaEditorDesktop.MANO || ui.espacioPanActivo || mouseArrastrandoPanUi

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk)
            .onSizeChanged { sz ->
                vm.actualizarViewport(sz.width.toFloat(), sz.height.toFloat(), escalaDpi)
            },
    ) {
        // Lienzo GPU Skia + manejo nativo de rueda y ratón (sin interferir con PT_PEN/PT_TOUCH)
        LienzoDesktop(
            documento = pestana.documento,
            layout = pestana.layout,
            camara = pestana.camara,
            indiceEspacial = pestana.indiceEspacial,
            cacheTeselas = vm.cacheTeselas,
            obtenerTrazoHumedo = { vm.trazoHumedo },
            obtenerCursor = { vm.cursorLienzo },
            obtenerImagenSeleccionada = { vm.imagenSeleccionada },
            motorInstrumentos = vm.motorInstrumentos,
            archivoBgPdf = pestana.archivoBgPdf,
            archivoXoppReferencia = pestana.archivoDestino,
            modoNoche = esOscuro,
            versionRenderState = versionRenderState,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState)
                .pointerHoverIcon(if (mostrarCursorMano) PointerIcon.Hand else PointerIcon.Default)
                .pointerInput(vm) {
                    var mouseArrastrandoPan = false
                    var mouseArrastrandoTrazo = false
                    var mouseArrastrandoImagen = false
                    var mouseArrastrandoInstrumento = false
                    var prevMouseX = 0f
                    var prevMouseY = 0f

                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull() ?: continue

                            // 1. Rueda del ratón y gestos de touchpad (vertical, horizontal, Shift+rueda y Ctrl+rueda zoom)
                            if (ev.type == PointerEventType.Scroll) {
                                val delta = change.scrollDelta
                                vm.gestorEntrada.procesarRuedaMouse(
                                    deltaX = delta.x,
                                    deltaY = delta.y,
                                    ctrlPulsado = ev.keyboardModifiers.isCtrlPressed,
                                    shiftPulsado = ev.keyboardModifiers.isShiftPressed,
                                    xPx = change.position.x,
                                    yPx = change.position.y,
                                )
                                change.consume()
                                continue
                            }

                            // 2. Solo eventos reales de ratón (ignorar Stylus/Touch que vienen por apuntes_winink.dll)
                            if (change.type != PointerType.Mouse) continue

                            val x = change.position.x
                            val y = change.position.y

                            when (ev.type) {
                                PointerEventType.Press -> {
                                    if (vm.estaSobreUiFlotante(x, y)) continue
                                    val botones = ev.buttons

                                    // Prioridad 1: manipular Regla / Escuadra / Compás directamente con clic izquierdo
                                    if (botones.isPrimaryPressed && !vm.gestorEntrada.espacioPanPulsado &&
                                        !vm.gestorEntrada.tuvoContactoWinInkReciente() &&
                                        vm.alIniciarInteraccionInstrumento(x, y)
                                    ) {
                                        mouseArrastrandoInstrumento = true
                                        mouseArrastrandoImagen = false
                                        mouseArrastrandoPan = false
                                        mouseArrastrandoPanUi = false
                                        mouseArrastrandoTrazo = false
                                        change.consume()
                                        continue
                                    }

                                    // Prioridad 2: manipular imagen seleccionada (mover o redimensionar por manijas)
                                    if (botones.isPrimaryPressed && !vm.gestorEntrada.espacioPanPulsado &&
                                        !vm.gestorEntrada.tuvoContactoWinInkReciente()
                                    ) {
                                        if (vm.imagenSeleccionada != null && vm.alIniciarInteraccionImagen(x, y)) {
                                            mouseArrastrandoImagen = true
                                            mouseArrastrandoPan = false
                                            mouseArrastrandoPanUi = false
                                            mouseArrastrandoTrazo = false
                                            change.consume()
                                            continue
                                        }
                                        if (vm.gestorEntrada.herramientaManoActiva && vm.intentarSeleccionarImagenEn(x, y)) {
                                            if (vm.alIniciarInteraccionImagen(x, y)) {
                                                mouseArrastrandoImagen = true
                                                mouseArrastrandoPan = false
                                                mouseArrastrandoPanUi = false
                                                mouseArrastrandoTrazo = false
                                                change.consume()
                                                continue
                                            }
                                        }
                                    }

                                    val quierePan = botones.isTertiaryPressed ||
                                        botones.isSecondaryPressed ||
                                        vm.gestorEntrada.espacioPanPulsado ||
                                        vm.gestorEntrada.herramientaManoActiva

                                    if (quierePan) {
                                        // Permitir paneo físico con botón central/derecho incluso si el lápiz hizo hover reciente
                                        if (!botones.isTertiaryPressed && vm.gestorEntrada.tuvoContactoWinInkReciente()) continue
                                        vm.alTocarPapelConDedo()
                                        mouseArrastrandoPan = true
                                        mouseArrastrandoPanUi = true
                                        mouseArrastrandoTrazo = false
                                        prevMouseX = x
                                        prevMouseY = y
                                        change.consume()
                                    } else if (botones.isPrimaryPressed) {
                                        if (vm.gestorEntrada.tuvoContactoWinInkReciente()) continue
                                        if (vm.gestorEntrada.iniciarMouseCompose(x, y, vm.ahoraMonotonicoMs())) {
                                            mouseArrastrandoTrazo = true
                                            mouseArrastrandoPan = false
                                            mouseArrastrandoPanUi = false
                                            change.consume()
                                        }
                                    }
                                }

                                PointerEventType.Move -> {
                                    if (mouseArrastrandoInstrumento) {
                                        vm.alMoverInteraccionInstrumento(x, y)
                                        change.consume()
                                    } else if (mouseArrastrandoImagen) {
                                        vm.alMoverInteraccionImagen(x, y)
                                        change.consume()
                                    } else if (mouseArrastrandoPan) {
                                        vm.alPanear(x - prevMouseX, y - prevMouseY)
                                        prevMouseX = x
                                        prevMouseY = y
                                        change.consume()
                                    } else if (mouseArrastrandoTrazo) {
                                        vm.gestorEntrada.moverMouseCompose(x, y, vm.ahoraMonotonicoMs())
                                        change.consume()
                                    } else if (!vm.modoTablet2en1 && !vm.gestorEntrada.tuvoEntradaWinInkReciente()) {
                                        vm.alActualizarHover(true, x, y, borradorRapido = false)
                                    }
                                }

                                PointerEventType.Release -> {
                                    if (mouseArrastrandoInstrumento) {
                                        mouseArrastrandoInstrumento = false
                                        vm.alFinalizarInteraccionInstrumento()
                                        change.consume()
                                    }
                                    if (mouseArrastrandoImagen) {
                                        mouseArrastrandoImagen = false
                                        vm.alFinalizarInteraccionImagen()
                                        change.consume()
                                    }
                                    if (mouseArrastrandoPan) {
                                        mouseArrastrandoPan = false
                                        mouseArrastrandoPanUi = false
                                        change.consume()
                                    }
                                    if (mouseArrastrandoTrazo) {
                                        mouseArrastrandoTrazo = false
                                        vm.gestorEntrada.finalizarMouseCompose()
                                        change.consume()
                                    }
                                }

                                PointerEventType.Exit -> {
                                    if (!mouseArrastrandoTrazo && !mouseArrastrandoPan && !mouseArrastrandoImagen &&
                                        !mouseArrastrandoInstrumento && !vm.gestorEntrada.tuvoEntradaWinInkReciente()
                                    ) {
                                        vm.alActualizarHover(false, x, y, borradorRapido = false)
                                    }
                                }
                            }
                        }
                    }
                },
        )

        // Cápsula flotante sobre imagen seleccionada (Eliminar / Listo)
        BarraImagenSeleccionadaDesktop(
            vm = vm,
            imagenSel = ui.imagenSeleccionada,
            versionRenderState = versionRenderState,
            hazeState = hazeState,
        )

        // Barras de desplazamiento interactivas (vertical + horizontal al hacer zoom > ancho de ventana)
        BarrasDesplazamientoDesktop(
            vm = vm,
            versionRenderState = versionRenderState,
            modoNoche = esOscuro,
        )

        // Halo circular 48dp de «Punta quieta»
        HaloPuntaQuietaDesktop(halo = ui.haloPuntaQuieta)

        // Islas superiores izquierda y derecha + popovers Documentos / Capas
        IslasSuperioresDesktop(
            ui = ui,
            hazeState = hazeState,
            estadoModo = estadoModo,
            esOscuro = esOscuro,
            onRegistrarZonaUi = vm::registrarZonaUi,
            onAlternarPopover = vm::alternarPopover,
            onSeleccionarPestana = vm::seleccionarPestana,
            onAlternarUltimaPestana = vm::alternarUltimaPestana,
            onCerrarPestana = vm::cerrarPestana,
            onRenombrarActivo = vm::renombrarCuadernoActual,
            onVolverBiblioteca = onVolverBiblioteca,
            onNuevoCuaderno = { vm.crearNuevoCuaderno() },
            onAbrirXopp = onAbrirDialogoXopp,
            onImportarPdf = onImportarPdfDialogo,
            onGuardarXopp = { onGuardarDialogoXopp(false) },
            onGuardarComoXopp = { onGuardarDialogoXopp(true) },
            onExportarPdf = onExportarPdfDialogo,
            onDeshacer = vm::alDeshacer,
            onRehacer = vm::alRehacer,
            onSeleccionarCapa = vm::seleccionarCapa,
            onAgregarCapa = vm::agregarCapa,
            onAlternarVisibilidadCapa = vm::alternarVisibilidadCapa,
            onCambiarModo = onCambiarModo,
            onAlternarTema = onAlternarTema,
        )

        // Barra flotante / fija Apple Glass + popovers de herramientas
        BarraFlotanteDesktop(
            ui = ui,
            hazeState = hazeState,
            viewportAnchoPx = vm.viewportAnchoPx,
            viewportAltoPx = vm.viewportAltoPx,
            onRegistrarZonaUi = vm::registrarZonaUi,
            onSeleccionarHerramienta = vm::seleccionarHerramienta,
            onAlternarPopover = vm::alternarPopover,
            onElegirColorRapido = vm::elegirColorRapido,
            onAlternarFijarBarra = vm::alternarFijarBarra,
            onMostrarBarra = vm::mostrarBarraFlotante,
            onCambiarGrosorBoligrafo = vm::cambiarGrosorBoligrafo,
            onCambiarEstiloLinea = vm::cambiarEstiloLinea,
            onCambiarUsarPresion = vm::cambiarUsarPresion,
            onCambiarGrosorResaltador = vm::cambiarGrosorResaltador,
            onCambiarColorResaltador = vm::cambiarColorResaltador,
            onCambiarModoBorrador = vm::cambiarModoBorrador,
            onCambiarGrosorBorrador = vm::cambiarGrosorBorrador,
            onSeleccionarInstrumento = vm::seleccionarInstrumento,
            onAlternarImanCuadricula = vm::alternarImanCuadricula,
            onAlternarImanAngulos = vm::alternarImanAngulos,
            onAgregarPagina = { alFinal, antes -> vm.agregarPagina(alFinal = alFinal, antes = antes) },
            onDuplicarPagina = vm::duplicarPaginaActual,
            onEliminarPagina = vm::eliminarPaginaActual,
            onCambiarPlantilla = vm::cambiarPlantillaPaginaActual,
            onCambiarColorPapel = vm::cambiarColorPapelActual,
            onCambiarTamanoPagina = vm::cambiarTamanoPaginaActual,
            onCambiarAutoAnadir = vm::cambiarAutoAnadirPagina,
            onIrAPaginaAnterior = vm::irAPaginaAnterior,
            onIrAPaginaSiguiente = vm::irAPaginaSiguiente,
            onCambiarUmbralPuntaQuieta = vm::cambiarUmbralPuntaQuietaMs,
            onInsertarImagenArchivo = onInsertarImagenDialogo,
            onPegarImagenPortapapeles = { vm.pegarImagenDesdePortapapeles() },
            onAbrirXopp = onAbrirDialogoXopp,
            onImportarPdf = onImportarPdfDialogo,
            onGuardarXopp = { onGuardarDialogoXopp(false) },
            onExportarPdf = onExportarPdfDialogo,
            onAbrirDiagnostico = onAbrirDiagnostico,
        )

        // Contador de página + controles rápidos de zoom (- / % / +) + estado
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 20.dp, start = 18.dp)
                .height(34.dp)
                .onGloballyPositioned { vm.registrarZonaUi("contador_pagina", it.boundsInWindow()) }
                .appleGlass(hazeState = hazeState, shape = CircleShape, elevacion = 8.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { vm.alternarPopover(PopoverEditorDesktop.PAGINAS) }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                TextoCalmo(
                    texto = "${ui.paginaActual + 1} / ${ui.totalPaginas}",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium),
                )
            }
            Box(Modifier.width(1.dp).height(12.dp).background(c.border))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { vm.ajustarZoomRelativo(1f / 1.18f) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                TextoCalmo("−", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.SemiBold))
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { vm.encajarAnchoActual() }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                TextoCalmo("${ui.zoomPorcentaje}%", TipografiaPapelCalmo.subtitulo11(c.muted))
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { vm.ajustarZoomRelativo(1.18f) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                TextoCalmo("+", TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.SemiBold))
            }
            if (!ui.mensajeEstado.isNullOrBlank()) {
                Box(Modifier.width(1.dp).height(12.dp).background(c.border))
                TextoCalmo(
                    texto = ui.mensajeEstado!!,
                    estilo = TipografiaPapelCalmo.badge10(c.muted),
                    maxLines = 1,
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        }
    }
}

/**
 * Barras de desplazamiento interactivas estilo «Papel Calmo» (vertical derecha + horizontal inferior
 * cuando la hoja supera el ancho de la ventana): arrastrables, clicables en pista y protegidas
 * frente a trazos accidentales registrando su zona UI.
 */
@Composable
private fun BarrasDesplazamientoDesktop(
    vm: EditorDesktopViewModel,
    versionRenderState: State<Long>,
    modoNoche: Boolean,
) {
    // Observar cambios de cámara/zoom/viewport solo en este subárbol liviano
    val tick = versionRenderState.value
    if (tick < 0L) return

    val c = LocalPapelCalmo.current
    val pestana = vm.pestanaActiva
    val camara = pestana.camara
    val layout = pestana.layout
    val vpW = vm.viewportAnchoPx
    val vpH = vm.viewportAltoPx

    val mostrarV = camara.necesitaScrollVertical(layout, vpH)
    val mostrarH = camara.necesitaScrollHorizontal(layout, vpW)

    Box(modifier = Modifier.fillMaxSize()) {
        if (mostrarV) {
            var hoverV by remember { mutableStateOf(false) }
            var dragV by remember { mutableStateOf(false) }

            DisposableEffect(Unit) {
                onDispose { vm.registrarZonaUi("scroll_v", null) }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(top = 72.dp, bottom = 22.dp, end = 3.dp)
                    .width(14.dp)
                    .fillMaxHeight()
                    .onGloballyPositioned { vm.registrarZonaUi("scroll_v", it.boundsInWindow()) }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .pointerInput(vm) {
                        var grabOffsetPx = 0f
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull() ?: continue
                                val trackH = size.height.toFloat().coerceAtLeast(1f)
                                val frac = vm.pestanaActiva.camara.fraccionVisibleVertical(vm.pestanaActiva.layout, vm.viewportAltoPx)
                                val thumbH = (trackH * frac).coerceIn(32f, trackH)
                                val recorrido = (trackH - thumbH).coerceAtLeast(1f)

                                when (ev.type) {
                                    PointerEventType.Enter -> hoverV = true
                                    PointerEventType.Exit -> {
                                        hoverV = false
                                        if (!dragV) vm.alActualizarHover(false, 0f, 0f, false)
                                    }
                                    PointerEventType.Press -> {
                                        val progActual = vm.pestanaActiva.camara.progresoScrollVertical(vm.pestanaActiva.layout, vm.viewportAltoPx)
                                        val thumbTop = progActual * recorrido
                                        val y = ch.position.y
                                        if (y in thumbTop..(thumbTop + thumbH)) {
                                            grabOffsetPx = y - thumbTop
                                        } else {
                                            grabOffsetPx = thumbH * 0.5f
                                            vm.irAProgresoScrollVertical(((y - grabOffsetPx) / recorrido).coerceIn(0f, 1f))
                                        }
                                        dragV = true
                                        ch.consume()
                                    }
                                    PointerEventType.Move -> {
                                        if (dragV) {
                                            vm.irAProgresoScrollVertical(((ch.position.y - grabOffsetPx) / recorrido).coerceIn(0f, 1f))
                                            ch.consume()
                                        }
                                    }
                                    PointerEventType.Release -> {
                                        if (dragV) {
                                            dragV = false
                                            ch.consume()
                                        }
                                    }
                                }
                            }
                        }
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val v = versionRenderState.value
                    if (v < 0L) return@Canvas
                    val p = vm.pestanaActiva
                    val frac = p.camara.fraccionVisibleVertical(p.layout, vm.viewportAltoPx)
                    val prog = p.camara.progresoScrollVertical(p.layout, vm.viewportAltoPx)
                    val thumbH = (size.height * frac).coerceIn(32f, size.height)
                    val thumbTop = prog * (size.height - thumbH).coerceAtLeast(0f)
                    val grosor = (if (hoverV || dragV) 7.5.dp else 5.dp).toPx()
                    val left = size.width - grosor - 1.dp.toPx()
                    val alpha = when {
                        dragV -> 0.55f
                        hoverV -> 0.42f
                        else -> if (modoNoche) 0.28f else 0.22f
                    }
                    if (hoverV || dragV) {
                        drawRoundRect(
                            color = c.ink.copy(alpha = 0.06f),
                            topLeft = Offset(left, 0f),
                            size = Size(grosor, size.height),
                            cornerRadius = CornerRadius(grosor * 0.5f, grosor * 0.5f),
                        )
                    }
                    drawRoundRect(
                        color = c.ink.copy(alpha = alpha),
                        topLeft = Offset(left, thumbTop),
                        size = Size(grosor, thumbH),
                        cornerRadius = CornerRadius(grosor * 0.5f, grosor * 0.5f),
                    )
                }
            }
        }

        if (mostrarH) {
            var hoverH by remember { mutableStateOf(false) }
            var dragH by remember { mutableStateOf(false) }

            DisposableEffect(Unit) {
                onDispose { vm.registrarZonaUi("scroll_h", null) }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 24.dp, end = 24.dp, bottom = 3.dp)
                    .height(14.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { vm.registrarZonaUi("scroll_h", it.boundsInWindow()) }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .pointerInput(vm) {
                        var grabOffsetPx = 0f
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull() ?: continue
                                val trackW = size.width.toFloat().coerceAtLeast(1f)
                                val frac = vm.pestanaActiva.camara.fraccionVisibleHorizontal(vm.pestanaActiva.layout, vm.viewportAnchoPx)
                                val thumbW = (trackW * frac).coerceIn(44f, trackW)
                                val recorrido = (trackW - thumbW).coerceAtLeast(1f)

                                when (ev.type) {
                                    PointerEventType.Enter -> hoverH = true
                                    PointerEventType.Exit -> {
                                        hoverH = false
                                        if (!dragH) vm.alActualizarHover(false, 0f, 0f, false)
                                    }
                                    PointerEventType.Press -> {
                                        val progActual = vm.pestanaActiva.camara.progresoScrollHorizontal(vm.pestanaActiva.layout, vm.viewportAnchoPx)
                                        val thumbLeft = progActual * recorrido
                                        val x = ch.position.x
                                        if (x in thumbLeft..(thumbLeft + thumbW)) {
                                            grabOffsetPx = x - thumbLeft
                                        } else {
                                            grabOffsetPx = thumbW * 0.5f
                                            vm.irAProgresoScrollHorizontal(((x - grabOffsetPx) / recorrido).coerceIn(0f, 1f))
                                        }
                                        dragH = true
                                        ch.consume()
                                    }
                                    PointerEventType.Move -> {
                                        if (dragH) {
                                            vm.irAProgresoScrollHorizontal(((ch.position.x - grabOffsetPx) / recorrido).coerceIn(0f, 1f))
                                            ch.consume()
                                        }
                                    }
                                    PointerEventType.Release -> {
                                        if (dragH) {
                                            dragH = false
                                            ch.consume()
                                        }
                                    }
                                }
                            }
                        }
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val v = versionRenderState.value
                    if (v < 0L) return@Canvas
                    val p = vm.pestanaActiva
                    val frac = p.camara.fraccionVisibleHorizontal(p.layout, vm.viewportAnchoPx)
                    val prog = p.camara.progresoScrollHorizontal(p.layout, vm.viewportAnchoPx)
                    val thumbW = (size.width * frac).coerceIn(44f, size.width)
                    val thumbLeft = prog * (size.width - thumbW).coerceAtLeast(0f)
                    val grosor = (if (hoverH || dragH) 7.5.dp else 5.dp).toPx()
                    val top = size.height - grosor - 1.dp.toPx()
                    val alpha = when {
                        dragH -> 0.55f
                        hoverH -> 0.42f
                        else -> if (modoNoche) 0.30f else 0.24f
                    }
                    if (hoverH || dragH) {
                        drawRoundRect(
                            color = c.ink.copy(alpha = 0.06f),
                            topLeft = Offset(0f, top),
                            size = Size(size.width, grosor),
                            cornerRadius = CornerRadius(grosor * 0.5f, grosor * 0.5f),
                        )
                    }
                    drawRoundRect(
                        color = c.ink.copy(alpha = alpha),
                        topLeft = Offset(thumbLeft, top),
                        size = Size(thumbW, grosor),
                        cornerRadius = CornerRadius(grosor * 0.5f, grosor * 0.5f),
                    )
                }
            }
        }
    }
}

/**
 * Cápsula Apple Glass compacta encima de la imagen seleccionada para eliminarla o confirmar su posición.
 */
@Composable
private fun BarraImagenSeleccionadaDesktop(
    vm: EditorDesktopViewModel,
    imagenSel: EstadoImagenSeleccionada?,
    versionRenderState: State<Long>,
    hazeState: HazeState,
) {
    if (imagenSel == null) return
    val tick = versionRenderState.value
    if (tick < 0L) return

    val c = LocalPapelCalmo.current
    val density = LocalDensity.current
    val p = vm.pestanaActiva
    val marco = p.layout.marcos.getOrNull(imagenSel.paginaIndice) ?: return
    val (sxL, syT) = p.camara.docPtAPantalla(marco.leftPt + imagenSel.leftPt, marco.topPt + imagenSel.topPt)
    val (sxR, _) = p.camara.docPtAPantalla(marco.leftPt + imagenSel.rightPt, marco.topPt + imagenSel.bottomPt)

    val anchoPillPx = with(density) { 164.dp.toPx() }
    val altoPillPx = with(density) { 36.dp.toPx() }
    val margenPx = with(density) { 16.dp.toPx() }
    val minTopPx = with(density) { 70.dp.toPx() }

    val x = (((sxL + sxR) * 0.5f) - anchoPillPx * 0.5f)
        .coerceIn(margenPx, (vm.viewportAnchoPx - anchoPillPx - margenPx).coerceAtLeast(margenPx))
    val y = (syT - altoPillPx - with(density) { 12.dp.toPx() })
        .coerceIn(minTopPx, (vm.viewportAltoPx - altoPillPx - with(density) { 70.dp.toPx() }).coerceAtLeast(minTopPx))

    DisposableEffect(Unit) {
        onDispose { vm.registrarZonaUi("barra_imagen", null) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .height(36.dp)
                .onGloballyPositioned { vm.registrarZonaUi("barra_imagen", it.boundsInWindow()) }
                .appleGlass(hazeState = hazeState, shape = CircleShape, elevacion = 10.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.peligroSuave)
                    .clickable { vm.eliminarImagenSeleccionada() }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                TextoCalmo("Eliminar", TipografiaPapelCalmo.badge10(c.peligro, FontWeight.SemiBold))
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.accentSoft)
                    .clickable { vm.deseleccionarImagen() }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                TextoCalmo("Listo", TipografiaPapelCalmo.badge10(c.accent, FontWeight.SemiBold))
            }
        }
    }
}
