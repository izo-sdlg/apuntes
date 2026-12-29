package com.conexion.apuntes.desktop.biblioteca

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.conexion.apuntes.desktop.entrada.AccionPunteroWin
import com.conexion.apuntes.desktop.entrada.EventoPunteroWin
import com.conexion.apuntes.desktop.entrada.TipoPunteroWin
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/** Zona desplazable dentro de la Biblioteca «Papel Calmo». */
enum class ObjetivoScrollBiblioteca {
    NINGUNO,
    GRID_VERTICAL,
    SIDEBAR_VERTICAL,
    CHIPS_HORIZONTAL,
}

/**
 * Controlador de desplazamiento táctil (`PT_TOUCH` nativo vía `apuntes_winink.dll`) y coordinación
 * anti-clic accidental para la Pantalla Biblioteca «Papel Calmo» (`W4.A3`):
 *
 * - Hit-testing exacto contra los rectángulos `boundsInWindow()` reales del grid de tarjetas,
 *   la sidebar de materias y los chips horizontales (excluyendo `VerticalScrollbar`, FAB `+`
 *   y cualquier modal/popover activo).
 * - Reseteo automático al cambiar de pantalla y recuperación ante punteros huérfanos para que
 *   el seguimiento táctil nunca quede bloqueado en un `pointerId` previo.
 * - Despacho síncrono del delta acumulado por frame (`dispatchRawDelta`) con inercia exponencial
 *   suave al soltar el dedo, evitando doble scroll cuando Compose también recibe eventos AWT
 *   promovidos desde táctil (`PointerType.Mouse`) y suprimiendo 100% aperturas accidentales de
 *   tarjetas al deslizar.
 */
