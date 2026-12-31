package com.conexion.apuntes.ui.diagnostico

import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.os.Build
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.conexion.apuntes.Portapapeles
import com.conexion.apuntes.ui.tema.IconoCalmo
import com.conexion.apuntes.ui.tema.IconosPapelCalmo
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import com.conexion.apuntes.ui.tema.TextoCalmo
import com.conexion.apuntes.ui.tema.TipografiaPapelCalmo
import com.conexion.apuntes.ui.tema.applePressScale
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt

private const val TAG_DIAG_LAPIZ = "ApuntesDiagLapiz"

/**
 * Pantalla de diagnóstico crudo de entrada táctil / lápiz activo (`MotionEvent` + `KeyEvent`),
 * diseñada para calibración empírica (`F3.1`) usando únicamente APIs estándar de Android.
 *
 * Separa estrictamente métricas de `STYLUS`/`ERASER` respecto a `FINGER` (palma) para evitar
 * contaminar rango de presión, inclinación o Hz al probar rechazo de palma.
 */
@Composable
fun PantallaDiagnosticoLapiz(
    onVolver: () -> Unit,
    registrarEscuchaTeclas: (((KeyEvent) -> Unit)?) -> Unit,
) {
    val c = LocalPapelCalmo.current
    val contexto = LocalContext.current
    val densidad = remember(contexto) { contexto.resources.displayMetrics.density }
    val hzPantalla = remember(contexto) { consultarHzPantalla(contexto) }

    var toolTypeTxt by remember { mutableStateOf("—") }
    var actionTxt by remember { mutableStateOf("Esperando entrada…") }
    var presionActual by remember { mutableFloatStateOf(0f) }
    var stylusPresionMin by remember { mutableFloatStateOf(Float.POSITIVE_INFINITY) }
    var stylusPresionMax by remember { mutableFloatStateOf(0f) }
    val muestrasPresionStylus = remember { ArrayList<Float>(1024) }
    var tiltRad by remember { mutableFloatStateOf(0f) }
    var tiltMaxDeg by remember { mutableFloatStateOf(0f) }
    var orientationRad by remember { mutableFloatStateOf(0f) }
    var hoverDetectado by remember { mutableStateOf(false) }
    var distanciaHoverMax by remember { mutableFloatStateOf(0f) }
    var buttonStateTxt by remember { mutableStateOf("0") }
    val botonesVistos = remember { LinkedHashSet<String>() }
    val dispositivosStylus = remember { LinkedHashSet<String>() }
    var ultimoHistorySize by remember { mutableIntStateOf(0) }
    var maxHistorySize by remember { mutableIntStateOf(0) }
    var hzEfectivo by remember { mutableFloatStateOf(0f) }
    var hzPico by remember { mutableFloatStateOf(0f) }
    var palmTouchMajorMaxPx by remember { mutableFloatStateOf(0f) }
    var dedosSimultaneosConLapiz by remember { mutableIntStateOf(0) }
    var totalEventos by remember { mutableIntStateOf(0) }
    var totalEventosStylus by remember { mutableIntStateOf(0) }
    var ultimaTeclaTxt by remember { mutableStateOf("Ninguna") }
    val teclasVistas = remember { ArrayList<String>() }
    val registros = remember { mutableStateListOf<String>() }
    var vistaTactilRef by remember { mutableStateOf<VistaSensorLapiz?>(null) }

    fun anexarRegistro(linea: String) {
        registros.add(0, linea)
        if (registros.size > 180) {
            registros.removeAt(registros.lastIndex)
        }
    }

    fun generarReporte(): String {
        val minStr = if (stylusPresionMin.isFinite()) String.format(Locale.US, "%.4f", stylusPresionMin) else "—"
        val ordenadas = muestrasPresionStylus.sorted()
        fun percentil(p: Float): String {
            if (ordenadas.isEmpty()) return "—"
            val idx = ((ordenadas.size - 1) * p).roundToInt().coerceIn(0, ordenadas.lastIndex)
            return String.format(Locale.US, "%.4f", ordenadas[idx])
        }
        val palmDp = if (densidad > 0f) palmTouchMajorMaxPx / densidad else 0f
        return buildString {
            appendLine("=== DIAGNÓSTICO LÁPIZ / ENTRADA (PAPEL CALMO F3.1) ===")
            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("Pantalla activa: ${hzPantalla.roundToInt()} Hz · density=${String.format(Locale.US, "%.2f", densidad)}")
            appendLine("Dispositivos stylus detectados: ${if (dispositivosStylus.isEmpty()) "ninguno" else dispositivosStylus.joinToString(", ")}")
            appendLine("Último toolType: $toolTypeTxt (eventos stylus=$totalEventosStylus / total=$totalEventos)")
            appendLine("Stylus pressure act / min / max: ${String.format(Locale.US, "%.4f", presionActual)} / $minStr / ${String.format(Locale.US, "%.4f", stylusPresionMax)}")
            appendLine("Stylus pressure percentiles (n=${ordenadas.size}): p10=${percentil(0.10f)} p25=${percentil(0.25f)} p50=${percentil(0.50f)} p75=${percentil(0.75f)} p90=${percentil(0.90f)} p98=${percentil(0.98f)}")
            appendLine("Stylus tilt act (rad) / max (deg): ${String.format(Locale.US, "%.4f", tiltRad)} / ${String.format(Locale.US, "%.1f°", tiltMaxDeg)} · orientation=${String.format(Locale.US, "%.4f", orientationRad)} rad")
            appendLine("Hover stylus detectado: $hoverDetectado (max AXIS_DISTANCE=${String.format(Locale.US, "%.3f", distanciaHoverMax)})")
            appendLine("Stylus Hz actual / pico: ${hzEfectivo.roundToInt()} / ${hzPico.roundToInt()} Hz · historySize act/max: $ultimoHistorySize / $maxHistorySize")
            appendLine("Botones MotionEvent vistos: ${if (botonesVistos.isEmpty()) "ninguno (0)" else botonesVistos.joinToString(", ")} · último=$buttonStateTxt")
            appendLine("KeyEvents vistos (${teclasVistas.size}): ${if (teclasVistas.isEmpty()) "ninguno" else teclasVistas.takeLast(12).joinToString(" | ")}")
            appendLine("Palma/Dedo touchMajor max: ${String.format(Locale.US, "%.1f px (%.1f dp)", palmTouchMajorMaxPx, palmDp)} · dedos simultáneos con stylus: $dedosSimultaneosConLapiz")
            appendLine("--- Últimos eventos (reciente -> antiguo) ---")
            registros.take(60).forEach { appendLine(it) }
        }
    }

    fun volcarALogcat(motivo: String) {
        Log.i(TAG_DIAG_LAPIZ, "=== SNAPSHOT [$motivo] ===")
        generarReporte().lines().forEach { linea ->
            if (linea.isNotBlank()) Log.i(TAG_DIAG_LAPIZ, linea)
        }
    }

    DisposableEffect(Unit) {
        registrarEscuchaTeclas { keyEvent ->
            val accion = when (keyEvent.action) {
                KeyEvent.ACTION_DOWN -> "KEY_DOWN"
                KeyEvent.ACTION_UP -> "KEY_UP"
                else -> "KEY_${keyEvent.action}"
            }
            val codigo = KeyEvent.keyCodeToString(keyEvent.keyCode)
            val disp = keyEvent.device?.name ?: "desconocido"
            val src = "0x${keyEvent.source.toString(16)}"
            val linea = "$accion $codigo (${keyEvent.keyCode}) scan=${keyEvent.scanCode} rep=${keyEvent.repeatCount} src=$src dev=$disp"
            ultimaTeclaTxt = "$accion · $codigo"
            teclasVistas.add(linea)
            if (teclasVistas.size > 40) teclasVistas.removeAt(0)
            anexarRegistro(linea)
            Log.i(TAG_DIAG_LAPIZ, "KEYEVENT: $linea")
        }
        onDispose {
            registrarEscuchaTeclas(null)
        }
    }

    fun limpiar() {
        toolTypeTxt = "—"
        actionTxt = "Esperando entrada…"
        presionActual = 0f
        stylusPresionMin = Float.POSITIVE_INFINITY
        stylusPresionMax = 0f
        muestrasPresionStylus.clear()
        tiltRad = 0f
        tiltMaxDeg = 0f
        orientationRad = 0f
        hoverDetectado = false
        distanciaHoverMax = 0f
        buttonStateTxt = "0"
        botonesVistos.clear()
        dispositivosStylus.clear()
        ultimoHistorySize = 0
        maxHistorySize = 0
        hzEfectivo = 0f
        hzPico = 0f
        palmTouchMajorMaxPx = 0f
        dedosSimultaneosConLapiz = 0
        totalEventos = 0
        totalEventosStylus = 0
        ultimaTeclaTxt = "Ninguna"
        teclasVistas.clear()
        registros.clear()
        vistaTactilRef?.limpiarTrazo()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        // Cabecera estilo Papel Calmo
        Column(modifier = Modifier.fillMaxWidth().background(c.sidebar).statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    val interBack = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .applePressScale(interBack)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = interBack,
                                indication = null,
                                onClick = onVolver,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconoCalmo(IconosPapelCalmo.Back, tint = c.ink, tamano = 16.dp)
                    }
                    Column {
                        TextoCalmo(
                            texto = "Diagnóstico de Lápiz Activo (F3.1)",
                            estilo = TipografiaPapelCalmo.titulo14(c.ink),
                            maxLines = 1,
                        )
                        TextoCalmo(
                            texto = "Pantalla ${hzPantalla.roundToInt()} Hz · Presión, inclinación, hover, Hz, palma y botón",
                            estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                            maxLines = 1,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val interLimpiar = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .applePressScale(interLimpiar)
                            .clip(CircleShape)
                            .background(c.paperAlt)
                            .border(1.dp, c.border, CircleShape)
                            .clickable(
                                interactionSource = interLimpiar,
                                indication = null,
                                onClick = ::limpiar,
                            )
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        TextoCalmo("Limpiar", TipografiaPapelCalmo.cuerpo12(c.ink))
                    }

                    val interCopiar = remember { MutableInteractionSource() }
                    Box(
                        modifier = Modifier
                            .applePressScale(interCopiar)
                            .clip(CircleShape)
                            .background(c.accent)
                            .clickable(
                                interactionSource = interCopiar,
                                indication = null,
                                onClick = {
                                    val rep = generarReporte()
                                    Portapapeles.escribirEnElSistema(contexto, rep)
                                    volcarALogcat("COPIAR_REPORTE")
                                    Toast.makeText(
                                        contexto,
                                        "Reporte copiado y volcado a ADB",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        TextoCalmo(
                            "Copiar reporte",
                            TipografiaPapelCalmo.cuerpo12(Color.White, FontWeight.Medium),
                        )
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(c.border))
        }

        // Contenido responsivo: área táctil + telemetría y log
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(16.dp),
        ) {
            val esHorizontal = maxWidth >= maxHeight && maxWidth >= 720.dp
            val areaTactil: @Composable (Modifier) -> Unit = { mod ->
                Box(
                    modifier = mod
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.paper)
                        .border(1.dp, c.border, RoundedCornerShape(16.dp)),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VistaSensorLapiz(ctx).also { vista ->
                                vistaTactilRef = vista
                                vista.actualizarColores(
                                    fondo = c.paper.toArgb(),
                                    cuadricula = c.grid.toArgb(),
                                    trazo = c.accent.toArgb(),
                                )
                                vista.alRecibirEvento = { muestra ->
                                    toolTypeTxt = muestra.toolType
                                    actionTxt = muestra.action
                                    totalEventos += 1

                                    if (muestra.esStylus) {
                                        totalEventosStylus += 1
                                        if (muestra.deviceName.isNotBlank()) {
                                            dispositivosStylus.add(muestra.deviceName)
                                        }
                                        if (muestra.esHover) {
                                            hoverDetectado = true
                                            if (muestra.distanciaHover > distanciaHoverMax) {
                                                distanciaHoverMax = muestra.distanciaHover
                                            }
                                        } else {
                                            presionActual = muestra.pressure
                                            for (pHist in muestra.presionesLote) {
                                                if (pHist > 0f) {
                                                    if (pHist < stylusPresionMin) stylusPresionMin = pHist
                                                    if (pHist > stylusPresionMax) stylusPresionMax = pHist
                                                    if (muestrasPresionStylus.size < 4000) {
                                                        muestrasPresionStylus.add(pHist)
                                                    }
                                                }
                                            }
                                            tiltRad = muestra.tilt
                                            val deg = (muestra.tilt * 180.0 / PI).toFloat()
                                            if (deg > tiltMaxDeg) tiltMaxDeg = deg
                                            orientationRad = muestra.orientation
                                            ultimoHistorySize = muestra.historySize
                                            if (muestra.historySize > maxHistorySize) {
                                                maxHistorySize = muestra.historySize
                                            }
                                            if (muestra.hz > 0f) {
                                                hzEfectivo = muestra.hz
                                                if (muestra.hz > hzPico) hzPico = muestra.hz
                                            }
                                            if (muestra.dedosSimultaneos > dedosSimultaneosConLapiz) {
                                                dedosSimultaneosConLapiz = muestra.dedosSimultaneos
                                            }
                                        }
                                        if (muestra.palmTouchMajorPx > palmTouchMajorMaxPx) {
                                            palmTouchMajorMaxPx = muestra.palmTouchMajorPx
                                        }
                                    } else if (muestra.palmTouchMajorPx > palmTouchMajorMaxPx) {
                                        palmTouchMajorMaxPx = muestra.palmTouchMajorPx
                                    }

                                    if (muestra.buttonState != "0") {
                                        buttonStateTxt = muestra.buttonState
                                        botonesVistos.add(muestra.buttonState)
                                        Log.i(TAG_DIAG_LAPIZ, "BUTTON: ${muestra.resumenLinea}")
                                    }

                                    anexarRegistro(muestra.resumenLinea)

                                    if (muestra.esStylus && muestra.esFinTrazo) {
                                        volcarALogcat("STYLUS_UP")
                                    }
                                }
                            }
                        },
                        update = { vista ->
                            vista.actualizarColores(
                                fondo = c.paper.toArgb(),
                                cuadricula = c.grid.toArgb(),
                                trazo = c.accent.toArgb(),
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    TextoCalmo(
                        texto = "Traza suave→fuerte, inclina el lápiz, apoya la palma y haz doble toque en el lápiz · $actionTxt",
                        estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp),
                    )
                }
            }

            val panelDatos: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    modifier = mod,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Tarjeta de telemetría en vivo
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.card)
                            .border(1.dp, c.border, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TextoCalmo(
                            "TELEMETRÍA EN VIVO (STYLUS)",
                            TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                        )
                        val minTxt = if (stylusPresionMin.isFinite()) {
                            String.format(Locale.US, "%.4f", stylusPresionMin)
                        } else {
                            "—"
                        }
                        val palmDp = if (densidad > 0f) palmTouchMajorMaxPx / densidad else 0f
                        FilaMetrica("toolType / pantalla", "$toolTypeTxt · ${hzPantalla.roundToInt()} Hz")
                        FilaMetrica(
                            "pressure (act / min / max)",
                            "${String.format(Locale.US, "%.3f", presionActual)} / $minTxt / ${String.format(Locale.US, "%.3f", stylusPresionMax)}",
                        )
                        FilaMetrica(
                            "TILT max / ORIENTATION",
                            "${String.format(Locale.US, "%.1f°", tiltMaxDeg)} · ${String.format(Locale.US, "%.2f", orientationRad)} rad",
                        )
                        FilaMetrica(
                            "Hz act / pico (hist max)",
                            "${hzEfectivo.roundToInt()} / ${hzPico.roundToInt()} Hz (h=$maxHistorySize)",
                        )
                        FilaMetrica(
                            "Hover / Palma max",
                            "${if (hoverDetectado) "Sí" else "No"} · ${String.format(Locale.US, "%.1f dp", palmDp)}",
                        )
                        FilaMetrica("Botón stylus", if (botonesVistos.isEmpty()) "0" else botonesVistos.joinToString(", "))
                        FilaMetrica("Último KeyEvent", ultimaTeclaTxt)
                    }

                    // Log crudo desplazable
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(c.card)
                            .border(1.dp, c.border, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextoCalmo(
                                "REGISTRO DE EVENTOS",
                                TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                            )
                            TextoCalmo(
                                "$totalEventosStylus st / $totalEventos tot",
                                TipografiaPapelCalmo.badge10(c.muted),
                            )
                        }
                        val estiloMono = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            color = c.ink,
                        )
                        if (registros.isEmpty()) {
                            TextoCalmo(
                                "Prueba: (1) trazo suave a fuerte, (2) inclinar lápiz, (3) apoyar palma al escribir, (4) doble toque / botón del lápiz.",
                                TipografiaPapelCalmo.subtitulo11(c.muted),
                            )
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(registros) { linea ->
                                    TextoCalmo(linea, estiloMono, maxLines = 2)
                                }
                            }
                        }
                    }
                }
            }

            if (esHorizontal) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    areaTactil(Modifier.weight(1.25f).fillMaxHeight())
                    panelDatos(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    areaTactil(Modifier.fillMaxWidth().weight(1f))
                    panelDatos(Modifier.fillMaxWidth().weight(1.1f))
                }
            }
        }
    }
}

