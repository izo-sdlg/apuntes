package com.conexion.apuntes.motor

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloExtremo
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.RectanguloPt
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Curva de respuesta de presión (4096 niveles) desacoplada del hardware.
 * Calibrada empíricamente para Honor Choice Pencil en [PerfilHonorChoicePencil] (`F3.1`)
 * con respaldo universal para cualquier lápiz activo Android estándar.
 */
data class CurvaPresion(
    val habilitada: Boolean = true,
    val presionMinima: Float = 0.02f,
    val presionMaxima: Float = 1.0f,
    val factorAnchoMinimo: Float = 0.28f,
    val factorAnchoMaximo: Float = 1.65f,
    val gamma: Float = 1.0f,
    /** Suavizado EMA exponencial entre muestras consecutivas (`0f` = sin filtro, `0.24f` = 246 Hz suave). */
    val suavizadoPresion: Float = 0f,
) {
    /**
     * Convierte una lectura cruda de `MotionEvent.getPressure()` en el ancho real en `pt`
     * que se guarda en `.xopp` (`width="base w1 w2 ..."`).
     */
    fun anchoEnPt(anchoBasePt: Float, presionCruda: Float): Float {
        if (!habilitada) return anchoBasePt
        val rango = max(1e-4f, presionMaxima - presionMinima)
        val norm = ((presionCruda - presionMinima) / rango).coerceIn(0f, 1f)
        val curvada = if (abs(gamma - 1f) < 1e-3f) norm else norm.toDouble().pow(gamma.toDouble()).toFloat()
        val factor = factorAnchoMinimo + (factorAnchoMaximo - factorAnchoMinimo) * curvada
        return (anchoBasePt * factor).coerceAtLeast(0.12f)
    }

    /** Filtra cambios bruscos de presión entre muestras consecutivas de alta frecuencia (120–246 Hz). */
    fun suavizarPresion(presionPrevia: Float, presionNueva: Float): Float {
        val s = suavizadoPresion.coerceIn(0f, 0.9f)
        if (s <= 1e-4f || !presionPrevia.isFinite()) return presionNueva
        val alpha = 1f - s
        return presionPrevia + alpha * (presionNueva - presionPrevia)
    }

    companion object {
        val POR_DEFECTO = CurvaPresion()
        val SIN_PRESION = CurvaPresion(habilitada = false)
    }
}

/**
 * Niveles del estabilizador de trazo (`F4.6`) para reducir temblor sin sacrificar esquinas agudas.
 */
enum class NivelEstabilizador(
    val etiqueta: String,
    val radioZonaMuertaPt: Float,
    val factorEma: Float,
) {
    OFF("Off", 0f, 1.0f),
    SUAVE("Suave", 0.35f, 0.58f),
    MEDIO("Medio", 0.80f, 0.36f),
    FIRME("Firme", 1.45f, 0.22f),
}

/**
 * Filtro puro JVM de estabilización de trazo (zona muerta + detección de cúspide `cos < -0.15`
 * + media exponencial EMA), conservando exactamente el primer y el último punto real del lápiz.
 */
class FiltroEstabilizadorTrazo(
    val nivel: NivelEstabilizador = NivelEstabilizador.OFF,
) {
    private var inicializado = false
    private var fx = 0f
    private var fy = 0f
    private var prevRawX = 0f
    private var prevRawY = 0f
    private var prevDirX = 0f
    private var prevDirY = 0f
    private var tieneDir = false

    fun reiniciar() {
        inicializado = false
        tieneDir = false
    }

    /** Filtra `(xPt, yPt)`. Devuelve `null` si el punto cae dentro de la zona muerta. */
    fun filtrar(xPt: Float, yPt: Float): Pair<Float, Float>? {
        if (nivel == NivelEstabilizador.OFF) return xPt to yPt
        if (!inicializado) {
            fx = xPt
            fy = yPt
            prevRawX = xPt
            prevRawY = yPt
            inicializado = true
            tieneDir = false
            return fx to fy
        }
        val dxRaw = xPt - prevRawX
        val dyRaw = yPt - prevRawY
        val distRaw = hypot(dxRaw, dyRaw)
        if (distRaw < nivel.radioZonaMuertaPt) return null

        val dirX = dxRaw / distRaw
        val dirY = dyRaw / distRaw
        val esCuspide = tieneDir && (prevDirX * dirX + prevDirY * dirY) < -0.15f
        prevDirX = dirX
        prevDirY = dirY
        tieneDir = true
        prevRawX = xPt
        prevRawY = yPt

        if (esCuspide) {
            fx = xPt
            fy = yPt
        } else {
            val a = nivel.factorEma
            fx += a * (xPt - fx)
            fy += a * (yPt - fy)
        }
        return fx to fy
    }
}

/**
 * Muestras suavizadas en coordenadas `pt`: arreglo plano `[x0, y0, w0, x1, y1, w1, ...]`.
 */
class MuestrasTrazo(
    val datos: FloatArray,
) {
    val cantidad: Int get() = datos.size / 3
    fun x(i: Int): Float = datos[i * 3]
    fun y(i: Int): Float = datos[i * 3 + 1]
    fun ancho(i: Int): Float = datos[i * 3 + 2]
}

/**
 * Segmento recién añadido durante un trazo húmedo (para renderizado incremental en
 * `CanvasFrontBufferedRenderer` en coordenadas de página `pt`).
 */
data class SegmentoHumedo(
    val paginaIndice: Int,
    val tool: HerramientaTrazo,
    val colorArgb: Int,
    val capStyle: EstiloExtremo,
    val x0Pt: Float,
    val y0Pt: Float,
    val w0Pt: Float,
    val x1Pt: Float,
    val y1Pt: Float,
    val w1Pt: Float,
    val esPrimerPunto: Boolean = false,
)

