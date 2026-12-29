package com.conexion.apuntes.documento

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import javax.imageio.ImageIO

class CodecXoppTest {

    @get:Rule
    val carpetaTemp = TemporaryFolder()

    @Test
    fun roundTripCompletoTodosLosElementosYFondos() {
        val pngValido = pngMinimo1x1()
        val fondoP1 = FondoPagina.Solido(
            colorArgb = 0xFFFAF8F4.toInt(),
            estilo = EstiloFondoSolido.GRAPH,
            config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
        )
        val p1 = Pagina.crear(TamanoHojaPreset.A4, OrientacionPagina.VERTICAL, fondoP1).apply {
            capas[0].nombre = "Escritura"
            capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF1D1F24.toInt(),
                    anchoBase = 0.85f,
                    presiones = floatArrayOf(0.5f, 0.9f, 1.3f),
                    puntos = floatArrayOf(10.5f, 20.25f, 40f, 50.75f, 80.125f, 90f, 120f, 130f),
                    estiloLinea = EstiloLinea.PLAIN,
                    capStyle = EstiloExtremo.ROUND,
                    audioFn = "clase_calc.m4a",
                    audioTs = 12_345L,
                )
            )
            capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.HIGHLIGHTER,
                    colorArgb = 0x7FF6D365,
                    anchoBase = 12f,
                    presiones = null,
                    puntos = floatArrayOf(30f, 60f, 210f, 60f),
                    estiloLinea = EstiloLinea.DASH,
                    capStyle = EstiloExtremo.BUTT,
                    rellenoAlpha = 110,
                )
            )
            capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.ERASER,
                    colorArgb = 0xFFFFFFFF.toInt(),
                    anchoBase = 8.5f,
                    presiones = null,
                    puntos = floatArrayOf(100f, 100f, 140f, 140f),
                    estiloLinea = EstiloLinea.DOT,
                    capStyle = EstiloExtremo.SQUARE,
                )
            )
            capas.add(
                Capa(
                    nombre = "Multimedia",
                    elementos = mutableListOf(
                        ElementoPagina.Imagen(
                            left = 50f,
                            top = 180f,
                            right = 150f,
                            bottom = 260f,
                            pngBytes = pngValido,
                        ),
                        ElementoPagina.Texto(
                            x = 72f,
                            y = 300f,
                            font = "Sans Bold",
                            size = 14f,
                            colorArgb = 0xFF007AFF.toInt(),
                            contenido = "Teorema: a < b & c > 0\nSegunda línea",
                        ),
                        ElementoPagina.TexImage(
                            left = 72f,
                            top = 360f,
                            right = 220f,
                            bottom = 410f,
                            latexText = "\\sum_{n=1}^{\\infty} \\frac{1}{n^2} = \\frac{\\pi^2}{6}",
                            previewBytes = pngValido,
                        ),
                    ),
                )
            )
        }

        // Páginas 2 y 3 con PDF domain="attach" (Xournal++ 1.3.8 usa filename="bg.pdf" -> <archivo>.xopp.bg.pdf)
        val p2 = Pagina.crear(
            preset = TamanoHojaPreset.A4,
            orientacion = OrientacionPagina.VERTICAL,
            fondo = FondoPagina.Pdf(domain = "attach", filename = "prueba.xopp.bg.pdf", pageNo = 1),
        )
        val p3 = Pagina.crear(
            preset = TamanoHojaPreset.A4,
            orientacion = OrientacionPagina.VERTICAL,
            fondo = FondoPagina.Pdf(domain = "attach", filename = "prueba.xopp.bg.pdf", pageNo = 2),
        )

        // Página 4 tamaño personalizado + fondo imagen
        val p4 = Pagina.crearPersonalizada(
            ancho = 20f,
            alto = 14f,
            unidad = UnidadMedida.CM,
            fondo = FondoPagina.Imagen(domain = "attach", filename = "esquema.png"),
        )

        val original = Documento(
            docId = "test_rt_0001",
            titulo = "Cálculo II — Series",
            materiaCorta = "Cálculo II",
            paginas = mutableListOf(p1, p2, p3, p4),
            pdfAdjunto = "prueba.xopp.bg.pdf",
            previewPng = pngValido,
        )

        val destino = File(carpetaTemp.root, "prueba.xopp")
        CodecXopp.escribirArchivo(original, destino)
        assertTrue(destino.isFile && destino.length() > 50L)

        // Verificar XML interno real (cabecera v4, domain="attach" filename="bg.pdf" en p2 y omitido en p3)
        val xmlTexto = GZIPInputStream(destino.inputStream()).bufferedReader(Charsets.UTF_8).use { it.readText() }
        assertTrue(xmlTexto.contains("fileversion=\"4\""))
        assertTrue(xmlTexto.contains("creator=\"Apuntes-Android (xopp v4)\""))
        assertTrue(xmlTexto.contains("domain=\"attach\" filename=\"bg.pdf\" pageno=\"1\""))
        assertTrue(xmlTexto.contains("<background type=\"pdf\" pageno=\"2\""))
        assertTrue(xmlTexto.contains("width=\"0.85 0.5 0.9 1.3\""))
        assertTrue(xmlTexto.contains("fill=\"110\""))
        assertTrue(xmlTexto.contains("fn=\"clase_calc.m4a\""))
        assertTrue(xmlTexto.contains("ts=\"12345\""))

        // Extracción rápida de <preview> sin cargar todo el documento
        assertArrayEquals(pngValido, CodecXopp.extraerPreviewPng(destino))

        // Lectura completa y comparación 1:1
        val leido = CodecXopp.leerArchivo(destino, docId = original.docId, materiaCorta = original.materiaCorta)
        assertEquals(original.titulo, leido.titulo)
        assertEquals("bg.pdf", leido.pdfAdjunto)
        assertArrayEquals(pngValido, leido.previewPng)
        assertEquals(4, leido.cantidadPaginas)

        // Verificar página 1
        val lp1 = leido.paginas[0]
        assertEquals(fondoP1, lp1.fondo)
        assertEquals(2, lp1.capas.size)
        assertEquals("Escritura", lp1.capas[0].nombre)
        assertEquals(3, lp1.capas[0].elementos.size)

        val t0 = lp1.capas[0].elementos[0] as ElementoPagina.Trazo
        assertEquals(HerramientaTrazo.PEN, t0.tool)
        assertEquals(0xFF1D1F24.toInt(), t0.colorArgb)
        assertEquals(0.85f, t0.anchoBase, 0.0001f)
        assertArrayEquals(floatArrayOf(0.5f, 0.9f, 1.3f), t0.presiones, 0.0001f)
        assertArrayEquals(
            floatArrayOf(10.5f, 20.25f, 40f, 50.75f, 80.125f, 90f, 120f, 130f),
            t0.puntos,
            0.0001f,
        )
        assertEquals("clase_calc.m4a", t0.audioFn)
        assertEquals(12_345L, t0.audioTs)

        val t1 = lp1.capas[0].elementos[1] as ElementoPagina.Trazo
        assertEquals(HerramientaTrazo.HIGHLIGHTER, t1.tool)
        assertEquals(0x7FF6D365, t1.colorArgb)
        assertEquals(EstiloLinea.DASH, t1.estiloLinea)
        assertEquals(EstiloExtremo.BUTT, t1.capStyle)
        assertEquals(110, t1.rellenoAlpha)
        assertNull(t1.presiones)

        val t2 = lp1.capas[0].elementos[2] as ElementoPagina.Trazo
        assertEquals(HerramientaTrazo.ERASER, t2.tool)
        assertEquals(EstiloLinea.DOT, t2.estiloLinea)
        assertEquals(EstiloExtremo.SQUARE, t2.capStyle)

        assertEquals("Multimedia", lp1.capas[1].nombre)
        val img = lp1.capas[1].elementos[0] as ElementoPagina.Imagen
        assertEquals(50f, img.left, 0.001f)
        assertEquals(260f, img.bottom, 0.001f)
        assertArrayEquals(pngValido, img.pngBytes)

        val txt = lp1.capas[1].elementos[1] as ElementoPagina.Texto
        assertEquals("Sans Bold", txt.font)
        assertEquals("Teorema: a < b & c > 0\nSegunda línea", txt.contenido)
        assertEquals(0xFF007AFF.toInt(), txt.colorArgb)

        val tex = lp1.capas[1].elementos[2] as ElementoPagina.TexImage
        assertEquals("\\sum_{n=1}^{\\infty} \\frac{1}{n^2} = \\frac{\\pi^2}{6}", tex.latexText)
        assertArrayEquals(pngValido, tex.previewBytes)

        // Verificar herencia automática de filename/domain en página 3 PDF y resolución a archivo hermano
        val fondoPdf1 = FondoPagina.Pdf("attach", "bg.pdf", 1)
        val fondoPdf2 = FondoPagina.Pdf("attach", "bg.pdf", 2)
        assertEquals(fondoPdf1, leido.paginas[1].fondo)
        assertEquals(fondoPdf2, leido.paginas[2].fondo)
        assertEquals(File(carpetaTemp.root, "prueba.xopp.bg.pdf"), CodecXopp.resolverArchivoPdfAdjunto(destino, fondoPdf1))

        // Verificar página 4 personalizada e imagen
        assertEquals(20f, leido.paginas[3].dimensiones.anchoEn(UnidadMedida.CM), 0.01f)
        assertEquals(FondoPagina.Imagen("attach", "esquema.png"), leido.paginas[3].fondo)
    }

    @Test
    fun lecturaAceptaXmlSinComprimirYColoresHistoricosNombrados() {
        val xmlLegado = """
            <?xml version="1.0" standalone="no"?>
            <xournal creator="Xournal 0.4.8" fileversion="4">
            <title>Xournal document - see http://math.mit.edu/~auroux/software/xournal/</title>
            <page width="595.27" height="841.89">
            <background type="solid" color="white" style="lined" config="m1=-72"/>
            <layer>
            <stroke tool="pen" color="blue" width="1.41">10 20 30 40 50 60</stroke>
            <stroke tool="pen" color="black" width="0.85 0.5 0.9">1 2 3 4 5 6</stroke>
            </layer>
            </page>
            </xournal>
        """.trimIndent()

        val doc = CodecXopp.leer(
            input = ByteArrayInputStream(xmlLegado.toByteArray(Charsets.UTF_8)),
            docId = "legado_001",
            tituloPorDefecto = "Mi nota legacy",
        )
        // Ignora el título genérico "Xournal document..." y usa tituloPorDefecto
        assertEquals("Mi nota legacy", doc.titulo)
        assertEquals(1, doc.cantidadPaginas)
        val fondo = doc.paginas[0].fondo as FondoPagina.Solido
        assertEquals(0xFFFFFFFF.toInt(), fondo.colorArgb)
        assertEquals(EstiloFondoSolido.LINED, fondo.estilo)
        assertEquals("m1=-72", fondo.config)

        val trazos = doc.paginas[0].capas[0].elementos.map { it as ElementoPagina.Trazo }
        assertEquals(2, trazos.size)
        assertEquals(0xFF3333CC.toInt(), trazos[0].colorArgb)
        assertEquals(0xFF000000.toInt(), trazos[1].colorArgb)
        assertArrayEquals(floatArrayOf(0.5f, 0.9f), trazos[1].presiones, 0.0001f)
    }

    @Test
    fun roundTripSobreArchivoXoppRealDelUsuarioSiExiste() {
        val rutaEnv = System.getenv("XOPP_REAL_TEST")
        val real = if (!rutaEnv.isNullOrBlank()) {
            File(rutaEnv)
        } else {
            File(System.getProperty("user.home"), "Desktop/2026-12-09-Nota-17-04.xopp")
        }
        if (!real.isFile) return

        val doc1 = CodecXopp.leerArchivo(real, docId = "real_usuario_01")
        assertEquals(8, doc1.cantidadPaginas)
        assertEquals(6713, doc1.totalTrazos())
        val totalImagenes1 = doc1.paginas.sumOf { p ->
            p.capas.sumOf { c -> c.elementos.count { it is ElementoPagina.Imagen } }
        }
        assertEquals(17, totalImagenes1)
        assertNotNull(doc1.previewPng)
        assertTrue(doc1.previewPng!!.size > 100)

        // Re-serializar a .xopp y volver a leer (round-trip completo de 6,713 trazos y 17 imágenes)
        val reescrito = File(carpetaTemp.root, "real_roundtrip.xopp")
        CodecXopp.escribirArchivo(doc1, reescrito)
        assertTrue(reescrito.isFile && reescrito.length() > 10_000L)

        val doc2 = CodecXopp.leerArchivo(reescrito, docId = "real_usuario_01")
        assertEquals(doc1.cantidadPaginas, doc2.cantidadPaginas)
        assertEquals(doc1.totalTrazos(), doc2.totalTrazos())
        assertEquals(doc1.totalElementos(), doc2.totalElementos())
        assertArrayEquals(doc1.previewPng, doc2.previewPng)

        for (i in doc1.paginas.indices) {
            val p1 = doc1.paginas[i]
            val p2 = doc2.paginas[i]
            assertEquals(p1.width, p2.width, 0.001f)
            assertEquals(p1.height, p2.height, 0.001f)
            assertEquals(p1.fondo, p2.fondo)
            assertEquals(p1.capas.size, p2.capas.size)
            for (c in p1.capas.indices) {
                val e1 = p1.capas[c].elementos
                val e2 = p2.capas[c].elementos
                assertEquals(e1.size, e2.size)
                for (k in e1.indices) {
                    when (val a = e1[k]) {
                        is ElementoPagina.Trazo -> {
                            val b = e2[k] as ElementoPagina.Trazo
                            assertEquals(a.tool, b.tool)
                            assertEquals(a.colorArgb, b.colorArgb)
                            assertEquals(a.anchoBase, b.anchoBase, 0.0001f)
                            assertEquals(a.estiloLinea, b.estiloLinea)
                            assertEquals(a.capStyle, b.capStyle)
                            assertEquals(a.puntos.size, b.puntos.size)
                            for (idx in a.puntos.indices) {
                                assertEquals(a.puntos[idx], b.puntos[idx], 0.0005f)
                            }
                        }
                        is ElementoPagina.Imagen -> {
                            val b = e2[k] as ElementoPagina.Imagen
                            assertEquals(a.left, b.left, 0.001f)
                            assertEquals(a.top, b.top, 0.001f)
                            assertEquals(a.right, b.right, 0.001f)
                            assertEquals(a.bottom, b.bottom, 0.001f)
                            assertArrayEquals(a.pngBytes, b.pngBytes)
                        }
                        else -> assertEquals(a, e2[k])
                    }
                }
            }
        }
    }

    @Test
    fun interoperabilidadRealConXournalppWindowsPdfAttachYTrazos() {
        val exe = File("C:\\Program Files\\Xournal++\\bin\\xournalpp.exe")
        if (!exe.isFile) return

        val dir = carpetaTemp.newFolder("xpp_e2e")
        val nombreXopp = "apunte_android.xopp"
        val nombreBgPdf = "$nombreXopp.bg.pdf"
        val archivoBgPdf = File(dir, nombreBgPdf)
        archivoBgPdf.writeBytes(pdfMinimo2Paginas())

        val png = pngMinimo1x1()
        val p1 = Pagina.crear(
            preset = TamanoHojaPreset.A4,
            orientacion = OrientacionPagina.VERTICAL,
            fondo = FondoPagina.Pdf(domain = "attach", filename = nombreBgPdf, pageNo = 1),
        ).apply {
            capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.PEN,
                    colorArgb = 0xFF007AFF.toInt(),
                    anchoBase = 1.41f,
                    presiones = floatArrayOf(0.8f, 1.4f, 2.0f),
                    puntos = floatArrayOf(72f, 100f, 150f, 130f, 240f, 110f, 320f, 160f),
                )
            )
            capas[0].elementos.add(
                ElementoPagina.Imagen(
                    left = 72f,
                    top = 200f,
                    right = 172f,
                    bottom = 300f,
                    pngBytes = png,
                )
            )
            capas[0].elementos.add(
                ElementoPagina.Texto(
                    x = 72f,
                    y = 340f,
                    font = "Sans",
                    size = 14f,
                    colorArgb = 0xFF1D1F24.toInt(),
                    contenido = "Prueba interoperabilidad Xournal++ 1.3.8",
                )
            )
        }
        val p2 = Pagina.crear(
            preset = TamanoHojaPreset.A4,
            orientacion = OrientacionPagina.VERTICAL,
            fondo = FondoPagina.Pdf(domain = "attach", filename = nombreBgPdf, pageNo = 2),
        ).apply {
            capas[0].elementos.add(
                ElementoPagina.Trazo(
                    tool = HerramientaTrazo.HIGHLIGHTER,
                    colorArgb = 0x80F6D365.toInt(),
                    anchoBase = 12f,
                    puntos = floatArrayOf(72f, 140f, 400f, 140f),
                )
            )
        }

        val doc = Documento(
            docId = "xpp_interop_1",
            titulo = "Prueba Xournal++ 1.3.8",
            paginas = mutableListOf(p1, p2),
            pdfAdjunto = nombreBgPdf,
            previewPng = png,
        )
        val archivoXopp = File(dir, nombreXopp)
        CodecXopp.escribirArchivo(doc, archivoXopp)

        // Invocar Xournal++ 1.3.8 real para validar carga de XML + PDF domain="attach" + exportación PDF
        val pdfExportado = File(dir, "exportado_por_xournalpp.pdf")
        val proc = ProcessBuilder(
            exe.absolutePath,
            "-p",
            pdfExportado.absolutePath,
            archivoXopp.absolutePath,
        )
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val salida = proc.inputStream.bufferedReader().readText()
        val exitCode = proc.waitFor()

        assertEquals("Xournal++ falló al abrir/exportar .xopp:\n$salida", 0, exitCode)
        assertTrue("Xournal++ no generó el PDF exportado:\n$salida", pdfExportado.isFile && pdfExportado.length() > 500L)
        assertTrue("Xournal++ no confirmó creación del PDF:\n$salida", salida.contains("PDF file successfully created"))
        assertTrue(
            "Xournal++ reportó error o advertencia en el archivo/PDF:\n$salida",
            !salida.contains("WARNING:", ignoreCase = true) &&
                !salida.contains("No such file", ignoreCase = true) &&
                !salida.contains("could not open", ignoreCase = true) &&
                !salida.contains("error loading", ignoreCase = true),
        )
    }

    @Test
    fun base64CodecRoundTripConSaltosDeLineaYLongitudesArbitrarias() {
        for (tam in listOf(0, 1, 2, 3, 4, 17, 255, 1024)) {
            val bytes = ByteArray(tam) { ((it * 37 + 13) and 0xFF).toByte() }
            val enc = Base64Xopp.encode(bytes)
            assertArrayEquals(bytes, Base64Xopp.decode(enc))
            val conSaltos = enc.chunked(12).joinToString("\r\n ")
            assertArrayEquals(bytes, Base64Xopp.decode(conSaltos))
        }
    }

    @Test
    fun formateoFloatNuncaUsaNotacionCientificaNiComaDecimal() {
        assertEquals("0", CodecXopp.formatearFloat(0f))
        assertEquals("0", CodecXopp.formatearFloat(-0f))
        assertEquals("595.2756", CodecXopp.formatearFloat(595.27559f))
        assertEquals("0.85", CodecXopp.formatearFloat(0.85f))
        assertEquals("0.00001", CodecXopp.formatearFloat(1e-5f))
        assertEquals("12", CodecXopp.formatearFloat(12.0f))
        val baos = ByteArrayOutputStream()
        CodecXopp.escribir(Documento(docId = "fmt_0001"), baos, comprimirGzip = false)
        assertTrue(baos.toString("UTF-8").contains("595.2756"))
    }

    private fun pngMinimo1x1(): ByteArray {
        val img = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.color = Color(0x00, 0x7A, 0xFF, 0xFF)
        g.fillRect(0, 0, 8, 8)
        g.dispose()
        val baos = ByteArrayOutputStream()
        ImageIO.write(img, "png", baos)
        return baos.toByteArray()
    }

    private fun pdfMinimo2Paginas(): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        writeAscii("%PDF-1.4\n")
        val objs = listOf(
            "1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n",
            "2 0 obj << /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >> endobj\n",
            "3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] /Resources << >> >> endobj\n",
            "4 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595.28 841.89] /Resources << >> >> endobj\n",
        )
        val offsets = IntArray(objs.size)
        for (i in objs.indices) {
            offsets[i] = out.size()
            writeAscii(objs[i])
        }
        val startXref = out.size()
        writeAscii("xref\n0 ${objs.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (off in offsets) {
            writeAscii(String.format(java.util.Locale.ROOT, "%010d 00000 n \n", off))
        }
        writeAscii("trailer << /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$startXref\n%%EOF\n")
        return out.toByteArray()
    }
}
