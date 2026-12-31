package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloExtremo
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.HerramientaTrazo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Los 8 modos de formas geométricas 1:1 con Xournal++ 1.3.8 y `diseno/maqueta_papel_calmo.html`.
 */
enum class ModoForma(val etiqueta: String) {
    RECTA("Recta"),
    FLECHA("Flecha"),
    DOBLE_FLECHA("Doble flecha"),
    RECTANGULO("Rectángulo"),
    ELIPSE("Elipse"),
    EJES_XY("Ejes X/Y"),
    SPLINE("Spline"),
    AUTO_FORMAS("Auto-formas"),
}

/** Resultado del reconocedor geométrico de trazos a mano alzada (`shapeRecognizer`). */
enum class TipoFormaReconocida {
    NINGUNA,
    RECTA,
    RECTANGULO,
    TRIANGULO,
    ELIPSE,
    FLECHA,
}

data class ResultadoAutoForma(
    val tipo: TipoFormaReconocida,
    val trazos: List<ElementoPagina.Trazo>,
)

/**
 * Motor puro de Formas Geométricas, Spline, Snapping y Auto-formas (`W6.1` / `F4.2`),
 * compartido entre Windows y Android (`0` imports `android.*`).
 *
 * Todas las formas se emiten como [ElementoPagina.Trazo] estándar de `.xopp` v4 para
 * compatibilidad 100% bidireccional con Xournal++ 1.3.8.
 */
object MotorFormas {

    const val PASO_CUADRICULA_PT = 14.173228f // 5 mm exactos

    fun ajustarACuadricula(valorPt: Float, pasoPt: Float = PASO_CUADRICULA_PT): Float =
        round(valorPt / pasoPt) * pasoPt

    fun ajustarPunto(
        xPt: Float,
        yPt: Float,
        imanCuadricula: Boolean,
        pasoPt: Float = PASO_CUADRICULA_PT,
    ): Pair<Float, Float> = if (imanCuadricula) {
        ajustarACuadricula(xPt, pasoPt) to ajustarACuadricula(yPt, pasoPt)
    } else {
        xPt to yPt
    }

    /** Ajusta el segmento `(x0, y0) -> (x1, y1)` al múltiplo más cercano de 15° (si está dentro de la tolerancia o forzado). */
    fun ajustarAngulo15(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        forzarSiempre: Boolean = true,
        toleranciaGrados: Float = 5.0f,
    ): Pair<Float, Float> {
        val dx = x1 - x0
        val dy = y1 - y0
        val dist = hypot(dx, dy)
        if (dist < 1e-3f) return x1 to y1
        val angDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val multiplo = (angDeg / 15f).roundToInt() * 15f
        val finalDeg = if (forzarSiempre || abs(angDeg - multiplo) <= toleranciaGrados) multiplo else angDeg
        val rad = Math.toRadians(finalDeg.toDouble())
        return (x0 + cos(rad).toFloat() * dist) to (y0 + sin(rad).toFloat() * dist)
    }

