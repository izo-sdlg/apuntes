package com.conexion.apuntes.documento

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.FileOutputStream

class ModeloDocumentoYJournalTest {

    @get:Rule
    val carpetaTemp = TemporaryFolder()

    @Test
    fun presetsDeHojaYConversionUnidadesSonExactos() {
        // A4 exacto de Xournal++ 1.3.8
        val a4V = TamanoHojaPreset.A4.dimensiones(OrientacionPagina.VERTICAL)
        assertEquals(595.27559f, a4V.anchoPt, 0.001f)
        assertEquals(841.88976f, a4V.altoPt, 0.001f)
        assertFalse(a4V.esHorizontal)

        val a4H = TamanoHojaPreset.A4.dimensiones(OrientacionPagina.HORIZONTAL)
        assertEquals(841.88976f, a4H.anchoPt, 0.001f)
        assertEquals(595.27559f, a4H.altoPt, 0.001f)
        assertTrue(a4H.esHorizontal)

        // Resto de presets ISO y US
        assertEquals(1683.7795f, TamanoHojaPreset.A1.anchoVerticalPt, 0.05f)
        assertEquals(2383.937f, TamanoHojaPreset.A1.altoVerticalPt, 0.05f)
        assertEquals(1190.5511f, TamanoHojaPreset.A2.anchoVerticalPt, 0.05f)
        assertEquals(841.88976f, TamanoHojaPreset.A3.anchoVerticalPt, 0.05f)
        assertEquals(419.52756f, TamanoHojaPreset.A5.anchoVerticalPt, 0.05f)
        assertEquals(612f, TamanoHojaPreset.CARTA.anchoVerticalPt, 0.01f)
        assertEquals(792f, TamanoHojaPreset.CARTA.altoVerticalPt, 0.01f)
        assertEquals(1008f, TamanoHojaPreset.LEGAL.altoVerticalPt, 0.01f)

        // Personalizado en mm, cm y pt
        val customMm = TamanoHojaPreset.personalizado(210f, 297f, UnidadMedida.MM)
        assertEquals(a4V.anchoPt, customMm.anchoPt, 0.02f)
        assertEquals(a4V.altoPt, customMm.altoPt, 0.02f)
        assertEquals(TamanoHojaPreset.A4 to OrientacionPagina.VERTICAL, TamanoHojaPreset.detectarPreset(customMm.anchoPt, customMm.altoPt))

        val customCmH = TamanoHojaPreset.personalizado(20f, 30f, UnidadMedida.CM, OrientacionPagina.HORIZONTAL)
        assertEquals(30f, customCmH.anchoEn(UnidadMedida.CM), 0.01f)
        assertEquals(20f, customCmH.altoEn(UnidadMedida.CM), 0.01f)

        val customPt = TamanoHojaPreset.personalizado(500f, 700f, UnidadMedida.PT)
        assertEquals(500f, customPt.anchoPt, 0.001f)
        assertEquals(700f, customPt.altoPt, 0.001f)
        assertNull(TamanoHojaPreset.detectarPreset(500f, 700f))
    }

    @Test(expected = IllegalArgumentException::class)
    fun tamanoPersonalizadoRechazaDimensionesInvalidas() {
        TamanoHojaPreset.personalizado(-10f, 200f, UnidadMedida.MM)
    }

    @Test
    fun conversionColoresXoppYArgbSinPerdida() {
        val rojoOpaco = 0xFFFF0000.toInt()
        assertEquals("#ff0000ff", argbAXoppRgba(rojoOpaco))
        assertEquals(rojoOpaco, xoppColorAArgb("#ff0000ff"))

        val resaltadorSemi = 0x7FF6D365
        assertEquals("#f6d3657f", argbAXoppRgba(resaltadorSemi))
        assertEquals(resaltadorSemi, xoppColorAArgb("#f6d3657f"))

        assertEquals(0xFF3333CC.toInt(), xoppColorAArgb("blue"))
        assertEquals(0xFF00C0FF.toInt(), xoppColorAArgb("lightblue"))
        assertEquals(0xFFFAF8F4.toInt(), xoppColorAArgb("#faf8f4"))
    }

