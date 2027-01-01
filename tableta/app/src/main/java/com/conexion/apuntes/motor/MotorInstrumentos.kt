package com.conexion.apuntes.motor

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.conexion.apuntes.documento.ConstantesXopp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

/** Instrumentos geométricos directos 1:1 con Xournal++ 1.3.8 y `diseno/ESPECIFICACION_DISENO.md` §2.5. */
enum class InstrumentoGeometrico(val etiqueta: String) {
    NINGUNO("Ninguno"),
    REGLA("Regla"),
    ESCUADRA("Escuadra"),
    COMPAS("Compás"),
}

/** Zona de manipulación directa sobre el instrumento (CERO barras externas). */
enum class AccionInstrumento {
    NINGUNA,
    CERRAR,
    MOVER,
    ROTAR,
    ALARGAR_IZQ,
    ALARGAR_DER,
    ESCALAR,
    RADIO,
}

/** Tipo de enganche magnético activo durante un trazo guiado por instrumento. */
enum class ModoImanTrazo {
    NINGUNO,
    REGLA_SUP,
    REGLA_INF,
    ESCUADRA_HIPOTENUSA,
    ESCUADRA_CATETO_IZQ,
    ESCUADRA_CATETO_DER,
    ESCUADRA_RADIAL_90,
    COMPAS_ARO,
}

data class EstadoReglaPt(
    val cxPt: Float = 297.6f,
    val cyPt: Float = 320f,
    val anguloGrados: Float = 0f,
    val largoPt: Float = 283.465f, // 10.0 cm exactos
    val altoPt: Float = 28f,
)

data class EstadoEscuadraPt(
    val cxPt: Float = 297.6f,
    val cyPt: Float = 290f,
    val anguloGrados: Float = 0f,
    val basePt: Float = 226.77f, // 8.0 cm exactos
    val altoPt: Float = 113.385f, // 4.0 cm exactos (45°-45°-90°)
)

data class EstadoCompasPt(
    val cxPt: Float = 297.6f,
    val cyPt: Float = 340f,
    val radioPt: Float = 70.866f, // 2.5 cm exactos
    val anguloManijaGrados: Float = -28f,
)

/** Píldora de medición en vivo (`4.2 cm`, `3.5 cm · 90°` o `180°`) durante trazado imantado. */
data class MedidaEnVivoInstrumento(
    val docXPt: Float,
    val docYPt: Float,
    val texto: String,
)

/** Resultado de ajustar un punto de dibujo contra el instrumento activo. */
data class PuntoImantado(
    val docXPt: Float,
    val docYPt: Float,
    val modo: ModoImanTrazo = ModoImanTrazo.NINGUNO,
)

/** Geometría local compartida entre hit-test y renderizador para la Regla recta. */
internal data class GeometriaReglaPt(
    val halfLPt: Float,
    val halfHPt: Float,
    val knobCerrarXPt: Float,
    val knobRotarXPt: Float,
    val radioCerrarVisualPt: Float,
    val radioRotarVisualPt: Float,
    val hitCerrarPt: Float,
    val hitRotarPt: Float,
    val hitExtremoPt: Float,
    val insetBordeDibujoPt: Float,
)

/** Geometría local compartida entre hit-test y renderizador para la Escuadra. */
internal data class GeometriaEscuadraPt(
    val halfBPt: Float,
    val altoPt: Float,
    val knobCerrarXPt: Float,
    val knobCerrarYPt: Float,
    val knobRotarXPt: Float,
    val knobRotarYPt: Float,
    val knobEscalarYPt: Float,
    val radioCerrarVisualPt: Float,
    val radioRotarVisualPt: Float,
    val radioEscalarVisualPt: Float,
    val hitCerrarPt: Float,
    val hitRotarPt: Float,
    val hitEscalarPt: Float,
    val insetBordeDibujoPt: Float,
)

/** Geometría compartida entre hit-test y renderizador para el Compás. */
internal data class GeometriaCompasPt(
    val hxPt: Float,
    val hyPt: Float,
    val cerrarXPt: Float,
    val cerrarYPt: Float,
    val cosA: Float,
    val sinA: Float,
    val radioPinVisualPt: Float,
    val radioManijaVisualPt: Float,
    val radioCerrarVisualPt: Float,
    val hitPinPt: Float,
    val hitManijaPt: Float,
    val hitCerrarPt: Float,
)

/**
 * Motor puro de Instrumentos Geométricos Directos (`F4.1`) — 100 % testeable en JVM sin dependencias
 * Android en su estado ni en su lógica matemática, fiel 1:1 a Xournal++ 1.3.8,
 * `diseno/ESPECIFICACION_DISENO.md` §2.5 y `diseno/maqueta_papel_calmo.html`:
 *
 * - **Regla recta (`StraightRuler`):** cuerpo traslada; manija circular `↻` (`23 dp` a `42 dp` del borde
 *   derecho) gira alrededor del centro con imán `±3.8°` cada `15°`; extremos `|` alargan/acortan;
 *   botón `×` cierra; lápiz a `< 18 dp` del filo sup/inf traza recta exacta + píldora `X.X cm`.
 * - **Escuadra (`Setsquare`):** cuerpo traslada; manija `↻` rota alrededor del `0`; vértice inferior `↕`
 *   escala manteniendo proporción `base = 2·alto` (`45°–45°–90°`); botón `×` cierra; hipotenusa y catetos
 *   imantan rectas + guía radial `90°` (`createRadialStroke`) desde el origen `0`.
 * - **Compás (`Compass`):** pin central `⊕` mueve; manija azul `↔` cambia radio en vivo (`r X.X cm`);
 *   botón `×` cierra; lápiz a `< 22 dp` del aro punteado traza arcos y círculos exactos (`createOutlineStroke`)
 *   con píldora en grados (`1°..360°`).
 * - **Multitáctil 2 dedos:** traslada, rota (con imán `15°`) y redimensiona/escala simultáneamente
 *   cualquier instrumento con 2 dedos mientras el lápiz queda libre para trazar.
 */
class MotorInstrumentos {

    @Volatile
    var instrumentoActivo: InstrumentoGeometrico = InstrumentoGeometrico.NINGUNO
        private set

    @Volatile
    var imanCuadricula: Boolean = false

    @Volatile
    var imanAngulos: Boolean = true

    @Volatile
    var regla: EstadoReglaPt = EstadoReglaPt()
        private set

    @Volatile
    var escuadra: EstadoEscuadraPt = EstadoEscuadraPt()
        private set

    @Volatile
    var compas: EstadoCompasPt = EstadoCompasPt()
        private set

    @Volatile
    var medidaEnVivo: MedidaEnVivoInstrumento? = null
        private set

    /**
     * Función opcional para ajustar un punto en coordenadas de documento `pt` a la cuadrícula
     * local de la página correspondiente (evita desfases en página 2+ por `ESPACIADO_PAGINAS_PT`).
     */
    var ajustarACuadriculaDocPt: ((docXPt: Float, docYPt: Float) -> Pair<Float, Float>)? = null

    // Estado de arrastre directo (1 dedo o lápiz sobre manijas/cuerpo)
    private var accionActiva: AccionInstrumento = AccionInstrumento.NINGUNA
    private var dragOffsetXPt: Float = 0f
    private var dragOffsetYPt: Float = 0f
    private var anguloInicioOffset: Float = 0f

    // Estado de manipulación multitáctil simultánea (2 dedos)
    private var multitouchActivo: Boolean = false
    private var mtMid0XPt: Float = 0f
    private var mtMid0YPt: Float = 0f
    private var mtDist0Pt: Float = 1f
    private var mtAng0Rad: Double = 0.0
    private var mtEscalaDesbloqueada: Boolean = false
    private var mtReglaInicial: EstadoReglaPt = EstadoReglaPt()
    private var mtEscuadraInicial: EstadoEscuadraPt = EstadoEscuadraPt()
    private var mtCompasInicial: EstadoCompasPt = EstadoCompasPt()

    // Estado de trazado guiado en curso
    var modoTrazoGuiado: ModoImanTrazo = ModoImanTrazo.NINGUNO
        private set
    private var inicioGuiadoDocX: Float = 0f
    private var inicioGuiadoDocY: Float = 0f
    private var escuadraCandidatoRadial90: Boolean = false
    private var escuadraInicioLocalX: Float = 0f
    private var escuadraInicioLocalY: Float = 0f
    private var compasAnguloPrevRad: Double = 0.0
    private var compasBarridoTotalRad: Double = 0.0

    val estaManipulando: Boolean get() = accionActiva != AccionInstrumento.NINGUNA || multitouchActivo
    val estaManipulandoMultitouch: Boolean get() = multitouchActivo

    val esTrazoLineaRectaGuiada: Boolean
        get() = modoTrazoGuiado in setOf(
            ModoImanTrazo.REGLA_SUP,
            ModoImanTrazo.REGLA_INF,
            ModoImanTrazo.ESCUADRA_HIPOTENUSA,
            ModoImanTrazo.ESCUADRA_CATETO_IZQ,
            ModoImanTrazo.ESCUADRA_CATETO_DER,
            ModoImanTrazo.ESCUADRA_RADIAL_90,
        )

    fun inicioLineaRectaDocPt(): Pair<Float, Float> = inicioGuiadoDocX to inicioGuiadoDocY