    /**
     * Genera los trazos vectoriales correspondientes a un gesto de arrastre `(x0, y0) -> (x1, y1)`.
     * Para [ModoForma.SPLINE] y [ModoForma.AUTO_FORMAS] usar [generarSpline] y [reconocerForma],
     * aunque aquí también ofrece una vista previa limpia si se invoca directamente.
     */
    fun generarTrazosForma(
        modo: ModoForma,
        x0Pt: Float,
        y0Pt: Float,
        x1Pt: Float,
        y1Pt: Float,
        tool: HerramientaTrazo = HerramientaTrazo.PEN,
        colorArgb: Int = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
        anchoBasePt: Float = ConstantesXopp.GROSOR_FINO_PT,
        estiloLinea: EstiloLinea = EstiloLinea.PLAIN,
        rellenoAlpha: Int? = null,
        imanCuadricula: Boolean = false,
        imanAngulos: Boolean = false,
        restringirProporcion: Boolean = false,
    ): List<ElementoPagina.Trazo> {
        val (ax, ay) = ajustarPunto(x0Pt, y0Pt, imanCuadricula)
        var (bx, by) = ajustarPunto(x1Pt, y1Pt, imanCuadricula)

        if (hypot(bx - ax, by - ay) < 0.5f) return emptyList()

        return when (modo) {
            ModoForma.RECTA -> {
                if (imanAngulos) {
                    val p = ajustarAngulo15(ax, ay, bx, by, forzarSiempre = true)
                    bx = p.first
                    by = p.second
                }
                listOf(crearTrazo(floatArrayOf(ax, ay, bx, by), tool, colorArgb, anchoBasePt, estiloLinea, null))
            }

            ModoForma.FLECHA -> {
                if (imanAngulos) {
                    val p = ajustarAngulo15(ax, ay, bx, by, forzarSiempre = true)
                    bx = p.first
                    by = p.second
                }
                generarFlecha(ax, ay, bx, by, doble = false, tool, colorArgb, anchoBasePt, estiloLinea)
            }

            ModoForma.DOBLE_FLECHA -> {
                if (imanAngulos) {
                    val p = ajustarAngulo15(ax, ay, bx, by, forzarSiempre = true)
                    bx = p.first
                    by = p.second
                }
                generarFlecha(ax, ay, bx, by, doble = true, tool, colorArgb, anchoBasePt, estiloLinea)
            }

            ModoForma.RECTANGULO -> {
                if (restringirProporcion) {
                    val lado = max(abs(bx - ax), abs(by - ay))
                    bx = ax + (if (bx >= ax) lado else -lado)
                    by = ay + (if (by >= ay) lado else -lado)
                }
                val pts = floatArrayOf(
                    ax, ay,
                    bx, ay,
                    bx, by,
                    ax, by,
                    ax, ay,
                )
                listOf(crearTrazo(pts, tool, colorArgb, anchoBasePt, estiloLinea, rellenoAlpha))
            }

            ModoForma.ELIPSE -> {
                if (restringirProporcion) {
                    val lado = max(abs(bx - ax), abs(by - ay))
                    bx = ax + (if (bx >= ax) lado else -lado)
                    by = ay + (if (by >= ay) lado else -lado)
                }
                val cx = (ax + bx) * 0.5f
                val cy = (ay + by) * 0.5f
                val rx = abs(bx - ax) * 0.5f
                val ry = abs(by - ay) * 0.5f
                if (rx < 0.5f && ry < 0.5f) return emptyList()
                val pts = muestrearElipse(cx, cy, rx, ry, segmentos = 48)
                listOf(crearTrazo(pts, tool, colorArgb, anchoBasePt, estiloLinea, rellenoAlpha))
            }

            ModoForma.EJES_XY -> {
                generarEjesCartesianos(ax, ay, bx, by, tool, colorArgb, anchoBasePt, estiloLinea)
            }

            ModoForma.SPLINE -> {
                // Curva cuadrática suave cuando se arrastra con 2 puntos
                val mx = (ax + bx) * 0.5f
                val my = (ay + by) * 0.5f
                val dx = bx - ax
                val dy = by - ay
                val ctrlX = mx - dy * 0.25f
                val ctrlY = my + dx * 0.25f
                generarSpline(
                    nodosPt = listOf(ax to ay, ctrlX to ctrlY, bx to by),
                    tool = tool,
                    colorArgb = colorArgb,
                    anchoBasePt = anchoBasePt,
                    estiloLinea = estiloLinea,
                    rellenoAlpha = rellenoAlpha,
                )?.let(::listOf) ?: emptyList()
            }

            ModoForma.AUTO_FORMAS -> {
                listOf(crearTrazo(floatArrayOf(ax, ay, bx, by), tool, colorArgb, anchoBasePt, estiloLinea, null))
            }
        }
    }

