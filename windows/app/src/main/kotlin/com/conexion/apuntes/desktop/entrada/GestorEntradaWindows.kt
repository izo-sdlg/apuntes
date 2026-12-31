package com.conexion.apuntes.desktop.entrada

import com.conexion.apuntes.motor.AccionAlSoltarLapiz
import com.conexion.apuntes.motor.DetectorTapMultidedo
import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import com.conexion.apuntes.motor.EstadoPuntaQuieta
import com.conexion.apuntes.motor.EventoPuntaQuieta
import com.conexion.apuntes.motor.FiltroRechazoPalma
import com.conexion.apuntes.motor.GestoTapMultidedo
import com.conexion.apuntes.motor.MaquinaPuntaQuieta
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow

/** Acción configurable para cada botón lateral del lápiz Windows Ink. */
enum class AccionBotonLapiz(val etiqueta: String) {
    BORRADOR_RAPIDO("Borrador rápido (mantener)"),
    INVOCAR_BARRA("Invocar barra flotante"),
    DESHACER("Deshacer"),
    NINGUNA("Desactivado"),
}

/** Configuración de los botones laterales del lápiz (estándar Windows Ink por defecto). */
data class ConfigBotonesLapiz(
    val botonBarril: AccionBotonLapiz = AccionBotonLapiz.BORRADOR_RAPIDO,
    val botonSecundario: AccionBotonLapiz = AccionBotonLapiz.INVOCAR_BARRA,
    val borradorInvertido: AccionBotonLapiz = AccionBotonLapiz.BORRADOR_RAPIDO,
)

/** Callbacks hacia el Editor (`EditorDesktopViewModel` + `LienzoDesktop`). */
interface CallbacksEntradaWindows {
    /** Comprueba si `(xPx, yPx)` cae sobre una cápsula/popover UI para no iniciar trazo debajo. */
    fun estaSobreUiFlotante(xPx: Float, yPx: Float): Boolean = false

    fun alTocarPapelConLapiz() {}
    fun alTocarPapelConDedo() {}

    /** Inicia trazo o borrado en coordenadas físicas `(xPx, yPx)` de la ventana. */
    fun alIniciarTrazo(xPx: Float, yPx: Float, presion: Float, borradorRapido: Boolean): Boolean = false
    fun alMoverTrazo(xPx: Float, yPx: Float, presion: Float) {}
    fun alFinalizarTrazo() {}
    fun alCancelarTrazo() {}

    /** Hover del lápiz / ratón para mostrar el cursor de precisión (punto 3dp o anillo real). */
    fun alActualizarHover(visible: Boolean, xPx: Float, yPx: Float, borradorRapido: Boolean) {}

    /** Paneo y pellizco/zoom continuo de la cámara. */
    fun alPanear(dxPx: Float, dyPx: Float) {}
    fun alZoomEnFoco(factor: Float, focoXPx: Float, focoYPx: Float) {}

    /** Gesto «Punta quieta» (`130ms` halo -> `460ms` barra flotante). */
    fun alCambiarHaloPuntaQuieta(halo: EstadoHaloPuntaQuieta) {}
    fun alInvocarBarraFlotante(xPx: Float, yPx: Float) {}

    /** Gestos rápidos multidedo / botón lateral. */
    fun alDeshacer() {}
    fun alRehacer() {}

    /** Manipulación directa de instrumentos geométricos (Regla, Escuadra, Compás) con lápiz, dedo o mouse. */
    fun alIniciarInteraccionInstrumento(xPx: Float, yPx: Float): Boolean = false
    fun alMoverInteraccionInstrumento(xPx: Float, yPx: Float) {}
    fun alFinalizarInteraccionInstrumento() {}

    /** Manipulación directa de imagen seleccionada (mover / redimensionar por manijas) y tap simple con 1 dedo. */
    fun alIniciarInteraccionImagen(xPx: Float, yPx: Float): Boolean = false
    fun alMoverInteraccionImagen(xPx: Float, yPx: Float) {}
    fun alFinalizarInteraccionImagen() {}
    fun alTapSimpleDedo(xPx: Float, yPx: Float) {}
}

/**
 * Gestor unificado de entrada Windows (`W3.2`) sobre los eventos nativos de `apuntes_winink.dll`:
 *
 * - **Modo Tablet 2-en-1 (`Lenovo IdeaPad 5`):**
 *   - Escritura exclusiva con `PT_PEN` (`touchDrawing = false` por defecto).
 *   - Rechazo de palma en 2 capas (`FiltroRechazoPalma` de `nucleo/`: prioridad absoluta `PT_PEN`
 *     + ventana hover `250ms` + gracia post-lápiz `160ms` + área `rcContact >= 36dp` si existe).
 *   - Navegación con dedos: 1 dedo panea con inercia suave, 2 dedos pellizco de zoom continuo
 *     centrado en foco, tap 2 dedos = `Undo`, tap 3 dedos = `Redo`.
 *   - Gesto «Punta quieta» (`MaquinaPuntaQuieta` de `nucleo/`).
 *   - 2 botones laterales configurables (`hold-to-erase`, invocar barra o deshacer).
 * - **Modo Escritorio (`PC + tableta gráfica`):**
 *   - `PT_PEN` con presión `334 Hz` + respaldo `PT_MOUSE` (y `Espacio + arrastrar` / herramienta Mano).
 *   - Cursor anillo de precisión en hover.
 */