/**
 * Motor de geometría y renderizado vectorial de trazos de alta precisión (hasta zoom `10x`).
 *
 * Características clave:
 * - Suavizado Catmull-Rom centrípeto (`alpha = 0.5`) que elimina poligonalidad en zoom `6x`
 *   sin producir bucles ni sobre-disparos en vértices cerrados o tildes.
 * - Cápsulas tangenciales exactas (envolvente convexa de dos discos `(p0, r0)` y `(p1, r1)`)
 *   para trazos opacos con presión variable: cero artefactos "pajarita" en cúspides.
 * - Trazo continuo en una sola pasada para resaltadores y colores semitransparentes
 *   (evita manchas oscuras en los nodos) con `PorterDuff.Mode.MULTIPLY` en modo día.
 * - Compatibilidad 1:1 con estilos discontinuos (`dash`, `dashdot`, `dot`, personalizados),
 *   `capStyle` (`round`, `butt`, `square`) y `fillAlpha`.
 */
object MotorTrazo {

    /**
     * Genera muestras suavizadas Catmull-Rom centrípetas `(x, y, ancho)` a partir de un [trazo].
     *
     * @param subdivisionesPorSegmento máximo de subdivisiones por segmento (aumenta en zoom alto).
     * @param pasoObjetivoPt distancia aproximada en `pt` deseada entre muestras interpoladas.
     */
    fun muestrearCatmullRom(
        trazo: ElementoPagina.Trazo,
        subdivisionesPorSegmento: Int = 4,
        pasoObjetivoPt: Float = 0.75f,
    ): MuestrasTrazo {
        val n = trazo.numPuntos
        if (n == 0) return MuestrasTrazo(FloatArray(0))
        if (n == 1) {
            return MuestrasTrazo(floatArrayOf(trazo.x(0), trazo.y(0), trazo.anchoBase))
        }
        val anchosPorPunto = anchosPorPuntoDe(trazo)
        return muestrearCatmullRomCrudo(
            puntos = trazo.puntos,
            anchosPorPunto = anchosPorPunto,
            numPuntos = n,
            subdivisionesMax = subdivisionesPorSegmento.coerceIn(1, 10),
            pasoObjetivoPt = pasoObjetivoPt.coerceAtLeast(0.15f),
        )
    }

    /**
     * Interpolación Catmull-Rom centrípeta pura (100% testeable en JVM sin Android).
     */
    fun muestrearCatmullRomCrudo(
        puntos: FloatArray,
        anchosPorPunto: FloatArray,
        numPuntos: Int,
        subdivisionesMax: Int = 4,
        pasoObjetivoPt: Float = 0.75f,
    ): MuestrasTrazo {
        if (numPuntos <= 0) return MuestrasTrazo(FloatArray(0))
        if (numPuntos == 1) {
            return MuestrasTrazo(floatArrayOf(puntos[0], puntos[1], anchosPorPunto[0]))
        }
        if (numPuntos == 2 || subdivisionesMax <= 1) {
            val out = FloatArray(numPuntos * 3)
            for (i in 0 until numPuntos) {
                out[i * 3] = puntos[i * 2]
                out[i * 3 + 1] = puntos[i * 2 + 1]
                out[i * 3 + 2] = anchosPorPunto[i]
            }
            return MuestrasTrazo(out)
        }

        // Búfer dinámico plano `[x, y, w, ...]`
        var cap = numPuntos * 3 * 3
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

            val x0 = puntos[i0 * 2]
            val y0 = puntos[i0 * 2 + 1]
            val x1 = puntos[i1 * 2]
            val y1 = puntos[i1 * 2 + 1]
            val x2 = puntos[i2 * 2]
            val y2 = puntos[i2 * 2 + 1]
            val x3 = puntos[i3 * 2]
            val y3 = puntos[i3 * 2 + 1]

            val w1 = anchosPorPunto[i1]
            val w2 = anchosPorPunto[i2]

            val dx12 = x2 - x1
            val dy12 = y2 - y1
            val dist12 = hypot(dx12, dy12)
            if (dist12 <= 1e-4f) {
                continue
            }

            // Preservar aristas poligonales 100 % rectas (Rectángulo 90°, Triángulo >=60°, Ejes X/Y,
            // Flechas y esquinas agudas > ~56°, cos < 0.55) igual que Windows MotorTrazoSkia.
            val esquinaInicio = if (i1 == 0) {
                true
            } else {
                val dx01 = x1 - x0
                val dy01 = y1 - y0
                val len01 = hypot(dx01, dy01)
                if (len01 < 1e-4f) true else ((dx01 * dx12 + dy01 * dy12) / (len01 * dist12)) < 0.55f
            }
            val esquinaFin = if (i2 == numPuntos - 1) {
                true
            } else {
                val dx23 = x3 - x2
                val dy23 = y3 - y2
                val len23 = hypot(dx23, dy23)
                if (len23 < 1e-4f) true else ((dx12 * dx23 + dy12 * dy23) / (dist12 * len23)) < 0.55f
            }
            if (esquinaInicio && esquinaFin) {
                emitir(x2, y2, w2)
                continue
            }

            // Subdivisión adaptativa: segmentos muy cortos o casi colineales requieren pocos pasos
            val subs = if (dist12 <= pasoObjetivoPt) {
                1
            } else {
                min(subdivisionesMax, max(2, (dist12 / pasoObjetivoPt).toInt()))
            }

            if (subs <= 1) {
                emitir(x2, y2, w2)
                continue
            }

            // Extremos fantasma reflejados cuando i0 == i1 o esquina aguda para tangentes limpias.
            // CRÍTICO: t1 - t0 y t3 - t2 deben calcularse sobre los puntos efectivos (px0, px3) —
            // nunca con dt01 = sqrt(1e-5) y px0 reflejado a dist12, que disparaba picos gigantes en «V».
            val reflejarInicio = i0 == i1 || esquinaInicio
            val reflejarFin = i2 == i3 || esquinaFin
            val px0 = if (reflejarInicio) x1 - dx12 else x0
            val py0 = if (reflejarInicio) y1 - dy12 else y0
            val px3 = if (reflejarFin) x2 + dx12 else x3
            val py3 = if (reflejarFin) y2 + dy12 else y3

            // Parametrización centrípeta (alpha = 0.5): t_{k+1} = t_k + sqrt(|P_{k+1} - P_k|)
            val dt12 = sqrt(max(1e-5f, dist12))
            val dt01 = if (reflejarInicio) dt12 else sqrt(max(1e-5f, hypot(x1 - px0, y1 - py0)))
            val dt23 = if (reflejarFin) dt12 else sqrt(max(1e-5f, hypot(px3 - x2, py3 - y2)))

            val t0 = 0f
            val t1 = t0 + dt01
            val t2 = t1 + dt12
            val t3 = t2 + dt23

            for (s in 1..subs) {
                val frac = s.toFloat() / subs.toFloat()
                if (s == subs) {
                    emitir(x2, y2, w2)
                } else {
                    val t = t1 + (t2 - t1) * frac
                    val cx = evaluarCatmullRom1D(px0, x1, x2, px3, t0, t1, t2, t3, t)
                    val cy = evaluarCatmullRom1D(py0, y1, y2, py3, t0, t1, t2, t3, t)
                    val cw = w1 + (w2 - w1) * frac
                    emitir(cx, cy, cw)
                }
            }
        }

