package com.conexion.apuntes.desktop.documento

import com.conexion.apuntes.desktop.editor.EditorDesktopViewModel
import com.conexion.apuntes.desktop.lienzo.CacheTeselasSkia
import com.conexion.apuntes.desktop.lienzo.ClaveTeselaSkia
import com.conexion.apuntes.documento.CodecXopp
import com.conexion.apuntes.documento.Documento
import com.conexion.apuntes.documento.ElementoPagina
import com.conexion.apuntes.documento.EstiloLinea
import com.conexion.apuntes.documento.FondoPagina
import com.conexion.apuntes.documento.HerramientaTrazo
import com.conexion.apuntes.documento.Pagina
import com.conexion.apuntes.motor.IndiceEspacialDocumento
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.graphics.blend.BlendMode
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.jetbrains.skia.Bitmap
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.floor

class PdfDesktopTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun limpiarRecursosPdf() {
        RenderizadorPdfDesktop.liberarTodo()
    }

    @Test
    fun mapeoCoordenadasPdfRespetaCropBoxYRotaciones0_90_180_270() {
        val box = PDRectangle(10f, 20f, 595f, 842f)
        val m0 = ExportadorPdfDesktop.MapeoPaginaPdf(595f, 842f, box, rotacionGrados = 0)
        val tl = m0.punto(0f, 0f)
        assertEquals(10f, tl.first, 0.01f)
        assertEquals(862f, tl.second, 0.01f)
        val br = m0.punto(595f, 842f)
        assertEquals(605f, br.first, 0.01f)
        assertEquals(20f, br.second, 0.01f)

        val boxR = PDRectangle(0f, 0f, 600f, 800f)
        val m90 = ExportadorPdfDesktop.MapeoPaginaPdf(800f, 600f, boxR, rotacionGrados = 90)
        val c90 = m90.punto(400f, 300f)
        assertEquals(300f, c90.first, 0.01f)
        assertEquals(400f, c90.second, 0.01f)

        val m180 = ExportadorPdfDesktop.MapeoPaginaPdf(600f, 800f, boxR, rotacionGrados = 180)
        val tl180 = m180.punto(0f, 0f)
        assertEquals(600f, tl180.first, 0.01f)
        assertEquals(0f, tl180.second, 0.01f)

        val m270 = ExportadorPdfDesktop.MapeoPaginaPdf(800f, 600f, boxR, rotacionGrados = 270)
        val tl270 = m270.punto(0f, 0f)
        assertEquals(600f, tl270.first, 0.01f)
        assertEquals(0f, tl270.second, 0.01f)
    }

    @Test
    fun inspeccionarYRenderizarTeselasPdfA1xY6xPreservaCanalesRGBYAlineacionExacta() {
        val pdfFile = File(tempFolder.root, "guia_colores.pdf")
        crearPdfBasePrueba(pdfFile)

        // 1. Inspección de páginas respetando rotación 90° en pág. 2
        val resumen = RenderizadorPdfDesktop.inspeccionarPdf(pdfFile)
        assertEquals(2, resumen.totalPaginas)
        assertEquals(595.28f, resumen.paginas[0].widthPt, 0.5f)
        assertEquals(841.89f, resumen.paginas[0].heightPt, 0.5f)
        assertEquals(0, resumen.paginas[0].rotacionGrados)
        assertEquals(841.89f, resumen.paginas[1].widthPt, 0.5f)
        assertEquals(595.28f, resumen.paginas[1].heightPt, 0.5f)
        assertEquals(90, resumen.paginas[1].rotacionGrados)

        // 2. Renderizar tesela (0,0) a 1x -> el rectángulo ROJO (50..150 pt, 50..150 pt) debe ser ROJO puro en Skia
        val img1x = RenderizadorPdfDesktop.renderizarTeselaPdf(
            archivoPdf = pdfFile,
            pageNo = 1,
            anchoPagXoppPt = 595.28f,
            altoPagXoppPt = 841.89f,
            leftPt = 0f,
            topPt = 0f,
            anchoPx = 512,
            altoPx = 512,
            pxPorPt = 1.0f,
            modoNoche = false,
        )
        assertNotNull("Tesela PDF 1x debe renderizarse", img1x)
        try {
            // El margen vacío de la hoja PDF (10, 10) debe ser BLANCO puro, nunca negro transparente
            val fondoBlanco = leerPixelArgb(img1x!!, 10, 10)
            val fr = (fondoBlanco ushr 16) and 0xFF
            val fg = (fondoBlanco ushr 8) and 0xFF
            val fb = fondoBlanco and 0xFF
            assertTrue("El fondo de la hoja PDF debe ser blanco puro (ARGB=0x${fondoBlanco.toUInt().toString(16)})", fr > 245 && fg > 245 && fb > 245)

            val rojo = leerPixelArgb(img1x, 100, 100)
            val r = (rojo ushr 16) and 0xFF
            val g = (rojo ushr 8) and 0xFF
            val b = rojo and 0xFF
            assertTrue("El rectángulo rojo debe mantener canal R alto y B bajo (ARGB=0x${rojo.toUInt().toString(16)})", r > 220 && g < 30 && b < 30)
        } finally {
            img1x!!.close()
        }

        // 3. Renderizar tesela desplazada a 6x zoom cubriendo el rectángulo AZUL (400..500 pt, 600..700 pt)
        val pxPorPt6x = 6.0f
        val tamTilePt = CacheTeselasSkia.TAMANO_TESELA_PX / pxPorPt6x // ~85.33 pt
        val txAzul = floor(450f / tamTilePt).toInt()
        val tyAzul = floor(650f / tamTilePt).toInt()
        val leftPt = txAzul * tamTilePt
        val topPt = tyAzul * tamTilePt

        val img6x = RenderizadorPdfDesktop.renderizarTeselaPdf(
            archivoPdf = pdfFile,
            pageNo = 1,
            anchoPagXoppPt = 595.28f,
            altoPagXoppPt = 841.89f,
            leftPt = leftPt,
            topPt = topPt,
            anchoPx = 512,
            altoPx = 512,
            pxPorPt = pxPorPt6x,
            modoNoche = false,
        )
        assertNotNull("Tesela PDF 6x debe renderizarse", img6x)
        try {
            val pxLocalX = ((450f - leftPt) * pxPorPt6x).toInt().coerceIn(0, 511)
            val pxLocalY = ((650f - topPt) * pxPorPt6x).toInt().coerceIn(0, 511)
            val azul = leerPixelArgb(img6x!!, pxLocalX, pxLocalY)
            val r = (azul ushr 16) and 0xFF
            val g = (azul ushr 8) and 0xFF
            val b = azul and 0xFF
            assertTrue("En tesela 6x, (450pt, 650pt) debe ser AZUL puro (ARGB=0x${azul.toUInt().toString(16)})", b > 220 && r < 30 && g < 30)
        } finally {
            img6x!!.close()
        }

        // 4. Componer tesela completa en CacheTeselasSkia con fondo PDF + trazo verde encima
        val pag = Pagina(
            width = 595.28f,
            height = 841.89f,
            fondo = FondoPagina.Pdf(domain = "attach", filename = CodecXopp.FILENAME_PDF_ATTACH, pageNo = 1),
        )
        pag.capas[0].elementos.add(
            ElementoPagina.Trazo(
                tool = HerramientaTrazo.PEN,
                colorArgb = 0xFF00AA44.toInt(),
                anchoBase = 12f,
                puntos = floatArrayOf(180f, 100f, 260f, 100f),
            ),
        )
        val doc = Documento(docId = "pdf_tile_ok", titulo = "Tesela PDF", paginas = mutableListOf(pag), pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH)
        val idx = IndiceEspacialDocumento().apply { reconstruir(doc) }
        val cache = CacheTeselasSkia(maxTeselas = 8)
        try {
            val bucket = cache.bucketParaEscala(1.0f)
            val tile = cache.renderizarTeselaSincrona(
                clave = ClaveTeselaSkia(0, bucket, 0, 0, modoNoche = false),
                pagina = pag,
                indiceEspacial = idx,
                archivoBgPdf = pdfFile,
            )
            assertNotNull("CacheTeselasSkia debe componer fondo PDF + trazos", tile)
            try {
                val pxTrazo = leerPixelArgb(tile!!, (220f * cache.escalaParaBucket(bucket)).toInt(), (100f * cache.escalaParaBucket(bucket)).toInt())
                val g = (pxTrazo ushr 8) and 0xFF
                assertTrue("El trazo verde sobre el PDF debe verse compuesto encima (G=$g)", g > 140)
            } finally {
                tile!!.close()
            }
        } finally {
            cache.liberar()
        }
    }

    @Test
    fun flujoCompletoImportarPdfAnotarGuardarXoppBgPdfYExportarAppendConservandoTextoSeleccionable() {
        val dirApp = tempFolder.newFolder("apuntes_win_w41")
        val pdfOrigen = File(tempFolder.root, "calculo_guia04.pdf")
        crearPdfBasePrueba(pdfOrigen)

        val vm = EditorDesktopViewModel(directorioDatosApp = dirApp)
        try {
            // 1. Importar PDF para anotar
            val pestana = vm.importarPdfParaAnotar(pdfOrigen)
            assertNotNull("Debe importar el PDF correctamente", pestana)
            assertEquals(2, pestana!!.documento.cantidadPaginas)
            assertTrue(vm.ui.value.esDocumentoPdfActivo)
            assertNotNull("El preview PNG de página 1 PDF debe haberse generado", pestana.documento.previewPng)

            // 2. Anotar página 1: trazo con presión variable, resaltador Multiply, línea discontinua, imagen alfa y texto
            val capaP1 = pestana.documento.paginas[0].capas[0]
            capaP1.elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF1D1F24.toInt(),
                    anchoBase = 5.67f,
                    presiones = floatArrayOf(4.2f, 6.8f, 8.0f, 5.4f),
                    puntos = floatArrayOf(80f, 320f, 150f, 320f, 220f, 320f, 290f, 320f, 360f, 320f),
                ),
            )
            capaP1.elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.HIGHLIGHTER,
                    colorArgb = 0x7FF6D365,
                    anchoBase = 19.84f,
                    puntos = floatArrayOf(60f, 210f, 420f, 210f),
                ),
            )
            capaP1.elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFFD9383A.toInt(),
                    anchoBase = 1.41f,
                    puntos = floatArrayOf(80f, 370f, 340f, 370f),
                    estiloLinea = EstiloLinea.DASH,
                ),
            )
            val biImg = BufferedImage(12, 12, BufferedImage.TYPE_INT_ARGB).apply {
                for (y in 0 until 12) for (x in 0 until 12) setRGB(x, y, if (x < 6) 0x8000AA55.toInt() else 0xFF007AFF.toInt())
            }
            val pngBytes = ByteArrayOutputStream().use { ImageIO.write(biImg, "png", it); it.toByteArray() }
            capaP1.elementos.add(ElementoPagina.Imagen(80f, 400f, 140f, 460f, pngBytes))
            capaP1.elementos.add(ElementoPagina.Texto(80f, 500f, font = "Sans Bold", size = 14f, contenido = "Nota: integral impropia"))

            // 3. Intercalar una hoja cuadriculada entre pág. 1 y pág. 2 del PDF
            vm.agregarPagina(alFinal = false, antes = false, navegar = false)
            assertEquals(3, pestana.documento.cantidadPaginas)
            assertTrue("La página intercalada debe ser FondoPagina.Solido", pestana.documento.paginas[1].fondo is FondoPagina.Solido)
            assertTrue("La tercera página debe conservar FondoPagina.Pdf(pageNo=2)", (pestana.documento.paginas[2].fondo as? FondoPagina.Pdf)?.pageNo == 2)

            // Anotar en la página 3 (pág. 2 rotada 90° del PDF original) con trazo y texto
            pestana.documento.paginas[2].capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF007AFF.toInt(),
                    anchoBase = 2.26f,
                    puntos = floatArrayOf(120f, 120f, 380f, 120f),
                ),
            )
            pestana.documento.paginas[2].capas[0].elementos.add(
                ElementoPagina.Texto(
                    x = 120f,
                    y = 200f,
                    size = 14f,
                    contenido = "Anotacion en pagina rotada",
                ),
            )

            // 4. Guardar .xopp -> debe crear también <archivo>.xopp.bg.pdf compatible 100% con Xournal++ 1.3.8
            val destinoXopp = File(tempFolder.root, "guia04_anotada.xopp")
            val guardado = vm.guardarCuadernoActual(destinoXopp)
            assertNotNull(guardado)
            assertTrue("Debe existir guia04_anotada.xopp", destinoXopp.isFile)
            val sidecarBgPdf = File(tempFolder.root, "guia04_anotada.xopp.bg.pdf")
            assertTrue("Debe crearse el sidecar guia04_anotada.xopp.bg.pdf para Xournal++", sidecarBgPdf.isFile && sidecarBgPdf.length() == pdfOrigen.length())

            // Releer .xopp y comprobar resolución automática de bg.pdf y <preview>
            val docReleido = CodecXopp.leerArchivo(destinoXopp)
            assertEquals(3, docReleido.cantidadPaginas)
            assertNotNull(CodecXopp.extraerPreviewPng(destinoXopp))
            val pdfResuelto = RenderizadorPdfDesktop.resolverPdfBase(docReleido, archivoXoppReferencia = destinoXopp)
            assertEquals(sidecarBgPdf.canonicalFile, pdfResuelto?.canonicalFile)

            // 5. Exportar PDF vectorial con Apache PDFBox (AppendMode.APPEND)
            val salidaPdf = File(tempFolder.root, "guia04_exportada.pdf")
            val exportado = vm.exportarPdfActual(salidaPdf)
            assertNotNull(exportado)
            assertTrue(salidaPdf.isFile && salidaPdf.length() > 1500L)

            // 6. Verificar con PDFBox: 3 páginas, texto seleccionable intacto en p.1 y p.3, BlendMode.MULTIPLY y cero puntos blancos en presión variable
            PDDocument.load(salidaPdf).use { pdRes ->
                assertEquals(3, pdRes.numberOfPages)

                val stripper1 = PDFTextStripper().apply { startPage = 1; endPage = 1 }
                val textoP1 = stripper1.getText(pdRes)
                assertTrue("Texto seleccionable original p.1 perdido:\n$textoP1", textoP1.contains("Teorema de Stokes - Pagina 1"))
                assertTrue("Texto anotado p.1 faltante:\n$textoP1", textoP1.contains("Nota: integral impropia"))

                val stripper3 = PDFTextStripper().apply { startPage = 3; endPage = 3 }
                val textoP3 = stripper3.getText(pdRes)
                assertTrue("Texto seleccionable original p.2 (rotada) perdido:\n$textoP3", textoP3.contains("Pipeline RISC-V - Pagina 2 Rotada"))
                assertTrue("Texto anotado en p.2 (rotada) perdido:\n$textoP3", textoP3.contains("Anotacion en pagina rotada"))

                // Comprobar ExtGState BlendMode.MULTIPLY en página 1
                val recursosP1 = pdRes.getPage(0).resources
                val tieneMultiply = recursosP1.extGStateNames.any { nombre ->
                    recursosP1.getExtGState(nombre)?.blendMode == BlendMode.MULTIPLY
                }
                assertTrue("Debe incluir BlendMode.MULTIPLY en los recursos de página 1", tieneMultiply)

                // Comprobar rasterizando el PDF exportado a 2x que el trazo con presión variable en y=320pt
                // NO tiene puntos blancos en las uniones (regla CCW non-zero winding)
                val renderer = PDFRenderer(pdRes)
                val renderP1 = renderer.renderImageWithDPI(0, 144f) // 2 px/pt
                val yPx = (320f * 2f).toInt()
                var pixelesBlancosEnUnion = 0
                for (xPt in 110..330) {
                    val rgb = renderP1.getRGB(xPt * 2, yPx)
                    val r = (rgb ushr 16) and 0xFF
                    val g = (rgb ushr 8) and 0xFF
                    val b = rgb and 0xFF
                    if (r > 200 && g > 200 && b > 200) {
                        pixelesBlancosEnUnion++
                    }
                }
                assertEquals("El trazo con presión variable no debe tener puntos blancos en uniones", 0, pixelesBlancosEnUnion)
            }

            // 7. Si Xournal++ 1.3.8 está instalado en la PC, verificar que abre nuestro .xopp + .xopp.bg.pdf sin errores
            val xournalppExe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
            if (xournalppExe.isFile) {
                val pdfDesdeXournal = File(tempFolder.root, "xournalpp_roundtrip.pdf")
                val proc = ProcessBuilder(
                    xournalppExe.absolutePath,
                    "-p",
                    pdfDesdeXournal.absolutePath,
                    destinoXopp.absolutePath,
                ).redirectErrorStream(true).start()
                val termino = proc.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)
                val salidaCli = proc.inputStream.bufferedReader().readText()
                if (!termino) proc.destroyForcibly()
                assertTrue("Xournal++ 1.3.8 excedió tiempo al abrir ${destinoXopp.name}: $salidaCli", termino)
                assertEquals("Xournal++ 1.3.8 devolvió error al abrir ${destinoXopp.name}: $salidaCli", 0, proc.exitValue())
                assertTrue("Xournal++ 1.3.8 no generó PDF de verificación", pdfDesdeXournal.isFile && pdfDesdeXournal.length() > 1000L)
                PDDocument.load(pdfDesdeXournal).use { xoppPdf ->
                    assertEquals("Xournal++ debe leer exactamente las 3 páginas", 3, xoppPdf.numberOfPages)
                    val txtXopp = PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(xoppPdf)
                    assertTrue("Xournal++ debe cargar el PDF adjunto bg.pdf en p.1:\n$txtXopp", txtXopp.contains("Teorema de Stokes"))
                }
            }
        } finally {
            vm.guardarEstadoAlCerrar()
        }
    }

    @Test
    fun exportarPdfConPaginasReordenadasODuplicadasPreservaTextoSeleccionable() {
        val pdfOrigen = File(tempFolder.root, "base_reorden.pdf")
        crearPdfBasePrueba(pdfOrigen)

        val doc = Documento(
            docId = "pdf_reord_w41",
            titulo = "Reordenado",
            paginas = mutableListOf(
                Pagina(width = 841.89f, height = 595.28f, fondo = FondoPagina.Pdf(pageNo = 2)),
                Pagina(width = 595.28f, height = 841.89f, fondo = FondoPagina.Pdf(pageNo = 1)),
                Pagina(width = 841.89f, height = 595.28f, fondo = FondoPagina.Pdf(pageNo = 2)),
            ),
            pdfAdjunto = CodecXopp.FILENAME_PDF_ATTACH,
        )

        val salida = File(tempFolder.root, "reordenado_export.pdf")
        ExportadorPdfDesktop.exportarDocumento(doc, salida, archivoBgPdf = pdfOrigen)

        PDDocument.load(salida).use { pdRes ->
            assertEquals(3, pdRes.numberOfPages)
            assertTrue(PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(pdRes).contains("Pipeline RISC-V"))
            assertTrue(PDFTextStripper().apply { startPage = 2; endPage = 2 }.getText(pdRes).contains("Teorema de Stokes"))
            assertTrue(PDFTextStripper().apply { startPage = 3; endPage = 3 }.getText(pdRes).contains("Pipeline RISC-V"))
        }
    }

    private fun leerPixelArgb(img: org.jetbrains.skia.Image, x: Int, y: Int): Int {
        val bmp = Bitmap.makeFromImage(img)
        return try {
            bmp.getColor(x, y)
        } finally {
            bmp.close()
        }
    }

    /**
     * Crea un PDF real de 2 páginas con Apache PDFBox:
     * - Página 1 (A4 vertical, 0°): rectángulo rojo en (50..150, 50..150 top-down), rectángulo azul en
     *   (400..500, 600..700 top-down) y texto seleccionable `"Teorema de Stokes - Pagina 1"`.
     * - Página 2 (A4 con rotation=90°): texto seleccionable `"Pipeline RISC-V - Pagina 2 Rotada"`.
     */
    private fun crearPdfBasePrueba(destino: File) {
        PDDocument().use { doc ->
            val p1 = PDPage(PDRectangle(595.28f, 841.89f))
            doc.addPage(p1)
            PDPageContentStream(doc, p1).use { cs ->
                // Rectángulo ROJO en coordenadas visuales top-down (50..150, 50..150) -> Y-up (841.89 - 150 = 691.89)
                cs.setNonStrokingColor(Color.RED)
                cs.addRect(50f, 841.89f - 150f, 100f, 100f)
                cs.fill()

                // Rectángulo AZUL en coordenadas visuales top-down (400..500, 600..700) -> Y-up (841.89 - 700 = 141.89)
                cs.setNonStrokingColor(Color.BLUE)
                cs.addRect(400f, 841.89f - 700f, 100f, 100f)
                cs.fill()

                // Texto seleccionable en y visual ~210 pt -> Y-up ~632 pt
                cs.setNonStrokingColor(Color.BLACK)
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, 16f)
                cs.newLineAtOffset(64f, 841.89f - 210f)
                cs.showText("Teorema de Stokes - Pagina 1")
                cs.endText()
            }

            val p2 = PDPage(PDRectangle(595.28f, 841.89f))
            p2.rotation = 90
            doc.addPage(p2)
            PDPageContentStream(doc, p2).use { cs ->
                // Texto orientado horizontalmente en el visor tras rotación 90° horaria (eje visual +X -> PDF -Y)
                cs.setNonStrokingColor(Color.BLACK)
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, 14f)
                cs.setTextMatrix(org.apache.pdfbox.util.Matrix(0f, -1f, 1f, 0f, 500f, 760f))
                cs.showText("Pipeline RISC-V - Pagina 2 Rotada")
                cs.endText()
            }

            doc.save(destino)
        }
    }
}
