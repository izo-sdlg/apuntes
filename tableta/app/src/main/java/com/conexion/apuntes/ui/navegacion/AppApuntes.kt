package com.conexion.apuntes.ui.navegacion

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.conexion.apuntes.Envio
import com.conexion.apuntes.ui.biblioteca.BibliotecaViewModel
import com.conexion.apuntes.ui.biblioteca.CuadernoUi
import com.conexion.apuntes.ui.biblioteca.PantallaBiblioteca
import com.conexion.apuntes.ui.diagnostico.PantallaDiagnosticoLapiz
import com.conexion.apuntes.ui.sync.PantallaTransferencia
import com.conexion.apuntes.ui.sync.TransferenciaViewModel
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.ModoTema
import com.conexion.apuntes.ui.tema.TemaPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.appleGlass
import com.conexion.apuntes.ui.tema.applePressScale
import com.conexion.apuntes.ui.tema.sombraPapelCalmo
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

sealed interface RutaApuntes {
    data object Biblioteca : RutaApuntes
    data class Editor(val docId: String) : RutaApuntes
    data object Transferencia : RutaApuntes
    data object DiagnosticoLapiz : RutaApuntes
}

/**
 * Router principal de «Apuntes» (Papel Calmo 1:1):
 * Biblioteca ↔ Editor(docId) ↔ Transferencia ↔ DiagnosticoLapiz
 */
@Composable
fun AppApuntes(
    onActualizarBarrasSistema: (esOscuro: Boolean) -> Unit,
    onPedirPermisoNotificaciones: () -> Unit,
    registrarEscuchaTeclas: (((KeyEvent) -> Unit)?) -> Unit,
) {
    val contexto = LocalContext.current
    val bibliotecaVm: BibliotecaViewModel = viewModel()
    val transferenciaVm: TransferenciaViewModel = viewModel()

    var ruta by remember { mutableStateOf<RutaApuntes>(RutaApuntes.Biblioteca) }
    var docAbiertoId by remember { mutableStateOf("calc-1") }
    var modoTema by remember {
        mutableStateOf(
            ModoTema.desdeCodigo(
                Envio.prefs(contexto).getString(
                    TransferenciaViewModel.PREF_MODO_TEMA,
                    ModoTema.PAPEL_CALIDO.codigo,
                ),
            ),
        )
    }

    val oscuroSistema = isSystemInDarkTheme()
    val usarOscuro = when (modoTema) {
        ModoTema.PAPEL_CALIDO -> false
        ModoTema.NOCHE_MATE -> true
        ModoTema.SISTEMA -> oscuroSistema
    }

    LaunchedEffect(usarOscuro) {
        onActualizarBarrasSistema(usarOscuro)
    }

    BackHandler(enabled = ruta != RutaApuntes.Biblioteca) {
        ruta = when (ruta) {
            RutaApuntes.DiagnosticoLapiz -> RutaApuntes.Transferencia
            RutaApuntes.Transferencia -> RutaApuntes.Biblioteca
            is RutaApuntes.Editor -> RutaApuntes.Biblioteca
            RutaApuntes.Biblioteca -> RutaApuntes.Biblioteca
        }
    }

    TemaPapelCalmo(oscuro = usarOscuro) {
        when (val actual = ruta) {
            RutaApuntes.Biblioteca -> PantallaBiblioteca(
                viewModel = bibliotecaVm,
                onAbrirCuaderno = { id ->
                    docAbiertoId = id
                    ruta = RutaApuntes.Editor(id)
                },
                onNuevoCuaderno = {
                    docAbiertoId = "calc-1"
                    ruta = RutaApuntes.Editor("calc-1")
                },
                onAbrirTransferencia = {
                    ruta = RutaApuntes.Transferencia
                },
            )

            is RutaApuntes.Editor -> VistaPreviaEditorFase1(
                cuaderno = bibliotecaVm.cuadernoPorId(actual.docId),
                onVolverBiblioteca = { ruta = RutaApuntes.Biblioteca },
                onAbrirTransferencia = { ruta = RutaApuntes.Transferencia },
                onAlternarDocumento = {
                    val siguiente = if (actual.docId == "calc-1") "arqui-pdf" else "calc-1"
                    docAbiertoId = siguiente
                    ruta = RutaApuntes.Editor(siguiente)
                },
            )

            RutaApuntes.Transferencia -> PantallaTransferencia(
                viewModel = transferenciaVm,
                onVolver = { ruta = RutaApuntes.Biblioteca },
                onAbrirDiagnosticoLapiz = { ruta = RutaApuntes.DiagnosticoLapiz },
                onCambiarTema = { nuevoModo -> modoTema = nuevoModo },
                onPegarEnNotaAbierta = { _ ->
                    ruta = RutaApuntes.Editor(docAbiertoId)
                },
                onPedirPermisoNotificaciones = onPedirPermisoNotificaciones,
            )

            RutaApuntes.DiagnosticoLapiz -> PantallaDiagnosticoLapiz(
                onVolver = { ruta = RutaApuntes.Transferencia },
                registrarEscuchaTeclas = registrarEscuchaTeclas,
            )
        }
    }
}

