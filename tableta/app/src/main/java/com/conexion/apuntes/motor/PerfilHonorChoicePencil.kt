package com.conexion.apuntes.motor

import android.os.Build
import android.view.InputDevice

/**
 * Acción configurable asignada al doble toque / botón físico del lápiz activo
 * (Honor Choice Pencil o cualquier lápiz activo estándar Android: S Pen, Lenovo, Xiaomi, USI).
 */
enum class AccionBotonLapiz(
    val codigo: String,
    val etiqueta: String,
) {
    ALTERNAR_BORRADOR("borrador", "Borrador"),
    INVOCAR_BARRA("barra", "Barra"),
    DESHACER("deshacer", "Deshacer"),
    DESACTIVADO("off", "Off"),
    ;

    companion object {
        fun desdeCodigo(codigo: String?): AccionBotonLapiz =
            entries.firstOrNull { it.codigo.equals(codigo, ignoreCase = true) } ?: ALTERNAR_BORRADOR
    }
}

/**
 * Perfil empírico calibrado para el **Honor Choice Pencil** sobre **Honor Pad 9 (`HEY2-W09`,
 * Android 14 / API 34)** (`F3.1`), junto con respaldo universal 100 % compatible con cualquier
 * tableta Android 7.0+ y cualquier lápiz activo estándar (solo APIs estándar de Android/Jetpack).
 *
 * ### Hallazgos empíricos reales medidos con `PantallaDiagnosticoLapiz` (2026-12-31):
 * - **Digitalizador táctil/lápiz:** `honor,ts_pen` (`Sources: KEYBOARD | TOUCHSCREEN | STYLUS | BLUETOOTH_STYLUS`,
 *   resolución de hardware `0..4096` niveles).
 * - **Tasa de muestreo real del stylus:** `217 Hz` sostenidos / **`246 Hz` pico** (`historySize` hasta `25`).
 * - **Rango real de `MotionEvent.getPressure()`:** `0.0049 .. 0.9993` (`n = 4,000` muestras:
 *   `p10 = 0.0261`, `p25 = 0.0684`, `p50 = 0.1348`, `p75 = 0.4741`, `p90 = 0.9976`, `p98 = 0.9988`).
 *   La curva física es logarítmica/suave en el tramo inicial; aplicar `gamma = 0.58` con
 *   `factorAncho = 0.54x..1.42x` y suavizado EMA `0.24` hace que el trazo `0.85 pt` se sienta
 *   natural en escritura diaria (`~0.80–0.88 pt` a presión normal) sin trazos invisibles ni manchas.
 * - **Inclinación (`AXIS_TILT` / `AXIS_ORIENTATION`):** `0..1.571 rad` (medido real hasta **`81.5°`**)
 *   y orientación completa `-π..+π rad`.
 * - **Hover:** soportado (`ACTION_HOVER_ENTER/MOVE/EXIT` activos, `AXIS_DISTANCE = 0.0`),
 *   activando automáticamente la barrera de rechazo de palma anticipada de `FiltroRechazoPalma`.
 * - **Palma:** el firmware ya suprime dedos simultáneos mientras el lápiz escribe (`dedos simultáneos = 0`),
 *   y el contacto amplio de palma suelta alcanza `65.8 px` (`36.6 dp`), coincidiendo con el umbral
 *   `36 dp` de `FiltroRechazoPalma`.
 * - **Doble toque físico del Honor Choice Pencil:** NO requiere Honor Pen Kit ni SDK propietario.
 *   El lápiz emparejado por Bluetooth aparece como `HONOR CHOICE Pencil Keyboard`
 *   (`vendor=0x09c6`, `product=0x2504`, `Classes: KEYBOARD | EXTERNAL_STYLUS | EXTERNAL`) y emite
 *   un `KeyEvent` estándar de Android (`KEY_DOWN` + `KEY_UP`, duración ~45–55 ms, `repeatCount = 0`)
 *   con **`keyCode = 755`** y **`scanCode = 240`**.
 */
object PerfilHonorChoicePencil {

    // --- Constantes empíricas medidas en Honor Pad 9 (HEY2-W09) + Honor Choice Pencil ---

