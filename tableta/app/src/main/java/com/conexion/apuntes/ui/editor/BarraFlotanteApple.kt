package com.conexion.apuntes.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.motor.ModoForma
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Barra de herramientas desplegable «Papel Calmo» (`diseno/ESPECIFICACION_DISENO.md` §2.4
 * y `diseno/maqueta_papel_calmo.html`):
 * - **Colapsada:** Micro-píldora inferior `36 dp` **sin texto** (`[icono ●]` + regla si activa).
 * - **Expandida (invocada en punta con `bloomIn`, centrada abajo o fijada arriba a `top = 62 dp` con `📌`):**
 *   Cápsula `48 dp` con 8 botones exactos + 4 colores rápidos + Pin `📌` y los popovers `20 dp`.
 */
@Composable
fun BarraFlotanteApple(
    hazeState: HazeState,
    estado: EstadoEditorUi,
    onTocarMicroPildora: () -> Unit,
    onSeleccionarHerramienta: (HerramientaEditor) -> Unit,
    onAlternarPopoverReglas: () -> Unit,
    onSeleccionarColorRapido: (Int) -> Unit,
    onSeleccionarColorLibre: (Int) -> Unit,
    onAbrirPaletaCompleta: () -> Unit,
    onAlternarPin: () -> Unit,
    onSeleccionarGrosorBoligrafo: (Float) -> Unit,
    onSeleccionarEstiloLinea: (EstiloLinea) -> Unit,
    onAlternarPresion: () -> Unit,
    onAlternarRelleno: () -> Unit,
    onSeleccionarRellenoAlpha: (Int?) -> Unit,
    onSeleccionarPaletaBoligrafo: (PaletaBoligrafo) -> Unit,
    onSeleccionarGrosorResaltador: (Float) -> Unit,
    onSeleccionarOpacidadResaltador: (Int) -> Unit,
    onSeleccionarColorResaltador: (Int) -> Unit,
    onAlternarRellenoResaltador: () -> Unit,
    onSeleccionarModoBorrador: (ModoBorrador) -> Unit,
    onSeleccionarGrosorBorrador: (Float) -> Unit,
    onSeleccionarModoSeleccion: (ModoSeleccionUi) -> Unit,
    onAlternarSeleccionMulticapa: () -> Unit,
    onPegarVectorial: () -> Unit,
    onSeleccionarInstrumento: (InstrumentoActivo) -> Unit,
    onAlternarImanCuadricula: () -> Unit,
    onAlternarImanAngulos: () -> Unit,
    onSeleccionarForma: (ModoForma) -> Unit,
    onAlternarRellenoForma: () -> Unit,
    onInsertarImagenGaleria: () -> Unit,
    onInsertarImagenCamara: () -> Unit,
    onInsertarTexto: () -> Unit,
    onAbrirPanelPaginas: () -> Unit,
    onAbrirHojaPagina: () -> Unit,
    onInsertarLatex: () -> Unit,
    onActivarLaser: () -> Unit,
    onActivarPresentacion: () -> Unit,
    onAbrirAudio: () -> Unit,
    onAccionInsertar: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    val densidad = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val anchoPantallaPx = constraints.maxWidth.toFloat()
        val altoPantallaPx = constraints.maxHeight.toFloat()
        val statusBarPx = WindowInsets.statusBars.getTop(densidad).toFloat()
        val navBarPx = WindowInsets.navigationBars.getBottom(densidad).toFloat()

        // --- Estado A: Micro-píldora inferior colapsada (42dp, SIN TEXTO) ---
        AnimatedVisibility(
            visible = !estado.barraVisible,
            enter = menuIn(durationMillis = 150, transformOrigin = TransformOrigin(0.5f, 1f)),
            exit = menuOut(durationMillis = 110, transformOrigin = TransformOrigin(0.5f, 1f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            MicroPildoraInferior(
                hazeState = hazeState,
                herramienta = estado.herramientaActiva,
                colorActivo = estado.colorActivo(c),
                tieneReglaActiva = estado.instrumentoActivo != InstrumentoActivo.NINGUNO,
                onClick = onTocarMicroPildora,
            )
        }

        // --- Estado C: Cápsula Completa 54dp (Flotante en punta / Inferior / Fija arriba) ---
        val anchoEstimadoPx = with(densidad) { 548.dp.toPx() }
        var anchoMedidoPx by remember { mutableIntStateOf(anchoEstimadoPx.roundToInt()) }
        val altoBarraPx = with(densidad) { 54.dp.toPx() }
        val anchoEfectivoPx = min(anchoMedidoPx.toFloat(), anchoPantallaPx - with(densidad) { 28.dp.toPx() })

        val (barLeftPx, barTopPx) = when {
            estado.barraFijada || estado.modoPosicionBarra == ModoPosicionBarra.FIJA_ARRIBA -> {
                ((anchoPantallaPx - anchoEfectivoPx) * 0.5f) to (statusBarPx + with(densidad) { 72.dp.toPx() })
            }
            estado.modoPosicionBarra == ModoPosicionBarra.FLOTANTE_EN_PUNTA -> {
                EditorViewModel.calcularPosicionBarraFlotantePx(
                    x0Px = estado.barraInvocacionXPx,
                    y0Px = estado.barraInvocacionYPx,
                    anchoPantallaPx = anchoPantallaPx,
                    altoPantallaPx = altoPantallaPx,
                    anchoBarraPx = anchoEfectivoPx,
                    altoBarraPx = altoBarraPx,
                    densidad = densidad.density,
                    statusBarPx = statusBarPx,
                    navBarPx = navBarPx,
                )
            }
            else -> {
                val bottomPx = navBarPx + with(densidad) { 18.dp.toPx() }
                ((anchoPantallaPx - anchoEfectivoPx) * 0.5f) to (altoPantallaPx - bottomPx - altoBarraPx)
            }
        }

        val esFlotanteEnPunta = !estado.barraFijada && estado.modoPosicionBarra == ModoPosicionBarra.FLOTANTE_EN_PUNTA

        AnimatedVisibility(
            visible = estado.barraVisible,
            enter = if (esFlotanteEnPunta) bloomIn(200) else menuIn(170, TransformOrigin(0.5f, 0.5f)),
            exit = if (esFlotanteEnPunta) bloomOut(140) else menuOut(120, TransformOrigin(0.5f, 0.5f)),
            modifier = Modifier.offset { IntOffset(barLeftPx.roundToInt(), barTopPx.roundToInt()) },
        ) {
            CapsulaHerramientas48dp(
                hazeState = hazeState,
                estado = estado,
                maxWidthDp = maxWidth - 28.dp,
                onMedirAncho = { anchoMedidoPx = it },
                onSeleccionarHerramienta = onSeleccionarHerramienta,
                onAlternarPopoverReglas = onAlternarPopoverReglas,
                onSeleccionarColorRapido = onSeleccionarColorRapido,
                onAbrirPaletaCompleta = onAbrirPaletaCompleta,
                onAlternarPin = onAlternarPin,
            )
        }

        // --- Popovers de herramientas (radius 20dp, Apple Glass, posicionamiento inteligente) ---
        val popoverHerramienta = estado.popoverAbierto in setOf(
            PopoverEditor.PEN,
            PopoverEditor.HIGHLIGHTER,
            PopoverEditor.ERASER,
            PopoverEditor.LASSO,
            PopoverEditor.RULES,
            PopoverEditor.SHAPES,
            PopoverEditor.INSERT,
        )

        if (estado.barraVisible && popoverHerramienta) {
            val anchoPopDp = when (estado.popoverAbierto) {
                PopoverEditor.PEN,
                PopoverEditor.HIGHLIGHTER,
                PopoverEditor.ERASER,
                PopoverEditor.RULES,
                -> 312.dp
                PopoverEditor.LASSO,
                PopoverEditor.SHAPES,
                -> 280.dp
                PopoverEditor.INSERT -> 248.dp
                else -> 280.dp
            }
            val anchoPopPx = with(densidad) { anchoPopDp.toPx() }
            val margenPx = with(densidad) { 16.dp.toPx() }
            val gapPx = with(densidad) { 10.dp.toPx() }

            val centroBarraX = barLeftPx + anchoEfectivoPx * 0.5f
            val popLeftPx = (centroBarraX - anchoPopPx * 0.5f)
                .coerceIn(margenPx, max(margenPx, anchoPantallaPx - anchoPopPx - margenPx))

            val abrirArriba = barTopPx > altoPantallaPx * 0.52f
            var altoPopMedidoPx by remember(estado.popoverAbierto) {
                mutableIntStateOf(with(densidad) { 190.dp.toPx() }.roundToInt())
            }

            val popTopPx = if (abrirArriba) {
                (barTopPx - altoPopMedidoPx - gapPx).coerceAtLeast(statusBarPx + with(densidad) { 68.dp.toPx() })
            } else {
                val maxTop = max(
                    statusBarPx + with(densidad) { 68.dp.toPx() },
                    altoPantallaPx - navBarPx - altoPopMedidoPx - margenPx,
                )
                (barTopPx + altoBarraPx + gapPx).coerceIn(statusBarPx + with(densidad) { 68.dp.toPx() }, maxTop)
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset(popLeftPx.roundToInt(), popTopPx.roundToInt()) }
                    .onSizeChanged { altoPopMedidoPx = it.height },
            ) {
                AnimatedVisibility(
                    visible = true,
                    enter = menuIn(
                        durationMillis = 170,
                        transformOrigin = TransformOrigin(0.5f, if (abrirArriba) 1f else 0f),
                    ),
                    exit = menuOut(120),
                ) {
                    val formaPop = RoundedCornerShape(20.dp)
                    Box(
                        modifier = Modifier
                            .width(anchoPopDp)
                            .appleGlass(hazeState, formaPop),
                    ) {
                        when (estado.popoverAbierto) {
                            PopoverEditor.PEN -> PopoverBoligrafo(
                                estado = estado,
                                onSeleccionarGrosor = onSeleccionarGrosorBoligrafo,
                                onSeleccionarEstilo = onSeleccionarEstiloLinea,
                                onAlternarPresion = onAlternarPresion,
                                onAlternarRelleno = onAlternarRelleno,
                                onSeleccionarRellenoAlpha = onSeleccionarRellenoAlpha,
                                onSeleccionarPaleta = onSeleccionarPaletaBoligrafo,
                                onSeleccionarColorLibre = onSeleccionarColorLibre,
                            )

                            PopoverEditor.HIGHLIGHTER -> PopoverResaltador(
                                estado = estado,
                                onSeleccionarGrosor = onSeleccionarGrosorResaltador,
                                onSeleccionarOpacidad = onSeleccionarOpacidadResaltador,
                                onSeleccionarColorRgb = onSeleccionarColorResaltador,
                                onAlternarRelleno = onAlternarRellenoResaltador,
                            )

                            PopoverEditor.ERASER -> PopoverBorrador(
                                modoActual = estado.modoBorrador,
                                grosorActualPt = estado.grosorBorradorPt,
                                onSeleccionarModo = onSeleccionarModoBorrador,
                                onSeleccionarGrosor = onSeleccionarGrosorBorrador,
                            )

                            PopoverEditor.LASSO -> PopoverSeleccion(
                                modoActual = estado.modoSeleccion,
                                multicapa = estado.seleccionMulticapa,
                                tienePortapapeles = estado.tienePortapapelesVectorial,
                                onSeleccionarModo = onSeleccionarModoSeleccion,
                                onAlternarMulticapa = onAlternarSeleccionMulticapa,
                                onPegar = onPegarVectorial,
                            )

                            PopoverEditor.RULES -> PopoverReglas(
                                instrumentoActivo = estado.instrumentoActivo,
                                imanCuadricula = estado.imanCuadricula,
                                imanAngulos = estado.imanAngulos,
                                onSeleccionarInstrumento = onSeleccionarInstrumento,
                                onAlternarImanCuadricula = onAlternarImanCuadricula,
                                onAlternarImanAngulos = onAlternarImanAngulos,
                            )

                            PopoverEditor.SHAPES -> PopoverFormas(
                                formaActiva = estado.formaActiva,
                                rellenoActivo = estado.rellenoFormaActivo,
                                imanCuadricula = estado.imanCuadricula,
                                imanAngulos = estado.imanAngulos,
                                onSeleccionarForma = onSeleccionarForma,
                                onAlternarRelleno = onAlternarRellenoForma,
                                onAlternarImanCuadricula = onAlternarImanCuadricula,
                                onAlternarImanAngulos = onAlternarImanAngulos,
                            )

                            PopoverEditor.INSERT -> PopoverInsertar(
                                onInsertarImagenGaleria = onInsertarImagenGaleria,
                                onInsertarImagenCamara = onInsertarImagenCamara,
                                onInsertarTexto = onInsertarTexto,
                                onAbrirPanelPaginas = onAbrirPanelPaginas,
                                onAbrirHojaPagina = onAbrirHojaPagina,
                                onInsertarLatex = onInsertarLatex,
                                onActivarLaser = onActivarLaser,
                                onActivarPresentacion = onActivarPresentacion,
                                onAbrirAudio = onAbrirAudio,
                                onAccion = onAccionInsertar,
                            )

                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MicroPildoraInferior(
    hazeState: HazeState,
    herramienta: HerramientaEditor,
    colorActivo: Color,
    tieneReglaActiva: Boolean,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val inter = remember { MutableInteractionSource() }
    val icono = when (herramienta) {
        HerramientaEditor.NINGUNA -> IconosPapelCalmo.Hand
        HerramientaEditor.PEN -> IconosPapelCalmo.Pen
        HerramientaEditor.HIGHLIGHTER -> IconosPapelCalmo.Highlighter
        HerramientaEditor.ERASER -> IconosPapelCalmo.Eraser
        HerramientaEditor.LASSO -> IconosPapelCalmo.Lasso
        HerramientaEditor.SHAPES -> IconosPapelCalmo.Shapes
        HerramientaEditor.TEXTO -> IconosPapelCalmo.TypeText
        HerramientaEditor.VSPACE -> IconosPapelCalmo.VSpace
        HerramientaEditor.INSERT -> IconosPapelCalmo.Plus
        HerramientaEditor.LASER -> IconosPapelCalmo.LaserPointer
        HerramientaEditor.PLAY_AUDIO -> IconosPapelCalmo.Sync
    }

    Row(
        modifier = Modifier
            .height(42.dp)
            .applePressScale(inter)
            .appleGlass(hazeState, CircleShape)
            .clickable(
                interactionSource = inter,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        IconoCalmo(icono, tint = c.ink, tamano = 18.dp)
        Box(
            modifier = Modifier
                .size(11.dp)
                .clip(CircleShape)
                .background(colorActivo),
        )
        if (tieneReglaActiva) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(16.dp)
                    .background(c.border),
            )
            IconoCalmo(IconosPapelCalmo.Ruler, tint = c.accent, tamano = 18.dp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CapsulaHerramientas48dp(
    hazeState: HazeState,
    estado: EstadoEditorUi,
    maxWidthDp: androidx.compose.ui.unit.Dp,
    onMedirAncho: (Int) -> Unit,
    onSeleccionarHerramienta: (HerramientaEditor) -> Unit,
    onAlternarPopoverReglas: () -> Unit,
    onSeleccionarColorRapido: (Int) -> Unit,
    onAbrirPaletaCompleta: () -> Unit,
    onAlternarPin: () -> Unit,
) {
    val c = LocalPapelCalmo.current

    Row(
        modifier = Modifier
            .widthIn(max = maxWidthDp)
            .height(54.dp)
            .onSizeChanged { onMedirAncho(it.width) }
            .appleGlass(hazeState, CircleShape)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        // 1. Bolígrafo
        BotonHerramienta36(
            icono = IconosPapelCalmo.Pen,
            activo = estado.herramientaActiva == HerramientaEditor.PEN,
            onClick = { onSeleccionarHerramienta(HerramientaEditor.PEN) },
        )
        // 2. Resaltador
        BotonHerramienta36(
            icono = IconosPapelCalmo.Highlighter,
            activo = estado.herramientaActiva == HerramientaEditor.HIGHLIGHTER,
            onClick = { onSeleccionarHerramienta(HerramientaEditor.HIGHLIGHTER) },
        )
        // 3. Borrador
        BotonHerramienta36(
            icono = IconosPapelCalmo.Eraser,
            activo = estado.herramientaActiva == HerramientaEditor.ERASER,
            onClick = { onSeleccionarHerramienta(HerramientaEditor.ERASER) },
        )
        // 4. Selección / Lazo
        BotonHerramienta36(
            icono = IconosPapelCalmo.Lasso,
            activo = estado.herramientaActiva == HerramientaEditor.LASSO,
            onClick = { onSeleccionarHerramienta(HerramientaEditor.LASSO) },
        )
        // 5. Reglas (resaltado si hay instrumento activo o popover abierto)
        BotonHerramienta36(
            icono = IconosPapelCalmo.Ruler,
            activo = estado.instrumentoActivo != InstrumentoActivo.NINGUNO || estado.popoverAbierto == PopoverEditor.RULES,
            onClick = onAlternarPopoverReglas,
        )
        // 6. Formas
        BotonHerramienta36(
            icono = IconosPapelCalmo.Shapes,
            activo = estado.herramientaActiva == HerramientaEditor.SHAPES,
            onClick = { onSeleccionarHerramienta(HerramientaEditor.SHAPES) },
        )
        // 7. Espacio vertical
        BotonHerramienta36(
            icono = IconosPapelCalmo.VSpace,
            activo = estado.herramientaActiva == HerramientaEditor.VSPACE,
            onClick = { onSeleccionarHerramienta(HerramientaEditor.VSPACE) },
        )
        // 8. Insertar (+) — también resaltado si hay una herramienta lanzada desde Insertar (`F5.A1`)
        BotonHerramienta36(
            icono = IconosPapelCalmo.Plus,
            tamanoIcono = 17.dp,
            activo = estado.herramientaActiva in setOf(
                HerramientaEditor.INSERT,
                HerramientaEditor.TEXTO,
                HerramientaEditor.LASER,
                HerramientaEditor.PLAY_AUDIO,
            ) || estado.popoverAbierto == PopoverEditor.INSERT,
            onClick = { onSeleccionarHerramienta(HerramientaEditor.INSERT) },
        )

        // Divisor vertical 1dp x 22dp, margen horizontal 7dp
        Box(
            modifier = Modifier
                .padding(horizontal = 7.dp)
                .width(1.dp)
                .height(22.dp)
                .background(c.border),
        )

        // 4 bolitas de color rápidas (20x20dp dentro de aro 28x28dp con respiro limpio)
        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            c.coloresRapidos.forEachIndexed { idx, colorSwatch ->
                val seleccionado = estado.colorPersonalizadoArgb == null && estado.indiceColorRapido == idx
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .then(
                            if (seleccionado) Modifier.border(2.dp, c.accent, CircleShape) else Modifier
                        )
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionarColorRapido(idx) },
                            onLongClick = onAbrirPaletaCompleta,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(colorSwatch),
                    )
                }
            }
        }

        // Divisor vertical 1dp x 22dp, margen horizontal 7dp
        Box(
            modifier = Modifier
                .padding(horizontal = 7.dp)
                .width(1.dp)
                .height(22.dp)
                .background(c.border),
        )

        // Pin (📌) 36x36dp: Desplegable (muted) ↔ Fija arriba (accentSoft/accent)
        val interPin = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .size(36.dp)
                .applePressScale(interPin)
                .clip(CircleShape)
                .background(if (estado.barraFijada) c.accentSoft else Color.Transparent)
                .clickable(
                    interactionSource = interPin,
                    indication = null,
                    onClick = onAlternarPin,
                ),
            contentAlignment = Alignment.Center,
        ) {
            IconoCalmo(
                icono = IconosPapelCalmo.Pin,
                tint = if (estado.barraFijada) c.accent else c.muted,
                tamano = 16.dp,
            )
        }
    }
}

@Composable
private fun BotonHerramienta36(
    icono: ImageVector,
    activo: Boolean,
    tamanoIcono: androidx.compose.ui.unit.Dp = 19.dp,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val inter = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .size(40.dp)
            .applePressScale(inter)
            .clip(CircleShape)
            .background(if (activo) c.accentSoft else Color.Transparent)
            .clickable(
                interactionSource = inter,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        IconoCalmo(
            icono = icono,
            tint = if (activo) c.accent else c.ink,
            tamano = tamanoIcono,
        )
    }
}

// ============================================================================
// POPOVERS EXACTOS 1:1 (radius 20dp, Apple Glass)
// ============================================================================

@Composable
private fun PopoverBoligrafo(
    estado: EstadoEditorUi,
    onSeleccionarGrosor: (Float) -> Unit,
    onSeleccionarEstilo: (EstiloLinea) -> Unit,
    onAlternarPresion: () -> Unit,
    onAlternarRelleno: () -> Unit,
    onSeleccionarRellenoAlpha: (Int?) -> Unit,
    onSeleccionarPaleta: (PaletaBoligrafo) -> Unit,
    onSeleccionarColorLibre: (Int) -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Cabecera: Bolígrafo + controles rápidos Presión · Relleno
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Bolígrafo", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextoCalmo(
                    texto = "Presión",
                    estilo = TipografiaPapelCalmo.subtitulo11(
                        color = if (estado.presionHabilitada) c.accent else c.muted,
                        peso = if (estado.presionHabilitada) FontWeight.Medium else FontWeight.Normal,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onAlternarPresion,
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
                TextoCalmo("·", TipografiaPapelCalmo.subtitulo11(c.muted))
                TextoCalmo(
                    texto = "Relleno",
                    estilo = TipografiaPapelCalmo.subtitulo11(
                        color = if (estado.rellenoAlpha != null) c.accent else c.muted,
                        peso = if (estado.rellenoAlpha != null) FontWeight.Medium else FontWeight.Normal,
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onAlternarRelleno,
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }

        // Si Relleno está activo, mostrar opacidad del relleno (fillAlpha)
        val fillA = estado.rellenoAlpha
        if (fillA != null) {
            ControlSegmentadoPopover(
                opciones = listOf(64 to "25%", 128 to "50%", 192 to "75%"),
                seleccionada = when {
                    fillA <= 96 -> 64
                    fillA <= 160 -> 128
                    else -> 192
                },
                onSeleccionar = { onSeleccionarRellenoAlpha(it) },
            )
        }

        // 5 grosores exactos Xournal++ (0.42, 0.85, 1.41, 2.26, 5.67 pt) con bolitas proporcionales
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ConstantesXopp.GROSORES_BOLIGRAFO_PT.forEach { w ->
                val activo = kotlin.math.abs(estado.grosorBoligrafoPt - w) < 0.05f
                val diamDp = (w * 3.5f).coerceIn(4f, 13f).dp
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (activo) c.accentSoft else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionarGrosor(w) },
                        )
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(modifier = Modifier.height(14.dp), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(diamDp)
                                .clip(CircleShape)
                                .background(if (activo) c.accent else c.muted),
                        )
                    }
                    TextoCalmo(
                        texto = w.toString(),
                        estilo = TipografiaPapelCalmo.badge10(
                            color = if (activo) c.accent else c.muted,
                            peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                    )
                }
            }
        }

        // 4 estilos exactos de Xournal++: Continua | Guión | G·P | Puntos
        ControlSegmentadoPopover(
            opciones = listOf(
                EstiloLinea.PLAIN to "Continua",
                EstiloLinea.DASH to "Guión",
                EstiloLinea.DASHDOT to "G·P",
                EstiloLinea.DOT to "Puntos",
            ),
            seleccionada = estado.estiloLineaBoligrafo,
            onSeleccionar = onSeleccionarEstilo,
        )

        // Selector de paleta: Xournal (xournal.gpl) · Xournal++ (xournalpp.gpl) · Libre
        ControlSegmentadoPopover(
            opciones = PaletaBoligrafo.entries.map { it to it.etiqueta },
            seleccionada = estado.paletaBoligrafoActiva,
            onSeleccionar = onSeleccionarPaleta,
        )

        when (estado.paletaBoligrafoActiva) {
            PaletaBoligrafo.XOURNAL -> FilaPaletaColores(
                coloresArgb = EditorViewModel.PALETA_XOURNAL_GPL,
                seleccionadoArgb = estado.colorPersonalizadoArgb,
                onSeleccionar = onSeleccionarColorLibre,
            )

            PaletaBoligrafo.XOURNALPP -> FilaPaletaColores(
                coloresArgb = EditorViewModel.PALETA_XOURNALPP_GPL,
                seleccionadoArgb = estado.colorPersonalizadoArgb,
                onSeleccionar = onSeleccionarColorLibre,
            )

            PaletaBoligrafo.LIBRE -> SelectorColorLibreCompacto(
                colorActualArgb = estado.colorPersonalizadoArgb ?: 0xFF007AFF.toInt(),
                onSeleccionarArgb = onSeleccionarColorLibre,
            )
        }
    }
}

@Composable
private fun FilaPaletaColores(
    coloresArgb: List<Int>,
    seleccionadoArgb: Int?,
    onSeleccionar: (Int) -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        coloresArgb.forEach { argb ->
            val sel = seleccionadoArgb == argb
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .then(if (sel) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSeleccionar(argb) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(0.5.dp, c.border, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun SelectorColorLibreCompacto(
    colorActualArgb: Int,
    onSeleccionarArgb: (Int) -> Unit,
) {
    val c = LocalPapelCalmo.current
    val arcoiris = remember {
        listOf(
            Color(0xFFFF3B30),
            Color(0xFFFF9500),
            Color(0xFFFFCC00),
            Color(0xFF34C759),
            Color(0xFF00C7BE),
            Color(0xFF007AFF),
            Color(0xFF5856D6),
            Color(0xFFAF52DE),
            Color(0xFFFF2D55),
            Color(0xFFFF3B30),
        )
    }

    fun elegirPorFraccion(frac: Float) {
        val hue = (frac.coerceIn(0f, 1f) * 360f) % 360f
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.85f, 0.90f))
        onSeleccionarArgb(argb)
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(CircleShape)
                .border(0.5.dp, c.border, CircleShape)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        elegirPorFraccion(offset.x / size.width.coerceAtLeast(1))
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        elegirPorFraccion(change.position.x / size.width.coerceAtLeast(1))
                    }
                },
        ) {
            drawRoundRect(
                brush = Brush.horizontalGradient(arcoiris),
                cornerRadius = CornerRadius(size.height * 0.5f, size.height * 0.5f),
            )
        }
        // Variantes de luminosidad rápida (oscuro · normal · pastel · gris · negro)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(colorActualArgb, hsv)
            val tonos = listOf(
                android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], 0.92f, 0.45f)),
                android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], 0.85f, 0.85f)),
                android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], 0.45f, 0.95f)),
                0xFF5C6068.toInt(),
                0xFF1D1F24.toInt(),
            )
            tonos.forEach { tono ->
                val sel = colorActualArgb == tono
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .then(if (sel) Modifier.border(1.8.dp, c.accent, CircleShape) else Modifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionarArgb(tono) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(Color(tono))
                            .border(0.5.dp, c.border, CircleShape),
                    )
                }
            }
            val hex = String.format("#%06X", colorActualArgb and 0x00FFFFFF)
            TextoCalmo(hex, TipografiaPapelCalmo.badge10(c.muted))
        }
    }
}