    /**
     * Activa o desactiva un instrumento. Si se proporcionan [anchoVisiblePt] y [altoVisiblePt],
     * dimensiona el instrumento de forma proporcional al viewport actual (funciona perfecto tanto
     * a zoom `1.2x` como al `5x` habitual de escritura) conservando escala real en `cm`.
     */
    fun seleccionarInstrumento(
        instrumento: InstrumentoGeometrico,
        centroDocXPt: Float? = null,
        centroDocYPt: Float? = null,
        anchoVisiblePt: Float? = null,
        altoVisiblePt: Float? = null,
        alternarSiMismo: Boolean = true,
    ) {
        val nuevo = if (alternarSiMismo && instrumento != InstrumentoGeometrico.NINGUNO && instrumentoActivo == instrumento) {
            InstrumentoGeometrico.NINGUNO
        } else {
            instrumento
        }
        instrumentoActivo = nuevo
        accionActiva = AccionInstrumento.NINGUNA
        multitouchActivo = false
        limpiarTrazoGuiado()

        if (nuevo != InstrumentoGeometrico.NINGUNO && centroDocXPt != null && centroDocYPt != null) {
            posicionarEnViewport(nuevo, centroDocXPt, centroDocYPt, anchoVisiblePt, altoVisiblePt)
        }
    }

    /** Re-centra el instrumento actualmente activo dentro del viewport visible (ej. al cambiar documento). */
    fun recentrarSiActivo(
        centroDocXPt: Float,
        centroDocYPt: Float,
        anchoVisiblePt: Float? = null,
        altoVisiblePt: Float? = null,
    ) {
        val activo = instrumentoActivo
        if (activo == InstrumentoGeometrico.NINGUNO) return
        posicionarEnViewport(activo, centroDocXPt, centroDocYPt, anchoVisiblePt, altoVisiblePt)
    }

    private fun posicionarEnViewport(
        inst: InstrumentoGeometrico,
        centroDocXPt: Float,
        centroDocYPt: Float,
        anchoVisiblePt: Float?,
        altoVisiblePt: Float?,
    ) {
        val menorVis = if (anchoVisiblePt != null && altoVisiblePt != null) {
            min(anchoVisiblePt, altoVisiblePt)
        } else {
            null
        }
        when (inst) {
            InstrumentoGeometrico.REGLA -> {
                val largo = if (anchoVisiblePt != null) {
                    (anchoVisiblePt * 0.48f).coerceIn(MIN_LARGO_REGLA_PT, 340f)
                } else {
                    regla.largoPt
                }
                val alto = if (menorVis != null) {
                    (menorVis * 0.072f).coerceIn(7f, 32f)
                } else {
                    regla.altoPt
                }
                regla = regla.copy(
                    cxPt = centroDocXPt,
                    cyPt = centroDocYPt,
                    largoPt = largo,
                    altoPt = alto,
                )
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val alto = if (menorVis != null) {
                    (menorVis * 0.28f).coerceIn(MIN_ALTO_ESCUADRA_PT, 130f)
                } else {
                    escuadra.altoPt
                }
                escuadra = escuadra.copy(
                    cxPt = centroDocXPt,
                    cyPt = centroDocYPt - alto * 0.35f,
                    altoPt = alto,
                    basePt = alto * 2f,
                )
            }

            InstrumentoGeometrico.COMPAS -> {
                val radio = if (menorVis != null) {
                    (menorVis * 0.20f).coerceIn(14f, 96f)
                } else {
                    compas.radioPt
                }
                compas = compas.copy(
                    cxPt = centroDocXPt,
                    cyPt = centroDocYPt,
                    radioPt = radio,
                )
            }

            InstrumentoGeometrico.NINGUNO -> Unit
        }
    }

    fun quitarInstrumento() {
        instrumentoActivo = InstrumentoGeometrico.NINGUNO
        accionActiva = AccionInstrumento.NINGUNA
        multitouchActivo = false
        limpiarTrazoGuiado()
    }

    fun limpiarTrazoGuiado() {
        modoTrazoGuiado = ModoImanTrazo.NINGUNO
        escuadraCandidatoRadial90 = false
        medidaEnVivo = null
    }

    // --- Geometría compartida hit-test <-> renderizado ---

    internal fun geometriaRegla(r: EstadoReglaPt, pxPorPt: Float, densidad: Float): GeometriaReglaPt {
        val ptPerDp = ptPorDp(pxPorPt, densidad)
        val halfL = r.largoPt * 0.5f
        val halfH = r.altoPt * 0.5f
        val radioRotarVis = min(11.5f * ptPerDp, halfH * 0.44f)
        val radioCerrarVis = min(9.5f * ptPerDp, halfH * 0.38f)
        val offRotar = min(42f * ptPerDp, halfL * 0.42f)
        val offCerrar = min(28f * ptPerDp, halfL * 0.42f)
        return GeometriaReglaPt(
            halfLPt = halfL,
            halfHPt = halfH,
            knobCerrarXPt = -halfL + offCerrar,
            knobRotarXPt = halfL - offRotar,
            radioCerrarVisualPt = radioCerrarVis,
            radioRotarVisualPt = radioRotarVis,
            hitCerrarPt = max(radioCerrarVis * 1.45f, 15f * ptPerDp).coerceAtMost(halfL * 0.28f),
            hitRotarPt = max(radioRotarVis * 1.55f, 18f * ptPerDp).coerceAtMost(halfL * 0.30f),
            hitExtremoPt = (16f * ptPerDp).coerceAtMost(halfL * 0.22f),
            insetBordeDibujoPt = (5f * ptPerDp).coerceAtMost(halfH * 0.32f),
        )
    }

    internal fun geometriaEscuadra(s: EstadoEscuadraPt, pxPorPt: Float, densidad: Float): GeometriaEscuadraPt {
        val ptPerDp = ptPorDp(pxPorPt, densidad)
        val halfB = s.basePt * 0.5f
        val knobY = s.altoPt * 0.36f
        val radioRotarVis = min(11.5f * ptPerDp, s.altoPt * 0.14f)
        val radioCerrarVis = min(9.5f * ptPerDp, s.altoPt * 0.12f)
        val radioEscalarVis = min(9.0f * ptPerDp, s.altoPt * 0.12f)
        val offEscalar = min(16f * ptPerDp, s.altoPt * 0.22f)
        return GeometriaEscuadraPt(
            halfBPt = halfB,
            altoPt = s.altoPt,
            knobCerrarXPt = -s.basePt * 0.22f,
            knobCerrarYPt = knobY,
            knobRotarXPt = s.basePt * 0.22f,
            knobRotarYPt = knobY,
            knobEscalarYPt = s.altoPt - offEscalar,
            radioCerrarVisualPt = radioCerrarVis,
            radioRotarVisualPt = radioRotarVis,
            radioEscalarVisualPt = radioEscalarVis,
            hitCerrarPt = max(radioCerrarVis * 1.45f, 15f * ptPerDp).coerceAtMost(s.altoPt * 0.22f),
            hitRotarPt = max(radioRotarVis * 1.55f, 18f * ptPerDp).coerceAtMost(s.altoPt * 0.24f),
            hitEscalarPt = max(radioEscalarVis * 1.65f, 18f * ptPerDp).coerceAtMost(s.altoPt * 0.25f),
            insetBordeDibujoPt = (5f * ptPerDp).coerceAtMost(s.altoPt * 0.10f),
        )
    }

