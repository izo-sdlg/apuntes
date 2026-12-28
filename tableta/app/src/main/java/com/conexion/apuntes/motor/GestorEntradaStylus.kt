package com.conexion.apuntes.motor

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import androidx.input.motionprediction.MotionEventPredictor
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Estados exactos de la máquina de estados del gesto «Punta quieta»
 * (`diseno/ESPECIFICACION_DISENO.md` §2.4 B y `PLAN_EJECUCION.md` F3.3).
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

/** Resultado al levantar el lápiz (`ACTION_UP`) respecto al trazo en curso. */
enum class AccionAlSoltarLapiz {
    /** Nada que consolidar (no había trazo o ya se descartó al invocar la barra). */
    IGNORAR,
    /** Conservar y consolidar el trazo / punto / tilde normalmente. */
    CONSERVAR_TRAZO,
    /** Descartar el trazo tentativo sin manchar la hoja. */
    DESCARTAR_TRAZO,
}

/**
 * Máquina de estados pura (100% testeable en JVM sin dependencias de `android.os.Handler`)
 * para el gesto «Mantener punta quieta»:
 *
 * - `0 ms` (`ACTION_DOWN`): `IDLE -> TENTATIVE_STROKE` (si barra no fijada) o `DRAWING_STROKE` (si fijada).
 * - `130 ms` con `dist < 8 dp`: `TENTATIVE_STROKE -> HOLD_HALO` (progreso `0..1` hasta `umbralInvocacionMs`).
 * - `460 ms` (configurable `350 / 460 / 700 ms`) con `dist < 8 dp`: `HOLD_HALO -> SUMMON_TOOLBAR`
 *   descartando el trazo tentativo del front-buffer sin manchar la hoja.
 * - `ACTION_UP` antes de `umbralInvocacionMs` (incluyendo toques rápidos `< 250 ms`):
 *   cancela halo y devuelve [AccionAlSoltarLapiz.CONSERVAR_TRAZO] (conserva puntos y tildes).
 * - `dist >= 8 dp` antes de `umbralInvocacionMs`: pasa a `DRAWING_STROKE` con `0 ms` de pérdida.
 * - `recorridoTotal >= 30 dp` + quietud final `>= 420 ms`: `DRAWING_STROKE -> SHAPE_HOLD_READY`
 *   (reservado para reconocedor de formas en Fase 4; jamás invoca la barra flotante).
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
     * Avanza la máquina de estados en el instante [ahoraMs] (llamado tanto en `ACTION_MOVE`
     * como desde el temporizador / `postOnAnimation` cuando la punta está completamente quieta).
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

/**
 * Resultado de un gesto táctil rápido multidedo al levantar todos los dedos.
 */
enum class GestoTapMultidedo {
    NINGUNO,
    UNDO_DOS_DEDOS,
    REDO_TRES_DEDOS,
}

/**
 * Detector puro (100% testeable en JVM) de gestos táctiles rápidos:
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

    /** Evaluar únicamente cuando se levanta el último dedo (`ACTION_UP`). */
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

/**
 * Filtro puro de rechazo de palma (100% testeable en JVM).
 *
 * Combina 4 barreras complementarias al rechazo nativo de MagicOS:
 * 1. Prioridad absoluta a `TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER`.
 * 2. Bloqueo por `pointerId` de cualquier dedo/palma que estuviera apoyado mientras el lápiz
 *    tocó la pantalla (sigue ignorado hasta que ese puntero se levanta por completo).
 * 3. Ventana de rechazo durante hover del lápiz (`250 ms` desde el último `HOVER_MOVE` del stylus).
 * 4. Descarte por tamaño de contacto amplio (`touchMajor >= 36 dp` -> palma / talón de la mano).
 */
