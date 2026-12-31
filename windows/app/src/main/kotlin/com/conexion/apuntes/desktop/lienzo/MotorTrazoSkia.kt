package com.conexion.apuntes.desktop.lienzo

import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloExtremo
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.HerramientaTrazo
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Typeface
import java.util.Collections
import java.util.LinkedHashMap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Muestras suavizadas en coordenadas `pt`: arreglo plano `[x0, y0, w0, x1, y1, w1, ...]`.
 */
class MuestrasTrazoSkia(val datos: FloatArray) {
    val cantidad: Int get() = datos.size / 3
    fun x(i: Int): Float = datos[i * 3]
    fun y(i: Int): Float = datos[i * 3 + 1]
    fun ancho(i: Int): Float = datos[i * 3 + 2]
}

/** Trazo húmedo en curso (en coordenadas `pt` locales de su página) para renderizado GPU directo. */
class TrazoHumedoActivo(
    val paginaIndice: Int,
    val tool: HerramientaTrazo,
    val colorArgb: Int,
    val anchoBasePt: Float,
    val estiloLinea: EstiloLinea = EstiloLinea.PLAIN,
    val capStyle: EstiloExtremo = EstiloExtremo.ROUND,
    val usarPresion: Boolean = true,
) {
    private var cap = 64
    private var pts = FloatArray(cap * 2)
    private var anchos = FloatArray(cap)
    var numPuntos: Int = 0
        private set

    fun agregarPunto(xPt: Float, yPt: Float, anchoPt: Float) {
        if (numPuntos > 0) {
            val dx = xPt - pts[(numPuntos - 1) * 2]
            val dy = yPt - pts[(numPuntos - 1) * 2 + 1]
            if (dx * dx + dy * dy < 0.04f) return
        }
        if (numPuntos == cap) {
            cap *= 2
            pts = pts.copyOf(cap * 2)
            anchos = anchos.copyOf(cap)
        }
        pts[numPuntos * 2] = xPt
        pts[numPuntos * 2 + 1] = yPt
        anchos[numPuntos] = anchoPt.coerceAtLeast(0.12f)
        numPuntos++
    }

    /** Fija el trazo húmedo como una recta exacta de 2 puntos (trazado imantado a Regla o Escuadra). */
    fun fijarLineaRecta(x0Pt: Float, y0Pt: Float, ancho0Pt: Float, x1Pt: Float, y1Pt: Float, ancho1Pt: Float) {
        pts[0] = x0Pt
        pts[1] = y0Pt
        anchos[0] = ancho0Pt.coerceAtLeast(0.12f)
        pts[2] = x1Pt
        pts[3] = y1Pt
        anchos[1] = ancho1Pt.coerceAtLeast(0.12f)
        numPuntos = 2
    }

    fun puntosCrudos(): FloatArray = pts.copyOf(numPuntos * 2)
    fun anchosCrudos(): FloatArray = anchos.copyOf(numPuntos)

    /** Consolida a un [ElementoPagina.Trazo] 100% compatible con `.xopp` v4. */
    fun consolidar(): ElementoPagina.Trazo? {
        if (numPuntos <= 0) return null
        val puntosFinal = if (numPuntos == 1) {
            // Punto/tilde: duplicar con micro-desplazamiento para compatibilidad estricta Xournal++
            floatArrayOf(pts[0], pts[1], pts[0] + 0.05f, pts[1] + 0.05f)
        } else {
            pts.copyOf(numPuntos * 2)
        }
        val nFinal = puntosFinal.size / 2
        val presiones = if (usarPresion && nFinal >= 2) {
            FloatArray(nFinal - 1) { idx ->
                val a = anchos[idx.coerceAtMost(numPuntos - 1)]
                val b = anchos[(idx + 1).coerceAtMost(numPuntos - 1)]
                ((a + b) * 0.5f).coerceAtLeast(0.12f)
            }
        } else {
            null
        }
        return ElementoPagina.Trazo(
            tool = tool,
            colorArgb = colorArgb,
            anchoBase = anchoBasePt,
            presiones = presiones,
            puntos = puntosFinal,
            estiloLinea = estiloLinea,
            capStyle = capStyle,
        )
    }
}

