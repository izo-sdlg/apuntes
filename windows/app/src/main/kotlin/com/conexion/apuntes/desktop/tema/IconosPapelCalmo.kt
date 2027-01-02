package com.conexion.apuntes.desktop.tema

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Conjunto completo de iconos vectoriales SVG 1:1 de «Papel Calmo»
 * (transcritos exactamente desde `ICONS` en `diseno/maqueta_papel_calmo.html`).
 *
 * Trazo monocromo `1.75dp` (`StrokeCap.Round`, `StrokeJoin.Round`), viewport 24×24.
 */
object IconosPapelCalmo {

    private fun construir(
        nombre: String,
        trazo: Float = 1.75f,
        vararg rutasSvg: String,
    ): ImageVector {
        val builder = ImageVector.Builder(
            name = nombre,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        val pincel = SolidColor(Color.Black)
        for (d in rutasSvg) {
            builder.addPath(
                pathData = addPathNodes(d),
                stroke = pincel,
                strokeLineWidth = trazo,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }

    val Back: ImageVector by lazy {
        construir("back", 1.8f, "M15 18l-6-6 6-6")
    }

    val Pen: ImageVector by lazy {
        construir(
            "pen",
            1.75f,
            "M17 3a2.85 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z",
            "M15 5l4 4",
        )
    }

    val Highlighter: ImageVector by lazy {
        construir(
            "highlighter",
            1.75f,
            "M9 11l-6 6v3h9l3-3",
            "M22 12l-4.6 4.6a2 2 0 0 1-2.8 0l-5.2-5.2a2 2 0 0 1 0-2.8L14 4",
        )
    }

    val Eraser: ImageVector by lazy {
        construir(
            "eraser",
            1.75f,
            "M7 21l-4.3-4.3c-1-1-1-2.5 0-3.4l9.6-9.6c1-1 2.5-1 3.4 0l5.6 5.6c1 1 1 2.5 0 3.4L13 21",
            "M22 21H7",
            "M5 11l9 9",
        )
    }

    val Lasso: ImageVector by lazy {
        construir(
            "lasso",
            1.75f,
            "M7 22a5 5 0 0 1-2-4",
            "M3.3 14A6.8 6.8 0 0 1 2 10c0-4.4 4.5-8 10-8s10 3.6 10 8-4.5 8-10 8a12 12 0 0 1-5-1",
            "M5 14a2 2 0 1 0 0 4a2 2 0 1 0 0-4Z",
        )
    }

    val Ruler: ImageVector by lazy {
        construir(
            "ruler",
            1.75f,
            "M21.3 15.3a2.4 2.4 0 0 1 0 3.4l-2.6 2.6a2.4 2.4 0 0 1-3.4 0L2.7 8.7a2.41 2.41 0 0 1 0-3.4l2.6-2.6a2.41 2.41 0 0 1 3.4 0Z",
            "M14.5 12.5l2-2",
            "M11.5 9.5l2-2",
            "M8.5 6.5l2-2",
            "M17.5 15.5l2-2",
        )
    }

    val Setsquare: ImageVector by lazy {
        construir(
            "setsquare",
            1.75f,
            "M3 20h18L3 4v16Z",
            "M7 16h5.5L7 10.5V16Z",
        )
    }

    val Compass: ImageVector by lazy {
        construir(
            "compass",
            1.75f,
            "M12 3a2 2 0 1 0 0 4a2 2 0 1 0 0-4Z",
            "M10.8 6.7L5 21",
            "M13.2 6.7L19 21",
            "M6.5 15.5a9 9 0 0 0 11 0",
        )
    }

    val Shapes: ImageVector by lazy {
        construir(
            "shapes",
            1.75f,
            "M8.3 10a0.7 0.7 0 0 1-0.626-1.079L11.4 3a0.7 0.7 0 0 1 1.198-0.043L16.3 8.9a0.7 0.7 0 0 1-0.572 1.1Z",
            "M4 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-5a1 1 0 0 1 1-1Z",
            "M17.5 14a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7Z",
        )
    }

    val VSpace: ImageVector by lazy {
        construir(
            "vspace",
            1.75f,
            "M4 12h16",
            "M12 3l-3 3h6Z",
            "M12 21l-3-3h6Z",
        )
    }

    val Plus: ImageVector by lazy {
        construir("plus", 1.9f, "M12 5v14", "M5 12h14")
    }

    val Undo: ImageVector by lazy {
        construir(
            "undo",
            1.75f,
            "M9 14L4 9l5-5",
            "M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5a5.5 5.5 0 0 1-5.5 5.5H11",
        )
    }

    val Redo: ImageVector by lazy {
        construir(
            "redo",
            1.75f,
            "M15 14l5-5-5-5",
            "M20 9H9.5A5.5 5.5 0 0 0 4 14.5A5.5 5.5 0 0 0 9.5 20H13",
        )
    }

    val Layers: ImageVector by lazy {
        construir(
            "layers",
            1.75f,
            "M12.83 2.18a2 2 0 0 0-1.66 0L2.6 6.08a1 1 0 0 0 0 1.83l8.58 3.91a2 2 0 0 0 1.66 0l8.58-3.9a1 1 0 0 0 0-1.83Z",
            "M22 12.65l-9.17 4.16a2 2 0 0 1-1.66 0L2 12.65",
            "M22 17.65l-9.17 4.16a2 2 0 0 1-1.66 0L2 17.65",
        )
    }

    val Pin: ImageVector by lazy {
        construir(
            "pin",
            1.8f,
            "M12 17v5",
            "M9 10.76a2 2 0 0 1-1.11 1.79l-1.78 0.9A2 2 0 0 0 5 15.24V16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-0.76a2 2 0 0 0-1.11-1.79l-1.78-0.9A2 2 0 0 1 15 10.76V7a1 1 0 0 1 1-1 2 2 0 0 0 0-4H8a2 2 0 0 0 0 4 1 1 0 0 1 1 1Z",
        )
    }

    val Swap: ImageVector by lazy {
        construir(
            "swap",
            1.8f,
            "M16 3l4 4-4 4",
            "M20 7H4",
            "M8 21l-4-4 4-4",
            "M4 17h16",
        )
    }

    val Hand: ImageVector by lazy {
        construir(
            "hand",
            1.75f,
            "M18 11V6a2 2 0 0 0-4 0v4",
            "M14 10V4a2 2 0 0 0-4 0v6",
            "M10 10.5V6a2 2 0 0 0-4 0v8",
            "M18 8a2 2 0 1 1 4 0v6a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.86-5.99-2.34l-3.6-3.6a2 2 0 0 1 2.83-2.82L7 15",
        )
    }

    val ChevDown: ImageVector by lazy {
        construir("chevDown", 1.9f, "M6 9l6 6 6-6")
    }

    val Close: ImageVector by lazy {
        construir("close", 2.0f, "M18 6L6 18", "M6 6l12 12")
    }

    val Check: ImageVector by lazy {
        construir("check", 2.2f, "M20 6L9 17L4 12")
    }

    val Search: ImageVector by lazy {
        construir(
            "search",
            1.8f,
            "M11 3a8 8 0 1 0 0 16a8 8 0 1 0 0-16Z",
            "M21 21l-4.3-4.3",
        )
    }

    val Pc: ImageVector by lazy {
        construir(
            "pc",
            1.8f,
            "M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z",
            "M8 21h8",
            "M12 17v4",
        )
    }

    val Cloud: ImageVector by lazy {
        construir(
            "cloud",
            1.8f,
            "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z",
        )
    }

    val Sync: ImageVector by lazy {
        construir(
            "sync",
            1.8f,
            "M21 12a9 9 0 0 0-9-9 9.75 9.75 0 0 0-6.74 2.74L3 8",
            "M3 3v5h5",
            "M3 12a9 9 0 0 0 9 9 9.75 9.75 0 0 0 6.74-2.74L21 16",
            "M16 16h5v5",
        )
    }

    val Sidebar: ImageVector by lazy {
        construir(
            "sidebar",
            1.75f,
            "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z",
            "M9 3v18",
        )
    }

    val Sort: ImageVector by lazy {
        construir(
            "sort",
            1.75f,
            "M3 6h13",
            "M3 12h9",
            "M3 18h5",
            "M16 15l3 3 3-3",
            "M19 8v10",
        )
    }

    val Edit: ImageVector by lazy {
        construir(
            "edit",
            1.75f,
            "M12 20h9",
            "M16.5 3.5a2.12 2.12 0 1 1 3 3L7 19l-4 1 1-4Z",
        )
    }

    val FilePdf: ImageVector by lazy {
        construir(
            "filePdf",
            1.75f,
            "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z",
            "M14 2v6h6",
            "M8 13h8",
            "M8 17h5",
        )
    }

    val Sun: ImageVector by lazy {
        construir(
            "sun",
            1.75f,
            "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8Z",
            "M12 2v2",
            "M12 20v2",
            "M4.93 4.93l1.41 1.41",
            "M17.66 17.66l1.41 1.41",
            "M2 12h2",
            "M20 12h2",
            "M6.34 17.66l-1.41 1.41",
            "M19.07 4.93l-1.41 1.41",
        )
    }

    val Moon: ImageVector by lazy {
        construir(
            "moon",
            1.75f,
            "M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z",
        )
    }

    val TypeText: ImageVector by lazy {
        construir(
            "typeText",
            1.75f,
            "M4 7V5h16v2",
            "M12 5v14",
            "M9 19h6",
        )
    }

    val LaserPointer: ImageVector by lazy {
        construir(
            "laser",
            1.75f,
            "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6Z",
            "M12 2v3",
            "M12 19v3",
            "M2 12h3",
            "M19 12h3",
            "M4.93 4.93l2.12 2.12",
            "M16.95 16.95l2.12 2.12",
            "M4.93 19.07l2.12-2.12",
            "M16.95 7.05l2.12-2.12",
        )
    }

    val Copy: ImageVector by lazy {
        construir(
            "copy",
            1.75f,
            "M9 9h10a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2Z",
            "M5 15H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v1",
        )
    }

    val Trash: ImageVector by lazy {
        construir(
            "trash",
            1.75f,
            "M3 6h18",
            "M8 6V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v2",
            "M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6",
        )
    }

    val Audio: ImageVector by lazy {
        construir(
            "audio",
            1.8f,
            "M4 10v4",
            "M8 7v10",
            "M12 4v16",
            "M16 7v10",
            "M20 10v4",
        )
    }
}

/**
 * Renderizador liviano de [ImageVector] tintado sin depender de Material 3 `Icon`.
 */
@Composable
fun IconoCalmo(
    icono: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    tamano: Dp = 16.dp,
) {
    val painter = rememberVectorPainter(image = icono)
    Canvas(modifier = modifier.size(tamano)) {
        with(painter) {
            draw(
                size = size,
                colorFilter = ColorFilter.tint(tint),
            )
        }
    }
}

/**
 * Icono oficial vectorial de ventana «Papel Calmo · Trazo Vivo» (Propuesta A),
 * fiel 1:1 a `ic_launcher_background.xml` + `ic_launcher_foreground.xml`.
 */
object IconoVentanaPapelCalmo : Painter() {
    override val intrinsicSize: Size = Size(256f, 256f)

    override fun DrawScope.onDraw() {
        val w = size.width
        val h = size.height
        val s = minOf(w, h) / 108f

        // Fondo Papel Cálido (#FDFBF7 -> #EFEAE0) con esquinas redondeadas estilo Windows 11
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFFDFBF7), Color(0xFFEFEAE0)),
            ),
            cornerRadius = CornerRadius(22f * s, 22f * s),
            size = Size(w, h),
        )