@Composable
private fun PopoverResaltador(
    estado: EstadoEditorUi,
    onSeleccionarGrosor: (Float) -> Unit,
    onSeleccionarOpacidad: (Int) -> Unit,
    onSeleccionarColorRgb: (Int) -> Unit,
    onAlternarRelleno: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Resaltador", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
            TextoCalmo(
                texto = if (estado.rellenoResaltadorAlpha != null) "Relleno ✓" else "Relleno",
                estilo = TipografiaPapelCalmo.subtitulo11(
                    color = if (estado.rellenoResaltadorAlpha != null) c.accent else c.muted,
                    peso = if (estado.rellenoResaltadorAlpha != null) FontWeight.Medium else FontWeight.Normal,
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onAlternarRelleno,
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ConstantesXopp.GROSORES_RESALTADOR_PT.forEachIndexed { idx, w ->
                val activo = kotlin.math.abs(estado.grosorResaltadorPt - w) < 0.2f
                val diamDp = (5f + idx * 2.2f).dp
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (activo) c.accentSoft else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionarGrosor(w) },
                        )
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(modifier = Modifier.height(16.dp), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(diamDp)
                                .clip(CircleShape)
                                .background(if (activo) c.accent else c.muted),
                        )
                    }
                    TextoCalmo(
                        texto = w.roundToInt().toString(),
                        estilo = TipografiaPapelCalmo.badge10(if (activo) c.accent else c.muted),
                    )
                }
            }
        }

        ControlSegmentadoPopover(
            opciones = listOf(78 to "Suave", 118 to "Medio", 160 to "Intenso"),
            seleccionada = when {
                estado.opacidadResaltador <= 95 -> 78
                estado.opacidadResaltador <= 140 -> 118
                else -> 160
            },
            onSeleccionar = onSeleccionarOpacidad,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorViewModel.COLORES_RESALTADOR_RGB.forEach { rgb ->
                val sel = (estado.colorResaltadorRgb and 0x00FFFFFF) == rgb
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .then(if (sel) Modifier.border(2.dp, c.accent, CircleShape) else Modifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionarColorRgb(rgb) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF000000.toInt() or rgb)),
                    )
                }
            }
        }
    }
}

