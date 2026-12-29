package com.conexion.apuntes.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.conexion.apuntes.desktop.tema.ColoresMaterias
import com.conexion.apuntes.desktop.tema.IconosPapelCalmo
import com.conexion.apuntes.desktop.tema.NocheMateDark
import com.conexion.apuntes.desktop.tema.PapelCalidoLight
import com.conexion.apuntes.desktop.tema.RadioBlurAppleGlass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SistemaVisualPapelCalmoTest {

    @Test
    fun paletaPapelCalidoYNocheMateCoinciden1a1ConEspecificacion() {
        // Light (Papel Cálido)
        assertFalse(PapelCalidoLight.esOscuro)
        assertEquals(Color(0xFFEBE8E1), PapelCalidoLight.desk)
        assertEquals(Color(0xFFFAF8F4), PapelCalidoLight.paper)
        assertEquals(Color(0xFFE4E0D8), PapelCalidoLight.grid)
        assertEquals(Color(0xFF1D1F24), PapelCalidoLight.ink)
        assertEquals(Color(0xFF007AFF), PapelCalidoLight.accent)
        assertEquals(Color(0xCCFFFEFC), PapelCalidoLight.glassBg)

        // Dark (Noche Mate)
        assertTrue(NocheMateDark.esOscuro)
        assertEquals(Color(0xFF111214), NocheMateDark.desk)
        assertEquals(Color(0xFF1B1C20), NocheMateDark.paper)
        assertEquals(Color(0xFF282B32), NocheMateDark.grid)
        assertEquals(Color(0xFFEAE8E3), NocheMateDark.ink)
        assertEquals(Color(0xFF5AA9FF), NocheMateDark.accent)
        assertEquals(Color(0xD1222429), NocheMateDark.glassBg)

        // Prohibido blanco puro o negro absoluto en superficies
        assertNotEquals(Color.White, PapelCalidoLight.paper)
        assertNotEquals(Color.Black, NocheMateDark.desk)
        assertNotEquals(Color.Black, NocheMateDark.paper)
    }

    @Test
    fun blurAppleGlassEsExactamente26dpEIconosCarganCorrectamente() {
        assertEquals(26.dp, RadioBlurAppleGlass)
        assertEquals(24.dp, IconosPapelCalmo.Pen.defaultWidth)
        assertEquals(24.dp, IconosPapelCalmo.Eraser.defaultWidth)
        assertEquals(24.dp, IconosPapelCalmo.Pin.defaultWidth)
        assertEquals(24.dp, IconosPapelCalmo.Sun.defaultWidth)
        assertEquals(24.dp, IconosPapelCalmo.Moon.defaultWidth)
        assertEquals(Color(0xFF007AFF), ColoresMaterias.colorDe("calc"))
    }

    @Test
    fun documentoPruebaNucleoRealizaRoundTripXoppValido() {
        val (doc, bytes) = crearDocumentoPruebaNucleo()
        assertEquals("Cálculo II · Integrales", doc.titulo)
        assertEquals(1, doc.cantidadPaginas)
        assertEquals(6, doc.totalTrazos())
        assertTrue("El .xopp comprimido debe tener contenido", bytes > 100)
    }
}
