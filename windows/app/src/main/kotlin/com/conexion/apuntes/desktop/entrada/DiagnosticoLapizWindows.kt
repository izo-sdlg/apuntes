package com.conexion.apuntes.desktop.entrada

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.desktop.tema.IconoCalmo
import com.conexion.apuntes.desktop.tema.IconosPapelCalmo
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.desktop.tema.TextoCalmo
import com.conexion.apuntes.desktop.tema.TipografiaPapelCalmo
import com.conexion.apuntes.desktop.tema.appleGlass
import com.conexion.apuntes.desktop.tema.applePressScale
import com.conexion.apuntes.desktop.tema.sombraPapelCalmo
import com.conexion.apuntes.motor.FiltroRechazoPalma
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Punto individual dibujado en el lienzo de diagnóstico en vivo. */
data class PuntoDiagnostico(
    val xPx: Float,
    val yPx: Float,
    val presion: Float,
)

/** Trazo de prueba renderizado en el lienzo de diagnóstico para visualizar presión y botones. */
data class TrazoDiagnostico(
    val pointerId: Int,
    val colorTipo: Int, // 0=normal, 1=barril, 2=secundario, 3=borradorInv, 4=mouse
    val puntos: MutableList<PuntoDiagnostico> = ArrayList(),
)

/** Contacto táctil activo mostrado como círculo/caja con su área `rcContact`. */
data class ContactoTactilActivo(
    val pointerId: Int,
    val xPx: Float,
    val yPx: Float,
    val anchoPx: Float,
    val altoPx: Float,
    val esPalmaEstimada: Boolean,
)

/** Combinación única de flags observados al presionar botones del lápiz. */
data class FirmaFlagsLapiz(
    val accion: AccionPunteroWin,
    val penFlags: Int,
    val penMask: Int,
    val pointerFlags: Int,
    val botonBarril: Boolean,
    val botonSecundario: Boolean,
    val borradorInvertido: Boolean,
)

/**
 * Acumulador puro JVM de telemetría de entrada Windows Ink (`W2.3` / `W2.4`).
 * Recibe eventos crudos de [PuenteWinInk], calcula métricas en vivo y genera un reporte JSON
 * listo para calibrar `CurvaPresionLapiz.kt` y los 2 botones laterales en la Lenovo IdeaPad 5.
 */
