package com.conexion.apuntes.ui.diagnostico

import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.os.Build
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
import kotlin.math.roundToInt

/**
 * Pantalla de diagnóstico crudo de entrada táctil / lápiz (MotionEvent + KeyEvent),
 * preparada para calibrar el Honor Choice Pencil en Fase 3 (F3.1) y verificable desde
 * Fase 1 con el dedo.
 */
@Composable
fun PantallaDiagnosticoLapiz(
    onVolver: () -> Unit,
    registrarEscuchaTeclas: (((KeyEvent) -> Unit)?) -> Unit,
) {
    val c = LocalPapelCalmo.current
    val contexto = LocalContext.current

    var toolTypeTxt by remember { mutableStateOf("—") }
    var actionTxt by remember { mutableStateOf("Esperando entrada…") }
    var presionActual by remember { mutableFloatStateOf(0f) }
    var presionMin by remember { mutableFloatStateOf(Float.POSITIVE_INFINITY) }
    var presionMax by remember { mutableFloatStateOf(0f) }
    var tiltRad by remember { mutableFloatStateOf(0f) }
    var orientationRad by remember { mutableFloatStateOf(0f) }
    var buttonStateTxt by remember { mutableStateOf("0") }
    var ultimoHistorySize by remember { mutableIntStateOf(0) }
    var hzEfectivo by remember { mutableFloatStateOf(0f) }
    var totalEventos by remember { mutableIntStateOf(0) }
    var ultimaTeclaTxt by remember { mutableStateOf("Ninguna") }
    val registros = remember { mutableStateListOf<String>() }
    var vistaTactilRef by remember { mutableStateOf<VistaSensorLapiz?>(null) }

    fun anexarRegistro(linea: String) {
        registros.add(0, linea)
        if (registros.size > 150) {
            registros.removeAt(registros.lastIndex)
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
            val linea = "$accion $codigo (${keyEvent.keyCode}) rep=${keyEvent.repeatCount} dev=$disp"
            ultimaTeclaTxt = "$accion · $codigo"
            anexarRegistro(linea)
        }
        onDispose {
            registrarEscuchaTeclas(null)
        }
    }

    fun generarReporte(): String {
        val minStr = if (presionMin.isFinite()) String.format(Locale.US, "%.4f", presionMin) else "—"
        return buildString {
            appendLine("=== DIAGNÓSTICO LÁPIZ / ENTRADA (PAPEL CALMO) ===")
            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("Último toolType: $toolTypeTxt")
            appendLine("Presión actual / min / max: ${String.format(Locale.US, "%.4f", presionActual)} / $minStr / ${String.format(Locale.US, "%.4f", presionMax)}")
            appendLine("Tilt (rad) / Orientation (rad): ${String.format(Locale.US, "%.4f", tiltRad)} / ${String.format(Locale.US, "%.4f", orientationRad)}")
            appendLine("buttonState: $buttonStateTxt")
            appendLine("Último historySize / Frecuencia efectiva: $ultimoHistorySize / ${hzEfectivo.roundToInt()} Hz")
            appendLine("Último KeyEvent: $ultimaTeclaTxt")
            appendLine("Total eventos capturados: $totalEventos")
            appendLine("--- Últimos eventos (reciente -> antiguo) ---")
            registros.take(60).forEach { appendLine(it) }
        }
    }

    fun limpiar() {
        toolTypeTxt = "—"
        actionTxt = "Esperando entrada…"
        presionActual = 0f
        presionMin = Float.POSITIVE_INFINITY
        presionMax = 0f
        tiltRad = 0f
        orientationRad = 0f
        buttonStateTxt = "0"
        ultimoHistorySize = 0
        hzEfectivo = 0f
        totalEventos = 0
        ultimaTeclaTxt = "Ninguna"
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
                            texto = "Diagnóstico Honor Choice Pencil",
                            estilo = TipografiaPapelCalmo.titulo14(c.ink),
                            maxLines = 1,
                        )
                        TextoCalmo(
                            texto = "Logger crudo de MotionEvent (presión, inclinación, Hz, botones) y KeyEvent",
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
                                    Portapapeles.escribirEnElSistema(contexto, generarReporte())
                                    Toast.makeText(
                                        contexto,
                                        "Reporte de diagnóstico copiado",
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
                                    presionActual = muestra.pressure
                                    if (muestra.pressure > 0f && muestra.pressure < presionMin) {
                                        presionMin = muestra.pressure
                                    }
                                    if (muestra.pressure > presionMax) {
                                        presionMax = muestra.pressure
                                    }
                                    tiltRad = muestra.tilt
                                    orientationRad = muestra.orientation
                                    buttonStateTxt = muestra.buttonState
                                    ultimoHistorySize = muestra.historySize
                                    if (muestra.hz > 0f) hzEfectivo = muestra.hz
                                    totalEventos += 1
                                    anexarRegistro(muestra.resumenLinea)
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
                        texto = "Dibuja o pulsa aquí (dedo o Honor Choice Pencil) · $actionTxt",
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
                            "TELEMETRÍA EN VIVO",
                            TipografiaPapelCalmo.etiquetaSeccion10(c.muted),
                        )
                        val minTxt = if (presionMin.isFinite()) {
                            String.format(Locale.US, "%.3f", presionMin)
                        } else {
                            "—"
                        }
                        FilaMetrica("toolType", toolTypeTxt)
                        FilaMetrica(
                            "pressure (act / min / max)",
                            "${String.format(Locale.US, "%.3f", presionActual)} / $minTxt / ${String.format(Locale.US, "%.3f", presionMax)}",
                        )
                        FilaMetrica(
                            "AXIS_TILT / ORIENTATION",
                            "${String.format(Locale.US, "%.3f", tiltRad)} rad · ${String.format(Locale.US, "%.3f", orientationRad)} rad",
                        )
                        FilaMetrica("buttonState", buttonStateTxt)
                        FilaMetrica("historySize / Frecuencia", "$ultimoHistorySize · ${hzEfectivo.roundToInt()} Hz")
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
                                "$totalEventos ev.",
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
                                "Toca el lienzo o pulsa el botón del lápiz para capturar eventos crudos.",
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
    val action: String,
    val pressure: Float,
    val tilt: Float,
    val orientation: Float,
    val buttonState: String,
    val historySize: Int,
    val hz: Float,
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
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                ruta.moveTo(event.x, event.y)
                ventanaInicioMs = event.eventTime
                muestrasEnVentana = 1
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.historySize) {
                    ruta.lineTo(event.getHistoricalX(i), event.getHistoricalY(i))
                }
                ruta.lineTo(event.x, event.y)
                muestrasEnVentana += event.historySize + 1
                val dt = event.eventTime - ventanaInicioMs
                if (dt >= 250L) {
                    ultimoHz = (muestrasEnVentana * 1000f) / dt.toFloat()
                    ventanaInicioMs = event.eventTime
                    muestrasEnVentana = 0
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                ruta.lineTo(event.x, event.y)
            }
        }
        invalidate()
        procesar(event, esHover = false)
        return true
    }

    private fun procesar(event: MotionEvent, esHover: Boolean) {
        val tool = when (event.getToolType(0)) {
            MotionEvent.TOOL_TYPE_STYLUS -> "STYLUS"
            MotionEvent.TOOL_TYPE_ERASER -> "ERASER"
            MotionEvent.TOOL_TYPE_FINGER -> "FINGER"
            MotionEvent.TOOL_TYPE_MOUSE -> "MOUSE"
            else -> "UNKNOWN(${event.getToolType(0)})"
        }
        val act = MotionEvent.actionToString(event.actionMasked)
        val p = event.pressure
        val tilt = event.getAxisValue(MotionEvent.AXIS_TILT)
        val orient = event.getAxisValue(MotionEvent.AXIS_ORIENTATION)
        val btn = decodificarBotones(event.buttonState)
        val hist = event.historySize

        val prefijo = if (esHover) "HOVER " else ""
        val linea = String.format(
            Locale.US,
            "%s%s %s p=%.3f tilt=%.2f ori=%.2f hist=%d btn=%s",
            prefijo,
            tool,
            act.removePrefix("ACTION_"),
            p,
            tilt,
            orient,
            hist,
            btn,
        )
        alRecibirEvento?.invoke(
            MuestraEntrada(
                toolType = tool,
                action = act,
                pressure = p,
                tilt = tilt,
                orientation = orient,
                buttonState = btn,
                historySize = hist,
                hz = ultimoHz,
                resumenLinea = linea,
            ),
        )
    }

    private fun decodificarBotones(mask: Int): String {
        if (mask == 0) return "0"
        val nombres = buildList {
            if (mask and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) add("STYLUS_PRIMARY")
            if (mask and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) add("STYLUS_SECONDARY")
            if (mask and MotionEvent.BUTTON_PRIMARY != 0) add("PRIMARY")
            if (mask and MotionEvent.BUTTON_SECONDARY != 0) add("SECONDARY")
            if (mask and MotionEvent.BUTTON_TERTIARY != 0) add("TERTIARY")
        }
        return if (nombres.isEmpty()) "0x${mask.toString(16)}" else nombres.joinToString("+")
    }
}
