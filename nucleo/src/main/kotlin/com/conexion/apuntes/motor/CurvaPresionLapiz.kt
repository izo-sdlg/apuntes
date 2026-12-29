package com.conexion.apuntes.motor

import kotlin.math.pow

/**
 * Perfil de respuesta a la presión e inclinación de un lápiz digital (`nucleo/` JVM puro).
 *
 * Permite mantener curvas calibradas independientes para:
 * - **PC + Tableta gráfica USB** (`PERFIL_TABLETA_GRAFICA`, calibrado empíricamente en `W2.4`:
 *   `0.003..1.000`, `334 Hz`, `HIMETRIC` 100%, `tiltX -24°..+60°`, `tiltY -29°..+34°`).
 * - **Lenovo IdeaPad 5 2-en-1** (`PERFIL_2EN1`, calibrado empíricamente en `W2.4`).
 * - **Respaldo sin presión / mouse** (`PERFIL_CONSTANTE`).
 */
data class PerfilPresionLapiz(
    val nombre: String,
    /** Presión mínima real reportada al apoyar suavemente la punta (se remapea a 0.0). */
    val presionMin: Float,
    /** Presión máxima cómoda reportada al presionar fuerte (se remapea a 1.0). */
    val presionMax: Float,
    /** Exponente gamma de sensibilidad (`< 1.0` más blando/rápido, `> 1.0` más firme). */
    val gamma: Float,
    /** Multiplicador mínimo de grosor respecto a `anchoBase` (evita trazos invisibles al rozar). */
    val factorGrosorMin: Float,
    /** Multiplicador máximo de grosor respecto a `anchoBase` (compatible 1:1 con Xournal++). */
    val factorGrosorMax: Float,
    /** Suavizado EMA exponencial entre muestras consecutivas (`0f` = sin filtro, `0.35f` = suave). */
    val suavizadoPresion: Float = 0.25f,
) {
    init {
        require(presionMax > presionMin) { "presionMax debe ser mayor que presionMin" }
        require(gamma > 0f && gamma.isFinite()) { "gamma debe ser positivo" }
        require(factorGrosorMin > 0f && factorGrosorMax >= factorGrosorMin) {
            "rango de factor de grosor inválido: $factorGrosorMin..$factorGrosorMax"
        }
    }

    /** Normaliza la presión cruda `[0..1]` a `[0..1]` aplicando rango real + curva gamma. */
    fun normalizarPresion(presionCruda: Float): Float {
        if (!presionCruda.isFinite()) return 0.5f
        val lineal = ((presionCruda - presionMin) / (presionMax - presionMin)).coerceIn(0f, 1f)
        return lineal.toDouble().pow(gamma.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /** Calcula el grosor final en `pt` para almacenar en `<stroke width="base w1 w2 ...">`. */
    fun calcularAnchoPt(anchoBasePt: Float, presionCruda: Float, usarPresion: Boolean = true): Float {
        if (!usarPresion) return anchoBasePt
        val pNorm = normalizarPresion(presionCruda)
        val factor = factorGrosorMin + (factorGrosorMax - factorGrosorMin) * pNorm
        return (anchoBasePt * factor).coerceAtLeast(0.12f)
    }

    /** Filtra cambios bruscos de presión entre muestras consecutivas de 120–334 Hz. */
    fun suavizar(presionPrevia: Float, presionNueva: Float): Float {
        val alpha = (1f - suavizadoPresion.coerceIn(0f, 0.9f))
        return presionPrevia + alpha * (presionNueva - presionPrevia)
    }
}

/**
 * Perfiles calibrados de presión compartidos entre Windows y Android (`nucleo/`).
 */
object CurvaPresionLapiz {
    /**
     * Calibrado empíricamente en `W2.4` sobre PC Windows 11 + tableta gráfica USB:
     * - Rango real medido: `0.003 .. 1.000` (100% HIMETRIC, pico `334 Hz`).
     * - Inclinación real medida: `tiltX -24°..+60°`, `tiltY -29°..+34°`.
     * - `gamma = 0.92f` entrega escritura natural de apuntes sin exigir fuerza excesiva.
     */
    val PERFIL_TABLETA_GRAFICA = PerfilPresionLapiz(
        nombre = "perfil_tableta_grafica",
        presionMin = 0.005f,
        presionMax = 0.96f,
        gamma = 0.92f,
        factorGrosorMin = 0.42f,
        factorGrosorMax = 1.48f,
        suavizadoPresion = 0.25f,
    )

    /**
     * Calibrado empíricamente en `W2.4` sobre **Lenovo IdeaPad 5 2-en-1** (Windows 11, 125% DPI):
     * - Rango real medido: `0.001 .. 1.000` (4,096 niveles, 100% HIMETRIC, pico `459 Hz`).
     * - Inclinación real medida: `tiltX -33°..+62°`, `tiltY -56°..+57°`.
     * - `gamma = 0.90f` + suavizado `0.26f` para trazos ultra fluidos a 459 Hz sin fatiga.
     */
    val PERFIL_2EN1 = PerfilPresionLapiz(
        nombre = "perfil_2en1",
        presionMin = 0.002f,
        presionMax = 0.96f,
        gamma = 0.90f,
        factorGrosorMin = 0.44f,
        factorGrosorMax = 1.46f,
        suavizadoPresion = 0.26f,
    )

    /** Respaldo determinista para mouse o tabletas sin presión Windows Ink. */
    val PERFIL_CONSTANTE = PerfilPresionLapiz(
        nombre = "perfil_constante",
        presionMin = 0f,
        presionMax = 1f,
        gamma = 1f,
        factorGrosorMin = 1f,
        factorGrosorMax = 1f,
        suavizadoPresion = 0f,
    )
}
