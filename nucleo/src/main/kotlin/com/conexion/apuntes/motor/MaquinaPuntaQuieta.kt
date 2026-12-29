package com.conexion.apuntes.motor

import kotlin.math.hypot

/**
 * Estados exactos de la máquina de estados del gesto «Punta quieta»
 * (`diseno/ESPECIFICACION_DISENO.md` §2.4 B).
 */
enum class EstadoPuntaQuieta {
    IDLE,
    TENTATIVE_STROKE,
    HOLD_HALO,
    SUMMON_TOOLBAR,
    DRAWING_STROKE,
    SHAPE_HOLD_READY,
}

/** Estado visual en vivo del halo de progreso circular `44 × 44 dp` sobre la punta del lápiz. */
data class EstadoHaloPuntaQuieta(
    val visible: Boolean = false,
    val xPx: Float = 0f,
    val yPx: Float = 0f,
    val progreso: Float = 0f,
) {
    companion object {
        val OCULTO = EstadoHaloPuntaQuieta(visible = false)
    }
}

/** Eventos discretos emitidos por [MaquinaPuntaQuieta] al avanzar el tiempo o recibir movimiento. */
sealed interface EventoPuntaQuieta {
    data object Ninguno : EventoPuntaQuieta
    data class MostrarHalo(val xPx: Float, val yPx: Float, val progreso: Float) : EventoPuntaQuieta
    data object OcultarHalo : EventoPuntaQuieta
    data class InvocarBarra(val xPx: Float, val yPx: Float) : EventoPuntaQuieta
    data class MantenerParaForma(val xPx: Float, val yPx: Float) : EventoPuntaQuieta
}

/** Resultado al levantar el lápiz (`ACTION_UP` / `WM_POINTERUP`) respecto al trazo en curso. */
enum class AccionAlSoltarLapiz {
    /** Nada que consolidar (no había trazo o ya se descartó al invocar la barra). */
    IGNORAR,
    /** Conservar y consolidar el trazo / punto / tilde normalmente. */
    CONSERVAR_TRAZO,
    /** Descartar el trazo tentativo sin manchar la hoja. */
    DESCARTAR_TRAZO,
}

/**
 * Máquina de estados pura (100% JVM, compartida entre Android y Windows)
 * para el gesto «Mantener punta quieta»:
 *
 * - `0 ms`: `IDLE -> TENTATIVE_STROKE` (si barra no fijada) o `DRAWING_STROKE` (si fijada).
 * - `130 ms` con `dist < 8 dp`: `TENTATIVE_STROKE -> HOLD_HALO` (progreso `0..1` hasta `umbralInvocacionMs`).
 * - `460 ms` (configurable `350 / 460 / 700 ms`) con `dist < 8 dp`: `HOLD_HALO -> SUMMON_TOOLBAR`
 *   descartando el trazo tentativo sin manchar la hoja.
 * - Soltar antes de `umbralInvocacionMs`: cancela halo y devuelve [AccionAlSoltarLapiz.CONSERVAR_TRAZO].
 * - `dist >= 8 dp` antes de `umbralInvocacionMs`: pasa a `DRAWING_STROKE` con `0 ms` de pérdida.
 * - `recorridoTotal >= 30 dp` + quietud final `>= 420 ms`: `DRAWING_STROKE -> SHAPE_HOLD_READY`.
 */