    internal fun geometriaCompas(c: EstadoCompasPt, pxPorPt: Float, densidad: Float): GeometriaCompasPt {
        val ptPerDp = ptPorDp(pxPorPt, densidad)
        val rad = Math.toRadians(c.anguloManijaGrados.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val hx = c.cxPt + cosA * c.radioPt
        val hy = c.cyPt + sinA * c.radioPt
        val distCerrar = min(28f * ptPerDp, max(15f * ptPerDp, c.radioPt * 0.65f))
        val radioPinVis = min(8.5f * ptPerDp, c.radioPt * 0.28f)
        val radioManijaVis = min(10.0f * ptPerDp, c.radioPt * 0.34f)
        val radioCerrarVis = min(9.5f * ptPerDp, c.radioPt * 0.28f)
        return GeometriaCompasPt(
            hxPt = hx,
            hyPt = hy,
            cerrarXPt = c.cxPt - cosA * distCerrar,
            cerrarYPt = c.cyPt - sinA * distCerrar,
            cosA = cosA,
            sinA = sinA,
            radioPinVisualPt = radioPinVis,
            radioManijaVisualPt = radioManijaVis,
            radioCerrarVisualPt = radioCerrarVis,
            hitPinPt = max(radioPinVis * 1.8f, 18f * ptPerDp).coerceAtMost(c.radioPt * 0.45f),
            hitManijaPt = max(radioManijaVis * 1.7f, 19f * ptPerDp),
            hitCerrarPt = max(radioCerrarVis * 1.45f, 15f * ptPerDp).coerceAtMost(distCerrar * 0.65f),
        )
    }

    // --- Hit-testing y manipulación directa de 1 puntero (lápiz o 1 dedo) ---

    fun hitTest(docXPt: Float, docYPt: Float, pxPorPt: Float, densidad: Float = 1.8f): AccionInstrumento {
        if (instrumentoActivo == InstrumentoGeometrico.NINGUNO) return AccionInstrumento.NINGUNA

        return when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> {
                val r = regla
                val g = geometriaRegla(r, pxPorPt, densidad)
                val (lx, ly) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                if (hypot(lx - g.knobCerrarXPt, ly) <= g.hitCerrarPt) return AccionInstrumento.CERRAR
                if (hypot(lx - g.knobRotarXPt, ly) <= g.hitRotarPt) return AccionInstrumento.ROTAR
                if (abs(lx - g.halfLPt) <= g.hitExtremoPt && abs(ly) <= g.halfHPt * 1.05f) {
                    return AccionInstrumento.ALARGAR_DER
                }
                if (abs(lx + g.halfLPt) <= g.hitExtremoPt && abs(ly) <= g.halfHPt * 1.05f) {
                    return AccionInstrumento.ALARGAR_IZQ
                }
                if (
                    abs(lx) <= g.halfLPt - g.insetBordeDibujoPt &&
                    abs(ly) <= g.halfHPt - g.insetBordeDibujoPt
                ) {
                    return AccionInstrumento.MOVER
                }
                AccionInstrumento.NINGUNA
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val s = escuadra
                val g = geometriaEscuadra(s, pxPorPt, densidad)
                val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                if (hypot(lx - g.knobCerrarXPt, ly - g.knobCerrarYPt) <= g.hitCerrarPt) return AccionInstrumento.CERRAR
                if (hypot(lx - g.knobRotarXPt, ly - g.knobRotarYPt) <= g.hitRotarPt) return AccionInstrumento.ROTAR
                if (hypot(lx, ly - g.knobEscalarYPt) <= g.hitEscalarPt) return AccionInstrumento.ESCALAR
                val inset = g.insetBordeDibujoPt
                if (ly > inset && ly < g.altoPt - inset) {
                    val maxX = g.halfBPt * (1f - ly / g.altoPt) - inset
                    if (abs(lx) < maxX) return AccionInstrumento.MOVER
                }
                AccionInstrumento.NINGUNA
            }

            InstrumentoGeometrico.COMPAS -> {
                val c = compas
                val g = geometriaCompas(c, pxPorPt, densidad)
                if (hypot(docXPt - g.hxPt, docYPt - g.hyPt) <= g.hitManijaPt) return AccionInstrumento.RADIO
                if (hypot(docXPt - g.cerrarXPt, docYPt - g.cerrarYPt) <= g.hitCerrarPt) return AccionInstrumento.CERRAR
                if (hypot(docXPt - c.cxPt, docYPt - c.cyPt) <= g.hitPinPt) return AccionInstrumento.MOVER
                AccionInstrumento.NINGUNA
            }

            InstrumentoGeometrico.NINGUNO -> AccionInstrumento.NINGUNA
        }
    }

    /** Inicia manipulación directa de 1 puntero; devuelve `true` si el evento fue consumido. */
    fun iniciarInteraccion(docXPt: Float, docYPt: Float, pxPorPt: Float, densidad: Float = 1.8f): Boolean {
        val hit = hitTest(docXPt, docYPt, pxPorPt, densidad)
        if (hit == AccionInstrumento.NINGUNA) return false
        if (hit == AccionInstrumento.CERRAR) {
            quitarInstrumento()
            return true
        }
        accionActiva = hit
        multitouchActivo = false
        val (cx, cy, ang) = centroYAnguloActual()
        dragOffsetXPt = docXPt - cx
        dragOffsetYPt = docYPt - cy
        if (hit == AccionInstrumento.ROTAR) {
            val angPtr = Math.toDegrees(atan2((docYPt - cy).toDouble(), (docXPt - cx).toDouble())).toFloat()
            anguloInicioOffset = ang - angPtr
        }
        return true
    }

    fun moverInteraccion(docXPt: Float, docYPt: Float): Boolean {
        if (accionActiva == AccionInstrumento.NINGUNA || instrumentoActivo == InstrumentoGeometrico.NINGUNO) return false
        when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> {
                val r = regla
                regla = when (accionActiva) {
                    AccionInstrumento.MOVER -> {
                        val (nx, ny) = aplicarSnapPosicionRegla(docXPt - dragOffsetXPt, docYPt - dragOffsetYPt, r)
                        r.copy(cxPt = nx, cyPt = ny)
                    }
                    AccionInstrumento.ROTAR -> {
                        val angPtr = Math.toDegrees(atan2((docYPt - r.cyPt).toDouble(), (docXPt - r.cxPt).toDouble())).toFloat()
                        r.copy(anguloGrados = snapAngulo(angPtr + anguloInicioOffset))
                    }
                    AccionInstrumento.ALARGAR_DER -> {
                        val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                        r.copy(largoPt = (lx * 2f).coerceIn(MIN_LARGO_REGLA_PT, MAX_LARGO_REGLA_PT))
                    }
                    AccionInstrumento.ALARGAR_IZQ -> {
                        val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                        r.copy(largoPt = (-lx * 2f).coerceIn(MIN_LARGO_REGLA_PT, MAX_LARGO_REGLA_PT))
                    }
                    else -> r
                }
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val s = escuadra
                escuadra = when (accionActiva) {
                    AccionInstrumento.MOVER -> {
                        val (nx, ny) = aplicarSnapPosicion(docXPt - dragOffsetXPt, docYPt - dragOffsetYPt)
                        s.copy(cxPt = nx, cyPt = ny)
                    }
                    AccionInstrumento.ROTAR -> {
                        val angPtr = Math.toDegrees(atan2((docYPt - s.cyPt).toDouble(), (docXPt - s.cxPt).toDouble())).toFloat()
                        s.copy(anguloGrados = snapAngulo(angPtr + anguloInicioOffset))
                    }
                    AccionInstrumento.ESCALAR -> {
                        val (_, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                        val nuevaAltura = (ly + 12f).coerceIn(MIN_ALTO_ESCUADRA_PT, MAX_ALTO_ESCUADRA_PT)
                        s.copy(altoPt = nuevaAltura, basePt = nuevaAltura * 2f)
                    }
                    else -> s
                }
            }

            InstrumentoGeometrico.COMPAS -> {
                val c = compas
                compas = when (accionActiva) {
                    AccionInstrumento.MOVER -> {
                        val (nx, ny) = aplicarSnapPosicion(docXPt - dragOffsetXPt, docYPt - dragOffsetYPt)
                        c.copy(cxPt = nx, cyPt = ny)
                    }
                    AccionInstrumento.RADIO -> {
                        val dist = hypot(docXPt - c.cxPt, docYPt - c.cyPt)
                            .coerceIn(MIN_RADIO_COMPAS_PT, MAX_RADIO_COMPAS_PT)
                        val ang = Math.toDegrees(atan2((docYPt - c.cyPt).toDouble(), (docXPt - c.cxPt).toDouble())).toFloat()
                        c.copy(radioPt = dist, anguloManijaGrados = ang)
                    }
                    else -> c
                }
            }

            InstrumentoGeometrico.NINGUNO -> return false
        }
        return true
    }

    fun finalizarInteraccion() {
        accionActiva = AccionInstrumento.NINGUNA
    }

    // --- Multitáctil 2 dedos: mover + rotar + escalar/redimensionar simultáneamente ---

    /**
     * Determina si un par de dedos `(x1, y1)` y `(x2, y2)` en coordenadas de documento `pt`
     * está operando sobre el instrumento activo (en lugar de hacer pellizco de zoom a la página).
     */
    fun dosDedosSobreInstrumento(
        docX1Pt: Float,
        docY1Pt: Float,
        docX2Pt: Float,
        docY2Pt: Float,
        pxPorPt: Float,
        densidad: Float = 1.8f,
    ): Boolean {
        if (instrumentoActivo == InstrumentoGeometrico.NINGUNO) return false
        val midX = (docX1Pt + docX2Pt) * 0.5f
        val midY = (docY1Pt + docY2Pt) * 0.5f
        return puntoEnZonaMultitouch(docX1Pt, docY1Pt, pxPorPt, densidad) ||
            puntoEnZonaMultitouch(docX2Pt, docY2Pt, pxPorPt, densidad) ||
            puntoEnZonaMultitouch(midX, midY, pxPorPt, densidad)
    }