class FiltroRechazoPalma(
    private val densidad: Float,
) {
    private val punterosPalmaBloqueados = HashSet<Int>()
    private var stylusActivo = false
    private var ultimoHoverStylusMs = Long.MIN_VALUE / 2
    private var ultimoFinStylusMs = Long.MIN_VALUE / 2

    val umbralAreaPalmaPx: Float get() = UMBRAL_PALMA_TOUCH_MAJOR_DP * densidad

    fun esHerramientaLapiz(toolType: Int): Boolean =
        toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER

    fun registrarHoverStylus(tiempoMs: Long) {
        ultimoHoverStylusMs = tiempoMs
    }

    fun registrarInicioStylus(dedosActivosParaBloquear: Collection<Int>) {
        stylusActivo = true
        punterosPalmaBloqueados.addAll(dedosActivosParaBloquear)
    }

    fun registrarFinStylus(tiempoMs: Long) {
        stylusActivo = false
        ultimoFinStylusMs = tiempoMs
    }

    fun bloquearPunteroPalma(pointerId: Int) {
        punterosPalmaBloqueados.add(pointerId)
    }

    fun liberarPuntero(pointerId: Int) {
        punterosPalmaBloqueados.remove(pointerId)
    }

    fun limpiarBloqueados() {
        punterosPalmaBloqueados.clear()
    }

    fun esPunteroBloqueado(pointerId: Int): Boolean = punterosPalmaBloqueados.contains(pointerId)

    /**
     * Evalúa si un contacto táctil `TOOL_TYPE_FINGER` debe rechazarse como palma accidental.
     * Un contacto limpio con 2+ dedos tras levantar el lápiz sí se permite para pellizco/zoom.
     */
    fun debeRechazarDedoComoPalma(
        pointerId: Int,
        touchMajorPx: Float,
        tiempoMs: Long,
        cantidadDedosActivos: Int,
    ): Boolean {
        if (stylusActivo) {
            punterosPalmaBloqueados.add(pointerId)
            return true
        }
        if (punterosPalmaBloqueados.contains(pointerId)) {
            return true
        }
        if (touchMajorPx.isFinite() && touchMajorPx >= umbralAreaPalmaPx) {
            punterosPalmaBloqueados.add(pointerId)
            return true
        }
        // Si el lápiz está flotando justo encima de la pantalla, ignorar toques sueltos de palma
        if (cantidadDedosActivos <= 1 && (tiempoMs - ultimoHoverStylusMs) in 0L..VENTANA_HOVER_RECHAZO_MS) {
            return true
        }
        // Breve gracia post-lápiz solo para 1 contacto suelto (no bloquea pellizco de 2 dedos)
        if (cantidadDedosActivos <= 1 && (tiempoMs - ultimoFinStylusMs) in 0L..VENTANA_GRACIA_POST_STYLUS_MS) {
            return true
        }
        return false
    }

    companion object {
        const val UMBRAL_PALMA_TOUCH_MAJOR_DP = 36f
        const val VENTANA_HOVER_RECHAZO_MS = 250L
        const val VENTANA_GRACIA_POST_STYLUS_MS = 160L
    }
}

/**
 * Callbacks de entrada hacia el Editor (`PantallaEditor` / `EditorViewModel`) y herramientas.
 */
interface CallbacksGestorEntrada {
    /** Se dispara en `ACTION_DOWN` del lápiz para ocultar barra desplegable/popovers sin bloquear el trazo. */
    fun alTocarPapelConLapiz() {}

    /** Se dispara en `ACTION_DOWN` de un dedo válido para cerrar popovers abiertos sin bloquear el paneo. */
    fun alTocarPapelConDedo() {}

    /** Actualiza el aro circular `44×44 dp` de progreso (`130 ms → 460 ms`). */
    fun alCambiarHaloPuntaQuieta(halo: EstadoHaloPuntaQuieta) {}

    /** Invoca la barra flotante centrada sobre `(xPx, yPx)` tras descartar el punto tentativo. */
    fun alInvocarBarraFlotante(xPx: Float, yPx: Float) {}

    /** Gesto rápido `tap` con 2 dedos. */
    fun alDeshacerPorGesto() {}

    /** Gesto rápido `tap` con 3 dedos. */
    fun alRehacerPorGesto() {}

    /** Reservado para Fase 4 (reconocedor de formas tras recorrido `>= 30 dp` + quietud final). */
    fun alMantenerParaReconocerForma(xPx: Float, yPx: Float) {}

    /**
     * Hook opcional para herramientas no-trazo (ej. borrador `deleteStroke`/`standard`, lazo,
     * espacio vertical o instrumentos geométricos en `F3.5` y Fase 4).
     * Si devuelve `true`, el gestor delega la acción a la herramienta en lugar de trazar tinta húmeda.
     */
    fun interceptarEntradaLapiz(
        event: MotionEvent,
        pointerIndex: Int,
        esBorradorHardware: Boolean,
    ): Boolean = false
}

/**
 * Gestor unificado de entrada de [VistaLienzo] (`F3.3`):
 * - Rechazo de palma estricto (`TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER` para escribir/editar;
 *   `TOOL_TYPE_FINGER` exclusivamente para paneo, pellizco `0.15x`–`10x` con inercia `OverScroller`
 *   y gestos rápidos 2 dedos `Undo` / 3 dedos `Redo`; `touchDrawing` desactivado por defecto).
 * - Lectura completa de puntos históricos (`0 until event.historySize`) + `MotionEventPredictor`
 *   + `requestUnbufferedDispatch`.
 * - Máquina de estados del gesto **«Punta quieta»** (`130 ms` halo → `460 ms` barra flotante
 *   descartando el trazo tentativo sin manchar el papel).
 */
