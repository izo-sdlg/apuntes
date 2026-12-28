package com.conexion.apuntes.documento

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class ExportadorPdfTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun mapeoCoordenadasPdfInvierteEjeYRespetaCropBoxYRotacion() {
        val box = PDRectangle(10f, 20f, 595f, 842f)
        val m0 = ExportadorPdf.MapeoPaginaPdf(595f, 842f, box, rotacionGrados = 0)
        // Origen arriba-izq (0,0) -> (10, 862)
        val tl = m0.punto(0f, 0f)
        assertEquals(10f, tl.first, 0.01f)
        assertEquals(862f, tl.second, 0.01f)
        // Esquina inferior derecha (595, 842) -> (605, 20)
        val br = m0.punto(595f, 842f)
        assertEquals(605f, br.first, 0.01f)
        assertEquals(20f, br.second, 0.01f)

        // Rotación 90° intercambia ancho/alto visuales
        val boxR = PDRectangle(0f, 0f, 600f, 800f)
        val m90 = ExportadorPdf.MapeoPaginaPdf(800f, 600f, boxR, rotacionGrados = 90)
        val pCentro = m90.punto(400f, 300f)
        assertEquals(300f, pCentro.first, 0.01f)
        assertEquals(400f, pCentro.second, 0.01f)
    }

    @Test
    fun exportarPdfAnotadoConAppendModePreservaTextoSeleccionableYAgregaVectoresEIntercalada() {
        val pdfBase = File(tempFolder.root, "base_clase.pdf")
        crearPdfBaseConTexto(
            pdfBase,
            listOf(
                "Teorema Fundamental del Calculo - Pagina 1",
                "Integrales Impropias y Convergencia - Pagina 2",
            ),
        )

        val pag1Anotada = Pagina(
            width = 595.28f,
            height = 841.89f,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 1),
            capas = mutableListOf(
                Capa(
                    elementos = mutableListOf(
                        // Trazo caligráfico con presión variable (cápsulas tangenciales vectoriales)
                        ElementoPagina.Trazo(
                            tool = HerramientaTrazo.PEN,
                            colorArgb = 0xFF002E99.toInt(),
                            anchoBase = 1.41f,
                            presiones = floatArrayOf(0.8f, 1.6f, 2.2f, 1.0f),
                            puntos = floatArrayOf(60f, 120f, 140f, 125f, 220f, 118f, 300f, 128f, 380f, 120f),
                        ),
                        // Trazo discontinuo
                        ElementoPagina.Trazo(
                            tool = HerramientaTrazo.PEN,
                            colorArgb = 0xFFFF0000.toInt(),
                            anchoBase = 1.41f,
                            puntos = floatArrayOf(60f, 180f, 360f, 180f),
                            estiloLinea = EstiloLinea.DASH,
                        ),
                        // Resaltador semitransparente (BlendMode.MULTIPLY)
                        ElementoPagina.Trazo(
                            tool = HerramientaTrazo.HIGHLIGHTER,
                            colorArgb = 0x76FFE16B,
                            anchoBase = 19.84f,
                            puntos = floatArrayOf(60f, 76f, 420f, 76f),
                        ),
                        // Punto degenerado
                        ElementoPagina.Trazo(
                            tool = HerramientaTrazo.PEN,
                            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
                            anchoBase = 2.26f,
                            puntos = floatArrayOf(100f, 220f, 100f, 220f),
                        ),
                    ),
                ),
            ),
        )

        // Página en blanco con cuadrícula intercalada entre página 1 y página 2 del PDF original
        val pagIntercalada = Pagina(
            width = TamanoHojaPreset.A4.anchoVerticalPt,
            height = TamanoHojaPreset.A4.altoVerticalPt,
            fondo = FondoPagina.Solido(
                colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                estilo = EstiloFondoSolido.GRAPH,
            ),
            capas = mutableListOf(
                Capa(
                    elementos = mutableListOf(
                        ElementoPagina.Trazo(
                            tool = HerramientaTrazo.PEN,
                            colorArgb = ConstantesXopp.COLOR_TINTA_NEGRA_ARGB,
                            anchoBase = 1.41f,
                            puntos = floatArrayOf(40f, 100f, 400f, 300f),
                        ),
                    ),
                ),
            ),
        )

        val pag2Anotada = Pagina(
            width = 595.28f,
            height = 841.89f,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 2),
            capas = mutableListOf(
                Capa(
                    elementos = mutableListOf(
                        ElementoPagina.Trazo(
                            tool = HerramientaTrazo.ERASER,
                            colorArgb = ConstantesXopp.COLOR_PAPEL_BLANCO_ARGB,
                            anchoBase = 12f,
                            puntos = floatArrayOf(200f, 200f, 260f, 200f),
                        ),
                    ),
                ),
            ),
        )

        val doc = Documento(
            docId = "pdf-anot-1",
            titulo = "Clase Calculo Anotada",
            paginas = mutableListOf(pag1Anotada, pagIntercalada, pag2Anotada),
            pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
        )

        val salidaPdf = File(tempFolder.root, "clase_exportada.pdf")
        ExportadorPdf.exportarPdfAnotadoConPdfBox(doc, pdfBase, salidaPdf)
        assertTrue(salidaPdf.isFile && salidaPdf.length() > 1200L)

        // Verificar 3 páginas, texto vectorial original 100% intacto en sus streams y ExtGState MULTIPLY
        PDDocument.load(salidaPdf).use { resultado ->
            assertEquals(3, resultado.numberOfPages)

            val streamP1 = leerStreamsPagina(resultado, 0)
            assertTrue("Texto original p.1 perdido:\n$streamP1", streamP1.contains("Teorema Fundamental del Calculo"))
            assertTrue("Falta operador vectorial stroke (S) en p.1", Regex("(?m)^S$").containsMatchIn(streamP1))
            assertTrue("Falta operador vectorial fill (f) en p.1", Regex("(?m)^f$").containsMatchIn(streamP1))
            assertTrue("Falta patrón discontinuo DASH (d) en p.1", Regex("(?m)^\\[.*\\]\\s+0\\s+d$").containsMatchIn(streamP1))

            val streamP2 = leerStreamsPagina(resultado, 1)
            assertTrue("Página intercalada sin cuadrícula/trazos vectoriales", Regex("(?m)\\bm$").containsMatchIn(streamP2) && Regex("(?m)\\bl$").containsMatchIn(streamP2))

            val streamP3 = leerStreamsPagina(resultado, 2)
            assertTrue("Texto original p.2 perdido tras intercalar hoja:\n$streamP3", streamP3.contains("Integrales Impropias"))

            // Comprobar que la página 1 incluye BlendMode.MULTIPLY en sus ExtGState (resaltador vectorial)
            val recursosP1 = resultado.getPage(0).resources
            var encontroMultiply = false
            for (nombreGs in recursosP1.extGStateNames) {
                val gs = recursosP1.getExtGState(nombreGs)
                if (gs?.blendMode == BlendMode.MULTIPLY) {
                    encontroMultiply = true
                    break
                }
            }
            assertTrue("No se registró PDExtendedGraphicsState con BlendMode.MULTIPLY", encontroMultiply)
        }
    }

    @Test
    fun exportarPdfConPaginasReordenadasODuplicadasPreservaTextoEnOrdenExacto() {
        val pdfBase = File(tempFolder.root, "base_reorden.pdf")
        crearPdfBaseConTexto(pdfBase, listOf("Hoja Uno", "Hoja Dos"))

        val doc = Documento(
            docId = "pdf-reord",
            titulo = "Reordenado",
            paginas = mutableListOf(
                Pagina(width = 595.28f, height = 841.89f, fondo = FondoPagina.Pdf(pageNo = 2)),
                Pagina(width = 595.28f, height = 841.89f, fondo = FondoPagina.Pdf(pageNo = 1)),
                Pagina(width = 595.28f, height = 841.89f, fondo = FondoPagina.Pdf(pageNo = 2)),
            ),
        )

        val salida = File(tempFolder.root, "reordenado_out.pdf")
        ExportadorPdf.exportarPdfAnotadoConPdfBox(doc, pdfBase, salida)

        PDDocument.load(salida).use { res ->
            assertEquals(3, res.numberOfPages)
            assertTrue(leerStreamsPagina(res, 0).contains("Hoja Dos"))
            assertTrue(leerStreamsPagina(res, 1).contains("Hoja Uno"))
            assertTrue(leerStreamsPagina(res, 2).contains("Hoja Dos"))
        }
    }

    @Test
    fun exportarCuadernoMultipaginaPuroVectorialRespetaTamanosExactosPtYPlantillas() {
        val dimA3H = TamanoHojaPreset.A3.dimensiones(OrientacionPagina.HORIZONTAL)
        val doc = Documento(
            docId = "cuaderno-vec",
            titulo = "Cuaderno Vectorial",
            paginas = mutableListOf(
                Pagina(
                    width = TamanoHojaPreset.A4.anchoVerticalPt,
                    height = TamanoHojaPreset.A4.altoVerticalPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.GRAPH),
                ),
                Pagina(
                    width = dimA3H.anchoPt,
                    height = dimA3H.altoPt,
                    fondo = FondoPagina.Solido(
                        colorArgb = 0xFFFFF8D6.toInt(),
                        estilo = EstiloFondoSolido.LINED,
                        config = ConstantesXopp.CONFIG_MARGEN_DERECHO,
                    ),
                ),
                Pagina(
                    width = TamanoHojaPreset.CARTA.anchoVerticalPt,
                    height = TamanoHojaPreset.CARTA.altoVerticalPt,
                    fondo = FondoPagina.Solido(estilo = EstiloFondoSolido.DOTTED),
                ),
            ),
        )

        val salida = File(tempFolder.root, "cuaderno_vectorial.pdf")
        ExportadorPdf.exportarDocumento(context = null, documento = doc, salidaPdf = salida)
        assertTrue(salida.isFile && salida.length() > 1000L)

        PDDocument.load(salida).use { res ->
            assertEquals(3, res.numberOfPages)
            assertEquals(TamanoHojaPreset.A4.anchoVerticalPt, res.getPage(0).mediaBox.width, 0.5f)
            assertEquals(dimA3H.anchoPt, res.getPage(1).mediaBox.width, 0.5f)
            assertEquals(dimA3H.altoPt, res.getPage(1).mediaBox.height, 0.5f)
            assertEquals(TamanoHojaPreset.CARTA.anchoVerticalPt, res.getPage(2).mediaBox.width, 0.5f)
        }
    }

    private fun leerStreamsPagina(doc: PDDocument, indicePagina: Int): String {
        val page = doc.getPage(indicePagina)
        val sb = StringBuilder()
        val it = page.contentStreams
        while (it.hasNext()) {
            val cs = it.next()
            cs.createInputStream().use { inp ->
                sb.append(inp.readBytes().toString(Charsets.ISO_8859_1))
                sb.append('\n')
            }
        }
        return sb.toString()
    }

    /** Genera un PDF 1.4 válido con texto vectorial seleccionable estándar (sin depender de assets Android AFM). */
    private fun crearPdfBaseConTexto(archivo: File, textosPorPagina: List<String>) {
        val out = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()

        fun escribir(s: String) {
            out.write(s.toByteArray(Charsets.ISO_8859_1))
        }

        fun objeto(num: Int, cuerpo: String) {
            offsets.add(out.size())
            escribir("$num 0 obj\n$cuerpo\nendobj\n")
        }

        escribir("%PDF-1.4\n")
        val n = textosPorPagina.size
        val fontObj = 3
        val kids = (0 until n).joinToString(" ") { "${4 + it * 2} 0 R" }

        objeto(1, "<< /Type /Catalog /Pages 2 0 R >>")
        objeto(2, "<< /Type /Pages /Kids [ $kids ] /Count $n >>")
        objeto(fontObj, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")

        for (i in 0 until n) {
            val pageObj = 4 + i * 2
            val contentObj = pageObj + 1
            val txtEscapado = textosPorPagina[i]
                .replace("\\", "\\\\")
                .replace("(", "\\(")
                .replace(")", "\\)")
            val stream = "BT /F1 16 Tf 72 760 Td ($txtEscapado) Tj ET\n"
            objeto(
                pageObj,
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] " +
                    "/Resources << /Font << /F1 $fontObj 0 R >> >> /Contents $contentObj 0 R >>",
            )
            objeto(contentObj, "<< /Length ${stream.length} >>\nstream\n${stream}endstream")
        }

        val xrefPos = out.size()
        escribir("xref\n0 ${offsets.size + 1}\n")
        escribir("0000000000 65535 f \n")
        for (off in offsets) {
            escribir(String.format(java.util.Locale.US, "%010d 00000 n \n", off))
        }
        escribir("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        archivo.writeBytes(out.toByteArray())
    }
}