class AcumuladorDiagnosticoLapiz(
    private val escalaDpiProveedor: () -> Float = { 1f },
) {
    var ultimoEvento: EventoPunteroWin? = null
        private set

    var totalEventos: Long = 0L
        private set
    var totalPen: Long = 0L
        private set
    var totalPenHistoricos: Long = 0L
        private set
    var totalTouch: Long = 0L
        private set
    var totalMouse: Long = 0L
        private set
    var totalTouchpad: Long = 0L
        private set
    var totalSubpixelHimetric: Long = 0L
        private set
    var totalPenConTouchSimultaneo: Long = 0L
        private set

    var presionMinContacto: Float = Float.POSITIVE_INFINITY
        private set
    var presionMaxContacto: Float = 0f
        private set
    var tiltXMin: Float = Float.POSITIVE_INFINITY
        private set
    var tiltXMax: Float = Float.NEGATIVE_INFINITY
        private set
    var tiltYMin: Float = Float.POSITIVE_INFINITY
        private set
    var tiltYMax: Float = Float.NEGATIVE_INFINITY
        private set

    var contactoTouchMinPx: Float = Float.POSITIVE_INFINITY
        private set
    var contactoTouchMaxPx: Float = 0f
        private set
    var maxDedosSimultaneos: Int = 0
        private set

    var vioBotonBarril: Boolean = false
        private set
    var vioBotonSecundario: Boolean = false
        private set
    var vioBorradorInvertido: Boolean = false
        private set

    var hzPenActual: Int = 0
        private set
    var hzPenPico: Int = 0
        private set

    var hoverActivo: EventoPunteroWin? = null
        private set

    val trazos: MutableList<TrazoDiagnostico> = ArrayList()
    val contactosTactilesActivos: MutableMap<Int, ContactoTactilActivo> = LinkedHashMap()
    val firmasFlagsUnicas: MutableSet<FirmaFlagsLapiz> = LinkedHashSet()
    val historialSlateMode: MutableList<String> = ArrayList()
    val ultimosEventosLog: ArrayDeque<String> = ArrayDeque(30)

    private val trazosEnCurso = HashMap<Int, TrazoDiagnostico>()
    private val timestampsPenVentana = ArrayDeque<Long>(512)

    fun registrarCambioSlateMode(nuevoSlate: Int) {
        historialSlateMode.add("${Instant.now()} -> SlateMode=$nuevoSlate")
    }

    fun procesarLote(eventos: List<EventoPunteroWin>) {
        if (eventos.isEmpty()) return
        val densidad = escalaDpiProveedor().coerceAtLeast(0.75f)
        val umbralPalmaPx = FiltroRechazoPalma.UMBRAL_PALMA_TOUCH_MAJOR_DP * densidad

        for (ev in eventos) {
            totalEventos++
            ultimoEvento = ev
            if (ev.esSubpixelHimetric) totalSubpixelHimetric++

            when (ev.tipo) {
                TipoPunteroWin.PEN -> procesarPen(ev)
                TipoPunteroWin.TOUCH -> procesarTouch(ev, umbralPalmaPx)
                TipoPunteroWin.MOUSE -> {
                    totalMouse++
                    registrarTrazoOpcionalMouse(ev)
                }
                TipoPunteroWin.TOUCHPAD -> totalTouchpad++
                TipoPunteroWin.DESCONOCIDO -> Unit
            }

            if (ev.accion != AccionPunteroWin.HOVER_MOVE || ev.botonBarril || ev.botonSecundario || ev.borradorInvertido) {
                if (ultimosEventosLog.size >= 24) ultimosEventosLog.removeFirst()
                ultimosEventosLog.addLast(formatearLineaLog(ev))
            }
        }
    }

    private fun procesarPen(ev: EventoPunteroWin) {
        totalPen++
        if (ev.esHistorico) totalPenHistoricos++
        if (contactosTactilesActivos.isNotEmpty()) totalPenConTouchSimultaneo++

        if (ev.botonBarril) vioBotonBarril = true
        if (ev.botonSecundario) vioBotonSecundario = true
        if (ev.borradorInvertido) vioBorradorInvertido = true

        if (ev.enContacto && ev.tienePresion && ev.presion > 0f) {
            presionMinContacto = min(presionMinContacto, ev.presion)
            presionMaxContacto = max(presionMaxContacto, ev.presion)
        }
        if (ev.tieneTilt) {
            tiltXMin = min(tiltXMin, ev.tiltX)
            tiltXMax = max(tiltXMax, ev.tiltX)
            tiltYMin = min(tiltYMin, ev.tiltY)
            tiltYMax = max(tiltYMax, ev.tiltY)
        }

        // Registrar firmas únicas de flags cuando hay contacto o botón presionado (clave para calibrar los 2 botones)
        if (ev.botonBarril || ev.botonSecundario || ev.borradorInvertido || ev.accion == AccionPunteroWin.DOWN) {
            if (firmasFlagsUnicas.size < 40) {
                firmasFlagsUnicas.add(
                    FirmaFlagsLapiz(
                        accion = ev.accion,
                        penFlags = ev.penFlagsCrudo,
                        penMask = ev.penMaskCrudo,
                        pointerFlags = ev.pointerFlagsCrudo,
                        botonBarril = ev.botonBarril,
                        botonSecundario = ev.botonSecundario,
                        borradorInvertido = ev.borradorInvertido,
                    ),
                )
            }
        }

        // Ventana deslizante de 1 segundo para calcular Hz reales del digitalizador
        val t = ev.tiempoMs
        timestampsPenVentana.addLast(t)
        while (timestampsPenVentana.isNotEmpty() && abs(t - timestampsPenVentana.first()) > 1000L) {
            timestampsPenVentana.removeFirst()
        }
        hzPenActual = timestampsPenVentana.size
        if (hzPenActual > hzPenPico) hzPenPico = hzPenActual

        when (ev.accion) {
            AccionPunteroWin.HOVER_ENTER, AccionPunteroWin.HOVER_MOVE -> {
                hoverActivo = ev
            }
            AccionPunteroWin.HOVER_LEAVE -> {
                if (hoverActivo?.pointerId == ev.pointerId) hoverActivo = null
            }
            AccionPunteroWin.DOWN -> {
                hoverActivo = ev
                val colorTipo = when {
                    ev.borradorInvertido -> 3
                    ev.botonBarril -> 1
                    ev.botonSecundario -> 2
                    else -> 0
                }
                val trazo = TrazoDiagnostico(
                    pointerId = ev.pointerId,
                    colorTipo = colorTipo,
                    puntos = mutableListOf(PuntoDiagnostico(ev.xPx, ev.yPx, ev.presion.coerceIn(0.05f, 1f))),
                )
                trazosEnCurso[ev.pointerId] = trazo
                trazos.add(trazo)
                if (trazos.size > 200) trazos.removeAt(0)
            }
            AccionPunteroWin.MOVE -> {
                hoverActivo = ev
                val trazo = trazosEnCurso[ev.pointerId]
                if (trazo != null) {
                    trazo.puntos.add(PuntoDiagnostico(ev.xPx, ev.yPx, ev.presion.coerceIn(0.05f, 1f)))
                }
            }
            AccionPunteroWin.UP, AccionPunteroWin.CANCEL -> {
                trazosEnCurso.remove(ev.pointerId)
            }
        }
    }

    private fun procesarTouch(ev: EventoPunteroWin, umbralPalmaPx: Float) {
        totalTouch++
        val mayor = ev.contactoMayorPx
        if (mayor > 0f) {
            contactoTouchMinPx = min(contactoTouchMinPx, mayor)
            contactoTouchMaxPx = max(contactoTouchMaxPx, mayor)
        }
        when (ev.accion) {
            AccionPunteroWin.DOWN, AccionPunteroWin.MOVE -> {
                contactosTactilesActivos[ev.pointerId] = ContactoTactilActivo(
                    pointerId = ev.pointerId,
                    xPx = ev.xPx,
                    yPx = ev.yPx,
                    anchoPx = ev.contactoAnchoPx,
                    altoPx = ev.contactoAltoPx,
                    esPalmaEstimada = mayor >= umbralPalmaPx,
                )
                if (contactosTactilesActivos.size > maxDedosSimultaneos) {
                    maxDedosSimultaneos = contactosTactilesActivos.size
                }
            }
            AccionPunteroWin.UP, AccionPunteroWin.CANCEL, AccionPunteroWin.HOVER_LEAVE -> {
                contactosTactilesActivos.remove(ev.pointerId)
            }
            else -> Unit
        }
    }

    private fun registrarTrazoOpcionalMouse(ev: EventoPunteroWin) {
        when (ev.accion) {
            AccionPunteroWin.DOWN -> {
                val trazo = TrazoDiagnostico(
                    pointerId = ev.pointerId,
                    colorTipo = 4,
                    puntos = mutableListOf(PuntoDiagnostico(ev.xPx, ev.yPx, 0.5f)),
                )
                trazosEnCurso[ev.pointerId] = trazo
                trazos.add(trazo)
                if (trazos.size > 200) trazos.removeAt(0)
            }
            AccionPunteroWin.MOVE -> {
                trazosEnCurso[ev.pointerId]?.puntos?.add(PuntoDiagnostico(ev.xPx, ev.yPx, 0.5f))
            }
            AccionPunteroWin.UP, AccionPunteroWin.CANCEL -> {
                trazosEnCurso.remove(ev.pointerId)
            }
            else -> Unit
        }
    }

    fun limpiar() {
        trazos.clear()
        trazosEnCurso.clear()
        contactosTactilesActivos.clear()
        firmasFlagsUnicas.clear()
        ultimosEventosLog.clear()
        timestampsPenVentana.clear()
        ultimoEvento = null
        hoverActivo = null
        totalEventos = 0L
        totalPen = 0L
        totalPenHistoricos = 0L
        totalTouch = 0L
        totalMouse = 0L
        totalTouchpad = 0L
        totalSubpixelHimetric = 0L
        totalPenConTouchSimultaneo = 0L
        presionMinContacto = Float.POSITIVE_INFINITY
        presionMaxContacto = 0f
        tiltXMin = Float.POSITIVE_INFINITY
        tiltXMax = Float.NEGATIVE_INFINITY
        tiltYMin = Float.POSITIVE_INFINITY
        tiltYMax = Float.NEGATIVE_INFINITY
        contactoTouchMinPx = Float.POSITIVE_INFINITY
        contactoTouchMaxPx = 0f
        maxDedosSimultaneos = 0
        vioBotonBarril = false
        vioBotonSecundario = false
        vioBorradorInvertido = false
        hzPenActual = 0
        hzPenPico = 0
    }

    /** Genera un reporte JSON estructurado listo para pegar en el chat y calibrar `W2.4`. */
    fun generarReporteJson(
        estadoCarga: EstadoCargaWinInk,
        estadoModo: EstadoModoDispositivo,
        dpiVentana: Int,
    ): String {
        val sb = StringBuilder(2048)
        sb.appendLine("{")
        sb.appendLine("  \"timestampUtc\": \"${Instant.now()}\",")
        sb.appendLine("  \"os\": \"${escaparJson(System.getProperty("os.name").orEmpty())} ${escaparJson(System.getProperty("os.version").orEmpty())}\",")
        sb.appendLine("  \"javaVersion\": \"${escaparJson(System.getProperty("java.version").orEmpty())}\",")
        sb.appendLine("  \"winInkDisponible\": ${estadoCarga.disponible},")
        sb.appendLine("  \"winInkVersion\": \"${escaparJson(estadoCarga.versionNativa.orEmpty())}\",")
        sb.appendLine("  \"dpiVentana\": $dpiVentana,")
        sb.appendLine("  \"escalaDpi\": ${fmt(dpiVentana / 96f)},")
        sb.appendLine("  \"slateModeActual\": ${estadoModo.slateModeSistema},")
        sb.appendLine("  \"tienePantallaTactilIntegrada\": ${estadoModo.tienePantallaTactilIntegrada},")
        sb.appendLine("  \"digitizerCaps\": \"0x${estadoModo.digitizerCaps.toUInt().toString(16)}\",")
        sb.appendLine("  \"maxTouches\": ${estadoModo.maxTouches},")
        sb.appendLine("  \"modoActivo\": \"${estadoModo.modoActivo.name}\",")
        sb.appendLine("  \"contadores\": {")
        sb.appendLine("    \"totalEventos\": $totalEventos,")
        sb.appendLine("    \"pen\": $totalPen,")
        sb.appendLine("    \"penHistoricos\": $totalPenHistoricos,")
        sb.appendLine("    \"touch\": $totalTouch,")
        sb.appendLine("    \"mouse\": $totalMouse,")
        sb.appendLine("    \"touchpad\": $totalTouchpad,")
        sb.appendLine("    \"subpixelHimetric\": $totalSubpixelHimetric,")
        sb.appendLine("    \"penConTouchSimultaneo\": $totalPenConTouchSimultaneo")
        sb.appendLine("  },")
        sb.appendLine("  \"lapiz\": {")
        sb.appendLine("    \"hzPico\": $hzPenPico,")
        sb.appendLine("    \"presionMin\": ${if (presionMinContacto.isFinite()) fmt(presionMinContacto) else "null"},")
        sb.appendLine("    \"presionMax\": ${fmt(presionMaxContacto)},")
        sb.appendLine("    \"tiltXMin\": ${if (tiltXMin.isFinite()) fmt(tiltXMin) else "null"},")
        sb.appendLine("    \"tiltXMax\": ${if (tiltXMax.isFinite()) fmt(tiltXMax) else "null"},")
        sb.appendLine("    \"tiltYMin\": ${if (tiltYMin.isFinite()) fmt(tiltYMin) else "null"},")
        sb.appendLine("    \"tiltYMax\": ${if (tiltYMax.isFinite()) fmt(tiltYMax) else "null"},")
        sb.appendLine("    \"vioBotonBarril\": $vioBotonBarril,")
        sb.appendLine("    \"vioBotonSecundario\": $vioBotonSecundario,")
        sb.appendLine("    \"vioBorradorInvertido\": $vioBorradorInvertido")
        sb.appendLine("  },")
        sb.appendLine("  \"tactilYPalma\": {")
        sb.appendLine("    \"maxDedosSimultaneos\": $maxDedosSimultaneos,")
        sb.appendLine("    \"contactoMinPx\": ${if (contactoTouchMinPx.isFinite()) fmt(contactoTouchMinPx) else "null"},")
        sb.appendLine("    \"contactoMaxPx\": ${fmt(contactoTouchMaxPx)}")
        sb.appendLine("  },")
        sb.appendLine("  \"firmasFlagsLapiz\": [")
        val firmas = firmasFlagsUnicas.toList()
        firmas.forEachIndexed { idx, f ->
            val coma = if (idx < firmas.lastIndex) "," else ""
            sb.appendLine(
                "    {\"accion\": \"${f.accion.name}\", \"penFlags\": \"0x${f.penFlags.toUInt().toString(16)}\", " +
                    "\"penMask\": \"0x${f.penMask.toUInt().toString(16)}\", \"pointerFlags\": \"0x${f.pointerFlags.toUInt().toString(16)}\", " +
                    "\"barril\": ${f.botonBarril}, \"secundario\": ${f.botonSecundario}, \"borradorInv\": ${f.borradorInvertido}}$coma",
            )
        }
        sb.appendLine("  ],")
        sb.appendLine("  \"historialSlateMode\": [")
        historialSlateMode.forEachIndexed { idx, item ->
            val coma = if (idx < historialSlateMode.lastIndex) "," else ""
            sb.appendLine("    \"${escaparJson(item)}\"$coma")
        }
        sb.appendLine("  ]")
        sb.appendLine("}")
        return sb.toString()
    }

    private fun formatearLineaLog(ev: EventoPunteroWin): String {
        val hist = if (ev.esHistorico) "H" else "."
        val sub = if (ev.esSubpixelHimetric) "sub" else "px"
        val btns = buildString {
            if (ev.botonBarril) append(" BARRIL")
            if (ev.botonSecundario) append(" SEC")
            if (ev.borradorInvertido) append(" BORR")
        }
        return "${ev.tipo.etiqueta} ${ev.accion.etiqueta} [$hist/$sub] " +
            "(${fmt(ev.xPx)},${fmt(ev.yPx)}) p=${fmt(ev.presion)} " +
            "t=(${ev.tiltX.toInt()},${ev.tiltY.toInt()}) " +
            "rc=${ev.contactoAnchoPx.toInt()}x${ev.contactoAltoPx.toInt()} " +
            "pf=0x${ev.penFlagsCrudo.toUInt().toString(16)}$btns"
    }

    private fun fmt(v: Float): String = String.format(Locale.ROOT, "%.3f", v)

    private fun escaparJson(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "")
}

