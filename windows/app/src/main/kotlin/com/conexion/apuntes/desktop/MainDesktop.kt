package com.conexion.apuntes.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.conexion.apuntes.desktop.entrada.AcumuladorDiagnosticoLapiz
import com.conexion.apuntes.desktop.entrada.DetectorModoDispositivo
import com.conexion.apuntes.desktop.entrada.PantallaDiagnosticoLapizWindows
import com.conexion.apuntes.desktop.entrada.PuenteWinInk
import com.conexion.apuntes.desktop.tema.ColoresMaterias
import com.conexion.apuntes.desktop.tema.IconoCalmo
import com.conexion.apuntes.desktop.tema.IconoVentanaPapelCalmo
import com.conexion.apuntes.desktop.tema.IconosPapelCalmo
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.desktop.tema.TemaPapelCalmo
import com.conexion.apuntes.desktop.tema.TextoCalmo
import com.conexion.apuntes.desktop.tema.TipografiaPapelCalmo
import com.conexion.apuntes.desktop.tema.appleGlass
import com.conexion.apuntes.desktop.tema.applePressScale
import com.conexion.apuntes.desktop.tema.sombraPapelCalmo
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.OrientacionPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.TamanoHojaPreset
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import java.awt.Dimension
import java.awt.Rectangle
import java.awt.Robot
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * Crea un [Documento] de demostración en `nucleo/` y ejecuta un round-trip completo
 * `.xopp` v4 en memoria para verificar la integración real `windows/` ↔ `nucleo/`.
 */
internal fun crearDocumentoPruebaNucleo(): Pair<Documento, Int> {
    val fondo = FondoPagina.Solido(
        colorArgb = 0xFFFAF8F4.toInt(),
        estilo = EstiloFondoSolido.GRAPH,
        config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
    )
    val pagina = Pagina.crear(TamanoHojaPreset.A4, OrientacionPagina.VERTICAL, fondo)
    val capa = pagina.capas[0]

    // Resaltado cálido sobre la parte superior de la hoja (pasa detrás de las cápsulas Apple Glass)
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.HIGHLIGHTER,
            colorArgb = 0x7FF6D365,
            anchoBase = 16f,
            puntos = floatArrayOf(78f, 118f, 340f, 118f),
        ),
    )

    // Curva caligráfica de muestra en Azul Apple
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 2.26f,
            puntos = floatArrayOf(
                84f, 190f, 118f, 160f, 152f, 186f, 188f, 152f, 224f, 184f,
                266f, 164f, 304f, 182f, 348f, 158f, 390f, 180f, 440f, 166f,
            ),
        ),
    )

    // Trazo en tinta carbón (recolorea a tinta clara en Noche Mate)
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(
                84f, 250f, 140f, 246f, 196f, 252f, 258f, 244f, 320f, 250f, 386f, 248f,
            ),
        ),
    )

    // Trazo acento rojo suave y verde esmeralda para comprobar contraste sobre cuadrícula y blur
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFFD9383A.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(
                84f, 316f, 130f, 304f, 175f, 324f, 230f, 302f, 280f, 318f,
            ),
        ),
    )
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF2A8C55.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(
                310f, 316f, 360f, 302f, 412f, 320f, 468f, 305f, 512f, 316f,
            ),
        ),
    )

    // Ondas en la zona inferior para evidenciar el blur de 26dp detrás de la barra flotante
    capa.elementos.add(
        ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 2.26f,
            puntos = floatArrayOf(
                110f, 690f, 175f, 665f, 240f, 705f, 310f, 670f, 385f, 705f, 460f, 675f,
            ),
        ),
    )

    val original = Documento(
        docId = "win_w1_demo",
        titulo = "Cálculo II · Integrales",
        materiaCorta = "calc",
        paginas = mutableListOf(pagina),
    )

    // Round-trip real con CodecXopp de nucleo/
    val bytes = ByteArrayOutputStream().use { baos ->
        CodecXopp.escribir(original, baos)
        baos.toByteArray()
    }
    val recargado = CodecXopp.leer(
        input = ByteArrayInputStream(bytes),
        docId = original.docId,
        tituloPorDefecto = original.titulo,
        materiaCorta = original.materiaCorta,
    )
    return recargado to bytes.size
}

