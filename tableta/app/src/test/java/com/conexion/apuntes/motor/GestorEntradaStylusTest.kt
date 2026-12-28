package com.conexion.apuntes.motor

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestorEntradaStylusTest {

    @Test
    fun puntaQuietaCicloCompleto130msAHaloY460msAInvocarBarraDescartandoTrazo() {
        val densidad = 2.0f // 8 dp = 16 px
        val m = MaquinaPuntaQuieta(densidad = densidad, umbralInvocacionMs = 460L)
        assertEquals(EstadoPuntaQuieta.IDLE, m.estado)

        m.iniciar(500f, 300f, tiempoMs = 1000L)
        assertEquals(EstadoPuntaQuieta.TENTATIVE_STROKE, m.estado)

        // Antes de 130 ms con micro-vibración (< 8 dp): sigue tentativo sin halo
        assertEquals(EventoPuntaQuieta.Ninguno, m.mover(503f, 302f, tiempoMs = 1100L))
        assertEquals(EstadoPuntaQuieta.TENTATIVE_STROKE, m.estado)

        // A los 130 ms entra en HOLD_HALO con progreso 0.0
        val ev130 = m.evaluarTiempo(1130L)
        assertTrue(ev130 is EventoPuntaQuieta.MostrarHalo)
        assertEquals(0f, (ev130 as EventoPuntaQuieta.MostrarHalo).progreso, 0.01f)
        assertEquals(EstadoPuntaQuieta.HOLD_HALO, m.estado)

        // A mitad de camino (130 + 165 = 295 ms) progreso ~0.5
        val evMid = m.evaluarTiempo(1295L)
        assertTrue(evMid is EventoPuntaQuieta.MostrarHalo)
        assertEquals(0.5f, (evMid as EventoPuntaQuieta.MostrarHalo).progreso, 0.02f)

        // A los 460 ms exactos invoca la barra flotante en el punto de origen
        val ev460 = m.evaluarTiempo(1460L)
        assertTrue(ev460 is EventoPuntaQuieta.InvocarBarra)
        assertEquals(500f, (ev460 as EventoPuntaQuieta.InvocarBarra).xPx, 0.01f)
        assertEquals(300f, ev460.yPx, 0.01f)
        assertEquals(EstadoPuntaQuieta.SUMMON_TOOLBAR, m.estado)

        // Al levantar el lápiz después de invocar barra NO debe consolidar mancha
        assertEquals(AccionAlSoltarLapiz.IGNORAR, m.finalizar())
        assertEquals(EstadoPuntaQuieta.IDLE, m.estado)
    }

    @Test
    fun puntaQuietaConservaToquesRapidosPuntosYTildesAntesDe460ms() {
        val m = MaquinaPuntaQuieta(densidad = 2.0f, umbralInvocacionMs = 460L)

        // Toque rápido < 130 ms (punto de "i")
        m.iniciar(200f, 200f, 1000L)
        assertEquals(EventoPuntaQuieta.Ninguno, m.evaluarTiempo(1080L))
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())

        // Tilde breve de 220 ms (incluso habiendo empezado brevemente el halo a 130 ms)
        m.iniciar(250f, 200f, 2000L)
        assertTrue(m.evaluarTiempo(2200L) is EventoPuntaQuieta.MostrarHalo)
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())
    }

    @Test
    fun puntaQuietaMovimientoNormalCancelaHaloSinPerderTrazoYRespetaUmbralConfigurable() {
        val densidad = 2.0f // 8 dp = 16 px
        val m = MaquinaPuntaQuieta(densidad = densidad, umbralInvocacionMs = 350L)

        // Empieza halo a 130 ms, luego el usuario empieza a escribir (>= 8 dp) -> oculta halo y dibuja
        m.iniciar(100f, 100f, 0L)
        assertTrue(m.evaluarTiempo(150L) is EventoPuntaQuieta.MostrarHalo)
        assertEquals(EventoPuntaQuieta.OcultarHalo, m.mover(120f, 100f, 160L))
        assertEquals(EstadoPuntaQuieta.DRAWING_STROKE, m.estado)
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())

        // Umbral 350 ms dispara antes que 460 ms
        m.iniciar(100f, 100f, 1000L)
        assertTrue(m.evaluarTiempo(1350L) is EventoPuntaQuieta.InvocarBarra)
        m.finalizar()

        // Umbral 700 ms no dispara a 460 ms sino a 700 ms
        m.umbralInvocacionMs = 700L
        m.iniciar(100f, 100f, 2000L)
        assertTrue(m.evaluarTiempo(2460L) is EventoPuntaQuieta.MostrarHalo)
        assertTrue(m.evaluarTiempo(2700L) is EventoPuntaQuieta.InvocarBarra)
        m.finalizar()
    }

    @Test
    fun puntaQuietaDistingueRecorridoDe30dpParaReconocedorDeFormasYRespetaBarraFijada() {
        val densidad = 2.0f // 30 dp = 60 px
        val m = MaquinaPuntaQuieta(densidad = densidad, umbralInvocacionMs = 460L)

        m.iniciar(100f, 100f, 0L)
        // Recorre 80 px (> 30 dp) en 100 ms -> entra en DRAWING_STROKE
        m.mover(140f, 100f, 50L)
        m.mover(180f, 100f, 100L)
        assertEquals(EstadoPuntaQuieta.DRAWING_STROKE, m.estado)

        // Se detiene 450 ms al final del trazo -> dispara MantenerParaForma (NUNCA InvocarBarra)
        val evForma = m.evaluarTiempo(550L)
        assertTrue("Debe emitir MantenerParaForma tras >=30dp + quietud, fue $evForma", evForma is EventoPuntaQuieta.MantenerParaForma)
        assertEquals(EstadoPuntaQuieta.SHAPE_HOLD_READY, m.estado)
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())

        // Con barra fijada (Pin), mantener quieto al inicio NUNCA invoca barra ni muestra halo
        m.barraFijada = true
        m.iniciar(100f, 100f, 1000L)
        assertEquals(EstadoPuntaQuieta.DRAWING_STROKE, m.estado)
        assertEquals(EventoPuntaQuieta.Ninguno, m.evaluarTiempo(1600L))
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())
    }

    @Test
    fun detectorTapMultidedoReconoceUndo2DedosRedo3DedosYRechazaPellizcoOLento() {
        val det = DetectorTapMultidedo(densidad = 2.0f)

        // Tap rápido 2 dedos -> Undo
        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 1000L)
        det.onDedoAbajo(1, 450f, 410f, totalDedos = 2, tiempoMs = 1020L)
        det.onDedoMovido(0, 304f, 403f) // leve temblor < 14 dp
        assertEquals(GestoTapMultidedo.UNDO_DOS_DEDOS, det.onTodosDedosArriba(1150L))

        // Tap rápido 3 dedos -> Redo
        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 2000L)
        det.onDedoAbajo(1, 400f, 400f, totalDedos = 2, tiempoMs = 2015L)
        det.onDedoAbajo(2, 500f, 400f, totalDedos = 3, tiempoMs = 2030L)
        assertEquals(GestoTapMultidedo.REDO_TRES_DEDOS, det.onTodosDedosArriba(2180L))

        // Pellizco (dedo se desplaza >= 14 dp = 28 px) -> NINGUNO
        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 3000L)
        det.onDedoAbajo(1, 450f, 400f, totalDedos = 2, tiempoMs = 3010L)
        det.onDedoMovido(1, 510f, 400f)
        assertEquals(GestoTapMultidedo.NINGUNO, det.onTodosDedosArriba(3120L))

        // Demasiado lento (> 320 ms) -> NINGUNO
        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 4000L)
        det.onDedoAbajo(1, 450f, 400f, totalDedos = 2, tiempoMs = 4010L)
        assertEquals(GestoTapMultidedo.NINGUNO, det.onTodosDedosArriba(4500L))

        // 1 solo dedo -> NINGUNO
        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 5000L)
        assertEquals(GestoTapMultidedo.NINGUNO, det.onTodosDedosArriba(5080L))
    }

    @Test
    fun filtroRechazoPalmaBloqueaPalmaAntesDuranteYDespuesDelLapizPermitiendoPellizcoLimpio() {
        val filtro = FiltroRechazoPalma(densidad = 2.0f) // umbral palma = 36 dp = 72 px

        assertTrue(filtro.esHerramientaLapiz(MotionEvent.TOOL_TYPE_STYLUS))
        assertTrue(filtro.esHerramientaLapiz(MotionEvent.TOOL_TYPE_ERASER))
        assertFalse(filtro.esHerramientaLapiz(MotionEvent.TOOL_TYPE_FINGER))

        // Palma apoyada (puntero 10) cuando llega el lápiz -> queda bloqueada incluso después de levantar el lápiz
        filtro.registrarInicioStylus(dedosActivosParaBloquear = listOf(10))
        assertTrue(filtro.debeRechazarDedoComoPalma(10, touchMajorPx = 20f, tiempoMs = 1000L, cantidadDedosActivos = 1))
        assertTrue(filtro.debeRechazarDedoComoPalma(11, touchMajorPx = 20f, tiempoMs = 1010L, cantidadDedosActivos = 2))

        filtro.registrarFinStylus(tiempoMs = 1200L)
        // Puntero 10 sigue bloqueado hasta que se levanta
        assertTrue(filtro.debeRechazarDedoComoPalma(10, touchMajorPx = 20f, tiempoMs = 1500L, cantidadDedosActivos = 1))
        filtro.liberarPuntero(10)
        filtro.liberarPuntero(11)

        // Durante ventana breve post-lápiz (1200 + 80 ms), un toque suelto se ignora pero un pellizco limpio de 2 dedos sí pasa
        assertTrue(filtro.debeRechazarDedoComoPalma(20, touchMajorPx = 18f, tiempoMs = 1280L, cantidadDedosActivos = 1))
        assertFalse(filtro.debeRechazarDedoComoPalma(21, touchMajorPx = 18f, tiempoMs = 1280L, cantidadDedosActivos = 2))

        // Contacto ancho de palma (>= 36 dp = 72 px) siempre se rechaza
        assertTrue(filtro.debeRechazarDedoComoPalma(30, touchMajorPx = 85f, tiempoMs = 5000L, cantidadDedosActivos = 1))

        // Durante hover del lápiz (<= 250 ms), un contacto suelto accidental se rechaza
        filtro.registrarHoverStylus(tiempoMs = 6000L)
        assertTrue(filtro.debeRechazarDedoComoPalma(31, touchMajorPx = 18f, tiempoMs = 6120L, cantidadDedosActivos = 1))
        assertFalse(filtro.debeRechazarDedoComoPalma(31, touchMajorPx = 18f, tiempoMs = 6400L, cantidadDedosActivos = 1))
    }
}
