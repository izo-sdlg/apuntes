package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.GeneradorIds
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Elemento junto con su índice original dentro de `capa.elementos` para revertir borrados
 * conservando exactamente el orden Z.
 */
data class ElementoConPosicion(
    val indice: Int,
    val elemento: ElementoPagina,
)

/** Resultado geométrico de dividir un único [ElementoPagina.Trazo] con un disco borrador. */
data class ResultadoDivisionTrazo(
    val modificado: Boolean,
    val piezasResultantes: List<ElementoPagina.Trazo>,
)

/** Cambio incremental aplicado en un paso de borrado (`deleteStroke` o `standard`). */
data class CambioBorrado(
    val huboCambios: Boolean,
    val regionSuciaPt: RectanguloPt? = null,
)

/** Resultado final consolidado de un gesto completo de borrado (`ACTION_DOWN`..`ACTION_UP`). */
data class LoteBorradoFinalizado(
    val paginaIndice: Int,
    val capaIndice: Int,
    val eliminados: List<ElementoConPosicion>,
    val agregados: List<ElementoConPosicion>,
    val regionSuciaPt: RectanguloPt,
)

/**
 * Motor de borrado 1:1 con Xournal++ 1.3.8:
 * - `deleteStroke`: consulta [IndiceEspacialPagina] en `O(1)` y elimina cada trazo intersectado completo.
 * - `standard`: calcula la intersección analítica exacta círculo–segmento y divide los trazos
 *   tocados en sub-trazos válidos para `.xopp` (preservando exactamente `presiones`, color,
 *   estilo de línea, `capStyle`, `fillAlpha` y metadatos de audio).
 * - `whiteout`: se traza como `<stroke tool="eraser">` opaco del color del papel a través de
 *   la tubería húmeda estándar de [VistaLienzo].
 *
 * Lógica 100% pura Kotlin sin dependencias Android para pruebas unitarias JVM rigurosas.
 */
object MotorBorrador {

    private const val EPS_T = 1e-4f
    private const val LONGITUD_MINIMA_PIEZA_PT = 0.08f