@Composable
private fun PopoverBorrador(
    modoActual: ModoBorrador,
    grosorActualPt: Float,
    onSeleccionarModo: (ModoBorrador) -> Unit,
    onSeleccionarGrosor: (Float) -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextoCalmo(
            texto = "Modo de borrador",
            estilo = TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        ControlSegmentadoPopover(
            opciones = ModoBorrador.entries.map { it to it.etiqueta },
            seleccionada = modoActual,
            onSeleccionar = onSeleccionarModo,
        )
        // 5 grosores exactos de borrador de Xournal++ 1.3.8 (2.83..56.69 pt)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ConstantesXopp.GROSORES_BORRADOR_PT.forEachIndexed { idx, w ->
                val activo = kotlin.math.abs(grosorActualPt - w) < 0.5f
                val diamDp = (5f + idx * 2.4f).dp
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (activo) c.accentSoft else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionarGrosor(w) },
                        )
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(modifier = Modifier.height(16.dp), contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(diamDp)
                                .clip(CircleShape)
                                .border(1.4.dp, if (activo) c.accent else c.muted, CircleShape),
                        )
                    }
                    TextoCalmo(
                        texto = w.roundToInt().toString(),
                        estilo = TipografiaPapelCalmo.badge10(if (activo) c.accent else c.muted),
                    )
                }
            }
        }
    }
}