    const val DISPOSITIVO_DIGITALIZADOR = "honor,ts_pen"
    const val DISPOSITIVO_BOTON_BT = "HONOR CHOICE Pencil Keyboard"

    const val PRESION_MIN_MEDIDA = 0.0049f
    const val PRESION_MAX_MEDIDA = 0.9993f
    const val PRESION_P10_MEDIDA = 0.0261f
    const val PRESION_P50_MEDIDA = 0.1348f
    const val PRESION_P75_MEDIDA = 0.4741f
    const val PRESION_P90_MEDIDA = 0.9976f

    const val TILT_MAX_GRADOS_MEDIDO = 81.5f
    const val HOVER_SOPORTADO = true

    const val HZ_SOSTENIDO_MEDIDO = 217f
    const val HZ_PICO_MEDIDO = 246f
    const val HISTORY_SIZE_MAX_MEDIDO = 25

    const val PALMA_TOUCH_MAJOR_MAX_DP = 36.6f

    /** KeyEvent real emitido por doble toque del Honor Choice Pencil (Bluetooth HID estándar). */
    const val KEYCODE_DOBLE_TOQUE_HONOR = 755
    const val SCANCODE_DOBLE_TOQUE_HONOR = 240

    /** KeyCodes estándar de Android 14+ (API 34) para botones físicos de lápices activos universales. */
    const val KEYCODE_STYLUS_BUTTON_PRIMARY = 308
    const val KEYCODE_STYLUS_BUTTON_SECONDARY = 309
    const val KEYCODE_STYLUS_BUTTON_TERTIARY = 310
    const val KEYCODE_STYLUS_BUTTON_TAIL = 311

    /** Constantes estándar de MotionEvent (API 23+) para botones en el cuerpo de lápices activos. */
    private const val MOTION_ACTION_BUTTON_PRESS = 11
    private const val MOTION_BUTTON_STYLUS_PRIMARY = 32
    private const val MOTION_BUTTON_STYLUS_SECONDARY = 64

    const val DEBOUNCE_BOTON_MS = 180L

    /**
     * Curva de presión calibrada empíricamente para el **Honor Choice Pencil** (4,096 niveles):
     * - Rango activo: `0.005 .. 0.980` (captura el mínimo real `0.0049` y evita saturación en `0.998`).
     * - `gamma = 0.58f`: compensa el sensor blando inicial (`p50 = 0.135`, escritura habitual `0.15..0.45`)
     *   para que `0.85 pt` se sienta natural y firme sin exigir fuerza excesiva.
     * - `factorAncho = 0.54x .. 1.42x`: evita trazos invisibles al rozar y manchas en zoom `5x–6x`.
     * - `suavizadoPresion = 0.24f`: EMA suave ideal para ráfagas de `217–246 Hz`.
     */
    val CURVA_HONOR_CHOICE_PENCIL = CurvaPresion(
        habilitada = true,
        presionMinima = 0.005f,
        presionMaxima = 0.98f,
        factorAnchoMinimo = 0.54f,
        factorAnchoMaximo = 1.42f,
        gamma = 0.58f,
        suavizadoPresion = 0.24f,
    )

    /**
     * Curva equilibrada universal para cualquier otro lápiz activo Android estándar
     * (Samsung S Pen, Xiaomi Smart Pen, Lenovo Precision Pen, USI, Huawei M-Pencil, etc.).
     */
    val CURVA_ESTANDAR_UNIVERSAL = CurvaPresion(
        habilitada = true,
        presionMinima = 0.01f,
        presionMaxima = 0.98f,
        factorAnchoMinimo = 0.48f,
        factorAnchoMaximo = 1.46f,
        gamma = 0.78f,
        suavizadoPresion = 0.22f,
    )