    fun puntoEnZonaMultitouch(
        docXPt: Float,
        docYPt: Float,
        pxPorPt: Float,
        densidad: Float = 1.8f,
    ): Boolean {
        if (instrumentoActivo == InstrumentoGeometrico.NINGUNO) return false
        val padPt = 24f * ptPorDp(pxPorPt, densidad)
        return when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> {
                val r = regla
                val (lx, ly) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                abs(lx) <= r.largoPt * 0.5f + padPt && abs(ly) <= r.altoPt * 0.5f + padPt
            }
            InstrumentoGeometrico.ESCUADRA -> {
                val s = escuadra
                val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val halfB = s.basePt * 0.5f
                if (ly < -padPt || ly > s.altoPt + padPt) return false
                val lyClamped = ly.coerceIn(0f, s.altoPt)
                val anchoEnY = halfB * (1f - lyClamped / s.altoPt)
                abs(lx) <= anchoEnY + padPt
            }
            InstrumentoGeometrico.COMPAS -> {
                val c = compas
                hypot(docXPt - c.cxPt, docYPt - c.cyPt) <= c.radioPt + padPt
            }
            InstrumentoGeometrico.NINGUNO -> false
        }
    }

    fun iniciarMultitouch(docX1Pt: Float, docY1Pt: Float, docX2Pt: Float, docY2Pt: Float): Boolean {
        if (instrumentoActivo == InstrumentoGeometrico.NINGUNO) return false
        accionActiva = AccionInstrumento.NINGUNA
        multitouchActivo = true
        mtMid0XPt = (docX1Pt + docX2Pt) * 0.5f
        mtMid0YPt = (docY1Pt + docY2Pt) * 0.5f
        mtDist0Pt = max(1f, hypot(docX2Pt - docX1Pt, docY2Pt - docY1Pt))
        mtAng0Rad = atan2((docY2Pt - docY1Pt).toDouble(), (docX2Pt - docX1Pt).toDouble())
        mtEscalaDesbloqueada = false
        mtReglaInicial = regla
        mtEscuadraInicial = escuadra
        mtCompasInicial = compas
        return true
    }

    fun moverMultitouch(
        docX1Pt: Float,
        docY1Pt: Float,
        docX2Pt: Float,
        docY2Pt: Float,
        pxPorPt: Float,
        densidad: Float = 1.8f,
    ): Boolean {
        if (!multitouchActivo || instrumentoActivo == InstrumentoGeometrico.NINGUNO) return false
        val midX = (docX1Pt + docX2Pt) * 0.5f
        val midY = (docY1Pt + docY2Pt) * 0.5f
        val dist = max(1f, hypot(docX2Pt - docX1Pt, docY2Pt - docY1Pt))
        val angRad = atan2((docY2Pt - docY1Pt).toDouble(), (docX2Pt - docX1Pt).toDouble())
        val dAngDeg = normalizarGrados180(Math.toDegrees(angRad - mtAng0Rad).toFloat())

        val ptPerDp = ptPorDp(pxPorPt, densidad)
        val umbralEscalaPt = max(12f * ptPerDp, mtDist0Pt * 0.06f)
        if (!mtEscalaDesbloqueada && mtDist0Pt >= 24f * ptPerDp && abs(dist - mtDist0Pt) >= umbralEscalaPt) {
            mtEscalaDesbloqueada = true
        }
        val ratio = if (mtEscalaDesbloqueada && mtDist0Pt >= 10f * ptPerDp) {
            (dist / mtDist0Pt).coerceIn(0.30f, 3.5f)
        } else {
            1f
        }

        when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> {
                val r0 = mtReglaInicial
                val angNuevo = snapAngulo(r0.anguloGrados + dAngDeg)
                val dAngEffRad = Math.toRadians((angNuevo - r0.anguloGrados).toDouble())
                val (nxRaw, nyRaw) = rotarAlrededorPivote(r0.cxPt, r0.cyPt, mtMid0XPt, mtMid0YPt, midX, midY, dAngEffRad, 1f)
                val largoNuevo = (r0.largoPt * ratio).coerceIn(MIN_LARGO_REGLA_PT, MAX_LARGO_REGLA_PT)
                val candidata = r0.copy(cxPt = nxRaw, cyPt = nyRaw, anguloGrados = angNuevo, largoPt = largoNuevo)
                val (nx, ny) = aplicarSnapPosicionRegla(nxRaw, nyRaw, candidata)
                regla = candidata.copy(cxPt = nx, cyPt = ny)
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val s0 = mtEscuadraInicial
                val angNuevo = snapAngulo(s0.anguloGrados + dAngDeg)
                val dAngEffRad = Math.toRadians((angNuevo - s0.anguloGrados).toDouble())
                val altoNuevo = (s0.altoPt * ratio).coerceIn(MIN_ALTO_ESCUADRA_PT, MAX_ALTO_ESCUADRA_PT)
                val ratioReal = altoNuevo / max(1f, s0.altoPt)
                val (nxRaw, nyRaw) = rotarAlrededorPivote(s0.cxPt, s0.cyPt, mtMid0XPt, mtMid0YPt, midX, midY, dAngEffRad, ratioReal)
                val (nx, ny) = aplicarSnapPosicion(nxRaw, nyRaw)
                escuadra = s0.copy(
                    cxPt = nx,
                    cyPt = ny,
                    anguloGrados = angNuevo,
                    altoPt = altoNuevo,
                    basePt = altoNuevo * 2f,
                )
            }

            InstrumentoGeometrico.COMPAS -> {
                val c0 = mtCompasInicial
                val dAngRad = Math.toRadians(dAngDeg.toDouble())
                val radioNuevo = (c0.radioPt * ratio).coerceIn(MIN_RADIO_COMPAS_PT, MAX_RADIO_COMPAS_PT)
                val (nxRaw, nyRaw) = rotarAlrededorPivote(c0.cxPt, c0.cyPt, mtMid0XPt, mtMid0YPt, midX, midY, dAngRad, 1f)
                val (nx, ny) = aplicarSnapPosicion(nxRaw, nyRaw)
                compas = c0.copy(
                    cxPt = nx,
                    cyPt = ny,
                    radioPt = radioNuevo,
                    anguloManijaGrados = normalizarGrados180(c0.anguloManijaGrados + dAngDeg),
                )
            }

            InstrumentoGeometrico.NINGUNO -> return false
        }
        return true
    }

    fun finalizarMultitouch() {
        multitouchActivo = false
    }

    // --- Trazado imantado a bordes de Regla / Escuadra / Compás ---

    /**
     * Evalúa el inicio de un trazo en `(docXPt, docYPt)` y activa enganche magnético si está
     * dentro de `< 18 dp` del filo de la Regla / bordes de la Escuadra, o `< 22 dp` del aro del Compás.
     */
    fun iniciarTrazoGuiado(
        docXPt: Float,
        docYPt: Float,
        pxPorPt: Float,
        densidad: Float = 1.8f,
    ): PuntoImantado {
        val ptPerDp = ptPorDp(pxPorPt, densidad)
        val tolBordePt = 18f * ptPerDp
        val tolCompasPt = 22f * ptPerDp
        val p = detectarImanInicial(docXPt, docYPt, tolBordePt, tolCompasPt, ptPerDp)
        modoTrazoGuiado = p.modo
        inicioGuiadoDocX = p.docXPt
        inicioGuiadoDocY = p.docYPt
        medidaEnVivo = null
        if (p.modo == ModoImanTrazo.COMPAS_ARO) {
            compasAnguloPrevRad = atan2((p.docYPt - compas.cyPt).toDouble(), (p.docXPt - compas.cxPt).toDouble())
            compasBarridoTotalRad = 0.0
        }
        return p
    }

    /**
     * Proyecta el punto en movimiento sobre el borde lineal activo (devuelve 1 punto final) o
     * subdivide suavemente el arco sobre el aro del Compás (devuelve 0..N puntos sobre la circunferencia).
     */
    fun avanzarTrazoGuiado(
        docXPt: Float,
        docYPt: Float,
        pxPorPt: Float = 4f,
        densidad: Float = 1.8f,
    ): List<Pair<Float, Float>> {
        if (modoTrazoGuiado == ModoImanTrazo.NINGUNO) {
            return listOf(docXPt to docYPt)
        }

        val ptPerDp = ptPorDp(pxPorPt, densidad)

        // Detección inteligente de trazo radial 90° (`createRadialStroke`) al arrancar desde el origen `0` de la Escuadra
        if (escuadraCandidatoRadial90 && modoTrazoGuiado == ModoImanTrazo.ESCUADRA_HIPOTENUSA) {
            val s = escuadra
            val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
            val dlx = abs(lx - escuadraInicioLocalX)
            val dly = abs(ly - escuadraInicioLocalY)
            if (hypot(dlx, dly) >= 5f * ptPerDp) {
                escuadraCandidatoRadial90 = false
                if (dly > dlx * 1.35f) {
                    modoTrazoGuiado = ModoImanTrazo.ESCUADRA_RADIAL_90
                    // Anclar el origen de la perpendicular exactamente en el origen `0` de la hipotenusa
                    val (ox, oy) = aGlobal(0f, 0f, s.cxPt, s.cyPt, s.anguloGrados)
                    inicioGuiadoDocX = ox
                    inicioGuiadoDocY = oy
                }
            }
        }

        if (modoTrazoGuiado == ModoImanTrazo.COMPAS_ARO) {
            val c = compas
            val dosPi = 2.0 * PI
            if (abs(compasBarridoTotalRad) >= dosPi - 1e-3) {
                return emptyList()
            }
            val angActual = atan2((docYPt - c.cyPt).toDouble(), (docXPt - c.cxPt).toDouble())
            var delta = angActual - compasAnguloPrevRad
            while (delta > PI) delta -= dosPi
            while (delta < -PI) delta += dosPi
            if (abs(delta) < 1e-4) return emptyList()

            val barridoProyectado = compasBarridoTotalRad + delta
            if (abs(barridoProyectado) > dosPi) {
                val limite = if (barridoProyectado > 0.0) dosPi else -dosPi
                delta = limite - compasBarridoTotalRad
            }

            val pasoRad = Math.toRadians(2.5)
            val pasos = max(1, (abs(delta) / pasoRad).toInt())
            val puntos = ArrayList<Pair<Float, Float>>(pasos)
            for (step in 1..pasos) {
                val a = compasAnguloPrevRad + delta * (step.toDouble() / pasos.toDouble())
                puntos.add((c.cxPt + cos(a).toFloat() * c.radioPt) to (c.cyPt + sin(a).toFloat() * c.radioPt))
            }
            compasAnguloPrevRad += delta
            compasBarridoTotalRad += delta
            val grados = min(360, abs(Math.toDegrees(compasBarridoTotalRad)).roundToInt())
            val ultimo = puntos.last()
            medidaEnVivo = MedidaEnVivoInstrumento(
                docXPt = ultimo.first,
                docYPt = ultimo.second,
                texto = "${grados}°",
            )
            return puntos
        }

        // Proyección lineal exacta (Regla sup/inf o Escuadra hipotenusa / catetos / radial 90°)
        val proyectado = proyectarEnBordeActivo(docXPt, docYPt, modoTrazoGuiado)
        val distPt = hypot(proyectado.first - inicioGuiadoDocX, proyectado.second - inicioGuiadoDocY)
        val cm = distPt / ConstantesXopp.PT_POR_CM.toFloat()
        medidaEnVivo = if (distPt > 3f) {
            val etiqueta = if (modoTrazoGuiado == ModoImanTrazo.ESCUADRA_RADIAL_90) {
                String.format(Locale.US, "%.1f cm · 90°", cm)
            } else {
                String.format(Locale.US, "%.1f cm", cm)
            }
            MedidaEnVivoInstrumento(
                docXPt = (inicioGuiadoDocX + proyectado.first) * 0.5f,
                docYPt = min(inicioGuiadoDocY, proyectado.second),
                texto = etiqueta,
            )
        } else {
            null
        }
        return listOf(proyectado)
    }

    private fun detectarImanInicial(
        docXPt: Float,
        docYPt: Float,
        tolBordePt: Float,
        tolCompasPt: Float,
        ptPerDp: Float,
    ): PuntoImantado {
        escuadraCandidatoRadial90 = false
        when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> {
                val r = regla
                val (lx, ly) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                val halfL = r.largoPt * 0.5f
                val halfH = r.altoPt * 0.5f
                if (abs(lx) <= halfL + 10f * ptPerDp) {
                    var lxClamp = lx.coerceIn(-halfL, halfL)
                    if (imanCuadricula) {
                        lxClamp = snapLongitudEnBorde(lxClamp, -halfL, halfL)
                    }
                    if (abs(ly + halfH) <= tolBordePt) {
                        val (gx, gy) = aGlobal(lxClamp, -halfH, r.cxPt, r.cyPt, r.anguloGrados)
                        return PuntoImantado(gx, gy, ModoImanTrazo.REGLA_SUP)
                    }
                    if (abs(ly - halfH) <= tolBordePt) {
                        val (gx, gy) = aGlobal(lxClamp, halfH, r.cxPt, r.cyPt, r.anguloGrados)
                        return PuntoImantado(gx, gy, ModoImanTrazo.REGLA_INF)
                    }
                }
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val s = escuadra
                val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val halfB = s.basePt * 0.5f
                // 1. Hipotenusa: (-halfB, 0) -> (+halfB, 0) (+ candidato radial 90° si parte del origen `0`)
                if (abs(lx) <= halfB + 10f * ptPerDp && abs(ly) <= tolBordePt) {
                    var lxClamp = lx.coerceIn(-halfB, halfB)
                    if (abs(lx) <= tolBordePt * 0.85f) {
                        escuadraCandidatoRadial90 = true
                        escuadraInicioLocalX = lx
                        escuadraInicioLocalY = ly
                    }
                    if (imanCuadricula) {
                        lxClamp = snapLongitudEnBorde(lxClamp, -halfB, halfB)
                    }
                    val (gx, gy) = aGlobal(lxClamp, 0f, s.cxPt, s.cyPt, s.anguloGrados)
                    return PuntoImantado(gx, gy, ModoImanTrazo.ESCUADRA_HIPOTENUSA)
                }
                // 2. Cateto izquierdo: (-halfB, 0) -> (0, altoPt)
                val pIzq = proyectarEnSegmento(lx, ly, -halfB, 0f, 0f, s.altoPt)
                if (hypot(lx - pIzq.first, ly - pIzq.second) <= tolBordePt) {
                    val (gx, gy) = aGlobal(pIzq.first, pIzq.second, s.cxPt, s.cyPt, s.anguloGrados)
                    return PuntoImantado(gx, gy, ModoImanTrazo.ESCUADRA_CATETO_IZQ)
                }
                // 3. Cateto derecho: (+halfB, 0) -> (0, altoPt)
                val pDer = proyectarEnSegmento(lx, ly, halfB, 0f, 0f, s.altoPt)
                if (hypot(lx - pDer.first, ly - pDer.second) <= tolBordePt) {
                    val (gx, gy) = aGlobal(pDer.first, pDer.second, s.cxPt, s.cyPt, s.anguloGrados)
                    return PuntoImantado(gx, gy, ModoImanTrazo.ESCUADRA_CATETO_DER)
                }
            }

            InstrumentoGeometrico.COMPAS -> {
                val c = compas
                val d = hypot(docXPt - c.cxPt, docYPt - c.cyPt)
                if (abs(d - c.radioPt) <= tolCompasPt && d > 1f) {
                    val gx = c.cxPt + ((docXPt - c.cxPt) / d) * c.radioPt
                    val gy = c.cyPt + ((docYPt - c.cyPt) / d) * c.radioPt
                    return PuntoImantado(gx, gy, ModoImanTrazo.COMPAS_ARO)
                }
            }

            InstrumentoGeometrico.NINGUNO -> Unit
        }

        return PuntoImantado(docXPt, docYPt, ModoImanTrazo.NINGUNO)
    }

    private fun proyectarEnBordeActivo(docXPt: Float, docYPt: Float, modo: ModoImanTrazo): Pair<Float, Float> {
        return when (modo) {
            ModoImanTrazo.REGLA_SUP -> {
                val r = regla
                val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                val mitad = r.largoPt * 0.5f
                var lxFin = lx.coerceIn(-mitad, mitad)
                if (imanCuadricula) lxFin = snapLongitudEnBorde(lxFin, -mitad, mitad)
                aGlobal(lxFin, -r.altoPt * 0.5f, r.cxPt, r.cyPt, r.anguloGrados)
            }
            ModoImanTrazo.REGLA_INF -> {
                val r = regla
                val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                val mitad = r.largoPt * 0.5f
                var lxFin = lx.coerceIn(-mitad, mitad)
                if (imanCuadricula) lxFin = snapLongitudEnBorde(lxFin, -mitad, mitad)
                aGlobal(lxFin, r.altoPt * 0.5f, r.cxPt, r.cyPt, r.anguloGrados)
            }
            ModoImanTrazo.ESCUADRA_HIPOTENUSA -> {
                val s = escuadra
                val (lx, _) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val mitad = s.basePt * 0.5f
                var lxFin = lx.coerceIn(-mitad, mitad)
                if (imanCuadricula) lxFin = snapLongitudEnBorde(lxFin, -mitad, mitad)
                aGlobal(lxFin, 0f, s.cxPt, s.cyPt, s.anguloGrados)
            }
            ModoImanTrazo.ESCUADRA_CATETO_IZQ -> {
                val s = escuadra
                val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val p = proyectarEnSegmento(lx, ly, -s.basePt * 0.5f, 0f, 0f, s.altoPt)
                aGlobal(p.first, p.second, s.cxPt, s.cyPt, s.anguloGrados)
            }
            ModoImanTrazo.ESCUADRA_CATETO_DER -> {
                val s = escuadra
                val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val p = proyectarEnSegmento(lx, ly, s.basePt * 0.5f, 0f, 0f, s.altoPt)
                aGlobal(p.first, p.second, s.cxPt, s.cyPt, s.anguloGrados)
            }
            ModoImanTrazo.ESCUADRA_RADIAL_90 -> {
                val s = escuadra
                val (_, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val limite = max(s.altoPt * 2.5f, 450f)
                var lyFin = ly.coerceIn(-limite, limite)
                if (imanCuadricula) lyFin = snapLongitudEnBorde(lyFin, -limite, limite)
                aGlobal(0f, lyFin, s.cxPt, s.cyPt, s.anguloGrados)
            }
            else -> docXPt to docYPt
        }
    }

    // --- Utilidades matemáticas puras ---

    internal fun snapAngulo(grados: Float): Float {
        val norm = normalizarGrados180(grados)
        if (!imanAngulos) return round(norm)
        val multiplo = (norm / 15f).roundToInt() * 15f
        return if (abs(norm - multiplo) <= UMBRAL_SNAP_ANGULO_GRADOS) {
            normalizarGrados180(multiplo)
        } else {
            round(norm)
        }
    }

    private fun aplicarSnapPosicion(xPt: Float, yPt: Float): Pair<Float, Float> {
        if (!imanCuadricula) return xPt to yPt
        val fn = ajustarACuadriculaDocPt
        if (fn != null) return fn(xPt, yPt)
        val paso = PASO_CUADRICULA_DEFECTO_PT
        return (round(xPt / paso) * paso) to (round(yPt / paso) * paso)
    }

    /**
     * Cuando la regla está horizontal (`0°` / `180°`) o vertical (`±90°`) con `imanCuadricula`,
     * alinea su filo principal directamente sobre la línea de cuadrícula de la página.
     */
    private fun aplicarSnapPosicionRegla(cxPt: Float, cyPt: Float, r: EstadoReglaPt): Pair<Float, Float> {
        if (!imanCuadricula) return cxPt to cyPt
        val ang = ((r.anguloGrados % 180f) + 180f) % 180f
        val halfH = r.altoPt * 0.5f
        return when {
            ang < 0.5f || ang > 179.5f -> {
                val (sx, syFilo) = aplicarSnapPosicion(cxPt, cyPt - halfH)
                sx to (syFilo + halfH)
            }
            abs(ang - 90f) < 0.5f -> {
                val (sxFilo, sy) = aplicarSnapPosicion(cxPt - halfH, cyPt)
                (sxFilo + halfH) to sy
            }
            else -> aplicarSnapPosicion(cxPt, cyPt)
        }
    }

    private fun snapLongitudEnBorde(valorLocalPt: Float, minPt: Float, maxPt: Float): Float {
        val paso = PASO_CUADRICULA_DEFECTO_PT // 5 mm exactos
        return (round(valorLocalPt / paso) * paso).coerceIn(minPt, maxPt)
    }

    private fun centroYAnguloActual(): Triple<Float, Float, Float> = when (instrumentoActivo) {
        InstrumentoGeometrico.REGLA -> Triple(regla.cxPt, regla.cyPt, regla.anguloGrados)
        InstrumentoGeometrico.ESCUADRA -> Triple(escuadra.cxPt, escuadra.cyPt, escuadra.anguloGrados)
        InstrumentoGeometrico.COMPAS -> Triple(compas.cxPt, compas.cyPt, 0f)
        InstrumentoGeometrico.NINGUNO -> Triple(0f, 0f, 0f)
    }

    private fun ptPorDp(pxPorPt: Float, densidad: Float): Float =
        densidad.coerceAtLeast(0.5f) / pxPorPt.coerceAtLeast(0.25f)

    private fun normalizarGrados180(grados: Float): Float {
        var norm = grados % 360f
        if (norm > 180f) norm -= 360f
        if (norm <= -180f) norm += 360f
        return if (norm == -0f) 0f else norm
    }

    private fun rotarAlrededorPivote(
        x: Float,
        y: Float,
        pivote0X: Float,
        pivote0Y: Float,
        pivoteNuevoX: Float,
        pivoteNuevoY: Float,
        deltaRad: Double,
        escala: Float,
    ): Pair<Float, Float> {
        val vx = (x - pivote0X) * escala
        val vy = (y - pivote0Y) * escala
        val c = cos(deltaRad).toFloat()
        val s = sin(deltaRad).toFloat()
        return (pivoteNuevoX + vx * c - vy * s) to (pivoteNuevoY + vx * s + vy * c)
    }

    internal fun aLocal(x: Float, y: Float, cx: Float, cy: Float, angDeg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = x - cx
        val dy = y - cy
        return (dx * c + dy * s) to (-dx * s + dy * c)
    }

    internal fun aGlobal(lx: Float, ly: Float, cx: Float, cy: Float, angDeg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return (cx + lx * c - ly * s) to (cy + lx * s + ly * c)
    }

    private fun proyectarEnSegmento(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Pair<Float, Float> {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-6f) return ax to ay
        val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return (ax + t * dx) to (ay + t * dy)
    }

    companion object {
        const val UMBRAL_SNAP_ANGULO_GRADOS = 3.8f
        const val PASO_CUADRICULA_DEFECTO_PT = 14.173228f // 5 mm exactos

        const val MIN_LARGO_REGLA_PT = 50f
        const val MAX_LARGO_REGLA_PT = 820f
        const val MIN_ALTO_ESCUADRA_PT = 28f
        const val MAX_ALTO_ESCUADRA_PT = 340f
        const val MIN_RADIO_COMPAS_PT = 12f
        const val MAX_RADIO_COMPAS_PT = 320f
    }
}

