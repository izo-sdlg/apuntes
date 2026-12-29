package com.conexion.apuntes.motor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntradaPuraTest {

    @Test
    fun puntaQuietaCicloCompleto130msAHaloY460msAInvocarBarraDescartandoTrazo() {
        val densidad = 2.0f // 8 dp = 16 px
        val m = MaquinaPuntaQuieta(densidad = densidad, umbralInvocacionMs = 460L)
        assertEquals(EstadoPuntaQuieta.IDLE, m.estado)

        m.iniciar(500f, 300f, tiempoMs = 1000L)
        assertEquals(EstadoPuntaQuieta.TENTATIVE_STROKE, m.estado)

        assertEquals(EventoPuntaQuieta.Ninguno, m.mover(503f, 302f, tiempoMs = 1100L))
        assertEquals(EstadoPuntaQuieta.TENTATIVE_STROKE, m.estado)

        val ev130 = m.evaluarTiempo(1130L)
        assertTrue(ev130 is EventoPuntaQuieta.MostrarHalo)
        assertEquals(0f, (ev130 as EventoPuntaQuieta.MostrarHalo).progreso, 0.01f)
        assertEquals(EstadoPuntaQuieta.HOLD_HALO, m.estado)

        val evMid = m.evaluarTiempo(1295L)
        assertTrue(evMid is EventoPuntaQuieta.MostrarHalo)
        assertEquals(0.5f, (evMid as EventoPuntaQuieta.MostrarHalo).progreso, 0.02f)

        val ev460 = m.evaluarTiempo(1460L)
        assertTrue(ev460 is EventoPuntaQuieta.InvocarBarra)
        assertEquals(500f, (ev460 as EventoPuntaQuieta.InvocarBarra).xPx, 0.01f)
        assertEquals(300f, ev460.yPx, 0.01f)
        assertEquals(EstadoPuntaQuieta.SUMMON_TOOLBAR, m.estado)

        assertEquals(AccionAlSoltarLapiz.IGNORAR, m.finalizar())
        assertEquals(EstadoPuntaQuieta.IDLE, m.estado)
    }

    @Test
    fun puntaQuietaConservaToquesRapidosPuntosYTildesAntesDe460ms() {
        val m = MaquinaPuntaQuieta(densidad = 2.0f, umbralInvocacionMs = 460L)

        m.iniciar(200f, 200f, 1000L)
        assertEquals(EventoPuntaQuieta.Ninguno, m.evaluarTiempo(1080L))
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())

        m.iniciar(250f, 200f, 2000L)
        assertTrue(m.evaluarTiempo(2200L) is EventoPuntaQuieta.MostrarHalo)
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())
    }

    @Test
    fun puntaQuietaMovimientoNormalCancelaHaloSinPerderTrazoYRespetaUmbralConfigurable() {
        val densidad = 2.0f
        val m = MaquinaPuntaQuieta(densidad = densidad, umbralInvocacionMs = 350L)

        m.iniciar(100f, 100f, 0L)
        assertTrue(m.evaluarTiempo(150L) is EventoPuntaQuieta.MostrarHalo)
        assertEquals(EventoPuntaQuieta.OcultarHalo, m.mover(120f, 100f, 160L))
        assertEquals(EstadoPuntaQuieta.DRAWING_STROKE, m.estado)
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())

        m.iniciar(100f, 100f, 1000L)
        assertTrue(m.evaluarTiempo(1350L) is EventoPuntaQuieta.InvocarBarra)
        m.finalizar()

        m.umbralInvocacionMs = 700L
        m.iniciar(100f, 100f, 2000L)
        assertTrue(m.evaluarTiempo(2460L) is EventoPuntaQuieta.MostrarHalo)
        assertTrue(m.evaluarTiempo(2700L) is EventoPuntaQuieta.InvocarBarra)
        m.finalizar()
    }

    @Test
    fun puntaQuietaDistingueRecorridoDe30dpParaReconocedorDeFormasYRespetaBarraFijada() {
        val densidad = 2.0f
        val m = MaquinaPuntaQuieta(densidad = densidad, umbralInvocacionMs = 460L)

        m.iniciar(100f, 100f, 0L)
        m.mover(140f, 100f, 50L)
        m.mover(180f, 100f, 100L)
        assertEquals(EstadoPuntaQuieta.DRAWING_STROKE, m.estado)

        val evForma = m.evaluarTiempo(550L)
        assertTrue(evForma is EventoPuntaQuieta.MantenerParaForma)
        assertEquals(EstadoPuntaQuieta.SHAPE_HOLD_READY, m.estado)
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())

        m.barraFijada = true
        m.iniciar(100f, 100f, 1000L)
        assertEquals(EstadoPuntaQuieta.DRAWING_STROKE, m.estado)
        assertEquals(EventoPuntaQuieta.Ninguno, m.evaluarTiempo(1600L))
        assertEquals(AccionAlSoltarLapiz.CONSERVAR_TRAZO, m.finalizar())
    }

    @Test
    fun detectorTapMultidedoReconoceUndo2DedosRedo3DedosYRechazaPellizcoOLento() {
        val det = DetectorTapMultidedo(densidad = 2.0f)

        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 1000L)
        det.onDedoAbajo(1, 450f, 410f, totalDedos = 2, tiempoMs = 1020L)
        det.onDedoMovido(0, 304f, 403f)
        assertEquals(GestoTapMultidedo.UNDO_DOS_DEDOS, det.onTodosDedosArriba(1150L))

        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 2000L)
        det.onDedoAbajo(1, 400f, 400f, totalDedos = 2, tiempoMs = 2015L)
        det.onDedoAbajo(2, 500f, 400f, totalDedos = 3, tiempoMs = 2030L)
        assertEquals(GestoTapMultidedo.REDO_TRES_DEDOS, det.onTodosDedosArriba(2180L))

        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 3000L)
        det.onDedoAbajo(1, 450f, 400f, totalDedos = 2, tiempoMs = 3010L)
        det.onDedoMovido(1, 510f, 400f)
        assertEquals(GestoTapMultidedo.NINGUNO, det.onTodosDedosArriba(3120L))

        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 4000L)
        det.onDedoAbajo(1, 450f, 400f, totalDedos = 2, tiempoMs = 4010L)
        assertEquals(GestoTapMultidedo.NINGUNO, det.onTodosDedosArriba(4500L))

        det.onDedoAbajo(0, 300f, 400f, totalDedos = 1, tiempoMs = 5000L)
        assertEquals(GestoTapMultidedo.NINGUNO, det.onTodosDedosArriba(5080L))
    }

    @Test
    fun filtroRechazoPalmaBloqueaPalmaAntesDuranteYDespuesDelLapizPermitiendoPellizcoLimpio() {
        val filtro = FiltroRechazoPalma(densidad = 2.0f)

        assertTrue(filtro.esHerramientaLapiz(FiltroRechazoPalma.TOOL_TYPE_STYLUS))
        assertTrue(filtro.esHerramientaLapiz(FiltroRechazoPalma.TOOL_TYPE_ERASER))
        assertFalse(filtro.esHerramientaLapiz(FiltroRechazoPalma.TOOL_TYPE_FINGER))

        filtro.registrarInicioStylus(dedosActivosParaBloquear = listOf(10))
        assertTrue(filtro.debeRechazarDedoComoPalma(10, touchMajorPx = 20f, tiempoMs = 1000L, cantidadDedosActivos = 1))
        assertTrue(filtro.debeRechazarDedoComoPalma(11, touchMajorPx = 20f, tiempoMs = 1010L, cantidadDedosActivos = 2))

        filtro.registrarFinStylus(tiempoMs = 1200L)
        assertTrue(filtro.debeRechazarDedoComoPalma(10, touchMajorPx = 20f, tiempoMs = 1500L, cantidadDedosActivos = 1))
        filtro.liberarPuntero(10)
        filtro.liberarPuntero(11)

        assertTrue(filtro.debeRechazarDedoComoPalma(20, touchMajorPx = 18f, tiempoMs = 1280L, cantidadDedosActivos = 1))
        assertFalse(filtro.debeRechazarDedoComoPalma(21, touchMajorPx = 18f, tiempoMs = 1280L, cantidadDedosActivos = 2))

        assertTrue(filtro.debeRechazarDedoComoPalma(30, touchMajorPx = 85f, tiempoMs = 5000L, cantidadDedosActivos = 1))

        filtro.registrarHoverStylus(tiempoMs = 6000L)
        assertTrue(filtro.debeRechazarDedoComoPalma(31, touchMajorPx = 18f, tiempoMs = 6120L, cantidadDedosActivos = 1))
        assertFalse(filtro.debeRechazarDedoComoPalma(31, touchMajorPx = 18f, tiempoMs = 6400L, cantidadDedosActivos = 1))
    }
}