    @Test
    fun trazoValidaPuntosYCalculaBoundingBoxConPresion() {
        val trazo = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF007AFF.toInt(),
            anchoBase = 0.85f,
            presiones = floatArrayOf(0.6f, 2.4f),
            puntos = floatArrayOf(10f, 20f, 50f, 30f, 90f, 80f),
            estiloLinea = EstiloLinea.DASH,
            capStyle = EstiloExtremo.ROUND,
            rellenoAlpha = 128,
            audioFn = "clase01.m4a",
            audioTs = 42_500L,
        )
        assertEquals(3, trazo.numPuntos)
        assertTrue(trazo.tienePresion)
        assertEquals(2.4f, trazo.anchoEnSegmento(1), 0.0001f)

        val bbox = trazo.boundingBox()
        assertEquals(10f - 1.2f, bbox.left, 0.001f)
        assertEquals(20f - 1.2f, bbox.top, 0.001f)
        assertEquals(90f + 1.2f, bbox.right, 0.001f)
        assertEquals(80f + 1.2f, bbox.bottom, 0.001f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun docIdRechazaPathTraversal() {
        Documento(docId = "../malicioso")
    }

    @Test
    fun recuperacionCompletaTrasReinicioConPaginasCapasPresionEImagenes() {
        val raiz = carpetaTemp.newFolder("files")
        val journal1 = JournalAutoguardado.desdeFilesDir(raiz)

        val docId = GeneradorIds.generarDocId()
        val fondoP1 = FondoPagina.Solido(
            colorArgb = 0xFFFAFAF9.toInt(),
            estilo = EstiloFondoSolido.GRAPH,
            config = ConstantesXopp.CONFIG_CUADRICULA_BORDE_NEGRITA_5,
        )
        assertEquals(mapOf("m1" to "20", "rm" to "1", "bli" to "5", "blw" to "1"), fondoP1.parametrosConfig())

        val docInicial = Documento(
            docId = docId,
            titulo = "Integrales impropias",
            materiaCorta = "Cálculo II",
            paginas = mutableListOf(Pagina.crear(TamanoHojaPreset.A4, OrientacionPagina.VERTICAL, fondoP1)),
            pdfAdjunto = null,
            modificadoUtc = 1_700_000_000_000L,
        )
        journal1.inicializarConSnapshot(docInicial)

        // Preparar elementos ricos
        val trazoPresion = ElementoPagina.Trazo(
            tool = HerramientaTrazo.PEN,
            colorArgb = 0xFF1D1F24.toInt(),
            anchoBase = ConstantesXopp.GROSOR_FINO_PT,
            presiones = floatArrayOf(0.55f, 0.92f, 1.35f),
            puntos = floatArrayOf(32.5f, 20.3f, 38.1f, 24.8f, 46.9f, 29.0f, 55.2f, 35.4f),
            estiloLinea = EstiloLinea.PLAIN,
            capStyle = EstiloExtremo.ROUND,
            rellenoAlpha = null,
            audioFn = "nota_calc.m4a",
            audioTs = 15_230L,
            id = 5001L,
        )
        val trazoResaltador = ElementoPagina.Trazo(
            tool = HerramientaTrazo.HIGHLIGHTER,
            colorArgb = ConstantesXopp.COLOR_RESALTADOR_AMARILLO_ARGB,
            anchoBase = 12.0f,
            presiones = null,
            puntos = floatArrayOf(60f, 100f, 240f, 100f),
            estiloLinea = EstiloLinea.DOT,
            capStyle = EstiloExtremo.BUTT,
            rellenoAlpha = 90,
            id = 5002L,
        )
        val pngFalso = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val imagen = ElementoPagina.Imagen(
            left = 100f,
            top = 140f,
            right = 320f,
            bottom = 290f,
            pngBytes = pngFalso,
            id = 5003L,
        )
        val texto = ElementoPagina.Texto(
            x = 72f,
            y = 340f,
            font = "Sans Bold",
            size = 14f,
            colorArgb = 0xFF007AFF.toInt(),
            contenido = "Converge si p > 1\nDiverge si p <= 1",
            id = 5004L,
        )
        val tex = ElementoPagina.TexImage(
            left = 72f,
            top = 400f,
            right = 260f,
            bottom = 450f,
            latexText = "\\int_{1}^{\\infty} \\frac{1}{x^p}\\,dx",
            previewBytes = byteArrayOf(10, 20, 30, 40, 50),
            id = 5005L,
        )

        val paginaPdfA3H = Pagina.crear(
            preset = TamanoHojaPreset.A3,
            orientacion = OrientacionPagina.HORIZONTAL,
            fondo = FondoPagina.Pdf(domain = "attach", filename = "doc.xopp.bg.pdf", pageNo = 1),
        )
        val paginaPersonalizadaImg = Pagina.crearPersonalizada(
            ancho = 25f,
            alto = 15f,
            unidad = UnidadMedida.CM,
            fondo = FondoPagina.Imagen(domain = "attach", filename = "diagrama.png"),
        )

        journal1.abrirSesion(docId).use { sesion ->
            sesion.registrar(OperacionJournal.AgregarElemento(0, 0, trazoPresion, timestampUtc = 1_700_000_001_000L))
            sesion.registrar(OperacionJournal.AgregarCapa(0, 1, nombre = "Resaltado y figuras", visible = true, timestampUtc = 1_700_000_002_000L))
            sesion.registrar(OperacionJournal.AgregarElemento(0, 1, trazoResaltador, timestampUtc = 1_700_000_003_000L))
            sesion.registrar(OperacionJournal.AgregarElemento(0, 1, imagen, timestampUtc = 1_700_000_004_000L))
            sesion.registrar(OperacionJournal.AgregarPagina(1, paginaPdfA3H, timestampUtc = 1_700_000_005_000L))
            sesion.registrar(OperacionJournal.AgregarElemento(1, 0, texto, timestampUtc = 1_700_000_006_000L))
            sesion.registrar(OperacionJournal.AgregarElemento(1, 0, tex, timestampUtc = 1_700_000_007_000L))
            sesion.registrar(OperacionJournal.AgregarPagina(2, paginaPersonalizadaImg, timestampUtc = 1_700_000_008_000L))
            sesion.registrar(
                OperacionJournal.ActualizarMetadatos(
                    titulo = "Integrales impropias (Clase 4)",
                    materiaCorta = "Cálculo II",
                    pdfAdjunto = "doc.xopp.bg.pdf",
                    timestampUtc = 1_700_000_009_000L,
                )
            )
            // Ocultar capa 1 de página 0 y mover la imagen
            sesion.registrar(OperacionJournal.ActualizarCapa(0, 1, nombre = "Anotaciones", visible = false, timestampUtc = 1_700_000_010_000L))
            val imagenMovida = imagen.copiar(left = 120f, right = 340f)
            sesion.registrar(OperacionJournal.ReemplazarElemento(0, 1, imagen.id, imagenMovida, timestampUtc = 1_700_000_011_000L))
            sesion.sincronizarDisco()
        }
        journal1.guardarPreviewPng(docId, pngFalso)

        // Simular reinicio completo con una instancia nueva
        val journalTrasReinicio = JournalAutoguardado.desdeFilesDir(raiz)
        assertTrue(journalTrasReinicio.existeJournal(docId))
        val rutas = journalTrasReinicio.rutas(docId)
        assertEquals("doc.xopp", rutas.archivoXopp.name)
        assertEquals("doc.xopp.bg.pdf", rutas.archivoBgPdf.name)
        assertEquals("preview.png", rutas.archivoPreview.name)
        assertEquals("journal.bin", rutas.archivoJournal.name)

        val res = journalTrasReinicio.recuperar(docId, documentoBase = null)
        assertEquals(0, res.registrosCorruptosOmitidos)
        assertEquals(12, res.registrosAplicados) // 1 snapshot + 11 ops
        val recuperado = res.documento
        assertNotNull(recuperado)
        recuperado!!

        assertEquals(docId, recuperado.docId)
        assertEquals("Integrales impropias (Clase 4)", recuperado.titulo)
        assertEquals("Cálculo II", recuperado.materiaCorta)
        assertEquals("doc.xopp.bg.pdf", recuperado.pdfAdjunto)
        assertEquals(1_700_000_011_000L, recuperado.modificadoUtc)
        assertEquals(3, recuperado.cantidadPaginas)

        // Página 0: 2 capas, trazo con presión + resaltador + imagen movida
        val p0 = recuperado.paginas[0]
        assertEquals(2, p0.capas.size)
        assertEquals(listOf(trazoPresion), p0.capas[0].elementos)
        assertEquals("Anotaciones", p0.capas[1].nombre)
        assertFalse(p0.capas[1].visible)
        assertEquals(2, p0.capas[1].elementos.size)
        assertEquals(trazoResaltador, p0.capas[1].elementos[0])
        val imgRec = p0.capas[1].elementos[1] as ElementoPagina.Imagen
        assertEquals(120f, imgRec.left, 0.001f)
        assertEquals(340f, imgRec.right, 0.001f)
        assertArrayEquals(pngFalso, imgRec.pngBytes)

        // Página 1: A3 Horizontal PDF + Texto + TexImage
        val p1 = recuperado.paginas[1]
        assertEquals(TamanoHojaPreset.A3.altoVerticalPt, p1.width, 0.01f)
        assertEquals(TamanoHojaPreset.A3.anchoVerticalPt, p1.height, 0.01f)
        assertEquals(FondoPagina.Pdf("attach", "doc.xopp.bg.pdf", 1), p1.fondo)
        assertEquals(texto, p1.capas[0].elementos[0])
        assertEquals(tex, p1.capas[0].elementos[1])

        // Página 2: 25×15 cm + Fondo Imagen
        val p2 = recuperado.paginas[2]
        assertEquals(25f, p2.dimensiones.anchoEn(UnidadMedida.CM), 0.01f)
        assertEquals(15f, p2.dimensiones.altoEn(UnidadMedida.CM), 0.01f)
        assertEquals(FondoPagina.Imagen("attach", "diagrama.png"), p2.fondo)

        // Preview PNG intacto y GeneradorIds sincronizado sin colisión
        assertArrayEquals(pngFalso, journalTrasReinicio.leerPreviewPng(docId))
        assertTrue(GeneradorIds.siguienteElementoId() > 5005L)
    }

    @Test
    fun recuperacionSobreDocumentoBaseNoMutaOriginalYCompactaLimpio() {
        val raiz = carpetaTemp.newFolder("files_base")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)

        val docBase = Documento(
            docId = "doc_base_01",
            titulo = "Base desde .xopp",
            materiaCorta = "Discretas",
            paginas = mutableListOf(Pagina.crear(TamanoHojaPreset.CARTA)),
        )
        val trazoOriginal = ElementoPagina.Trazo(
            puntos = floatArrayOf(0f, 0f, 100f, 100f),
            id = 10L,
        )
        docBase.paginas[0].capas[0].elementos.add(trazoOriginal)

        // Simular borrador standard partiendo trazoOriginal en dos mitades + añadir página A5
        val mitad1 = ElementoPagina.Trazo(puntos = floatArrayOf(0f, 0f, 40f, 40f), id = 11L)
        val mitad2 = ElementoPagina.Trazo(puntos = floatArrayOf(60f, 60f, 100f, 100f), id = 12L)

        journal.abrirSesion(docBase.docId).use { sesion ->
            sesion.registrar(OperacionJournal.ReemplazarCapa(0, 0, listOf(mitad1, mitad2)))
            sesion.registrar(OperacionJournal.AgregarPagina(1, Pagina.crear(TamanoHojaPreset.A5)))
            sesion.registrar(OperacionJournal.ReordenarPagina(1, 0))
        }

        val res = journal.recuperar(docBase.docId, documentoBase = docBase)
        assertEquals(3, res.registrosAplicados)
        assertEquals(0, res.registrosCorruptosOmitidos)

        // Original intacto
        assertEquals(1, docBase.cantidadPaginas)
        assertEquals(listOf(trazoOriginal), docBase.paginas[0].capas[0].elementos)

        // Recuperado con reordenamiento y split aplicado
        val rec = res.documento!!
        assertEquals(2, rec.cantidadPaginas)
        assertEquals(TamanoHojaPreset.A5.anchoVerticalPt, rec.paginas[0].width, 0.01f)
        assertEquals(listOf(mitad1, mitad2), rec.paginas[1].capas[0].elementos)

        // Compactación limpia
        assertTrue(journal.limpiarJournal(docBase.docId))
        assertFalse(journal.existeJournal(docBase.docId))
    }