fun main(args: Array<String>) {
    val smokeMs = args.firstOrNull { it.startsWith("--smoke-test-ms=") }
        ?.substringAfter("=")
        ?.toLongOrNull()
    val capturaDir = args.firstOrNull { it.startsWith("--captura-dir=") }
        ?.substringAfter("=")
        ?.takeIf { it.isNotBlank() }
        ?.let { File(it) }
    val vistaInicial = args.firstOrNull { it.startsWith("--vista=") }
        ?.substringAfter("=")
        ?.lowercase()
        ?: "diagnostico"

    application {
        val windowState = rememberWindowState(
            size = DpSize(1280.dp, 820.dp),
            position = WindowPosition(Alignment.Center),
        )
        var esOscuro by remember { mutableStateOf(false) }
        var mostrarDiagnostico by remember { mutableStateOf(vistaInicial != "w1") }

        val puenteWinInk = remember { PuenteWinInk() }
        val detectorModo = remember {
            DetectorModoDispositivo(
                proveedorSlateMode = { puenteWinInk.obtenerSlateModeRaw() },
                proveedorTactilIntegrada = { puenteWinInk.tienePantallaTactilIntegrada() },
                proveedorDigitizerCaps = { puenteWinInk.obtenerDigitizerCaps() },
                proveedorMaxTouches = { puenteWinInk.obtenerMaxTouches() },
            )
        }
        val estadoModo by detectorModo.estado.collectAsState()
        var hookInstalado by remember { mutableStateOf(false) }
        var dpiVentana by remember { mutableStateOf(96) }
        var tickRender by remember { mutableStateOf(0L) }
        val acumuladorDiagnostico = remember {
            AcumuladorDiagnosticoLapiz(escalaDpiProveedor = { dpiVentana / 96f })
        }

        Window(
            onCloseRequest = {
                puenteWinInk.desinstalar()
                exitApplication()
            },
            title = "Apuntes — Papel Calmo",
            icon = IconoVentanaPapelCalmo,
            state = windowState,
        ) {
            window.minimumSize = Dimension(960, 620)

            // Instalar hook nativo WM_POINTER + SlateMode sobre ComposeWindow y su SkiaLayer
            DisposableEffect(window) {
                onDispose {
                    puenteWinInk.desinstalar()
                }
            }

            LaunchedEffect(window) {
                // Esperar a que la ventana sea displayable para obtener HWND real vía JAWT
                repeat(20) {
                    if (!hookInstalado && window.isDisplayable) {
                        val ok = puenteWinInk.instalarEnVentana(window)
                        if (ok) {
                            hookInstalado = true
                            dpiVentana = puenteWinInk.obtenerDpiVentana()
                            detectorModo.refrescarDesdeSistema()
                            return@repeat
                        }
                    }
                    delay(50L)
                }

                // Bucle de drenado sincronizado al frame para telemetría/tinta sin latencia
                while (true) {
                    withFrameNanos { }
                    if (puenteWinInk.consumirCambioSlateMode()) {
                        val nuevo = detectorModo.refrescarDesdeSistema()
                        acumuladorDiagnostico.registrarCambioSlateMode(nuevo.slateModeSistema)
                        tickRender++
                    }
                    val lote = puenteWinInk.drenarEventos()
                    if (lote.isNotEmpty()) {
                        acumuladorDiagnostico.procesarLote(lote)
                        tickRender++
                    }
                }
            }

            if (smokeMs != null) {
                LaunchedEffect(Unit) {
                    delay((smokeMs / 2L).coerceAtLeast(700L))
                    if (capturaDir != null) {
                        capturarVentana(window, File(capturaDir, "w2_diagnostico_dia.png"))
                    }
                    esOscuro = true
                    delay((smokeMs / 2L).coerceAtLeast(700L))
                    if (capturaDir != null) {
                        capturarVentana(window, File(capturaDir, "w2_diagnostico_noche.png"))
                    }
                    puenteWinInk.desinstalar()
                    exitApplication()
                }
            }

            TemaPapelCalmo(oscuro = esOscuro) {
                if (mostrarDiagnostico) {
                    PantallaDiagnosticoLapizWindows(
                        acumulador = acumuladorDiagnostico,
                        tickRender = tickRender,
                        estadoCarga = puenteWinInk.estadoCarga,
                        hookInstalado = hookInstalado,
                        dpiVentana = dpiVentana,
                        estadoModo = estadoModo,
                        esOscuro = esOscuro,
                        onCambiarPreferenciaModo = { detectorModo.cambiarPreferencia(it) },
                        onAlternarTema = { esOscuro = !esOscuro },
                        onCambiarAVistaW1 = { mostrarDiagnostico = false },
                        onLimpiar = {
                            acumuladorDiagnostico.limpiar()
                            tickRender++
                        },
                    )
                } else {
                    VistaVerificacionPapelCalmo(
                        esOscuro = esOscuro,
                        onAlternarTema = { esOscuro = !esOscuro },
                        onAbrirDiagnostico = { mostrarDiagnostico = true },
                    )
                }
            }
        }
    }
}

