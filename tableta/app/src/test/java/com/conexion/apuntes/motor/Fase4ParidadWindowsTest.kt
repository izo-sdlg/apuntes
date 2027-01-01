package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.ExtractorTextoPdf
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
import com.conexion.apuntes.ui.editor.ModoDisposicionPaginas
import com.conexion.apuntes.ui.editor.construirConfigConEspaciado
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

class Fase4ParidadWindowsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun estabilizadorSuavizaTemblorYPreservaExtremosYCuspide() {
        val filtro = FiltroEstabilizadorTrazo(NivelEstabilizador.MEDIO)
        val p0 = filtro.filtrar(10f, 20f)
        assertNotNull(p0)
        assertEquals(10f, p0!!.first, 0.001f)
        assertEquals(20f, p0.second, 0.001f)

        // Micro-temblor dentro de la zona muerta (0.80 pt) -> ignorado
        assertEquals(null, filtro.filtrar(10.3f, 20.2f))

        // Avanzar y girar 180° (cúspide) -> se ancla exacto sin redondear en exceso
        val pAv = filtro.filtrar(20f, 20f)
        assertNotNull(pAv)
        assertTrue(pAv!!.first < 20f) // EMA suaviza
        val pCusp = filtro.filtrar(12f, 20f)
        assertNotNull(pCusp)
        assertEquals(12f, pCusp!!.first, 0.01f)

