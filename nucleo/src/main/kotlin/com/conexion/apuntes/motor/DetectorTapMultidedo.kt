package com.conexion.apuntes.motor

import kotlin.math.hypot

/**
 * Resultado de un gesto táctil rápido multidedo al levantar todos los dedos.
 */
enum class GestoTapMultidedo {
    NINGUNO,
    UNDO_DOS_DEDOS,
    REDO_TRES_DEDOS,
}

/**
 * Detector puro (100% JVM, compartido entre Android y Windows 2-en-1) de gestos táctiles rápidos:
 * - `tap` con 2 dedos (`<= 320 ms`, movimiento `< 14 dp`) → `Undo`
 * - `tap` con 3 dedos (`<= 320 ms`, movimiento `< 14 dp`) → `Redo`
 */
class DetectorTapMultidedo(
    private val densidad: Float,
    private val ventanaMaxMs: Long = VENTANA_TAP_MAX_MS,
) {
    private val umbralMovPx: Float get() = UMBRAL_MOVIMIENTO_DP * densidad

    private var activo = false
    private var invalidado = false
    private var inicioMs = 0L
    private var maxDedosSimultaneos = 0
    private val origenes = HashMap<Int, Pair<Float, Float>>(4)

    fun onDedoAbajo(pointerId: Int, x: Float, y: Float, totalDedos: Int, tiempoMs: Long) {
        if (!activo) {
            activo = true
            invalidado = false
            inicioMs = tiempoMs
            maxDedosSimultaneos = totalDedos
            origenes.clear()
        } else if (totalDedos > maxDedosSimultaneos) {
            maxDedosSimultaneos = totalDedos
        }
        origenes[pointerId] = x to y
        if (maxDedosSimultaneos > 3) {
            invalidado = true
        }
    }

    fun onDedoMovido(pointerId: Int, x: Float, y: Float) {
        if (!activo || invalidado) return
        val origen = origenes[pointerId] ?: return
        if (hypot(x - origen.first, y - origen.second) >= umbralMovPx) {
            invalidado = true
        }
    }

    fun invalidar() {
        invalidado = true
    }

    /** Evaluar únicamente cuando se levanta el último dedo. */
    fun onTodosDedosArriba(tiempoMs: Long): GestoTapMultidedo {
        if (!activo) return GestoTapMultidedo.NINGUNO
        val duracion = (tiempoMs - inicioMs).coerceAtLeast(0L)
        val resultado = if (!invalidado && duracion <= ventanaMaxMs) {
            when (maxDedosSimultaneos) {
                2 -> GestoTapMultidedo.UNDO_DOS_DEDOS
                3 -> GestoTapMultidedo.REDO_TRES_DEDOS
                else -> GestoTapMultidedo.NINGUNO
            }
        } else {
            GestoTapMultidedo.NINGUNO
        }
        reset()
        return resultado
    }

    fun reset() {
        activo = false
        invalidado = false
        inicioMs = 0L
        maxDedosSimultaneos = 0
        origenes.clear()
    }

    companion object {
        const val VENTANA_TAP_MAX_MS = 320L
        const val UMBRAL_MOVIMIENTO_DP = 14f
    }
}