/**
 * Motor gráfico GPU Skia (`org.jetbrains.skia.Canvas`) 1:1 con Android `MotorTrazo` y Xournal++ 1.3.8:
 * - Suavizado Catmull-Rom centrípeto (`alpha = 0.5`) nítido hasta zoom `10x`.
 * - Cápsulas tangenciales exactas para presión variable sin artefactos en vértices cerrados.
 * - Resaltador en pasada única con `BlendMode.MULTIPLY` en modo día / alfa suave en modo noche.
 * - Estilos de línea `plain`, `dash`, `dashdot`, `dot` y patrones personalizados.
 * - Renderizado de imágenes PNG embebidas (`<image>`), `<text>` y `<teximage>` con caché LRU Skia.
 */
object MotorTrazoSkia {

    private const val MAX_IMAGENES_CACHE = 48
    private val cacheImagenes: MutableMap<Long, Image> = Collections.synchronizedMap(
        object : LinkedHashMap<Long, Image>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Image>): Boolean {
                val quitar = size > MAX_IMAGENES_CACHE
                if (quitar) {
                    try {
                        eldest.value.close()
                    } catch (_: Throwable) {
                    }
                }
                return quitar
            }
        },
    )

    private val typefaceDefecto: Typeface? by lazy {
        try {
            FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.NORMAL)
                ?: FontMgr.default.matchFamilyStyle(null, FontStyle.NORMAL)
        } catch (_: Throwable) {
            null
        }
    }

    fun anchosPorPuntoDe(trazo: ElementoPagina.Trazo): FloatArray {
        val n = trazo.numPuntos
        val res = FloatArray(n)
        val pres = trazo.presiones
        if (pres == null || pres.isEmpty() || n < 2) {
            res.fill(trazo.anchoBase.coerceAtLeast(0.12f))
            return res
        }
        for (i in 0 until n) {
            val w = when {
                i == 0 -> pres[0]
                i >= pres.size -> pres.last()
                else -> (pres[i - 1] + pres[i]) * 0.5f
            }
            res[i] = w.coerceAtLeast(0.12f)
        }
        return res
    }

    fun muestrearCatmullRom(
        trazo: ElementoPagina.Trazo,
        subdivisionesPorSegmento: Int = 4,
        pasoObjetivoPt: Float = 0.75f,
    ): MuestrasTrazoSkia {
        val n = trazo.numPuntos
        if (n == 0) return MuestrasTrazoSkia(FloatArray(0))
        if (n == 1) return MuestrasTrazoSkia(floatArrayOf(trazo.x(0), trazo.y(0), trazo.anchoBase))
        return muestrearCatmullRomCrudo(
            puntos = trazo.puntos,
            anchosPorPunto = anchosPorPuntoDe(trazo),
            numPuntos = n,
            subdivisionesMax = subdivisionesPorSegmento.coerceIn(1, 10),
            pasoObjetivoPt = pasoObjetivoPt.coerceAtLeast(0.15f),
        )
    }

    fun muestrearCatmullRomCrudo(
        puntos: FloatArray,
        anchosPorPunto: FloatArray,
        numPuntos: Int,
        subdivisionesMax: Int = 4,
        pasoObjetivoPt: Float = 0.75f,
    ): MuestrasTrazoSkia {
        if (numPuntos <= 0) return MuestrasTrazoSkia(FloatArray(0))
        if (numPuntos == 1) {
            return MuestrasTrazoSkia(floatArrayOf(puntos[0], puntos[1], anchosPorPunto[0]))
        }
        if (numPuntos == 2 || subdivisionesMax <= 1) {
            val out = FloatArray(numPuntos * 3)
            for (i in 0 until numPuntos) {
                out[i * 3] = puntos[i * 2]
                out[i * 3 + 1] = puntos[i * 2 + 1]
                out[i * 3 + 2] = anchosPorPunto[i]
            }
            return MuestrasTrazoSkia(out)
        }

        var cap = numPuntos * 9
        var out = FloatArray(cap)
        var size = 0

        fun emitir(x: Float, y: Float, w: Float) {
            if (size + 3 > cap) {
                cap *= 2
                out = out.copyOf(cap)
            }
            out[size++] = x
            out[size++] = y
            out[size++] = w
        }

        emitir(puntos[0], puntos[1], anchosPorPunto[0])

        for (i in 0 until numPuntos - 1) {
            val i0 = max(0, i - 1)
            val i1 = i
            val i2 = i + 1
            val i3 = min(numPuntos - 1, i + 2)

            var x0 = puntos[i0 * 2]
            var y0 = puntos[i0 * 2 + 1]
            val x1 = puntos[i1 * 2]
            val y1 = puntos[i1 * 2 + 1]
            val x2 = puntos[i2 * 2]
            val y2 = puntos[i2 * 2 + 1]
            var x3 = puntos[i3 * 2]
            var y3 = puntos[i3 * 2 + 1]

            val w1 = anchosPorPunto[i1]
            val w2 = anchosPorPunto[i2]

            val dx12 = x2 - x1
            val dy12 = y2 - y1
            val segLen = hypot(dx12, dy12)
            if (segLen < 1e-4f) continue

            // Preservar aristas poligonales 100% rectas (Rectángulo 90°, Triángulo >=60°, Ejes X/Y,
            // Flechas y esquinas agudas > ~56°, cos < 0.55) sin deformación ni abombamiento de Catmull-Rom.
            val esquinaInicio = if (i1 == 0) {
                true
            } else {
                val dx01 = x1 - x0
                val dy01 = y1 - y0
                val len01 = hypot(dx01, dy01)
                if (len01 < 1e-4f) true else ((dx01 * dx12 + dy01 * dy12) / (len01 * segLen)) < 0.55f
            }
            val esquinaFin = if (i2 == numPuntos - 1) {
                true
            } else {
                val dx23 = x3 - x2
                val dy23 = y3 - y2
                val len23 = hypot(dx23, dy23)
                if (len23 < 1e-4f) true else ((dx12 * dx23 + dy12 * dy23) / (segLen * len23)) < 0.55f
            }
            if (esquinaInicio && esquinaFin) {
                emitir(x2, y2, w2)
                continue
            }
            if (esquinaInicio) {
                x0 = x1
                y0 = y1
            }
            if (esquinaFin) {
                x3 = x2
                y3 = y2
            }

            val pasos = (segLen / pasoObjetivoPt).toInt().coerceIn(1, subdivisionesMax)
            if (pasos <= 1) {
                emitir(x2, y2, w2)
                continue
            }

            // Catmull-Rom centrípeta (alpha = 0.5)
            val d01 = hypot(x1 - x0, y1 - y0).toDouble().pow(0.5).toFloat().coerceAtLeast(1e-3f)
            val d12 = segLen.toDouble().pow(0.5).toFloat().coerceAtLeast(1e-3f)
            val d23 = hypot(x3 - x2, y3 - y2).toDouble().pow(0.5).toFloat().coerceAtLeast(1e-3f)

            val t0 = 0f
            val t1 = t0 + d01
            val t2 = t1 + d12
            val t3 = t2 + d23

            for (s in 1..pasos) {
                if (s == pasos) {
                    emitir(x2, y2, w2)
                } else {
                    val u = s.toFloat() / pasos.toFloat()
                    val t = t1 + (t2 - t1) * u
                    val a1x = ((t1 - t) / (t1 - t0)) * x0 + ((t - t0) / (t1 - t0)) * x1
                    val a1y = ((t1 - t) / (t1 - t0)) * y0 + ((t - t0) / (t1 - t0)) * y1
                    val a2x = ((t2 - t) / (t2 - t1)) * x1 + ((t - t1) / (t2 - t1)) * x2
                    val a2y = ((t2 - t) / (t2 - t1)) * y1 + ((t - t1) / (t2 - t1)) * y2
                    val a3x = ((t3 - t) / (t3 - t2)) * x2 + ((t - t2) / (t3 - t2)) * x3
                    val a3y = ((t3 - t) / (t3 - t2)) * y2 + ((t - t2) / (t3 - t2)) * y3

                    val b1x = ((t2 - t) / (t2 - t0)) * a1x + ((t - t0) / (t2 - t0)) * a2x
                    val b1y = ((t2 - t) / (t2 - t0)) * a1y + ((t - t0) / (t2 - t0)) * a2y
                    val b2x = ((t3 - t) / (t3 - t1)) * a2x + ((t - t1) / (t3 - t1)) * a3x
                    val b2y = ((t3 - t) / (t3 - t1)) * a2y + ((t - t1) / (t3 - t1)) * a3y

                    val cx = ((t2 - t) / (t2 - t1)) * b1x + ((t - t1) / (t2 - t1)) * b2x
                    val cy = ((t2 - t) / (t2 - t1)) * b1y + ((t - t1) / (t2 - t1)) * b2y
                    emitir(cx, cy, w1 + (w2 - w1) * u)
                }
            }
        }
        return MuestrasTrazoSkia(out.copyOf(size))
    }

    /** Dibuja cualquier [ElementoPagina] sobre [canvas] en coordenadas `pt` de la página. */
    fun dibujarElemento(
        canvas: Canvas,
        elemento: ElementoPagina,
        pxPorPt: Float,
        modoNoche: Boolean,
        recolorearTintaOscura: Boolean,
        colorPapelVisualArgb: Int,
    ) {
        when (elemento) {
            is ElementoPagina.Trazo -> dibujarTrazo(
                canvas = canvas,
                trazo = elemento,
                pxPorPt = pxPorPt,
                modoNoche = modoNoche,
                recolorearTintaOscura = recolorearTintaOscura,
                colorPapelVisualArgb = colorPapelVisualArgb,
            )
            is ElementoPagina.Imagen -> dibujarImagen(canvas, elemento)
            is ElementoPagina.Texto -> dibujarTexto(canvas, elemento, recolorearTintaOscura)
            is ElementoPagina.TexImage -> dibujarTexImage(canvas, elemento)
        }
    }

    /** Dibuja un trazo húmedo en vivo directamente en GPU. */
    fun dibujarTrazoHumedo(
        canvas: Canvas,
        humedo: TrazoHumedoActivo,
        pxPorPt: Float,
        modoNoche: Boolean,
        recolorearTintaOscura: Boolean,
        colorPapelVisualArgb: Int,
    ) {
        val n = humedo.numPuntos
        if (n <= 0) return
        val pts = humedo.puntosCrudos()
        val anchos = humedo.anchosCrudos()
        val colorFinal = resolverColorTrazoVisual(
            tool = humedo.tool,
            colorGuardadoArgb = humedo.colorArgb,
            recolorearTintaOscura = recolorearTintaOscura,
            colorPapelVisualArgb = colorPapelVisualArgb,
        )
        val subdiv = if (pxPorPt >= 4f) 4 else 2
        val muestras = muestrearCatmullRomCrudo(
            puntos = pts,
            anchosPorPunto = anchos,
            numPuntos = n,
            subdivisionesMax = subdiv,
            pasoObjetivoPt = (1.8f / pxPorPt.coerceAtLeast(0.5f)).coerceIn(0.35f, 1.5f),
        )
        val usarCapsulas = humedo.usarPresion &&
            humedo.tool == HerramientaTrazo.PEN &&
            humedo.estiloLinea == EstiloLinea.PLAIN &&
            ((colorFinal ushr 24) and 0xFF) >= 245

        if (usarCapsulas) {
            dibujarConCapsulasTangenciales(canvas, muestras, colorFinal)
        } else {
            dibujarComoPathUnico(
                canvas = canvas,
                muestras = muestras,
                anchoBasePt = humedo.anchoBasePt,
                colorArgb = colorFinal,
                tool = humedo.tool,
                estiloLinea = humedo.estiloLinea,
                patronPersonalizado = null,
                capStyle = humedo.capStyle,
                rellenoAlpha = null,
                modoNoche = modoNoche,
                sobrePapelOscuro = recolorearTintaOscura,
            )
        }
    }

    fun dibujarTrazo(
        canvas: Canvas,
        trazo: ElementoPagina.Trazo,
        pxPorPt: Float,
        modoNoche: Boolean,
        recolorearTintaOscura: Boolean,
        colorPapelVisualArgb: Int,
    ) {
        if (trazo.numPuntos <= 0) return
        val colorFinal = resolverColorTrazoVisual(
            tool = trazo.tool,
            colorGuardadoArgb = trazo.colorArgb,
            recolorearTintaOscura = recolorearTintaOscura,
            colorPapelVisualArgb = colorPapelVisualArgb,
        )

        val subdiv = when {
            pxPorPt >= 6f -> 6
            pxPorPt >= 3f -> 4
            pxPorPt >= 1.5f -> 3
            else -> 2
        }
        val pasoObjetivo = (1.5f / pxPorPt.coerceAtLeast(0.5f)).coerceIn(0.25f, 1.8f)
        val muestras = muestrearCatmullRom(trazo, subdiv, pasoObjetivo)
        if (muestras.cantidad == 0) return

        val esDiscontinuo = trazo.estiloLinea != EstiloLinea.PLAIN || !trazo.patronLineaPersonalizado.isNullOrBlank()
        val alpha = (colorFinal ushr 24) and 0xFF
        val usarCapsulas = trazo.tienePresion &&
            !esDiscontinuo &&
            trazo.tool != HerramientaTrazo.HIGHLIGHTER &&
            alpha >= 245 &&
            trazo.rellenoAlpha == null

        if (usarCapsulas) {
            dibujarConCapsulasTangenciales(canvas, muestras, colorFinal)
        } else {
            dibujarComoPathUnico(
                canvas = canvas,
                muestras = muestras,
                anchoBasePt = trazo.anchoBase,
                colorArgb = colorFinal,
                tool = trazo.tool,
                estiloLinea = trazo.estiloLinea,
                patronPersonalizado = trazo.patronLineaPersonalizado,
                capStyle = trazo.capStyle,
                rellenoAlpha = trazo.rellenoAlpha,
                modoNoche = modoNoche,
                sobrePapelOscuro = recolorearTintaOscura,
            )
        }
    }

    private fun dibujarConCapsulasTangenciales(
        canvas: Canvas,
        muestras: MuestrasTrazoSkia,
        colorArgb: Int,
    ) {
        val n = muestras.cantidad
        if (n <= 0) return

        Paint().use { paint ->
            paint.isAntiAlias = true
            paint.mode = PaintMode.FILL
            paint.color = colorArgb

            if (n == 1) {
                canvas.drawCircle(muestras.x(0), muestras.y(0), max(0.08f, muestras.ancho(0) * 0.5f), paint)
                return
            }

            Path().use { capsula ->
                for (i in 0 until n - 1) {
                    val x0 = muestras.x(i)
                    val y0 = muestras.y(i)
                    val r0 = max(0.08f, muestras.ancho(i) * 0.5f)
                    val x1 = muestras.x(i + 1)
                    val y1 = muestras.y(i + 1)
                    val r1 = max(0.08f, muestras.ancho(i + 1) * 0.5f)

                    if (i == 0) canvas.drawCircle(x0, y0, r0, paint)
                    canvas.drawCircle(x1, y1, r1, paint)

                    val dx = x1 - x0
                    val dy = y1 - y0
                    val d = hypot(dx, dy)
                    if (d <= abs(r0 - r1) + 1e-4f) continue

                    val dr = r0 - r1
                    val sinA = (dr / d).coerceIn(-0.9999f, 0.9999f)
                    val cosA = sqrt(max(0f, 1f - sinA * sinA))
                    val ux = dx / d
                    val uy = dy / d

                    // Normales tangenciales izquierda y derecha
                    val n1x = ux * sinA - uy * cosA
                    val n1y = uy * sinA + ux * cosA
                    val n2x = ux * sinA + uy * cosA
                    val n2y = uy * sinA - ux * cosA

                    capsula.reset()
                    capsula.moveTo(x0 + n1x * r0, y0 + n1y * r0)
                    capsula.lineTo(x1 + n1x * r1, y1 + n1y * r1)
                    capsula.lineTo(x1 + n2x * r1, y1 + n2y * r1)
                    capsula.lineTo(x0 + n2x * r0, y0 + n2y * r0)
                    capsula.closePath()
                    canvas.drawPath(capsula, paint)
                }
            }
        }
    }

    private fun dibujarComoPathUnico(
        canvas: Canvas,
        muestras: MuestrasTrazoSkia,
        anchoBasePt: Float,
        colorArgb: Int,
        tool: HerramientaTrazo,
        estiloLinea: EstiloLinea,
        patronPersonalizado: String?,
        capStyle: EstiloExtremo,
        rellenoAlpha: Int?,
        modoNoche: Boolean,
        sobrePapelOscuro: Boolean,
    ) {
        val n = muestras.cantidad
        if (n <= 0) return

        Path().use { path ->
            path.moveTo(muestras.x(0), muestras.y(0))
            if (n == 1) {
                path.lineTo(muestras.x(0) + 0.05f, muestras.y(0) + 0.05f)
            } else {
                for (i in 1 until n) {
                    path.lineTo(muestras.x(i), muestras.y(i))
                }
            }

            if (rellenoAlpha != null && rellenoAlpha > 0 && n >= 3) {
                Paint().use { pFill ->
                    pFill.isAntiAlias = true
                    pFill.mode = PaintMode.FILL
                    val rgb = colorArgb and 0x00FFFFFF
                    pFill.color = ((rellenoAlpha.coerceIn(0, 255)) shl 24) or rgb
                    canvas.drawPath(path, pFill)
                }
            }

            Paint().use { paint ->
                paint.isAntiAlias = true
                paint.mode = PaintMode.STROKE
                paint.strokeWidth = anchoBasePt.coerceAtLeast(0.15f)
                paint.strokeCap = when (capStyle) {
                    EstiloExtremo.BUTT -> PaintStrokeCap.BUTT
                    EstiloExtremo.SQUARE -> PaintStrokeCap.SQUARE
                    EstiloExtremo.ROUND -> PaintStrokeCap.ROUND
                }
                paint.strokeJoin = PaintStrokeJoin.ROUND

                if (tool == HerramientaTrazo.HIGHLIGHTER) {
                    val alphaActual = (colorArgb ushr 24) and 0xFF
                    val rgb = colorArgb and 0x00FFFFFF
                    val usarSrcOverOscuro = modoNoche && sobrePapelOscuro
                    val alphaFinal = if (usarSrcOverOscuro) {
                        min(alphaActual, 98).coerceAtLeast(64)
                    } else {
                        min(alphaActual, 130).coerceAtLeast(90)
                    }
                    paint.color = (alphaFinal shl 24) or rgb
                    paint.blendMode = if (usarSrcOverOscuro) BlendMode.SRC_OVER else BlendMode.MULTIPLY
                } else {
                    paint.color = colorArgb
                }

                val intervalos = calcularIntervalosDash(estiloLinea, patronPersonalizado, anchoBasePt)
                if (intervalos != null) {
                    paint.pathEffect = PathEffect.makeDash(intervalos, 0f)
                }
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun calcularIntervalosDash(
        estilo: EstiloLinea,
        patronPersonalizado: String?,
        anchoBasePt: Float,
    ): FloatArray? {
        val w = anchoBasePt.coerceAtLeast(0.6f)
        return when (estilo) {
            EstiloLinea.PLAIN -> {
                if (patronPersonalizado.isNullOrBlank()) return null
                val vals = patronPersonalizado.trim().split(Regex("\\s+"))
                    .mapNotNull { it.toFloatOrNull()?.takeIf { v -> v > 0f } }
                if (vals.size >= 2 && vals.size % 2 == 0) vals.toFloatArray() else null
            }
            EstiloLinea.DASH -> floatArrayOf(w * 6f, w * 3.5f)
            EstiloLinea.DASHDOT -> floatArrayOf(w * 6f, w * 3f, w * 1.2f, w * 3f)
            EstiloLinea.DOT -> floatArrayOf(w * 0.5f, w * 3.2f)
        }
    }

    private fun dibujarImagen(canvas: Canvas, imagen: ElementoPagina.Imagen) {
        if (imagen.pngBytes.isEmpty()) return
        val skImg = obtenerImagenCacheada(imagen.id, imagen.pngBytes) ?: return
        val dst = Rect.makeLTRB(imagen.left, imagen.top, imagen.right, imagen.bottom)
        if (dst.width <= 0f || dst.height <= 0f) return
        val src = Rect.makeWH(skImg.width.toFloat(), skImg.height.toFloat())
        canvas.drawImageRect(skImg, src, dst, SamplingMode.MITCHELL, null, true)
    }

    private fun dibujarTexImage(canvas: Canvas, tex: ElementoPagina.TexImage) {
        if (tex.previewBytes.isEmpty()) return
        val skImg = obtenerImagenCacheada(tex.id, tex.previewBytes) ?: return
        val dst = Rect.makeLTRB(tex.left, tex.top, tex.right, tex.bottom)
        if (dst.width <= 0f || dst.height <= 0f) return
        val src = Rect.makeWH(skImg.width.toFloat(), skImg.height.toFloat())
        canvas.drawImageRect(skImg, src, dst, SamplingMode.MITCHELL, null, true)
    }

    private fun dibujarTexto(canvas: Canvas, texto: ElementoPagina.Texto, recolorearOscura: Boolean) {
        if (texto.contenido.isEmpty()) return
        val color = if (recolorearOscura && esTintaOscura(texto.colorArgb)) {
            0xFFEAE8E3.toInt()
        } else {
            texto.colorArgb
        }
        Font(typefaceDefecto, texto.size.coerceIn(6f, 144f)).use { font ->
            Paint().use { paint ->
                paint.isAntiAlias = true
                paint.color = color
                val lineas = texto.contenido.split('\n')
                var y = texto.y + texto.size
                val salto = texto.size * 1.25f
                for (linea in lineas) {
                    canvas.drawString(linea, texto.x, y, font, paint)
                    y += salto
                }
            }
        }
    }

    private fun obtenerImagenCacheada(id: Long, bytes: ByteArray): Image? {
        cacheImagenes[id]?.let { if (!it.isClosed) return it }
        return try {
            val img = Image.makeFromEncoded(bytes)
            cacheImagenes[id] = img
            img
        } catch (_: Throwable) {
            null
        }
    }

    fun resolverColorTrazoVisual(
        tool: HerramientaTrazo,
        colorGuardadoArgb: Int,
        recolorearTintaOscura: Boolean,
        colorPapelVisualArgb: Int,
    ): Int {
        if (tool == HerramientaTrazo.ERASER) {
            return colorPapelVisualArgb
        }
        if (recolorearTintaOscura && tool == HerramientaTrazo.PEN && esTintaOscura(colorGuardadoArgb)) {
            return 0xFFEAE8E3.toInt()
        }
        return colorGuardadoArgb
    }

    fun esTintaOscura(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return (0.299f * r + 0.587f * g + 0.114f * b) < 58f
    }

    fun limpiarCacheImagenes() {
        synchronized(cacheImagenes) {
            cacheImagenes.values.forEach {
                try {
                    it.close()
                } catch (_: Throwable) {
                }
            }
            cacheImagenes.clear()
        }
    }
}