    /**
     * Genera una curva suave Catmull-Rom / Bézier cúbica a partir de una lista de nodos de control
     * (compatible 1:1 con `<stroke>` de Xournal++ 1.3.8).
     */
    fun generarSpline(
        nodosPt: List<Pair<Float, Float>>,
        tool: HerramientaTrazo = HerramientaTrazo.PEN,
        colorArgb: Int = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
        anchoBasePt: Float = ConstantesXopp.GROSOR_FINO_PT,
        estiloLinea: EstiloLinea = EstiloLinea.PLAIN,
        rellenoAlpha: Int? = null,
        pasosPorTramo: Int = 14,
    ): ElementoPagina.Trazo? {
        if (nodosPt.size < 2) return null
        if (nodosPt.size == 2) {
            val pts = floatArrayOf(nodosPt[0].first, nodosPt[0].second, nodosPt[1].first, nodosPt[1].second)
            return crearTrazo(pts, tool, colorArgb, anchoBasePt, estiloLinea, null)
        }

        val salida = ArrayList<Float>((nodosPt.size - 1) * pasosPorTramo * 2 + 2)
        salida.add(nodosPt[0].first)
        salida.add(nodosPt[0].second)

        val n = nodosPt.size
        for (i in 0 until n - 1) {
            val p0 = nodosPt[max(0, i - 1)]
            val p1 = nodosPt[i]
            val p2 = nodosPt[i + 1]
            val p3 = nodosPt[min(n - 1, i + 2)]

            for (s in 1..pasosPorTramo) {
                val t = s.toFloat() / pasosPorTramo.toFloat()
                val t2 = t * t
                val t3 = t2 * t
                // Spline Catmull-Rom uniforme suave
                val x = 0.5f * (
                    (2f * p1.first) +
                        (-p0.first + p2.first) * t +
                        (2f * p0.first - 5f * p1.first + 4f * p2.first - p3.first) * t2 +
                        (-p0.first + 3f * p1.first - 3f * p2.first + p3.first) * t3
                    )
                val y = 0.5f * (
                    (2f * p1.second) +
                        (-p0.second + p2.second) * t +
                        (2f * p0.second - 5f * p1.second + 4f * p2.second - p3.second) * t2 +
                        (-p0.second + 3f * p1.second - 3f * p2.second + p3.second) * t3
                    )
                salida.add(x)
                salida.add(y)
            }
        }
        return crearTrazo(salida.toFloatArray(), tool, colorArgb, anchoBasePt, estiloLinea, rellenoAlpha)
    }

