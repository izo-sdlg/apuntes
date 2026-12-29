package com.conexion.apuntes.desktop.lienzo

import com.conexion.apuntes.documento.ConstantesXopp
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Typeface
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

/** Tipo de enganche magnético activo durante un trazo. */
enum class ModoImanTrazo {
    NINGUNO,
    REGLA_SUP,
    REGLA_INF,
    ESCUADRA_HIPOTENUSA,
    ESCUADRA_CATETO_IZQ,
    ESCUADRA_CATETO_DER,
    COMPAS_ARO,
}

data class EstadoReglaPt(
    val cxPt: Float = 297.6f,
    val cyPt: Float = 320f,
    val anguloGrados: Float = 0f,
    val largoPt: Float = 340f, // ~12 cm
    val altoPt: Float = 40f,
)

data class EstadoEscuadraPt(
    val cxPt: Float = 297.6f,
    val cyPt: Float = 290f,
    val anguloGrados: Float = 0f,
    val basePt: Float = 280f,
    val altoPt: Float = 140f,
)

data class EstadoCompasPt(
    val cxPt: Float = 297.6f,
    val cyPt: Float = 340f,
    val radioPt: Float = 85.04f, // 3.0 cm exactos
    val anguloManijaGrados: Float = -28f,
)

/** Píldora de medición en vivo (`4.2 cm` o `180°`) durante trazado imantado. */
data class MedidaEnVivoInstrumento(
    val docXPt: Float,
    val docYPt: Float,
    val texto: String,
)

/** Resultado de ajustar un punto de dibujo contra el instrumento o la cuadrícula. */
data class PuntoImantado(
    val docXPt: Float,
    val docYPt: Float,
    val modo: ModoImanTrazo = ModoImanTrazo.NINGUNO,
)

/**
 * Motor puro de Instrumentos Geométricos Directos (`W4.A1`) + renderizado GPU Skia 1:1 con
 * `diseno/ESPECIFICACION_DISENO.md` §2.5 y `diseno/maqueta_papel_calmo.html`:
 *
 * - **Regla recta:** mover cuerpo, manija circular `↻` (snap 15°), extremos `|` para alargar/acortar,
 *   botón `×` para cerrar y trazado imantado en filo superior e inferior con longitud en `cm`.
 * - **Escuadra (`Setsquare`):** mover cuerpo triangular, manija `↻`, vértice inferior `↕` para escalar,
 *   botón `×`, guía central 90° + transportador y trazado imantado en hipotenusa y ambos catetos.
 * - **Compás (`Compass`):** pin central `⊕` para mover centro, manija azul `↔` para radio exacto en `cm`,
 *   botón `×` y trazado suave de arcos y círculos completos al deslizar sobre el aro punteado.
 */
class MotorInstrumentosDesktop {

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

    // Estado de arrastre directo sobre el instrumento
    private var accionActiva: AccionInstrumento = AccionInstrumento.NINGUNA
    private var dragOffsetXPt: Float = 0f
    private var dragOffsetYPt: Float = 0f
    private var anguloInicioOffset: Float = 0f

    // Estado de trazado guiado en curso
    var modoTrazoGuiado: ModoImanTrazo = ModoImanTrazo.NINGUNO
        private set
    private var inicioGuiadoDocX: Float = 0f
    private var inicioGuiadoDocY: Float = 0f
    private var compasAnguloPrevRad: Double = 0.0
    private var compasBarridoTotalRad: Double = 0.0

    fun seleccionarInstrumento(
        instrumento: InstrumentoGeometrico,
        centroDocXPt: Float? = null,
        centroDocYPt: Float? = null,
    ) {
        val nuevo = if (instrumento != InstrumentoGeometrico.NINGUNO && instrumentoActivo == instrumento) {
            InstrumentoGeometrico.NINGUNO
        } else {
            instrumento
        }
        instrumentoActivo = nuevo
        accionActiva = AccionInstrumento.NINGUNA
        limpiarTrazoGuiado()

        if (nuevo != InstrumentoGeometrico.NINGUNO && centroDocXPt != null && centroDocYPt != null) {
            when (nuevo) {
                InstrumentoGeometrico.REGLA -> regla = regla.copy(cxPt = centroDocXPt, cyPt = centroDocYPt)
                InstrumentoGeometrico.ESCUADRA -> escuadra = escuadra.copy(cxPt = centroDocXPt, cyPt = centroDocYPt - escuadra.altoPt * 0.35f)
                InstrumentoGeometrico.COMPAS -> compas = compas.copy(cxPt = centroDocXPt, cyPt = centroDocYPt)
                InstrumentoGeometrico.NINGUNO -> Unit
            }
        }
    }

    fun quitarInstrumento() {
        instrumentoActivo = InstrumentoGeometrico.NINGUNO
        accionActiva = AccionInstrumento.NINGUNA
        limpiarTrazoGuiado()
    }