class ControladorScrollTactilBiblioteca(
    densidadInicial: Float = 1.0f,
    private val relojWallMs: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile
    var densidad: Float = densidadInicial.coerceIn(0.75f, 4f)
        private set

    @Volatile
    var bloqueadoPorOverlay: Boolean = false

    @Volatile
    var zonaGrid: Rect? = null
        private set

    @Volatile
    var zonaSidebar: Rect? = null
        private set

    @Volatile
    var zonaChipsHorizontal: Rect? = null
        private set

    private val zonasExcluidas = LinkedHashMap<String, Rect>()

    @Volatile
    var onDesplazarGridVertical: ((Float) -> Float)? = null

    @Volatile
    var onDesplazarSidebarVertical: ((Float) -> Float)? = null

    @Volatile
    var onDesplazarChipsHorizontal: ((Float) -> Float)? = null

    private var dedoActivoId: Int = -1
    private var objetivoActivo: ObjetivoScrollBiblioteca = ObjetivoScrollBiblioteca.NINGUNO
    private var origenX: Float = 0f
    private var origenY: Float = 0f
    private var prevX: Float = 0f
    private var prevY: Float = 0f
    private var prevTiempoEventoMs: Long = 0L
    private var ultimoEventoWallMs: Long = 0L
    private var velocidadActivaPxPorSeg: Float = 0f

    private var inerciaObjetivo: ObjetivoScrollBiblioteca = ObjetivoScrollBiblioteca.NINGUNO
    private var inerciaVelocidadPxPorSeg: Float = 0f

    @Volatile
    private var arrastrandoNativo: Boolean = false

    @Volatile
    private var arrastrandoCompose: Boolean = false

    @Volatile
    private var ultimoScrollNativoWallMs: Long = 0L

    @Volatile
    private var ultimoFinArrastreWallMs: Long = 0L

    val umbralArrastrePx: Float
        get() = UMBRAL_ARRASTRE_DP * densidad

    fun actualizarDensidad(nuevaDensidad: Float) {
        densidad = nuevaDensidad.coerceIn(0.75f, 4f)
    }

    fun actualizarZonaGrid(rect: Rect?) {
        zonaGrid = rect
    }

    fun actualizarZonaSidebar(rect: Rect?) {
        zonaSidebar = rect
    }

    fun actualizarZonaChipsHorizontal(rect: Rect?) {
        zonaChipsHorizontal = rect
    }

    fun actualizarZonaExcluida(clave: String, rect: Rect?) {
        synchronized(zonasExcluidas) {
            if (rect == null || rect.isEmpty) {
                zonasExcluidas.remove(clave)
            } else {
                zonasExcluidas[clave] = rect
            }
        }
    }

    fun limpiarZonasYCallbacks() {
        zonaGrid = null
        zonaSidebar = null
        zonaChipsHorizontal = null
        synchronized(zonasExcluidas) {
            zonasExcluidas.clear()
        }
        onDesplazarGridVertical = null
        onDesplazarSidebarVertical = null
        onDesplazarChipsHorizontal = null
        resetear()
    }

    /** Limpia cualquier seguimiento táctil o inercia activa (p. ej. al salir de Biblioteca hacia Editor). */
    fun resetear() {
        dedoActivoId = -1
        objetivoActivo = ObjetivoScrollBiblioteca.NINGUNO
        arrastrandoNativo = false
        arrastrandoCompose = false
        velocidadActivaPxPorSeg = 0f
        inerciaObjetivo = ObjetivoScrollBiblioteca.NINGUNO
        inerciaVelocidadPxPorSeg = 0f
    }

    fun estaArrastrandoNativo(): Boolean = arrastrandoNativo

    fun tuvoScrollNativoReciente(ventanaMs: Long = VENTANA_DEDUP_NATIVO_MS): Boolean {
        if (arrastrandoNativo) return true
        val diff = relojWallMs() - ultimoScrollNativoWallMs
        return diff in 0L..ventanaMs
    }

    fun marcarInicioArrastreCompose() {
        inerciaObjetivo = ObjetivoScrollBiblioteca.NINGUNO
        inerciaVelocidadPxPorSeg = 0f
        arrastrandoCompose = true
    }

    fun marcarFinArrastreCompose() {
        arrastrandoCompose = false
        ultimoFinArrastreWallMs = relojWallMs()
    }

    /** `true` durante un arrastre táctil/Compose o inmediatamente tras soltarlo, para bloquear clics accidentales. */
    fun debeSuprimirClic(ventanaMs: Long = VENTANA_SUPRESION_CLIC_MS): Boolean {
        if (arrastrandoNativo || arrastrandoCompose) return true
        val diff = relojWallMs() - ultimoFinArrastreWallMs
        return diff in 0L..ventanaMs
    }

    /** Desplazamiento desde teclas (`RePág`/`AvPág`/`↑`/`↓`) en la cuadrícula principal. */
    fun desplazarGridTeclado(deltaPx: Float) {
        if (bloqueadoPorOverlay) return
        inerciaObjetivo = ObjetivoScrollBiblioteca.NINGUNO
        inerciaVelocidadPxPorSeg = 0f
        onDesplazarGridVertical?.invoke(deltaPx)
    }

    /**
     * Procesa un lote de eventos nativos de `PuenteWinInk.drenarEventos()` y avanza la inercia
     * del frame actual. Debe invocarse en el hilo de UI (Compose/Swing) dentro del bucle de frame.
     */
    fun procesarLoteYAvanzarFrame(lote: List<EventoPunteroWin>, dtSeg: Float) {
        val ahoraWall = relojWallMs()

        // Recuperación defensiva: si se perdió un UP/CANCEL de Windows, nunca dejar un pointerId trabado
        if (dedoActivoId != -1 && (ahoraWall - ultimoEventoWallMs) > TIMEOUT_PUNTERO_HUERFANO_MS) {
            finalizarSeguimiento(lanzarInercia = false, ahoraWall = ahoraWall)
        }

        if (bloqueadoPorOverlay) {
            if (dedoActivoId != -1 || inerciaObjetivo != ObjetivoScrollBiblioteca.NINGUNO) {
                resetear()
            }
            return
        }

        var deltaAcumGrid = 0f
        var deltaAcumSidebar = 0f
        var deltaAcumChips = 0f
        var finalizoEnEsteFrame = false

        for (ev in lote) {
            if (ev.tipo != TipoPunteroWin.TOUCH) continue

            when (ev.accion) {
                AccionPunteroWin.DOWN -> {
                    // Cualquier toque nuevo detiene la inercia inmediatamente
                    inerciaObjetivo = ObjetivoScrollBiblioteca.NINGUNO
                    inerciaVelocidadPxPorSeg = 0f

                    // Si el puntero previo llevaba demasiado sin moverse, reemplazarlo sin trabarse
                    if (dedoActivoId != -1 && (ahoraWall - ultimoEventoWallMs) > TIMEOUT_REEMPLAZO_DOWN_MS) {
                        finalizarSeguimiento(lanzarInercia = false, ahoraWall = ahoraWall)
                    }
                    if (dedoActivoId != -1) continue

                    val obj = resolverObjetivo(ev.xPx, ev.yPx)
                    if (obj == ObjetivoScrollBiblioteca.NINGUNO) continue

                    dedoActivoId = ev.pointerId
                    objetivoActivo = obj
                    origenX = ev.xPx
                    origenY = ev.yPx
                    prevX = ev.xPx
                    prevY = ev.yPx
                    prevTiempoEventoMs = ev.tiempoMs
                    ultimoEventoWallMs = ahoraWall
                    velocidadActivaPxPorSeg = 0f
                    arrastrandoNativo = false
                }

                AccionPunteroWin.MOVE -> {
                    if (ev.pointerId != dedoActivoId) continue
                    ultimoEventoWallMs = ahoraWall

                    // Si Compose ya tomó propiedad de este arrastre, no duplicar deltas desde PT_TOUCH
                    if (arrastrandoCompose) {
                        prevX = ev.xPx
                        prevY = ev.yPx
                        prevTiempoEventoMs = ev.tiempoMs
                        continue
                    }

                    val distTotal = hypot(ev.xPx - origenX, ev.yPx - origenY)
                    val eraArrastrando = arrastrandoNativo
                    if (!arrastrandoNativo && distTotal >= umbralArrastrePx) {
                        arrastrandoNativo = true
                    }

                    if (arrastrandoNativo) {
                        val deltaScroll = if (!eraArrastrando) {
                            // En el instante en que supera el umbral, aplicar el desplazamiento respecto al origen
                            if (objetivoActivo == ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL) {
                                -(ev.xPx - origenX)
                            } else {
                                -(ev.yPx - origenY)
                            }
                        } else {
                            if (objetivoActivo == ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL) {
                                -(ev.xPx - prevX)
                            } else {
                                -(ev.yPx - prevY)
                            }
                        }

                        if (abs(deltaScroll) > 0.05f) {
                            when (objetivoActivo) {
                                ObjetivoScrollBiblioteca.GRID_VERTICAL -> deltaAcumGrid += deltaScroll
                                ObjetivoScrollBiblioteca.SIDEBAR_VERTICAL -> deltaAcumSidebar += deltaScroll
                                ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL -> deltaAcumChips += deltaScroll
                                ObjetivoScrollBiblioteca.NINGUNO -> Unit
                            }
                            ultimoScrollNativoWallMs = ahoraWall
                        }

                        val dtMs = (ev.tiempoMs - prevTiempoEventoMs).coerceAtLeast(1L)
                        val dtS = dtMs / 1000f
                        if (dtS in 0.002f..0.09f) {
                            val paso = if (objetivoActivo == ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL) {
                                -(ev.xPx - prevX)
                            } else {
                                -(ev.yPx - prevY)
                            }
                            val v = (paso / dtS).coerceIn(-4200f, 4200f)
                            velocidadActivaPxPorSeg = velocidadActivaPxPorSeg * 0.4f + v * 0.6f
                        }
                    }

                    prevX = ev.xPx
                    prevY = ev.yPx
                    prevTiempoEventoMs = ev.tiempoMs
                }

                AccionPunteroWin.UP, AccionPunteroWin.CANCEL -> {
                    if (ev.pointerId != dedoActivoId) continue
                    // Volcar cualquier delta acumulado del mismo lote antes de lanzar inercia
                    if (abs(deltaAcumGrid) > 0.05f) {
                        despachar(ObjetivoScrollBiblioteca.GRID_VERTICAL, deltaAcumGrid)
                        deltaAcumGrid = 0f
                    }
                    if (abs(deltaAcumSidebar) > 0.05f) {
                        despachar(ObjetivoScrollBiblioteca.SIDEBAR_VERTICAL, deltaAcumSidebar)
                        deltaAcumSidebar = 0f
                    }
                    if (abs(deltaAcumChips) > 0.05f) {
                        despachar(ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL, deltaAcumChips)
                        deltaAcumChips = 0f
                    }
                    val pausaAntesDeSoltarMs = (ev.tiempoMs - prevTiempoEventoMs).coerceAtLeast(0L)
                    finalizarSeguimiento(
                        lanzarInercia = (ev.accion == AccionPunteroWin.UP && pausaAntesDeSoltarMs <= 120L),
                        ahoraWall = ahoraWall,
                    )
                    finalizoEnEsteFrame = true
                }

                else -> Unit
            }
        }

        if (abs(deltaAcumGrid) > 0.05f) despachar(ObjetivoScrollBiblioteca.GRID_VERTICAL, deltaAcumGrid)
        if (abs(deltaAcumSidebar) > 0.05f) despachar(ObjetivoScrollBiblioteca.SIDEBAR_VERTICAL, deltaAcumSidebar)
        if (abs(deltaAcumChips) > 0.05f) despachar(ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL, deltaAcumChips)

        // Avanzar inercia suave en frames posteriores a soltar el dedo
        if (!finalizoEnEsteFrame && dedoActivoId == -1 && inerciaObjetivo != ObjetivoScrollBiblioteca.NINGUNO && dtSeg in 0.0005f..0.1f) {
            if (abs(inerciaVelocidadPxPorSeg) > 28f * densidad) {
                val consumido = despachar(inerciaObjetivo, inerciaVelocidadPxPorSeg * dtSeg)
                if (abs(consumido) < 0.05f) {
                    inerciaObjetivo = ObjetivoScrollBiblioteca.NINGUNO
                    inerciaVelocidadPxPorSeg = 0f
                } else {
                    inerciaVelocidadPxPorSeg *= exp((-6.5f * dtSeg).toDouble()).toFloat()
                }
            } else {
                inerciaObjetivo = ObjetivoScrollBiblioteca.NINGUNO
                inerciaVelocidadPxPorSeg = 0f
            }
        }
    }

    private fun finalizarSeguimiento(lanzarInercia: Boolean, ahoraWall: Long) {
        if (arrastrandoNativo) {
            ultimoFinArrastreWallMs = ahoraWall
            ultimoScrollNativoWallMs = ahoraWall
            if (lanzarInercia && abs(velocidadActivaPxPorSeg) > 95f * densidad) {
                inerciaObjetivo = objetivoActivo
                inerciaVelocidadPxPorSeg = velocidadActivaPxPorSeg
            }
        }
        dedoActivoId = -1
        objetivoActivo = ObjetivoScrollBiblioteca.NINGUNO
        arrastrandoNativo = false
        velocidadActivaPxPorSeg = 0f
    }

    private fun resolverObjetivo(xPx: Float, yPx: Float): ObjetivoScrollBiblioteca {
        val pt = Offset(xPx, yPx)
        synchronized(zonasExcluidas) {
            for (rect in zonasExcluidas.values) {
                if (rect.contains(pt)) return ObjetivoScrollBiblioteca.NINGUNO
            }
        }
        if (zonaGrid?.contains(pt) == true) return ObjetivoScrollBiblioteca.GRID_VERTICAL
        if (zonaSidebar?.contains(pt) == true) return ObjetivoScrollBiblioteca.SIDEBAR_VERTICAL
        if (zonaChipsHorizontal?.contains(pt) == true) return ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL
        return ObjetivoScrollBiblioteca.NINGUNO
    }

    private fun despachar(objetivo: ObjetivoScrollBiblioteca, deltaPx: Float): Float = when (objetivo) {
        ObjetivoScrollBiblioteca.GRID_VERTICAL -> onDesplazarGridVertical?.invoke(deltaPx) ?: 0f
        ObjetivoScrollBiblioteca.SIDEBAR_VERTICAL -> onDesplazarSidebarVertical?.invoke(deltaPx) ?: 0f
        ObjetivoScrollBiblioteca.CHIPS_HORIZONTAL -> onDesplazarChipsHorizontal?.invoke(deltaPx) ?: 0f
        ObjetivoScrollBiblioteca.NINGUNO -> 0f
    }

    companion object {
        const val UMBRAL_ARRASTRE_DP = 8f
        const val VENTANA_DEDUP_NATIVO_MS = 150L
        const val VENTANA_SUPRESION_CLIC_MS = 420L
        const val TIMEOUT_REEMPLAZO_DOWN_MS = 450L
        const val TIMEOUT_PUNTERO_HUERFANO_MS = 1_600L
    }
}