        // Cuadrícula fina (paso 12 unidades en viewport 108)
        val gridColor = Color(0xD1E3DDD2)
        val gridStroke = 1.0f * s
        for (p in 18..90 step 12) {
            val pos = p * s
            drawLine(gridColor, Offset(pos, 6f * s), Offset(pos, 102f * s), strokeWidth = gridStroke)
            drawLine(gridColor, Offset(6f * s, pos), Offset(102f * s, pos), strokeWidth = gridStroke)
        }

        // Línea de margen rosa pálido (x = 33.5)
        drawLine(
            color = Color(0xD9E5B4B4),
            start = Offset(33.5f * s, 6f * s),
            end = Offset(33.5f * s, 102f * s),
            strokeWidth = 1.3f * s,
        )

        // Resalte amarillo cálido suave
        drawRoundRect(
            color = Color(0x7AFFDE5C),
            topLeft = Offset(28f * s, 34f * s),
            size = Size(32f * s, 7.5f * s),
            cornerRadius = CornerRadius(3.75f * s, 3.75f * s),
        )

        // Línea guía de encabezado
        drawLine(
            color = Color(0x8C7E8188),
            start = Offset(31f * s, 38f * s),
            end = Offset(54f * s, 38f * s),
            strokeWidth = 2.0f * s,
            cap = StrokeCap.Round,
        )

