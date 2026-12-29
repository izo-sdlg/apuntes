package com.conexion.apuntes.motor

/**
 * Filtro puro de rechazo de palma (100% JVM, compartido entre Android y Windows 2-en-1).
 *
 * Combina 4 barreras complementarias al rechazo nativo del sistema operativo:
 * 1. Prioridad absoluta al lápiz físico (`TOOL_TYPE_STYLUS` / `TOOL_TYPE_ERASER`, valores idénticos a Android `MotionEvent`).
 * 2. Bloqueo por `pointerId` de cualquier dedo/palma que estuviera apoyado mientras el lápiz
 *    tocó la pantalla (sigue ignorado hasta que ese puntero se levanta por completo).
 * 3. Ventana de rechazo durante hover del lápiz (`250 ms` desde el último hover del stylus).
 * 4. Descarte por tamaño de contacto amplio (`touchMajor >= 36 dp` / `rcContact` ancho -> palma).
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
        toolType == TOOL_TYPE_STYLUS || toolType == TOOL_TYPE_ERASER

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
     * Evalúa si un contacto táctil debe rechazarse como palma accidental.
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
        const val TOOL_TYPE_FINGER = 1
        const val TOOL_TYPE_STYLUS = 2
        const val TOOL_TYPE_MOUSE = 3
        const val TOOL_TYPE_ERASER = 4

        const val UMBRAL_PALMA_TOUCH_MAJOR_DP = 36f
        const val VENTANA_HOVER_RECHAZO_MS = 250L
        const val VENTANA_GRACIA_POST_STYLUS_MS = 160L
    }
}