    /**
     * Divide [trazo] eliminando todas las porciones dentro del disco `(cx, cy, radioPt)`.
     * Conserva las mitades restantes como [ElementoPagina.Trazo] 100% válidos para Xournal++ 1.3.8.
     */
    fun dividirTrazoConCirculo(
        trazo: ElementoPagina.Trazo,
        cx: Float,
        cy: Float,
        radioPt: Float,
    ): ResultadoDivisionTrazo {
        val n = trazo.numPuntos
        if (n == 0 || radioPt <= 0f) return ResultadoDivisionTrazo(false, listOf(trazo))

        val caja = trazo.boundingBox()
        val rTotal = radioPt + trazo.anchoBase * 0.5f
        if (
            cx < caja.left - rTotal || cx > caja.right + rTotal ||
            cy < caja.top - rTotal || cy > caja.bottom + rTotal
        ) {
            return ResultadoDivisionTrazo(false, listOf(trazo))
        }

        // Caso punto único o micro-punto degenerado (`x y x y`)
        if (n == 1 || (n == 2 && hypot(trazo.x(1) - trazo.x(0), trazo.y(1) - trazo.y(0)) < 0.01f)) {
            val d = hypot(trazo.x(0) - cx, trazo.y(0) - cy)
            return if (d <= radioPt + trazo.anchoBase * 0.5f) {
                ResultadoDivisionTrazo(modificado = true, piezasResultantes = emptyList())
            } else {
                ResultadoDivisionTrazo(modificado = false, piezasResultantes = listOf(trazo))
            }
        }

        val tienePres = trazo.tienePresion
        val piezas = ArrayList<ElementoPagina.Trazo>()
        var ptsActual = ArrayList<Float>(n * 2)
        var presActual = if (tienePres) ArrayList<Float>(n) else null
        var modificado = false

        fun cerrarPiezaActual() {
            val numPts = ptsActual.size / 2
            val pres = presActual
            if (numPts >= 2 && longitudPolilinea(ptsActual) >= LONGITUD_MINIMA_PIEZA_PT) {
                val arrPts = FloatArray(ptsActual.size) { ptsActual[it] }
                val arrPres = if (tienePres && pres != null && pres.size == numPts - 1) {
                    FloatArray(pres.size) { pres[it] }
                } else if (tienePres && pres != null && pres.isNotEmpty()) {
                    FloatArray(numPts - 1) { idx -> pres[min(idx, pres.lastIndex)] }
                } else {
                    null
                }
                piezas.add(
                    ElementoPagina.Trazo(
                        tool = trazo.tool,
                        colorArgb = trazo.colorArgb,
                        anchoBase = trazo.anchoBase,
                        presiones = arrPres,
                        puntos = arrPts,
                        estiloLinea = trazo.estiloLinea,
                        capStyle = trazo.capStyle,
                        rellenoAlpha = trazo.rellenoAlpha,
                        audioFn = trazo.audioFn,
                        audioTs = trazo.audioTs,
                        patronLineaPersonalizado = trazo.patronLineaPersonalizado,
                        id = GeneradorIds.siguienteElementoId(),
                    )
                )
            }
            ptsActual = ArrayList()
            presActual = if (tienePres) ArrayList() else null
        }

        fun agregarSubsegmento(x0: Float, y0: Float, x1: Float, y1: Float, anchoSeg: Float) {
            if (ptsActual.isEmpty()) {
                ptsActual.add(x0)
                ptsActual.add(y0)
                ptsActual.add(x1)
                ptsActual.add(y1)
                presActual?.add(anchoSeg)
            } else {
                val ux = ptsActual[ptsActual.size - 2]
                val uy = ptsActual[ptsActual.size - 1]
                if (hypot(x0 - ux, y0 - uy) > 1e-3f) {
                    cerrarPiezaActual()
                    ptsActual.add(x0)
                    ptsActual.add(y0)
                }
                ptsActual.add(x1)
                ptsActual.add(y1)
                presActual?.add(anchoSeg)
            }
        }

        val rSqBase = radioPt * radioPt

        for (i in 0 until n - 1) {
            val ax = trazo.x(i)
            val ay = trazo.y(i)
            val bx = trazo.x(i + 1)
            val by = trazo.y(i + 1)
            val wSeg = trazo.anchoEnSegmento(i)

            val dx = bx - ax
            val dy = by - ay
            val a = dx * dx + dy * dy
            val fx = ax - cx
            val fy = ay - cy

            if (a <= 1e-8f) {
                val dentro = fx * fx + fy * fy <= rSqBase
                if (dentro) {
                    modificado = true
                    cerrarPiezaActual()
                }
                continue
            }

            val b = 2f * (fx * dx + fy * dy)
            val c = fx * fx + fy * fy - rSqBase
            val disc = b * b - 4f * a * c

            if (disc <= 0f) {
                // La recta no penetra el interior del disco -> el segmento completo sobrevive
                agregarSubsegmento(ax, ay, bx, by, wSeg)
                continue
            }

            val raiz = sqrt(disc)
            val inv2a = 1f / (2f * a)
            val t1 = (-b - raiz) * inv2a
            val t2 = (-b + raiz) * inv2a

            if (t2 <= EPS_T || t1 >= 1f - EPS_T) {
                // La intersección cae fuera de [0, 1] -> el segmento completo sobrevive
                agregarSubsegmento(ax, ay, bx, by, wSeg)
                continue
            }

            // El disco corta realmente este segmento
            modificado = true

            // Mitad izquierda sobreviviente: [0, t1]
            if (t1 > EPS_T) {
                val ix1 = ax + t1 * dx
                val iy1 = ay + t1 * dy
                agregarSubsegmento(ax, ay, ix1, iy1, wSeg)
            }

            // El interior (t1, t2) queda borrado -> cerrar la pieza izquierda
            cerrarPiezaActual()

            // Mitad derecha sobreviviente: [t2, 1]
            if (t2 < 1f - EPS_T) {
                val ix2 = ax + t2 * dx
                val iy2 = ay + t2 * dy
                agregarSubsegmento(ix2, iy2, bx, by, wSeg)
            }
        }

        cerrarPiezaActual()
        return if (!modificado) {
            ResultadoDivisionTrazo(modificado = false, piezasResultantes = listOf(trazo))
        } else {
            ResultadoDivisionTrazo(modificado = true, piezasResultantes = piezas)
        }
    }

