package com.conexion.apuntes.desktop.lienzo

import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Rect
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Plantilla de fondo predefinida 1:1 con `pagetemplates.ini` de Xournal++ 1.3.8 y Android.
 */
data class PlantillaFondoPreset(
    val id: String,
    val etiqueta: String,
    val estilo: EstiloFondoSolido,
    val config: String? = null,
)

/**
 * Renderizador vectorial puro sobre `org.jetbrains.skia.Canvas` para todas las plantillas
 * estándar (`plain`, `ruled`, `lined`, `graph`, `dotted`, `isodotted`, `isograph`, `staves`)
 * con nitidez infinita de zoom `0.15x` a `10x` y recoloración automática Día / Noche Mate.
 */
object RenderizadorFondoSkia {

    const val PASO_CUADRICULA_PT = 14.173228f // 5 mm exactos
    const val PASO_RENGLON_PT = 24.0f

    const val COLOR_PAPEL_CALIDO_ARGB = 0xFFFAF8F4.toInt()
    const val COLOR_PAPEL_NOCHE_ARGB = 0xFF1B1C20.toInt()
    const val COLOR_GRID_DIA_ARGB = 0xFFE4E0D8.toInt()
    const val COLOR_GRID_NOCHE_ARGB = 0xFF282B32.toInt()
    const val COLOR_MARGEN_DIA_ARGB = 0xFFE5B5B5.toInt()
    const val COLOR_MARGEN_NOCHE_ARGB = 0xFF543539.toInt()

    private val SQRT3_OVER_2 = sqrt(3f) * 0.5f

    val PALETA_COLORES_PAPEL: List<Pair<String, Int>> = listOf(
        "Blanco" to ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
        "Crema" to COLOR_PAPEL_CALIDO_ARGB,
        "Legal" to 0xFFFFF8D6.toInt(),
        "Azul" to 0xFFEEF5FF.toInt(),
        "Menta" to 0xFFEEF8F1.toInt(),
        "Oscuro" to COLOR_PAPEL_NOCHE_ARGB,
    )

    val PLANTILLAS_PRESET: List<PlantillaFondoPreset> = listOf(
        PlantillaFondoPreset("plain", "En blanco", EstiloFondoSolido.PLAIN, null),
        PlantillaFondoPreset("graph", "Cuadriculado", EstiloFondoSolido.GRAPH, null),
        PlantillaFondoPreset("graph_border", "Cuadr. borde", EstiloFondoSolido.GRAPH, ConstantesXopp.CONFIG_CUADRICULA_BORDE),
        PlantillaFondoPreset("graph_bold5", "Cuadr. 5×5", EstiloFondoSolido.GRAPH, ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5),
        PlantillaFondoPreset("ruled", "Renglones", EstiloFondoSolido.RULED, null),
        PlantillaFondoPreset("lined_left", "Margen izq.", EstiloFondoSolido.LINED, null),
        PlantillaFondoPreset("lined_right", "Margen der.", EstiloFondoSolido.LINED, ConstantesXopp.CONFIG_MARGEN_DERECHO),
        PlantillaFondoPreset("dotted", "Punteado", EstiloFondoSolido.DOTTED, null),
        PlantillaFondoPreset("isodotted", "Iso puntos", EstiloFondoSolido.ISODOTTED, null),
        PlantillaFondoPreset("isograph", "Iso cuadr.", EstiloFondoSolido.ISOGRAPH, null),
        PlantillaFondoPreset("staves", "Pentagramas", EstiloFondoSolido.STAVES, null),
    )

    fun esColorBlancoPorDefecto(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return r >= 248 && g >= 245 && b >= 240
    }