        // Trazo caligráfico Azul Apple (#007AFF)
        val trazo = Path().apply {
            moveTo(27.5f * s, 69.5f * s)
            cubicTo(35f * s, 68.5f * s, 38f * s, 48.5f * s, 46.5f * s, 48.5f * s)
            cubicTo(53.5f * s, 48.5f * s, 50.5f * s, 65.5f * s, 58.5f * s, 64.5f * s)
            cubicTo(62f * s, 64f * s, 64f * s, 60.5f * s, 65.5f * s, 58f * s)
        }
        drawPath(
            path = trazo,
            color = Color(0xFF007AFF),
            style = Stroke(width = 4.4f * s, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Stylus minimalista inclinado +34° descansando en (65.5, 58)
        translate(left = 65.5f * s, top = 58f * s) {
            rotate(degrees = 34f, pivot = Offset.Zero) {
                val cono = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(-3.5f * s, -8f * s)
                    lineTo(3.5f * s, -8f * s)
                    close()
                }
                drawPath(cono, Color(0xFFE8E2D6))

                val punta = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(-1.4f * s, -3.4f * s)
                    lineTo(1.4f * s, -3.4f * s)
                    close()
                }
                drawPath(punta, Color(0xFF007AFF))

                drawRoundRect(
                    color = Color(0xFF23262E),
                    topLeft = Offset(-3.5f * s, -24f * s),
                    size = Size(7f * s, 16.4f * s),
                    cornerRadius = CornerRadius(2.6f * s, 2.6f * s),
                )

                drawRect(
                    color = Color(0xFF007AFF),
                    topLeft = Offset(-3.5f * s, -10.8f * s),
                    size = Size(7f * s, 2.3f * s),
                )
            }
        }
    }
}