    @Test
    fun recuperacionToleraEscrituraTruncadaTrasCierreAbruptoYPermiteContinuar() {
        val raiz = carpetaTemp.newFolder("files_crash")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)
        val doc = Documento(docId = "crash_doc_99", titulo = "Apunte con corte de luz")
        journal.inicializarConSnapshot(doc)

        val t1 = ElementoPagina.Trazo(puntos = floatArrayOf(1f, 1f, 10f, 10f), id = 101L)
        val t2 = ElementoPagina.Trazo(puntos = floatArrayOf(2f, 2f, 20f, 20f), id = 102L)
        val t3 = ElementoPagina.Trazo(puntos = floatArrayOf(3f, 3f, 30f, 30f), id = 103L)

        journal.abrirSesion(doc.docId).use { s ->
            s.registrar(OperacionJournal.AgregarElemento(0, 0, t1))
            s.registrar(OperacionJournal.AgregarElemento(0, 0, t2))
            s.registrar(OperacionJournal.AgregarElemento(0, 0, t3))
        }

        // Simular registro parcial/corrupto al final del archivo (cierre abrupto en mitad de escritura)
        val archivoJournal = journal.rutas(doc.docId).archivoJournal
        FileOutputStream(archivoJournal, true).use { fos ->
            fos.write(byteArrayOf(0, 0, 0, 99, 0x12, 0x34, 0x56, 0x78, 10, 20, 30))
        }