private fun capturarVentana(window: java.awt.Window, destino: File) {
    try {
        destino.parentFile?.mkdirs()
        val bounds: Rectangle = window.bounds
        val img = Robot().createScreenCapture(bounds)
        ImageIO.write(img, "png", destino)
    } catch (_: Throwable) {
        // Best-effort en entornos sin Robot/display interactivo.
    }
}

@Composable
fun VistaVerificacionPapelCalmo(
    esOscuro: Boolean,
    onAlternarTema: () -> Unit,
    onAbrirDiagnostico: () -> Unit = {},
) {
    val c = LocalPapelCalmo.current
    val hazeState = remember { HazeState() }
    val (documento, bytesXopp) = remember { crearDocumentoPruebaNucleo() }
    var herramientaActiva by remember { mutableStateOf(0) }
    var colorActivoIdx by remember { mutableStateOf(0) }
    var barraFijada by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        // Capa fuente de Haze: hoja cuadriculada + trazos del Documento cargado desde nucleo/
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState)
                .padding(
                    top = if (barraFijada) 128.dp else 56.dp,
                    bottom = 26.dp,
                    start = 32.dp,
                    end = 32.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val pagina = documento.paginas.first()
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(pagina.width / pagina.height)
                    .widthIn(max = 860.dp)
                    .sombraPapelCalmo(RoundedCornerShape(16.dp))
                    .background(c.paper),
            ) {
                HojaCuadriculadaPreview(
                    pagina = pagina,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Isla superior izquierda (1:1 ESPECIFICACION_DISENO.md §2.2)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 16.dp, start = 16.dp)
                .height(46.dp)
                .appleGlass(hazeState = hazeState, shape = CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BotonCircularGlass(
                icono = IconosPapelCalmo.Back,
                tint = c.ink,
                onClick = onAbrirDiagnostico,
            )
            DivisorVerticalGlass()
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .clickable { }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(ColoresMaterias.colorDe(documento.materiaCorta)),
                )
                TextoCalmo(
                    texto = documento.titulo,
                    estilo = TipografiaPapelCalmo.cuerpo12(c.ink, androidx.compose.ui.text.font.FontWeight.Medium),
                    maxLines = 1,
                )
                IconoCalmo(icono = IconosPapelCalmo.ChevDown, tint = c.muted, tamano = 15.dp)
            }
        }

        // Cápsula superior derecha: Undo / Redo / Capas / Sync + Toggle Día/Noche
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = 16.dp)
                .height(46.dp)
                .appleGlass(hazeState = hazeState, shape = CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            BotonCircularGlass(icono = IconosPapelCalmo.Undo, tint = c.ink, onClick = {})
            BotonCircularGlass(icono = IconosPapelCalmo.Redo, tint = c.muted, onClick = {})
            DivisorVerticalGlass()
            BotonCircularGlass(icono = IconosPapelCalmo.Layers, tint = c.ink, onClick = {})
            DivisorVerticalGlass()

            // Selector Día / Noche para verificación visual instantánea en W1.5
            val interaccionTema = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .applePressScale(interaccionTema)
                    .clip(CircleShape)
                    .background(c.accentSoft)
                    .clickable(interactionSource = interaccionTema, indication = null, onClick = onAlternarTema)
                    .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconoCalmo(
                    icono = if (esOscuro) IconosPapelCalmo.Moon else IconosPapelCalmo.Sun,
                    tint = c.accent,
                    tamano = 15.dp,
                )
                TextoCalmo(
                    texto = if (esOscuro) "Noche Mate" else "Papel Cálido",
                    estilo = TipografiaPapelCalmo.subtitulo11(
                        c.accent,
                        androidx.compose.ui.text.font.FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }

            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(c.verdePunto),
            )
        }

        // Cápsula de herramientas flotante Apple Glass (26dp blur real Skiko sobre la hoja cuadriculada)
        val alineacionBarra = if (barraFijada) Alignment.TopCenter else Alignment.BottomCenter
        val paddingBarra = if (barraFijada) Modifier.padding(top = 72.dp) else Modifier.padding(bottom = 22.dp)
        Row(
            modifier = Modifier
                .align(alineacionBarra)
                .then(paddingBarra)
                .height(54.dp)
                .appleGlass(hazeState = hazeState, shape = CircleShape)
                .padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val herramientas = listOf(
                IconosPapelCalmo.Pen,
                IconosPapelCalmo.Highlighter,
                IconosPapelCalmo.Eraser,
                IconosPapelCalmo.Lasso,
                IconosPapelCalmo.Ruler,
                IconosPapelCalmo.Shapes,
                IconosPapelCalmo.VSpace,
                IconosPapelCalmo.Plus,
            )
            herramientas.forEachIndexed { idx, icono ->
                val activa = herramientaActiva == idx
                val interaccion = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .applePressScale(interaccion)
                        .clip(CircleShape)
                        .background(if (activa) c.accentSoft else Color.Transparent)
                        .clickable(interactionSource = interaccion, indication = null) {
                            herramientaActiva = idx
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    IconoCalmo(
                        icono = icono,
                        tint = if (activa) c.accent else c.ink,
                        tamano = 19.dp,
                    )
                }
            }

            DivisorVerticalGlass(altura = 22.dp)

            c.coloresRapidos.forEachIndexed { idx, color ->
                val seleccionado = colorActivoIdx == idx
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .then(
                            if (seleccionado) Modifier.border(2.dp, c.accent, CircleShape) else Modifier,
                        )
                        .clickable { colorActivoIdx = idx },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(0.5.dp, c.border, CircleShape),
                    )
                }
            }

            DivisorVerticalGlass(altura = 22.dp)

            BotonCircularGlass(
                icono = IconosPapelCalmo.Pin,
                tint = if (barraFijada) c.accent else c.muted,
                fondo = if (barraFijada) c.accentSoft else Color.Transparent,
                onClick = { barraFijada = !barraFijada },
            )
        }

        // Contador de página + verificación live de nucleo/ (esquina inferior izquierda)
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 16.dp, start = 18.dp)
                .height(34.dp)
                .appleGlass(hazeState = hazeState, shape = CircleShape, elevacion = 8.dp)
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextoCalmo(
                texto = "1 / ${documento.cantidadPaginas}",
                estilo = TipografiaPapelCalmo.subtitulo11(c.ink, androidx.compose.ui.text.font.FontWeight.Medium),
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(12.dp)
                    .background(c.border),
            )
            TextoCalmo(
                texto = "nucleo/.xopp v4 · ${documento.totalTrazos()} trazos · $bytesXopp B",
                estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
            )
        }
    }
}