@Composable
private fun PopoverSeleccion(
    modoActual: ModoSeleccionUi,
    multicapa: Boolean,
    tienePortapapeles: Boolean,
    onSeleccionarModo: (ModoSeleccionUi) -> Unit,
    onAlternarMulticapa: () -> Unit,
    onPegar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TextoCalmo(
            texto = "Modo de selección",
            estilo = TipografiaPapelCalmo.subtitulo11(c.muted, FontWeight.Medium),
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        val filas = ModoSeleccionUi.entries.chunked(2)
        filas.forEach { par ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                par.forEach { modo ->
                    val activo = modo == modoActual
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (activo) c.accentSoft else c.rowHover)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSeleccionarModo(modo) },
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        TextoCalmo(
                            texto = modo.etiqueta,
                            estilo = TipografiaPapelCalmo.cuerpo12(
                                color = if (activo) c.accent else c.ink,
                                peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            maxLines = 1,
                        )
                    }
                }
                if (par.size == 1) {
                    Box(modifier = Modifier.weight(1f))
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
        FilaInterruptorApple("Todas las capas", multicapa, onAlternarMulticapa)
        if (tienePortapapeles) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.accentSoft)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onPegar,
                    )
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextoCalmo("Pegar copia", TipografiaPapelCalmo.cuerpo12(c.accent, FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun PopoverReglas(
    instrumentoActivo: InstrumentoActivo,
    imanCuadricula: Boolean,
    imanAngulos: Boolean,
    onSeleccionarInstrumento: (InstrumentoActivo) -> Unit,
    onAlternarImanCuadricula: () -> Unit,
    onAlternarImanAngulos: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextoCalmo("Reglas (Xournal++ 1.3.8)", TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium))
            if (instrumentoActivo != InstrumentoActivo.NINGUNO) {
                TextoCalmo(
                    texto = "Quitar",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.accent, FontWeight.Medium),
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSeleccionarInstrumento(InstrumentoActivo.NINGUNO) },
                    ),
                )
            }
        }

        // Rejilla 3 columnas (radius 14dp): Regla · Escuadra · Compás
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val items = listOf(
                Triple(InstrumentoActivo.REGLA, IconosPapelCalmo.Ruler, "Regla"),
                Triple(InstrumentoActivo.ESCUADRA, IconosPapelCalmo.Setsquare, "Escuadra"),
                Triple(InstrumentoActivo.COMPAS, IconosPapelCalmo.Compass, "Compás"),
            )
            items.forEach { (inst, icono, label) ->
                val activo = instrumentoActivo == inst
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (activo) c.accentSoft else c.rowHover)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSeleccionarInstrumento(inst) },
                        )
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconoCalmo(icono, tint = if (activo) c.accent else c.ink, tamano = 16.dp)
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

        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))

        // 2 interruptores estilo iOS (32x18dp CircleShape)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilaInterruptorApple("Imán a cuadrícula", imanCuadricula, onAlternarImanCuadricula)
            FilaInterruptorApple("Imán ángulos (15°)", imanAngulos, onAlternarImanAngulos)
        }
    }
}

