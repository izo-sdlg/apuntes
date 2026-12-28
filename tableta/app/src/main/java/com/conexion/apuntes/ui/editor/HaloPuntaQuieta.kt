package com.conexion.apuntes.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.ui.tema.LocalPapelCalmo
import kotlin.math.roundToInt

/**
 * Halo circular de progreso `44 × 44 dp` del gesto «Mantener punta quieta»
 * (`diseno/ESPECIFICACION_DISENO.md` §2.4 B.3 y `diseno/maqueta_papel_calmo.html`):
 * - Circunferencia base `2 dp` en `border` (radio `16 dp`).
 * - Arco de progreso `2.4 dp` en `accent` con `StrokeCap.Round`, animando de `0°` a `360°`
 *   desde `130 ms` hasta el umbral configurado (`460 ms` por defecto).
 */
@Composable
fun HaloPuntaQuieta(
    estado: EstadoHaloPuntaQuieta,
    modifier: Modifier = Modifier,
) {
    if (!estado.visible) return
    val c = LocalPapelCalmo.current
    val densidad = LocalDensity.current
    val mitadPx = with(densidad) { 22.dp.toPx() }

    Canvas(
        modifier = modifier
            .offset {
                IntOffset(
                    x = (estado.xPx - mitadPx).roundToInt(),
                    y = (estado.yPx - mitadPx).roundToInt(),
                )
            }
            .size(44.dp),
    ) {
        val margen = 6.dp.toPx() // 44 - 12 = 32 dp de diámetro -> radio exacto 16 dp
        val tamArco = Size(size.width - margen * 2f, size.height - margen * 2f)
        val origen = Offset(margen, margen)

        drawArc(
            color = c.border,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = origen,
            size = tamArco,
            style = Stroke(width = 2.dp.toPx()),
        )

        val progreso = estado.progreso.coerceIn(0f, 1f)
        if (progreso > 0f) {
            drawArc(
                color = c.accent,
                startAngle = -90f,
                sweepAngle = 360f * progreso,
                useCenter = false,
                topLeft = origen,
                size = tamArco,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}