@Composable
private fun BotonCircularGlass(
    icono: ImageVector,
    tint: Color,
    fondo: Color = Color.Transparent,
    onClick: () -> Unit,
) {
    val interaccion = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(36.dp)
            .applePressScale(interaccion)
            .clip(CircleShape)
            .background(fondo)
            .clickable(interactionSource = interaccion, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        IconoCalmo(icono = icono, tint = tint, tamano = 17.dp)
    }
}

@Composable
private fun DivisorVerticalGlass(altura: androidx.compose.ui.unit.Dp = 18.dp) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .width(1.dp)
            .height(altura)
            .background(c.border),
    )
}

/**
 * Renderizado vectorial nítido de la hoja cuadriculada + trazos del [Pagina] de `nucleo/`.
 * En Fase W3 será reemplazado por el motor completo por teselas `LienzoDesktop` + `MotorTrazoSkia`.
 */
@Composable
private fun HojaCuadriculadaPreview(
    pagina: Pagina,
    modifier: Modifier = Modifier,
) {
    val c = LocalPapelCalmo.current
    Canvas(modifier = modifier) {
        val sx = size.width / pagina.width
        val sy = size.height / pagina.height
        val escala = minOf(sx, sy)

        // Cuadrícula estándar Xournal++ (5 mm = 14.1732 pt)
        val pasoPt = (5.0 * ConstantesXopp.PT_POR_MM).toFloat()
        val gridPx = 1f
        var xPt = pasoPt
        var idxX = 1
        while (xPt < pagina.width) {
            val x = xPt * sx
            val esNegrita = idxX % 5 == 0
            drawLine(
                color = if (esNegrita) c.grid else c.grid.copy(alpha = 0.65f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (esNegrita) gridPx * 1.35f else gridPx,
            )
            xPt += pasoPt
            idxX++
        }
        var yPt = pasoPt
        var idxY = 1
        while (yPt < pagina.height) {
            val y = yPt * sy
            val esNegrita = idxY % 5 == 0
            drawLine(
                color = if (esNegrita) c.grid else c.grid.copy(alpha = 0.65f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = if (esNegrita) gridPx * 1.35f else gridPx,
            )
            yPt += pasoPt
            idxY++
        }

        // Línea vertical de margen sutil
        drawLine(
            color = c.margin.copy(alpha = 0.55f),
            start = Offset(72f * sx, 0f),
            end = Offset(72f * sx, size.height),
            strokeWidth = 1.2f,
        )

        // Trazos cargados desde nucleo/ (recolorando tinta oscura en Noche Mate sin tocar el modelo)
        for (capa in pagina.capas) {
            if (!capa.visible) continue
            for (el in capa.elementos) {
                if (el is ElementoPagina.Trazo && el.numPuntos >= 2) {
                    val path = Path().apply {
                        moveTo(el.x(0) * sx, el.y(0) * sy)
                        for (i in 1 until el.numPuntos) {
                            val px = el.x(i - 1) * sx
                            val py = el.y(i - 1) * sy
                            val cx = el.x(i) * sx
                            val cy = el.y(i) * sy
                            quadraticTo(px, py, (px + cx) * 0.5f, (py + cy) * 0.5f)
                        }
                        lineTo(el.x(el.numPuntos - 1) * sx, el.y(el.numPuntos - 1) * sy)
                    }
                    val colorBase = Color(el.colorArgb)
                    val colorFinal = if (c.esOscuro && el.tool == HerramientaTrazo.PEN && el.colorArgb == 0xFF1D1F24.toInt()) {
                        c.ink
                    } else if (c.esOscuro && el.tool == HerramientaTrazo.PEN && el.colorArgb == 0xFF007AFF.toInt()) {
                        c.accent
                    } else {
                        colorBase
                    }
                    drawPath(
                        path = path,
                        color = colorFinal,
                        style = Stroke(
                            width = (el.anchoBase * escala).coerceAtLeast(1.5f),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
            }
        }
    }
}