/**
 * Pantalla interactiva de diagnóstico y calibración Windows Ink (`W2.3`) con estética 1:1 «Papel Calmo».
 *
 * Permite validar empíricamente en la **Lenovo IdeaPad 5 2-en-1** (y en PC + tableta gráfica):
 * - Presión real (`0..1`), inclinación (`tiltX/Y`), historial `GetPointerPenInfoHistory` (`Hz`),
 * - Precisión sub-píxel `HIMETRIC`,
 * - Separación `PT_PEN` vs `PT_TOUCH` y tamaño `rcContact` para rechazo de palma,
 * - Flags exactos de los 2 botones laterales del lápiz y bisagra 360° (`SM_CONVERTIBLESLATEMODE`).
 */
@Composable
fun PantallaDiagnosticoLapizWindows(
    acumulador: AcumuladorDiagnosticoLapiz,
    tickRender: Long,
    estadoCarga: EstadoCargaWinInk,
    hookInstalado: Boolean,
    dpiVentana: Int,
    estadoModo: EstadoModoDispositivo,
    esOscuro: Boolean,
    onCambiarPreferenciaModo: (PreferenciaModoDispositivo) -> Unit,
    onAlternarTema: () -> Unit,
    onCambiarAVistaW1: () -> Unit,
    onLimpiar: () -> Unit,
) {
    // Leer tickRender para recomponer el panel y lienzo en cada lote drenado
    @Suppress("UNUSED_VARIABLE")
    val frameTick = tickRender

    val c = LocalPapelCalmo.current
    val hazeState = remember { HazeState() }
    var mensajeFeedback by remember { mutableStateOf<String?>(null) }
    val escalaDpi = (dpiVentana / 96f).coerceIn(0.75f, 4f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.desk),
    ) {
        // Lienzo interactivo completo (fuente de blur 26dp para todas las cápsulas Apple Glass)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState)
                .padding(top = 74.dp, bottom = 18.dp, start = 18.dp, end = 360.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .sombraPapelCalmo(RoundedCornerShape(16.dp))
                    .background(c.paper),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val offsetLienzoX = 18.dp.toPx()
                    val offsetLienzoY = 74.dp.toPx()

                    // Cuadrícula Papel Calmo 24dp
                    val pasoPx = 24.dp.toPx()
                    var x = pasoPx
                    while (x < size.width) {
                        drawLine(c.grid.copy(alpha = 0.7f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        x += pasoPx
                    }
                    var y = pasoPx
                    while (y < size.height) {
                        drawLine(c.grid.copy(alpha = 0.7f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                        y += pasoPx
                    }
                    drawLine(c.margin.copy(alpha = 0.55f), Offset(64.dp.toPx(), 0f), Offset(64.dp.toPx(), size.height), strokeWidth = 1.2f)

                    // Trazos capturados desde WM_POINTER (en coordenadas físicas de ventana -> locales al lienzo)
                    for (trazo in acumulador.trazos) {
                        val pts = trazo.puntos
                        if (pts.isEmpty()) continue
                        val colorTrazo = when (trazo.colorTipo) {
                            1 -> Color(0xFFE07A38) // Botón barril (ámbar)
                            2 -> Color(0xFF7D63D9) // Botón secundario (violeta)
                            3 -> c.peligro          // Borrador invertido (rojo)
                            4 -> c.muted            // Respaldo mouse
                            else -> c.accent        // Lápiz normal (Azul Apple)
                        }
                        if (pts.size == 1) {
                            val px = pts[0].xPx - offsetLienzoX
                            val py = pts[0].yPx - offsetLienzoY
                            drawCircle(colorTrazo, radius = (2.5f + pts[0].presion * 6f) * escalaDpi, center = Offset(px, py))
                        } else {
                            for (i in 1 until pts.size) {
                                val a = pts[i - 1]
                                val b = pts[i]
                                val grosor = (1.4f + ((a.presion + b.presion) * 0.5f) * 9.5f) * escalaDpi
                                drawLine(
                                    color = colorTrazo,
                                    start = Offset(a.xPx - offsetLienzoX, a.yPx - offsetLienzoY),
                                    end = Offset(b.xPx - offsetLienzoX, b.yPx - offsetLienzoY),
                                    strokeWidth = grosor,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }

                    // Contactos táctiles activos (PT_TOUCH) con tamaño rcContact y aviso de palma
                    for (contacto in acumulador.contactosTactilesActivos.values) {
                        val cx = contacto.xPx - offsetLienzoX
                        val cy = contacto.yPx - offsetLienzoY
                        val rw = max(contacto.anchoPx, 28f * escalaDpi)
                        val rh = max(contacto.altoPx, 28f * escalaDpi)
                        val col = if (contacto.esPalmaEstimada) c.peligro else c.verdeOk
                        drawOval(
                            color = col.copy(alpha = 0.22f),
                            topLeft = Offset(cx - rw * 0.5f, cy - rh * 0.5f),
                            size = Size(rw, rh),
                        )
                        drawOval(
                            color = col,
                            topLeft = Offset(cx - rw * 0.5f, cy - rh * 0.5f),
                            size = Size(rw, rh),
                            style = Stroke(width = 2f),
                        )
                    }

                    // Indicador de hover + vector de inclinación (tiltX / tiltY) del lápiz
                    val hv = acumulador.hoverActivo
                    if (hv != null) {
                        val hx = hv.xPx - offsetLienzoX
                        val hy = hv.yPx - offsetLienzoY
                        val colHover = when {
                            hv.borradorInvertido -> c.peligro
                            hv.botonBarril -> Color(0xFFE07A38)
                            hv.botonSecundario -> Color(0xFF7D63D9)
                            else -> c.accent
                        }
                        drawCircle(colHover, radius = 7.dp.toPx(), center = Offset(hx, hy), style = Stroke(width = 1.8f))
                        if (hv.tieneTilt && (hv.tiltX != 0f || hv.tiltY != 0f)) {
                            val vecX = (hv.tiltX / 60f) * 34.dp.toPx()
                            val vecY = (hv.tiltY / 60f) * 34.dp.toPx()
                            drawLine(
                                color = colHover.copy(alpha = 0.8f),
                                start = Offset(hx, hy),
                                end = Offset(hx + vecX, hy + vecY),
                                strokeWidth = 2.2f,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }

                // Guía discreta cuando aún no hay trazos
                if (acumulador.totalPen == 0L && acumulador.totalTouch == 0L && acumulador.totalMouse == 0L) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextoCalmo(
                            texto = "Prueba tu lápiz, palma y dedos directamente sobre esta hoja",
                            estilo = TipografiaPapelCalmo.titulo14(c.ink),
                        )
                        TextoCalmo(
                            texto = "Azul = Punta normal  ·  Ámbar = Botón barril  ·  Violeta = Botón secundario  ·  Rojo = Palma / Borrador",
                            estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
                        )
                    }
                }
            }
        }

        // Isla superior izquierda: Título + Estado WinInk + Selector vista W1
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 16.dp, start = 18.dp)
                .height(46.dp)
                .appleGlass(hazeState = hazeState, shape = CircleShape)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(if (estadoCarga.disponible && hookInstalado) c.verdePunto else c.naranjaCola),
            )
            TextoCalmo(
                texto = "Diagnóstico Windows Ink",
                estilo = TipografiaPapelCalmo.cuerpo12(c.ink, FontWeight.SemiBold),
            )
            Box(Modifier.width(1.dp).height(18.dp).background(c.border))
            TextoCalmo(
                texto = if (estadoCarga.disponible && hookInstalado) {
                    "DLL activa · ${dpiVentana} DPI (${String.format(Locale.ROOT, "%.0f%%", escalaDpi * 100f)})"
                } else {
                    "Respaldo Mouse (${estadoCarga.error ?: "sin hook"})"
                },
                estilo = TipografiaPapelCalmo.subtitulo11(c.muted),
            )
            Box(Modifier.width(1.dp).height(18.dp).background(c.border))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(c.rowHover)
                    .clickable(onClick = onCambiarAVistaW1)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                TextoCalmo(
                    texto = "Vista W1",
                    estilo = TipografiaPapelCalmo.badge10(c.muted, FontWeight.Medium),
                )
            }
        }

        // Cápsula superior derecha: Selector Auto / 2-en-1 / Escritorio + Toggle Día/Noche
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = 18.dp)
                .height(46.dp)
                .appleGlass(hazeState = hazeState, shape = CircleShape)
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PreferenciaModoDispositivo.entries.forEach { pref ->
                val activo = estadoModo.preferencia == pref
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(if (activo) c.accentSoft else Color.Transparent)
                        .clickable { onCambiarPreferenciaModo(pref) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    TextoCalmo(
                        texto = pref.etiqueta,
                        estilo = TipografiaPapelCalmo.subtitulo11(
                            if (activo) c.accent else c.muted,
                            if (activo) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                    )
                }
            }
            Box(Modifier.width(1.dp).height(18.dp).background(c.border))
            val interTema = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .applePressScale(interTema)
                    .clip(CircleShape)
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

        // Panel derecho Apple Glass de telemetría viva y reporte JSON (W2.3/W2.4)
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 74.dp, bottom = 18.dp, end = 18.dp)
                .width(328.dp)
                .fillMaxHeight()
                .appleGlass(hazeState = hazeState, shape = RoundedCornerShape(20.dp))
                .padding(14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Factor de forma / Bisagra 360°
            SeccionCardDiagnostico("BISAGRA 360° Y MODO") {
                FilaMetrica("Modo activo", estadoModo.modoActivo.etiqueta, c.accent)
                FilaMetrica("Sensor", estadoModo.descripcionSlateMode)
                if (acumulador.historialSlateMode.isNotEmpty()) {
                    TextoCalmo(
                        texto = "Cambios detectados: ${acumulador.historialSlateMode.size}",
                        estilo = TipografiaPapelCalmo.badge10(c.verdeOk),
                    )
                }
            }

            // Telemetría instantánea del último evento
            val ult = acumulador.ultimoEvento
            SeccionCardDiagnostico("EVENTO EN VIVO") {
                FilaMetrica(
                    "Tipo / Acción",
                    if (ult != null) "${ult.tipo.etiqueta} · ${ult.accion.etiqueta}" else "Esperando entrada…",
                    if (ult?.esLapiz == true) c.accent else c.ink,
                )
                FilaMetrica(
                    "Posición",
                    if (ult != null) {
                        "${String.format(Locale.ROOT, "%.2f", ult.xPx)}, ${String.format(Locale.ROOT, "%.2f", ult.yPx)} " +
                            if (ult.esSubpixelHimetric) "(HIMETRIC)" else "(px)"
                    } else "—",
                )
                FilaMetrica(
                    "Presión",
                    if (ult != null) {
                        "${String.format(Locale.ROOT, "%.3f", ult.presion)}  (min ${
                            if (acumulador.presionMinContacto.isFinite()) String.format(Locale.ROOT, "%.3f", acumulador.presionMinContacto) else "—"
                        } / max ${String.format(Locale.ROOT, "%.3f", acumulador.presionMaxContacto)})"
                    } else "—",
                )
                // Barra visual de presión
                val pBar = (ult?.presion ?: 0f).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(c.border),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(pBar)
                            .clip(CircleShape)
                            .background(c.accent),
                    )
                }
                FilaMetrica(
                    "Inclinación",
                    if (ult != null && ult.tieneTilt) "X=${ult.tiltX.toInt()}° · Y=${ult.tiltY.toInt()}°" else "Sin tilt aún",
                )
                FilaMetrica(
                    "Frecuencia Lápiz",
                    "${acumulador.hzPenActual} Hz (pico ${acumulador.hzPenPico} Hz · hist ${acumulador.totalPenHistoricos}/${acumulador.totalPen})",
                )
                FilaMetrica(
                    "Táctil / Palma",
                    "Touch=${acumulador.totalTouch} · Max dedos=${acumulador.maxDedosSimultaneos} · rcMax=${acumulador.contactoTouchMaxPx.toInt()} px",
                )
                FilaMetrica(
                    "Lápiz + Palma simult.",
                    "${acumulador.totalPenConTouchSimultaneo} eventos",
                    if (acumulador.totalPenConTouchSimultaneo > 0) c.verdeOk else c.muted,
                )
            }

            // Botones laterales y máscaras crudas
            SeccionCardDiagnostico("BOTONES LATERALES Y FLAGS") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChipFlag("Barril", acumulador.vioBotonBarril, Color(0xFFE07A38))
                    ChipFlag("Secundario", acumulador.vioBotonSecundario, Color(0xFF7D63D9))
                    ChipFlag("Borrador", acumulador.vioBorradorInvertido, c.peligro)
                }
                if (acumulador.firmasFlagsUnicas.isEmpty()) {
                    TextoCalmo(
                        texto = "Mantén pulsado cada botón lateral del lápiz (en hover y tocando) para registrar sus flags exactos.",
                        estilo = TipografiaPapelCalmo.badge10(c.muted),
                    )
                } else {
                    acumulador.firmasFlagsUnicas.toList().takeLast(5).forEach { f ->
                        TextoCalmo(
                            texto = "${f.accion.etiqueta} pen=0x${f.penFlags.toUInt().toString(16)} ptr=0x${f.pointerFlags.toUInt().toString(16)}",
                            estilo = TipografiaPapelCalmo.badge10(c.ink),
                            maxLines = 1,
                        )
                    }
                }
            }

            // Últimos eventos crudos
            SeccionCardDiagnostico("TRAZA CRUDA RECIENTE") {
                if (acumulador.ultimosEventosLog.isEmpty()) {
                    TextoCalmo("Sin eventos registrados.", TipografiaPapelCalmo.badge10(c.muted))
                } else {
                    acumulador.ultimosEventosLog.takeLast(6).forEach { linea ->
                        TextoCalmo(linea, TipografiaPapelCalmo.badge10(c.muted), maxLines = 1)
                    }
                }
            }

            // Acciones de exportación para W2.4
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BotonAccionDiagnostico(
                    texto = "Copiar JSON",
                    primario = true,
                    modifier = Modifier.weight(1f),
                ) {
                    val json = acumulador.generarReporteJson(estadoCarga, estadoModo, dpiVentana)
                    try {
                        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(json), null)
                        mensajeFeedback = "Reporte JSON copiado al portapapeles."
                    } catch (t: Throwable) {
                        mensajeFeedback = "Error al copiar: ${t.message}"
                    }
                }
                BotonAccionDiagnostico(
                    texto = "Guardar",
                    primario = false,
                    modifier = Modifier.weight(0.8f),
                ) {
                    val json = acumulador.generarReporteJson(estadoCarga, estadoModo, dpiVentana)
                    try {
                        val destino = File(System.getProperty("user.home"), "Desktop/diagnostico_lapiz_windows.json")
                        val realDestino = if (destino.parentFile?.isDirectory == true) {
                            destino
                        } else {
                            File("diagnostico_lapiz_windows.json")
                        }
                        realDestino.writeText(json, Charsets.UTF_8)
                        mensajeFeedback = "Guardado en ${realDestino.name}"
                    } catch (t: Throwable) {
                        mensajeFeedback = "Error al guardar: ${t.message}"
                    }
                }
                BotonAccionDiagnostico(
                    texto = "Limpiar",
                    primario = false,
                    modifier = Modifier.weight(0.75f),
                ) {
                    onLimpiar()
                    mensajeFeedback = "Lienzo y contadores limpiados."
                }
            }

            if (mensajeFeedback != null) {
                TextoCalmo(
                    texto = mensajeFeedback!!,
                    estilo = TipografiaPapelCalmo.badge10(c.verdeOk, FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
private fun SeccionCardDiagnostico(
    titulo: String,
    contenido: @Composable () -> Unit,
) {
    val c = LocalPapelCalmo.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.paperAlt.copy(alpha = 0.72f))
            .border(0.5.dp, c.border, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        TextoCalmo(titulo, TipografiaPapelCalmo.etiquetaSeccion10(c.muted))
        contenido()
    }
}

@Composable
private fun FilaMetrica(
    etiqueta: String,
    valor: String,
    colorValor: Color = LocalPapelCalmo.current.ink,
) {
    val c = LocalPapelCalmo.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextoCalmo(etiqueta, TipografiaPapelCalmo.badge10(c.muted))
        Spacer(Modifier.width(8.dp))
        TextoCalmo(
            texto = valor,
            estilo = TipografiaPapelCalmo.badge10(colorValor, FontWeight.Medium),
            maxLines = 1,
        )
    }
}

@Composable
private fun ChipFlag(etiqueta: String, activo: Boolean, colorActivo: Color) {
    val c = LocalPapelCalmo.current
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (activo) colorActivo.copy(alpha = 0.18f) else c.rowHover)
            .border(0.5.dp, if (activo) colorActivo else c.border, CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        TextoCalmo(
            texto = if (activo) "✓ $etiqueta" else etiqueta,
            estilo = TipografiaPapelCalmo.badge10(if (activo) colorActivo else c.muted, FontWeight.Medium),
        )
    }
}

@Composable
private fun BotonAccionDiagnostico(
    texto: String,
    primario: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = LocalPapelCalmo.current
    val inter = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .height(34.dp)
            .applePressScale(inter)
            .clip(RoundedCornerShape(10.dp))
            .background(if (primario) c.accent else c.card)
            .border(0.5.dp, if (primario) c.accent else c.border, RoundedCornerShape(10.dp))
            .clickable(interactionSource = inter, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        TextoCalmo(
            texto = texto,
            estilo = TipografiaPapelCalmo.badge10(
                if (primario) Color.White else c.ink,
                FontWeight.SemiBold,
            ),
        )
    }
}