private fun consultarHzPantalla(contexto: Context): Float = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        contexto.display?.mode?.refreshRate ?: 60f
    } else {
        60f
    }
} catch (_: Throwable) {
    60f
}

@Composable
private fun FilaMetrica(etiqueta: String, valor: String) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.subtitulo11(c.muted))
        Spacer(Modifier.width(8.dp))
        TextoCalmo(valor, TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.Medium), maxLines = 1)
    }
}

private data class MuestraEntrada(
    val toolType: String,
    val esStylus: Boolean,
    val esHover: Boolean,
    val esFinTrazo: Boolean,
    val action: String,
    val deviceName: String,
    val pressure: Float,
    val presionesLote: FloatArray,
    val tilt: Float,
    val orientation: Float,
    val distanciaHover: Float,
    val buttonState: String,
    val historySize: Int,
    val hz: Float,
    val palmTouchMajorPx: Float,
    val dedosSimultaneos: Int,
    val resumenLinea: String,
)

private class VistaSensorLapiz(context: Context) : View(context) {

    var alRecibirEvento: ((MuestraEntrada) -> Unit)? = null

    private var colorFondo = 0xFFFAF8F4.toInt()
    private val paintGrid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE4E0D8.toInt()
        strokeWidth = 1.5f
    }
    private val paintTrazo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF007AFF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 4.5f
    }
    private val ruta = AndroidPath()
    private var ventanaInicioMs = 0L
    private var muestrasEnVentana = 0
    private var ultimoHz = 0f

    fun actualizarColores(fondo: Int, cuadricula: Int, trazo: Int) {
        colorFondo = fondo
        paintGrid.color = cuadricula
        paintTrazo.color = trazo
        invalidate()
    }

    fun limpiarTrazo() {
        ruta.reset()
        ventanaInicioMs = 0L
        muestrasEnVentana = 0
        ultimoHz = 0f
        invalidate()
    }

    override fun onDraw(canvas: AndroidCanvas) {
        super.onDraw(canvas)
        canvas.drawColor(colorFondo)
        val paso = (28f * resources.displayMetrics.density).coerceAtLeast(24f)
        var x = paso
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), paintGrid)
            x += paso
        }
        var y = paso
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, paintGrid)
            y += paso
        }
        canvas.drawPath(ruta, paintTrazo)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        procesar(event, esHover = true)
        return super.onGenericMotionEvent(event)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val stylusIdx = buscarIndiceStylus(event)
        val idx = if (stylusIdx >= 0) stylusIdx else event.actionIndex
        val esStylus = esToolStylus(event.getToolType(idx))

        if (esStylus) {
            requestUnbufferedDispatch(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    ruta.moveTo(event.getX(idx), event.getY(idx))
                    ventanaInicioMs = event.eventTime
                    muestrasEnVentana = 1
                }
                MotionEvent.ACTION_MOVE -> {
                    for (i in 0 until event.historySize) {
                        ruta.lineTo(event.getHistoricalX(idx, i), event.getHistoricalY(idx, i))
                    }
                    ruta.lineTo(event.getX(idx), event.getY(idx))
                    muestrasEnVentana += event.historySize + 1
                    val dt = event.eventTime - ventanaInicioMs
                    if (dt >= 250L) {
                        ultimoHz = (muestrasEnVentana * 1000f) / dt.toFloat()
                        ventanaInicioMs = event.eventTime
                        muestrasEnVentana = 0
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                    ruta.lineTo(event.getX(idx), event.getY(idx))
                }
            }
            invalidate()
        }
        procesar(event, esHover = false)
        return true
    }

    private fun buscarIndiceStylus(event: MotionEvent): Int {
        for (i in 0 until event.pointerCount) {
            if (esToolStylus(event.getToolType(i))) return i
        }
        return -1
    }

    private fun esToolStylus(toolType: Int): Boolean =
        toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER

    private fun procesar(event: MotionEvent, esHover: Boolean) {
        val stylusIdx = buscarIndiceStylus(event)
        val idx = if (stylusIdx >= 0) stylusIdx else event.actionIndex.coerceIn(0, (event.pointerCount - 1).coerceAtLeast(0))
        val toolRaw = event.getToolType(idx)
        val esStylus = esToolStylus(toolRaw)
        val tool = when (toolRaw) {
            MotionEvent.TOOL_TYPE_STYLUS -> "STYLUS"
            MotionEvent.TOOL_TYPE_ERASER -> "ERASER"
            MotionEvent.TOOL_TYPE_FINGER -> "FINGER"
            MotionEvent.TOOL_TYPE_MOUSE -> "MOUSE"
            else -> "UNKNOWN($toolRaw)"
        }
        val act = MotionEvent.actionToString(event.actionMasked)
        val p = event.getPressure(idx)
        val hist = if (esHover) 0 else event.historySize
        val presiones = FloatArray(hist + 1)
        for (h in 0 until hist) {
            presiones[h] = event.getHistoricalPressure(idx, h)
        }
        presiones[hist] = p

        val tilt = event.getAxisValue(MotionEvent.AXIS_TILT, idx)
        val orient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION, idx)
        val distHover = if (esHover) event.getAxisValue(MotionEvent.AXIS_DISTANCE, idx) else 0f
        val actionBtn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) event.actionButton else 0
        val btn = decodificarBotones(event.buttonState, actionBtn)
        val deviceName = event.device?.name ?: InputDevice.getDevice(event.deviceId)?.name ?: ""

        var palmMajor = 0f
        var dedosSim = 0
        for (i in 0 until event.pointerCount) {
            if (!esToolStylus(event.getToolType(i))) {
                dedosSim += 1
                val tm = event.getTouchMajor(i)
                if (tm > palmMajor) palmMajor = tm
            }
        }

        val esFin = !esHover && (
            event.actionMasked == MotionEvent.ACTION_UP ||
                (event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == idx)
            )

        val prefijo = if (esHover) "HOVER " else ""
        val linea = String.format(
            Locale.US,
            "%s%s %s p=%.4f tilt=%.2f ori=%.2f hist=%d btn=%s maj=%.0f",
            prefijo,
            tool,
            act.removePrefix("ACTION_"),
            p,
            tilt,
            orient,
            hist,
            btn,
            palmMajor,
        )
        alRecibirEvento?.invoke(
            MuestraEntrada(
                toolType = tool,
                esStylus = esStylus,
                esHover = esHover,
                esFinTrazo = esFin,
                action = act,
                deviceName = deviceName,
                pressure = p,
                presionesLote = presiones,
                tilt = tilt,
                orientation = orient,
                distanciaHover = distHover,
                buttonState = btn,
                historySize = hist,
                hz = if (esStylus) ultimoHz else 0f,
                palmTouchMajorPx = palmMajor,
                dedosSimultaneos = if (esStylus) dedosSim else 0,
                resumenLinea = linea,
            ),
        )
    }

    private fun decodificarBotones(mask: Int, actionButton: Int): String {
        val total = mask or actionButton
        if (total == 0) return "0"
        val nombres = buildList {
            if (total and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) add("STYLUS_PRIMARY")
            if (total and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) add("STYLUS_SECONDARY")
            if (total and MotionEvent.BUTTON_PRIMARY != 0) add("PRIMARY")
            if (total and MotionEvent.BUTTON_SECONDARY != 0) add("SECONDARY")
            if (total and MotionEvent.BUTTON_TERTIARY != 0) add("TERTIARY")
        }
        return if (nombres.isEmpty()) "0x${total.toString(16)}" else nombres.joinToString("+")
    }
}
