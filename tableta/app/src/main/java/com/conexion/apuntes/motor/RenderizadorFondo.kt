package com.conexion.apuntes.motor

import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Plantilla de fondo predefinida seleccionable desde la UI del Editor y Biblioteca,
 * alineada 1:1 con `pagetemplates.ini` de Xournal++ 1.3.8.
 */
data class PlantillaFondoPreset(
    val id: String,
    val etiqueta: String,
    val estilo: EstiloFondoSolido,
    val config: String? = null,
)

/**
 * Renderizador vectorial puro de plantillas de fondo (`plain`, `ruled`, `lined`, `graph`,
 * `dotted`, `isodotted`, `isograph`, `staves`) a resolución infinita en coordenadas `pt`.
 *
 * Compartido entre:
 * - [CacheTeselas] (pantalla 120 Hz hasta zoom `10x`, Día y Noche Mate)
 * - `ExportadorPdf` (`F3.7`, exportación vectorial PDF exacta)
 */
object RenderizadorFondo {

    const val PASO_CUADRICULA_PT = 14.173228f // 5 mm exactos (Xournal++ 1.3.8)
    const val PASO_RENGLON_PT = 24.0f

    const val COLOR_PAPEL_CALIDO_ARGB = 0xFFFAF8F4.toInt()
    const val COLOR_PAPEL_NOCHE_ARGB = 0xFF191B20.toInt()
    const val COLOR_PAPEL_BLANCO_PDF_ARGB = 0xFFFAF8F4.toInt()

    const val COLOR_GRID_DIA_ARGB = 0xFFE4E0D8.toInt()
    const val COLOR_GRID_NOCHE_ARGB = 0xFF282B32.toInt()
    const val COLOR_MARGEN_DIA_ARGB = 0xFFE5B5B5.toInt()
    const val COLOR_MARGEN_NOCHE_ARGB = 0xFF543539.toInt()

    private val SQRT3 = sqrt(3f)
    private val SQRT3_OVER_2 = SQRT3 * 0.5f

    /** Colores de papel suaves disponibles en el selector de página (compatible con `.xopp`). */
    val PALETA_COLORES_PAPEL: List<Pair<String, Int>> = listOf(
        "Blanco" to ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
        "Crema" to 0xFFFAF8F4.toInt(),
        "Legal" to 0xFFFFF8D6.toInt(),
        "Azul" to 0xFFEEF5FF.toInt(),
        "Menta" to 0xFFEEF8F1.toInt(),
        "Oscuro" to COLOR_PAPEL_NOCHE_ARGB,
    )

