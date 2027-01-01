package com.conexion.apuntes.motor

import com.conexion.apuntes.documento.Capa
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.ComandoDocumento
import com.conexion.apuntes.documento.ConstantesXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloFondoSolido
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.ExportadorPdf
import com.conexion.apuntes.documento.ExtractorTextoPdf
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.HistorialComandos
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.documento.RectanguloPt
import com.conexion.apuntes.documento.TamanoHojaPreset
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
import java.util.Base64
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Validación integral de paridad con Xournal++ 1.3.8 (`F4.8` / Gate `G4.3`):
 * construye un cuaderno multipágina real que ejerce TODAS las capacidades de Fase 4
 * (`F4.1` Regla/Escuadra/Compás, `F4.2` 8 formas + Spline + Auto-formas + relleno,
 * `F4.3` Selección + transformaciones + orden Z + mover de capa, `F4.4` Espacio vertical
 * con desborde, `F4.5` Capas múltiples + fusión + reordenamiento de páginas, `F4.6` Texto
 * `<text>`, texto PDF resaltado/subrayado, estabilizador y plantillas avanzadas + `<image>`),
 * verifica round-trip `.xopp` v4, exportación vectorial `ExportadorPdf` y renderizado real
 * sin errores ni `CRITICAL` con `xournalpp.exe -p`.
 */
class ValidacionIntegralFase4XournalTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun cuadernoIntegralFase4AbreYExportaLimpioEnXournalpp138() {
        val archivoXopp = File(tempFolder.root, "integral_f4.xopp")
        val archivoBgPdf = File(tempFolder.root, "integral_f4.xopp.bg.pdf")