    fun esColorOscuro(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) < 88f
    }

    fun resolverColorPapelVisual(colorGuardadoArgb: Int, modoNoche: Boolean): Int =
        if (esColorBlancoPorDefecto(colorGuardadoArgb)) {
            if (modoNoche) COLOR_PAPEL_NOCHE_ARGB else COLOR_PAPEL_CALIDO_ARGB
        } else {
            colorGuardadoArgb
        }

    fun debeRecolorearTintaOscura(
        fondo: FondoPagina,
        modoNoche: Boolean,
        recolorearPdfNoche: Boolean = false,
    ): Boolean = when (fondo) {
        is FondoPagina.Solido -> (modoNoche && esColorBlancoPorDefecto(fondo.colorArgb)) || esColorOscuro(fondo.colorArgb)
        is FondoPagina.Pdf -> modoNoche && recolorearPdfNoche
        else -> false
    }

    /**
     * Filtro matricial Skia de recoloración inteligente para PDFs en **Noche Mate**:
     * invierte luminosidad preservando tonos (`invert(1) + hue-rotate(180°)`) y mapea blanco puro
     * `#FFFFFF` -> papel Noche Mate `#1B1C20` y texto negro `#000000` -> tinta suave `#E7E8EC`,
     * sin alterar jamás el archivo PDF ni las anotaciones guardadas/exportadas.
     */
    fun crearFiltroRecoloracionPdfNoche(): ColorFilter = ColorFilter.makeMatrix(
        ColorMatrix(
            0.4592f, -1.1440f, -0.1152f, 0f, 0.906f,
            -0.3408f, -0.3440f, -0.1152f, 0f, 0.910f,
            -0.3408f, -1.1440f, 0.6848f, 0f, 0.925f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )

    fun dibujarFondoSolido(
        canvas: Canvas,
        pagina: Pagina,
        fondo: FondoPagina.Solido,
        regionPt: RectanguloPt = RectanguloPt(0f, 0f, pagina.width, pagina.height),
        pxPorPt: Float = 1f,
        modoNoche: Boolean = false,
        pintarRellenoPapel: Boolean = true,
    ) {
        val papelVisual = resolverColorPapelVisual(fondo.colorArgb, modoNoche)
        if (pintarRellenoPapel) {
            Paint().use { pFondo ->
                pFondo.mode = PaintMode.FILL
                pFondo.color = papelVisual
                canvas.drawRect(
                    Rect.makeLTRB(regionPt.left, regionPt.top, regionPt.right, regionPt.bottom),
                    pFondo,
                )
            }
        }
        if (fondo.estilo == EstiloFondoSolido.PLAIN) return

        val params = fondo.parametrosConfig()
        val fondoEsOscuro = (modoNoche && esColorBlancoPorDefecto(fondo.colorArgb)) || esColorOscuro(fondo.colorArgb)
        val colorGrid = if (fondoEsOscuro) COLOR_GRID_NOCHE_ARGB else COLOR_GRID_DIA_ARGB
        val colorMargen = if (fondoEsOscuro) COLOR_MARGEN_NOCHE_ARGB else COLOR_MARGEN_DIA_ARGB
        val grosorFinoPt = max(0.45f, 1.0f / pxPorPt.coerceAtLeast(0.5f))

        Paint().use { paint ->
            paint.isAntiAlias = true
            paint.mode = PaintMode.STROKE
            paint.color = colorGrid
            paint.strokeWidth = grosorFinoPt

            when (fondo.estilo) {
                EstiloFondoSolido.GRAPH -> {
                    val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                    val margen = params["m1"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
                    val negritaCada = params["bli"]?.toIntOrNull()?.takeIf { it > 1 } ?: 0
                    val anchoNegrita = params["blw"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 1.45f

                    val minX = max(margen, regionPt.left)
                    val maxX = min(pagina.width - margen, regionPt.right)
                    val minY = max(margen, regionPt.top)
                    val maxY = min(pagina.height - margen, regionPt.bottom)

                    val colIni = max(0, floor((minX - margen) / paso).toInt())
                    val colFin = ceil((maxX - margen) / paso).toInt()
                    for (c in colIni..colFin) {
                        val x = margen + c * paso
                        if (x < minX - 0.1f || x > maxX + 0.1f) continue
                        paint.strokeWidth = if (negritaCada > 0 && c % negritaCada == 0) grosorFinoPt * anchoNegrita else grosorFinoPt
                        canvas.drawLine(x, minY, x, maxY, paint)
                    }

                    val filaIni = max(0, floor((minY - margen) / paso).toInt())
                    val filaFin = ceil((maxY - margen) / paso).toInt()
                    for (f in filaIni..filaFin) {
                        val y = margen + f * paso
                        if (y < minY - 0.1f || y > maxY + 0.1f) continue
                        paint.strokeWidth = if (negritaCada > 0 && f % negritaCada == 0) grosorFinoPt * anchoNegrita else grosorFinoPt
                        canvas.drawLine(minX, y, maxX, y, paint)
                    }
                }

                EstiloFondoSolido.RULED, EstiloFondoSolido.LINED -> {
                    val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: PASO_RENGLON_PT
                    val topEncabezado = params["m1"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 80f
                    val filaIni = max(0, floor((regionPt.top - topEncabezado) / paso).toInt())
                    val filaFin = ceil((regionPt.bottom - topEncabezado) / paso).toInt()
                    for (f in filaIni..filaFin) {
                        val y = topEncabezado + f * paso
                        if (y < topEncabezado - 0.1f || y > pagina.height) continue
                        if (y in regionPt.top..regionPt.bottom) {
                            canvas.drawLine(regionPt.left, y, regionPt.right, y, paint)
                        }
                    }

                    if (fondo.estilo == EstiloFondoSolido.LINED) {
                        val margenX = params["m1"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 72f
                        val derecho = params["ma"] == "1" || params["m1"]?.toFloatOrNull()?.let { it < 0f } == true
                        val xLinea = if (derecho) pagina.width - margenX else margenX
                        if (xLinea in (regionPt.left - 2f)..(regionPt.right + 2f)) {
                            paint.color = colorMargen
                            paint.strokeWidth = max(0.8f, grosorFinoPt * 1.25f)
                            canvas.drawLine(xLinea, regionPt.top, xLinea, regionPt.bottom, paint)
                        }
                    }
                }

                EstiloFondoSolido.DOTTED -> {
                    val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                    val radio = max(0.7f, grosorFinoPt * 1.15f)
                    paint.mode = PaintMode.FILL
                    val cIni = max(1, floor(regionPt.left / paso).toInt())
                    val cFin = ceil(regionPt.right / paso).toInt()
                    val fIni = max(1, floor(regionPt.top / paso).toInt())
                    val fFin = ceil(regionPt.bottom / paso).toInt()
                    for (f in fIni..fFin) {
                        val y = f * paso
                        if (y >= pagina.height) continue
                        for (c in cIni..cFin) {
                            val x = c * paso
                            if (x < pagina.width) canvas.drawCircle(x, y, radio, paint)
                        }
                    }
                }

                EstiloFondoSolido.ISODOTTED -> {
                    val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: PASO_CUADRICULA_PT
                    val pasoY = paso * SQRT3_OVER_2
                    val radio = max(0.7f, grosorFinoPt * 1.15f)
                    paint.mode = PaintMode.FILL
                    val fIni = max(0, floor(regionPt.top / pasoY).toInt())
                    val fFin = ceil(regionPt.bottom / pasoY).toInt()
                    for (f in fIni..fFin) {
                        val y = f * pasoY
                        if (y > pagina.height) continue
                        val offset = if (f % 2 == 1) paso * 0.5f else 0f
                        val cIni = max(0, floor((regionPt.left - offset) / paso).toInt())
                        val cFin = ceil((regionPt.right - offset) / paso).toInt()
                        for (c in cIni..cFin) {
                            val x = offset + c * paso
                            if (x in 0f..pagina.width) canvas.drawCircle(x, y, radio, paint)
                        }
                    }
                }

                EstiloFondoSolido.ISOGRAPH -> {
                    val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: PASO_CUADRICULA_PT
                    val dx = paso * SQRT3_OVER_2
                    val cIni = max(0, floor(regionPt.left / dx).toInt())
                    val cFin = ceil(regionPt.right / dx).toInt()
                    for (c in cIni..cFin) {
                        val x = c * dx
                        if (x in 0f..pagina.width) canvas.drawLine(x, regionPt.top, x, regionPt.bottom, paint)
                    }
                    // Diagonales ±30°
                    val pendiente = 1f / sqrt(3f)
                    var y0 = -pagina.width * pendiente
                    while (y0 < pagina.height + pagina.width * pendiente) {
                        canvas.drawLine(0f, y0, pagina.width, y0 + pagina.width * pendiente, paint)
                        canvas.drawLine(0f, y0, pagina.width, y0 - pagina.width * pendiente, paint)
                        y0 += paso
                    }
                }

                EstiloFondoSolido.STAVES -> {
                    val espacioLinea = 6f
                    val espacioPentagrama = 68f
                    var top = 64f
                    while (top + espacioLinea * 4f < pagina.height - 40f) {
                        if (top + espacioLinea * 4f >= regionPt.top && top <= regionPt.bottom) {
                            for (l in 0..4) {
                                val y = top + l * espacioLinea
                                canvas.drawLine(max(36f, regionPt.left), y, min(pagina.width - 36f, regionPt.right), y, paint)
                            }
                        }
                        top += espacioPentagrama
                    }
                }

                EstiloFondoSolido.PLAIN -> Unit
            }
        }
    }
}