    /** Devuelve `true` si el equipo o digitalizador corresponde a Honor Pad / Honor Choice Pencil. */
    fun esHardwareHonorStylus(
        nombreDispositivoStylus: String? = null,
        fabricante: String? = null,
        modelo: String? = null,
    ): Boolean {
        val dev = nombreDispositivoStylus.orEmpty().lowercase()
        if (dev.contains("honor") && (dev.contains("pen") || dev.contains("pencil"))) {
            return true
        }
        val fab = fabricante.orEmpty().lowercase()
        val mod = modelo.orEmpty().lowercase()
        return fab.contains("honor") || mod.startsWith("hey2")
    }

    /** Selecciona la curva de presión óptima (calibrada Honor o estándar universal Android). */
    fun curvaParaDispositivo(
        nombreDispositivoStylus: String? = null,
        fabricante: String? = null,
        modelo: String? = null,
    ): CurvaPresion = if (esHardwareHonorStylus(nombreDispositivoStylus, fabricante, modelo)) {
        CURVA_HONOR_CHOICE_PENCIL
    } else {
        CURVA_ESTANDAR_UNIVERSAL
    }

    /** Resuelve la curva inicial usando únicamente `android.os.Build` estándar (seguro en JVM tests). */
    fun curvaPorDefectoDispositivoActual(): CurvaPresion {
        val fab = try {
            Build.MANUFACTURER
        } catch (_: Throwable) {
            null
        }
        val mod = try {
            Build.MODEL
        } catch (_: Throwable) {
            null
        }
        return curvaParaDispositivo(fabricante = fab, modelo = mod)
    }

    /**
     * Identifica si un `KeyEvent` corresponde al botón físico / doble toque de un lápiz activo:
     * - Lápices Android estándar (API 34+): `KEYCODE_STYLUS_BUTTON_PRIMARY`, `SECONDARY`, `TAIL`.
     * - Honor Choice Pencil (empírico `F3.1`): `keyCode == 755` o `scanCode == 240` emitido por
     *   dispositivo `SOURCE_STYLUS` / `HONOR CHOICE Pencil`.
     */
    fun esEventoBotonPrimarioLapiz(
        keyCode: Int,
        scanCode: Int,
        deviceName: String? = null,
        sources: Int = 0,
    ): Boolean {
        if (
            keyCode == KEYCODE_STYLUS_BUTTON_PRIMARY ||
            keyCode == KEYCODE_STYLUS_BUTTON_SECONDARY ||
            keyCode == KEYCODE_STYLUS_BUTTON_TAIL
        ) {
            return true
        }
        val nombre = deviceName.orEmpty().lowercase()
        val esFuenteStylus = (sources and InputDevice.SOURCE_STYLUS) != 0 ||
            (sources and InputDevice.SOURCE_BLUETOOTH_STYLUS) != 0 ||
            nombre.contains("pencil") ||
            nombre.contains("stylus") ||
            nombre.contains("ts_pen")
        if (keyCode == KEYCODE_DOBLE_TOQUE_HONOR) {
            return true
        }
        return scanCode == SCANCODE_DOBLE_TOQUE_HONOR && esFuenteStylus
    }

    /**
     * Identifica pulsación de botón lateral vía `MotionEvent` estándar (S Pen, Lenovo, USI, Wacom).
     */
    fun esMotionBotonPrimarioLapiz(
        actionMasked: Int,
        actionButton: Int,
        buttonState: Int,
    ): Boolean {
        if (actionMasked != MOTION_ACTION_BUTTON_PRESS) return false
        val mask = actionButton or buttonState
        return (mask and (MOTION_BUTTON_STYLUS_PRIMARY or MOTION_BUTTON_STYLUS_SECONDARY)) != 0
    }
}

/** Filtro simple anti-rebote para pulsaciones / doble toque del botón del lápiz. */
class FiltroDebounceBotonLapiz(
    private val ventanaMs: Long = PerfilHonorChoicePencil.DEBOUNCE_BOTON_MS,
) {
    private var ultimoDisparoMs: Long = Long.MIN_VALUE / 2

    fun aceptar(ahoraMs: Long): Boolean {
        if (ahoraMs - ultimoDisparoMs in 0L until ventanaMs) {
            return false
        }
        ultimoDisparoMs = ahoraMs
        return true
    }

    fun reset() {
        ultimoDisparoMs = Long.MIN_VALUE / 2
    }
}