        return MuestrasTrazo(if (size == out.size) out else out.copyOf(size))
    }

    /**
     * Convierte los anchos por segmento del modelo `.xopp` (`numPuntos - 1`) en anchos
     * por vértice (`numPuntos`) suavemente promediados en los vértices interiores.
     */
    fun anchosPorPuntoDe(trazo: ElementoPagina.Trazo): FloatArray {
        val n = trazo.numPuntos
        if (n <= 0) return FloatArray(0)
        val pres = trazo.presiones
        if (pres == null || pres.isEmpty()) {
            return FloatArray(n) { trazo.anchoBase }
        }
        if (pres.size == n) {
            return FloatArray(n) { pres[it].coerceAtLeast(0.1f) }
        }
        val out = FloatArray(n)
        out[0] = pres[0].coerceAtLeast(0.1f)
        for (i in 1 until n - 1) {
            val prev = pres[min(i - 1, pres.lastIndex)]
            val next = pres[min(i, pres.lastIndex)]
            out[i] = ((prev + next) * 0.5f).coerceAtLeast(0.1f)
        }
        if (n > 1) {
            out[n - 1] = pres[min(n - 2, pres.lastIndex)].coerceAtLeast(0.1f)
        }
        return out
    }

    /**
     * Dibuja un [ElementoPagina.Trazo] sobre un [Canvas] ya transformado a coordenadas `pt`
     * de la página.
     *
     * @param pxPorPt escala actual (`pixels / pt`) para adaptar la subdivisión Catmull-Rom.
     * @param modoNoche si está activo, adapta el modo de mezcla del resaltador y opcionalmente
     *                  recolorea tinta negra pura a tinta clara cálida en pantalla sin tocar `.xopp`.
     * @param recolorearTintaOscura si `true` y `modoNoche == true`, mapea tintas muy oscuras
     *                              al tono `#EAE8E3` de Papel Calmo.
     */
    fun dibujarTrazo(
        canvas: Canvas,
        trazo: ElementoPagina.Trazo,
        pxPorPt: Float,
        modoNoche: Boolean = false,
        recolorearTintaOscura: Boolean = false,
        colorPapelModoNocheArgb: Int = 0xFF191B20.toInt(),
        paintStroke: Paint = Paint(Paint.ANTI_ALIAS_FLAG),
        paintFill: Paint = Paint(Paint.ANTI_ALIAS_FLAG),
        pathTemporal: Path = Path(),
    ) {
        val n = trazo.numPuntos
        if (n == 0) return

        val colorEfectivo = resolverColorVisual(
            trazo = trazo,
            modoNoche = modoNoche,
            recolorearTintaOscura = recolorearTintaOscura,
            colorPapelModoNocheArgb = colorPapelModoNocheArgb,
        )

        // 1. Relleno opcional (`fill="0..255"` de Xournal++)
        val fillAlpha = trazo.rellenoAlpha
        if (fillAlpha != null && fillAlpha > 0 && n >= 3) {
            pathTemporal.reset()
            pathTemporal.moveTo(trazo.x(0), trazo.y(0))
            for (i in 1 until n) {
                pathTemporal.lineTo(trazo.x(i), trazo.y(i))
            }
            pathTemporal.close()
            paintFill.reset()
            paintFill.isAntiAlias = true
            paintFill.style = Paint.Style.FILL
            if (trazo.tool == HerramientaTrazo.HIGHLIGHTER && !recolorearTintaOscura) {
                paintFill.color = colorMultiplyConOpacidad(colorEfectivo, fillAlpha)
                paintFill.xfermode = XFERMODE_MULTIPLY
            } else {
                paintFill.color = (fillAlpha shl 24) or (colorEfectivo and 0x00FFFFFF)
            }
            canvas.drawPath(pathTemporal, paintFill)
            paintFill.xfermode = null
        }

        // 2. Punto único o micro-trazo de longitud nula (ej. punto de "i" en Xournal++: `x y x y`)
        val esPuntoDegenerado = n == 1 || (
            n == 2 && hypot(trazo.x(1) - trazo.x(0), trazo.y(1) - trazo.y(0)) < 0.01f
            )
        if (esPuntoDegenerado) {
            paintFill.reset()
            paintFill.isAntiAlias = true
            paintFill.style = Paint.Style.FILL
            if (trazo.tool == HerramientaTrazo.HIGHLIGHTER && !recolorearTintaOscura) {
                val alphaDot = ((colorEfectivo ushr 24) and 0xFF).let { if (it >= 245) 118 else it }
                paintFill.color = colorMultiplyConOpacidad(colorEfectivo, alphaDot)
                paintFill.xfermode = XFERMODE_MULTIPLY
            } else {
                paintFill.color = colorEfectivo
            }
            val radio = max(0.25f, trazo.anchoBase * 0.5f)
            canvas.drawCircle(trazo.x(0), trazo.y(0), radio, paintFill)
            paintFill.xfermode = null
            return
        }

        val alphaColor = (colorEfectivo ushr 24) and 0xFF
        val esResaltador = trazo.tool == HerramientaTrazo.HIGHLIGHTER
        val esDiscontinuo = trazo.estiloLinea != EstiloLinea.PLAIN || !trazo.patronLineaPersonalizado.isNullOrBlank()
        val tieneVariacionPresion = trazo.tienePresion && tieneVariacionRealDeAncho(trazo)

        // Adaptar densidad de subdivisión según escala real en pantalla (nítido a 6x–10x)
        val pasoObjetivoPt = (2.2f / pxPorPt.coerceAtLeast(0.5f)).coerceIn(0.2f, 2.5f)
        val subsMax = when {
            pxPorPt >= 10f -> 6
            pxPorPt >= 4f -> 4
            pxPorPt >= 1.5f -> 3
            else -> 2
        }

        // 3. Trazo con presión variable opaco y continuo -> cápsulas tangenciales suaves
        if (tieneVariacionPresion && !esResaltador && !esDiscontinuo && alphaColor >= 250) {
            val muestras = muestrearCatmullRom(trazo, subdivisionesPorSegmento = subsMax, pasoObjetivoPt = pasoObjetivoPt)
            dibujarMuestrasConPresionVariable(canvas, muestras, colorEfectivo, paintFill, pathTemporal)
            return
        }

        // 4. Trazo uniforme, discontinuo o semitransparente/resaltador -> Path único sin juntas
        val muestras = if (!esDiscontinuo && n >= 3 && pxPorPt >= 1.5f) {
            muestrearCatmullRom(trazo, subdivisionesPorSegmento = subsMax, pasoObjetivoPt = pasoObjetivoPt)
        } else {
            null
        }

        pathTemporal.reset()
        if (muestras != null && muestras.cantidad >= 2) {
            pathTemporal.moveTo(muestras.x(0), muestras.y(0))
            for (i in 1 until muestras.cantidad) {
                pathTemporal.lineTo(muestras.x(i), muestras.y(i))
            }
        } else {
            pathTemporal.moveTo(trazo.x(0), trazo.y(0))
            for (i in 1 until n) {
                pathTemporal.lineTo(trazo.x(i), trazo.y(i))
            }
        }

        paintStroke.reset()
        paintStroke.isAntiAlias = true
        paintStroke.style = Paint.Style.STROKE
        paintStroke.strokeCap = aAndroidCap(trazo.capStyle)
        paintStroke.strokeJoin = Paint.Join.ROUND
        paintStroke.strokeWidth = trazo.anchoBase.coerceAtLeast(0.2f)
        paintStroke.color = colorEfectivo

        if (esResaltador) {
            if (recolorearTintaOscura) {
                val alphaNoche = min(alphaColor, 82)
                paintStroke.color = (alphaNoche shl 24) or (colorEfectivo and 0x00FFFFFF)
            } else {
                val alphaDia = if (alphaColor >= 245) 118 else alphaColor
                // PorterDuff.Mode.MULTIPLY multiplica premultiplicado (Sa*Sc*Dc -> oscurece a marrón);
                // atenuar el RGB hacia blanco con alfa opaco produce Multiply óptico 1:1 con PDF/Xournal++.
                paintStroke.color = colorMultiplyConOpacidad(colorEfectivo, alphaDia)
                paintStroke.xfermode = XFERMODE_MULTIPLY
            }
        }

        if (esDiscontinuo) {
            val intervalos = construirPatronDiscontinuo(trazo)
            if (intervalos != null) {
                paintStroke.pathEffect = DashPathEffect(intervalos, 0f)
            }
        }

        canvas.drawPath(pathTemporal, paintStroke)
        paintStroke.pathEffect = null
        paintStroke.xfermode = null
    }

    /**
     * Dibuja un único segmento húmedo (envolvente tangencial de dos círculos `(p0, r0)` y `(p1, r1)`),
     * ideal tanto para `CanvasFrontBufferedRenderer` como para overlay de tinta húmeda.
     */
    fun dibujarSegmentoCapsula(
        canvas: Canvas,
        x0: Float,
        y0: Float,
        w0: Float,
        x1: Float,
        y1: Float,
        w1: Float,
        colorArgb: Int,
        paintFill: Paint,
        pathTemporal: Path,
    ) {
        paintFill.reset()
        paintFill.isAntiAlias = true
        paintFill.style = Paint.Style.FILL
        paintFill.color = colorArgb

        val r0 = max(0.15f, w0 * 0.5f)
        val r1 = max(0.15f, w1 * 0.5f)
        val dx = x1 - x0
        val dy = y1 - y0
        val d = hypot(dx, dy)

        if (d <= abs(r1 - r0) + 1e-4f) {
            if (r0 >= r1) {
                canvas.drawCircle(x0, y0, r0, paintFill)
            } else {
                canvas.drawCircle(x1, y1, r1, paintFill)
            }
            return
        }

        val ux = dx / d
        val uy = dy / d
        val cosT = ((r0 - r1) / d).coerceIn(-1f, 1f)
        val sinT = sqrt(max(0f, 1f - cosT * cosT))

        val n1x = ux * cosT - uy * sinT
        val n1y = uy * cosT + ux * sinT
        val n2x = ux * cosT + uy * sinT
        val n2y = uy * cosT - ux * sinT

        // Orden horario (CW en coordenadas Y-abajo) para coincidir con Path.Direction.CW
        // y garantizar relleno sólido sin huecos al unir con las tapas circulares.
        pathTemporal.reset()
        pathTemporal.moveTo(x0 + r0 * n1x, y0 + r0 * n1y)
        pathTemporal.lineTo(x0 + r0 * n2x, y0 + r0 * n2y)
        pathTemporal.lineTo(x1 + r1 * n2x, y1 + r1 * n2y)
        pathTemporal.lineTo(x1 + r1 * n1x, y1 + r1 * n1y)
        pathTemporal.close()

        canvas.drawPath(pathTemporal, paintFill)
        canvas.drawCircle(x0, y0, r0, paintFill)
        canvas.drawCircle(x1, y1, r1, paintFill)
    }

    /**
     * Dibuja una secuencia suavizada de muestras con presión variable mediante envolventes
     * tangenciales por segmento acumuladas en un único `Path` de relleno + tapas redondeadas.
     */
    private fun dibujarMuestrasConPresionVariable(
        canvas: Canvas,
        muestras: MuestrasTrazo,
        colorArgb: Int,
        paintFill: Paint,
        pathTemporal: Path,
    ) {
        val m = muestras.cantidad
        if (m == 0) return

        paintFill.reset()
        paintFill.isAntiAlias = true
        paintFill.style = Paint.Style.FILL
        paintFill.color = colorArgb

        if (m == 1) {
            canvas.drawCircle(muestras.x(0), muestras.y(0), max(0.15f, muestras.ancho(0) * 0.5f), paintFill)
            return
        }

        pathTemporal.reset()
        pathTemporal.fillType = Path.FillType.WINDING

        for (i in 0 until m - 1) {
            val x0 = muestras.x(i)
            val y0 = muestras.y(i)
            val r0 = max(0.15f, muestras.ancho(i) * 0.5f)
            val x1 = muestras.x(i + 1)
            val y1 = muestras.y(i + 1)
            val r1 = max(0.15f, muestras.ancho(i + 1) * 0.5f)

            val dx = x1 - x0
            val dy = y1 - y0
            val d = hypot(dx, dy)

            if (d <= abs(r1 - r0) + 1e-4f) {
                val rx = if (r0 >= r1) x0 else x1
                val ry = if (r0 >= r1) y0 else y1
                val rr = max(r0, r1)
                pathTemporal.addCircle(rx, ry, rr, Path.Direction.CW)
                continue
            }

            val ux = dx / d
            val uy = dy / d
            val cosT = ((r0 - r1) / d).coerceIn(-1f, 1f)
            val sinT = sqrt(max(0f, 1f - cosT * cosT))

            val n1x = ux * cosT - uy * sinT
            val n1y = uy * cosT + ux * sinT
            val n2x = ux * cosT + uy * sinT
            val n2y = uy * cosT - ux * sinT

            // Orden horario (CW en Y-abajo) consistente con addCircle(..., CW) -> cero huecos.
            pathTemporal.moveTo(x0 + r0 * n1x, y0 + r0 * n1y)
            pathTemporal.lineTo(x0 + r0 * n2x, y0 + r0 * n2y)
            pathTemporal.lineTo(x1 + r1 * n2x, y1 + r1 * n2y)
            pathTemporal.lineTo(x1 + r1 * n1x, y1 + r1 * n1y)
            pathTemporal.close()

            if (i == 0) {
                pathTemporal.addCircle(x0, y0, r0, Path.Direction.CW)
            }
            pathTemporal.addCircle(x1, y1, r1, Path.Direction.CW)
        }

        canvas.drawPath(pathTemporal, paintFill)
    }

    private fun tieneVariacionRealDeAncho(trazo: ElementoPagina.Trazo): Boolean {
        val pres = trazo.presiones ?: return false
        if (pres.size < 2) return false
        var minW = Float.POSITIVE_INFINITY
        var maxW = Float.NEGATIVE_INFINITY
        for (w in pres) {
            if (w < minW) minW = w
            if (w > maxW) maxW = w
        }
        return (maxW - minW) > 0.03f
    }

    private fun resolverColorVisual(
        trazo: ElementoPagina.Trazo,
        modoNoche: Boolean,
        recolorearTintaOscura: Boolean,
        colorPapelModoNocheArgb: Int,
    ): Int {
        if (trazo.tool == HerramientaTrazo.ERASER && modoNoche && recolorearTintaOscura) {
            // El borrador tipo corrector ("whiteout") se adapta al papel Noche Mate en pantalla.
            if (esColorMuyClaro(trazo.colorArgb)) {
                return colorPapelModoNocheArgb
            }
        }
        if (modoNoche && recolorearTintaOscura && trazo.tool == HerramientaTrazo.PEN && esColorMuyOscuro(trazo.colorArgb)) {
            val a = (trazo.colorArgb ushr 24) and 0xFF
            return (a shl 24) or 0xEAE8E3
        }
        return trazo.colorArgb
    }

    /**
     * Convierte un color semitransparente de resaltador en su equivalente opaco para
     * `PorterDuff.Mode.MULTIPLY`: `out = dst * (1 - a + a * src)`, manteniendo el papel
     * amarillo luminoso y el texto negro del PDF 100% nítido.
     */
    internal fun colorMultiplyConOpacidad(colorArgb: Int, alphaInt: Int): Int {
        val a = alphaInt.coerceIn(0, 255) / 255f
        val r = (colorArgb ushr 16) and 0xFF
        val g = (colorArgb ushr 8) and 0xFF
        val b = colorArgb and 0xFF
        val mr = (255f - a * (255f - r)).toInt().coerceIn(0, 255)
        val mg = (255f - a * (255f - g)).toInt().coerceIn(0, 255)
        val mb = (255f - a * (255f - b)).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (mr shl 16) or (mg shl 8) or mb
    }

    private fun esColorMuyOscuro(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val lum = 0.299f * r + 0.587f * g + 0.114f * b
        return lum < 48f
    }

    private fun esColorMuyClaro(argb: Int): Boolean {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val lum = 0.299f * r + 0.587f * g + 0.114f * b
        return lum > 230f
    }

    private fun aAndroidCap(cap: EstiloExtremo): Paint.Cap = when (cap) {
        EstiloExtremo.ROUND -> Paint.Cap.ROUND
        EstiloExtremo.BUTT -> Paint.Cap.BUTT
        EstiloExtremo.SQUARE -> Paint.Cap.SQUARE
    }

    internal fun construirPatronDiscontinuo(trazo: ElementoPagina.Trazo): FloatArray? {
        val w = trazo.anchoBase.coerceAtLeast(0.5f)
        return when (trazo.estiloLinea) {
            EstiloLinea.DASH -> floatArrayOf(6f * w, 3f * w)
            EstiloLinea.DASHDOT -> floatArrayOf(6f * w, 3f * w, 0.5f * w, 3f * w)
            EstiloLinea.DOT -> floatArrayOf(0.5f * w, 2.5f * w)
            EstiloLinea.PLAIN -> {
                val raw = trazo.patronLineaPersonalizado?.trim().orEmpty()
                if (raw.isEmpty()) return null
                val vals = raw.split(' ', ',').mapNotNull { it.trim().toFloatOrNull()?.takeIf { v -> v > 0f } }
                if (vals.size < 2) null else FloatArray(vals.size) { vals[it] * w }
            }
        }
    }

    /** Evaluación Barry–Goldman de Catmull-Rom 1D para nodos no uniformes `[t0, t1, t2, t3]`. */
    private fun evaluarCatmullRom1D(
        p0: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        t0: Float,
        t1: Float,
        t2: Float,
        t3: Float,
        t: Float,
    ): Float {
        val d10 = max(1e-5f, t1 - t0)
        val d21 = max(1e-5f, t2 - t1)
        val d32 = max(1e-5f, t3 - t2)
        val d20 = max(1e-5f, t2 - t0)
        val d31 = max(1e-5f, t3 - t1)

        val a1 = ((t1 - t) / d10) * p0 + ((t - t0) / d10) * p1
        val a2 = ((t2 - t) / d21) * p1 + ((t - t1) / d21) * p2
        val a3 = ((t3 - t) / d32) * p2 + ((t - t2) / d32) * p3

        val b1 = ((t2 - t) / d20) * a1 + ((t - t0) / d20) * a2
        val b2 = ((t3 - t) / d31) * a2 + ((t - t1) / d31) * a3

        return ((t2 - t) / d21) * b1 + ((t - t1) / d21) * b2
    }

    private val XFERMODE_MULTIPLY = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
}

