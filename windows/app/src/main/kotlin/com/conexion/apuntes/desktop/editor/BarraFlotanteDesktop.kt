package com.conexion.apuntes.desktop.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.desktop.lienzo.InstrumentoGeometrico
import com.conexion.apuntes.desktop.lienzo.PlantillaFondoPreset
import com.conexion.apuntes.desktop.lienzo.RenderizadorFondoSkia
import com.conexion.apuntes.desktop.tema.IconoCalmo
import com.conexion.apuntes.desktop.tema.IconosPapelCalmo
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.desktop.tema.TextoCalmo
import com.conexion.apuntes.desktop.tema.TipografiaPapelCalmo
import com.conexion.apuntes.desktop.tema.appleGlass
import com.conexion.apuntes.desktop.tema.applePressScale
import com.conexion.apuntes.desktop.tema.bloomIn
import com.conexion.apuntes.desktop.tema.bloomOut
import com.conexion.apuntes.desktop.tema.menuIn
import com.conexion.apuntes.desktop.tema.menuOut
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.motor.ModoForma
import com.conexion.apuntes.motor.ModoSeleccion
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt

/**
 * Barra de herramientas «Apple Glass» 1:1 (`diseno/ESPECIFICACION_DISENO.md` §2.4):
 * - En **Modo Escritorio:** fija arriba (`top = 72dp`) por defecto.
 * - En **Modo Tablet 2-en-1:** flotante en la punta (invocada por «Punta quieta») o colapsada
 *   a la micro-píldora inferior (`bottom = 16dp, height = 42dp`, SIN TEXTO), y fijable con `📌`.
 * - Popovers «Apple Glass» (`26dp` blur, `radius = 20dp`): Bolígrafo, Resaltador, Borrador (3 modos),
 *   Páginas (plantillas, color de papel, tamaño y auto-añadir) e Insertar (imagen, `Ctrl+V`, `.xopp`, diagnóstico).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BarraFlotanteDesktop(
    ui: EstadoEditorDesktopUi,
    hazeState: HazeState,
    modoTablet2en1: Boolean,
    viewportAnchoPx: Float,
    viewportAltoPx: Float,
    onRegistrarZonaUi: (String, Rect?) -> Unit,
    onSeleccionarHerramienta: (HerramientaEditorDesktop) -> Unit,
    onAlternarPopover: (PopoverEditorDesktop) -> Unit,
    onElegirColorRapido: (Int) -> Unit,
    onAlternarFijarBarra: () -> Unit,
    onMostrarBarra: () -> Unit,
    onCambiarGrosorBoligrafo: (Float) -> Unit,
    onCambiarEstiloLinea: (EstiloLinea) -> Unit,
    onCambiarUsarPresion: (Boolean) -> Unit,
    onCambiarGrosorResaltador: (Float) -> Unit,
    onCambiarColorResaltador: (Int) -> Unit,
    onCambiarModoBorrador: (ModoBorradorDesktop) -> Unit,
    onCambiarGrosorBorrador: (Float) -> Unit,
    onSeleccionarModoSeleccion: (ModoSeleccion) -> Unit,
    onAlternarSeleccionMulticapa: () -> Unit,
    onPegarVectorial: () -> Unit,
    onSeleccionarInstrumento: (InstrumentoGeometrico) -> Unit,
    onAlternarImanCuadricula: () -> Unit,
    onAlternarImanAngulos: () -> Unit,
    onSeleccionarModoForma: (ModoForma) -> Unit,
    onAlternarRellenoForma: () -> Unit,
    onAgregarPagina: (alFinal: Boolean, antes: Boolean) -> Unit,
    onDuplicarPagina: () -> Unit,
    onEliminarPagina: () -> Unit,
    onCambiarPlantilla: (PlantillaFondoPreset) -> Unit,
    onCambiarColorPapel: (Int) -> Unit,
    onCambiarTamanoPagina: (TamanoHojaPreset, OrientacionPagina) -> Unit,
    onCambiarAutoAnadir: (Boolean) -> Unit,
    onIrAPaginaAnterior: () -> Unit,
    onIrAPaginaSiguiente: () -> Unit,
    onCambiarUmbralPuntaQuieta: (Long) -> Unit,
    onInsertarImagenArchivo: () -> Unit,
    onPegarImagenPortapapeles: () -> Unit,
    onInsertarCuadroTexto: () -> Unit,
    onActivarPunteroLaser: () -> Unit,
    onAbrirXopp: () -> Unit,
    onImportarPdf: () -> Unit,
    onGuardarXopp: () -> Unit,
    onExportarPdf: () -> Unit,
    onAbrirDiagnostico: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val density = LocalDensity.current

    Box(modifier = modifier.fillMaxSize()) {
        // Estado A — Micro-píldora colapsada (solo cuando la barra flotante está oculta en 2-en-1; SIN TEXTO)
        if (!ui.barraVisible && !ui.barraFijada) {
            DisposableEffect(Unit) {
                onDispose { onRegistrarZonaUi("micro_pildora", null) }
            }
            val iconoActual = when (ui.herramienta) {
                HerramientaEditorDesktop.NINGUNA -> IconosPapelCalmo.Hand
                HerramientaEditorDesktop.BOLIGRAFO -> IconosPapelCalmo.Pen
                HerramientaEditorDesktop.RESALTADOR -> IconosPapelCalmo.Highlighter
                HerramientaEditorDesktop.BORRADOR -> IconosPapelCalmo.Eraser
                HerramientaEditorDesktop.SELECCION -> IconosPapelCalmo.Lasso
                HerramientaEditorDesktop.FORMAS -> IconosPapelCalmo.Shapes
                HerramientaEditorDesktop.ESPACIO_VERTICAL -> IconosPapelCalmo.VSpace
                HerramientaEditorDesktop.TEXTO -> IconosPapelCalmo.TypeText
                HerramientaEditorDesktop.LASER -> IconosPapelCalmo.LaserPointer
                HerramientaEditorDesktop.MANO -> IconosPapelCalmo.Hand
            }
            val colorActual = when (ui.herramienta) {
                HerramientaEditorDesktop.NINGUNA -> c.muted
                HerramientaEditorDesktop.RESALTADOR -> Color(ui.colorResaltadorArgb).copy(alpha = 0.9f)
                HerramientaEditorDesktop.BORRADOR -> c.peligro
                HerramientaEditorDesktop.LASER -> Color(0xFFFF3B30)
                HerramientaEditorDesktop.MANO, HerramientaEditorDesktop.SELECCION, HerramientaEditorDesktop.ESPACIO_VERTICAL -> c.accent
                else -> if (c.esOscuro && (ui.colorBoligrafoArgb and 0x00FFFFFF) == 0x1D1F24) c.ink else Color(ui.colorBoligrafoArgb)
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 20.dp)
                    .height(42.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("micro_pildora", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = CircleShape)
                    .clickable(onClick = onMostrarBarra)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconoCalmo(icono = iconoActual, tint = c.ink, tamano = 18.dp)
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(colorActual)
                        .border(0.5.dp, c.border, CircleShape),
                )
                if (ui.instrumentoActivo != InstrumentoGeometrico.NINGUNO) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(16.dp)
                            .background(c.border),
                    )
                    IconoCalmo(icono = IconosPapelCalmo.Ruler, tint = c.accent, tamano = 18.dp)
                }
            }
        }

        // Estado C — Cápsula Completa (`54dp` de altura, 8 herramientas 1:1 Papel Calmo + Mano en Escritorio)
        val barraEnPunta = !ui.barraFijada && ui.barraPosicionXPx != null && ui.barraPosicionYPx != null
        val anchoBarraPx = with(density) { (if (modoTablet2en1) 556.dp else 598.dp).toPx() }
        val altoBarraPx = with(density) { 54.dp.toPx() }
        val margenPx = with(density) { 18.dp.toPx() }
        val barraEnPuntaX = if (barraEnPunta) {
            (ui.barraPosicionXPx!! - anchoBarraPx * 0.5f)
                .coerceIn(margenPx, (viewportAnchoPx - anchoBarraPx - margenPx).coerceAtLeast(margenPx))
        } else 0f
        val barraEnPuntaY = if (barraEnPunta) {
            (ui.barraPosicionYPx!! - altoBarraPx - with(density) { 26.dp.toPx() })
                .coerceIn(with(density) { 74.dp.toPx() }, (viewportAltoPx - altoBarraPx - with(density) { 24.dp.toPx() }).coerceAtLeast(74f))
        } else 0f

        val modPosicionBarra = if (ui.barraFijada) {
            Modifier.align(Alignment.TopCenter).padding(top = 72.dp)
        } else if (barraEnPunta) {
            Modifier.align(Alignment.TopStart).offset { IntOffset(barraEnPuntaX.roundToInt(), barraEnPuntaY.roundToInt()) }
        } else {
            Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp)
        }

        AnimatedVisibility(
            visible = ui.barraVisible || ui.barraFijada,
            enter = bloomIn(),
            exit = bloomOut(),
            modifier = modPosicionBarra,
        ) {
            DisposableEffect(Unit) {
                onDispose { onRegistrarZonaUi("barra_herramientas", null) }
            }
            Row(
                modifier = Modifier
                    .height(54.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("barra_herramientas", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = CircleShape)
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                BotonHerramienta(
                    icono = IconosPapelCalmo.Pen,
                    activa = ui.herramienta == HerramientaEditorDesktop.BOLIGRAFO,
                    onClick = { onSeleccionarHerramienta(HerramientaEditorDesktop.BOLIGRAFO) },
                )
                BotonHerramienta(
                    icono = IconosPapelCalmo.Highlighter,
                    activa = ui.herramienta == HerramientaEditorDesktop.RESALTADOR,
                    onClick = { onSeleccionarHerramienta(HerramientaEditorDesktop.RESALTADOR) },
                )
                BotonHerramienta(
                    icono = IconosPapelCalmo.Eraser,
                    activa = ui.herramienta == HerramientaEditorDesktop.BORRADOR,
                    onClick = { onSeleccionarHerramienta(HerramientaEditorDesktop.BORRADOR) },
                )
                BotonHerramienta(
                    icono = IconosPapelCalmo.Lasso,
                    activa = ui.herramienta == HerramientaEditorDesktop.SELECCION || ui.popoverAbierto == PopoverEditorDesktop.SELECCION,
                    onClick = { onSeleccionarHerramienta(HerramientaEditorDesktop.SELECCION) },
                )
                BotonHerramienta(
                    icono = IconosPapelCalmo.Ruler,
                    activa = ui.instrumentoActivo != InstrumentoGeometrico.NINGUNO || ui.popoverAbierto == PopoverEditorDesktop.REGLAS,
                    onClick = { onAlternarPopover(PopoverEditorDesktop.REGLAS) },
                )
                BotonHerramienta(
                    icono = IconosPapelCalmo.Shapes,
                    activa = ui.herramienta == HerramientaEditorDesktop.FORMAS || ui.popoverAbierto == PopoverEditorDesktop.FORMAS,
                    onClick = { onSeleccionarHerramienta(HerramientaEditorDesktop.FORMAS) },
                )
                BotonHerramienta(
                    icono = IconosPapelCalmo.VSpace,
                    activa = ui.herramienta == HerramientaEditorDesktop.ESPACIO_VERTICAL,
                    onClick = { onSeleccionarHerramienta(HerramientaEditorDesktop.ESPACIO_VERTICAL) },
                )
                BotonHerramienta(
                    icono = IconosPapelCalmo.Plus,
                    activa = ui.popoverAbierto == PopoverEditorDesktop.INSERTAR ||
                        ui.herramienta == HerramientaEditorDesktop.TEXTO ||
                        ui.herramienta == HerramientaEditorDesktop.LASER,
                    onClick = { onAlternarPopover(PopoverEditorDesktop.INSERTAR) },
                )
                if (!modoTablet2en1) {
                    BotonHerramienta(
                        icono = IconosPapelCalmo.Hand,
                        activa = ui.herramienta == HerramientaEditorDesktop.MANO,
                        onClick = { onSeleccionarHerramienta(HerramientaEditorDesktop.MANO) },
                    )
                }

                DivisorIsla(altura = 22.dp)

                // 4 bolitas de color rápidas (20dp dentro de 28dp con aro accent)
                val coloresQuickArgb = listOf(
                    0xFF1D1F24.toInt(),
                    0xFF007AFF.toInt(),
                    0xFFD9383A.toInt(),
                    0xFF2A8C55.toInt(),
                )
                coloresQuickArgb.forEachIndexed { idx, argbGuardado ->
                    val colorVisual = c.coloresRapidos.getOrElse(idx) { Color(argbGuardado) }
                    val colorActivoRgb = when (ui.herramienta) {
                        HerramientaEditorDesktop.BOLIGRAFO, HerramientaEditorDesktop.FORMAS, HerramientaEditorDesktop.TEXTO -> ui.colorBoligrafoArgb and 0x00FFFFFF
                        HerramientaEditorDesktop.RESALTADOR -> ui.colorResaltadorArgb and 0x00FFFFFF
                        else -> -1
                    }
                    val seleccionado = colorActivoRgb == (argbGuardado and 0x00FFFFFF)
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .then(if (seleccionado) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                            .clickable { onElegirColorRapido(argbGuardado) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(colorVisual)
                                .border(0.5.dp, c.border, CircleShape),
                        )
                    }
                }

                DivisorIsla(altura = 22.dp)

                BotonIslaCircular(
                    icono = IconosPapelCalmo.Pin,
                    tint = if (ui.barraFijada) c.accent else c.muted,
                    fondo = if (ui.barraFijada) c.accentSoft else Color.Transparent,
                    onClick = onAlternarFijarBarra,
                )
            }
        }

        // --- Popovers Apple Glass anclados a la barra (fija, inferior o invocada en punta) ---
        fun modPopoverAnclado(anchoPopDp: Float, altoEstDp: Float): Modifier {
            if (!barraEnPunta) {
                return if (ui.barraFijada) {
                    Modifier.align(Alignment.TopCenter).padding(top = 134.dp)
                } else {
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 86.dp)
                }
            }
            val popW = with(density) { anchoPopDp.dp.toPx() }
            val popH = with(density) { altoEstDp.dp.toPx() }
            val gap = with(density) { 8.dp.toPx() }
            val px = (barraEnPuntaX + anchoBarraPx * 0.5f - popW * 0.5f)
                .coerceIn(margenPx, (viewportAnchoPx - popW - margenPx).coerceAtLeast(margenPx))
            val debajoY = barraEnPuntaY + altoBarraPx + gap
            val arribaY = barraEnPuntaY - popH - gap
            val py = if (debajoY + popH <= viewportAltoPx - margenPx || arribaY < with(density) { 70.dp.toPx() }) {
                debajoY.coerceAtMost((viewportAltoPx - popH - margenPx).coerceAtLeast(70f))
            } else {
                arribaY
            }
            return Modifier.align(Alignment.TopStart).offset { IntOffset(px.roundToInt(), py.roundToInt()) }
        }

        // Popover Bolígrafo (312dp)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.BOLIGRAFO,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(312f, 238f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(312.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextoCalmo("BOLÍGRAFO", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                // 5 grosores exactos Xournal++ 1.3.8
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ConstantesXopp.GROSORES_BOLIGRAFO_PT.forEach { pt ->
                        val activo = kotlin.math.abs(ui.grosorBoligrafoPt - pt) < 0.05f
                        Box(
                            modifier = Modifier
                                .size(44.dp, 36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (activo) c.accentSoft else c.rowHover)
                                .border(if (activo) 1.dp else 0.5.dp, if (activo) c.accent else c.border, RoundedCornerShape(10.dp))
                                .clickable { onCambiarGrosorBoligrafo(pt) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size((3.5f + pt * 2.2f).coerceAtMost(16f).dp)
                                    .clip(CircleShape)
                                    .background(if (activo) c.accent else c.ink),
                            )
                        }
                    }
                }
                // 4 estilos de línea
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        EstiloLinea.PLAIN to "Sólida",
                        EstiloLinea.DASH to "Guion",
                        EstiloLinea.DASHDOT to "G-Pto",
                        EstiloLinea.DOT to "Puntos",
                    ).forEach { (est, label) ->
                        ChipSeleccion(label, ui.estiloLineaBoligrafo == est, Modifier.weight(1f)) {
                            onCambiarEstiloLinea(est)
                        }
                    }
                }
                // Paleta 11 colores Xournal++
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EditorDesktopViewModel.PALETA_BOLIGRAFO_11.forEach { argb ->
                        val sel = ui.colorBoligrafoArgb == argb
                        val swatchColor = if (c.esOscuro && (argb and 0x00FFFFFF) == 0x1D1F24) c.ink else Color(argb)
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .then(if (sel) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                                .clickable { onElegirColorRapido(argb) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(0.5.dp, c.border, CircleShape),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("Sensibilidad a presión", TipografiaPapelCalmo.subtitulo11(c.ink))
                    ChipSeleccion(
                        texto = if (ui.usarPresionBoligrafo) "Activa" else "Fija",
                        activo = ui.usarPresionBoligrafo,
                    ) { onCambiarUsarPresion(!ui.usarPresionBoligrafo) }
                }
            }
        }

        // Popover Resaltador (312dp)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.RESALTADOR,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(312f, 146f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(312.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextoCalmo("RESALTADOR", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConstantesXopp.GROSORES_RESALTADOR_PT.forEach { pt ->
                        val activo = kotlin.math.abs(ui.grosorResaltadorPt - pt) < 0.2f
                        ChipSeleccion("${pt.toInt()}pt", activo, Modifier.weight(1f)) {
                            onCambiarGrosorResaltador(pt)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    EditorDesktopViewModel.PALETA_RESALTADOR_6.forEach { argb ->
                        val sel = ui.colorResaltadorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .then(if (sel) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                                .clickable { onCambiarColorResaltador(argb) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb).copy(alpha = 0.85f))
                                    .border(0.5.dp, c.border, CircleShape),
                            )
                        }
                    }
                }
            }
        }

        // Popover Borrador 3 modos (312dp)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.BORRADOR,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(312f, 138f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(312.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextoCalmo("BORRADOR", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        ModoBorradorDesktop.DELETE_STROKE to "Trazo",
                        ModoBorradorDesktop.STANDARD to "Preciso",
                        ModoBorradorDesktop.WHITEOUT to "Blanco",
                    ).forEach { (modo, label) ->
                        ChipSeleccion(label, ui.modoBorrador == modo, Modifier.weight(1f)) {
                            onCambiarModoBorrador(modo)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConstantesXopp.GROSORES_BORRADOR_PT.forEach { pt ->
                        val activo = kotlin.math.abs(ui.grosorBorradorPt - pt) < 0.2f
                        ChipSeleccion("${pt.toInt()}pt", activo, Modifier.weight(1f)) {
                            onCambiarGrosorBorrador(pt)
                        }
                    }
                }
            }
        }

        // Popover Selección Avanzada (`280dp`, `radius = 20dp`, Apple Glass 1:1)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.SELECCION,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(280f, 162f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(280.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TextoCalmo("SELECCIÓN", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ModoSeleccion.entries.forEach { modo ->
                        ChipSeleccion(modo.etiqueta, ui.modoSeleccion == modo, Modifier.weight(1f)) {
                            onSeleccionarModoSeleccion(modo)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                FilaInterruptorAppleDesktop("Seleccionar en todas las capas", ui.seleccionMulticapa, onAlternarSeleccionMulticapa)
                if (ui.tienePortapapelesVectorial) {
                    FilaAccionPopover("Pegar selección copiada (Ctrl+V)") {
                        onAlternarPopover(PopoverEditorDesktop.SELECCION)
                        onPegarVectorial()
                    }
                }
            }
        }

        // Popover Formas y Ejes (`280dp`, rejilla 2 columnas 1:1 con `maqueta_papel_calmo.html`)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.FORMAS,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(280f, 272f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(280.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextoCalmo("FORMAS Y EJES", TipografiaPapelCalmo.etiquetaSeccion10(c.muted), modifier = Modifier.padding(horizontal = 4.dp))
                val modos = ModoForma.entries
                for (fila in 0 until modos.size step 2) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (col in 0..1) {
                            val modo = modos.getOrNull(fila + col) ?: continue
                            val activo = ui.herramienta == HerramientaEditorDesktop.FORMAS && ui.modoForma == modo
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (activo) c.accentSoft else c.rowHover)
                                    .clickable { onSeleccionarModoForma(modo) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                TextoCalmo(
                                    texto = modo.etiqueta,
                                    estilo = TipografiaPapelCalmo.subtitulo11(
                                        color = if (activo) c.accent else c.ink,
                                        peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilaInterruptorAppleDesktop("Relleno suave", ui.rellenoFormaActivo, onAlternarRellenoForma)
                    FilaInterruptorAppleDesktop("Imán a cuadrícula", ui.imanCuadricula, onAlternarImanCuadricula)
                    FilaInterruptorAppleDesktop("Imán ángulos (15°)", ui.imanAngulos, onAlternarImanAngulos)
                }
            }
        }

        // Popover Reglas directas 1:1 Xournal++ 1.3.8 (`312dp`, `radius = 20dp`, Apple Glass)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.REGLAS,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(312f, 210f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(312.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("Reglas (Xournal++ 1.3.8)", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
                    if (ui.instrumentoActivo != InstrumentoGeometrico.NINGUNO) {
                        TextoCalmo(
                            texto = "Quitar",
                            estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSeleccionarInstrumento(InstrumentoGeometrico.NINGUNO) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                // Rejilla 3 columnas (`radius = 14dp`): Regla · Escuadra · Compás
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val items = listOf(
                        Triple(InstrumentoGeometrico.REGLA, IconosPapelCalmo.Ruler, "Regla"),
                        Triple(InstrumentoGeometrico.ESCUADRA, IconosPapelCalmo.Setsquare, "Escuadra"),
                        Triple(InstrumentoGeometrico.COMPAS, IconosPapelCalmo.Compass, "Compás"),
                    )
                    items.forEach { (inst, icono, label) ->
                        val activo = ui.instrumentoActivo == inst
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (activo) c.accentSoft else c.rowHover)
                                .clickable { onSeleccionarInstrumento(inst) }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconoCalmo(icono = icono, tint = if (activo) c.accent else c.ink, tamano = 17.dp)
                            TextoCalmo(
                                texto = label,
                                estilo = TipografiaPapelCalmo.subtitulo11(
                                    color = if (activo) c.accent else c.ink,
                                    peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                            )
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilaInterruptorAppleDesktop("Imán a cuadrícula", ui.imanCuadricula, onAlternarImanCuadricula)
                    FilaInterruptorAppleDesktop("Imán ángulos (15°)", ui.imanAngulos, onAlternarImanAngulos)
                }
            }
        }

        // Popover Páginas y Plantillas (332dp)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.PAGINAS,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(332f, 326f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(332.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextoCalmo("PÁGINA ${ui.paginaActual + 1} DE ${ui.totalPaginas}", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                    if (ui.totalPaginas > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChipSeleccion("‹ Ant.", false) { onIrAPaginaAnterior() }
                            ChipSeleccion("Sig. ›", false) { onIrAPaginaSiguiente() }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChipSeleccion("+ Después", false, Modifier.weight(1f)) { onAgregarPagina(false, false) }
                    ChipSeleccion("+ Antes", false, Modifier.weight(1f)) { onAgregarPagina(false, true) }
                    ChipSeleccion("Duplicar", false, Modifier.weight(1f)) { onDuplicarPagina() }
                    if (ui.totalPaginas > 1) {
                        ChipSeleccion("Borrar", false, Modifier.weight(0.85f), peligro = true) { onEliminarPagina() }
                    }
                }
                TextoCalmo("PLANTILLA VECTORIAL", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RenderizadorFondoSkia.PLANTILLAS_PRESET.take(8).forEach { preset ->
                        val activa = preset.estilo == ui.plantillaEstiloActual && preset.config == ui.plantillaConfigActual
                        ChipSeleccion(preset.etiqueta, activa) { onCambiarPlantilla(preset) }
                    }
                }
                TextoCalmo("TAMAÑO DE HOJA", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChipSeleccion("A4 V", false, Modifier.weight(1f)) { onCambiarTamanoPagina(TamanoHojaPreset.A4, OrientacionPagina.VERTICAL) }
                    ChipSeleccion("A4 H", false, Modifier.weight(1f)) { onCambiarTamanoPagina(TamanoHojaPreset.A4, OrientacionPagina.HORIZONTAL) }
                    ChipSeleccion("Carta", false, Modifier.weight(1f)) { onCambiarTamanoPagina(TamanoHojaPreset.CARTA, OrientacionPagina.VERTICAL) }
                    ChipSeleccion("Legal", false, Modifier.weight(1f)) { onCambiarTamanoPagina(TamanoHojaPreset.LEGAL, OrientacionPagina.VERTICAL) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextoCalmo("Color papel", TipografiaPapelCalmo.badge10(c.muted))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RenderizadorFondoSkia.PALETA_COLORES_PAPEL.forEach { (_, argb) ->
                            val sel = (ui.colorPapelActualArgb and 0x00FFFFFF) == (argb and 0x00FFFFFF)
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(if (sel) 2.dp else 0.8.dp, if (sel) c.accent else c.border, CircleShape)
                                    .clickable { onCambiarColorPapel(argb) },
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextoCalmo("Auto-añadir página al final", TipografiaPapelCalmo.badge10(c.ink))
                    ChipSeleccion(if (ui.autoAnadirPagina) "Activo" else "No", ui.autoAnadirPagina) {
                        onCambiarAutoAnadir(!ui.autoAnadirPagina)
                    }
                }
            }
        }

        // Popover Insertar y Acciones (268dp)
        AnimatedVisibility(
            visible = ui.popoverAbierto == PopoverEditorDesktop.INSERTAR,
            enter = menuIn(),
            exit = menuOut(),
            modifier = modPopoverAnclado(268f, 386f),
        ) {
            DisposableEffect(Unit) { onDispose { onRegistrarZonaUi("pop_herramienta", null) } }
            Column(
                modifier = Modifier
                    .width(268.dp)
                    .onGloballyPositioned { onRegistrarZonaUi("pop_herramienta", it.boundsInWindow()) }
                    .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TextoCalmo("INSERTAR Y HERRAMIENTAS", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                FilaAccionPopover(
                    if (ui.herramienta == HerramientaEditorDesktop.TEXTO) "Cuadro de texto (activo — desactivar)" else "Cuadro de texto (T)",
                ) {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onInsertarCuadroTexto()
                }
                FilaAccionPopover("Insertar imagen (archivo)") {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onInsertarImagenArchivo()
                }
                FilaAccionPopover("Pegar imagen (Ctrl+V)") {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onPegarImagenPortapapeles()
                }
                FilaAccionPopover(
                    if (ui.herramienta == HerramientaEditorDesktop.LASER) "Puntero láser (activo — desactivar)" else "Puntero láser",
                ) {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onActivarPunteroLaser()
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                FilaAccionPopover("Páginas y plantilla…") {
                    onAlternarPopover(PopoverEditorDesktop.PAGINAS)
                }
                FilaAccionPopover("Importar PDF para anotar…") {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onImportarPdf()
                }
                FilaAccionPopover("Abrir .xopp / PDF (Ctrl+O)") {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onAbrirXopp()
                }
                FilaAccionPopover("Guardar .xopp / .pdf (Ctrl+S)") {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onGuardarXopp()
                }
                FilaAccionPopover("Exportar como PDF…") {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onExportarPdf()
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                TextoCalmo("PUNTA QUIETA (MANTENER)", TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(350L to "350 ms", 460L to "460 ms", 700L to "700 ms").forEach { (ms, lbl) ->
                        ChipSeleccion(lbl, ui.umbralPuntaQuietaMs == ms, Modifier.weight(1f)) {
                            onCambiarUmbralPuntaQuieta(ms)
                        }
                    }
                }
                FilaAccionPopover("Diagnóstico Windows Ink") {
                    onAlternarPopover(PopoverEditorDesktop.INSERTAR)
                    onAbrirDiagnostico()
                }
            }
        }
    }
}

@Composable
private fun BotonHerramienta(
    icono: ImageVector,
    activa: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val inter = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(40.dp)
            .applePressScale(inter)
            .clip(CircleShape)
            .background(if (activa) c.accentSoft else Color.Transparent)
            .clickable(interactionSource = inter, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        IconoCalmo(icono = icono, tint = if (activa) c.accent else c.ink, tamano = 19.dp)
    }
}

@Composable
private fun ChipSeleccion(
    texto: String,
    activo: Boolean,
    modifier: Modifier = Modifier,
    peligro: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val fg = when {
        peligro -> c.peligro
        activo -> c.accent
        else -> c.ink
    }
    val bg = when {
        peligro -> c.peligroSuave
        activo -> c.accentSoft
        else -> c.rowHover
    }
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(0.5.dp, if (activo) c.accent else c.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.badge10(fg, if (activo) FontWeight.SemiBold else FontWeight.Medium), maxLines = 1)
    }
}

@Composable
private fun FilaInterruptorAppleDesktop(
    etiqueta: String,
    activo: Boolean,
    onToggle: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.subtitulo11(c.ink))
        Box(
            modifier = Modifier
                .size(width = 32.dp, height = 18.dp)
                .clip(CircleShape)
                .background(if (activo) c.accent else c.border)
                .padding(2.dp),
            contentAlignment = if (activo) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

@Composable
private fun FilaAccionPopover(texto: String, onClick: () -> Unit) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(c.rowHover)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    ) {
        TextoCalmo(texto, TipografiaPapelCalmo.subtitulo11(c.ink, FontWeight.Medium))
    }
}