    /**
     * Reconocedor geométrico puro para un trazo a mano alzada (`shapeRecognizer`):
     * identifica rectas, círculos/elipses, triángulos y rectángulos sin alterar escritura normal.
     */
    fun reconocerForma(
        puntosCrudos: FloatArray,
        tool: HerramientaTrazo = HerramientaTrazo.PEN,
        colorArgb: Int = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
        anchoBasePt: Float = ConstantesXopp.GROSOR_FINO_PT,
        estiloLinea: EstiloLinea = EstiloLinea.PLAIN,
        rellenoAlpha: Int? = null,
        imanCuadricula: Boolean = false,
        imanAngulos: Boolean = true,
    ): ResultadoAutoForma {
        val n = puntosCrudos.size / 2
        if (n < 3) return ResultadoAutoForma(TipoFormaReconocida.NINGUNA, emptyList())

        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var perimetro = 0f
        for (i in 0 until n) {
            val x = puntosCrudos[i * 2]
            val y = puntosCrudos[i * 2 + 1]
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            if (i > 0) {
                perimetro += hypot(x - puntosCrudos[(i - 1) * 2], y - puntosCrudos[(i - 1) * 2 + 1])
            }
        }

        val diag = hypot(maxX - minX, maxY - minY)
        if (perimetro < 14f || diag < 10f) {
            return ResultadoAutoForma(TipoFormaReconocida.NINGUNA, emptyList())
        }

        val xIni = puntosCrudos[0]
        val yIni = puntosCrudos[1]
        val xFin = puntosCrudos[(n - 1) * 2]
        val yFin = puntosCrudos[(n - 1) * 2 + 1]
        val distExtremos = hypot(xFin - xIni, yFin - yIni)

        // 1. Prueba de línea recta (abierta, desviación perpendicular muy pequeña respecto a la cuerda)
        if (distExtremos > perimetro * 0.88f && distExtremos >= 12f) {
            var maxDesv = 0f
            for (i in 1 until n - 1) {
                val px = puntosCrudos[i * 2]
                val py = puntosCrudos[i * 2 + 1]
                val d = sqrt(IndiceEspacialPagina.distanciaPuntoASegmentoSq(px, py, xIni, yIni, xFin, yFin))
                if (d > maxDesv) maxDesv = d
            }
            if (maxDesv / distExtremos <= 0.075f) {
                val (ax, ay) = ajustarPunto(xIni, yIni, imanCuadricula)
                var (bx, by) = ajustarPunto(xFin, yFin, imanCuadricula)
                if (imanAngulos) {
                    val p = ajustarAngulo15(ax, ay, bx, by, forzarSiempre = false, toleranciaGrados = 8f)
                    bx = p.first
                    by = p.second
                }
                return ResultadoAutoForma(
                    tipo = TipoFormaReconocida.RECTA,
                    trazos = listOf(crearTrazo(floatArrayOf(ax, ay, bx, by), tool, colorArgb, anchoBasePt, estiloLinea, null)),
                )
            }
        }

        // 2. Para formas cerradas: extremos cercanos respecto al perímetro
        val esCerrada = distExtremos <= max(24f, perimetro * 0.24f)
        if (!esCerrada) {
            return ResultadoAutoForma(TipoFormaReconocida.NINGUNA, emptyList())
        }

        // 2a. Prueba de polígono simplificado (Triángulo / Rectángulo) vía Ramer-Douglas-Peucker
        val epsRdp = max(4f, diag * 0.085f)
        val simp = simplificarRdp(puntosCrudos, epsRdp)
        // Fusionar último punto con primero si están muy juntos
        val vertices = ArrayList<Pair<Float, Float>>(simp.size)
        for (p in simp) vertices.add(p)
        if (vertices.size >= 2) {
            val pri = vertices.first()
            val ult = vertices.last()
            if (hypot(ult.first - pri.first, ult.second - pri.second) <= max(18f, diag * 0.22f)) {
                vertices.removeAt(vertices.lastIndex)
            }
        }

        // Verificar si es triángulo limpio (3 vértices con área significativa)
        if (vertices.size == 3) {
            val area = areaPoligono(vertices)
            val areaCaja = (maxX - minX) * (maxY - minY)
            if (areaCaja > 1f && area / areaCaja in 0.22f..0.75f) {
                val ajustados = vertices.map { ajustarPunto(it.first, it.second, imanCuadricula) }
                val pts = floatArrayOf(
                    ajustados[0].first, ajustados[0].second,
                    ajustados[1].first, ajustados[1].second,
                    ajustados[2].first, ajustados[2].second,
                    ajustados[0].first, ajustados[0].second,
                )
                return ResultadoAutoForma(
                    tipo = TipoFormaReconocida.TRIANGULO,
                    trazos = listOf(crearTrazo(pts, tool, colorArgb, anchoBasePt, estiloLinea, rellenoAlpha)),
                )
            }
        }

        // Verificar si es rectángulo (4 vértices con ángulos internos cercanos a 90°)
        if (vertices.size == 4) {
            var todosRectos = true
            for (i in 0 until 4) {
                val prev = vertices[(i + 3) % 4]
                val cur = vertices[i]
                val next = vertices[(i + 1) % 4]
                val ang = anguloGradosEnVertice(prev, cur, next)
                if (abs(ang - 90f) > 25f) {
                    todosRectos = false
                    break
                }
            }
            if (todosRectos) {
                // Si está casi alineado a los ejes (<= 10°), enderezar a rectángulo perfecto
                val angLado0 = Math.toDegrees(
                    atan2((vertices[1].second - vertices[0].second).toDouble(), (vertices[1].first - vertices[0].first).toDouble()),
                ).toFloat()
                val mod90 = abs(angLado0 % 90f)
                val alineado = mod90 <= 12f || mod90 >= 78f
                val pts = if (alineado) {
                    val (l, t) = ajustarPunto(minX, minY, imanCuadricula)
                    val (r, b) = ajustarPunto(maxX, maxY, imanCuadricula)
                    floatArrayOf(l, t, r, t, r, b, l, b, l, t)
                } else {
                    val v = vertices.map { ajustarPunto(it.first, it.second, imanCuadricula) }
                    floatArrayOf(
                        v[0].first, v[0].second,
                        v[1].first, v[1].second,
                        v[2].first, v[2].second,
                        v[3].first, v[3].second,
                        v[0].first, v[0].second,
                    )
                }
                return ResultadoAutoForma(
                    tipo = TipoFormaReconocida.RECTANGULO,
                    trazos = listOf(crearTrazo(pts, tool, colorArgb, anchoBasePt, estiloLinea, rellenoAlpha)),
                )
            }
        }

        // 2b. Prueba de círculo / elipse: todos los puntos cercanos a la frontera elíptica normalizada
        val rx = (maxX - minX) * 0.5f
        val ry = (maxY - minY) * 0.5f
        if (rx >= 6f && ry >= 6f) {
            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            var sumaErr = 0f
            var sumaSq = 0f
            for (i in 0 until n) {
                val nx = (puntosCrudos[i * 2] - cx) / rx
                val ny = (puntosCrudos[i * 2 + 1] - cy) / ry
                val d = abs(hypot(nx, ny) - 1f)
                sumaErr += d
                sumaSq += d * d
            }
            val mediaErr = sumaErr / n
            val rmsErr = sqrt(sumaSq / n)
            // Un rectángulo tiene rmsErr ~0.18-0.21; una elipse o círculo a mano tiene mediaErr < 0.14
            if (mediaErr <= 0.14f && rmsErr <= 0.17f) {
                val esCasiCirculo = abs(rx - ry) / max(rx, ry) <= 0.14f
                val rFinalX = if (esCasiCirculo) (rx + ry) * 0.5f else rx
                val rFinalY = if (esCasiCirculo) rFinalX else ry
                val (cAdjX, cAdjY) = ajustarPunto(cx, cy, imanCuadricula)
                val pts = muestrearElipse(cAdjX, cAdjY, rFinalX, rFinalY, segmentos = 48)
                return ResultadoAutoForma(
                    tipo = TipoFormaReconocida.ELIPSE,
                    trazos = listOf(crearTrazo(pts, tool, colorArgb, anchoBasePt, estiloLinea, rellenoAlpha)),
                )
            }
        }

        return ResultadoAutoForma(TipoFormaReconocida.NINGUNA, emptyList())
    }