@Composable
private fun PopoverFormas(
    formaActiva: ModoForma,
    rellenoActivo: Boolean,
    imanCuadricula: Boolean,
    imanAngulos: Boolean,
    onSeleccionarForma: (ModoForma) -> Unit,
    onAlternarRelleno: () -> Unit,
    onAlternarImanCuadricula: () -> Unit,
    onAlternarImanAngulos: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ModoForma.entries.chunked(2).forEach { par ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                par.forEach { forma ->
                    val activo = forma == formaActiva
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (activo) c.accentSoft else c.rowHover)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSeleccionarForma(forma) },
                            )
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                    ) {
                        TextoCalmo(
                            texto = forma.etiqueta,
                            estilo = TipografiaPapelCalmo.cuerpo12(
                                color = if (activo) c.accent else c.ink,
                                peso = if (activo) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
        FilaInterruptorApple("Relleno suave", rellenoActivo, onAlternarRelleno)
        FilaInterruptorApple("Imán a cuadrícula", imanCuadricula, onAlternarImanCuadricula)
        FilaInterruptorApple("Imán ángulos (15°)", imanAngulos, onAlternarImanAngulos)
    }
}

@Composable
private fun PopoverInsertar(
    onInsertarImagenGaleria: () -> Unit,
    onInsertarImagenCamara: () -> Unit,
    onInsertarTexto: () -> Unit,
    onAbrirPanelPaginas: () -> Unit,
    onAbrirHojaPagina: () -> Unit,
    onInsertarLatex: () -> Unit,
    onActivarLaser: () -> Unit,
    onActivarPresentacion: () -> Unit,
    onAbrirAudio: () -> Unit,
    onAccion: (String) -> Unit,
) {
    val c = LocalPapelCalmo.current
    val items = listOf(
        Triple("Imagen (Galería)", true, onInsertarImagenGaleria),
        Triple("Foto (Cámara)", false, onInsertarImagenCamara),
        Triple("Cuadro de texto", false, onInsertarTexto),
        Triple("Panel de páginas / Índice PDF", false, onAbrirPanelPaginas),
        Triple("Página y plantilla", false, onAbrirHojaPagina),
        Triple("Fórmula LaTeX (Σ)", false, onInsertarLatex),
        Triple("Puntero láser", false, onActivarLaser),
        Triple("Modo presentación", false, onActivarPresentacion),
        Triple("Audio sincronizado", false, onAbrirAudio),
    )
    Column(
        modifier = Modifier.padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items.forEach { (etiqueta, destacada, accion) ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = accion,
                    )
                    .padding(horizontal = 10.dp, vertical = if (destacada) 8.dp else 6.dp),
            ) {
                TextoCalmo(
                    texto = etiqueta,
                    estilo = TipografiaPapelCalmo.cuerpo12(
                        color = if (destacada) c.accent else c.ink,
                        peso = if (destacada) FontWeight.Medium else FontWeight.Normal,
                    ),
                )
            }
        }
    }
}