    /** Catálogo completo de plantillas vectoriales compatibles con `pagetemplates.ini` de Xournal++ 1.3.8. */
    val PLANTILLAS_PRESET: List<PlantillaFondoPreset> = listOf(
        PlantillaFondoPreset("plain", "En blanco", EstiloFondoSolido.PLAIN, null),
        PlantillaFondoPreset("graph", "Cuadriculado", EstiloFondoSolido.GRAPH, null),
        PlantillaFondoPreset(
            "graph_border",
            "Cuadr. borde",
            EstiloFondoSolido.GRAPH,
            ConstantesXopp.CONFIG_CUADRICULA_BORDE,
        ),
        PlantillaFondoPreset(
            "graph_bold5",
            "Cuadr. 5×5",
            EstiloFondoSolido.GRAPH,
            ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
        ),
        PlantillaFondoPreset("ruled", "Renglones", EstiloFondoSolido.RULED, null),
        PlantillaFondoPreset("lined_left", "Margen izq.", EstiloFondoSolido.LINED, null),
        PlantillaFondoPreset(
            "lined_right",
            "Margen der.",
            EstiloFondoSolido.LINED,
            ConstantesXopp.CONFIG_MARGEN_DERECHO,
        ),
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

    /**
     * Resuelve el color visual del papel en pantalla (Papel Cálido / Noche Mate) sin alterar el
     * color real guardado en `.xopp`. Para exportación PDF pasa `paraExportacionPdf = true`.
     */
    fun resolverColorPapelVisual(
        colorGuardadoArgb: Int,
        modoNoche: Boolean,
        paraExportacionPdf: Boolean = false,
    ): Int {
        if (paraExportacionPdf) return colorGuardadoArgb
        return if (esColorBlancoPorDefecto(colorGuardadoArgb)) {
            if (modoNoche) COLOR_PAPEL_NOCHE_ARGB else COLOR_PAPEL_CALIDO_ARGB
        } else {
            colorGuardadoArgb
        }
    }

    /** Indica si las tintas negras deben recolorearse a claro cálido `#EAE8E3` sobre esta hoja. */
    fun debeRecolorearTintaOscura(
        fondo: FondoPagina,
        modoNoche: Boolean,
        recolorearPdfNoche: Boolean = false,
        ocultarFondo: Boolean = false,
    ): Boolean {
        if (ocultarFondo) return modoNoche
        return when (fondo) {
            is FondoPagina.Solido -> (modoNoche && esColorBlancoPorDefecto(fondo.colorArgb)) || esColorOscuro(fondo.colorArgb)
            is FondoPagina.Pdf -> modoNoche && recolorearPdfNoche
            else -> false
        }
    }

    /**
     * Matriz de recoloración inteligente para PDFs en **Noche Mate** (offsets en escala `0..255`
     * de Android `ColorMatrix`, equivalente exacto 1:1 a la matriz Skia `0..1` de Windows):
     * mapea blanco puro `#FFFFFF` → papel Noche Mate y negro `#000000` → tinta clara `#E7E8EC`,
     * sin alterar jamás el PDF original en disco ni la exportación.
     */
    val MATRIZ_RECOLOR_PDF_NOCHE: FloatArray = floatArrayOf(
        0.4592f, -1.1440f, -0.1152f, 0f, 231.03f,
        -0.3408f, -0.3440f, -0.1152f, 0f, 232.05f,
        -0.3408f, -1.1440f, 0.6848f, 0f, 235.875f,
        0f, 0f, 0f, 1f, 0f,
    )

    fun crearFiltroRecoloracionPdfNoche(): ColorMatrixColorFilter =
        ColorMatrixColorFilter(ColorMatrix(MATRIZ_RECOLOR_PDF_NOCHE))

    /** Evaluación pura JVM de [MATRIZ_RECOLOR_PDF_NOCHE] sobre un color ARGB (ideal para tests unitarios). */
    fun aplicarMatrizRecolorPdfNocheArgb(argb: Int): Int {
        val m = MATRIZ_RECOLOR_PDF_NOCHE
        val a = (argb ushr 24) and 0xFF
        val r = ((argb ushr 16) and 0xFF).toFloat()
        val g = ((argb ushr 8) and 0xFF).toFloat()
        val b = (argb and 0xFF).toFloat()
        val nr = (m[0] * r + m[1] * g + m[2] * b + m[4]).toInt().coerceIn(0, 255)
        val ng = (m[5] * r + m[6] * g + m[7] * b + m[9]).toInt().coerceIn(0, 255)
        val nb = (m[10] * r + m[11] * g + m[12] * b + m[14]).toInt().coerceIn(0, 255)
        return (a shl 24) or (nr shl 16) or (ng shl 8) or nb
    }

    /**
     * Dibuja un [FondoPagina.Solido] (color de hoja opcional + plantilla vectorial) sobre un [Canvas]
     * ya escalado/trasladado a coordenadas `pt` de la página, recortando el dibujo a [regionPt].
     *
     * @param pintarRellenoPapel si `true`, pinta el rectángulo [regionPt] con el color de fondo resuelto.
     * @param paraExportacionPdf si `true`, usa grosores exactos PostScript (`0.5 pt`) y colores reales de impresión.
     */
    fun dibujarFondoSolido(
        canvas: Canvas,
        pagina: Pagina,
        fondo: FondoPagina.Solido,
        regionPt: RectanguloPt = RectanguloPt(0f, 0f, pagina.width, pagina.height),
        pxPorPt: Float = 1f,
        modoNoche: Boolean = false,
        pintarRellenoPapel: Boolean = false,
        paraExportacionPdf: Boolean = false,
    ) {
        val papelVisual = resolverColorPapelVisual(fondo.colorArgb, modoNoche, paraExportacionPdf)
        if (pintarRellenoPapel) {
            val paintFondo = Paint().apply {
                style = Paint.Style.FILL
                color = papelVisual
            }
            canvas.drawRect(regionPt.left, regionPt.top, regionPt.right, regionPt.bottom, paintFondo)
        }

        if (fondo.estilo == EstiloFondoSolido.PLAIN) return

        val params = fondo.parametrosConfig()
        val fondoEsOscuro = !paraExportacionPdf && (
            (modoNoche && esColorBlancoPorDefecto(fondo.colorArgb)) || esColorOscuro(fondo.colorArgb)
            )
        val colorGrid = if (fondoEsOscuro) COLOR_GRID_NOCHE_ARGB else COLOR_GRID_DIA_ARGB
        val colorMargen = if (fondoEsOscuro) COLOR_MARGEN_NOCHE_ARGB else COLOR_MARGEN_DIA_ARGB

        // Hairline nítido a cualquier zoom (en pantalla 0.25x..10x y en PDF 0.5pt)
        val grosorFinoPt = if (paraExportacionPdf) {
            0.5f
        } else {
            max(0.45f, 1.0f / pxPorPt.coerceAtLeast(0.5f))
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorGrid
            strokeWidth = grosorFinoPt
            style = Paint.Style.STROKE
        }

        when (fondo.estilo) {
            EstiloFondoSolido.GRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                val margen = params["m1"]?.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f
                val boldCada = params["bli"]?.toIntOrNull()?.takeIf { it > 0 } ?: 0
                val boldFactor = params["blw"]?.toFloatOrNull()?.takeIf { it > 0f } ?: 1.8f

                val leftLim = margen
                val rightLim = max(leftLim, pagina.width - margen)
                val topLim = margen
                val botLim = max(topLim, pagina.height - margen)

                val xIniIdx = max(0, floor((max(regionPt.left, leftLim) - leftLim) / paso).toInt())
                val xFinIdx = ceil((min(regionPt.right, rightLim) - leftLim) / paso).toInt()
                for (i in xIniIdx..xFinIdx) {
                    val x = leftLim + i * paso
                    if (x < leftLim - 0.1f || x > rightLim + 0.1f) continue
                    val esNegrita = boldCada > 0 && i % boldCada == 0
                    paint.strokeWidth = if (esNegrita) grosorFinoPt * (1f + boldFactor * 0.6f) else grosorFinoPt
                    canvas.drawLine(x, max(topLim, regionPt.top), x, min(botLim, regionPt.bottom), paint)
                }

                val yIniIdx = max(0, floor((max(regionPt.top, topLim) - topLim) / paso).toInt())
                val yFinIdx = ceil((min(regionPt.bottom, botLim) - topLim) / paso).toInt()
                for (j in yIniIdx..yFinIdx) {
                    val y = topLim + j * paso
                    if (y < topLim - 0.1f || y > botLim + 0.1f) continue
                    val esNegrita = boldCada > 0 && j % boldCada == 0
                    paint.strokeWidth = if (esNegrita) grosorFinoPt * (1f + boldFactor * 0.6f) else grosorFinoPt
                    canvas.drawLine(max(leftLim, regionPt.left), y, min(rightLim, regionPt.right), y, paint)
                }

                if (margen > 0f && params["rm"] == "1") {
                    paint.strokeWidth = grosorFinoPt * 1.4f
                    canvas.drawRect(leftLim, topLim, rightLim, botLim, paint)
                }
            }

            EstiloFondoSolido.RULED, EstiloFondoSolido.LINED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 4f } ?: PASO_RENGLON_PT
                val encabezado = 72f
                val pie = 24f
                val yIni = max(
                    encabezado,
                    floor((regionPt.top - encabezado) / paso).coerceAtLeast(0f) * paso + encabezado,
                )
                var y = yIni
                while (y <= min(pagina.height - pie, regionPt.bottom + paso)) {
                    if (y >= encabezado - 0.1f) {
                        canvas.drawLine(regionPt.left, y, regionPt.right, y, paint)
                    }
                    y += paso
                }

                if (fondo.estilo == EstiloFondoSolido.LINED) {
                    // m1 positivo = margen izquierdo (72pt defecto); m1 negativo (ej. m1=-72) = margen derecho
                    val m1 = params["m1"]?.toFloatOrNull() ?: 72f
                    val xMargen = if (m1 < 0f) pagina.width + m1 else m1
                    if (xMargen in (regionPt.left - 4f)..(regionPt.right + 4f)) {
                        paint.color = colorMargen
                        paint.strokeWidth = grosorFinoPt * 1.35f
                        canvas.drawLine(xMargen, regionPt.top, xMargen, regionPt.bottom, paint)
                    }
                }
            }