    // --- Helpers internos ---

    private fun generarFlecha(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        doble: Boolean,
        tool: HerramientaTrazo,
        colorArgb: Int,
        anchoBasePt: Float,
        estiloLinea: EstiloLinea,
    ): List<ElementoPagina.Trazo> {
        val dx = bx - ax
        val dy = by - ay
        val len = hypot(dx, dy)
        if (len < 1f) return emptyList()
        val ang = atan2(dy.toDouble(), dx.toDouble())
        val cabezaLen = max(7.5f, min(len * 0.28f, max(10f, anchoBasePt * 6.5f)))
        val apertura = Math.toRadians(28.0)

        val trazos = ArrayList<ElementoPagina.Trazo>(if (doble) 3 else 2)
        // Cuerpo principal
        trazos.add(crearTrazo(floatArrayOf(ax, ay, bx, by), tool, colorArgb, anchoBasePt, estiloLinea, null))

        // Punta en destino (bx, by)
        val p1x = bx - cos(ang - apertura).toFloat() * cabezaLen
        val p1y = by - sin(ang - apertura).toFloat() * cabezaLen
        val p2x = bx - cos(ang + apertura).toFloat() * cabezaLen
        val p2y = by - sin(ang + apertura).toFloat() * cabezaLen
        trazos.add(crearTrazo(floatArrayOf(p1x, p1y, bx, by, p2x, p2y), tool, colorArgb, anchoBasePt, EstiloLinea.PLAIN, null))

        if (doble) {
            val q1x = ax + cos(ang - apertura).toFloat() * cabezaLen
            val q1y = ay + sin(ang - apertura).toFloat() * cabezaLen
            val q2x = ax + cos(ang + apertura).toFloat() * cabezaLen
            val q2y = ay + sin(ang + apertura).toFloat() * cabezaLen
            trazos.add(crearTrazo(floatArrayOf(q1x, q1y, ax, ay, q2x, q2y), tool, colorArgb, anchoBasePt, EstiloLinea.PLAIN, null))
        }
        return trazos
    }

    /**
     * Genera ejes cartesianos X/Y limpios con puntas de flecha en +Y y +X
     * (siguiendo la convención de Xournal++ 1.3.8: origen en esquina `(x0, y1)` con eje Y vertical hacia `y0` y eje X horizontal hacia `x1`).
     */
    private fun generarEjesCartesianos(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        tool: HerramientaTrazo,
        colorArgb: Int,
        anchoBasePt: Float,
        estiloLinea: EstiloLinea,
    ): List<ElementoPagina.Trazo> {
        val ancho = abs(bx - ax)
        val alto = abs(by - ay)
        if (ancho < 4f && alto < 4f) return emptyList()

        // Origen en (ax, by) cuando el usuario arrastra diagonalmente; flechas apuntando hacia ay y bx
        val ox = ax
        val oy = by
        val cabeza = max(6.5f, min(min(max(ancho, 20f), max(alto, 20f)) * 0.16f, max(9f, anchoBasePt * 5.5f)))
        val dirY = if (ay <= oy) -1f else 1f
        val dirX = if (bx >= ox) 1f else -1f

        val trazos = ArrayList<ElementoPagina.Trazo>(3)
        // Ejes en L: (ox, ay) -> (ox, oy) -> (bx, oy)
        trazos.add(crearTrazo(floatArrayOf(ox, ay, ox, oy, bx, oy), tool, colorArgb, anchoBasePt, estiloLinea, null))

        // Punta de flecha eje Y en (ox, ay)
        if (alto >= 10f) {
            trazos.add(
                crearTrazo(
                    floatArrayOf(
                        ox - cabeza * 0.55f, ay - dirY * cabeza,
                        ox, ay,
                        ox + cabeza * 0.55f, ay - dirY * cabeza,
                    ),
                    tool, colorArgb, anchoBasePt, EstiloLinea.PLAIN, null,
                ),
            )
        }
        // Punta de flecha eje X en (bx, oy)
        if (ancho >= 10f) {
            trazos.add(
                crearTrazo(
                    floatArrayOf(
                        bx - dirX * cabeza, oy - cabeza * 0.55f,
                        bx, oy,
                        bx - dirX * cabeza, oy + cabeza * 0.55f,
                    ),
                    tool, colorArgb, anchoBasePt, EstiloLinea.PLAIN, null,
                ),
            )
        }
        return trazos
    }