@Composable
private fun <T> ControlSegmentadoPopover(
    opciones: List<Pair<T, String>>,
    seleccionada: T,
    onSeleccionar: (T) -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.rowHover)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        opciones.forEach { (valor, etiqueta) ->
            val activa = valor == seleccionada
            val modItem = if (activa) {
                Modifier
                    .weight(1f)
                    .shadow(
                        elevation = 2.dp,
                        shape = RoundedCornerShape(8.dp),
                        ambientColor = c.sombraPapelSpot,
                        spotColor = c.sombraPapelSpot,
                    )
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.card)
            } else {
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
            }
            Box(
                modifier = modItem
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSeleccionar(valor) },
                    )
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextoCalmo(
                    texto = etiqueta,
                    estilo = TipografiaPapelCalmo.subtitulo11(
                        color = if (activa) c.ink else c.muted,
                        peso = FontWeight.Medium,
                    ).copy(textAlign = TextAlign.Center, fontSize = 11.sp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FilaInterruptorApple(
    etiqueta: String,
    activo: Boolean,
    onAlternar: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onAlternar,
            )
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.cuerpo12(c.ink))
        Row(
            modifier = Modifier
                .size(width = 32.dp, height = 18.dp)
                .clip(CircleShape)
                .background(if (activo) c.accent else c.border)
                .padding(2.dp),
            horizontalArrangement = if (activo) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically,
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