class MaquinaPuntaQuieta(
    val densidad: Float,
    var umbralInvocacionMs: Long = UMBRAL_INVOCACION_DEFECTO_MS,
    var barraFijada: Boolean = false,
    var habilitarHoldForma: Boolean = true,
) {
    val umbralQuietudPx: Float get() = UMBRAL_QUIETUD_DP * densidad
    val umbralRecorridoFormaPx: Float get() = UMBRAL_RECORRIDO_FORMA_DP * densidad
    val umbralQuietudFinalFormaPx: Float get() = UMBRAL_QUIETUD_FINAL_FORMA_DP * densidad

    var estado: EstadoPuntaQuieta = EstadoPuntaQuieta.IDLE
        private set

    var origenXPx: Float = 0f
        private set
    var origenYPx: Float = 0f
        private set
    var inicioMs: Long = 0L
        private set
    var distanciaMaxDesdeOrigenPx: Float = 0f
        private set
    var recorridoTotalPx: Float = 0f
        private set

    private var ultimoXPx: Float = 0f
    private var ultimoYPx: Float = 0f
    private var anclaFormaXPx: Float = 0f
    private var anclaFormaYPx: Float = 0f
    private var anclaFormaMs: Long = 0L

    fun iniciar(xPx: Float, yPx: Float, tiempoMs: Long) {
        origenXPx = xPx
        origenYPx = yPx
        ultimoXPx = xPx
        ultimoYPx = yPx
        inicioMs = tiempoMs
        distanciaMaxDesdeOrigenPx = 0f
        recorridoTotalPx = 0f
        anclaFormaXPx = xPx
        anclaFormaYPx = yPx
        anclaFormaMs = tiempoMs

        estado = if (barraFijada) {
            EstadoPuntaQuieta.DRAWING_STROKE
        } else {
            EstadoPuntaQuieta.TENTATIVE_STROKE
        }
    }

    fun mover(xPx: Float, yPx: Float, tiempoMs: Long): EventoPuntaQuieta {
        if (estado == EstadoPuntaQuieta.IDLE || estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) {
            return EventoPuntaQuieta.Ninguno
        }

        val paso = hypot(xPx - ultimoXPx, yPx - ultimoYPx)
        recorridoTotalPx += paso
        ultimoXPx = xPx
        ultimoYPx = yPx

        val distOrigen = hypot(xPx - origenXPx, yPx - origenYPx)
        if (distOrigen > distanciaMaxDesdeOrigenPx) {
            distanciaMaxDesdeOrigenPx = distOrigen
        }

        when (estado) {
            EstadoPuntaQuieta.TENTATIVE_STROKE -> {
                if (distanciaMaxDesdeOrigenPx >= umbralQuietudPx) {
                    estado = EstadoPuntaQuieta.DRAWING_STROKE
                    anclaFormaXPx = xPx
                    anclaFormaYPx = yPx
                    anclaFormaMs = tiempoMs
                    return EventoPuntaQuieta.Ninguno
                }
                return evaluarTiempo(tiempoMs)
            }

            EstadoPuntaQuieta.HOLD_HALO -> {
                if (distanciaMaxDesdeOrigenPx >= umbralQuietudPx) {
                    estado = EstadoPuntaQuieta.DRAWING_STROKE
                    anclaFormaXPx = xPx
                    anclaFormaYPx = yPx
                    anclaFormaMs = tiempoMs
                    return EventoPuntaQuieta.OcultarHalo
                }
                return evaluarTiempo(tiempoMs)
            }

            EstadoPuntaQuieta.DRAWING_STROKE -> {
                if (hypot(xPx - anclaFormaXPx, yPx - anclaFormaYPx) >= umbralQuietudFinalFormaPx) {
                    anclaFormaXPx = xPx
                    anclaFormaYPx = yPx
                    anclaFormaMs = tiempoMs
                } else {
                    return evaluarTiempo(tiempoMs)
                }
                return EventoPuntaQuieta.Ninguno
            }

            EstadoPuntaQuieta.SHAPE_HOLD_READY -> return EventoPuntaQuieta.Ninguno
            EstadoPuntaQuieta.IDLE, EstadoPuntaQuieta.SUMMON_TOOLBAR -> return EventoPuntaQuieta.Ninguno
        }
    }

    /**
     * Avanza la máquina de estados en el instante [ahoraMs].
     */
    fun evaluarTiempo(ahoraMs: Long): EventoPuntaQuieta {
        val dt = (ahoraMs - inicioMs).coerceAtLeast(0L)
        val umbralInvocar = umbralInvocacionMs.coerceAtLeast(DELAY_HALO_MS + 60L)

        return when (estado) {
            EstadoPuntaQuieta.TENTATIVE_STROKE -> {
                if (distanciaMaxDesdeOrigenPx >= umbralQuietudPx) {
                    estado = EstadoPuntaQuieta.DRAWING_STROKE
                    EventoPuntaQuieta.Ninguno
                } else if (dt >= umbralInvocar) {
                    estado = EstadoPuntaQuieta.SUMMON_TOOLBAR
                    EventoPuntaQuieta.InvocarBarra(origenXPx, origenYPx)
                } else if (dt >= DELAY_HALO_MS) {
                    estado = EstadoPuntaQuieta.HOLD_HALO
                    val progreso = ((dt - DELAY_HALO_MS).toFloat() / (umbralInvocar - DELAY_HALO_MS).toFloat())
                        .coerceIn(0f, 1f)
                    EventoPuntaQuieta.MostrarHalo(origenXPx, origenYPx, progreso)
                } else {
                    EventoPuntaQuieta.Ninguno
                }
            }

            EstadoPuntaQuieta.HOLD_HALO -> {
                if (distanciaMaxDesdeOrigenPx >= umbralQuietudPx) {
                    estado = EstadoPuntaQuieta.DRAWING_STROKE
                    EventoPuntaQuieta.OcultarHalo
                } else if (dt >= umbralInvocar) {
                    estado = EstadoPuntaQuieta.SUMMON_TOOLBAR
                    EventoPuntaQuieta.InvocarBarra(origenXPx, origenYPx)
                } else {
                    val progreso = ((dt - DELAY_HALO_MS).toFloat() / (umbralInvocar - DELAY_HALO_MS).toFloat())
                        .coerceIn(0f, 1f)
                    EventoPuntaQuieta.MostrarHalo(origenXPx, origenYPx, progreso)
                }
            }

            EstadoPuntaQuieta.DRAWING_STROKE -> {
                if (
                    habilitarHoldForma &&
                    recorridoTotalPx >= umbralRecorridoFormaPx &&
                    (ahoraMs - anclaFormaMs) >= DELAY_HOLD_FORMA_MS
                ) {
                    estado = EstadoPuntaQuieta.SHAPE_HOLD_READY
                    EventoPuntaQuieta.MantenerParaForma(ultimoXPx, ultimoYPx)
                } else {
                    EventoPuntaQuieta.Ninguno
                }
            }

            EstadoPuntaQuieta.IDLE,
            EstadoPuntaQuieta.SUMMON_TOOLBAR,
            EstadoPuntaQuieta.SHAPE_HOLD_READY,
            -> EventoPuntaQuieta.Ninguno
        }
    }

    fun finalizar(): AccionAlSoltarLapiz {
        val accion = when (estado) {
            EstadoPuntaQuieta.IDLE -> AccionAlSoltarLapiz.IGNORAR
            EstadoPuntaQuieta.SUMMON_TOOLBAR -> AccionAlSoltarLapiz.IGNORAR
            EstadoPuntaQuieta.TENTATIVE_STROKE,
            EstadoPuntaQuieta.HOLD_HALO,
            EstadoPuntaQuieta.DRAWING_STROKE,
            EstadoPuntaQuieta.SHAPE_HOLD_READY,
            -> AccionAlSoltarLapiz.CONSERVAR_TRAZO
        }
        reset()
        return accion
    }

    fun cancelar(): AccionAlSoltarLapiz {
        val habiaTrazo = estado == EstadoPuntaQuieta.TENTATIVE_STROKE ||
            estado == EstadoPuntaQuieta.HOLD_HALO ||
            estado == EstadoPuntaQuieta.DRAWING_STROKE ||
            estado == EstadoPuntaQuieta.SHAPE_HOLD_READY
        reset()
        return if (habiaTrazo) AccionAlSoltarLapiz.DESCARTAR_TRAZO else AccionAlSoltarLapiz.IGNORAR
    }

    fun reset() {
        estado = EstadoPuntaQuieta.IDLE
        distanciaMaxDesdeOrigenPx = 0f
        recorridoTotalPx = 0f
    }

    companion object {
        const val DELAY_HALO_MS = 130L
        const val UMBRAL_INVOCACION_DEFECTO_MS = 460L
        const val DELAY_HOLD_FORMA_MS = 420L
        const val UMBRAL_QUIETUD_DP = 8f
        const val UMBRAL_RECORRIDO_FORMA_DP = 30f
        const val UMBRAL_QUIETUD_FINAL_FORMA_DP = 6f
    }
}
