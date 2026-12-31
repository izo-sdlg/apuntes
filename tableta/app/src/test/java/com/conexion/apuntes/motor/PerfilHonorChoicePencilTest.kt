package com.conexion.apuntes.motor

import android.view.InputDevice
import com.conexion.apuntes.documento.HerramientaTrazo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfilHonorChoicePencilTest {

    @Test
    fun curvaCalibradaProduceAnchosNaturalesEnPercentilesEmpiricos() {
        val curva = PerfilHonorChoicePencil.CURVA_HONOR_CHOICE_PENCIL
        val base = 0.85f

        val wMin = curva.anchoEnPt(base, PerfilHonorChoicePencil.PRESION_MIN_MEDIDA)
        val wP10 = curva.anchoEnPt(base, PerfilHonorChoicePencil.PRESION_P10_MEDIDA)
        val wP50 = curva.anchoEnPt(base, PerfilHonorChoicePencil.PRESION_P50_MEDIDA)
        val wNormal = curva.anchoEnPt(base, 0.30f)
        val wP75 = curva.anchoEnPt(base, PerfilHonorChoicePencil.PRESION_P75_MEDIDA)
        val wMax = curva.anchoEnPt(base, PerfilHonorChoicePencil.PRESION_MAX_MEDIDA)

        assertTrue("Rozando no debe desaparecer ($wMin pt)", wMin >= 0.45f)
        assertTrue("Crecimiento monotónico p10 < p50 < normal < p75 < max", wP10 < wP50 && wP50 < wNormal && wNormal < wP75 && wP75 < wMax)
        assertTrue("Escritura normal (0.30) debe sentirse cercana a 0.85 pt (fue $wNormal)", wNormal in 0.75f..0.95f)
        assertTrue("Presión máxima no debe manchar en zoom alto (fue $wMax)", wMax <= 1.25f)
    }

    @Test
    fun suavizadoEmaEnConstructorHumedoAmortiguaPicosDePresion() {
        val curva = PerfilHonorChoicePencil.CURVA_HONOR_CHOICE_PENCIL
        val builder = ConstructorTrazoHumedo(
            paginaIndice = 0,
            capaIndice = 0,
            tool = HerramientaTrazo.PEN,
            anchoBasePt = 0.85f,
            curvaPresion = curva,
        )
        assertTrue(builder.agregarPunto(10f, 10f, 0.20f))
        assertTrue(builder.agregarPunto(20f, 10f, 0.90f))
        val trazo = builder.consolidar()!!
        val wSinFiltroMax = curva.anchoEnPt(0.85f, 0.90f)
        assertTrue(
            "El EMA de presión debe amortiguar saltos bruscos (${trazo.presiones!![0]} < $wSinFiltroMax)",
            trazo.presiones!![0] < wSinFiltroMax,
        )
    }

    @Test
    fun seleccionaPerfilHonorParaHonorPadYUniversalParaOtrasTabletas() {
        assertEquals(
            PerfilHonorChoicePencil.CURVA_HONOR_CHOICE_PENCIL,
            PerfilHonorChoicePencil.curvaParaDispositivo(
                nombreDispositivoStylus = "honor,ts_pen",
                fabricante = "HONOR",
                modelo = "HEY2-W09",
            ),
        )
        assertEquals(
            PerfilHonorChoicePencil.CURVA_ESTANDAR_UNIVERSAL,
            PerfilHonorChoicePencil.curvaParaDispositivo(
                nombreDispositivoStylus = "sec_e-pen",
                fabricante = "samsung",
                modelo = "SM-X710",
            ),
        )
        assertEquals(
            PerfilHonorChoicePencil.CURVA_ESTANDAR_UNIVERSAL,
            PerfilHonorChoicePencil.curvaParaDispositivo(null, "Lenovo", "TB371FC"),
        )
    }

    @Test
    fun detectaDobleToqueHonorYBotonesEstandarAndroidSinFalsosPositivos() {
        // Doble toque empírico del Honor Choice Pencil
        assertTrue(
            PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(
                keyCode = 755,
                scanCode = 240,
                deviceName = "HONOR CHOICE Pencil Keyboard",
                sources = InputDevice.SOURCE_KEYBOARD,
            ),
        )
        // Botones estándar Android 14+ (S Pen, Lenovo, USI, etc.)
        assertTrue(PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(308, 0, "Generic Stylus", InputDevice.SOURCE_STYLUS))
        assertTrue(PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(309, 0, "Generic Stylus", InputDevice.SOURCE_STYLUS))
        assertTrue(PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(311, 0, "Generic Stylus", InputDevice.SOURCE_STYLUS))

        // Rechazar teclas normales del sistema / teclado
        assertFalse(PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(4, 158, "gpio-keys", InputDevice.SOURCE_KEYBOARD)) // BACK
        assertFalse(PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(24, 115, "pmic_resin", InputDevice.SOURCE_KEYBOARD)) // VOL_UP
        assertFalse(PerfilHonorChoicePencil.esEventoBotonPrimarioLapiz(29, 30, "Bluetooth Keyboard", InputDevice.SOURCE_KEYBOARD)) // A
    }

    @Test
    fun filtroDebounceEvitaDobleDisparoDeBoton() {
        val debounce = FiltroDebounceBotonLapiz(ventanaMs = 180L)
        assertTrue(debounce.aceptar(1000L))
        assertFalse(debounce.aceptar(1045L))
        assertFalse(debounce.aceptar(1179L))
        assertTrue(debounce.aceptar(1180L))
    }

    @Test
    fun accionBotonLapizSerializaYResuelveDefectoSeguro() {
        assertEquals(AccionBotonLapiz.ALTERNAR_BORRADOR, AccionBotonLapiz.desdeCodigo("borrador"))
        assertEquals(AccionBotonLapiz.INVOCAR_BARRA, AccionBotonLapiz.desdeCodigo("barra"))
        assertEquals(AccionBotonLapiz.DESHACER, AccionBotonLapiz.desdeCodigo("deshacer"))
        assertEquals(AccionBotonLapiz.DESACTIVADO, AccionBotonLapiz.desdeCodigo("off"))
        assertEquals(AccionBotonLapiz.ALTERNAR_BORRADOR, AccionBotonLapiz.desdeCodigo("desconocido"))
    }
}
