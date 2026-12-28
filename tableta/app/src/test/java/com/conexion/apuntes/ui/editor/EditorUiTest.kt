package com.conexion.apuntes.ui.editor

import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.ui.biblioteca.BibliotecaViewModel
import com.conexion.apuntes.ui.biblioteca.CuadernoUi
import com.conexion.apuntes.ui.biblioteca.OrdenBiblioteca
import com.conexion.apuntes.ui.biblioteca.TipoEstadoCuaderno
import com.conexion.apuntes.ui.biblioteca.TipoMiniatura
import com.conexion.apuntes.ui.tema.NocheMateDark
import com.conexion.apuntes.ui.tema.PapelCalidoLight
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorUiTest {

    @Test
    fun posicionBarraFlotanteCumpleEspecificacionArribaAbajoYMargen14dp() {
        val dens = 2.0f
        val barW = 900f
        val barH = 96f // 48 dp
        val scrW = 2560f
        val scrH = 1600f
        val statusBar = 48f
        val navBar = 32f

        // 1. Centro de la pantalla: centrada en x0 y 22 dp (44 px) arriba de y0
        val (l1, t1) = EditorViewModel.calcularPosicionBarraFlotantePx(
            x0Px = 1280f,
            y0Px = 800f,
            anchoPantallaPx = scrW,
            altoPantallaPx = scrH,
            anchoBarraPx = barW,
            altoBarraPx = barH,
            densidad = dens,
            statusBarPx = statusBar,
            navBarPx = navBar,
        )
        assertEquals(1280f - barW * 0.5f, l1, 0.5f)
        assertEquals(800f - barH - 44f, t1, 0.5f)

        // 2. Muy cerca del borde superior (y0 < statusBar + 136 dp): aparece 24 dp (48 px) DEBAJO de y0
        val (_, t2) = EditorViewModel.calcularPosicionBarraFlotantePx(
            x0Px = 1280f,
            y0Px = 220f,
            anchoPantallaPx = scrW,
            altoPantallaPx = scrH,
            anchoBarraPx = barW,
            altoBarraPx = barH,
            densidad = dens,
            statusBarPx = statusBar,
            navBarPx = navBar,
        )
        assertEquals(220f + 48f, t2, 0.5f)

        // 3. Cerca de bordes izquierdo y derecho: acotada estrictamente a 14 dp (28 px)
        val (lIzq, _) = EditorViewModel.calcularPosicionBarraFlotantePx(
            x0Px = 40f,
            y0Px = 800f,
            anchoPantallaPx = scrW,
            altoPantallaPx = scrH,
            anchoBarraPx = barW,
            altoBarraPx = barH,
            densidad = dens,
            statusBarPx = statusBar,
            navBarPx = navBar,
        )
        assertEquals(28f, lIzq, 0.5f)

        val (lDer, _) = EditorViewModel.calcularPosicionBarraFlotantePx(
            x0Px = 2540f,
            y0Px = 800f,
            anchoPantallaPx = scrW,
            altoPantallaPx = scrH,
            anchoBarraPx = barW,
            altoBarraPx = barH,
            densidad = dens,
            statusBarPx = statusBar,
            navBarPx = navBar,
        )
        assertEquals(scrW - barW - 28f, lDer, 0.5f)
    }

    @Test
    fun configuracionTrazoReflejaHerramientaTemaYPropiedadesXopp() {
        val stPen = EstadoEditorUi(
            herramientaActiva = HerramientaEditor.PEN,
            grosorBoligrafoPt = 1.41f,
            estiloLineaBoligrafo = EstiloLinea.DASH,
            presionHabilitada = true,
            rellenoAlpha = 96,
            indiceColorRapido = 0,
        )

        // En Noche Mate, la tinta primaria #0 se guarda como negro real en .xopp (recolor visual sin alterar export)
        val cfgOscuro = stPen.aConfiguracionTrazo(NocheMateDark)
        assertEquals(HerramientaTrazo.PEN, cfgOscuro.tool)
        assertEquals(ConstantesXopp.COLOR_TINTA_NEGRA_ARGB, cfgOscuro.colorArgb)
        assertEquals(1.41f, cfgOscuro.anchoBasePt, 0.001f)
        assertEquals(EstiloLinea.DASH, cfgOscuro.estiloLinea)
        assertEquals(96, cfgOscuro.rellenoAlpha)
        assertTrue(cfgOscuro.curvaPresion.habilitada)

        // Resaltador usa transparencia controlada y sin presión variable
        val stHigh = EstadoEditorUi(
            herramientaActiva = HerramientaEditor.HIGHLIGHTER,
            grosorResaltadorPt = 19.84f,
            opacidadResaltador = 118,
            colorResaltadorRgb = 0x9BDB4D,
            rellenoResaltadorAlpha = 90,
        )
        val cfgHigh = stHigh.aConfiguracionTrazo(PapelCalidoLight)
        assertEquals(HerramientaTrazo.HIGHLIGHTER, cfgHigh.tool)
        assertEquals(19.84f, cfgHigh.anchoBasePt, 0.001f)
        assertEquals(118, (cfgHigh.colorArgb ushr 24) and 0xFF)
        assertEquals(0x9BDB4D, cfgHigh.colorArgb and 0x00FFFFFF)
        assertEquals(90, cfgHigh.rellenoAlpha)
        assertFalse(cfgHigh.curvaPresion.habilitada)

        // Borrador whiteout usa <stroke tool="eraser"> del color del papel y sin presión
        val stWhiteout = EstadoEditorUi(
            herramientaActiva = HerramientaEditor.ERASER,
            modoBorrador = ModoBorrador.WHITEOUT,
            grosorBorradorPt = 34.02f,
        )
        val cfgWhiteout = stWhiteout.aConfiguracionTrazo(PapelCalidoLight)
        assertEquals(HerramientaTrazo.ERASER, cfgWhiteout.tool)
        assertEquals(ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB, cfgWhiteout.colorArgb)
        assertEquals(34.02f, cfgWhiteout.anchoBasePt, 0.001f)
        assertFalse(cfgWhiteout.curvaPresion.habilitada)

        // Paletas oficiales Xournal y Xournal++ completas (11 colores cada una)
        assertEquals(11, EditorViewModel.PALETA_XOURNAL_GPL.size)
        assertEquals(11, EditorViewModel.PALETA_XOURNALPP_GPL.size)
        assertEquals(5, EditorViewModel.COLORES_RESALTADOR_RGB.size)
    }

    @Test
    fun ordenarCuadernosBibliotecaRespetaRecientesTituloYPaginas() {
        fun cuaderno(id: String, titulo: String, paginas: Int, modMs: Long, remoto: Boolean = false) = CuadernoUi(
            id = id,
            titulo = titulo,
            materiaNombre = "Cálculo II",
            materiaCortaVisible = "Cálculo II",
            materiaCodigo = "calc",
            color = Color(0xFF007AFF),
            paginas = paginas,
            paginaActual = 1,
            formato = ".xopp + PDF",
            formatoCorto = ".xopp",
            estadoTexto = "Local",
            estadoTipo = TipoEstadoCuaderno.OK,
            tipoPapel = "graph",
            miniatura = TipoMiniatura.CALC,
            actualizado = "Hoy",
            modificadoMs = modMs,
            esRemoto = remoto,
        )

        val base = listOf(
            cuaderno("a", "Series de Taylor", paginas = 12, modMs = 1000L),
            cuaderno("b", "Álgebra lineal", paginas = 3, modMs = 3000L),
            cuaderno("c", "Integrales", paginas = 8, modMs = 2000L),
        )

        assertEquals(
            listOf("b", "c", "a"),
            BibliotecaViewModel.ordenarCuadernos(base, OrdenBiblioteca.RECIENTES).map { it.id },
        )
        assertEquals(
            listOf("b", "c", "a"),
            BibliotecaViewModel.ordenarCuadernos(base, OrdenBiblioteca.TITULO).map { it.id },
        )
        assertEquals(
            listOf("a", "c", "b"),
            BibliotecaViewModel.ordenarCuadernos(base, OrdenBiblioteca.PAGINAS).map { it.id },
        )
    }
}