    private fun longitudPolilinea(pts: List<Float>): Float {
        var total = 0f
        var i = 0
        while (i + 3 < pts.size) {
            total += hypot(pts[i + 2] - pts[i], pts[i + 3] - pts[i + 1])
            i += 2
        }
        return total
    }

    internal fun unirRects(a: RectanguloPt?, b: RectanguloPt): RectanguloPt {
        if (a == null) return b
        return RectanguloPt(
            left = min(a.left, b.left),
            top = min(a.top, b.top),
            right = max(a.right, b.right),
            bottom = max(a.bottom, b.bottom),
        )
    }
}

/**
 * Sesión interactiva de un gesto de borrado (`ACTION_DOWN` → `ACTION_MOVE` → `ACTION_UP`)
 * sobre una página y capa específicas.
 *
 * Mantiene los cambios acumulados para emitir al final UN solo [LoteBorradoFinalizado]
 * atómico en `HistorialComandos` (1 toque de Undo restaura exactamente todo el barrido).
 */
class SesionBorrado(
    val paginaIndice: Int,
    val capaIndice: Int,
    val modoStandardSplit: Boolean,
    val radioPt: Float,
    private val pagina: Pagina,
    private val indicePagina: IndiceEspacialPagina?,
) {
    /** Índices originales exactos de los elementos de la capa al iniciar el gesto (`0..N-1`). */
    private val indicesInicialesPorId: Map<Long, Int> = run {
        val elems = pagina.capas.getOrNull(capaIndice)?.elementos
        if (elems.isNullOrEmpty()) {
            emptyMap()
        } else {
            val mapa = HashMap<Long, Int>(elems.size)
            for (i in elems.indices) {
                mapa[elems[i].id] = i
            }
            mapa
        }
    }

    /** Trazos originales de la capa que existían al iniciar el gesto y fueron borrados/divididos. */
    private val originalesEliminados = LinkedHashMap<Long, ElementoConPosicion>()

    /** Trazos creados durante este gesto por `standard` splitting (aún presentes en la capa). */
    private val creadosActivos = LinkedHashMap<Long, ElementoPagina.Trazo>()

    private var ultimoXPt: Float? = null
    private var ultimoYPt: Float? = null
    private var regionTotalSucia: RectanguloPt? = null

    /** Aplica el disco borrador desde la última posición hasta `(xPt, yPt)` con sub-muestreo continuo. */
    fun borrarHasta(xPt: Float, yPt: Float): CambioBorrado {
        val prevX = ultimoXPt
        val prevY = ultimoYPt
        ultimoXPt = xPt
        ultimoYPt = yPt

        var regionPaso: RectanguloPt? = null
        if (prevX == null || prevY == null) {
            regionPaso = aplicarDiscoEn(xPt, yPt)
        } else {
            val dist = hypot(xPt - prevX, yPt - prevY)
            val pasoMax = max(0.75f, radioPt * 0.45f)
            val pasos = max(1, ceil((dist / pasoMax).toDouble()).toInt()).coerceAtMost(48)
            for (s in 1..pasos) {
                val frac = s.toFloat() / pasos.toFloat()
                val px = prevX + (xPt - prevX) * frac
                val py = prevY + (yPt - prevY) * frac
                val r = aplicarDiscoEn(px, py)
                if (r != null) {
                    regionPaso = MotorBorrador.unirRects(regionPaso, r)
                }
            }
        }

        if (regionPaso != null) {
            regionTotalSucia = MotorBorrador.unirRects(regionTotalSucia, regionPaso)
        }
        return CambioBorrado(huboCambios = regionPaso != null, regionSuciaPt = regionPaso)
    }

    /** Consolida el gesto de borrado en un único lote atómico para `HistorialComandos` + `journal.bin`. */
    fun finalizar(): LoteBorradoFinalizado? {
        val region = regionTotalSucia ?: return null
        if (originalesEliminados.isEmpty() && creadosActivos.isEmpty()) return null
        val elementosFinales = pagina.capas.getOrNull(capaIndice)?.elementos.orEmpty()
        val agregadosConPos = ArrayList<ElementoConPosicion>(creadosActivos.size)
        if (creadosActivos.isNotEmpty()) {
            for (i in elementosFinales.indices) {
                val elem = elementosFinales[i]
                if (creadosActivos.containsKey(elem.id)) {
                    agregadosConPos.add(ElementoConPosicion(i, elem))
                }
            }
        }
        return LoteBorradoFinalizado(
            paginaIndice = paginaIndice,
            capaIndice = capaIndice,
            eliminados = originalesEliminados.values.sortedBy { it.indice },
            agregados = agregadosConPos,
            regionSuciaPt = region,
        )
    }

    private fun aplicarDiscoEn(cx: Float, cy: Float): RectanguloPt? {
        val capa = pagina.capas.getOrNull(capaIndice) ?: return null
        val candidatos: List<ElementoPagina.Trazo> = if (indicePagina != null) {
            indicePagina.consultarTrazosTocando(cx, cy, radioPt, capaFiltro = capaIndice)
        } else {
            capa.elementos.filterIsInstance<ElementoPagina.Trazo>().filter {
                IndiceEspacialPagina.trazoTocaPunto(it, cx, cy, radioPt)
            }
        }
        if (candidatos.isEmpty()) return null

        var regionSucia: RectanguloPt? = null

        if (!modoStandardSplit) {
            // Modo 1: deleteStroke -> eliminar cada trazo completo intersectado (ignorar corrector whiteout)
            for (trazo in candidatos) {
                if (trazo.tool == HerramientaTrazo.ERASER) continue
                val idx = capa.elementos.indexOfFirst { it.id == trazo.id }
                if (idx < 0) continue
                capa.elementos.removeAt(idx)
                indicePagina?.eliminar(trazo.id)
                registrarEliminacion(idx, trazo)
                regionSucia = MotorBorrador.unirRects(regionSucia, trazo.boundingBox())
            }
        } else {
            // Modo 2: standard -> partir polilíneas exactamente en la frontera del círculo borrador
            // preservando su posición Z original en el índice espacial (nunca saltar encima de whiteout)
            for (trazo in candidatos) {
                if (trazo.tool == HerramientaTrazo.ERASER) continue
                val res = MotorBorrador.dividirTrazoConCirculo(trazo, cx, cy, radioPt)
                if (!res.modificado) continue
                val idx = capa.elementos.indexOfFirst { it.id == trazo.id }
                if (idx < 0) continue

                capa.elementos.removeAt(idx)
                registrarEliminacion(idx, trazo)

                var insertPos = idx
                for (pieza in res.piezasResultantes) {
                    capa.elementos.add(insertPos++, pieza)
                    creadosActivos[pieza.id] = pieza
                }
                indicePagina?.reemplazarPorMultiples(capaIndice, trazo.id, res.piezasResultantes)
                regionSucia = MotorBorrador.unirRects(regionSucia, trazo.boundingBox())
            }
        }

        return regionSucia
    }

    private fun registrarEliminacion(indiceActualEnCapa: Int, trazo: ElementoPagina.Trazo) {
        if (creadosActivos.remove(trazo.id) != null) {
            // Era una pieza intermedia creada durante este mismo gesto; no existía antes del gesto.
            return
        }
        if (!originalesEliminados.containsKey(trazo.id)) {
            val indiceOriginal = indicesInicialesPorId[trazo.id] ?: indiceActualEnCapa
            originalesEliminados[trazo.id] = ElementoConPosicion(indiceOriginal, trazo)
        }
    }
}
