package com.conexion.apuntes.ui.tema

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** Radio de desenfoque oficial «Apple Glass» (26dp) para Honor Pad 9 (Android 13/14 RenderEffect). */
val RadioBlurAppleGlass: Dp = 26.dp

/**
 * Superficie «Apple Glass» 1:1 con diseno/ESPECIFICACION_DISENO.md (sección 1.2):
 * 1. Sombra ambiental difusa suave (nunca sombra gris dura de Material).
 * 2. Recorte a [shape] (`CircleShape` para cápsulas, `RoundedCornerShape(20.dp)` para popovers).
 * 3. Desenfoque real de fondo de `26.dp` vía Haze (`RenderEffect` en Android 13/14) + tinte `glassBg`.
 * 4. Borde exterior hairline de `1.dp` (`glassBorder`).
 * 5. Brillo especular interior superior de `1.dp` (`glassHighlight`) para efecto cristal pulido.
 */
fun Modifier.appleGlass(
    hazeState: HazeState,
    shape: Shape = CircleShape,
    elevacion: Dp = 14.dp,
): Modifier = composed {
    val c = LocalPapelCalmo.current
    val estiloHaze = HazeStyle(
        backgroundColor = c.paper,
        tint = HazeTint(color = c.glassBg),
        blurRadius = RadioBlurAppleGlass,
        noiseFactor = 0f,
    )

    this
        .shadow(
            elevation = elevacion,
            shape = shape,
            clip = false,
            ambientColor = c.sombraGlassSpot,
            spotColor = c.sombraGlassSpot,
        )
        .clip(shape)
        .hazeEffect(state = hazeState, style = estiloHaze)
        .drawWithContent {
            drawContent()
            // Brillo especular interior superior de 1dp (box-shadow inset 0 1px 0 glassHighlight)
            val strokePx = 1.dp.toPx()
            val insetX = if (shape == CircleShape) size.height * 0.25f else 12.dp.toPx()
            val startX = insetX.coerceAtMost(size.width * 0.4f)
            val endX = (size.width - startX).coerceAtLeast(startX)
            drawLine(
                color = c.glassHighlight,
                start = Offset(startX, strokePx * 0.5f),
                end = Offset(endX, strokePx * 0.5f),
                strokeWidth = strokePx,
            )
        }
        .border(width = 1.dp, color = c.glassBorder, shape = shape)
}

/** Sombra suave de hoja de papel sobre `desk` (equivalente exacto a `.paper-light`/`.paper-dark`). */
@Composable
fun Modifier.sombraPapelCalmo(
    shape: Shape = RoundedCornerShape(16.dp),
): Modifier {
    val c = LocalPapelCalmo.current
    val elev = if (c.esOscuro) 12.dp else 6.dp
    return this
        .shadow(
            elevation = elev,
            shape = shape,
            clip = false,
            ambientColor = c.sombraPapelSpot,
            spotColor = c.sombraPapelSpot,
        )
        .clip(shape)
        .border(width = 0.5.dp, color = c.border, shape = shape)
}
