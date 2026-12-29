package com.conexion.apuntes.desktop.entrada

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Preferencia del usuario para el perfil ergonómico de Windows. */
enum class PreferenciaModoDispositivo(val codigo: String, val etiqueta: String) {
    AUTO("auto", "Auto"),
    TABLET_2EN1("tablet", "2-en-1"),
    ESCRITORIO("desktop", "Escritorio");

    companion object {
        fun desdeCodigo(codigo: String?): PreferenciaModoDispositivo =
            entries.firstOrNull { it.codigo.equals(codigo, ignoreCase = true) } ?: AUTO
    }
}

/** Perfil ergonómico actualmente activo en la interfaz y en el gestor de entrada. */
enum class ModoDispositivoActivo(val etiqueta: String) {
    TABLET_2EN1("Modo Tablet 2-en-1"),
    ESCRITORIO("Modo Escritorio"),
}

data class EstadoModoDispositivo(
    val preferencia: PreferenciaModoDispositivo,
    val slateModeSistema: Int,
    val tienePantallaTactilIntegrada: Boolean,
    val digitizerCaps: Int,
    val maxTouches: Int,
    val modoActivo: ModoDispositivoActivo,
) {
    val esTablet2en1: Boolean get() = modoActivo == ModoDispositivoActivo.TABLET_2EN1

    val descripcionSlateMode: String
        get() = when {
            !tienePantallaTactilIntegrada -> "PC sin táctil integrada (Slate=$slateModeSistema)"
            slateModeSistema == 0 -> "SlateMode=0 (Tablet / plegada 360°)"
            slateModeSistema == 1 -> "SlateMode=1 (Laptop desplegada)"
            else -> "SlateMode=$slateModeSistema (sin sensor)"
        }
}

/**
 * Detector de factor de forma Windows (`SM_DIGITIZER` + `SM_CONVERTIBLESLATEMODE` + override manual).
 *
 * - En PCs de escritorio sin pantalla táctil integrada, Windows puede devolver `SM_CONVERTIBLESLATEMODE = 0`;
 *   al comprobar `NID_INTEGRATED_TOUCH (0x01)` en `SM_DIGITIZER`, `Auto` resuelve correctamente a **Modo Escritorio**.
 * - En **Lenovo IdeaPad 5 2-en-1** (`tienePantallaTactilIntegrada == true`), doblar la bisagra 360° cambia
 *   `SM_CONVERTIBLESLATEMODE` de `1` a `0` y dispara `WM_SETTINGCHANGE("ConvertibleSlateMode")`,
 *   conmutando automáticamente entre **Modo Escritorio** y **Modo Tablet 2-en-1**.
 */
class DetectorModoDispositivo(
    private val proveedorSlateMode: () -> Int,
    private val proveedorTactilIntegrada: () -> Boolean = { false },
    private val proveedorDigitizerCaps: () -> Int = { 0 },
    private val proveedorMaxTouches: () -> Int = { 0 },
    preferenciaInicial: PreferenciaModoDispositivo = PreferenciaModoDispositivo.AUTO,
) {
    private val _estado = MutableStateFlow(construirEstado(preferenciaInicial))
    val estado: StateFlow<EstadoModoDispositivo> = _estado.asStateFlow()

    fun cambiarPreferencia(nueva: PreferenciaModoDispositivo) {
        _estado.value = construirEstado(nueva)
    }

    /** Reconsulta `SM_CONVERTIBLESLATEMODE` y `SM_DIGITIZER`. */
    fun refrescarDesdeSistema(): EstadoModoDispositivo {
        val nuevo = construirEstado(_estado.value.preferencia)
        _estado.value = nuevo
        return nuevo
    }

    private fun construirEstado(preferencia: PreferenciaModoDispositivo): EstadoModoDispositivo {
        val slate = proveedorSlateMode()
        val tactil = proveedorTactilIntegrada()
        val caps = proveedorDigitizerCaps()
        val touches = proveedorMaxTouches()
        return EstadoModoDispositivo(
            preferencia = preferencia,
            slateModeSistema = slate,
            tienePantallaTactilIntegrada = tactil,
            digitizerCaps = caps,
            maxTouches = touches,
            modoActivo = resolverModo(preferencia, slate, tactil),
        )
    }

    companion object {
        fun resolverModo(
            preferencia: PreferenciaModoDispositivo,
            slateModeSistema: Int,
            tienePantallaTactilIntegrada: Boolean,
        ): ModoDispositivoActivo = when (preferencia) {
            PreferenciaModoDispositivo.TABLET_2EN1 -> ModoDispositivoActivo.TABLET_2EN1
            PreferenciaModoDispositivo.ESCRITORIO -> ModoDispositivoActivo.ESCRITORIO
            PreferenciaModoDispositivo.AUTO ->
                if (tienePantallaTactilIntegrada && slateModeSistema == 0) {
                    ModoDispositivoActivo.TABLET_2EN1
                } else {
                    ModoDispositivoActivo.ESCRITORIO
                }
        }
    }
}