    private fun muestrearElipse(cx: Float, cy: Float, rx: Float, ry: Float, segmentos: Int): FloatArray {
        val pts = FloatArray((segmentos + 1) * 2)
        for (i in 0..segmentos) {
            val ang = (2.0 * PI * i.toDouble()) / segmentos.toDouble()
            pts[i * 2] = cx + cos(ang).toFloat() * rx
            pts[i * 2 + 1] = cy + sin(ang).toFloat() * ry
        }
        return pts
    }

    private fun crearTrazo(
        puntos: FloatArray,
        tool: HerramientaTrazo,
        colorArgb: Int,
        anchoBasePt: Float,
        estiloLinea: EstiloLinea,
        rellenoAlpha: Int?,
    ): ElementoPagina.Trazo = ElementoPagina.Trazo(
        tool = tool,
        colorArgb = colorArgb,
        anchoBase = anchoBasePt,
        presiones = null,
        puntos = puntos,
        estiloLinea = estiloLinea,
        capStyle = EstiloExtremo.ROUND,
        rellenoAlpha = rellenoAlpha,
        id = GeneradorIds.siguienteElementoId(),
    )

    private fun simplificarRdp(puntos: FloatArray, epsilon: Float): List<Pair<Float, Float>> {
        val n = puntos.size / 2
        if (n <= 2) {
            return List(n) { i -> puntos[i * 2] to puntos[i * 2 + 1] }
        }
        val conservar = BooleanArray(n)
        conservar[0] = true
        conservar[n - 1] = true

        fun rdp(ini: Int, fin: Int) {
            if (fin <= ini + 1) return
            val ax = puntos[ini * 2]
            val ay = puntos[ini * 2 + 1]
            val bx = puntos[fin * 2]
            val by = puntos[fin * 2 + 1]
            var maxDist = 0f
            var idxMax = -1
            for (i in ini + 1 until fin) {
                val d = sqrt(IndiceEspacialPagina.distanciaPuntoASegmentoSq(puntos[i * 2], puntos[i * 2 + 1], ax, ay, bx, by))
                if (d > maxDist) {
                    maxDist = d
                    idxMax = i
                }
            }
            if (maxDist > epsilon && idxMax > 0) {
                conservar[idxMax] = true
                rdp(ini, idxMax)
                rdp(idxMax, fin)
            }
        }
        rdp(0, n - 1)
        val res = ArrayList<Pair<Float, Float>>()
        for (i in 0 until n) {
            if (conservar[i]) res.add(puntos[i * 2] to puntos[i * 2 + 1])
        }
        return res
    }

    private fun areaPoligono(verts: List<Pair<Float, Float>>): Float {
        if (verts.size < 3) return 0f
        var suma = 0f
        for (i in verts.indices) {
            val a = verts[i]
            val b = verts[(i + 1) % verts.size]
            suma += a.first * b.second - b.first * a.second
        }
        return abs(suma) * 0.5f
    }

    private fun anguloGradosEnVertice(
        a: Pair<Float, Float>,
        b: Pair<Float, Float>,
        c: Pair<Float, Float>,
    ): Float {
        val v1x = a.first - b.first
        val v1y = a.second - b.second
        val v2x = c.first - b.first
        val v2y = c.second - b.second
        val m1 = hypot(v1x, v1y)
        val m2 = hypot(v2x, v2y)
        if (m1 < 1e-4f || m2 < 1e-4f) return 0f
        val cosA = ((v1x * v2x + v1y * v2y) / (m1 * m2)).coerceIn(-1f, 1f)
        return Math.toDegrees(kotlin.math.acos(cosA.toDouble())).toFloat()
    }
}
