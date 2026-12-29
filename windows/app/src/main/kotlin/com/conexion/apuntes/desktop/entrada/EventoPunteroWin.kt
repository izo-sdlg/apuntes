package com.conexion.apuntes.desktop.entrada

/** Tipo físico del puntero entregado por Windows Ink (`WM_POINTER` / `GetPointerType`). */
enum class TipoPunteroWin(val codigo: Int, val etiqueta: String) {
    DESCONOCIDO(0, "DESCONOCIDO"),
    PEN(1, "PEN"),
    TOUCH(2, "TOUCH"),
    MOUSE(3, "MOUSE"),
    TOUCHPAD(4, "TOUCHPAD");

    companion object {
        fun desdeCodigo(codigo: Int): TipoPunteroWin =
            entries.firstOrNull { it.codigo == codigo } ?: DESCONOCIDO
    }
}

/** Acción del evento de puntero en coordenadas cliente físicas de la ventana Windows. */
enum class AccionPunteroWin(val codigo: Int, val etiqueta: String) {
    HOVER_ENTER(0, "HOVER_ENTER"),
    HOVER_MOVE(1, "HOVER_MOVE"),
    DOWN(2, "DOWN"),
    MOVE(3, "MOVE"),
    UP(4, "UP"),
    CANCEL(5, "CANCEL"),
    HOVER_LEAVE(6, "HOVER_LEAVE");

    companion object {
        fun desdeCodigo(codigo: Int): AccionPunteroWin =
            entries.firstOrNull { it.codigo == codigo } ?: MOVE
    }
}

/**
 * Evento de puntero crudo proveniente de `apuntes_winink.dll` (`WM_POINTER*`).
 *
 * Conserva tanto los campos interpretados (`presion`, `tiltX/Y`, `botonBarril`,
 * `botonSecundario`, `borradorInvertido`, `contactoAnchoPx/AltoPx`) como las máscaras
 * hexadecimales crudas de Win32 (`penFlagsCrudo`, `penMaskCrudo`, `pointerFlagsCrudo`)
 * para calibrar exactamente cualquier lápiz activo (Lenovo Precision Pen 2 / AES / MPP / WGP)
 * o tableta gráfica USB.
 */
data class EventoPunteroWin(
    val pointerId: Int,
    val tipo: TipoPunteroWin,
    val accion: AccionPunteroWin,
    val xPx: Float,
    val yPx: Float,
    val presion: Float,
    val tiltX: Float,
    val tiltY: Float,
    val botonBarril: Boolean,
    val botonSecundario: Boolean,
    val borradorInvertido: Boolean,
    val enContacto: Boolean,
    val tienePresion: Boolean,
    val tieneTilt: Boolean,
    val esSubpixelHimetric: Boolean,
    val contactoAnchoPx: Float,
    val contactoAltoPx: Float,
    val penFlagsCrudo: Int,
    val penMaskCrudo: Int,
    val pointerFlagsCrudo: Int,
    val tiempoMs: Long,
    val esHistorico: Boolean,
) {
    /** Eje mayor del área de contacto táctil (`rcContact`) para `FiltroRechazoPalma`. */
    val contactoMayorPx: Float
        get() = maxOf(contactoAnchoPx, contactoAltoPx)

    val esLapiz: Boolean
        get() = tipo == TipoPunteroWin.PEN

    val esTactil: Boolean
        get() = tipo == TipoPunteroWin.TOUCH

    companion object {
        internal const val INTS_POR_EVENTO = 8
        internal const val FLOATS_POR_EVENTO = 7
        internal const val LONGS_POR_EVENTO = 1

        internal const val FLAG_BOTON_BARRIL = 1 shl 0
        internal const val FLAG_BOTON_SECUNDARIO = 1 shl 1
        internal const val FLAG_BORRADOR_INV = 1 shl 2
        internal const val FLAG_EN_CONTACTO = 1 shl 3
        internal const val FLAG_TIENE_PRESION = 1 shl 4
        internal const val FLAG_TIENE_TILT = 1 shl 5
        internal const val FLAG_SUBPIXEL_HIMETRIC = 1 shl 6
    }
}