/**
 * Acumulador de baja asignación para un trazo húmedo en curso (`ACTION_DOWN` → `ACTION_MOVE`
 * con historial completo → `ACTION_UP`).
 *
 * Produce:
 * - [SegmentoHumedo] incrementales para el front-buffer (`CanvasFrontBufferedRenderer`).
 * - [ElementoPagina.Trazo] final con anchos por segmento 1:1 con `.xopp` (`width="base w1 w2 ..."`).
 */
class ConstructorTrazoHumedo(
    val paginaIndice: Int,
    val capaIndice: Int,
    val tool: HerramientaTrazo = HerramientaTrazo.PEN,
    val colorArgb: Int = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
    val anchoBasePt: Float = ConstantesXopp.GROSOR_FINO_PT,
    val estiloLinea: EstiloLinea = EstiloLinea.PLAIN,
    val capStyle: EstiloExtremo = EstiloExtremo.ROUND,
    val rellenoAlpha: Int? = null,
    val curvaPresion: CurvaPresion = CurvaPresion.POR_DEFECTO,
    private val distanciaMinimaPt: Float = 0.20f,
    val nivelEstabilizador: NivelEstabilizador = NivelEstabilizador.OFF,
) {
    private val estabilizador = FiltroEstabilizadorTrazo(nivelEstabilizador)
    private var ultimoRawX = Float.NaN
    private var ultimoRawY = Float.NaN
    private var ultimoRawPresion = 1f
    private var cap = 64
    private var puntos = FloatArray(cap * 2)
    private var anchos = FloatArray(cap)
    private var cantidad = 0
    private var ultimoIndiceEmitido = 0

    private var minX = Float.POSITIVE_INFINITY
    private var minY = Float.POSITIVE_INFINITY
    private var maxX = Float.NEGATIVE_INFINITY
    private var maxY = Float.NEGATIVE_INFINITY
    private var maxAncho = anchoBasePt
    private var presionSuavizada = Float.NaN
    private var forzarUniformeSinPresion = false

    val numPuntos: Int get() = cantidad

    fun puntosCrudos(): FloatArray = puntos.copyOf(cantidad * 2)

    /**
     * Fija el trazo húmedo como una línea recta exacta de 2 puntos `[x0, y0, x1, y1]` con ancho
     * uniforme `anchoBasePt` (usado por Regla recta y Escuadra en `F4.1` para rectas 100 % limpias).
     */
    fun fijarLineaRecta(x0Pt: Float, y0Pt: Float, x1Pt: Float, y1Pt: Float) {
        if (!x0Pt.isFinite() || !y0Pt.isFinite() || !x1Pt.isFinite() || !y1Pt.isFinite()) return
        forzarUniformeSinPresion = true
        puntos[0] = x0Pt
        puntos[1] = y0Pt
        puntos[2] = x1Pt
        puntos[3] = y1Pt
        anchos[0] = anchoBasePt
        anchos[1] = anchoBasePt
        cantidad = 2
        ultimoIndiceEmitido = 2
        minX = min(x0Pt, x1Pt)
        maxX = max(x0Pt, x1Pt)
        minY = min(y0Pt, y1Pt)
        maxY = max(y0Pt, y1Pt)
        maxAncho = anchoBasePt
    }

    /**
     * Añade un punto geométrico exacto de ancho uniforme (usado por el Compás en `F4.1` para arcos
     * y circunferencias suaves sin jitter de presión ni filtrado excesivo de distancia).
     */
    fun agregarPuntoExacto(xPt: Float, yPt: Float): Boolean {
        if (!xPt.isFinite() || !yPt.isFinite()) return false
        forzarUniformeSinPresion = true
        if (cantidad > 0) {
            val prevX = puntos[(cantidad - 1) * 2]
            val prevY = puntos[(cantidad - 1) * 2 + 1]
            if (hypot(xPt - prevX, yPt - prevY) < 0.04f) return false
        }
        if (cantidad >= cap) {
            cap *= 2
            puntos = puntos.copyOf(cap * 2)
            anchos = anchos.copyOf(cap)
        }
        puntos[cantidad * 2] = xPt
        puntos[cantidad * 2 + 1] = yPt
        anchos[cantidad] = anchoBasePt
        cantidad++
        if (xPt < minX) minX = xPt
        if (xPt > maxX) maxX = xPt
        if (yPt < minY) minY = yPt
        if (yPt > maxY) maxY = yPt
        if (anchoBasePt > maxAncho) maxAncho = anchoBasePt
        return true
    }

    fun agregarPunto(xPt: Float, yPt: Float, presionCruda: Float): Boolean {
        if (!xPt.isFinite() || !yPt.isFinite()) return false
        ultimoRawX = xPt
        ultimoRawY = yPt
        ultimoRawPresion = presionCruda

        val coord = if (!forzarUniformeSinPresion && nivelEstabilizador != NivelEstabilizador.OFF) {
            estabilizador.filtrar(xPt, yPt) ?: return false
        } else {
            xPt to yPt
        }
        val ex = coord.first
        val ey = coord.second

        val presionFiltrada = if (presionSuavizada.isNaN()) {
            presionCruda
        } else {
            curvaPresion.suavizarPresion(presionSuavizada, presionCruda)
        }
        val anchoPt = if (tool == HerramientaTrazo.PEN && curvaPresion.habilitada) {
            curvaPresion.anchoEnPt(anchoBasePt, presionFiltrada)
        } else {
            anchoBasePt
        }

        if (cantidad > 0) {
            val prevX = puntos[(cantidad - 1) * 2]
            val prevY = puntos[(cantidad - 1) * 2 + 1]
            val dist = hypot(ex - prevX, ey - prevY)
            if (dist < distanciaMinimaPt) return false
        }
        presionSuavizada = presionFiltrada

        if (cantidad >= cap) {
            cap *= 2
            puntos = puntos.copyOf(cap * 2)
            anchos = anchos.copyOf(cap)
        }

        puntos[cantidad * 2] = ex
        puntos[cantidad * 2 + 1] = ey
        anchos[cantidad] = anchoPt
        cantidad++

        if (ex < minX) minX = ex
        if (ex > maxX) maxX = ex
        if (ey < minY) minY = ey
        if (ey > maxY) maxY = ey
        if (anchoPt > maxAncho) maxAncho = anchoPt
        return true
    }

    /** Extrae los nuevos segmentos añadidos desde la última llamada para dibujarlos en front-buffer. */
    fun consumirSegmentosNuevos(): List<SegmentoHumedo> {
        if (cantidad == 0) return emptyList()
        val lista = ArrayList<SegmentoHumedo>(max(1, cantidad - ultimoIndiceEmitido))
        if (ultimoIndiceEmitido == 0 && cantidad == 1) {
            lista.add(
                SegmentoHumedo(
                    paginaIndice = paginaIndice,
                    tool = tool,
                    colorArgb = colorArgb,
                    capStyle = capStyle,
                    x0Pt = puntos[0],
                    y0Pt = puntos[1],
                    w0Pt = anchos[0],
                    x1Pt = puntos[0],
                    y1Pt = puntos[1],
                    w1Pt = anchos[0],
                    esPrimerPunto = true,
                )
            )
            ultimoIndiceEmitido = 1
            return lista
        }
        val inicio = max(1, ultimoIndiceEmitido)
        for (i in inicio until cantidad) {
            lista.add(
                SegmentoHumedo(
                    paginaIndice = paginaIndice,
                    tool = tool,
                    colorArgb = colorArgb,
                    capStyle = capStyle,
                    x0Pt = puntos[(i - 1) * 2],
                    y0Pt = puntos[(i - 1) * 2 + 1],
                    w0Pt = anchos[i - 1],
                    x1Pt = puntos[i * 2],
                    y1Pt = puntos[i * 2 + 1],
                    w1Pt = anchos[i],
                    esPrimerPunto = false,
                )
            )
        }
        ultimoIndiceEmitido = cantidad
        return lista
    }

    fun boundingBox(): RectanguloPt {
        if (cantidad == 0) return RectanguloPt.VACIO
        val radio = maxAncho * 0.5f
        return RectanguloPt(minX - radio, minY - radio, maxX + radio, maxY + radio)
    }

    /**
     * Construye una vista instantánea del trazo húmedo como [ElementoPagina.Trazo]
     * (con opcional punto predicho de `MotionEventPredictor` al final para vista previa en Canvas).
     */
    fun aTrazoVistaPrevia(puntoPredichoX: Float? = null, puntoPredichoY: Float? = null): ElementoPagina.Trazo? {
        if (cantidad == 0) return null
        val conPred = puntoPredichoX != null && puntoPredichoY != null &&
            puntoPredichoX.isFinite() && puntoPredichoY.isFinite()
        val totalPts = cantidad + if (conPred) 1 else 0
        val pts = FloatArray(totalPts * 2)
        System.arraycopy(puntos, 0, pts, 0, cantidad * 2)
        if (conPred) {
            pts[cantidad * 2] = puntoPredichoX!!
            pts[cantidad * 2 + 1] = puntoPredichoY!!
        }
        val usarPresionEfectiva = !forzarUniformeSinPresion && tool == HerramientaTrazo.PEN && curvaPresion.habilitada
        val pres = if (usarPresionEfectiva && totalPts >= 2) {
            FloatArray(totalPts - 1) { i ->
                val wA = anchos[min(i, cantidad - 1)]
                val wB = anchos[min(i + 1, cantidad - 1)]
                (wA + wB) * 0.5f
            }
        } else {
            null
        }
        return ElementoPagina.Trazo(
            tool = tool,
            colorArgb = colorArgb,
            anchoBase = anchoBasePt,
            presiones = pres,
            puntos = pts,
            estiloLinea = estiloLinea,
            capStyle = capStyle,
            rellenoAlpha = rellenoAlpha,
            id = 0L,
        )
    }

    /**
     * Consolida el trazo definitivo con ID único, listo para guardarse en `ModeloDocumento`,
     * `IndiceEspacial`, `JournalAutoguardado` y `.xopp`.
     */
    fun consolidar(): ElementoPagina.Trazo? {
        if (cantidad == 0) return null
        // Con estabilizador activo, asegurar que el último punto real exacto quede incluido.
        if (
            !forzarUniformeSinPresion &&
            nivelEstabilizador != NivelEstabilizador.OFF &&
            ultimoRawX.isFinite() &&
            ultimoRawY.isFinite() &&
            cantidad >= 1
        ) {
            val prevX = puntos[(cantidad - 1) * 2]
            val prevY = puntos[(cantidad - 1) * 2 + 1]
            if (hypot(ultimoRawX - prevX, ultimoRawY - prevY) >= 0.35f) {
                val anchoFin = if (tool == HerramientaTrazo.PEN && curvaPresion.habilitada) {
                    curvaPresion.anchoEnPt(anchoBasePt, ultimoRawPresion)
                } else {
                    anchoBasePt
                }
                if (cantidad >= cap) {
                    cap *= 2
                    puntos = puntos.copyOf(cap * 2)
                    anchos = anchos.copyOf(cap)
                }
                puntos[cantidad * 2] = ultimoRawX
                puntos[cantidad * 2 + 1] = ultimoRawY
                anchos[cantidad] = anchoFin
                cantidad++
            }
        }
        // Un toque único (< 2 puntos) se consolida como micro-trazo de 2 puntos compatible con Xournal++
        val pts: FloatArray
        val pres: FloatArray?
        val usarPresionEfectiva = !forzarUniformeSinPresion && tool == HerramientaTrazo.PEN && curvaPresion.habilitada
        if (cantidad == 1) {
            pts = floatArrayOf(puntos[0], puntos[1], puntos[0] + 0.05f, puntos[1] + 0.05f)
            pres = if (usarPresionEfectiva) {
                floatArrayOf(anchos[0])
            } else {
                null
            }
        } else {
            pts = puntos.copyOf(cantidad * 2)
            pres = if (usarPresionEfectiva) {
                FloatArray(cantidad - 1) { i -> (anchos[i] + anchos[i + 1]) * 0.5f }
            } else {
                null
            }
        }

        return ElementoPagina.Trazo(
            tool = tool,
            colorArgb = colorArgb,
            anchoBase = anchoBasePt,
            presiones = pres,
            puntos = pts,
            estiloLinea = estiloLinea,
            capStyle = capStyle,
            rellenoAlpha = rellenoAlpha,
        )
    }
}
