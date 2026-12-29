package com.conexion.apuntes.motor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurvaPresionLapizTest {

    @Test
    fun perfilTabletaGraficaEsMonotonoYRespetaRangoXopp() {
        val perfil = CurvaPresionLapiz.PERFIL_TABLETA_GRAFICA
        val base = 0.85f

        val wSuave = perfil.calcularAnchoPt(base, 0.003f)
        val wMedio = perfil.calcularAnchoPt(base, 0.45f)
        val wFuerte = perfil.calcularAnchoPt(base, 1.0f)

        assertTrue("Suave debe ser > 0 y menor que medio ($wSuave < $wMedio)", wSuave > 0.2f && wSuave < wMedio)
        assertTrue("Medio debe ser menor que fuerte ($wMedio < $wFuerte)", wMedio < wFuerte)
        assertEquals(base * perfil.factorGrosorMax, wFuerte, 0.001f)
        assertEquals(base, perfil.calcularAnchoPt(base, 0.2f, usarPresion = false), 0.0001f)
    }

    @Test
    fun perfil2en1CalibradoIdeaPad5RespondeDesde0001Hasta1000() {
        val perfil = CurvaPresionLapiz.PERFIL_2EN1
        val base = 0.85f
        val wMin = perfil.calcularAnchoPt(base, 0.001f)
        val wMid = perfil.calcularAnchoPt(base, 0.50f)
        val wMax = perfil.calcularAnchoPt(base, 1.000f)
        assertTrue(wMin > 0.2f && wMin < wMid && wMid < wMax)
        assertEquals(base * perfil.factorGrosorMax, wMax, 0.001f)
    }

    @Test
    fun suavizadoInterpolaSinSobrepasarExtremos() {
        val perfil = CurvaPresionLapiz.PERFIL_TABLETA_GRAFICA
        val s = perfil.suavizar(0.2f, 0.8f)
        assertTrue("Suavizado debe quedar entre 0.2 y 0.8, fue $s", s in 0.21f..0.79f)
    }
}