class GestorEntradaStylus(
    private val vistaLienzo: VistaLienzo,
    private val callbacks: CallbacksGestorEntrada,
    umbralPuntaQuietaMs: Long = MaquinaPuntaQuieta.UMBRAL_INVOCACION_DEFECTO_MS,
) {
    private val densidad: Float = vistaLienzo.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val predictor: MotionEventPredictor? = try {
        MotionEventPredictor.newInstance(vistaLienzo)
    } catch (_: Throwable) {
        null
    }

    val maquinaPuntaQuieta = MaquinaPuntaQuieta(
        densidad = densidad,
        umbralInvocacionMs = umbralPuntaQuietaMs,
    )
    val detectorTap = DetectorTapMultidedo(densidad = densidad)
    val filtroPalma = FiltroRechazoPalma(densidad = densidad)

    /** Toggle opcional para permitir dibujar con 1 dedo (desactivado por defecto por rechazo de palma). */
    var touchDrawing: Boolean = false

    var barraFijada: Boolean
        get() = maquinaPuntaQuieta.barraFijada
        set(value) {
            maquinaPuntaQuieta.barraFijada = value
        }

    var umbralPuntaQuietaMs: Long
        get() = maquinaPuntaQuieta.umbralInvocacionMs
        set(value) {
            maquinaPuntaQuieta.umbralInvocacionMs = value.coerceIn(250L, 1200L)
        }

    private enum class ModoActual { NINGUNO, LAPIZ_TRAZO, LAPIZ_INTERCEPTADO, PAN_DEDO, PELLIZCO_DEDOS, DEDO_OBJETO }
    private var modo = ModoActual.NINGUNO

    private var punteroLapizId = MotionEvent.INVALID_POINTER_ID
    private var lapizEsBorradorHardware = false
    private var lapizEsDedoTouchDrawing = false
    private var ultimaPresionLapiz = 0.5f

    private var punteroPanId = MotionEvent.INVALID_POINTER_ID
    private var ultimoPanX = 0f
    private var ultimoPanY = 0f
    private var panSuperoSlop = false
    private var panOrigenX = 0f
    private var panOrigenY = 0f

    private var dedoPellizcoA = MotionEvent.INVALID_POINTER_ID
    private var dedoPellizcoB = MotionEvent.INVALID_POINTER_ID
    private var distPellizcoPrevia = 0f
    private var focoPellizcoPrevX = 0f
    private var focoPellizcoPrevY = 0f
    private var distPellizcoInicial = 0f
    private var focoPellizcoInicialX = 0f
    private var focoPellizcoInicialY = 0f
    private var pellizcoSuperoSlop = false

    private var velocityTracker: VelocityTracker? = null
    private var haloVisibleActualmente = false
    private var tickProgramado = false

    private val slopPanPx: Float = 4f * densidad
    private val slopPellizcoPx: Float = 7f * densidad

    private val tickPuntaQuieta = object : Runnable {
        override fun run() {
            tickProgramado = false
            if (punteroLapizId == MotionEvent.INVALID_POINTER_ID) return
            val estadoAntes = maquinaPuntaQuieta.estado
            if (estadoAntes == EstadoPuntaQuieta.IDLE || estadoAntes == EstadoPuntaQuieta.SUMMON_TOOLBAR) {
                return
            }
            val ahora = SystemClock.uptimeMillis()
            procesarEventoPuntaQuieta(maquinaPuntaQuieta.evaluarTiempo(ahora))
            if (necesitaTickActivo()) {
                programarSiguienteTick()
            }
        }
    }

    /** Procesa eventos hover (`onGenericMotionEvent`) para activar rechazo anticipado de palma. */
    fun procesarHover(event: MotionEvent) {
        if (event.pointerCount <= 0) return
        val tool = event.getToolType(0)
        if (filtroPalma.esHerramientaLapiz(tool)) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER,
                MotionEvent.ACTION_HOVER_MOVE,
                -> filtroPalma.registrarHoverStylus(event.eventTime)
            }
        }
    }

    /** Punto de entrada principal conectado a `VistaLienzo.delegadoEntrada`. */
    fun procesarTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val actionIdx = event.actionIndex
        val actionPointerId = event.getPointerId(actionIdx)
        val actionTool = event.getToolType(actionIdx)
        val actionEsLapiz = filtroPalma.esHerramientaLapiz(actionTool)

        // 1. Prioridad absoluta al lápiz físico (incluso si llega en ACTION_POINTER_DOWN mientras la palma está apoyada)
        if (actionEsLapiz) {
            return manejarEventoLapiz(event, action, actionIdx, actionPointerId, actionTool == MotionEvent.TOOL_TYPE_ERASER, esDedoTouch = false)
        }

        // 2. Si el lápiz físico está actualmente apoyado, bloquear todo contacto de dedos/palma sin interrumpir el trazo
        if (punteroLapizId != MotionEvent.INVALID_POINTER_ID && !lapizEsDedoTouchDrawing) {
            when (action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    filtroPalma.bloquearPunteroPalma(actionPointerId)
                }
                MotionEvent.ACTION_MOVE -> {
                    val idxLapiz = event.findPointerIndex(punteroLapizId)
                    if (idxLapiz >= 0) {
                        actualizarMovimientoLapiz(event, idxLapiz)
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    filtroPalma.liberarPuntero(actionPointerId)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    // Cierre de seguridad si el sistema terminó el stream completo
                    cancelarLapiz()
                    filtroPalma.limpiarBloqueados()
                    detectorTap.reset()
                }
            }
            return true
        }

        // 3. Eventos de dedo (`TOOL_TYPE_FINGER` o `TOOL_TYPE_MOUSE`)
        return manejarEventoDedo(event, action, actionIdx, actionPointerId)
    }

    fun liberar() {
        cancelarTicks()
        ocultarHaloSiVisible()
        velocityTracker?.recycle()
        velocityTracker = null
        maquinaPuntaQuieta.reset()
        detectorTap.reset()
        filtroPalma.limpiarBloqueados()
    }

    // --- Flujo de Lápiz (Stylus / Eraser / opcional touchDrawing) ---

    private fun manejarEventoLapiz(
        event: MotionEvent,
        action: Int,
        actionIdx: Int,
        pointerId: Int,
        esBorradorHw: Boolean,
        esDedoTouch: Boolean,
    ): Boolean {
        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (punteroLapizId != MotionEvent.INVALID_POINTER_ID) {
                    return true
                }
                vistaLienzo.parent?.requestDisallowInterceptTouchEvent(true)
                vistaLienzo.requestUnbufferedDispatch(event)

                // Si había paneo/pellizco por palma previa, cancelarlo y bloquear esos punteros como palma
                if (!esDedoTouch) {
                    val dedosPrevios = ArrayList<Int>()
                    for (i in 0 until event.pointerCount) {
                        val pid = event.getPointerId(i)
                        if (pid != pointerId && !filtroPalma.esHerramientaLapiz(event.getToolType(i))) {
                            dedosPrevios.add(pid)
                        }
                    }
                    filtroPalma.registrarInicioStylus(dedosPrevios)
                    limpiarEstadoDedos()
                    detectorTap.reset()
                }

                // Ocultar barra flotante / popovers inmediatamente SIN bloquear el inicio del trazo (spec §2.4 B.1)
                callbacks.alTocarPapelConLapiz()

                punteroLapizId = pointerId
                lapizEsBorradorHardware = esBorradorHw
                lapizEsDedoTouchDrawing = esDedoTouch

                // Permitir que herramientas futuras (borrador, lazo, reglas) intercepten
                if (callbacks.interceptarEntradaLapiz(event, actionIdx, esBorradorHw)) {
                    modo = ModoActual.LAPIZ_INTERCEPTADO
                    return true
                }

                predictor?.record(event)
                val x = event.getX(actionIdx)
                val y = event.getY(actionIdx)
                val presion = event.getPressure(actionIdx)
                if (presion > 0.01f) ultimaPresionLapiz = presion

                if (vistaLienzo.iniciarTrazoHumedo(x, y, presion)) {
                    modo = ModoActual.LAPIZ_TRAZO
                    maquinaPuntaQuieta.iniciar(x, y, SystemClock.uptimeMillis())
                    if (necesitaTickActivo()) {
                        programarSiguienteTick()
                    }
                } else {
                    punteroLapizId = MotionEvent.INVALID_POINTER_ID
                    modo = ModoActual.NINGUNO
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(punteroLapizId)
                if (idx >= 0) {
                    actualizarMovimientoLapiz(event, idx)
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if (pointerId == punteroLapizId) {
                    finalizarLapiz(event, actionIdx)
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelarLapiz()
                return true
            }
        }
        return true
    }

    private fun actualizarMovimientoLapiz(event: MotionEvent, pointerIdx: Int) {
        if (modo == ModoActual.LAPIZ_INTERCEPTADO) {
            callbacks.interceptarEntradaLapiz(event, pointerIdx, lapizEsBorradorHardware)
            return
        }
        if (modo != ModoActual.LAPIZ_TRAZO) return
        if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return

        predictor?.record(event)
        val ahora = SystemClock.uptimeMillis()

        // Consumir TODOS los puntos históricos del lote de 120–240 Hz
        for (h in 0 until event.historySize) {
            val hx = event.getHistoricalX(pointerIdx, h)
            val hy = event.getHistoricalY(pointerIdx, h)
            val hp = event.getHistoricalPressure(pointerIdx, h)
            vistaLienzo.agregarPuntoTrazoHumedo(hx, hy, hp)
            procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(hx, hy, ahora))
            if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
        }

        val x = event.getX(pointerIdx)
        val y = event.getY(pointerIdx)
        val p = event.getPressure(pointerIdx)
        if (p > 0.01f) ultimaPresionLapiz = p
        vistaLienzo.agregarPuntoTrazoHumedo(x, y, p)
        procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(x, y, ahora))
        if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return

        val pred = try {
            predictor?.predict()
        } catch (_: Throwable) {
            null
        }
        vistaLienzo.confirmarLotePuntosHumedo(pred)
        pred?.recycle()

        if (necesitaTickActivo() && !tickProgramado) {
            programarSiguienteTick()
        }
    }

    private fun finalizarLapiz(event: MotionEvent, pointerIdx: Int) {
        val eraInterceptado = modo == ModoActual.LAPIZ_INTERCEPTADO
        val eraDedo = lapizEsDedoTouchDrawing
        val eraBorradorHw = lapizEsBorradorHardware

        cancelarTicks()
        ocultarHaloSiVisible()

        if (eraInterceptado) {
            callbacks.interceptarEntradaLapiz(event, pointerIdx, eraBorradorHw)
        } else if (modo == ModoActual.LAPIZ_TRAZO) {
            val accion = maquinaPuntaQuieta.finalizar()
            when (accion) {
                AccionAlSoltarLapiz.CONSERVAR_TRAZO -> {
                    val pUp = event.getPressure(pointerIdx)
                    val pEfectiva = if (pUp > 0.01f) pUp else ultimaPresionLapiz
                    vistaLienzo.agregarPuntoTrazoHumedo(
                        event.getX(pointerIdx),
                        event.getY(pointerIdx),
                        pEfectiva,
                    )
                    vistaLienzo.finalizarTrazoHumedo()
                }
                AccionAlSoltarLapiz.DESCARTAR_TRAZO -> vistaLienzo.cancelarTrazoHumedo()
                AccionAlSoltarLapiz.IGNORAR -> Unit
            }
        } else {
            maquinaPuntaQuieta.reset()
        }

        punteroLapizId = MotionEvent.INVALID_POINTER_ID
        lapizEsBorradorHardware = false
        lapizEsDedoTouchDrawing = false
        modo = ModoActual.NINGUNO
        if (!eraDedo) {
            filtroPalma.registrarFinStylus(event.eventTime)
        }
    }

    private fun cancelarLapiz() {
        val eraDedo = lapizEsDedoTouchDrawing
        cancelarTicks()
        ocultarHaloSiVisible()
        if (modo == ModoActual.LAPIZ_TRAZO) {
            vistaLienzo.cancelarTrazoHumedo()
        }
        maquinaPuntaQuieta.cancelar()
        punteroLapizId = MotionEvent.INVALID_POINTER_ID
        lapizEsBorradorHardware = false
        lapizEsDedoTouchDrawing = false
        modo = ModoActual.NINGUNO
        if (!eraDedo) {
            filtroPalma.registrarFinStylus(SystemClock.uptimeMillis())
        }
    }

    // --- Flujo de Dedos (Rechazo de Palma + Paneo + Pellizco 0.15x–10x + Tap 2/3 dedos) ---

    private fun manejarEventoDedo(
        event: MotionEvent,
        action: Int,
        actionIdx: Int,
        actionPointerId: Int,
    ): Boolean {
        val dedosValidos = recolectarIndicesDedosValidos(event)

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                vistaLienzo.parent?.requestDisallowInterceptTouchEvent(true)
                val touchMajor = event.getTouchMajor(actionIdx)
                if (filtroPalma.debeRechazarDedoComoPalma(actionPointerId, touchMajor, event.eventTime, 1)) {
                    return true
                }

                val x = event.getX(actionIdx)
                val y = event.getY(actionIdx)
                callbacks.alTocarPapelConDedo()

                // Si hay una imagen seleccionada y el dedo toca su cuerpo o sus esquinas, mover/redimensionar directo
                if (vistaLienzo.tieneImagenSeleccionada() && vistaLienzo.iniciarInteraccionImagen(x, y)) {
                    modo = ModoActual.DEDO_OBJETO
                    punteroPanId = actionPointerId
                    detectorTap.reset()
                    return true
                }

                detectorTap.onDedoAbajo(actionPointerId, x, y, totalDedos = 1, tiempoMs = event.eventTime)

                if (touchDrawing) {
                    return manejarEventoLapiz(event, action, actionIdx, actionPointerId, esBorradorHw = false, esDedoTouch = true)
                }

                iniciarPanConDedo(event, actionPointerId, x, y)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val touchMajor = event.getTouchMajor(actionIdx)
                val dedosContandoNuevo = dedosValidos.size
                if (filtroPalma.debeRechazarDedoComoPalma(actionPointerId, touchMajor, event.eventTime, dedosContandoNuevo)) {
                    return true
                }

                if (modo == ModoActual.DEDO_OBJETO) {
                    vistaLienzo.cancelarInteraccionImagen()
                    limpiarEstadoDedos()
                }

                val x = event.getX(actionIdx)
                val y = event.getY(actionIdx)
                detectorTap.onDedoAbajo(actionPointerId, x, y, totalDedos = dedosContandoNuevo, tiempoMs = event.eventTime)

                // Si estaba dibujando con 1 dedo (`touchDrawing`), un 2.º dedo cancela el trazo y pasa a pellizco/tap
                if (lapizEsDedoTouchDrawing && modo == ModoActual.LAPIZ_TRAZO) {
                    cancelarLapiz()
                }

                if (dedosValidos.size >= 2) {
                    iniciarPellizcoConDosDedos(event, dedosValidos[0], dedosValidos[1])
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (lapizEsDedoTouchDrawing && modo == ModoActual.LAPIZ_TRAZO) {
                    val idx = event.findPointerIndex(punteroLapizId)
                    if (idx >= 0) {
                        detectorTap.onDedoMovido(punteroLapizId, event.getX(idx), event.getY(idx))
                        actualizarMovimientoLapiz(event, idx)
                    }
                    return true
                }

                // Actualizar detector de tap multidedo para todos los dedos válidos
                for (idx in dedosValidos) {
                    val pid = event.getPointerId(idx)
                    detectorTap.onDedoMovido(pid, event.getX(idx), event.getY(idx))
                }

                when (modo) {
                    ModoActual.PELLIZCO_DEDOS -> {
                        val idxA = event.findPointerIndex(dedoPellizcoA)
                        val idxB = event.findPointerIndex(dedoPellizcoB)
                        if (idxA >= 0 && idxB >= 0) {
                            val dist = hypot(event.getX(idxB) - event.getX(idxA), event.getY(idxB) - event.getY(idxA))
                            val focoX = (event.getX(idxA) + event.getX(idxB)) * 0.5f
                            val focoY = (event.getY(idxA) + event.getY(idxB)) * 0.5f

                            if (!pellizcoSuperoSlop) {
                                val deltaDist = abs(dist - distPellizcoInicial)
                                val deltaFoco = hypot(focoX - focoPellizcoInicialX, focoY - focoPellizcoInicialY)
                                if (deltaDist >= slopPellizcoPx || deltaFoco >= slopPellizcoPx) {
                                    pellizcoSuperoSlop = true
                                    detectorTap.invalidar()
                                    distPellizcoPrevia = dist
                                    focoPellizcoPrevX = focoX
                                    focoPellizcoPrevY = focoY
                                }
                                return true
                            }

                            val dx = focoX - focoPellizcoPrevX
                            val dy = focoY - focoPellizcoPrevY
                            if (abs(dx) > 0.1f || abs(dy) > 0.1f) {
                                vistaLienzo.desplazar(dx, dy)
                            }
                            if (distPellizcoPrevia > 10f && dist > 10f) {
                                val factor = (dist / distPellizcoPrevia).coerceIn(0.5f, 2.0f)
                                if (abs(factor - 1f) > 0.001f) {
                                    vistaLienzo.aplicarZoom(factor, focoX, focoY)
                                }
                            }
                            distPellizcoPrevia = dist
                            focoPellizcoPrevX = focoX
                            focoPellizcoPrevY = focoY
                        }
                        return true
                    }

                    ModoActual.DEDO_OBJETO -> {
                        val idx = event.findPointerIndex(punteroPanId)
                        if (idx >= 0) {
                            vistaLienzo.moverInteraccionImagen(event.getX(idx), event.getY(idx))
                        }
                        return true
                    }

                    ModoActual.PAN_DEDO -> {
                        val idx = event.findPointerIndex(punteroPanId)
                        if (idx >= 0) {
                            velocityTracker?.addMovement(event)
                            val x = event.getX(idx)
                            val y = event.getY(idx)
                            if (!panSuperoSlop) {
                                if (hypot(x - panOrigenX, y - panOrigenY) >= slopPanPx) {
                                    panSuperoSlop = true
                                    detectorTap.invalidar()
                                    ultimoPanX = x
                                    ultimoPanY = y
                                }
                            } else {
                                vistaLienzo.desplazar(x - ultimoPanX, y - ultimoPanY)
                                ultimoPanX = x
                                ultimoPanY = y
                            }
                        }
                        return true
                    }

                    else -> return true
                }
            }

            MotionEvent.ACTION_POINTER_UP -> {
                filtroPalma.liberarPuntero(actionPointerId)
                if (lapizEsDedoTouchDrawing && actionPointerId == punteroLapizId) {
                    finalizarLapiz(event, actionIdx)
                    return true
                }
                if (modo == ModoActual.PELLIZCO_DEDOS && (actionPointerId == dedoPellizcoA || actionPointerId == dedoPellizcoB)) {
                    val restantes = dedosValidos.filter { event.getPointerId(it) != actionPointerId }
                    if (restantes.size >= 2) {
                        iniciarPellizcoConDosDedos(event, restantes[0], restantes[1])
                    } else if (restantes.size == 1 && pellizcoSuperoSlop) {
                        val rIdx = restantes[0]
                        iniciarPanConDedo(event, event.getPointerId(rIdx), event.getX(rIdx), event.getY(rIdx))
                        panSuperoSlop = true
                    } else {
                        limpiarEstadoDedos()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                filtroPalma.liberarPuntero(actionPointerId)
                filtroPalma.limpiarBloqueados()

                if (lapizEsDedoTouchDrawing && actionPointerId == punteroLapizId) {
                    finalizarLapiz(event, actionIdx)
                    detectorTap.reset()
                    return true
                }

                if (modo == ModoActual.DEDO_OBJETO) {
                    vistaLienzo.finalizarInteraccionImagen()
                    limpiarEstadoDedos()
                    detectorTap.reset()
                    return true
                }

                val gestoTap = detectorTap.onTodosDedosArriba(event.eventTime)
                when (gestoTap) {
                    GestoTapMultidedo.UNDO_DOS_DEDOS -> {
                        limpiarEstadoDedos()
                        vistaLienzo.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        callbacks.alDeshacerPorGesto()
                        return true
                    }
                    GestoTapMultidedo.REDO_TRES_DEDOS -> {
                        limpiarEstadoDedos()
                        vistaLienzo.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        callbacks.alRehacerPorGesto()
                        return true
                    }
                    GestoTapMultidedo.NINGUNO -> Unit
                }

                if (modo == ModoActual.PAN_DEDO && panSuperoSlop) {
                    velocityTracker?.let { vt ->
                        vt.addMovement(event)
                        vt.computeCurrentVelocity(1000)
                        val vx = vt.xVelocity
                        val vy = vt.yVelocity
                        if (hypot(vx, vy) > 160f) {
                            vistaLienzo.aplicarFling(vx, vy)
                        }
                    }
                }
                limpiarEstadoDedos()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (modo == ModoActual.DEDO_OBJETO) {
                    vistaLienzo.cancelarInteraccionImagen()
                }
                if (lapizEsDedoTouchDrawing) {
                    cancelarLapiz()
                }
                filtroPalma.limpiarBloqueados()
                detectorTap.reset()
                limpiarEstadoDedos()
                return true
            }
        }
        return true
    }

    private fun recolectarIndicesDedosValidos(event: MotionEvent): List<Int> {
        val lista = ArrayList<Int>(event.pointerCount)
        for (i in 0 until event.pointerCount) {
            val pid = event.getPointerId(i)
            val tool = event.getToolType(i)
            if (!filtroPalma.esHerramientaLapiz(tool) && !filtroPalma.esPunteroBloqueado(pid)) {
                lista.add(i)
            }
        }
        return lista
    }

    private fun iniciarPanConDedo(event: MotionEvent, pointerId: Int, x: Float, y: Float) {
        modo = ModoActual.PAN_DEDO
        punteroPanId = pointerId
        panOrigenX = x
        panOrigenY = y
        ultimoPanX = x
        ultimoPanY = y
        panSuperoSlop = false
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
    }

    private fun iniciarPellizcoConDosDedos(event: MotionEvent, idxA: Int, idxB: Int) {
        modo = ModoActual.PELLIZCO_DEDOS
        punteroPanId = MotionEvent.INVALID_POINTER_ID
        velocityTracker?.recycle()
        velocityTracker = null

        dedoPellizcoA = event.getPointerId(idxA)
        dedoPellizcoB = event.getPointerId(idxB)
        val dist = hypot(event.getX(idxB) - event.getX(idxA), event.getY(idxB) - event.getY(idxA))
        val fx = (event.getX(idxA) + event.getX(idxB)) * 0.5f
        val fy = (event.getY(idxA) + event.getY(idxB)) * 0.5f
        distPellizcoInicial = dist
        distPellizcoPrevia = dist
        focoPellizcoInicialX = fx
        focoPellizcoInicialY = fy
        focoPellizcoPrevX = fx
        focoPellizcoPrevY = fy
        pellizcoSuperoSlop = false
    }

    private fun limpiarEstadoDedos() {
        if (modo == ModoActual.PAN_DEDO || modo == ModoActual.PELLIZCO_DEDOS) {
            modo = ModoActual.NINGUNO
        }
        punteroPanId = MotionEvent.INVALID_POINTER_ID
        dedoPellizcoA = MotionEvent.INVALID_POINTER_ID
        dedoPellizcoB = MotionEvent.INVALID_POINTER_ID
        panSuperoSlop = false
        pellizcoSuperoSlop = false
        velocityTracker?.recycle()
        velocityTracker = null
    }

    // --- Despacho de eventos de la máquina «Punta quieta» ---

    private fun procesarEventoPuntaQuieta(evento: EventoPuntaQuieta) {
        when (evento) {
            EventoPuntaQuieta.Ninguno -> Unit

            is EventoPuntaQuieta.MostrarHalo -> {
                haloVisibleActualmente = true
                callbacks.alCambiarHaloPuntaQuieta(
                    EstadoHaloPuntaQuieta(
                        visible = true,
                        xPx = evento.xPx,
                        yPx = evento.yPx,
                        progreso = evento.progreso,
                    )
                )
            }

            EventoPuntaQuieta.OcultarHalo -> {
                ocultarHaloSiVisible()
            }

            is EventoPuntaQuieta.InvocarBarra -> {
                cancelarTicks()
                ocultarHaloSiVisible()
                // Descartar inmediatamente el trazo tentativo del front-buffer (cero mancha en la hoja)
                vistaLienzo.cancelarTrazoHumedo()
                vistaLienzo.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                callbacks.alInvocarBarraFlotante(evento.xPx, evento.yPx)
            }

            is EventoPuntaQuieta.MantenerParaForma -> {
                vistaLienzo.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                callbacks.alMantenerParaReconocerForma(evento.xPx, evento.yPx)
            }
        }
    }

    private fun ocultarHaloSiVisible() {
        if (haloVisibleActualmente) {
            haloVisibleActualmente = false
            callbacks.alCambiarHaloPuntaQuieta(EstadoHaloPuntaQuieta.OCULTO)
        }
    }

    private fun necesitaTickActivo(): Boolean = when (maquinaPuntaQuieta.estado) {
        EstadoPuntaQuieta.TENTATIVE_STROKE,
        EstadoPuntaQuieta.HOLD_HALO,
        EstadoPuntaQuieta.DRAWING_STROKE,
        -> punteroLapizId != MotionEvent.INVALID_POINTER_ID
        else -> false
    }

    private fun programarSiguienteTick() {
        if (tickProgramado) return
        tickProgramado = true
        when (maquinaPuntaQuieta.estado) {
            EstadoPuntaQuieta.HOLD_HALO -> {
                // Sincronizado a 120 Hz con VSYNC para animar el aro de 0° a 360° con suavidad total
                vistaLienzo.postOnAnimation(tickPuntaQuieta)
            }
            EstadoPuntaQuieta.TENTATIVE_STROKE -> {
                val restante = (MaquinaPuntaQuieta.DELAY_HALO_MS - (SystemClock.uptimeMillis() - maquinaPuntaQuieta.inicioMs))
                    .coerceIn(8L, MaquinaPuntaQuieta.DELAY_HALO_MS)
                handler.postDelayed(tickPuntaQuieta, restante)
            }
            EstadoPuntaQuieta.DRAWING_STROKE -> {
                handler.postDelayed(tickPuntaQuieta, 80L)
            }
            else -> {
                tickProgramado = false
            }
        }
    }

    private fun cancelarTicks() {
        tickProgramado = false
        handler.removeCallbacks(tickPuntaQuieta)
        vistaLienzo.removeCallbacks(tickPuntaQuieta)
    }
}