    fun limpiarTrazoGuiado() {
        modoTrazoGuiado = ModoImanTrazo.NINGUNO
        medidaEnVivo = null
    }

    // --- Hit-testing y manipulación directa sobre el instrumento ---

    fun hitTest(docXPt: Float, docYPt: Float, pxPorPt: Float): AccionInstrumento {
        if (instrumentoActivo == InstrumentoGeometrico.NINGUNO) return AccionInstrumento.NINGUNA
        val tolScale = (1f / pxPorPt.coerceIn(0.45f, 4f)).coerceIn(0.45f, 2.0f)

        return when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> {
                val r = regla
                val (lx, ly) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                val radioKnob = 13f * tolScale
                if (hypot(lx - (-r.largoPt * 0.5f + 24f), ly) <= radioKnob) return AccionInstrumento.CERRAR
                if (hypot(lx - (r.largoPt * 0.5f - 34f), ly) <= radioKnob * 1.15f) return AccionInstrumento.ROTAR
                if (abs(lx - r.largoPt * 0.5f) <= 13f * tolScale && abs(ly) <= r.altoPt * 0.55f) return AccionInstrumento.ALARGAR_DER
                if (abs(lx + r.largoPt * 0.5f) <= 13f * tolScale && abs(ly) <= r.altoPt * 0.55f) return AccionInstrumento.ALARGAR_IZQ
                if (abs(lx) <= r.largoPt * 0.5f - 4f && abs(ly) <= r.altoPt * 0.5f - 3f) return AccionInstrumento.MOVER
                AccionInstrumento.NINGUNA
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val s = escuadra
                val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val radioKnob = 13f * tolScale
                if (hypot(lx - (-s.basePt * 0.22f), ly - s.altoPt * 0.36f) <= radioKnob) return AccionInstrumento.CERRAR
                if (hypot(lx - (s.basePt * 0.22f), ly - s.altoPt * 0.36f) <= radioKnob * 1.15f) return AccionInstrumento.ROTAR
                if (hypot(lx, ly - (s.altoPt - 14f)) <= radioKnob * 1.2f) return AccionInstrumento.ESCALAR
                if (ly > 5f && ly < s.altoPt - 5f && abs(lx) < (s.basePt * 0.5f) * (1f - ly / s.altoPt) - 4f) {
                    return AccionInstrumento.MOVER
                }
                AccionInstrumento.NINGUNA
            }

            InstrumentoGeometrico.COMPAS -> {
                val c = compas
                val rad = Math.toRadians(c.anguloManijaGrados.toDouble())
                val cosA = cos(rad).toFloat()
                val sinA = sin(rad).toFloat()
                val hx = c.cxPt + cosA * c.radioPt
                val hy = c.cyPt + sinA * c.radioPt
                val radioKnob = 14f * tolScale
                if (hypot(docXPt - hx, docYPt - hy) <= radioKnob * 1.2f) return AccionInstrumento.RADIO
                if (hypot(docXPt - (c.cxPt - cosA * 24f), docYPt - (c.cyPt - sinA * 24f)) <= radioKnob) return AccionInstrumento.CERRAR
                if (hypot(docXPt - c.cxPt, docYPt - c.cyPt) <= 16f * tolScale) return AccionInstrumento.MOVER
                AccionInstrumento.NINGUNA
            }

            InstrumentoGeometrico.NINGUNO -> AccionInstrumento.NINGUNA
        }
    }

    /** Inicia manipulación directa; devuelve `true` si el toque fue consumido por el instrumento. */
    fun iniciarInteraccion(docXPt: Float, docYPt: Float, pxPorPt: Float): Boolean {
        val hit = hitTest(docXPt, docYPt, pxPorPt)
        if (hit == AccionInstrumento.NINGUNA) return false
        if (hit == AccionInstrumento.CERRAR) {
            quitarInstrumento()
            return true
        }
        accionActiva = hit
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
                        var nx = docXPt - dragOffsetXPt
                        var ny = docYPt - dragOffsetYPt
                        if (imanCuadricula) {
                            nx = snapCuadricula(nx)
                            ny = snapCuadricula(ny)
                        }
                        r.copy(cxPt = nx, cyPt = ny)
                    }
                    AccionInstrumento.ROTAR -> {
                        val angPtr = Math.toDegrees(atan2((docYPt - r.cyPt).toDouble(), (docXPt - r.cxPt).toDouble())).toFloat()
                        r.copy(anguloGrados = snapAngulo(angPtr + anguloInicioOffset))
                    }
                    AccionInstrumento.ALARGAR_DER -> {
                        val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                        r.copy(largoPt = (lx * 2f).coerceIn(130f, 820f))
                    }
                    AccionInstrumento.ALARGAR_IZQ -> {
                        val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                        r.copy(largoPt = (-lx * 2f).coerceIn(130f, 820f))
                    }
                    else -> r
                }
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val s = escuadra
                escuadra = when (accionActiva) {
                    AccionInstrumento.MOVER -> {
                        var nx = docXPt - dragOffsetXPt
                        var ny = docYPt - dragOffsetYPt
                        if (imanCuadricula) {
                            nx = snapCuadricula(nx)
                            ny = snapCuadricula(ny)
                        }
                        s.copy(cxPt = nx, cyPt = ny)
                    }
                    AccionInstrumento.ROTAR -> {
                        val angPtr = Math.toDegrees(atan2((docYPt - s.cyPt).toDouble(), (docXPt - s.cxPt).toDouble())).toFloat()
                        s.copy(anguloGrados = snapAngulo(angPtr + anguloInicioOffset))
                    }
                    AccionInstrumento.ESCALAR -> {
                        val (_, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                        val nuevaAltura = (ly + 14f).coerceIn(85f, 340f)
                        s.copy(altoPt = nuevaAltura, basePt = nuevaAltura * 2f)
                    }
                    else -> s
                }
            }

            InstrumentoGeometrico.COMPAS -> {
                val c = compas
                compas = when (accionActiva) {
                    AccionInstrumento.MOVER -> {
                        var nx = docXPt - dragOffsetXPt
                        var ny = docYPt - dragOffsetYPt
                        if (imanCuadricula) {
                            nx = snapCuadricula(nx)
                            ny = snapCuadricula(ny)
                        }
                        c.copy(cxPt = nx, cyPt = ny)
                    }
                    AccionInstrumento.RADIO -> {
                        val dist = hypot(docXPt - c.cxPt, docYPt - c.cyPt).coerceIn(28f, 320f)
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

    val estaManipulando: Boolean get() = accionActiva != AccionInstrumento.NINGUNA

    // --- Trazado imantado a bordes de Regla / Escuadra / Compás + Imán cuadrícula ---

    /**
     * Evalúa el inicio de un trazo en `(docXPt, docYPt)` y activa enganche magnético si está cerca
     * del filo de la Regla, los bordes de la Escuadra o el aro del Compás.
     */
    fun iniciarTrazoGuiado(docXPt: Float, docYPt: Float, pxPorPt: Float): PuntoImantado {
        val tolEdgePt = (18f / pxPorPt.coerceIn(0.45f, 4f)).coerceIn(8f, 28f)
        val p = detectarImanInicial(docXPt, docYPt, tolEdgePt)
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
     * Proyecta el punto en movimiento sobre la recta del filo activo (devuelve 1 punto final) o
     * subdivide suavemente el arco sobre el Compás (devuelve 1..N puntos sobre el aro).
     */
    fun avanzarTrazoGuiado(docXPt: Float, docYPt: Float): List<Pair<Float, Float>> {
        if (modoTrazoGuiado == ModoImanTrazo.NINGUNO) {
            val sx = if (imanCuadricula) snapCuadricula(docXPt) else docXPt
            val sy = if (imanCuadricula) snapCuadricula(docYPt) else docYPt
            return listOf(sx to sy)
        }

        if (modoTrazoGuiado == ModoImanTrazo.COMPAS_ARO) {
            val c = compas
            val angActual = atan2((docYPt - c.cyPt).toDouble(), (docXPt - c.cxPt).toDouble())
            var delta = angActual - compasAnguloPrevRad
            while (delta > PI) delta -= 2.0 * PI
            while (delta < -PI) delta += 2.0 * PI
            if (abs(delta) < 1e-4) return emptyList()

            val pasoRad = Math.toRadians(3.0)
            val pasos = max(1, (abs(delta) / pasoRad).toInt())
            val puntos = ArrayList<Pair<Float, Float>>(pasos)
            for (s in 1..pasos) {
                val a = compasAnguloPrevRad + delta * (s.toDouble() / pasos.toDouble())
                puntos.add((c.cxPt + cos(a).toFloat() * c.radioPt) to (c.cyPt + sin(a).toFloat() * c.radioPt))
            }
            compasAnguloPrevRad = angActual
            compasBarridoTotalRad += delta
            val grados = min(360, abs(Math.toDegrees(compasBarridoTotalRad)).roundToInt())
            val ultimo = puntos.last()
            medidaEnVivo = MedidaEnVivoInstrumento(
                docXPt = ultimo.first,
                docYPt = ultimo.second - 20f,
                texto = "${grados}°",
            )
            return puntos
        }

        // Proyección lineal exacta (Regla sup/inf o Escuadra 3 bordes)
        val proyectado = proyectarEnBordeActivo(docXPt, docYPt, modoTrazoGuiado)
        val distPt = hypot(proyectado.first - inicioGuiadoDocX, proyectado.second - inicioGuiadoDocY)
        val cm = distPt / ConstantesXopp.PT_POR_CM.toFloat()
        medidaEnVivo = if (distPt > 4f) {
            MedidaEnVivoInstrumento(
                docXPt = (inicioGuiadoDocX + proyectado.first) * 0.5f,
                docYPt = min(inicioGuiadoDocY, proyectado.second) - 18f,
                texto = String.format(Locale.US, "%.1f cm", cm),
            )
        } else {
            null
        }
        return listOf(proyectado)
    }

    val esTrazoLineaRectaGuiada: Boolean
        get() = modoTrazoGuiado in setOf(
            ModoImanTrazo.REGLA_SUP,
            ModoImanTrazo.REGLA_INF,
            ModoImanTrazo.ESCUADRA_HIPOTENUSA,
            ModoImanTrazo.ESCUADRA_CATETO_IZQ,
            ModoImanTrazo.ESCUADRA_CATETO_DER,
        )

    fun inicioLineaRectaDocPt(): Pair<Float, Float> = inicioGuiadoDocX to inicioGuiadoDocY

    private fun detectarImanInicial(docXPt: Float, docYPt: Float, tolPt: Float): PuntoImantado {
        when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> {
                val r = regla
                val (lx, ly) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                val mitadL = r.largoPt * 0.5f
                val mitadH = r.altoPt * 0.5f
                if (abs(lx) <= mitadL + 12f) {
                    val lxClamp = lx.coerceIn(-mitadL, mitadL)
                    if (abs(ly + mitadH) <= tolPt) {
                        val (gx, gy) = aGlobal(lxClamp, -mitadH, r.cxPt, r.cyPt, r.anguloGrados)
                        return PuntoImantado(gx, gy, ModoImanTrazo.REGLA_SUP)
                    }
                    if (abs(ly - mitadH) <= tolPt) {
                        val (gx, gy) = aGlobal(lxClamp, mitadH, r.cxPt, r.cyPt, r.anguloGrados)
                        return PuntoImantado(gx, gy, ModoImanTrazo.REGLA_INF)
                    }
                }
            }

            InstrumentoGeometrico.ESCUADRA -> {
                val s = escuadra
                val (lx, ly) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val mitadB = s.basePt * 0.5f
                // 1. Hipotenusa: (-mitadB, 0) -> (+mitadB, 0)
                if (abs(lx) <= mitadB + 12f && abs(ly) <= tolPt) {
                    val (gx, gy) = aGlobal(lx.coerceIn(-mitadB, mitadB), 0f, s.cxPt, s.cyPt, s.anguloGrados)
                    return PuntoImantado(gx, gy, ModoImanTrazo.ESCUADRA_HIPOTENUSA)
                }
                // 2. Cateto izquierdo: (-mitadB, 0) -> (0, altoPt)
                val pIzq = proyectarEnSegmento(lx, ly, -mitadB, 0f, 0f, s.altoPt)
                if (hypot(lx - pIzq.first, ly - pIzq.second) <= tolPt) {
                    val (gx, gy) = aGlobal(pIzq.first, pIzq.second, s.cxPt, s.cyPt, s.anguloGrados)
                    return PuntoImantado(gx, gy, ModoImanTrazo.ESCUADRA_CATETO_IZQ)
                }
                // 3. Cateto derecho: (+mitadB, 0) -> (0, altoPt)
                val pDer = proyectarEnSegmento(lx, ly, mitadB, 0f, 0f, s.altoPt)
                if (hypot(lx - pDer.first, ly - pDer.second) <= tolPt) {
                    val (gx, gy) = aGlobal(pDer.first, pDer.second, s.cxPt, s.cyPt, s.anguloGrados)
                    return PuntoImantado(gx, gy, ModoImanTrazo.ESCUADRA_CATETO_DER)
                }
            }

            InstrumentoGeometrico.COMPAS -> {
                val c = compas
                val d = hypot(docXPt - c.cxPt, docYPt - c.cyPt)
                if (abs(d - c.radioPt) <= tolPt * 1.25f && d > 1f) {
                    val gx = c.cxPt + ((docXPt - c.cxPt) / d) * c.radioPt
                    val gy = c.cyPt + ((docYPt - c.cyPt) / d) * c.radioPt
                    return PuntoImantado(gx, gy, ModoImanTrazo.COMPAS_ARO)
                }
            }

            InstrumentoGeometrico.NINGUNO -> Unit
        }

        val sx = if (imanCuadricula) snapCuadricula(docXPt) else docXPt
        val sy = if (imanCuadricula) snapCuadricula(docYPt) else docYPt
        return PuntoImantado(sx, sy, ModoImanTrazo.NINGUNO)
    }

    private fun proyectarEnBordeActivo(docXPt: Float, docYPt: Float, modo: ModoImanTrazo): Pair<Float, Float> {
        return when (modo) {
            ModoImanTrazo.REGLA_SUP -> {
                val r = regla
                val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                val mitad = r.largoPt * 0.5f
                aGlobal(lx.coerceIn(-mitad, mitad), -r.altoPt * 0.5f, r.cxPt, r.cyPt, r.anguloGrados)
            }
            ModoImanTrazo.REGLA_INF -> {
                val r = regla
                val (lx, _) = aLocal(docXPt, docYPt, r.cxPt, r.cyPt, r.anguloGrados)
                val mitad = r.largoPt * 0.5f
                aGlobal(lx.coerceIn(-mitad, mitad), r.altoPt * 0.5f, r.cxPt, r.cyPt, r.anguloGrados)
            }
            ModoImanTrazo.ESCUADRA_HIPOTENUSA -> {
                val s = escuadra
                val (lx, _) = aLocal(docXPt, docYPt, s.cxPt, s.cyPt, s.anguloGrados)
                val mitad = s.basePt * 0.5f
                aGlobal(lx.coerceIn(-mitad, mitad), 0f, s.cxPt, s.cyPt, s.anguloGrados)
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
            else -> docXPt to docYPt
        }
    }

    private fun centroYAnguloActual(): Triple<Float, Float, Float> = when (instrumentoActivo) {
        InstrumentoGeometrico.REGLA -> Triple(regla.cxPt, regla.cyPt, regla.anguloGrados)
        InstrumentoGeometrico.ESCUADRA -> Triple(escuadra.cxPt, escuadra.cyPt, escuadra.anguloGrados)
        InstrumentoGeometrico.COMPAS -> Triple(compas.cxPt, compas.cyPt, 0f)
        InstrumentoGeometrico.NINGUNO -> Triple(0f, 0f, 0f)
    }

    internal fun snapAngulo(grados: Float): Float {
        var norm = grados % 360f
        if (norm > 180f) norm -= 360f
        if (norm < -180f) norm += 360f
        if (!imanAngulos) return round(norm)
        val multiplo = (norm / 15f).roundToInt() * 15f
        return if (abs(norm - multiplo) <= 3.8f) multiplo else round(norm)
    }

    private fun snapCuadricula(valorPt: Float): Float {
        val paso = RenderizadorFondoSkia.PASO_CUADRICULA_PT
        return round(valorPt / paso) * paso
    }

    private fun aLocal(x: Float, y: Float, cx: Float, cy: Float, angDeg: Float): Pair<Float, Float> {
        val rad = Math.toRadians(angDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val dx = x - cx
        val dy = y - cy
        return (dx * c + dy * s) to (-dx * s + dy * c)
    }

    private fun aGlobal(lx: Float, ly: Float, cx: Float, cy: Float, angDeg: Float): Pair<Float, Float> {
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

    // --- Renderizado GPU Skia 1:1 con `diseno/ESPECIFICACION_DISENO.md` y `maqueta_papel_calmo.html` ---

    fun dibujarEnSkia(
        canvas: Canvas,
        camara: CamaraLienzoDesktop,
        modoNoche: Boolean,
    ) {
        if (instrumentoActivo == InstrumentoGeometrico.NINGUNO) return

        val pxPorPt = camara.pxPorPt
        val rulerFill = if (modoNoche) 0xC72A2D34.toInt() else 0xC7FCFAF6.toInt()
        val rulerStroke = if (modoNoche) 0x4DEAE8E3 else 0x421D1F24
        val inkArgb = if (modoNoche) 0xFFEAE8E3.toInt() else 0xFF1D1F24.toInt()
        val mutedArgb = if (modoNoche) 0xFF8E929B.toInt() else 0xFF73767C.toInt()
        val accentArgb = if (modoNoche) 0xFF5AA9FF.toInt() else 0xFF007AFF.toInt()
        val cardArgb = if (modoNoche) 0xFF212328.toInt() else 0xFFFCFBF8.toInt()
        val paperAltArgb = if (modoNoche) 0xFF23252B.toInt() else 0xFFF3EFE7.toInt()
        val borderArgb = if (modoNoche) 0x24FFFFFF else 0x221D1F24

        canvas.save()
        canvas.translate(camara.offsetXPx, camara.offsetYPx)
        canvas.scale(pxPorPt, pxPorPt)

        when (instrumentoActivo) {
            InstrumentoGeometrico.REGLA -> dibujarRegla(
                canvas, regla, rulerFill, rulerStroke, inkArgb, mutedArgb, accentArgb, cardArgb, paperAltArgb, borderArgb,
            )
            InstrumentoGeometrico.ESCUADRA -> dibujarEscuadra(
                canvas, escuadra, rulerFill, rulerStroke, inkArgb, mutedArgb, accentArgb, cardArgb, paperAltArgb, borderArgb,
            )
            InstrumentoGeometrico.COMPAS -> dibujarCompas(
                canvas, compas, inkArgb, mutedArgb, accentArgb, cardArgb, paperAltArgb, borderArgb,
            )
            InstrumentoGeometrico.NINGUNO -> Unit
        }

        // Píldora de medición en vivo (`X.X cm` / `XX°`) sin rotación
        val med = medidaEnVivo
        if (med != null) {
            dibujarPildoraTexto(
                canvas = canvas,
                cx = med.docXPt,
                cy = med.docYPt,
                texto = med.texto,
                fondoArgb = accentArgb,
                bordeArgb = 0x00000000,
                textoArgb = 0xFFFFFFFF.toInt(),
                anchoMin = 44f,
            )
        }

        canvas.restore()
    }

    private fun dibujarRegla(
        canvas: Canvas,
        r: EstadoReglaPt,
        rulerFill: Int,
        rulerStroke: Int,
        inkArgb: Int,
        mutedArgb: Int,
        accentArgb: Int,
        cardArgb: Int,
        paperAltArgb: Int,
        borderArgb: Int,
    ) {
        canvas.save()
        canvas.translate(r.cxPt, r.cyPt)
        canvas.rotate(r.anguloGrados)

        val halfL = r.largoPt * 0.5f
        val halfH = r.altoPt * 0.5f
        val rr = RRect.makeLTRB(-halfL, -halfH, halfL, halfH, 7f)

        Paint().use { p ->
            p.isAntiAlias = true
            p.mode = PaintMode.FILL
            p.color = rulerFill
            canvas.drawRRect(rr, p)

            p.mode = PaintMode.STROKE
            p.strokeWidth = 1.0f
            p.color = rulerStroke
            canvas.drawRRect(rr, p)

            // Marcas exactas cada 2 mm y cada 1 cm (`28.3465 pt`)
            val ptPorCm = ConstantesXopp.PT_POR_CM.toFloat()
            val pasoMm2 = ptPorCm / 5f
            val margen = 14f
            val limite = halfL - margen
            var x = -limite
            var idx = 0
            Font(typefaceUi, 7.5f).use { fontNum ->
                Paint().use { pTxt ->
                    pTxt.isAntiAlias = true
                    pTxt.color = conAlpha(mutedArgb, 0xB8)
                    while (x <= limite + 0.1f) {
                        val esCm = idx % 5 == 0
                        val tick = if (esCm) 8.5f else 4.2f
                        p.color = conAlpha(inkArgb, if (esCm) 0xA8 else 0x4D)
                        p.strokeWidth = if (esCm) 0.9f else 0.6f
                        canvas.drawLine(x, -halfH, x, -halfH + tick, p)
                        canvas.drawLine(x, halfH, x, halfH - tick, p)
                        if (esCm && idx > 0 && x < halfL - 52f && x > -halfL + 40f) {
                            canvas.drawString((idx / 5).toString(), x - 2.2f, -halfH + 16f, fontNum, pTxt)
                        }
                        x += pasoMm2
                        idx++
                    }
                }
            }

            // Barras azules `|` de alargamiento en extremos
            p.color = accentArgb
            p.strokeWidth = 2.0f
            p.strokeCap = PaintStrokeCap.ROUND
            canvas.drawLine(-halfL + 4.5f, -8.5f, -halfL + 4.5f, 8.5f, p)
            canvas.drawLine(halfL - 4.5f, -8.5f, halfL - 4.5f, 8.5f, p)
        }

        // Píldora central de ángulo (`0°`)
        val deg = ((r.anguloGrados.roundToInt() % 360) + 360) % 360
        dibujarPildoraTexto(canvas, 0f, 0f, "$deg°", cardArgb, borderArgb, inkArgb, anchoMin = 38f)

        // Manijas integradas directas: rotar `↻` (der.) y cerrar `×` (izq.)
        dibujarKnobRotar(canvas, halfL - 34f, 0f, cardArgb, accentArgb)
        dibujarKnobCerrar(canvas, -halfL + 24f, 0f, paperAltArgb, borderArgb, mutedArgb)

        canvas.restore()
    }

    private fun dibujarEscuadra(
        canvas: Canvas,
        s: EstadoEscuadraPt,
        rulerFill: Int,
        rulerStroke: Int,
        inkArgb: Int,
        mutedArgb: Int,
        accentArgb: Int,
        cardArgb: Int,
        paperAltArgb: Int,
        borderArgb: Int,
    ) {
        canvas.save()
        canvas.translate(s.cxPt, s.cyPt)
        canvas.rotate(s.anguloGrados)

        val halfB = s.basePt * 0.5f
        Path().use { tri ->
            tri.moveTo(-halfB, 0f)
            tri.lineTo(halfB, 0f)
            tri.lineTo(0f, s.altoPt)
            tri.closePath()

            Paint().use { p ->
                p.isAntiAlias = true
                p.mode = PaintMode.FILL
                p.color = rulerFill
                canvas.drawPath(tri, p)

                p.mode = PaintMode.STROKE
                p.strokeWidth = 1.1f
                p.color = rulerStroke
                canvas.drawPath(tri, p)

                // Guía central 90° punteada
                p.color = conAlpha(accentArgb, 0x85)
                p.strokeWidth = 0.9f
                p.pathEffect = PathEffect.makeDash(floatArrayOf(3.5f, 2.5f), 0f)
                canvas.drawLine(0f, 0f, 0f, s.altoPt, p)
                p.pathEffect = null

                // Arco transportador semicircular
                val rArc = s.altoPt * 0.44f
                p.color = conAlpha(inkArgb, 0x3D)
                canvas.drawArc(-rArc, -rArc, rArc, rArc, 0f, 180f, false, p)

                // Graduación simétrica en cm en la hipotenusa
                val ptPorCm = ConstantesXopp.PT_POR_CM.toFloat()
                val maxCm = floor((halfB - 12f) / ptPorCm).toInt()
                p.color = conAlpha(inkArgb, 0x9E)
                p.strokeWidth = 0.85f
                Font(typefaceUi, 7.2f).use { fontNum ->
                    Paint().use { pTxt ->
                        pTxt.isAntiAlias = true
                        pTxt.color = conAlpha(inkArgb, 0xAA)
                        for (cm in -maxCm..maxCm) {
                            val gx = cm * ptPorCm
                            canvas.drawLine(gx, 0f, gx, 7.5f, p)
                            val lbl = abs(cm).toString()
                            canvas.drawString(lbl, gx - lbl.length * 2.0f, 15.5f, fontNum, pTxt)
                        }
                    }
                }
            }
        }

        // Píldora ángulo + knobs directos (`↻`, `×`, y vértice `↕`)
        val deg = ((s.anguloGrados.roundToInt() % 360) + 360) % 360
        dibujarPildoraTexto(canvas, 0f, s.altoPt * 0.36f, "$deg°", cardArgb, borderArgb, inkArgb, anchoMin = 36f)
        dibujarKnobRotar(canvas, s.basePt * 0.22f, s.altoPt * 0.36f, cardArgb, accentArgb)
        dibujarKnobCerrar(canvas, -s.basePt * 0.22f, s.altoPt * 0.36f, paperAltArgb, borderArgb, mutedArgb)

        // Manija inferior de escalado `↕`
        val vy = s.altoPt - 14f
        Paint().use { p ->
            p.isAntiAlias = true
            p.mode = PaintMode.FILL
            p.color = cardArgb
            canvas.drawCircle(0f, vy, 7.2f, p)
            p.mode = PaintMode.STROKE
            p.strokeWidth = 1.3f
            p.color = accentArgb
            canvas.drawCircle(0f, vy, 7.2f, p)
            p.strokeCap = PaintStrokeCap.ROUND
            canvas.drawLine(0f, vy - 3.6f, 0f, vy + 3.6f, p)
            canvas.drawLine(-2.2f, vy - 1.6f, 0f, vy - 3.8f, p)
            canvas.drawLine(2.2f, vy - 1.6f, 0f, vy - 3.8f, p)
            canvas.drawLine(-2.2f, vy + 1.6f, 0f, vy + 3.8f, p)
            canvas.drawLine(2.2f, vy + 1.6f, 0f, vy + 3.8f, p)
        }

        canvas.restore()
    }

    private fun dibujarCompas(
        canvas: Canvas,
        c: EstadoCompasPt,
        inkArgb: Int,
        mutedArgb: Int,
        accentArgb: Int,
        cardArgb: Int,
        paperAltArgb: Int,
        borderArgb: Int,
    ) {
        val rad = Math.toRadians(c.anguloManijaGrados.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()
        val hx = c.cxPt + cosA * c.radioPt
        val hy = c.cyPt + sinA * c.radioPt

        Paint().use { p ->
            p.isAntiAlias = true
            // Aro punteado de guía
            p.mode = PaintMode.STROKE
            p.strokeWidth = 1.35f
            p.color = conAlpha(accentArgb, 0x80)
            p.pathEffect = PathEffect.makeDash(floatArrayOf(4.5f, 3.5f), 0f)
            canvas.drawCircle(c.cxPt, c.cyPt, c.radioPt, p)
            p.pathEffect = null

            // Brazo radial centro -> manija
            p.color = conAlpha(inkArgb, 0xB5)
            p.strokeWidth = 1.0f
            canvas.drawLine(c.cxPt, c.cyPt, hx, hy, p)

            // Pin central `⊕`
            p.mode = PaintMode.FILL
            p.color = cardArgb
            canvas.drawCircle(c.cxPt, c.cyPt, 7.5f, p)
            p.mode = PaintMode.STROKE
            p.strokeWidth = 1.7f
            p.color = accentArgb
            canvas.drawCircle(c.cxPt, c.cyPt, 7.5f, p)
            p.mode = PaintMode.FILL
            canvas.drawCircle(c.cxPt, c.cyPt, 2.2f, p)

            // Manija azul de radio `↔`
            p.mode = PaintMode.FILL
            p.color = accentArgb
            canvas.drawCircle(hx, hy, 8.8f, p)
            p.mode = PaintMode.STROKE
            p.strokeWidth = 1.6f
            p.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(hx, hy, 8.8f, p)
            p.strokeWidth = 1.3f
            p.strokeCap = PaintStrokeCap.ROUND
            canvas.drawLine(hx - 3.6f, hy, hx + 3.6f, hy, p)
            canvas.drawLine(hx - 1.8f, hy - 2.0f, hx - 3.8f, hy, p)
            canvas.drawLine(hx - 1.8f, hy + 2.0f, hx - 3.8f, hy, p)
            canvas.drawLine(hx + 1.8f, hy - 2.0f, hx + 3.8f, hy, p)
            canvas.drawLine(hx + 1.8f, hy + 2.0f, hx + 3.8f, hy, p)
        }

        // Píldora `r X.X cm`
        val rCm = c.radioPt / ConstantesXopp.PT_POR_CM.toFloat()
        val mx = (c.cxPt + hx) * 0.5f
        val my = (c.cyPt + hy) * 0.5f - 13f
        dibujarPildoraTexto(
            canvas = canvas,
            cx = mx,
            cy = my,
            texto = String.format(Locale.US, "r %.1f cm", rCm),
            fondoArgb = cardArgb,
            bordeArgb = borderArgb,
            textoArgb = inkArgb,
            anchoMin = 48f,
        )

        // Botón cerrar `×`
        dibujarKnobCerrar(canvas, c.cxPt - cosA * 24f, c.cyPt - sinA * 24f, paperAltArgb, borderArgb, mutedArgb)
    }

    private fun dibujarKnobRotar(canvas: Canvas, x: Float, y: Float, cardArgb: Int, accentArgb: Int) {
        Paint().use { p ->
            p.isAntiAlias = true
            p.mode = PaintMode.FILL
            p.color = cardArgb
            canvas.drawCircle(x, y, 9.8f, p)
            p.mode = PaintMode.STROKE
            p.strokeWidth = 1.4f
            p.color = accentArgb
            canvas.drawCircle(x, y, 9.8f, p)
            // Arco ↻
            p.strokeWidth = 1.3f
            p.strokeCap = PaintStrokeCap.ROUND
            canvas.drawArc(x - 4.3f, y - 4.3f, x + 4.3f, y + 4.3f, -52f, 295f, false, p)
            canvas.drawLine(x + 2.4f, y - 5.2f, x + 4.7f, y - 2.6f, p)
            canvas.drawLine(x + 4.7f, y - 2.6f, x + 1.4f, y - 2.1f, p)
        }
    }

    private fun dibujarKnobCerrar(canvas: Canvas, x: Float, y: Float, bgArgb: Int, borderArgb: Int, mutedArgb: Int) {
        Paint().use { p ->
            p.isAntiAlias = true
            p.mode = PaintMode.FILL
            p.color = bgArgb
            canvas.drawCircle(x, y, 8.2f, p)
            p.mode = PaintMode.STROKE
            p.strokeWidth = 0.9f
            p.color = borderArgb
            canvas.drawCircle(x, y, 8.2f, p)
            p.strokeWidth = 1.35f
            p.color = mutedArgb
            p.strokeCap = PaintStrokeCap.ROUND
            canvas.drawLine(x - 2.7f, y - 2.7f, x + 2.7f, y + 2.7f, p)
            canvas.drawLine(x + 2.7f, y - 2.7f, x - 2.7f, y + 2.7f, p)
        }
    }

    private fun dibujarPildoraTexto(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        texto: String,
        fondoArgb: Int,
        bordeArgb: Int,
        textoArgb: Int,
        anchoMin: Float,
    ) {
        Font(typefaceUi, 8.8f).use { font ->
            val anchoTexto = font.measureTextWidth(texto)
            val w = max(anchoMin, anchoTexto + 12f)
            val h = 16.5f
            val rr = RRect.makeLTRB(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f, h * 0.5f)
            Paint().use { p ->
                p.isAntiAlias = true
                p.mode = PaintMode.FILL
                p.color = fondoArgb
                canvas.drawRRect(rr, p)
                if (((bordeArgb ushr 24) and 0xFF) > 0) {
                    p.mode = PaintMode.STROKE
                    p.strokeWidth = 0.85f
                    p.color = bordeArgb
                    canvas.drawRRect(rr, p)
                }
                p.mode = PaintMode.FILL
                p.color = textoArgb
                canvas.drawString(texto, cx - anchoTexto * 0.5f, cy + 3.0f, font, p)
            }
        }
    }

    private fun conAlpha(argb: Int, alpha: Int): Int = ((alpha and 0xFF) shl 24) or (argb and 0x00FFFFFF)

    companion object {
        private val typefaceUi: Typeface? by lazy {
            try {
                FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.BOLD)
                    ?: FontMgr.default.matchFamilyStyle("Segoe UI", FontStyle.NORMAL)
                    ?: FontMgr.default.matchFamilyStyle(null, FontStyle.NORMAL)
            } catch (_: Throwable) {
                null
            }
        }
    }
}
