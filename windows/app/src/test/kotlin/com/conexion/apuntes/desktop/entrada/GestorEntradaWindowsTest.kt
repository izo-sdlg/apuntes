package com.conexion.apuntes.desktop.entrada

import com.conexion.apuntes.motor.EstadoHaloPuntaQuieta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestorEntradaWindowsTest {

    private fun evPen(
        id: Int,
        accion: AccionPunteroWin,
        x: Float,
        y: Float,
        presion: Float = 0.5f,
        t: Long = 1000L,
        barril: Boolean = false,
        secundario: Boolean = false,
        borradorInv: Boolean = false,
    ) = EventoPunteroWin(
        pointerId = id,
        tipo = TipoPunteroWin.PEN,
        accion = accion,
        xPx = x,
        yPx = y,
        presion = presion,
        tiltX = 0f,
        tiltY = 0f,
        botonBarril = barril,
        botonSecundario = secundario,
        borradorInvertido = borradorInv,
        enContacto = accion == AccionPunteroWin.DOWN || accion == AccionPunteroWin.MOVE,
        tienePresion = true,
        tieneTilt = false,
        esSubpixelHimetric = true,
        contactoAnchoPx = 0f,
        contactoAltoPx = 0f,
        penFlagsCrudo = 0,
        penMaskCrudo = 1,
        pointerFlagsCrudo = 0,
        tiempoMs = t,
        esHistorico = false,
    )

    private fun evTouch(
        id: Int,
        accion: AccionPunteroWin,
        x: Float,
        y: Float,
        rcPx: Float = 0f,
        t: Long = 1000L,
    ) = EventoPunteroWin(
        pointerId = id,
        tipo = TipoPunteroWin.TOUCH,
        accion = accion,
        xPx = x,
        yPx = y,
        presion = 0f,
        tiltX = 0f,
        tiltY = 0f,
        botonBarril = false,
        botonSecundario = false,
        borradorInvertido = false,
        enContacto = accion == AccionPunteroWin.DOWN || accion == AccionPunteroWin.MOVE,
        tienePresion = false,
        tieneTilt = false,
        esSubpixelHimetric = false,
        contactoAnchoPx = rcPx,
        contactoAltoPx = rcPx,
        penFlagsCrudo = 0,
        penMaskCrudo = 0,
        pointerFlagsCrudo = 0,
        tiempoMs = t,
        esHistorico = false,
    )

    @Test
    fun modo2en1RechazaPalmaDuranteHoverYTrazoPermitePaneo1DedoZoom2DedosYTapsUndoRedo() {
        var trazosIniciados = 0
        var trazosFinalizados = 0
        var panAcumX = 0f
        var panAcumY = 0f
        var zoomFactor = 1f
        var undos = 0
        var redos = 0

        val cb = object : CallbacksEntradaWindows {
            override fun alIniciarTrazo(xPx: Float, yPx: Float, presion: Float, borradorRapido: Boolean): Boolean {
                trazosIniciados++
                return true
            }
            override fun alFinalizarTrazo() { trazosFinalizados++ }
            override fun alPanear(dxPx: Float, dyPx: Float) { panAcumX += dxPx; panAcumY += dyPx }
            override fun alZoomEnFoco(factor: Float, focoXPx: Float, focoYPx: Float) { zoomFactor *= factor }
            override fun alDeshacer() { undos++ }
            override fun alRehacer() { redos++ }
        }

        val gestor = GestorEntradaWindows(cb, densidadInicial = 1.25f)
        gestor.modoTablet2en1 = true

        // 1. Hover del lápiz rechaza palma suelta incluso cuando rcContact == 0 (IdeaPad 5)
        gestor.procesarEvento(evPen(1, AccionPunteroWin.HOVER_MOVE, 300f, 300f, t = 1000L))
        gestor.procesarEvento(evTouch(10, AccionPunteroWin.DOWN, 420f, 500f, rcPx = 0f, t = 1100L))
        gestor.procesarEvento(evTouch(10, AccionPunteroWin.MOVE, 460f, 520f, rcPx = 0f, t = 1120L))
        gestor.procesarEvento(evTouch(10, AccionPunteroWin.UP, 460f, 520f, rcPx = 0f, t = 1140L))
        assertEquals(0f, panAcumX, 0.01f)

        // 2. Escribir con lápiz mientras palma intenta tocar -> cero paneo, trazo limpio
        gestor.procesarEvento(evPen(1, AccionPunteroWin.DOWN, 300f, 300f, 0.4f, t = 1200L))
        gestor.procesarEvento(evTouch(11, AccionPunteroWin.DOWN, 500f, 500f, rcPx = 0f, t = 1210L))
        gestor.procesarEvento(evPen(1, AccionPunteroWin.MOVE, 350f, 320f, 0.7f, t = 1230L))
        gestor.procesarEvento(evPen(1, AccionPunteroWin.UP, 360f, 325f, 0.1f, t = 1260L))
        gestor.procesarEvento(evTouch(11, AccionPunteroWin.UP, 500f, 500f, rcPx = 0f, t = 1300L))
        assertEquals(1, trazosIniciados)
        assertEquals(1, trazosFinalizados)
        assertEquals(0f, panAcumX, 0.01f)

        // 3. Después de levantar el lápiz (> 300ms): 1 dedo panea limpiamente
        gestor.procesarEvento(evTouch(20, AccionPunteroWin.DOWN, 200f, 200f, t = 2000L))
        gestor.procesarEvento(evTouch(20, AccionPunteroWin.MOVE, 240f, 260f, t = 2020L))
        gestor.procesarEvento(evTouch(20, AccionPunteroWin.UP, 240f, 260f, t = 2040L))
        assertEquals(40f, panAcumX, 0.01f)
        assertEquals(60f, panAcumY, 0.01f)

        // 4. Pellizco 2 dedos -> zoom > 1.3x
        gestor.procesarEvento(evTouch(30, AccionPunteroWin.DOWN, 200f, 300f, t = 3000L))
        gestor.procesarEvento(evTouch(31, AccionPunteroWin.DOWN, 300f, 300f, t = 3010L))
        gestor.procesarEvento(evTouch(31, AccionPunteroWin.MOVE, 350f, 300f, t = 3040L))
        gestor.procesarEvento(evTouch(30, AccionPunteroWin.UP, 200f, 300f, t = 3080L))
        gestor.procesarEvento(evTouch(31, AccionPunteroWin.UP, 350f, 300f, t = 3090L))
        assertTrue("Zoom de pellizco debe aumentar, fue $zoomFactor", zoomFactor > 1.3f)

        // 5. Tap rápido 2 dedos = Undo, 3 dedos = Redo
        gestor.procesarEvento(evTouch(40, AccionPunteroWin.DOWN, 200f, 200f, t = 4000L))
        gestor.procesarEvento(evTouch(41, AccionPunteroWin.DOWN, 280f, 200f, t = 4015L))
        gestor.procesarEvento(evTouch(40, AccionPunteroWin.UP, 201f, 200f, t = 4100L))
        gestor.procesarEvento(evTouch(41, AccionPunteroWin.UP, 281f, 200f, t = 4110L))
        assertEquals(1, undos)

        gestor.procesarEvento(evTouch(50, AccionPunteroWin.DOWN, 200f, 200f, t = 5000L))
        gestor.procesarEvento(evTouch(51, AccionPunteroWin.DOWN, 260f, 200f, t = 5010L))
        gestor.procesarEvento(evTouch(52, AccionPunteroWin.DOWN, 320f, 200f, t = 5020L))
        gestor.procesarEvento(evTouch(50, AccionPunteroWin.UP, 200f, 200f, t = 5100L))
        gestor.procesarEvento(evTouch(51, AccionPunteroWin.UP, 260f, 200f, t = 5105L))
        gestor.procesarEvento(evTouch(52, AccionPunteroWin.UP, 320f, 200f, t = 5110L))
        assertEquals(1, redos)
    }

    @Test
    fun botonesLateralesYPuntaQuietaFuncionanCorrectamente() {
        var ultimoBorradorRapido = false
        var barraInvocada = 0
        var cancelados = 0
        var haloVisto = false

        val cb = object : CallbacksEntradaWindows {
            override fun alIniciarTrazo(xPx: Float, yPx: Float, presion: Float, borradorRapido: Boolean): Boolean {
                ultimoBorradorRapido = borradorRapido
                return true
            }
            override fun alCancelarTrazo() { cancelados++ }
            override fun alCambiarHaloPuntaQuieta(halo: EstadoHaloPuntaQuieta) {
                if (halo.visible) haloVisto = true
            }
            override fun alInvocarBarraFlotante(xPx: Float, yPx: Float) { barraInvocada++ }
        }

        val gestor = GestorEntradaWindows(cb, densidadInicial = 1.25f)
        gestor.modoTablet2en1 = true

        // Botón barril mantenido -> borrador rápido
        gestor.procesarEvento(evPen(1, AccionPunteroWin.DOWN, 100f, 100f, barril = true, t = 1000L))
        assertTrue(ultimoBorradorRapido)
        gestor.procesarEvento(evPen(1, AccionPunteroWin.UP, 120f, 100f, barril = true, t = 1100L))

        // Punta quieta 460ms sin mover -> muestra halo, cancela trazo tentativo e invoca barra
        gestor.procesarEvento(evPen(2, AccionPunteroWin.DOWN, 200f, 200f, t = 2000L))
        assertFalse(ultimoBorradorRapido)
        gestor.avanzarFrame(ahoraMs = 2250L, dtSeg = 0.016f)
        assertTrue(haloVisto)
        gestor.avanzarFrame(ahoraMs = 2500L, dtSeg = 0.016f)
        assertEquals(1, cancelados)
        assertEquals(1, barraInvocada)
        gestor.procesarEvento(evPen(2, AccionPunteroWin.UP, 200f, 200f, t = 2550L))
    }

    @Test
    fun puntaQuietaFuncionaEnModoEscritorioTabletaGraficaYSeRespetaPin() {
        var barraInvocada = 0
        var cancelados = 0
        var finalizados = 0
        var ultimoProgresoHalo = 0f

        val cb = object : CallbacksEntradaWindows {
            override fun alIniciarTrazo(xPx: Float, yPx: Float, presion: Float, borradorRapido: Boolean): Boolean = true
            override fun alFinalizarTrazo() { finalizados++ }
            override fun alCancelarTrazo() { cancelados++ }
            override fun alCambiarHaloPuntaQuieta(halo: EstadoHaloPuntaQuieta) {
                if (halo.visible) ultimoProgresoHalo = halo.progreso
            }
            override fun alInvocarBarraFlotante(xPx: Float, yPx: Float) { barraInvocada++ }
        }

        val gestor = GestorEntradaWindows(cb, densidadInicial = 1.0f)
        gestor.modoTablet2en1 = false // Modo Escritorio (PC + tableta gráfica)
        gestor.barraFijada = false

        // 1. Mantener punta apoyada en tableta gráfica -> halo progresivo y barra en punta sin manchar
        gestor.procesarEvento(evPen(7, AccionPunteroWin.DOWN, 420f, 310f, t = 5000L))
        gestor.avanzarFrame(ahoraMs = 5260L, dtSeg = 0.016f)
        assertTrue("El halo debe mostrarse en Modo Escritorio con barra desfijada", ultimoProgresoHalo > 0.2f)
        gestor.avanzarFrame(ahoraMs = 5500L, dtSeg = 0.016f)
        assertEquals(1, cancelados)
        assertEquals(1, barraInvocada)
        gestor.procesarEvento(evPen(7, AccionPunteroWin.UP, 420f, 310f, t = 5560L))
        assertEquals(0, finalizados)

        // 2. Si el usuario fija la barra con Pin, mantener apoyado NO invoca barra ni descarta el punto
        gestor.barraFijada = true
        gestor.procesarEvento(evPen(8, AccionPunteroWin.DOWN, 420f, 310f, t = 6000L))
        gestor.avanzarFrame(ahoraMs = 6600L, dtSeg = 0.016f)
        assertEquals(1, barraInvocada)
        gestor.procesarEvento(evPen(8, AccionPunteroWin.UP, 420f, 310f, t = 6650L))
        assertEquals(1, finalizados)

        // 3. Mouse / tableta emulando mouse con barra desfijada también invoca «Punta quieta»
        gestor.barraFijada = false
        assertTrue(gestor.iniciarMouseCompose(300f, 300f, 7000L))
        gestor.avanzarFrame(ahoraMs = 7500L, dtSeg = 0.016f)
        assertEquals(2, barraInvocada)
        gestor.finalizarMouseCompose()
    }

    @Test
    fun tap3DedosRedoFuncionaConDesfaseYConCancelEstacionarioWindows11SinDispararseEnSwipe() {
        var redos = 0
        val cb = object : CallbacksEntradaWindows {
            override fun alRehacer() { redos++ }
        }
        val gestor = GestorEntradaWindows(cb, densidadInicial = 1.25f)
        gestor.modoTablet2en1 = true

        // 1. Tap 3 dedos ligeramente escalonado (dedo 1 sube justo antes de que baje dedo 3)
        gestor.procesarEvento(evTouch(101, AccionPunteroWin.DOWN, 200f, 300f, t = 1000L))
        gestor.procesarEvento(evTouch(102, AccionPunteroWin.DOWN, 260f, 300f, t = 1020L))
        gestor.procesarEvento(evTouch(101, AccionPunteroWin.UP, 204f, 302f, t = 1090L))
        gestor.procesarEvento(evTouch(103, AccionPunteroWin.DOWN, 320f, 300f, t = 1105L))
        gestor.procesarEvento(evTouch(102, AccionPunteroWin.UP, 265f, 303f, t = 1160L))
        gestor.procesarEvento(evTouch(103, AccionPunteroWin.UP, 324f, 304f, t = 1190L))
        assertEquals("Tap 3 dedos escalonado debe disparar Redo", 1, redos)

        // 2. Tap 3 dedos estacionario cancelado por DWM Windows 11 (WM_POINTERCAPTURECHANGED)
        gestor.procesarEvento(evTouch(201, AccionPunteroWin.DOWN, 200f, 300f, t = 2000L))
        gestor.procesarEvento(evTouch(202, AccionPunteroWin.DOWN, 260f, 300f, t = 2010L))
        gestor.procesarEvento(evTouch(203, AccionPunteroWin.DOWN, 320f, 300f, t = 2020L))
        gestor.procesarEvento(evTouch(201, AccionPunteroWin.CANCEL, 202f, 301f, t = 2090L))
        gestor.procesarEvento(evTouch(202, AccionPunteroWin.CANCEL, 262f, 301f, t = 2092L))
        gestor.procesarEvento(evTouch(203, AccionPunteroWin.CANCEL, 322f, 301f, t = 2094L))
        assertEquals("Tap 3 dedos estacionario con CANCEL DWM debe disparar exactamente 1 Redo", 2, redos)

        // 3. Swipe real de 3 dedos (movimiento > 22dp) cancelado por Windows -> NO debe disparar Redo
        gestor.procesarEvento(evTouch(301, AccionPunteroWin.DOWN, 200f, 300f, t = 3000L))
        gestor.procesarEvento(evTouch(302, AccionPunteroWin.DOWN, 260f, 300f, t = 3010L))
        gestor.procesarEvento(evTouch(303, AccionPunteroWin.DOWN, 320f, 300f, t = 3015L))
        gestor.procesarEvento(evTouch(301, AccionPunteroWin.MOVE, 200f, 220f, t = 3080L))
        gestor.procesarEvento(evTouch(301, AccionPunteroWin.CANCEL, 200f, 220f, t = 3100L))
        assertEquals("Swipe real de 3 dedos no debe disparar Redo", 2, redos)
    }
}
