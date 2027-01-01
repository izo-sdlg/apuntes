package com.conexion.apuntes.motor

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import androidx.input.motionprediction.MotionEventPredictor
import com.conexion.apuntes.ui.editor.ZonaManijaSeleccion
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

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

    /** Se dispara al pulsar el botón lateral de cualquier lápiz activo vía `MotionEvent` (S Pen, USI, Lenovo, etc.). */
    fun alPulsarBotonLapiz() {}

    /** Informa el nombre del dispositivo stylus físico detectado para seleccionar la curva de presión óptima. */
    fun alDetectarDispositivoLapiz(nombreDispositivo: String) {}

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

    /** Indica si el lápiz está arrastrando activamente una selección/imagen/instrumento (evita cancelar por Punta quieta, `F5.A3`). */
    fun estaEnArrastreActivo(): Boolean = false

    /** Toque rápido de 1 dedo sobre un marcador de audio en la hoja (`F5.A4`). */
    fun alTocarConUnDedo(xPx: Float, yPx: Float): Boolean = false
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

    private enum class ModoActual {
        NINGUNO,
        LAPIZ_TRAZO,
        LAPIZ_INTERCEPTADO,
        PAN_DEDO,
        PELLIZCO_DEDOS,
        DEDO_OBJETO,
        DEDO_SELECCION,
        DEDO_INSTRUMENTO,
        DOS_DEDOS_INSTRUMENTO,
    }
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

    private var instDedoA = MotionEvent.INVALID_POINTER_ID
    private var instDedoB = MotionEvent.INVALID_POINTER_ID
    private var instMtDistInicial = 0f
    private var instMtFocoInicialX = 0f
    private var instMtFocoInicialY = 0f
    private var instMtAnguloInicialRad = 0.0
    private var instMtSuperoSlop = false

    private var velocityTracker: VelocityTracker? = null
    private var haloVisibleActualmente = false
    private var tickProgramado = false
    private var ultimoNombreDispositivoLapiz: String = ""
    private val debounceBotonMotion = FiltroDebounceBotonLapiz()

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

    /** Procesa eventos hover (`onGenericMotionEvent`) para rechazo anticipado de palma y botón lateral estándar. */
    fun procesarHover(event: MotionEvent) {
        if (event.pointerCount <= 0) return
        val tool = event.getToolType(0)
        if (filtroPalma.esHerramientaLapiz(tool)) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER,
                MotionEvent.ACTION_HOVER_MOVE,
                -> filtroPalma.registrarHoverStylus(event.eventTime)
            }
            val actionBtn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) event.actionButton else 0
            if (
                PerfilHonorChoicePencil.esMotionBotonPrimarioLapiz(
                    actionMasked = event.actionMasked,
                    actionButton = actionBtn,
                    buttonState = event.buttonState,
                ) && debounceBotonMotion.aceptar(SystemClock.uptimeMillis())
            ) {
                vistaLienzo.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                callbacks.alPulsarBotonLapiz()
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
                    val nombreDev = event.device?.name.orEmpty()
                    if (nombreDev.isNotBlank() && nombreDev != ultimoNombreDispositivoLapiz) {
                        ultimoNombreDispositivoLapiz = nombreDev
                        callbacks.alDetectarDispositivoLapiz(nombreDev)
                    }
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

                // Permitir que herramientas futuras (borrador, lazo, formas, reglas) intercepten
                if (callbacks.interceptarEntradaLapiz(event, actionIdx, esBorradorHw)) {
                    modo = ModoActual.LAPIZ_INTERCEPTADO
                    // Permitir invocar la barra flotante con «Punta quieta» en modos interceptados
                    // (p. ej. NINGUNA / TEXTO / BORRADOR), excepto si estamos arrastrando una selección,
                    // imagen o instrumento (`F5.A3`).
                    if (!callbacks.estaEnArrastreActivo()) {
                        val x = event.getX(actionIdx)
                        val y = event.getY(actionIdx)
                        maquinaPuntaQuieta.iniciar(x, y, SystemClock.uptimeMillis())
                        if (necesitaTickActivo()) {
                            programarSiguienteTick()
                        }
                    } else {
                        maquinaPuntaQuieta.reset()
                    }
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
            if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
            val ahora = SystemClock.uptimeMillis()
            val x = event.getX(pointerIdx)
            val y = event.getY(pointerIdx)
            procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(x, y, ahora))
            if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
            callbacks.interceptarEntradaLapiz(event, pointerIdx, lapizEsBorradorHardware)
            if (necesitaTickActivo() && !tickProgramado) {
                programarSiguienteTick()
            }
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
            val eraInvocacionBarra = maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR
            maquinaPuntaQuieta.finalizar()
            if (eraInvocacionBarra) {
                // F5.A8: blindar limpieza del círculo del borrador al soltar tras «Punta quieta»
                vistaLienzo.cancelarBorrado()
            } else {
                callbacks.interceptarEntradaLapiz(event, pointerIdx, eraBorradorHw)
            }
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
        // F5.A8: garantizar que nunca quede el círculo blanco del borrador atascado al cancelar el lápiz
        vistaLienzo.cancelarBorrado()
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

                // 1. Instrumento geométrico activo (`F4.1`): 1 dedo sobre manijas/cuerpo manipula directo
                if (vistaLienzo.tieneInstrumentoActivo() && vistaLienzo.iniciarInteraccionInstrumento(x, y)) {
                    if (vistaLienzo.motorInstrumentos.estaManipulando) {
                        modo = ModoActual.DEDO_INSTRUMENTO
                        punteroPanId = actionPointerId
                        panOrigenX = x
                        panOrigenY = y
                        panSuperoSlop = false
                        detectorTap.onDedoAbajo(actionPointerId, x, y, totalDedos = 1, tiempoMs = event.eventTime)
                    } else {
                        // Se tocó el botón × integrado del instrumento: ya quedó cerrado
                        modo = ModoActual.NINGUNO
                        detectorTap.reset()
                    }
                    return true
                }

                // 2. Si hay una selección avanzada activa y el dedo toca sus manijas/cuerpo, manipular directo (`F4.3`)
                if (vistaLienzo.tieneSeleccionActiva()) {
                    val zonaSel = vistaLienzo.hitTestSeleccionActiva(x, y)
                    if (zonaSel != ZonaManijaSeleccion.NINGUNA && vistaLienzo.iniciarArrastreSeleccion(x, y, zonaSel)) {
                        modo = ModoActual.DEDO_SELECCION
                        punteroPanId = actionPointerId
                        detectorTap.reset()
                        return true
                    }
                }

                // 3. Si hay una imagen seleccionada y el dedo toca su cuerpo o sus esquinas, mover/redimensionar directo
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
                    if (modo == ModoActual.DOS_DEDOS_INSTRUMENTO) {
                        return true
                    }
                    val idxA = dedosValidos[0]
                    val idxB = dedosValidos[1]
                    val xA = event.getX(idxA)
                    val yA = event.getY(idxA)
                    val xB = event.getX(idxB)
                    val yB = event.getY(idxB)
                    val sobreInstrumento = vistaLienzo.tieneInstrumentoActivo() && (
                        modo == ModoActual.DEDO_INSTRUMENTO ||
                            vistaLienzo.dosDedosSobreInstrumento(xA, yA, xB, yB)
                        )
                    if (sobreInstrumento) {
                        if (modo == ModoActual.DEDO_INSTRUMENTO) {
                            vistaLienzo.finalizarInteraccionInstrumento()
                        }
                        iniciarMultitouchInstrumentoConDosDedos(event, idxA, idxB)
                    } else {
                        iniciarPellizcoConDosDedos(event, idxA, idxB)
                    }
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

                    ModoActual.DEDO_INSTRUMENTO -> {
                        val idx = event.findPointerIndex(punteroPanId)
                        if (idx >= 0) {
                            val x = event.getX(idx)
                            val y = event.getY(idx)
                            if (!panSuperoSlop && hypot(x - panOrigenX, y - panOrigenY) >= slopPanPx) {
                                panSuperoSlop = true
                                detectorTap.invalidar()
                            }
                            vistaLienzo.moverInteraccionInstrumento(x, y)
                        }
                        return true
                    }

                    ModoActual.DOS_DEDOS_INSTRUMENTO -> {
                        val idxA = event.findPointerIndex(instDedoA)
                        val idxB = event.findPointerIndex(instDedoB)
                        if (idxA >= 0 && idxB >= 0) {
                            val xA = event.getX(idxA)
                            val yA = event.getY(idxA)
                            val xB = event.getX(idxB)
                            val yB = event.getY(idxB)
                            val dist = hypot(xB - xA, yB - yA)
                            val focoX = (xA + xB) * 0.5f
                            val focoY = (yA + yB) * 0.5f
                            val angRad = atan2((yB - yA).toDouble(), (xB - xA).toDouble())

                            if (!instMtSuperoSlop) {
                                var dAngDeg = Math.toDegrees(angRad - instMtAnguloInicialRad).toFloat() % 360f
                                if (dAngDeg > 180f) dAngDeg -= 360f
                                if (dAngDeg < -180f) dAngDeg += 360f
                                val deltaDist = abs(dist - instMtDistInicial)
                                val deltaFoco = hypot(focoX - instMtFocoInicialX, focoY - instMtFocoInicialY)
                                if (deltaDist >= slopPellizcoPx || deltaFoco >= slopPellizcoPx || abs(dAngDeg) >= 2.5f) {
                                    instMtSuperoSlop = true
                                    detectorTap.invalidar()
                                } else {
                                    return true
                                }
                            }
                            vistaLienzo.moverMultitouchInstrumento(xA, yA, xB, yB)
                        }
                        return true
                    }

                    ModoActual.DEDO_SELECCION -> {
                        val idx = event.findPointerIndex(punteroPanId)
                        if (idx >= 0) {
                            vistaLienzo.moverArrastreSeleccion(event.getX(idx), event.getY(idx))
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
                if (modo == ModoActual.DOS_DEDOS_INSTRUMENTO && (actionPointerId == instDedoA || actionPointerId == instDedoB)) {
                    vistaLienzo.finalizarMultitouchInstrumento()
                    limpiarEstadoDedos()
                    return true
                }
                if (modo == ModoActual.DEDO_INSTRUMENTO && actionPointerId == punteroPanId) {
                    vistaLienzo.finalizarInteraccionInstrumento()
                    limpiarEstadoDedos()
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

                if (modo == ModoActual.DEDO_INSTRUMENTO) {
                    vistaLienzo.finalizarInteraccionInstrumento()
                } else if (modo == ModoActual.DOS_DEDOS_INSTRUMENTO) {
                    vistaLienzo.finalizarMultitouchInstrumento()
                } else if (modo == ModoActual.DEDO_SELECCION) {
                    vistaLienzo.finalizarArrastreSeleccion()
                    limpiarEstadoDedos()
                    detectorTap.reset()
                    return true
                } else if (modo == ModoActual.DEDO_OBJETO) {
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
                } else if (modo == ModoActual.PAN_DEDO && !panSuperoSlop) {
                    callbacks.alTocarConUnDedo(event.getX(actionIdx), event.getY(actionIdx))
                }
                limpiarEstadoDedos()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (modo == ModoActual.DEDO_OBJETO) {
                    vistaLienzo.cancelarInteraccionImagen()
                } else if (modo == ModoActual.DEDO_SELECCION) {
                    vistaLienzo.finalizarArrastreSeleccion()
                } else if (modo == ModoActual.DEDO_INSTRUMENTO) {
                    vistaLienzo.finalizarInteraccionInstrumento()
                } else if (modo == ModoActual.DOS_DEDOS_INSTRUMENTO) {
                    vistaLienzo.finalizarMultitouchInstrumento()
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

    private fun iniciarMultitouchInstrumentoConDosDedos(event: MotionEvent, idxA: Int, idxB: Int) {
        modo = ModoActual.DOS_DEDOS_INSTRUMENTO
        punteroPanId = MotionEvent.INVALID_POINTER_ID
        velocityTracker?.recycle()
        velocityTracker = null

        instDedoA = event.getPointerId(idxA)
        instDedoB = event.getPointerId(idxB)
        val xA = event.getX(idxA)
        val yA = event.getY(idxA)
        val xB = event.getX(idxB)
        val yB = event.getY(idxB)
        instMtDistInicial = hypot(xB - xA, yB - yA)
        instMtFocoInicialX = (xA + xB) * 0.5f
        instMtFocoInicialY = (yA + yB) * 0.5f
        instMtAnguloInicialRad = atan2((yB - yA).toDouble(), (xB - xA).toDouble())
        instMtSuperoSlop = false
        vistaLienzo.iniciarMultitouchInstrumento(xA, yA, xB, yB)
    }

    private fun limpiarEstadoDedos() {
        if (modo == ModoActual.DEDO_INSTRUMENTO) {
            vistaLienzo.finalizarInteraccionInstrumento()
        } else if (modo == ModoActual.DOS_DEDOS_INSTRUMENTO) {
            vistaLienzo.finalizarMultitouchInstrumento()
        }
        if (
            modo == ModoActual.PAN_DEDO ||
            modo == ModoActual.PELLIZCO_DEDOS ||
            modo == ModoActual.DEDO_SELECCION ||
            modo == ModoActual.DEDO_INSTRUMENTO ||
            modo == ModoActual.DOS_DEDOS_INSTRUMENTO
        ) {
            modo = ModoActual.NINGUNO
        }
        punteroPanId = MotionEvent.INVALID_POINTER_ID
        dedoPellizcoA = MotionEvent.INVALID_POINTER_ID
        dedoPellizcoB = MotionEvent.INVALID_POINTER_ID
        instDedoA = MotionEvent.INVALID_POINTER_ID
        instDedoB = MotionEvent.INVALID_POINTER_ID
        panSuperoSlop = false
        pellizcoSuperoSlop = false
        instMtSuperoSlop = false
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
                // F5.A8: garantizar que ningún cursor de borrador sobreviva tras invocar la barra
                vistaLienzo.cancelarBorrado()
            }

            is EventoPuntaQuieta.MantenerParaForma -> {
                if (vistaLienzo.motorInstrumentos.modoTrazoGuiado == ModoImanTrazo.NINGUNO) {
                    vistaLienzo.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    callbacks.alMantenerParaReconocerForma(evento.xPx, evento.yPx)
                }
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