            EstiloFondoSolido.DOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                paint.style = Paint.Style.FILL
                val radio = if (paraExportacionPdf) 0.75f else max(0.65f, 1.25f / pxPorPt.coerceAtLeast(0.75f))
                val ix0 = max(1, floor(regionPt.left / paso).toInt())
                val ix1 = min(floor(pagina.width / paso).toInt(), ceil(regionPt.right / paso).toInt())
                val iy0 = max(1, floor(regionPt.top / paso).toInt())
                val iy1 = min(floor(pagina.height / paso).toInt(), ceil(regionPt.bottom / paso).toInt())
                for (iy in iy0..iy1) {
                    val y = iy * paso
                    for (ix in ix0..ix1) {
                        canvas.drawCircle(ix * paso, y, radio, paint)
                    }
                }
            }

            EstiloFondoSolido.ISODOTTED -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                val dy = paso * SQRT3_OVER_2
                paint.style = Paint.Style.FILL
                val radio = if (paraExportacionPdf) 0.75f else max(0.65f, 1.25f / pxPorPt.coerceAtLeast(0.75f))
                val fila0 = max(1, floor(regionPt.top / dy).toInt())
                val fila1 = min(floor(pagina.height / dy).toInt(), ceil(regionPt.bottom / dy).toInt())
                for (fila in fila0..fila1) {
                    val y = fila * dy
                    val despX = if (fila % 2 == 0) 0f else paso * 0.5f
                    val ix0 = max(0, floor((regionPt.left - despX) / paso).toInt())
                    val ix1 = ceil((regionPt.right - despX) / paso).toInt()
                    for (ix in ix0..ix1) {
                        val x = despX + ix * paso
                        if (x in 0f..pagina.width) {
                            canvas.drawCircle(x, y, radio, paint)
                        }
                    }
                }
            }

            EstiloFondoSolido.ISOGRAPH -> {
                val paso = params["r1"]?.toFloatOrNull()?.takeIf { it > 2f } ?: PASO_CUADRICULA_PT
                val pasoX = paso * SQRT3_OVER_2
                val ix0 = max(0, floor(regionPt.left / pasoX).toInt())
                val ix1 = ceil(regionPt.right / pasoX).toInt()
                for (ix in ix0..ix1) {
                    val x = ix * pasoX
                    if (x in 0f..pagina.width) {
                        canvas.drawLine(x, regionPt.top, x, regionPt.bottom, paint)
                    }
                }
                val pendiente = 1f / SQRT3
                val pasoC = paso
                val minC1 = floor((regionPt.top - regionPt.right * pendiente) / pasoC).toInt() - 1
                val maxC1 = ceil((regionPt.bottom - regionPt.left * pendiente) / pasoC).toInt() + 1
                for (k in minC1..maxC1) {
                    val c = k * pasoC
                    canvas.drawLine(
                        regionPt.left,
                        c + regionPt.left * pendiente,
                        regionPt.right,
                        c + regionPt.right * pendiente,
                        paint,
                    )
                }
                val minC2 = floor((regionPt.top + regionPt.left * pendiente) / pasoC).toInt() - 1
                val maxC2 = ceil((regionPt.bottom + regionPt.right * pendiente) / pasoC).toInt() + 1
                for (k in minC2..maxC2) {
                    val c = k * pasoC
                    canvas.drawLine(
                        regionPt.left,
                        c - regionPt.left * pendiente,
                        regionPt.right,
                        c - regionPt.right * pendiente,
                        paint,
                    )
                }
            }

            EstiloFondoSolido.STAVES -> {
                val margenX = 40f
                val pasoLinea = 7.5f
                val pasoPentagrama = 72f
                val inicioY = 64f
                var base = inicioY
                while (base < pagina.height - 40f) {
                    if (base + 4f * pasoLinea >= regionPt.top && base <= regionPt.bottom) {
                        for (i in 0..4) {
                            val y = base + i * pasoLinea
                            canvas.drawLine(
                                max(margenX, regionPt.left),
                                y,
                                min(pagina.width - margenX, regionPt.right),
                                y,
                                paint,
                            )
                        }
                    }
                    base += pasoPentagrama
                }
            }

            EstiloFondoSolido.PLAIN -> Unit
        }
    }

    /** Identifica el [PlantillaFondoPreset] que mejor corresponde a [fondo]. */
    fun detectarPreset(fondo: FondoPagina.Solido): PlantillaFondoPreset {
        val cfg = fondo.config?.trim().orEmpty()
        if (fondo.estilo == EstiloFondoSolido.LINED && cfg.contains("m1=-")) {
            return PLANTILLAS_PRESET.first { it.id == "lined_right" }
        }
        if (fondo.estilo == EstiloFondoSolido.GRAPH) {
            if (cfg.contains("bli=")) return PLANTILLAS_PRESET.first { it.id == "graph_bold5" }
            if (cfg.contains("rm=1")) return PLANTILLAS_PRESET.first { it.id == "graph_border" }
        }
        return PLANTILLAS_PRESET.firstOrNull { it.estilo == fondo.estilo && it.config == null }
            ?: PLANTILLAS_PRESET.first()
    }
}