/**
 * Renderizador Android `Canvas` de 120 Hz (cero asignaciones por frame) para [MotorInstrumentos],
 * replicando 1:1 los tokens exactos de `diseno/ESPECIFICACION_DISENO.md` §1.1 y §2.5 y
 * `diseno/maqueta_papel_calmo.html` en Modo Papel Cálido y Modo Noche Mate.
 */
class RenderizadorInstrumentos {

    private val paintFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paintStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val paintText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.CENTER
    }
    private val pathTemp = Path()
    private val rectTemp = RectF()
    private val typefaceMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val typefaceSemiBold = Typeface.create("sans-serif-medium", Typeface.BOLD)

    private var densidadDashCache = -1f
    private var dashGuiaEscuadra: DashPathEffect? = null
    private var dashAroCompas: DashPathEffect? = null

    fun dibujar(
        canvas: Canvas,
        motor: MotorInstrumentos,
        camara: EstadoCamaraLienzo,
        densidad: Float,
        modoNoche: Boolean,
    ) {
        val activo = motor.instrumentoActivo
        if (activo == InstrumentoGeometrico.NINGUNO) return

        asegurarDashEffects(densidad)

        val escala = camara.pxPorPt
        val rulerFill = if (modoNoche) 0xC72A2D34.toInt() else 0xC7FCFAF6.toInt()
        val rulerStroke = if (modoNoche) 0x4DEAE8E3 else 0x421D1F24
        val shadowColor = if (modoNoche) 0x44000000 else 0x1614120F
        val inkArgb = if (modoNoche) 0xFFEAE8E3.toInt() else 0xFF1D1F24.toInt()
        val mutedArgb = if (modoNoche) 0xFF8E929B.toInt() else 0xFF73767C.toInt()
        val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
        val cardArgb = if (modoNoche) 0xFF212328.toInt() else 0xFFFCFBF8.toInt()
        val paperAltArgb = if (modoNoche) 0xFF23252B.toInt() else 0xFFF3EFE7.toInt()
        val borderArgb = if (modoNoche) 0x24FFFFFF else 0x221D1F24

        when (activo) {
            InstrumentoGeometrico.REGLA -> dibujarRegla(
                canvas, motor, escala, camara.scrollX, camara.scrollY, densidad,
                rulerFill, rulerStroke, shadowColor, inkArgb, mutedArgb, accentArgb, cardArgb, paperAltArgb, borderArgb,
            )
            InstrumentoGeometrico.ESCUADRA -> dibujarEscuadra(
                canvas, motor, escala, camara.scrollX, camara.scrollY, densidad,
                rulerFill, rulerStroke, shadowColor, inkArgb, mutedArgb, accentArgb, cardArgb, paperAltArgb, borderArgb,
            )
            InstrumentoGeometrico.COMPAS -> dibujarCompas(
                canvas, motor, escala, camara.scrollX, camara.scrollY, densidad,
                inkArgb, mutedArgb, accentArgb, cardArgb, paperAltArgb, borderArgb,
            )
            InstrumentoGeometrico.NINGUNO -> Unit
        }

        // Píldora azul viva sin rotación (`4.2 cm`, `3.5 cm · 90°`, `180°`)
        val med = motor.medidaEnVivo
        if (med != null) {
            val mxPx = med.docXPt * escala - camara.scrollX
            val myPx = med.docYPt * escala - camara.scrollY - 22f * densidad
            dibujarPildoraTexto(
                canvas = canvas,
                cxPx = mxPx,
                cyPx = myPx,
                texto = med.texto,
                densidad = densidad,
                fondoArgb = accentArgb,
                bordeArgb = 0,
                textoArgb = 0xFFFFFFFF.toInt(),
                anchoMinDp = 52f,
            )
        }
    }

    private fun asegurarDashEffects(densidad: Float) {
        if (abs(densidad - densidadDashCache) < 0.01f) return
        densidadDashCache = densidad
        dashGuiaEscuadra = DashPathEffect(floatArrayOf(4.5f * densidad, 3.5f * densidad), 0f)
        dashAroCompas = DashPathEffect(floatArrayOf(5.5f * densidad, 4.5f * densidad), 0f)
    }

    private fun dibujarRegla(
        canvas: Canvas,
        motor: MotorInstrumentos,
        escala: Float,
        scrollX: Float,
        scrollY: Float,
        densidad: Float,
        rulerFill: Int,
        rulerStroke: Int,
        shadowColor: Int,
        inkArgb: Int,
        mutedArgb: Int,
        accentArgb: Int,
        cardArgb: Int,
        paperAltArgb: Int,
        borderArgb: Int,
    ) {
        val r = motor.regla
        val g = motor.geometriaRegla(r, escala, densidad)
        val cxPx = r.cxPt * escala - scrollX
        val cyPx = r.cyPt * escala - scrollY
        val halfLPx = g.halfLPt * escala
        val halfHPx = g.halfHPt * escala
        val cornerPx = min(8f * densidad, halfHPx * 0.35f)

        canvas.save()
        canvas.translate(cxPx, cyPx)
        canvas.rotate(r.anguloGrados)

        // Sombra ambiental sutil
        rectTemp.set(-halfLPx, -halfHPx + 2.5f * densidad, halfLPx, halfHPx + 4.0f * densidad)
        paintFill.color = shadowColor
        canvas.drawRoundRect(rectTemp, cornerPx, cornerPx, paintFill)

        // Cuerpo translúcido + contorno hairline
        rectTemp.set(-halfLPx, -halfHPx, halfLPx, halfHPx)
        paintFill.color = rulerFill
        canvas.drawRoundRect(rectTemp, cornerPx, cornerPx, paintFill)

        paintStroke.color = rulerStroke
        paintStroke.strokeWidth = 1.2f * densidad
        paintStroke.pathEffect = null
        paintStroke.strokeCap = Paint.Cap.BUTT
        canvas.drawRoundRect(rectTemp, cornerPx, cornerPx, paintStroke)

        // Marcas métricas reales cada 2 mm (5 mm media, 1 cm larga) en ambos filos
        val cmPx = ConstantesXopp.PT_POR_CM.toFloat() * escala
        val pasoMm2Px = cmPx / 5f
        val margenPx = min(14f * densidad, halfLPx * 0.14f)
        val limitePx = halfLPx - margenPx

        val knobCerrarXPx = g.knobCerrarXPt * escala
        val knobRotarXPx = g.knobRotarXPt * escala
        val excluirCerrarPx = g.radioCerrarVisualPt * escala + 8f * densidad
        val excluirRotarPx = g.radioRotarVisualPt * escala + 8f * densidad
        val excluirCentroPx = 28f * densidad

        paintText.typeface = typefaceMedium
        paintText.textSize = (9.5f * densidad).coerceAtMost(halfHPx * 0.55f)
        paintText.color = conAlpha(mutedArgb, 0xCC)

        var x = -limitePx
        var idx = 0
        while (x <= limitePx + 0.5f) {
            val esCm = idx % 5 == 0
            val tickPx = when {
                esCm -> min(10f * densidad, halfHPx * 0.42f)
                else -> min(5f * densidad, halfHPx * 0.22f)
            }
            paintStroke.color = conAlpha(inkArgb, if (esCm) 0xA8 else 0x4D)
            paintStroke.strokeWidth = (if (esCm) 1.1f else 0.75f) * densidad
            canvas.drawLine(x, -halfHPx, x, -halfHPx + tickPx, paintStroke)
            canvas.drawLine(x, halfHPx, x, halfHPx - tickPx, paintStroke)

            if (
                esCm &&
                idx > 0 &&
                abs(x - knobCerrarXPx) > excluirCerrarPx &&
                abs(x - knobRotarXPx) > excluirRotarPx &&
                abs(x) > excluirCentroPx
            ) {
                canvas.drawText(
                    (idx / 5).toString(),
                    x,
                    -halfHPx + tickPx + paintText.textSize * 0.95f,
                    paintText,
                )
            }
            x += pasoMm2Px
            idx++
        }

        // Manijas azules `|` en los extremos izquierdo y derecho para alargar/acortar
        val capOffsetPx = min(5f * densidad, halfLPx * 0.08f)
        val capHalfPx = min(10f * densidad, halfHPx * 0.42f)
        paintStroke.color = accentArgb
        paintStroke.strokeWidth = 2.2f * densidad
        paintStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(-halfLPx + capOffsetPx, -capHalfPx, -halfLPx + capOffsetPx, capHalfPx, paintStroke)
        canvas.drawLine(halfLPx - capOffsetPx, -capHalfPx, halfLPx - capOffsetPx, capHalfPx, paintStroke)

        // Píldora central de ángulo (`0°`..`359°`, legible derecha si la regla se invierte >90°)
        val deg = ((r.anguloGrados.roundToInt() % 360) + 360) % 360
        val invertirTexto = abs(r.anguloGrados) > 90f
        canvas.save()
        if (invertirTexto) canvas.rotate(180f)
        dibujarPildoraTexto(
            canvas = canvas,
            cxPx = 0f,
            cyPx = 0f,
            texto = "$deg°",
            densidad = densidad,
            fondoArgb = cardArgb,
            bordeArgb = borderArgb,
            textoArgb = inkArgb,
            anchoMinDp = 44f,
        )
        canvas.restore()

        // Manija circular `↻` (rotar) y `×` (cerrar)
        dibujarKnobRotar(canvas, knobRotarXPx, 0f, g.radioRotarVisualPt * escala, densidad, cardArgb, accentArgb)
        dibujarKnobCerrar(canvas, knobCerrarXPx, 0f, g.radioCerrarVisualPt * escala, densidad, paperAltArgb, borderArgb, mutedArgb)

        canvas.restore()
    }

    private fun dibujarEscuadra(
        canvas: Canvas,
        motor: MotorInstrumentos,
        escala: Float,
        scrollX: Float,
        scrollY: Float,
        densidad: Float,
        rulerFill: Int,
        rulerStroke: Int,
        shadowColor: Int,
        inkArgb: Int,
        mutedArgb: Int,
        accentArgb: Int,
        cardArgb: Int,
        paperAltArgb: Int,
        borderArgb: Int,
    ) {
        val s = motor.escuadra
        val g = motor.geometriaEscuadra(s, escala, densidad)
        val cxPx = s.cxPt * escala - scrollX
        val cyPx = s.cyPt * escala - scrollY
        val halfBPx = g.halfBPt * escala
        val altoPx = g.altoPt * escala

        canvas.save()
        canvas.translate(cxPx, cyPx)
        canvas.rotate(s.anguloGrados)

        // Sombra suave triangular
        pathTemp.reset()
        pathTemp.moveTo(-halfBPx, 3f * densidad)
        pathTemp.lineTo(halfBPx, 3f * densidad)
        pathTemp.lineTo(0f, altoPx + 3.5f * densidad)
        pathTemp.close()
        paintFill.color = shadowColor
        canvas.drawPath(pathTemp, paintFill)

        // Cuerpo triangular translúcido
        pathTemp.reset()
        pathTemp.moveTo(-halfBPx, 0f)
        pathTemp.lineTo(halfBPx, 0f)
        pathTemp.lineTo(0f, altoPx)
        pathTemp.close()

        paintFill.color = rulerFill
        canvas.drawPath(pathTemp, paintFill)

        paintStroke.color = rulerStroke
        paintStroke.strokeWidth = 1.3f * densidad
        paintStroke.pathEffect = null
        paintStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(pathTemp, paintStroke)

        // Guía central 90° punteada (`accent` 52%)
        paintStroke.color = conAlpha(accentArgb, 0x85)
        paintStroke.strokeWidth = 1.1f * densidad
        paintStroke.pathEffect = dashGuiaEscuadra
        canvas.drawLine(0f, 0f, 0f, altoPx, paintStroke)
        paintStroke.pathEffect = null

        // Arco transportador semicircular con muescas discretas cada 15°
        val rArcPx = altoPx * 0.44f
        rectTemp.set(-rArcPx, -rArcPx, rArcPx, rArcPx)
        paintStroke.color = conAlpha(inkArgb, 0x3D)
        paintStroke.strokeWidth = 1.0f * densidad
        canvas.drawArc(rectTemp, 0f, 180f, false, paintStroke)

        val tickArcoPx = min(4.5f * densidad, rArcPx * 0.10f)
        for (aDeg in 15..165 step 15) {
            if (aDeg == 90) continue
            val rad = Math.toRadians(aDeg.toDouble())
            val ca = cos(rad).toFloat()
            val sa = sin(rad).toFloat()
            canvas.drawLine(ca * (rArcPx - tickArcoPx), sa * (rArcPx - tickArcoPx), ca * rArcPx, sa * rArcPx, paintStroke)
        }

        // Graduación simétrica en cm sobre la hipotenusa (`-N..0..+N`)
        val cmPx = ConstantesXopp.PT_POR_CM.toFloat() * escala
        val maxCm = floor((halfBPx - 10f * densidad) / max(1f, cmPx)).toInt().coerceAtLeast(0)
        val tickCmPx = min(9f * densidad, altoPx * 0.12f)
        paintStroke.color = conAlpha(inkArgb, 0x9E)
        paintStroke.strokeWidth = 1.0f * densidad
        paintText.typeface = typefaceMedium
        paintText.textSize = (9f * densidad).coerceAtMost(altoPx * 0.11f)
        paintText.color = conAlpha(inkArgb, 0xB0)

        for (cm in -maxCm..maxCm) {
            val gx = cm * cmPx
            canvas.drawLine(gx, 0f, gx, tickCmPx, paintStroke)
            canvas.drawText(abs(cm).toString(), gx, tickCmPx + paintText.textSize * 1.05f, paintText)
        }

        // Píldora de ángulo (`0°`)
        val deg = ((s.anguloGrados.roundToInt() % 360) + 360) % 360
        val knobYPx = g.knobRotarYPt * escala
        canvas.save()
        canvas.translate(0f, knobYPx)
        if (abs(s.anguloGrados) > 90f) canvas.rotate(180f)
        dibujarPildoraTexto(
            canvas = canvas,
            cxPx = 0f,
            cyPx = 0f,
            texto = "$deg°",
            densidad = densidad,
            fondoArgb = cardArgb,
            bordeArgb = borderArgb,
            textoArgb = inkArgb,
            anchoMinDp = 42f,
        )
        canvas.restore()

        // Manijas directas: `↻` (der), `×` (izq) y vértice inferior `↕` (escalar)
        dibujarKnobRotar(
            canvas,
            g.knobRotarXPt * escala,
            knobYPx,
            g.radioRotarVisualPt * escala,
            densidad,
            cardArgb,
            accentArgb,
        )
        dibujarKnobCerrar(
            canvas,
            g.knobCerrarXPt * escala,
            knobYPx,
            g.radioCerrarVisualPt * escala,
            densidad,
            paperAltArgb,
            borderArgb,
            mutedArgb,
        )

        val vyPx = g.knobEscalarYPt * escala
        val rEscPx = g.radioEscalarVisualPt * escala
        paintFill.color = cardArgb
        canvas.drawCircle(0f, vyPx, rEscPx, paintFill)
        paintStroke.color = accentArgb
        paintStroke.strokeWidth = 1.5f * densidad
        paintStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(0f, vyPx, rEscPx, paintStroke)

        val flechaPx = rEscPx * 0.48f
        val puntaPx = rEscPx * 0.25f
        canvas.drawLine(0f, vyPx - flechaPx, 0f, vyPx + flechaPx, paintStroke)
        canvas.drawLine(-puntaPx, vyPx - flechaPx + puntaPx, 0f, vyPx - flechaPx, paintStroke)
        canvas.drawLine(puntaPx, vyPx - flechaPx + puntaPx, 0f, vyPx - flechaPx, paintStroke)
        canvas.drawLine(-puntaPx, vyPx + flechaPx - puntaPx, 0f, vyPx + flechaPx, paintStroke)
        canvas.drawLine(puntaPx, vyPx + flechaPx - puntaPx, 0f, vyPx + flechaPx, paintStroke)

        canvas.restore()
    }

    private fun dibujarCompas(
        canvas: Canvas,
        motor: MotorInstrumentos,
        escala: Float,
        scrollX: Float,
        scrollY: Float,
        densidad: Float,
        inkArgb: Int,
        mutedArgb: Int,
        accentArgb: Int,
        cardArgb: Int,
        paperAltArgb: Int,
        borderArgb: Int,
    ) {
        val c = motor.compas
        val g = motor.geometriaCompas(c, escala, densidad)
        val cxPx = c.cxPt * escala - scrollX
        val cyPx = c.cyPt * escala - scrollY
        val radioPx = c.radioPt * escala
        val hxPx = g.hxPt * escala - scrollX
        val hyPx = g.hyPt * escala - scrollY
        val cerrarXPx = g.cerrarXPt * escala - scrollX
        val cerrarYPx = g.cerrarYPt * escala - scrollY

        // 1. Aro punteado de guía (`accent` ~50%, `1.6 dp`)
        paintStroke.color = conAlpha(accentArgb, 0x80)
        paintStroke.strokeWidth = 1.6f * densidad
        paintStroke.pathEffect = dashAroCompas
        paintStroke.strokeCap = Paint.Cap.BUTT
        canvas.drawCircle(cxPx, cyPx, radioPx, paintStroke)
        paintStroke.pathEffect = null

        // 2. Brazo radial desde pin central hasta manija azul
        paintStroke.color = conAlpha(inkArgb, 0xB8)
        paintStroke.strokeWidth = 1.2f * densidad
        canvas.drawLine(cxPx, cyPx, hxPx, hyPx, paintStroke)

        // 3. Pin central `⊕`
        val rPinPx = g.radioPinVisualPt * escala
        paintFill.color = cardArgb
        canvas.drawCircle(cxPx, cyPx, rPinPx, paintFill)
        paintStroke.color = accentArgb
        paintStroke.strokeWidth = 2.0f * densidad
        canvas.drawCircle(cxPx, cyPx, rPinPx, paintStroke)
        paintFill.color = accentArgb
        canvas.drawCircle(cxPx, cyPx, max(2f * densidad, rPinPx * 0.30f), paintFill)

        // 4. Manija azul de radio `↔`
        val rManijaPx = g.radioManijaVisualPt * escala
        paintFill.color = accentArgb
        canvas.drawCircle(hxPx, hyPx, rManijaPx, paintFill)
        paintStroke.color = 0xFFFFFFFF.toInt()
        paintStroke.strokeWidth = 1.8f * densidad
        canvas.drawCircle(hxPx, hyPx, rManijaPx, paintStroke)

        val flechaPx = rManijaPx * 0.44f
        val puntaPx = rManijaPx * 0.22f
        paintStroke.strokeWidth = 1.5f * densidad
        paintStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(hxPx - flechaPx, hyPx, hxPx + flechaPx, hyPx, paintStroke)
        canvas.drawLine(hxPx - flechaPx + puntaPx, hyPx - puntaPx, hxPx - flechaPx, hyPx, paintStroke)
        canvas.drawLine(hxPx - flechaPx + puntaPx, hyPx + puntaPx, hxPx - flechaPx, hyPx, paintStroke)
        canvas.drawLine(hxPx + flechaPx - puntaPx, hyPx - puntaPx, hxPx + flechaPx, hyPx, paintStroke)
        canvas.drawLine(hxPx + flechaPx - puntaPx, hyPx + puntaPx, hxPx + flechaPx, hyPx, paintStroke)

        // 5. Píldora de radio exacto `r X.X cm`
        val rCm = c.radioPt / ConstantesXopp.PT_POR_CM.toFloat()
        val mxPx = (cxPx + hxPx) * 0.5f
        val myPx = (cyPx + hyPx) * 0.5f - 16f * densidad
        dibujarPildoraTexto(
            canvas = canvas,
            cxPx = mxPx,
            cyPx = myPx,
            texto = String.format(Locale.US, "r %.1f cm", rCm),
            densidad = densidad,
            fondoArgb = cardArgb,
            bordeArgb = borderArgb,
            textoArgb = inkArgb,
            anchoMinDp = 56f,
        )

        // 6. Botón cerrar `×`
        dibujarKnobCerrar(
            canvas,
            cerrarXPx,
            cerrarYPx,
            g.radioCerrarVisualPt * escala,
            densidad,
            paperAltArgb,
            borderArgb,
            mutedArgb,
        )
    }

    private fun dibujarKnobRotar(
        canvas: Canvas,
        xPx: Float,
        yPx: Float,
        radioPx: Float,
        densidad: Float,
        cardArgb: Int,
        accentArgb: Int,
    ) {
        paintFill.color = cardArgb
        canvas.drawCircle(xPx, yPx, radioPx, paintFill)
        paintStroke.color = accentArgb
        paintStroke.strokeWidth = 1.6f * densidad
        paintStroke.pathEffect = null
        paintStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawCircle(xPx, yPx, radioPx, paintStroke)

        val rArc = radioPx * 0.44f
        rectTemp.set(xPx - rArc, yPx - rArc, xPx + rArc, yPx + rArc)
        paintStroke.strokeWidth = 1.45f * densidad
        canvas.drawArc(rectTemp, -52f, 295f, false, paintStroke)

        val ax = xPx + rArc * 0.62f
        val ay = yPx - rArc * 1.15f
        val bx = xPx + rArc * 1.08f
        val by = yPx - rArc * 0.55f
        val cx = xPx + rArc * 0.34f
        val cy = yPx - rArc * 0.48f
        canvas.drawLine(ax, ay, bx, by, paintStroke)
        canvas.drawLine(bx, by, cx, cy, paintStroke)
    }

    private fun dibujarKnobCerrar(
        canvas: Canvas,
        xPx: Float,
        yPx: Float,
        radioPx: Float,
        densidad: Float,
        bgArgb: Int,
        borderArgb: Int,
        mutedArgb: Int,
    ) {
        paintFill.color = bgArgb
        canvas.drawCircle(xPx, yPx, radioPx, paintFill)
        paintStroke.color = borderArgb
        paintStroke.strokeWidth = 1.0f * densidad
        paintStroke.pathEffect = null
        canvas.drawCircle(xPx, yPx, radioPx, paintStroke)

        val cruz = radioPx * 0.34f
        paintStroke.color = mutedArgb
        paintStroke.strokeWidth = 1.5f * densidad
        paintStroke.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(xPx - cruz, yPx - cruz, xPx + cruz, yPx + cruz, paintStroke)
        canvas.drawLine(xPx + cruz, yPx - cruz, xPx - cruz, yPx + cruz, paintStroke)
    }

    private fun dibujarPildoraTexto(
        canvas: Canvas,
        cxPx: Float,
        cyPx: Float,
        texto: String,
        densidad: Float,
        fondoArgb: Int,
        bordeArgb: Int,
        textoArgb: Int,
        anchoMinDp: Float,
    ) {
        paintText.typeface = typefaceSemiBold
        paintText.textSize = 10.5f * densidad
        val anchoTexto = paintText.measureText(texto)
        val w = max(anchoMinDp * densidad, anchoTexto + 14f * densidad)
        val h = 20f * densidad
        val radio = h * 0.5f

        rectTemp.set(cxPx - w * 0.5f, cyPx - h * 0.5f, cxPx + w * 0.5f, cyPx + h * 0.5f)
        paintFill.color = fondoArgb
        canvas.drawRoundRect(rectTemp, radio, radio, paintFill)

        if (((bordeArgb ushr 24) and 0xFF) > 0) {
            paintStroke.color = bordeArgb
            paintStroke.strokeWidth = 1.0f * densidad
            paintStroke.pathEffect = null
            canvas.drawRoundRect(rectTemp, radio, radio, paintStroke)
        }

        paintText.color = textoArgb
        val fm = paintText.fontMetrics
        val baseY = cyPx - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(texto, cxPx, baseY, paintText)
    }

    private fun conAlpha(argb: Int, alpha: Int): Int = ((alpha and 0xFF) shl 24) or (argb and 0x00FFFFFF)
}
