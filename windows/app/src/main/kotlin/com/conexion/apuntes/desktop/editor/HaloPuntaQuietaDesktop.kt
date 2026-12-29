package com.conexion.apuntes.desktop.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import com.conexion.apuntes.desktop.tema.LocalPapelCalmo
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import kotlin.math.roundToInt

/**
 * Halo de progreso circular `48 × 48 dp` sobre la punta del lápiz durante el gesto
 * «Punta quieta» (`130 ms → 460 ms`, `diseno/ESPECIFICACION_DISENO.md` §2.4 B).
 */
@Composable
fun HaloPuntaQuietaDesktop(
    halo: EstadoHaloPuntaQuieta,
    modifier: Modifier = Modifier,
) {
    if (!halo.visible) return
    val c = LocalPapelCalmo.current
    val tamanoDp = 48.dp
    val mitadPx = with(LocalDensity.current) { (tamanoDp / 2).toPx() }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (halo.xPx - mitadPx).roundToInt(),
                        (halo.yPx - mitadPx).roundToInt(),
                    )
                }
                .size(tamanoDp),
        ) {
            val strokePx = 3.dp.toPx()
            val pad = strokePx
            val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)

            drawCircle(
                color = c.glassBg.copy(alpha = 0.72f),
                radius = size.minDimension * 0.48f,
            )
            drawArc(
                color = c.border,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = arcSize,
                style = Stroke(width = strokePx),
            )
            drawArc(
                color = c.accent,
                startAngle = -90f,
                sweepAngle = 360f * halo.progreso.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(pad, pad),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
        }
    }
}