class GestorEntradaWindows(
    private val callbacks: CallbacksEntradaWindows,
    densidadInicial: Float = 1.0f,
    umbralPuntaQuietaMs: Long = MaquinaPuntaQuieta.UMBRAL_INVOCACION_DEFECTO_MS,
) {
    var densidad: Float = densidadInicial.coerceAtLeast(0.75f)
        private set

    var modoTablet2en1: Boolean = false
    var herramientaManoActiva: Boolean = false
    var espacioPanPulsado: Boolean = false
    var touchDrawing: Boolean = false
    var configBotones: ConfigBotonesLapiz = ConfigBotonesLapiz()

    var maquinaPuntaQuieta = MaquinaPuntaQuieta(
        densidad = densidad,
        umbralInvocacionMs = umbralPuntaQuietaMs,
    )
        private set
    var detectorTap = DetectorTapMultidedo(densidad = densidad)
        private set
    var filtroPalma = FiltroRechazoPalma(densidad = densidad)
        private set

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

    private data class DedoActivo(var xPx: Float, var yPx: Float, val tiempoInicioMs: Long)

    private val punterosUiIgnorados = HashSet<Int>()
    private val dedosActivos = LinkedHashMap<Int, DedoActivo>()

    private var lapizActivoId: Int = -1
    private var lapizEsBorradorRapido: Boolean = false
    private var lapizEnModoPan: Boolean = false
    private var lapizPanPorEspacio: Boolean = false
    private var lapizEnModoImagen: Boolean = false
    private var lapizEnModoInstrumento: Boolean = false
    private var lapizUltimoXPx: Float = 0f
    private var lapizUltimoYPx: Float = 0f
    private var ultimoHoverMs: Long = 0L
    @Volatile
    private var ultimoEventoWinInkNativoMs: Long = 0L
    @Volatile
    private var ultimoContactoWinInkNativoMs: Long = 0L

    // Seguimiento robusto de tap 1 / 2 / 3 dedos para pantallas táctiles Windows 11 (IdeaPad 5)
    private var dedoEnModoImagenId: Int = -1
    private var dedoEnModoInstrumentoId: Int = -1
    private val dedosUnicosGestoTap = HashSet<Int>(4)
    private val origenesTap = HashMap<Int, Pair<Float, Float>>(4)
    private var tapInicioMs: Long = 0L
    private var tapMaxDesplazamientoPx: Float = 0f
    private var tapInvalidadoPorExceso: Boolean = false

    /** `true` si `apuntes_winink.dll` recibió cualquier `PT_PEN`/`PT_TOUCH` recientemente (evita jitter de hover). */
    fun tuvoEntradaWinInkReciente(ventanaMs: Long = 350L): Boolean =
        (System.currentTimeMillis() - ultimoEventoWinInkNativoMs) in 0L..ventanaMs

    /** `true` solo si hubo contacto físico real (`DOWN`/`MOVE`/`UP`) reciente de `PT_PEN`/`PT_TOUCH`. */
    fun tuvoContactoWinInkReciente(ventanaMs: Long = 350L): Boolean =
        (System.currentTimeMillis() - ultimoContactoWinInkNativoMs) in 0L..ventanaMs

    private var panUltimoX: Float = 0f
    private var panUltimoY: Float = 0f
    private var panUltimoMs: Long = 0L
    private var inerciaVxPxPorSeg: Float = 0f
    private var inerciaVyPxPorSeg: Float = 0f

    private var pellizcoDistPrevia: Float = 0f
    private var pellizcoFocoPrevX: Float = 0f
    private var pellizcoFocoPrevY: Float = 0f

    private var haloVisibleActualmente: Boolean = false

    fun actualizarDensidad(nuevaDensidad: Float) {
        val d = nuevaDensidad.coerceIn(0.75f, 4f)
        if (abs(d - densidad) < 0.01f) return
        val fijada = maquinaPuntaQuieta.barraFijada
        val umbral = maquinaPuntaQuieta.umbralInvocacionMs
        densidad = d
        maquinaPuntaQuieta = MaquinaPuntaQuieta(d, umbral, fijada)
        detectorTap = DetectorTapMultidedo(d)
        filtroPalma = FiltroRechazoPalma(d)
    }

    /** Procesa un lote cronológico proveniente de `PuenteWinInk.drenarEventos()`. */
    fun procesarLote(eventos: List<EventoPunteroWin>, ahoraMs: Long = System.currentTimeMillis()) {
        for (ev in eventos) {
            procesarEvento(ev)
        }
        evaluarTemporizadorPuntaQuieta(ahoraMs)
    }

    /**
     * Avanza animaciones de entrada en cada frame:
     * - Temporizador de «Punta quieta» (`130ms` halo -> `460ms` barra).
     * - Inercia exponencial suave de paneo con 1 dedo.
     */
    fun avanzarFrame(ahoraMs: Long, dtSeg: Float) {
        evaluarTemporizadorPuntaQuieta(ahoraMs)

        if (dedosActivos.isEmpty() && lapizActivoId == -1 && dtSeg > 0f && dtSeg < 0.1f) {
            val mag = hypot(inerciaVxPxPorSeg, inerciaVyPxPorSeg)
            if (mag > 18f) {
                callbacks.alPanear(inerciaVxPxPorSeg * dtSeg, inerciaVyPxPorSeg * dtSeg)
                val decaimiento = kotlin.math.exp((-6.5f * dtSeg).toDouble()).toFloat()
                inerciaVxPxPorSeg *= decaimiento
                inerciaVyPxPorSeg *= decaimiento
            } else {
                inerciaVxPxPorSeg = 0f
                inerciaVyPxPorSeg = 0f
            }
        }
    }

    fun procesarEvento(ev: EventoPunteroWin) {
        val pid = ev.pointerId

        // Si este puntero comenzó sobre un botón/popover UI, ignorarlo hasta levantarlo
        if (pid in punterosUiIgnorados) {
            if (ev.accion == AccionPunteroWin.UP || ev.accion == AccionPunteroWin.CANCEL || ev.accion == AccionPunteroWin.HOVER_LEAVE) {
                punterosUiIgnorados.remove(pid)
            }
            return
        }

        if (ev.accion == AccionPunteroWin.DOWN && callbacks.estaSobreUiFlotante(ev.xPx, ev.yPx)) {
            punterosUiIgnorados.add(pid)
            return
        }

        when (ev.tipo) {
            TipoPunteroWin.PEN -> {
                val ahoraWall = System.currentTimeMillis()
                ultimoEventoWinInkNativoMs = ahoraWall
                if (ev.accion == AccionPunteroWin.DOWN || ev.accion == AccionPunteroWin.MOVE ||
                    ev.accion == AccionPunteroWin.UP || ev.accion == AccionPunteroWin.CANCEL
                ) {
                    ultimoContactoWinInkNativoMs = ahoraWall
                }
                manejarPen(ev)
            }
            TipoPunteroWin.TOUCH -> {
                val ahoraWall = System.currentTimeMillis()
                ultimoEventoWinInkNativoMs = ahoraWall
                if (ev.accion == AccionPunteroWin.DOWN || ev.accion == AccionPunteroWin.MOVE ||
                    ev.accion == AccionPunteroWin.UP || ev.accion == AccionPunteroWin.CANCEL
                ) {
                    ultimoContactoWinInkNativoMs = ahoraWall
                }
                manejarTouch(ev)
            }
            TipoPunteroWin.MOUSE -> manejarMouse(ev)
            TipoPunteroWin.TOUCHPAD, TipoPunteroWin.DESCONOCIDO -> Unit
        }
    }

    /** Entrada directa de respaldo desde AWT/Compose Mouse (rueda, Shift+rueda, touchpad 2 dedos y Ctrl+rueda zoom). */
    fun procesarRuedaMouse(deltaX: Float, deltaY: Float, ctrlPulsado: Boolean, shiftPulsado: Boolean, xPx: Float, yPx: Float) {
        if (deltaX == 0f && deltaY == 0f) return
        if (ctrlPulsado) {
            val pasos = (if (deltaY != 0f) deltaY else deltaX).coerceIn(-4f, 4f)
            val factor = 1.14.pow((-pasos).toDouble()).toFloat()
            callbacks.alZoomEnFoco(factor, xPx, yPx)
        } else if (shiftPulsado) {
            // En Windows/AWT, Shift+rueda y WM_MOUSEHWHEEL suelen llegar ya volcados en deltaX (con deltaY == 0).
            val deltaH = if (deltaX != 0f) deltaX else deltaY
            callbacks.alPanear(-deltaH * 68f * densidad, 0f)
        } else {
            callbacks.alPanear(-deltaX * 68f * densidad, -deltaY * 68f * densidad)
        }
    }

    /** Procesa trazo primario o herramienta Mano con mouse compartiendo «Punta quieta». */
    fun iniciarMouseCompose(xPx: Float, yPx: Float, tiempoMs: Long): Boolean {
        if (modoTablet2en1 && !touchDrawing) return false
        if (lapizActivoId != -1) return false
        callbacks.alTocarPapelConLapiz()
        lapizActivoId = POINTER_ID_MOUSE_COMPOSE
        lapizEsBorradorRapido = false
        lapizEnModoPan = herramientaManoActiva || espacioPanPulsado
        lapizPanPorEspacio = espacioPanPulsado
        lapizUltimoXPx = xPx
        lapizUltimoYPx = yPx
        if (lapizEnModoPan) {
            if (!lapizPanPorEspacio) {
                maquinaPuntaQuieta.iniciar(xPx, yPx, tiempoMs)
            } else {
                maquinaPuntaQuieta.reset()
            }
            callbacks.alActualizarHover(true, xPx, yPx, borradorRapido = false)
            return true
        }
        val iniciado = callbacks.alIniciarTrazo(xPx, yPx, 0.5f, borradorRapido = false)
        if (iniciado) {
            maquinaPuntaQuieta.iniciar(xPx, yPx, tiempoMs)
            callbacks.alActualizarHover(true, xPx, yPx, borradorRapido = false)
        } else {
            lapizActivoId = -1
        }
        return iniciado
    }

    fun moverMouseCompose(xPx: Float, yPx: Float, tiempoMs: Long) {
        if (lapizActivoId != POINTER_ID_MOUSE_COMPOSE) return
        if (lapizEnModoPan) {
            if (!lapizPanPorEspacio) {
                if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
                procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(xPx, yPx, tiempoMs))
                if (maquinaPuntaQuieta.estado != EstadoPuntaQuieta.DRAWING_STROKE) {
                    return
                }
            }
            callbacks.alPanear(xPx - lapizUltimoXPx, yPx - lapizUltimoYPx)
            lapizUltimoXPx = xPx
            lapizUltimoYPx = yPx
            return
        }
        if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
        callbacks.alMoverTrazo(xPx, yPx, 0.5f)
        callbacks.alActualizarHover(true, xPx, yPx, borradorRapido = false)
        procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(xPx, yPx, tiempoMs))
    }

    fun finalizarMouseCompose() {
        if (lapizActivoId != POINTER_ID_MOUSE_COMPOSE) return
        ocultarHaloSiVisible()
        if (lapizEnModoPan) {
            if (!lapizPanPorEspacio) {
                maquinaPuntaQuieta.finalizar()
            } else {
                maquinaPuntaQuieta.reset()
            }
        } else {
            when (maquinaPuntaQuieta.finalizar()) {
                AccionAlSoltarLapiz.CONSERVAR_TRAZO -> callbacks.alFinalizarTrazo()
                AccionAlSoltarLapiz.DESCARTAR_TRAZO -> callbacks.alCancelarTrazo()
                AccionAlSoltarLapiz.IGNORAR -> Unit
            }
        }
        lapizActivoId = -1
        lapizEsBorradorRapido = false
        lapizEnModoPan = false
        lapizPanPorEspacio = false
    }

    fun resetearTodo() {
        punterosUiIgnorados.clear()
        dedosActivos.clear()
        if (lapizActivoId != -1) {
            when {
                lapizEnModoInstrumento -> callbacks.alFinalizarInteraccionInstrumento()
                lapizEnModoImagen -> callbacks.alFinalizarInteraccionImagen()
                else -> callbacks.alCancelarTrazo()
            }
        }
        if (dedoEnModoInstrumentoId != -1) {
            callbacks.alFinalizarInteraccionInstrumento()
            dedoEnModoInstrumentoId = -1
        }
        if (dedoEnModoImagenId != -1) {
            callbacks.alFinalizarInteraccionImagen()
            dedoEnModoImagenId = -1
        }
        lapizActivoId = -1
        lapizEsBorradorRapido = false
        lapizEnModoPan = false
        lapizPanPorEspacio = false
        lapizEnModoImagen = false
        lapizEnModoInstrumento = false
        inerciaVxPxPorSeg = 0f
        inerciaVyPxPorSeg = 0f
        limpiarEstadoTap()
        ocultarHaloSiVisible()
        maquinaPuntaQuieta.reset()
        detectorTap.reset()
        filtroPalma.limpiarBloqueados()
    }

    private fun limpiarEstadoTap() {
        dedosUnicosGestoTap.clear()
        origenesTap.clear()
        tapInicioMs = 0L
        tapMaxDesplazamientoPx = 0f
        tapInvalidadoPorExceso = false
    }

    // --- Lápiz físico (`PT_PEN`) ---

    private fun manejarPen(ev: EventoPunteroWin) {
        val accionBoton = resolverAccionBoton(ev)
        val esBorradorRapido = accionBoton == AccionBotonLapiz.BORRADOR_RAPIDO

        when (ev.accion) {
            AccionPunteroWin.HOVER_ENTER, AccionPunteroWin.HOVER_MOVE -> {
                ultimoHoverMs = ev.tiempoMs
                filtroPalma.registrarHoverStylus(ev.tiempoMs)
                callbacks.alActualizarHover(visible = true, xPx = ev.xPx, yPx = ev.yPx, borradorRapido = esBorradorRapido)
            }

            AccionPunteroWin.HOVER_LEAVE -> {
                callbacks.alActualizarHover(visible = false, xPx = ev.xPx, yPx = ev.yPx, borradorRapido = false)
            }

            AccionPunteroWin.DOWN -> {
                inerciaVxPxPorSeg = 0f
                inerciaVyPxPorSeg = 0f
                // Prioridad absoluta al lápiz: bloquear cualquier dedo/palma que estuviera apoyado
                if (dedosActivos.isNotEmpty()) {
                    filtroPalma.registrarInicioStylus(dedosActivos.keys.toList())
                    dedosActivos.clear()
                    detectorTap.reset()
                } else {
                    filtroPalma.registrarInicioStylus(emptyList())
                }

                // Acciones instantáneas de botón lateral en toque
                when (accionBoton) {
                    AccionBotonLapiz.INVOCAR_BARRA -> {
                        callbacks.alInvocarBarraFlotante(ev.xPx, ev.yPx)
                        return
                    }
                    AccionBotonLapiz.DESHACER -> {
                        callbacks.alDeshacer()
                        return
                    }
                    else -> Unit
                }

                callbacks.alTocarPapelConLapiz()
                lapizActivoId = ev.pointerId
                lapizEsBorradorRapido = esBorradorRapido
                lapizEnModoPan = herramientaManoActiva || espacioPanPulsado
                lapizPanPorEspacio = espacioPanPulsado
                lapizEnModoImagen = false
                lapizEnModoInstrumento = false
                lapizUltimoXPx = ev.xPx
                lapizUltimoYPx = ev.yPx

                // Prioridad 1: manipular Regla / Escuadra / Compás directamente (mover, rotar, escalar, cerrar)
                if (!esBorradorRapido && !espacioPanPulsado && callbacks.alIniciarInteraccionInstrumento(ev.xPx, ev.yPx)) {
                    lapizEnModoInstrumento = true
                    maquinaPuntaQuieta.reset()
                    return
                }

                // Prioridad 2: si hay una imagen seleccionada y la punta cae sobre su cuerpo o manijas, manipularla directamente
                if (!esBorradorRapido && !espacioPanPulsado && callbacks.alIniciarInteraccionImagen(ev.xPx, ev.yPx)) {
                    lapizEnModoImagen = true
                    maquinaPuntaQuieta.reset()
                    return
                }

                if (lapizEnModoPan) {
                    if (!lapizPanPorEspacio && !esBorradorRapido) {
                        maquinaPuntaQuieta.iniciar(ev.xPx, ev.yPx, ev.tiempoMs)
                    } else {
                        maquinaPuntaQuieta.reset()
                    }
                    callbacks.alActualizarHover(true, ev.xPx, ev.yPx, false)
                    return
                }

                val iniciado = callbacks.alIniciarTrazo(ev.xPx, ev.yPx, ev.presion, esBorradorRapido)
                if (iniciado) {
                    // Activar «Punta quieta» en ambos modos (PC+tableta gráfica y 2-en-1) siempre que la barra esté desfijada
                    if (!esBorradorRapido) {
                        maquinaPuntaQuieta.iniciar(ev.xPx, ev.yPx, ev.tiempoMs)
                    } else {
                        maquinaPuntaQuieta.reset()
                    }
                    callbacks.alActualizarHover(true, ev.xPx, ev.yPx, esBorradorRapido)
                } else {
                    lapizActivoId = -1
                }
            }

            AccionPunteroWin.MOVE -> {
                if (ev.pointerId != lapizActivoId) return
                if (lapizEnModoInstrumento) {
                    callbacks.alMoverInteraccionInstrumento(ev.xPx, ev.yPx)
                    return
                }
                if (lapizEnModoImagen) {
                    callbacks.alMoverInteraccionImagen(ev.xPx, ev.yPx)
                    return
                }
                if (lapizEnModoPan) {
                    if (!lapizPanPorEspacio) {
                        if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
                        procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(ev.xPx, ev.yPx, ev.tiempoMs))
                        if (maquinaPuntaQuieta.estado != EstadoPuntaQuieta.DRAWING_STROKE) {
                            return
                        }
                    }
                    callbacks.alPanear(ev.xPx - lapizUltimoXPx, ev.yPx - lapizUltimoYPx)
                    lapizUltimoXPx = ev.xPx
                    lapizUltimoYPx = ev.yPx
                    return
                }
                if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return

                callbacks.alMoverTrazo(ev.xPx, ev.yPx, ev.presion)
                callbacks.alActualizarHover(true, ev.xPx, ev.yPx, lapizEsBorradorRapido)
                if (!lapizEsBorradorRapido) {
                    procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(ev.xPx, ev.yPx, ev.tiempoMs))
                }
            }

            AccionPunteroWin.UP -> {
                if (ev.pointerId == lapizActivoId) {
                    finalizarLapiz(ev.tiempoMs)
                } else {
                    filtroPalma.registrarFinStylus(ev.tiempoMs)
                }
            }

            AccionPunteroWin.CANCEL -> {
                if (ev.pointerId == lapizActivoId) {
                    cancelarLapiz(ev.tiempoMs)
                } else {
                    filtroPalma.registrarFinStylus(ev.tiempoMs)
                }
            }
        }
    }

    private fun finalizarLapiz(tiempoMs: Long) {
        ocultarHaloSiVisible()
        if (lapizEnModoInstrumento) {
            callbacks.alFinalizarInteraccionInstrumento()
        } else if (lapizEnModoImagen) {
            callbacks.alFinalizarInteraccionImagen()
        } else if (lapizEnModoPan) {
            if (!lapizPanPorEspacio) maquinaPuntaQuieta.finalizar() else maquinaPuntaQuieta.reset()
        } else {
            if (!lapizEsBorradorRapido) {
                when (maquinaPuntaQuieta.finalizar()) {
                    AccionAlSoltarLapiz.CONSERVAR_TRAZO -> callbacks.alFinalizarTrazo()
                    AccionAlSoltarLapiz.DESCARTAR_TRAZO -> callbacks.alCancelarTrazo()
                    AccionAlSoltarLapiz.IGNORAR -> Unit
                }
            } else {
                maquinaPuntaQuieta.reset()
                callbacks.alFinalizarTrazo()
            }
        }
        lapizActivoId = -1
        lapizEsBorradorRapido = false
        lapizEnModoPan = false
        lapizPanPorEspacio = false
        lapizEnModoImagen = false
        lapizEnModoInstrumento = false
        filtroPalma.registrarFinStylus(tiempoMs)
    }

    private fun cancelarLapiz(tiempoMs: Long) {
        ocultarHaloSiVisible()
        if (lapizEnModoInstrumento) {
            callbacks.alFinalizarInteraccionInstrumento()
        } else if (lapizEnModoImagen) {
            callbacks.alFinalizarInteraccionImagen()
        } else if (lapizEnModoPan) {
            maquinaPuntaQuieta.cancelar()
        } else {
            maquinaPuntaQuieta.cancelar()
            callbacks.alCancelarTrazo()
        }
        lapizActivoId = -1
        lapizEsBorradorRapido = false
        lapizEnModoPan = false
        lapizPanPorEspacio = false
        lapizEnModoImagen = false
        lapizEnModoInstrumento = false
        filtroPalma.registrarFinStylus(tiempoMs)
    }

    private fun resolverAccionBoton(ev: EventoPunteroWin): AccionBotonLapiz = when {
        ev.borradorInvertido -> configBotones.borradorInvertido
        ev.botonBarril -> configBotones.botonBarril
        ev.botonSecundario -> configBotones.botonSecundario
        else -> AccionBotonLapiz.NINGUNA
    }

    // --- Pantalla táctil (`PT_TOUCH`): rechazo de palma + paneo 1 dedo + zoom 2 dedos + tap Undo/Redo ---

    private fun manejarTouch(ev: EventoPunteroWin) {
        val pid = ev.pointerId
        when (ev.accion) {
            AccionPunteroWin.DOWN -> {
                val totalConEste = dedosActivos.size + 1
                val rechazar = filtroPalma.debeRechazarDedoComoPalma(
                    pointerId = pid,
                    touchMajorPx = ev.contactoMayorPx,
                    tiempoMs = ev.tiempoMs,
                    cantidadDedosActivos = totalConEste,
                )
                if (rechazar) return

                inerciaVxPxPorSeg = 0f
                inerciaVyPxPorSeg = 0f

                // Si había un dedo manipulando un instrumento o imagen y entra un 2.º dedo, cerrar edición
                if (dedoEnModoInstrumentoId != -1) {
                    callbacks.alFinalizarInteraccionInstrumento()
                    dedoEnModoInstrumentoId = -1
                }
                if (dedoEnModoImagenId != -1) {
                    callbacks.alFinalizarInteraccionImagen()
                    dedoEnModoImagenId = -1
                }

                val eraPrimerDedo = dedosActivos.isEmpty()
                if (eraPrimerDedo) {
                    callbacks.alTocarPapelConDedo()
                    // Permitir mover/rotar/escalar Regla/Escuadra/Compás directamente con 1 dedo
                    if (callbacks.alIniciarInteraccionInstrumento(ev.xPx, ev.yPx)) {
                        dedoEnModoInstrumentoId = pid
                        limpiarEstadoTap()
                        return
                    }
                    // Permitir mover/redimensionar directamente la imagen seleccionada con 1 dedo
                    if (callbacks.alIniciarInteraccionImagen(ev.xPx, ev.yPx)) {
                        dedoEnModoImagenId = pid
                        limpiarEstadoTap()
                        return
                    }
                    limpiarEstadoTap()
                    tapInicioMs = ev.tiempoMs
                }

                dedosActivos[pid] = DedoActivo(ev.xPx, ev.yPx, ev.tiempoMs)
                dedosUnicosGestoTap.add(pid)
                origenesTap[pid] = ev.xPx to ev.yPx
                if (dedosUnicosGestoTap.size > 3) {
                    tapInvalidadoPorExceso = true
                }
                detectorTap.onDedoAbajo(pid, ev.xPx, ev.yPx, dedosActivos.size, ev.tiempoMs)

                if (dedosActivos.size == 1) {
                    panUltimoX = ev.xPx
                    panUltimoY = ev.yPx
                    panUltimoMs = ev.tiempoMs
                } else if (dedosActivos.size == 2) {
                    val par = dedosActivos.values.toList()
                    pellizcoDistPrevia = hypot(par[1].xPx - par[0].xPx, par[1].yPx - par[0].yPx).coerceAtLeast(1f)
                    pellizcoFocoPrevX = (par[0].xPx + par[1].xPx) * 0.5f
                    pellizcoFocoPrevY = (par[0].yPx + par[1].yPx) * 0.5f
                }
            }

            AccionPunteroWin.MOVE -> {
                if (pid == dedoEnModoInstrumentoId) {
                    callbacks.alMoverInteraccionInstrumento(ev.xPx, ev.yPx)
                    return
                }
                if (pid == dedoEnModoImagenId) {
                    callbacks.alMoverInteraccionImagen(ev.xPx, ev.yPx)
                    return
                }
                if (filtroPalma.esPunteroBloqueado(pid)) return
                val dedo = dedosActivos[pid] ?: return
                // Si el contacto creció a tamaño palma mientras se movía, bloquearlo inmediatamente
                if (ev.contactoMayorPx >= filtroPalma.umbralAreaPalmaPx) {
                    filtroPalma.bloquearPunteroPalma(pid)
                    dedosActivos.remove(pid)
                    detectorTap.invalidar()
                    tapInvalidadoPorExceso = true
                    return
                }
                dedo.xPx = ev.xPx
                dedo.yPx = ev.yPx
                detectorTap.onDedoMovido(pid, ev.xPx, ev.yPx)
                origenesTap[pid]?.let { orig ->
                    val d = hypot(ev.xPx - orig.first, ev.yPx - orig.second)
                    if (d > tapMaxDesplazamientoPx) tapMaxDesplazamientoPx = d
                }

                if (dedosActivos.size == 1) {
                    val dx = ev.xPx - panUltimoX
                    val dy = ev.yPx - panUltimoY
                    val dtMs = (ev.tiempoMs - panUltimoMs).coerceAtLeast(1L)
                    callbacks.alPanear(dx, dy)
                    val dtS = dtMs / 1000f
                    if (dtS in 0.002f..0.08f) {
                        val vx = (dx / dtS).coerceIn(-3500f, 3500f)
                        val vy = (dy / dtS).coerceIn(-3500f, 3500f)
                        inerciaVxPxPorSeg = inerciaVxPxPorSeg * 0.45f + vx * 0.55f
                        inerciaVyPxPorSeg = inerciaVyPxPorSeg * 0.45f + vy * 0.55f
                    }
                    panUltimoX = ev.xPx
                    panUltimoY = ev.yPx
                    panUltimoMs = ev.tiempoMs
                } else if (dedosActivos.size == 2) {
                    val par = dedosActivos.values.take(2)
                    val dist = hypot(par[1].xPx - par[0].xPx, par[1].yPx - par[0].yPx).coerceAtLeast(1f)
                    val focoX = (par[0].xPx + par[1].xPx) * 0.5f
                    val focoY = (par[0].yPx + par[1].yPx) * 0.5f

                    if (pellizcoDistPrevia > 8f) {
                        val factor = (dist / pellizcoDistPrevia).coerceIn(0.6f, 1.6f)
                        if (abs(factor - 1f) > 0.002f) {
                            callbacks.alZoomEnFoco(factor, focoX, focoY)
                        }
                    }
                    val dx = focoX - pellizcoFocoPrevX
                    val dy = focoY - pellizcoFocoPrevY
                    if (abs(dx) > 0.2f || abs(dy) > 0.2f) {
                        callbacks.alPanear(dx, dy)
                    }
                    pellizcoDistPrevia = dist
                    pellizcoFocoPrevX = focoX
                    pellizcoFocoPrevY = focoY
                    inerciaVxPxPorSeg = 0f
                    inerciaVyPxPorSeg = 0f
                }
            }

            AccionPunteroWin.UP, AccionPunteroWin.CANCEL -> {
                if (pid == dedoEnModoInstrumentoId) {
                    callbacks.alFinalizarInteraccionInstrumento()
                    dedoEnModoInstrumentoId = -1
                    return
                }
                if (pid == dedoEnModoImagenId) {
                    callbacks.alFinalizarInteraccionImagen()
                    dedoEnModoImagenId = -1
                    return
                }
                filtroPalma.liberarPuntero(pid)
                val estaba = dedosActivos.remove(pid) != null
                if (!estaba) return
                if (ev.accion == AccionPunteroWin.CANCEL) {
                    // En pantallas táctiles Windows 11, el reconocedor DWM de gestos de 3 dedos suele
                    // enviar WM_POINTERCAPTURECHANGED (CANCEL) cuando se apoyan 3 dedos sin deslizar.
                    // Distinguir tap estacionario (< 22dp) de un swipe real de Windows.
                    val duracion = (ev.tiempoMs - tapInicioMs).coerceAtLeast(0L)
                    val esTap3Estacionario = dedosUnicosGestoTap.size == 3 &&
                        !tapInvalidadoPorExceso &&
                        duracion in 10L..VENTANA_TAP_3_DEDOS_MS &&
                        tapMaxDesplazamientoPx < 22f * densidad
                    dedosActivos.clear()
                    detectorTap.reset()
                    limpiarEstadoTap()
                    inerciaVxPxPorSeg = 0f
                    inerciaVyPxPorSeg = 0f
                    if (esTap3Estacionario) {
                        callbacks.alRehacer()
                    }
                    return
                }
                if (dedosActivos.isEmpty()) {
                    val duracion = (ev.tiempoMs - tapInicioMs).coerceAtLeast(0L)
                    val nDedos = dedosUnicosGestoTap.size
                    val resultadoNucleo = detectorTap.onTodosDedosArriba(ev.tiempoMs)
                    val gesto = when {
                        // Evaluar 3 dedos únicos ANTES de resultadoNucleo (evita que un tap 3 dedos escalonado caiga en UNDO 2 dedos)
                        !tapInvalidadoPorExceso && nDedos == 3 &&
                            duracion <= VENTANA_TAP_3_DEDOS_MS &&
                            tapMaxDesplazamientoPx < UMBRAL_MOV_TAP_3_DEDOS_DP * densidad -> GestoTapMultidedo.REDO_TRES_DEDOS
                        resultadoNucleo != GestoTapMultidedo.NINGUNO -> resultadoNucleo
                        !tapInvalidadoPorExceso && nDedos == 2 &&
                            duracion <= VENTANA_TAP_2_DEDOS_MS &&
                            tapMaxDesplazamientoPx < UMBRAL_MOV_TAP_2_DEDOS_DP * densidad -> GestoTapMultidedo.UNDO_DOS_DEDOS
                        else -> GestoTapMultidedo.NINGUNO
                    }
                    val fueTapSimple1Dedo = nDedos == 1 && !tapInvalidadoPorExceso &&
                        duracion <= 260L && tapMaxDesplazamientoPx < 10f * densidad
                    limpiarEstadoTap()

                    when (gesto) {
                        GestoTapMultidedo.UNDO_DOS_DEDOS -> {
                            inerciaVxPxPorSeg = 0f
                            inerciaVyPxPorSeg = 0f
                            callbacks.alDeshacer()
                        }
                        GestoTapMultidedo.REDO_TRES_DEDOS -> {
                            inerciaVxPxPorSeg = 0f
                            inerciaVyPxPorSeg = 0f
                            callbacks.alRehacer()
                        }
                        GestoTapMultidedo.NINGUNO -> {
                            if (fueTapSimple1Dedo) {
                                callbacks.alTapSimpleDedo(ev.xPx, ev.yPx)
                            }
                        }
                    }
                } else if (dedosActivos.size == 1) {
                    val restante = dedosActivos.values.first()
                    panUltimoX = restante.xPx
                    panUltimoY = restante.yPx
                    panUltimoMs = ev.tiempoMs
                }
            }

            else -> Unit
        }
    }

    // --- Mouse / tableta gráfica sin Windows Ink (`PT_MOUSE` en Modo Escritorio) ---

    private fun manejarMouse(ev: EventoPunteroWin) {
        if (modoTablet2en1 && !touchDrawing) return
        // Si el lápiz físico estuvo activo hace < 400ms, ignorar mouse sintético residual
        if (lapizActivoId != -1) return

        when (ev.accion) {
            AccionPunteroWin.HOVER_ENTER, AccionPunteroWin.HOVER_MOVE -> {
                callbacks.alActualizarHover(true, ev.xPx, ev.yPx, false)
            }
            AccionPunteroWin.HOVER_LEAVE -> {
                callbacks.alActualizarHover(false, ev.xPx, ev.yPx, false)
            }
            AccionPunteroWin.DOWN -> {
                callbacks.alTocarPapelConLapiz()
                lapizActivoId = ev.pointerId
                lapizEsBorradorRapido = ev.botonSecundario
                lapizEnModoPan = herramientaManoActiva || espacioPanPulsado
                lapizPanPorEspacio = espacioPanPulsado
                lapizUltimoXPx = ev.xPx
                lapizUltimoYPx = ev.yPx
                if (lapizEnModoPan) {
                    if (!lapizPanPorEspacio && !lapizEsBorradorRapido) {
                        maquinaPuntaQuieta.iniciar(ev.xPx, ev.yPx, ev.tiempoMs)
                    } else {
                        maquinaPuntaQuieta.reset()
                    }
                } else {
                    val ok = callbacks.alIniciarTrazo(ev.xPx, ev.yPx, 0.5f, lapizEsBorradorRapido)
                    if (ok) {
                        if (!lapizEsBorradorRapido) {
                            maquinaPuntaQuieta.iniciar(ev.xPx, ev.yPx, ev.tiempoMs)
                        } else {
                            maquinaPuntaQuieta.reset()
                        }
                    } else {
                        lapizActivoId = -1
                    }
                }
            }
            AccionPunteroWin.MOVE -> {
                if (ev.pointerId != lapizActivoId) return
                if (lapizEnModoPan) {
                    if (!lapizPanPorEspacio) {
                        if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
                        procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(ev.xPx, ev.yPx, ev.tiempoMs))
                        if (maquinaPuntaQuieta.estado != EstadoPuntaQuieta.DRAWING_STROKE) {
                            return
                        }
                    }
                    callbacks.alPanear(ev.xPx - lapizUltimoXPx, ev.yPx - lapizUltimoYPx)
                    lapizUltimoXPx = ev.xPx
                    lapizUltimoYPx = ev.yPx
                } else {
                    if (maquinaPuntaQuieta.estado == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
                    callbacks.alMoverTrazo(ev.xPx, ev.yPx, 0.5f)
                    callbacks.alActualizarHover(true, ev.xPx, ev.yPx, lapizEsBorradorRapido)
                    if (!lapizEsBorradorRapido) {
                        procesarEventoPuntaQuieta(maquinaPuntaQuieta.mover(ev.xPx, ev.yPx, ev.tiempoMs))
                    }
                }
            }
            AccionPunteroWin.UP -> {
                if (ev.pointerId == lapizActivoId) {
                    ocultarHaloSiVisible()
                    if (lapizEnModoPan) {
                        if (!lapizPanPorEspacio) maquinaPuntaQuieta.finalizar() else maquinaPuntaQuieta.reset()
                    } else {
                        if (!lapizEsBorradorRapido) {
                            when (maquinaPuntaQuieta.finalizar()) {
                                AccionAlSoltarLapiz.CONSERVAR_TRAZO -> callbacks.alFinalizarTrazo()
                                AccionAlSoltarLapiz.DESCARTAR_TRAZO -> callbacks.alCancelarTrazo()
                                AccionAlSoltarLapiz.IGNORAR -> Unit
                            }
                        } else {
                            maquinaPuntaQuieta.reset()
                            callbacks.alFinalizarTrazo()
                        }
                    }
                    lapizActivoId = -1
                    lapizEsBorradorRapido = false
                    lapizEnModoPan = false
                    lapizPanPorEspacio = false
                }
            }
            AccionPunteroWin.CANCEL -> {
                if (ev.pointerId == lapizActivoId) {
                    ocultarHaloSiVisible()
                    if (lapizEnModoPan) {
                        maquinaPuntaQuieta.cancelar()
                    } else {
                        maquinaPuntaQuieta.cancelar()
                        callbacks.alCancelarTrazo()
                    }
                    lapizActivoId = -1
                    lapizEsBorradorRapido = false
                    lapizEnModoPan = false
                    lapizPanPorEspacio = false
                }
            }
        }
    }

    // --- Temporizador de «Punta quieta» ---

    private fun evaluarTemporizadorPuntaQuieta(ahoraMs: Long) {
        if (lapizActivoId == -1 || lapizPanPorEspacio || lapizEsBorradorRapido) return
        val st = maquinaPuntaQuieta.estado
        if (st == EstadoPuntaQuieta.IDLE || st == EstadoPuntaQuieta.SUMMON_TOOLBAR) return
        procesarEventoPuntaQuieta(maquinaPuntaQuieta.evaluarTiempo(ahoraMs))
    }

    companion object {
        private const val POINTER_ID_MOUSE_COMPOSE = -9001
        private const val VENTANA_TAP_2_DEDOS_MS = 360L
        private const val VENTANA_TAP_3_DEDOS_MS = 460L
        private const val UMBRAL_MOV_TAP_2_DEDOS_DP = 18f
        private const val UMBRAL_MOV_TAP_3_DEDOS_DP = 28f
    }

    private fun procesarEventoPuntaQuieta(evento: EventoPuntaQuieta) {
        when (evento) {
            EventoPuntaQuieta.Ninguno -> Unit
            is EventoPuntaQuieta.MostrarHalo -> {
                haloVisibleActualmente = true
                callbacks.alCambiarHaloPuntaQuieta(
                    EstadoHaloPuntaQuieta(visible = true, xPx = evento.xPx, yPx = evento.yPx, progreso = evento.progreso),
                )
            }
            EventoPuntaQuieta.OcultarHalo -> ocultarHaloSiVisible()
            is EventoPuntaQuieta.InvocarBarra -> {
                ocultarHaloSiVisible()
                callbacks.alCancelarTrazo()
                callbacks.alInvocarBarraFlotante(evento.xPx, evento.yPx)
            }
            is EventoPuntaQuieta.MantenerParaForma -> Unit
        }
    }

    private fun ocultarHaloSiVisible() {
        if (haloVisibleActualmente) {
            haloVisibleActualmente = false
            callbacks.alCambiarHaloPuntaQuieta(EstadoHaloPuntaQuieta.OCULTO)
        }
    }
}