/**
 * Vista de verificación visual de Fase 1 (`F1.3` + `F1.6`):
 * demuestra las cápsulas «Apple Glass» con desenfoque real de `26dp` (`Haze` + `RenderEffect`)
 * sobre una hoja cuadriculada «Papel Calmo» en Día y Noche.
 *
 * En Fase 3 (`F3.2`–`F3.4`) esta vista es reemplazada por `PantallaEditor.kt` + `VistaLienzo.kt` 120 Hz.
 */
@Composable
private fun VistaPreviaEditorFase1(
    cuaderno: CuadernoUi,
    onVolverBiblioteca: () -> Unit,
    onAbrirTransferencia: () -> Unit,
    onAlternarDocumento: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val hazeState = rememberHazeState()
    val interBack = remember { MutableInteractionSource() }
    val interSwap = remember { MutableInteractionSource() }
    val interSync = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        // Capa fuente del desenfoque real de 26dp: hoja cuadriculada debajo de las cápsulas
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = 56.dp, start = 20.dp, end = 20.dp, bottom = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 900.dp)
                    .fillMaxSize()
                    .sombraPapelCalmo(RoundedCornerShape(16.dp))
                    .background(c.paper),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Cuadrícula vectorial 28dp extendida hasta el borde superior para lucir el blur real
                    val paso = 28.dp.toPx()
                    var x = paso
                    while (x < size.width) {
                        drawLine(c.grid, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
                        x += paso
                    }
                    var y = paso
                    while (y < size.height) {
                        drawLine(c.grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                        y += paso
                    }

                    // Bandas de muestra debajo de las cápsulas superiores para evidenciar blur real de 26dp
                    drawRoundRect(
                        color = Color(0xFFF6D365).copy(alpha = if (c.esOscuro) 0.22f else 0.44f),
                        topLeft = Offset(56.dp.toPx(), 42.dp.toPx()),
                        size = Size(260.dp.toPx(), 24.dp.toPx()),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                    val curva = Path().apply {
                        moveTo(64.dp.toPx(), 130.dp.toPx())
                        quadraticTo(190.dp.toPx(), 96.dp.toPx(), 320.dp.toPx(), 134.dp.toPx())
                        quadraticTo(450.dp.toPx(), 170.dp.toPx(), 590.dp.toPx(), 118.dp.toPx())
                    }
                    drawPath(
                        path = curva,
                        color = c.accent,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawRoundRect(
                        color = c.coloresRapidos[3].copy(alpha = 0.85f),
                        topLeft = Offset(72.dp.toPx(), 184.dp.toPx()),
                        size = Size(320.dp.toPx(), 56.dp.toPx()),
                        cornerRadius = CornerRadius(8.dp.toPx()),
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                }

                // Contador de página minimalista (esquina inferior izquierda interna)
                TextoCalmo(
                    texto = "${cuaderno.paginaActual} / ${cuaderno.paginas}",
                    estilo = TipografiaPapelCalmo.subtitulo11(c.muted.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 14.dp, bottom = 10.dp),
                )
            }
        }

        // Isla Superior Izquierda Apple Glass (40dp, monocroma 1:1)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 14.dp, start = 14.dp)
                .height(40.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .applePressScale(interBack)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interBack,
                        indication = null,
                        onClick = onVolverBiblioteca,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Back, tint = c.ink, tamano = 16.dp)
            }

            Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))

            Row(
                modifier = Modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(cuaderno.color))
                TextoCalmo(
                    texto = cuaderno.titulo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium),
                    modifier = Modifier.widthIn(max = 165.dp),
                    maxLines = 1,
                )
                IconoCalmo(IconosPapelCalmo.ChevDown, tint = c.muted, tamano = 14.dp)
            }

            Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))

            Box(
                modifier = Modifier
                    .size(32.dp)
                    .applePressScale(interSwap)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interSwap,
                        indication = null,
                        onClick = onAlternarDocumento,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                IconoCalmo(IconosPapelCalmo.Swap, tint = c.muted, tamano = 14.dp)
            }
        }

        // Cápsula Superior Derecha Apple Glass (40dp silenciosa 1:1)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 14.dp, end = 14.dp)
                .height(40.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                IconoCalmo(IconosPapelCalmo.Undo, tint = c.ink.copy(alpha = 0.4f), tamano = 16.dp)
            }
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                IconoCalmo(IconosPapelCalmo.Redo, tint = c.ink.copy(alpha = 0.4f), tamano = 16.dp)
            }
            Box(modifier = Modifier.width(1.dp).height(16.dp).background(c.border))
            Box(modifier = Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                IconoCalmo(IconosPapelCalmo.Layers, tint = c.ink, tamano = 16.dp)
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .applePressScale(interSync)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interSync,
                        indication = null,
                        onClick = onAbrirTransferencia,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(c.verdePunto))
            }
        }

        // Micro-píldora inferior Apple Glass (36dp, SIN TEXTO, solo icono + punto de color)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp)
                .height(36.dp)
                .appleGlass(hazeState, CircleShape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconoCalmo(IconosPapelCalmo.Pen, tint = c.ink, tamano = 16.dp)
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(c.coloresRapidos.first()),
            )
        }
    }
}