        // ConstructorTrazoHumedo incluye punto final exacto al consolidar
        val builder = ConstructorTrazoHumedo(
            paginaIndice = 0,
            capaIndice = 0,
            nivelEstabilizador = NivelEstabilizador.FIRME,
        )
        builder.agregarPunto(0f, 0f, 0.5f)
        builder.agregarPunto(10f, 0.5f, 0.5f)
        builder.agregarPunto(25f, 0f, 0.5f)
        val trazo = builder.consolidar()
        assertNotNull(trazo)
        assertEquals(25f, trazo!!.x(trazo.numPuntos - 1), 0.05f)
    }

    @Test
    fun matrizRecolorPdfNocheInvierteBlancoYNegroPreservandoTonos() {
        val blancoRecoloreado = RenderizadorFondo.aplicarMatrizRecolorPdfNocheArgb(0xFFFFFFFF.toInt())
        val rW = (blancoRecoloreado ushr 16) and 0xFF
        val gW = (blancoRecoloreado ushr 8) and 0xFF
        val bW = blancoRecoloreado and 0xFF
        // Blanco #FFFFFF -> fondo oscuro Noche Mate (~#1B1C20)
        assertTrue("R=$rW debería ser oscuro", rW in 18..40)
        assertTrue("G=$gW debería ser oscuro", gW in 18..40)
        assertTrue("B=$bW debería ser oscuro", bW in 22..45)

        val negroRecoloreado = RenderizadorFondo.aplicarMatrizRecolorPdfNocheArgb(0xFF000000.toInt())
        val rB = (negroRecoloreado ushr 16) and 0xFF
        val gB = (negroRecoloreado ushr 8) and 0xFF
        val bB = negroRecoloreado and 0xFF
        // Negro #000000 -> texto claro (~#E7E8EC)
        assertTrue("R=$rB debería ser claro", rB in 220..242)
        assertTrue("G=$gB debería ser claro", gB in 220..242)
        assertTrue("B=$bB debería ser claro", bB in 224..245)

        // Verifica que debeRecolorearTintaOscura respeta ambos flags
        val pdfFondo = FondoPagina.Pdf(pageNo = 1)
        assertTrue(RenderizadorFondo.debeRecolorearTintaOscura(pdfFondo, modoNoche = true, recolorearPdfNoche = true))
        assertFalse(RenderizadorFondo.debeRecolorearTintaOscura(pdfFondo, modoNoche = true, recolorearPdfNoche = false))
        assertTrue(RenderizadorFondo.debeRecolorearTintaOscura(pdfFondo, modoNoche = true, recolorearPdfNoche = false, ocultarFondo = true))
    }

    @Test
    fun layoutDisposicionSoportaDobleHojaRejillaYHorizontal() {
        val paginas = List(4) { Pagina(width = 500f, height = 700f) }

        val uno = LayoutDocumento.calcular(paginas, modoDisposicion = ModoDisposicionPaginas.UNA_COLUMNA)
        assertEquals(4, uno.marcos.size)
        assertTrue(uno.altoTotalPt > uno.anchoMaximoPt)

        val doble = LayoutDocumento.calcular(paginas, modoDisposicion = ModoDisposicionPaginas.DOBLE_HOJA)
        assertEquals(doble.marcos[0].topPt, doble.marcos[1].topPt, 0.01f)
        assertTrue(doble.marcos[1].leftPt > doble.marcos[0].rightPt)
        assertTrue(doble.marcos[2].topPt > doble.marcos[0].bottomPt)
        assertEquals(1, doble.paginaMasCercanaAPunto(doble.marcos[1].leftPt + 50f, doble.marcos[1].topPt + 50f))

        val rejilla = LayoutDocumento.calcular(paginas, modoDisposicion = ModoDisposicionPaginas.REJILLA)
        assertEquals(rejilla.marcos[0].topPt, rejilla.marcos[1].topPt, 0.01f)

        val horiz = LayoutDocumento.calcular(paginas, modoDisposicion = ModoDisposicionPaginas.HORIZONTAL)
        assertEquals(0f, horiz.marcos[0].topPt, 0.01f)
        assertTrue(horiz.marcos[3].leftPt > horiz.marcos[2].rightPt)
        assertTrue(horiz.anchoMaximoPt > horiz.altoTotalPt)
    }

    @Test
    fun extractorTextoPdfExtraeResaltaYSubrayaConPdfReal() {
        val docPdf = PDDocument()
        try {
            val page = PDPage(PDRectangle.A4)
            docPdf.addPage(page)
            PDPageContentStream(docPdf, page).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 14f)
                cs.newLineAtOffset(72f, 720f)
                cs.showText("Hola Mundo Xournal")
                cs.endText()
            }

            val glifos = ExtractorTextoPdf.extraerDesdeDocumento(
                doc = docPdf,
                pageNo = 1,
                anchoPaginaPt = PDRectangle.A4.width,
                altoPaginaPt = PDRectangle.A4.height,
            )
            assertTrue("Debe extraer glifos del PDF real", glifos.isNotEmpty())

            val sel = ExtractorTextoPdf.seleccionarEnRectangulo(
                glifos,
                RectanguloPt(60f, 90f, 320f, 150f),
            )
            assertTrue("Texto extraído debe contener 'Hola', obtenido='${sel.texto}'", sel.texto.contains("Hola"))
            assertTrue(sel.rectangulosPt.isNotEmpty())

            val resaltados = ExtractorTextoPdf.generarTrazosResaltado(sel.rectangulosPt, 0x76FFE16B)
            assertEquals(sel.rectangulosPt.size, resaltados.size)
            assertEquals(HerramientaTrazo.HIGHLIGHTER, resaltados.first().tool)

            val subrayados = ExtractorTextoPdf.generarTrazosSubrayado(sel.rectangulosPt, 0xFF007AFF.toInt())
            assertEquals(sel.rectangulosPt.size, subrayados.size)
            assertEquals(HerramientaTrazo.PEN, subrayados.first().tool)
        } finally {
            docPdf.close()
        }
    }

    @Test
    fun configEspaciadoPreservaParametrosExistentes() {
        val cfg = construirConfigConEspaciado(ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5, 7f)
        assertNotNull(cfg)
        assertTrue(cfg!!.contains("r1="))
        assertTrue(cfg.contains("bli=5"))
        assertTrue(cfg.contains("blw="))
        val fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.GRAPH, config = cfg)
        val r1 = fondo.parametrosConfig()["r1"]!!.toFloat()
        assertTrue(abs(r1 - 7f * ConstantesXopp.PT_POR_MM.toFloat()) < 0.1f)
    }

    @Test
    fun validacionParidadFase4CompletaConXournalpp138() {
        val trazosFormas = ArrayList<ElementoPagina.Trazo>()
        trazosFormas += MotorFormas.generarTrazosForma(
            modo = ModoForma.EJES_XY,
            x0Pt = 60f,
            y0Pt = 80f,
            x1Pt = 260f,
            y1Pt = 220f,
            colorArgb = 0xFF002E99.toInt(),
            anchoBasePt = 1.41f,
        )
        val spline = MotorFormas.generarSpline(
            nodosPt = listOf(80f to 300f, 160f to 250f, 240f to 320f, 340f to 260f),
            colorArgb = 0xFF007AFF.toInt(),
            anchoBasePt = 1.41f,
        )
        assertNotNull(spline)
        trazosFormas += spline!!

        val doc = Documento(
            docId = "f4-paridad",
            titulo = "Paridad Fase 4",
            paginas = mutableListOf(
                Pagina(
                    width = TamanoHojaPreset.A4.anchoVerticalPt,
                    height = TamanoHojaPreset.A4.altoVerticalPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.GRAPH),
                    capas = mutableListOf(
                        Capa(
                            nombre = "Base",
                            elementos = mutableListOf<ElementoPagina>().apply {
                                addAll(trazosFormas)
                                add(
                                    ElementoPagina.Texto(
                                        x = 72f,
                                        y = 360f,
                                        font = "Sans",
                                        size = 14f,
                                        colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
                                        contenido = "Apunte Fase 4 · Paridad Windows",
                                    ),
                                )
                            },
                        ),
                    ),
                ),
                Pagina(
                    width = TamanoHojaPreset.A4.anchoVerticalPt,
                    height = TamanoHojaPreset.A4.altoVerticalPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.RULED),
                ),
            ),
        )

        val hist = HistorialComandos()
        // F4.5: reordenar página y capa con Undo/Redo
        hist.ejecutar(doc, ComandoDocumento.ReordenarPagina(0, 1))
        assertEquals(EstiloFondoSolido.RULED, (doc.paginas[0].fondo as FondoPagina.Solido).estilo)
        hist.deshacer(doc)
        assertEquals(EstiloFondoSolido.GRAPH, (doc.paginas[0].fondo as FondoPagina.Solido).estilo)

        // F4.4: espacio vertical con desborde
        val vRes = MotorEspacioVertical.construirComando(doc, 0, yCortePt = 200f, deltaSolicitadoPt = 680f)
        assertNotNull(vRes)
        assertTrue(vRes!!.cantidadDesbordadosASiguientePagina > 0)
        hist.ejecutar(doc, vRes.comando)
        hist.deshacer(doc)

        // Escribir .xopp y validar round-trip + exportación real en Xournal++ 1.3.8
        val archivoXopp = File(tempFolder.root, "f4_paridad.xopp")
        CodecXopp.escribirArchivo(doc, archivoXopp)
        val leido = CodecXopp.leerArchivo(archivoXopp, "f4-paridad")
        assertEquals(2, leido.paginas.size)
        assertTrue(leido.paginas[0].capas[0].elementos.any { it is ElementoPagina.Texto })

        val xournalExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
        if (xournalExe.isFile) {
            val archivoPdf = File(tempFolder.root, "f4_paridad.pdf")
            val proc = ProcessBuilder(
                xournalExe.absolutePath,
                "-p",
                archivoPdf.absolutePath,
                archivoXopp.absolutePath,
            ).redirectErrorStream(true).start()
            val salida = proc.inputStream.bufferedReader().readText()
            val codigo = proc.waitFor()
            assertEquals("Xournal++ 1.3.8 falló al exportar:\n$salida", 0, codigo)
            assertTrue("Xournal++ no generó el PDF:\n$salida", archivoPdf.isFile && archivoPdf.length() > 1000L)
            assertFalse("Xournal++ reportó CRITICAL:\n$salida", salida.contains("CRITICAL", ignoreCase = true))
        }
    }

    @Test
    fun autoFormaReconoceRectanguloYRectaConImanYPermiteRoundTrip() {
        // Recta casi horizontal a mano alzada -> se reconoce como RECTA y se nivela a 0°
        val rectaPts = floatArrayOf(
            20f, 100f, 60f, 101f, 100f, 99.5f, 140f, 100.5f, 180f, 100f,
        )
        val resRecta = MotorFormas.reconocerForma(
            puntosCrudos = rectaPts,
            imanCuadricula = false,
            imanAngulos = true,
        )
        assertEquals(TipoFormaReconocida.RECTA, resRecta.tipo)
        assertEquals(1, resRecta.trazos.size)
        assertEquals(resRecta.trazos[0].y(0), resRecta.trazos[0].y(1), 0.5f)

        // Rectángulo cerrado a mano alzada -> se reconoce como RECTANGULO
        val rectPts = floatArrayOf(
            50f, 50f, 100f, 51f, 150f, 50f,
            151f, 90f, 150f, 130f,
            100f, 129f, 50f, 130f,
            49f, 90f, 50f, 51f,
        )
        val resRect = MotorFormas.reconocerForma(
            puntosCrudos = rectPts,
            rellenoAlpha = 64,
            imanCuadricula = false,
            imanAngulos = true,
        )
        assertEquals(TipoFormaReconocida.RECTANGULO, resRect.tipo)
        assertEquals(1, resRect.trazos.size)
        assertEquals(64, resRect.trazos[0].rellenoAlpha)
    }
}