        val rec1 = journal.recuperar(doc.docId, repararEnSitio = true)
        assertEquals(1, rec1.registrosCorruptosOmitidos)
        assertEquals(4, rec1.registrosAplicados) // snapshot + 3 trazos intactos
        assertEquals(listOf(t1, t2, t3), rec1.documento!!.paginas[0].capas[0].elementos)

        // Tras reparar en sitio, nuevos trazos deben persistirse y recuperarse sin problemas
        val t4 = ElementoPagina.Trazo(puntos = floatArrayOf(4f, 4f, 40f, 40f), id = 104L)
        journal.registrar(doc.docId, OperacionJournal.AgregarElemento(0, 0, t4))

        val rec2 = journal.recuperar(doc.docId)
        assertEquals(0, rec2.registrosCorruptosOmitidos)
        assertEquals(listOf(t1, t2, t3, t4), rec2.documento!!.paginas[0].capas[0].elementos)
    }

    @Test
    fun escrituraIncrementalEnSesionCumplePresupuestoDeLatencia() {
        val raiz = carpetaTemp.newFolder("files_perf")
        val journal = JournalAutoguardado.desdeFilesDir(raiz)
        val doc = Documento(docId = "perf_doc_01", titulo = "Benchmark 120Hz")
        journal.inicializarConSnapshot(doc)

        val totalTrazos = 200
        val puntos = FloatArray(48) { it * 1.5f }
        val presiones = FloatArray(23) { 0.85f }

        // Calentamiento breve JIT
        journal.abrirSesion(doc.docId).use { sesion ->
            val inicioNs = System.nanoTime()
            for (i in 0 until totalTrazos) {
                val trazo = ElementoPagina.Trazo(
                    anchoBase = 0.85f,
                    presiones = presiones,
                    puntos = puntos,
                    id = 10_000L + i,
                )
                sesion.registrar(OperacionJournal.AgregarElemento(0, 0, trazo))
            }
            val elapsedMs = (System.nanoTime() - inicioNs) / 1_000_000.0
            val promedioMs = elapsedMs / totalTrazos
            assertTrue(
                "Promedio de escritura incremental demasiado lento: ${"%.3f".format(promedioMs)} ms/trazo",
                promedioMs < 2.0,
            )
        }

        val rec = journal.recuperar(doc.docId)
        assertEquals(0, rec.registrosCorruptosOmitidos)
        assertEquals(totalTrazos, rec.documento!!.totalTrazos())
    }
}
