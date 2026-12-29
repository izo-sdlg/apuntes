package com.conexion.apuntes.desktop.entrada

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PuenteWinInkTest {

    @Test
    fun dllNativaCargaLimpiaEnWindowsYReportaVersionYSlateMode() {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        if (!os.contains("win")) return

        val puente = PuenteWinInk()
        assertTrue(
            "apuntes_winink.dll debe cargar limpiamente en JVM Windows (error=${puente.estadoCarga.error})",
            puente.disponible,
        )
        assertNotNull(puente.estadoCarga.versionNativa)
        assertTrue(puente.estadoCarga.versionNativa!!.contains("apuntes_winink"))

        val slate = puente.obtenerSlateModeRaw()
        assertTrue("SM_CONVERTIBLESLATEMODE debe ser 0 o 1 en Windows, fue $slate", slate == 0 || slate == 1)

        // Sin hook instalado, drenar devuelve lista vacía sin errores
        assertTrue(puente.drenarEventos().isEmpty())
        assertFalse(puente.consumirCambioSlateMode())

        // Instalar hook real sobre una ventana Swing visible
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            val frame = javax.swing.JFrame("Prueba Hook WinInk")
            try {
                javax.swing.SwingUtilities.invokeAndWait {
                    frame.setSize(320, 240)
                    frame.isVisible = true
                }
                Thread.sleep(150)
                val instalado = puente.instalarEnVentana(frame)
                assertTrue("instalarEnVentana debe devolver true, detalle=${puente.detalleHook}", instalado)
                assertTrue("hwndRoot debe ser != 0, detalle=${puente.detalleHook}", puente.hwndRoot != 0L)
                assertTrue("DPI debe ser >= 96", puente.obtenerDpiVentana() >= 96)
            } finally {
                puente.desinstalar()
                javax.swing.SwingUtilities.invokeAndWait { frame.dispose() }
            }
        }
    }

    @Test
    fun detectorModoDispositivoResuelveBisagra360PcSinTactilYOverrideManual() {
        // Caso 1: PC de escritorio sin táctil integrada (incluso si SM_CONVERTIBLESLATEMODE == 0) -> Escritorio
        val detectorPc = DetectorModoDispositivo(
            proveedorSlateMode = { 0 },
            proveedorTactilIntegrada = { false },
        )
        assertEquals(ModoDispositivoActivo.ESCRITORIO, detectorPc.estado.value.modoActivo)
        assertFalse(detectorPc.estado.value.esTablet2en1)

        // Caso 2: Lenovo IdeaPad 5 2-en-1 con pantalla táctil integrada
        var slateSimulado = 1 // Laptop desplegada
        val detector = DetectorModoDispositivo(
            proveedorSlateMode = { slateSimulado },
            proveedorTactilIntegrada = { true },
        )

        assertEquals(PreferenciaModoDispositivo.AUTO, detector.estado.value.preferencia)
        assertEquals(ModoDispositivoActivo.ESCRITORIO, detector.estado.value.modoActivo)
        assertFalse(detector.estado.value.esTablet2en1)

        // Doblar bisagra 360° en Lenovo IdeaPad 5 -> SM_CONVERTIBLESLATEMODE = 0
        slateSimulado = 0
        val trasDoblar = detector.refrescarDesdeSistema()
        assertEquals(ModoDispositivoActivo.TABLET_2EN1, trasDoblar.modoActivo)
        assertTrue(trasDoblar.esTablet2en1)

        // Override manual a Escritorio ignora bisagra plegada
        detector.cambiarPreferencia(PreferenciaModoDispositivo.ESCRITORIO)
        assertEquals(ModoDispositivoActivo.ESCRITORIO, detector.estado.value.modoActivo)

        // Override manual a 2-en-1 ignora PC escritorio
        slateSimulado = 1
        detector.cambiarPreferencia(PreferenciaModoDispositivo.TABLET_2EN1)
        assertEquals(ModoDispositivoActivo.TABLET_2EN1, detector.estado.value.modoActivo)

        // Volver a Auto refleja estado actual de bisagra (1 -> Escritorio)
        detector.cambiarPreferencia(PreferenciaModoDispositivo.AUTO)
        assertEquals(ModoDispositivoActivo.ESCRITORIO, detector.estado.value.modoActivo)
    }

    @Test
    fun eventoPunteroWinCalculaContactoMayorYClasificaTipo() {
        val touchPalma = EventoPunteroWin(
            pointerId = 7,
            tipo = TipoPunteroWin.TOUCH,
            accion = AccionPunteroWin.DOWN,
            xPx = 420.5f,
            yPx = 310.25f,
            presion = 0.0f,
            tiltX = 0f,
            tiltY = 0f,
            botonBarril = false,
            botonSecundario = false,
            borradorInvertido = false,
            enContacto = true,
            tienePresion = false,
            tieneTilt = false,
            esSubpixelHimetric = false,
            contactoAnchoPx = 58f,
            contactoAltoPx = 92f,
            penFlagsCrudo = 0,
            penMaskCrudo = 1,
            pointerFlagsCrudo = 0x10002,
            tiempoMs = 1000L,
            esHistorico = false,
        )
        assertTrue(touchPalma.esTactil)
        assertFalse(touchPalma.esLapiz)
        assertEquals(92f, touchPalma.contactoMayorPx, 0.01f)
    }

    @Test
    fun acumuladorDiagnosticoRegistraPresionBotonesPalmaYGeneraJsonValido() {
        val acum = AcumuladorDiagnosticoLapiz(escalaDpiProveedor = { 1.5f })
        val evTouchPalma = EventoPunteroWin(
            pointerId = 10,
            tipo = TipoPunteroWin.TOUCH,
            accion = AccionPunteroWin.DOWN,
            xPx = 300f,
            yPx = 400f,
            presion = 0f,
            tiltX = 0f,
            tiltY = 0f,
            botonBarril = false,
            botonSecundario = false,
            borradorInvertido = false,
            enContacto = true,
            tienePresion = false,
            tieneTilt = false,
            esSubpixelHimetric = false,
            contactoAnchoPx = 80f,
            contactoAltoPx = 95f,
            penFlagsCrudo = 0,
            penMaskCrudo = 1,
            pointerFlagsCrudo = 0x10002,
            tiempoMs = 1000L,
            esHistorico = false,
        )
        val evPenBarril = EventoPunteroWin(
            pointerId = 20,
            tipo = TipoPunteroWin.PEN,
            accion = AccionPunteroWin.DOWN,
            xPx = 350.25f,
            yPx = 360.75f,
            presion = 0.625f,
            tiltX = -15f,
            tiltY = 22f,
            botonBarril = true,
            botonSecundario = false,
            borradorInvertido = false,
            enContacto = true,
            tienePresion = true,
            tieneTilt = true,
            esSubpixelHimetric = true,
            contactoAnchoPx = 0f,
            contactoAltoPx = 0f,
            penFlagsCrudo = 0x1,
            penMaskCrudo = 0x7,
            pointerFlagsCrudo = 0x10002,
            tiempoMs = 1005L,
            esHistorico = false,
        )

        acum.procesarLote(listOf(evTouchPalma, evPenBarril))
        acum.registrarCambioSlateMode(0)

        assertEquals(2L, acum.totalEventos)
        assertEquals(1L, acum.totalPen)
        assertEquals(1L, acum.totalTouch)
        assertEquals(1L, acum.totalPenConTouchSimultaneo)
        assertTrue(acum.vioBotonBarril)
        assertEquals(0.625f, acum.presionMinContacto, 0.001f)
        assertEquals(0.625f, acum.presionMaxContacto, 0.001f)
        assertTrue(acum.contactosTactilesActivos[10]!!.esPalmaEstimada)

        val json = acum.generarReporteJson(
            estadoCarga = EstadoCargaWinInk(disponible = true, versionNativa = "apuntes_winink 1.0"),
            estadoModo = EstadoModoDispositivo(
                preferencia = PreferenciaModoDispositivo.AUTO,
                slateModeSistema = 0,
                tienePantallaTactilIntegrada = true,
                digitizerCaps = 0xC1,
                maxTouches = 10,
                modoActivo = ModoDispositivoActivo.TABLET_2EN1,
            ),
            dpiVentana = 144,
        )
        assertTrue(json.contains("\"vioBotonBarril\": true"))
        assertTrue(json.contains("\"penConTouchSimultaneo\": 1"))
        assertTrue(json.contains("\"slateModeActual\": 0"))
    }
}