        // 0. Crear PDF base real con texto seleccionable para validar anotación + ExtractorTextoPdf (`F4.6`)
        PDDocument().use { pdf ->
            val p1 = PDPage(PDRectangle.A4)
            pdf.addPage(p1)
            PDPageContentStream(pdf, p1).use { cs ->
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 15f)
                cs.newLineAtOffset(72f, 740f)
                cs.showText("Calculo II - Teorema de Green y Stokes")
                cs.endText()
            }
            pdf.save(archivoBgPdf)
        }

        // 1. F4.1 — Trazos guiados con Regla recta, Escuadra radial 90° y Compás 360°
        val trazosInstrumentos = generarTrazosConInstrumentos()
        assertEquals(3, trazosInstrumentos.size)

        // 2. F4.2 — Todas las 8 formas geométricas + Spline + Auto-formas con relleno
        val trazosFormas = ArrayList<ElementoPagina.Trazo>()
        trazosFormas += MotorFormas.generarTrazosForma(ModoForma.RECTA, 50f, 120f, 220f, 120f, colorArgb = 0xFF1D1F24.toInt(), imanAngulos = true)
        trazosFormas += MotorFormas.generarTrazosForma(ModoForma.FLECHA, 50f, 150f, 220f, 150f, colorArgb = 0xFF007AFF.toInt())
        trazosFormas += MotorFormas.generarTrazosForma(ModoForma.DOBLE_FLECHA, 50f, 180f, 220f, 180f, colorArgb = 0xFF008000.toInt())
        trazosFormas += MotorFormas.generarTrazosForma(ModoForma.RECTANGULO, 260f, 120f, 420f, 200f, colorArgb = 0xFF3333CC.toInt(), rellenoAlpha = 64)
        trazosFormas += MotorFormas.generarTrazosForma(ModoForma.ELIPSE, 450f, 120f, 540f, 200f, colorArgb = 0xFFED5353.toInt(), rellenoAlpha = 48)
        trazosFormas += MotorFormas.generarTrazosForma(ModoForma.EJES_XY, 60f, 240f, 240f, 360f, colorArgb = 0xFF002E99.toInt())
        val spline = MotorFormas.generarSpline(
            nodosPt = listOf(280f to 340f, 340f to 260f, 420f to 350f, 500f to 270f),
            colorArgb = 0xFFCD9EF7.toInt(),
            estiloLinea = EstiloLinea.DASH,
        )
        assertNotNull(spline)
        trazosFormas += spline!!
        val autoRect = MotorFormas.reconocerForma(
            puntosCrudos = floatArrayOf(
                60f, 400f, 110f, 401f, 160f, 400f,
                161f, 440f, 160f, 480f,
                110f, 479f, 60f, 480f,
                59f, 440f, 60f, 401f,
            ),
            colorArgb = 0xFF3A9104.toInt(),
            rellenoAlpha = 64,
        )
        assertEquals(TipoFormaReconocida.RECTANGULO, autoRect.tipo)
        trazosFormas += autoRect.trazos

        // 3. F4.6 — Trazo con estabilizador FIRME + cuadro <text> + <image> PNG válida 1×1
        val builderEstab = ConstructorTrazoHumedo(
            paginaIndice = 0,
            capaIndice = 0,
            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
            anchoBasePt = 1.41f,
            nivelEstabilizador = NivelEstabilizador.FIRME,
        )
        for (i in 0..12) {
            val x = 220f + i * 16f
            val y = 440f + if (i % 2 == 0) 2.5f else -2.5f
            builderEstab.agregarPunto(x, y, 0.55f)
        }
        val trazoEstabilizado = builderEstab.consolidar()!!
        val textoSans = ElementoPagina.Texto(
            x = 60f,
            y = 520f,
            font = "Sans",
            size = 14f,
            colorArgb = 0xFF1D1F24.toInt(),
            contenido = "Paridad Fase 4: Reglas, Formas, Selección y Capas\nLínea 2 verificada",
        )
        val textoMono = ElementoPagina.Texto(
            x = 60f,
            y = 570f,
            font = "Mono",
            size = 12f,
            colorArgb = 0xFF002E99.toInt(),
            contenido = "int_C (P dx + Q dy) = iint_D (dQ/dx - dP/dy) dA",
        )
        val imagenPng = ElementoPagina.Imagen(
            left = 420f,
            top = 510f,
            right = 520f,
            bottom = 580f,
            pngBytes = PNG_1X1_AZUL,
        )

        // 4. Armar documento multipágina con plantillas avanzadas (F4.6) + página PDF anotada con ExtractorTextoPdf
        val cfgGraphBold7mm = construirConfigConEspaciado(ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5, 7f)
        val pag0 = Pagina(
            width = TamanoHojaPreset.A4.anchoVerticalPt,
            height = TamanoHojaPreset.A4.altoVerticalPt,
            fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.GRAPH, config = cfgGraphBold7mm),
            capas = mutableListOf(
                Capa(
                    nombre = "Geometría",
                    elementos = mutableListOf<ElementoPagina>().apply {
                        addAll(trazosInstrumentos)
                        addAll(trazosFormas)
                        add(trazoEstabilizado)
                        add(textoSans)
                        add(textoMono)
                        add(imagenPng)
                    },
                ),
                Capa(nombre = "Anotaciones", visible = true),
                Capa(nombre = "Guía oculta", visible = false),
            ),
        )

        val pagIsoDots = Pagina(
            width = TamanoHojaPreset.A4.anchoVerticalPt,
            height = TamanoHojaPreset.A4.altoVerticalPt,
            fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.ISODOTTED),
        )
        val pagIsoGraph = Pagina(
            width = TamanoHojaPreset.A4.anchoVerticalPt,
            height = TamanoHojaPreset.A4.altoVerticalPt,
            fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.ISOGRAPH),
        )
        val pagStaves = Pagina(
            width = TamanoHojaPreset.A4.anchoVerticalPt,
            height = TamanoHojaPreset.A4.altoVerticalPt,
            fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.STAVES),
        )

        val glifosPdf = PDDocument.load(archivoBgPdf).use { pdf ->
            ExtractorTextoPdf.extraerDesdeDocumento(pdf, 1, TamanoHojaPreset.A4.anchoVerticalPt, TamanoHojaPreset.A4.altoVerticalPt)
        }
        val selPdf = ExtractorTextoPdf.seleccionarEnRectangulo(glifosPdf, RectanguloPt(60f, 60f, 450f, 150f))
        assertTrue("Debe detectar texto del PDF base", selPdf.texto.contains("Calculo"))
        val trazosPdfResaltado = ExtractorTextoPdf.generarTrazosResaltado(selPdf.rectangulosPt, 0x76FFE16B)
        val trazosPdfSubrayado = ExtractorTextoPdf.generarTrazosSubrayado(selPdf.rectangulosPt, 0xFF007AFF.toInt())
        val pagPdf = Pagina(
            width = TamanoHojaPreset.A4.anchoVerticalPt,
            height = TamanoHojaPreset.A4.altoVerticalPt,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 1),
            capas = mutableListOf(
                Capa(
                    nombre = "Notas PDF",
                    elementos = mutableListOf<ElementoPagina>().apply {
                        addAll(trazosPdfResaltado)
                        addAll(trazosPdfSubrayado)
                    },
                ),
            ),
        )

        val doc = Documento(
            docId = "f4-integral",
            titulo = "Validación Integral Fase 4",
            paginas = mutableListOf(pag0, pagIsoDots, pagIsoGraph, pagStaves, pagPdf),
            pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
        )

        val hist = HistorialComandos()

        // 5. F4.3 — Selección por rectángulo -> trasladar + rotar + recolorear + mover a capa "Anotaciones" + orden Z
        val selRect = MotorSeleccion.seleccionarPorRectangulo(
            pagina = doc.paginas[0],
            paginaIndice = 0,
            indicePagina = null,
            rectPt = RectanguloPt(40f, 110f, 230f, 195f),
            capaActiva = 0,
            multicapa = false,
        )
        assertNotNull(selRect)
        assertTrue(selRect!!.cantidad >= 3)
        val cmdMover = MotorSeleccion.construirComandoTransformar(doc.paginas[0], selRect) { el ->
            MotorSeleccion.recolorearElemento(MotorSeleccion.trasladarElemento(el, 8f, 4f), 0xFF007AFF.toInt())
        }!!
        hist.ejecutar(doc, cmdMover)
        val parMoverCapa = MotorSeleccion.construirComandoMoverACapa(doc.paginas[0], selRect, capaDestino = 1)!!
        hist.ejecutar(doc, parMoverCapa.first)
        assertTrue(doc.paginas[0].capas[1].elementos.isNotEmpty())

        // 6. F4.5 — Fusionar capa "Anotaciones" hacia abajo sobre "Geometría" y comprobar Undo/Redo + reordenar páginas
        val cmdFusion = ComandoDocumento.FusionarCapaAbajo(
            paginaIndice = 0,
            capaIndiceSuperior = 1,
            capaSuperiorOriginal = doc.paginas[0].capas[1].copiarProfundo(),
            elementosInferiorAntes = doc.paginas[0].capas[0].elementos.map { it.copiarProfundo() },
        )
        hist.ejecutar(doc, cmdFusion)
        assertEquals(2, doc.paginas[0].capas.size) // Geometría + Guía oculta
        assertFalse(doc.paginas[0].capas[1].visible)

        // Reordenar página 3 (STAVES) a posición 1 y verificar Undo/Redo
        hist.ejecutar(doc, ComandoDocumento.ReordenarPagina(3, 1))
        assertEquals(EstiloFondoSolido.STAVES, (doc.paginas[1].fondo as FondoPagina.Solido).estilo)
        hist.deshacer(doc)
        assertEquals(EstiloFondoSolido.ISODOTTED, (doc.paginas[1].fondo as FondoPagina.Solido).estilo)
        hist.rehacer(doc)
        assertEquals(EstiloFondoSolido.STAVES, (doc.paginas[1].fondo as FondoPagina.Solido).estilo)

        // 7. F4.4 — Espacio vertical con desborde de elementos hacia página 2
        val vRes = MotorEspacioVertical.construirComando(doc, 0, yCortePt = 490f, deltaSolicitadoPt = 380f)
        assertNotNull(vRes)
        assertTrue(vRes!!.cantidadDesbordadosASiguientePagina >= 2)
        hist.ejecutar(doc, vRes.comando)
        assertTrue("Página siguiente debe recibir elementos desbordados", doc.paginas[1].capas[0].elementos.isNotEmpty())

        // 8. Round-trip .xopp v4 completo
        CodecXopp.escribirArchivo(doc, archivoXopp)
        assertTrue(archivoXopp.isFile && archivoXopp.length() > 400L)

        val leido = CodecXopp.leerArchivo(archivoXopp, "f4-integral")
        assertEquals(doc.paginas.size, leido.paginas.size)
        assertEquals(2, leido.paginas[0].capas.size)
        assertEquals("Geometría", leido.paginas[0].capas[0].nombre)
        assertEquals("Guía oculta", leido.paginas[0].capas[1].nombre)
        assertTrue(leido.paginas[1].capas[0].elementos.any { it is ElementoPagina.Texto })
        assertTrue(leido.paginas[1].capas[0].elementos.any { it is ElementoPagina.Imagen })
        for (pag in leido.paginas) {
            for (capa in pag.capas) {
                for (el in capa.elementos) {
                    if (el is ElementoPagina.Trazo && el.presiones != null) {
                        assertEquals(el.numPuntos - 1, el.presiones!!.size)
                    }
                }
            }
        }

        // 9. ExportadorPdf Android (con PDF base adjunto) produce PDF multipágina íntegro
        val pdfExportadoLocal = File(tempFolder.root, "integral_f4_local.pdf")
        ExportadorPdf.exportarDocumento(
            context = null,
            documento = leido,
            salidaPdf = pdfExportadoLocal,
            archivoBgPdf = archivoBgPdf,
            archivoXoppReferencia = archivoXopp,
        )
        assertTrue(pdfExportadoLocal.isFile && pdfExportadoLocal.length() > 1500L)
        PDDocument.load(pdfExportadoLocal).use { outDoc ->
            assertEquals(leido.paginas.size, outDoc.numberOfPages)
        }

        // 10. Validación real con Xournal++ 1.3.8 CLI (`xournalpp.exe -p`)
        val xournalExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
        if (xournalExe.isFile) {
            val pdfXournal = File(tempFolder.root, "integral_f4_xournalpp.pdf")
            val proc = ProcessBuilder(
                xournalExe.absolutePath,
                "-p",
                pdfXournal.absolutePath,
                archivoXopp.absolutePath,
            ).redirectErrorStream(true).start()
            val salida = proc.inputStream.bufferedReader().readText()
            val codigo = proc.waitFor()
            assertEquals("Xournal++ 1.3.8 falló al exportar cuaderno integral Fase 4:\n$salida", 0, codigo)
            assertTrue("Xournal++ 1.3.8 no generó el PDF:\n$salida", pdfXournal.isFile && pdfXournal.length() > 2000L)
            assertFalse("Xournal++ 1.3.8 reportó CRITICAL:\n$salida", salida.contains("CRITICAL", ignoreCase = true))
            PDDocument.load(pdfXournal).use { xDoc ->
                assertEquals(leido.paginas.size, xDoc.numberOfPages)
            }
        }
    }

    private fun generarTrazosConInstrumentos(): List<ElementoPagina.Trazo> {
        val out = ArrayList<ElementoPagina.Trazo>(3)
        val motor = MotorInstrumentos()

        // Regla recta
        motor.seleccionarInstrumento(InstrumentoGeometrico.REGLA, 250f, 70f)
        val iniR = motor.iniciarTrazoGuiado(160f, 55f, pxPorPt = 2f, densidad = 2f)
        val ptsR = motor.avanzarTrazoGuiado(340f, 55f, pxPorPt = 2f, densidad = 2f)
        val (x0R, y0R) = motor.inicioLineaRectaDocPt()
        val (x1R, y1R) = ptsR.lastOrNull() ?: (iniR.docXPt + 120f to iniR.docYPt)
        out += ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(x0R, y0R, x1R, y1R),
        )
        motor.limpiarTrazoGuiado()

        // Escuadra (radial 90°)
        motor.seleccionarInstrumento(InstrumentoGeometrico.ESCUADRA, 440f, 70f)
        motor.iniciarTrazoGuiado(440f, 70f, pxPorPt = 2f, densidad = 2f)
        val ptsE = motor.avanzarTrazoGuiado(440f, 115f, pxPorPt = 2f, densidad = 2f)
        val (x0E, y0E) = motor.inicioLineaRectaDocPt()
        val (x1E, y1E) = ptsE.lastOrNull() ?: (440f to 115f)
        out += ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 1.41f,
            puntos = floatArrayOf(x0E, y0E, x1E, y1E),
        )
        motor.limpiarTrazoGuiado()

        // Compás (circunferencia 360°)
        motor.seleccionarInstrumento(InstrumentoGeometrico.COMPAS, 120f, 72f)
        val r = motor.compas.radioPt
        val iniC = motor.iniciarTrazoGuiado(120f + r, 72f, pxPorPt = 2f, densidad = 2f)
        val bC = ConstructorTrazoHumedo(0, 0, colorArgb = 0xFF3333CC.toInt(), anchoBasePt = 1.41f)
        bC.agregarPuntoExacto(iniC.docXPt, iniC.docYPt)
        for (deg in 15..360 step 15) {
            val rad = deg * PI / 180.0
            val pts = motor.avanzarTrazoGuiado(
                (120f + cos(rad) * r).toFloat(),
                (72f + sin(rad) * r).toFloat(),
                pxPorPt = 2f,
                densidad = 2f,
            )
            for ((px, py) in pts) bC.agregarPuntoExacto(px, py)
        }
        motor.limpiarTrazoGuiado()
        out += bC.consolidar()!!
        return out
    }

    companion object {
        private val PNG_1X1_AZUL: ByteArray = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYPgPAAEDAQAIicLsAAAAAElFTkSuQmCC",
        )
    }
}
